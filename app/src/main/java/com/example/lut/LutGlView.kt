package com.example.lut

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.Log
import com.example.camera.BakedVideoEncoder
import com.example.util.AppLogger
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max

data class GlRenderParams(
    val intensity: Float = 1f,
    val exposureEv: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val saturation: Float = 0f,
    val colorChrome: Float = 0f,
    val wbRed: Float = 0f,
    val wbBlue: Float = 0f,
    val fade: Float = 0f,
    val grainIntensity: Float = 0f,
    val grainSize: Float = 0.45f,
    val halation: Float = 0f,
    val splitPos: Float = -1f,
    val focusPeaking: Boolean = false,
    val peakingColor: FloatArray = floatArrayOf(1f, 0.63f, 0.11f),
    val showZebras: Boolean = false,
    val showFalseColor: Boolean = false
)

/**
 * OpenGL ES 2.0 GLSurfaceView supporting:
 * - Real-time 32³ 3D LUT trilinear lookup on Camera2 SurfaceTexture OR static Bitmaps
 * - True GPU-baked H.264/AAC video recording via shared EGL14 context -> BakedVideoEncoder
 * - Full-frame 64×36 FBO histogram sampling (represents 100% of frame, not center patch!)
 * - Dynamic source aspect & portrait/landscape orientation compensation
 */
class LutGlView(context: Context) : GLSurfaceView(context) {

    val renderer = LutGlRenderer { requestRender() }

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun setLutStrip(bitmap: Bitmap, lutSize: Int) {
        queueEvent {
            renderer.uploadLutBitmap(bitmap, lutSize)
            requestRender()
        }
    }

    fun setStaticSourceBitmap(bitmap: Bitmap?) {
        queueEvent {
            renderer.uploadStaticBitmap(bitmap)
            requestRender()
        }
    }

    fun setUseCameraSource(useCamera: Boolean) {
        renderer.useCameraSource = useCamera
        renderMode = if (useCamera) RENDERMODE_CONTINUOUSLY else RENDERMODE_WHEN_DIRTY
        requestRender()
    }

    fun updateParams(params: GlRenderParams) {
        renderer.renderParams = params
        if (renderMode == RENDERMODE_WHEN_DIRTY) {
            requestRender()
        }
    }

    fun setCameraStreamGeometry(width: Int, height: Int, sensorOrientation: Int, mirrorHorizontal: Boolean) {
        // On portrait phones, sensor output (e.g. 1920x1080) is rotated 90/270 deg relative to screen
        val isRotated = sensorOrientation == 90 || sensorOrientation == 270
        val effW = if (isRotated) height else width
        val effH = if (isRotated) width else height
        renderer.sourceAspect = effW.toFloat() / max(1, effH).toFloat()
        renderer.mirrorHorizontal = mirrorHorizontal
    }

    fun setOnCameraSurfaceReady(callback: (SurfaceTexture) -> Unit) {
        renderer.onCameraSurfaceReady = callback
    }

    fun setOnHistogramReady(callback: ((FloatArray) -> Unit)?) {
        renderer.onHistogramReady = callback
    }

    fun setOnSnapshotListener(callback: ((Bitmap) -> Unit)?) {
        queueEvent {
            renderer.captureSnapshot(callback)
            requestRender()
        }
    }

    fun startBakedVideoEncoding(
        outputFile: File,
        width: Int,
        height: Int,
        fps: Int,
        bitrate: Int,
        orientationHintDeg: Int,
        recordAudio: Boolean,
        onAudioLevel: ((Float) -> Unit)? = null,
        onResult: (Boolean) -> Unit
    ) {
        queueEvent {
            val ok = renderer.startBakedEncoder(
                outputFile = outputFile,
                width = width,
                height = height,
                fps = fps,
                bitrate = bitrate,
                orientationHintDeg = orientationHintDeg,
                recordAudio = recordAudio,
                onAudioLevel = onAudioLevel
            )
            onResult(ok)
        }
    }

    fun stopBakedVideoEncoding(onStopped: (File?) -> Unit) {
        val enc = renderer.detachBakedEncoder()
        if (enc == null) {
            onStopped(null)
            return
        }
        Thread({
            val file = try {
                enc.stopAndFinalize()
            } catch (_: Exception) {
                null
            }
            post { onStopped(file) }
        }, "CineLutEncStop").start()
    }

    override fun onDetachedFromWindow() {
        try {
            renderer.detachBakedEncoder()?.let { enc ->
                Thread({
                    try { enc.stopAndFinalize() } catch (_: Exception) {}
                }, "CineLutEncDetach").start()
            }
            onPause()
        } catch (_: Exception) {
        }
        super.onDetachedFromWindow()
    }
}

class LutGlRenderer(
    private val onNeedRender: () -> Unit
) : GLSurfaceView.Renderer {

    private class ShaderHandles(program: Int) {
        val aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        val aTexCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
        val uTexMatrix = GLES20.glGetUniformLocation(program, "uTexMatrix")
        val uMvpMatrix = GLES20.glGetUniformLocation(program, "uMvpMatrix")
        val uSourceTex = GLES20.glGetUniformLocation(program, "uSourceTex")
        val uLutTex = GLES20.glGetUniformLocation(program, "uLutTex")
        val uLutSize = GLES20.glGetUniformLocation(program, "uLutSize")
        val uIntensity = GLES20.glGetUniformLocation(program, "uIntensity")
        val uExposureEv = GLES20.glGetUniformLocation(program, "uExposureEv")
        val uContrast = GLES20.glGetUniformLocation(program, "uContrast")
        val uHighlights = GLES20.glGetUniformLocation(program, "uHighlights")
        val uShadows = GLES20.glGetUniformLocation(program, "uShadows")
        val uSaturation = GLES20.glGetUniformLocation(program, "uSaturation")
        val uColorChrome = GLES20.glGetUniformLocation(program, "uColorChrome")
        val uWbRed = GLES20.glGetUniformLocation(program, "uWbRed")
        val uWbBlue = GLES20.glGetUniformLocation(program, "uWbBlue")
        val uFade = GLES20.glGetUniformLocation(program, "uFade")
        val uGrain = GLES20.glGetUniformLocation(program, "uGrain")
        val uGrainSize = GLES20.glGetUniformLocation(program, "uGrainSize")
        val uHalation = GLES20.glGetUniformLocation(program, "uHalation")
        val uTime = GLES20.glGetUniformLocation(program, "uTime")
        val uSplitPos = GLES20.glGetUniformLocation(program, "uSplitPos")
        val uFocusPeaking = GLES20.glGetUniformLocation(program, "uFocusPeaking")
        val uPeakingColor = GLES20.glGetUniformLocation(program, "uPeakingColor")
        val uShowZebras = GLES20.glGetUniformLocation(program, "uShowZebras")
        val uShowFalseColor = GLES20.glGetUniformLocation(program, "uShowFalseColor")
        val uTexelSize = GLES20.glGetUniformLocation(program, "uTexelSize")
    }

    private var programOes = 0
    private var program2d = 0
    private var handlesOes: ShaderHandles? = null
    private var handles2d: ShaderHandles? = null
    private var cameraTexId = 0
    private var staticTexId = 0
    private var lutTexId = 0

    // Offscreen 64x36 FBO for TRUE full-frame luminance histogram sampling
    private var histFboId = 0
    private var histTexId = 0
    private val histW = 64
    private val histH = 36
    private val histReadBuffer = ByteBuffer.allocateDirect(histW * histH * 4).order(ByteOrder.nativeOrder())

    private var surfaceTexture: SurfaceTexture? = null
    private val frameAvailable = AtomicBoolean(false)

    private val vertexBuffer: FloatBuffer
    private val cameraTexCoordBuffer: FloatBuffer
    private val staticTexCoordBuffer: FloatBuffer
    private val texMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val identityMatrix = FloatArray(16)

    private var viewWidth = 1
    private var viewHeight = 1
    private var lutSize = LutMath.DEFAULT_LUT_SIZE.toFloat()
    private var staticAspect = 4f / 3f

    @Volatile var useCameraSource: Boolean = false
    @Volatile var sourceAspect: Float = 9f / 16f
    @Volatile var mirrorHorizontal: Boolean = false
    @Volatile var renderParams: GlRenderParams = GlRenderParams()
    @Volatile var onCameraSurfaceReady: ((SurfaceTexture) -> Unit)? = null
    @Volatile var onHistogramReady: ((FloatArray) -> Unit)? = null

    @Volatile private var activeEncoder: BakedVideoEncoder? = null
    private var pendingSnapshot: ((Bitmap) -> Unit)? = null
    private var lastHistogramMs = 0L
    private val startTimeMs = System.currentTimeMillis()
    private var hasLutTexture = false
    private var hasStaticTexture = false
    private var loggedFirstTexMatrix = false

    private val quadCoords = floatArrayOf(
        -1f, -1f,
         1f, -1f,
        -1f,  1f,
         1f,  1f
    )
    // Camera2 SurfaceTexture.getTransformMatrix() expects standard OpenGL bottom-left UV origin
    // (it already includes the buffer's vertical flip + sensor orientation rotation).
    private val cameraTexCoords = floatArrayOf(
        0f, 0f,
        1f, 0f,
        0f, 1f,
        1f, 1f
    )
    // Static Android Bitmaps uploaded via GLUtils.texImage2D() have row 0 at top (v=0), so V is flipped.
    private val staticTexCoords = floatArrayOf(
        0f, 1f,
        1f, 1f,
        0f, 0f,
        1f, 0f
    )

    init {
        Matrix.setIdentityM(texMatrix, 0)
        Matrix.setIdentityM(mvpMatrix, 0)
        Matrix.setIdentityM(identityMatrix, 0)
        vertexBuffer = ByteBuffer.allocateDirect(quadCoords.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(quadCoords); position(0)
            }
        cameraTexCoordBuffer = ByteBuffer.allocateDirect(cameraTexCoords.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(cameraTexCoords); position(0)
            }
        staticTexCoordBuffer = ByteBuffer.allocateDirect(staticTexCoords.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(staticTexCoords); position(0)
            }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.02f, 0.03f, 0.04f, 1f)
        programOes = buildProgram(LutGlShaders.VERTEX_SHADER, LutGlShaders.FRAGMENT_SHADER_OES)
        program2d = buildProgram(LutGlShaders.VERTEX_SHADER, LutGlShaders.FRAGMENT_SHADER_2D)
        handlesOes = if (programOes != 0) ShaderHandles(programOes) else null
        handles2d = if (program2d != 0) ShaderHandles(program2d) else null

        val texIds = IntArray(4)
        GLES20.glGenTextures(4, texIds, 0)
        cameraTexId = texIds[0]
        staticTexId = texIds[1]
        lutTexId = texIds[2]
        histTexId = texIds[3]

        // External OES texture for Camera2
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        configureLinearTexture(staticTexId)
        configureLinearTexture(lutTexId)

        // Setup 64x36 offscreen FBO for full-frame histogram
        configureLinearTexture(histTexId)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA,
            histW, histH, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null
        )
        val fbos = IntArray(1)
        GLES20.glGenFramebuffers(1, fbos, 0)
        histFboId = fbos[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, histFboId)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D, histTexId, 0
        )
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)

        if (!hasLutTexture) {
            val neutral = LutMath.buildLutStripBitmap(LutCatalog.findById("cine_rec709")!!, 16)
            uploadLutBitmap(neutral, 16)
            neutral.recycle()
        }

        surfaceTexture?.release()
        surfaceTexture = SurfaceTexture(cameraTexId).apply {
            setOnFrameAvailableListener {
                frameAvailable.set(true)
                onNeedRender()
            }
        }
        surfaceTexture?.let { st -> onCameraSurfaceReady?.invoke(st) }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = max(1, width)
        viewHeight = max(1, height)
        GLES20.glViewport(0, 0, viewWidth, viewHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        val drawCamera = useCameraSource && surfaceTexture != null
        var gotNewCameraFrame = false
        var frameTimestampNs = 0L
        if (drawCamera) {
            if (frameAvailable.compareAndSet(true, false)) {
                try {
                    surfaceTexture?.updateTexImage()
                    surfaceTexture?.getTransformMatrix(texMatrix)
                    frameTimestampNs = surfaceTexture?.timestamp ?: 0L
                    gotNewCameraFrame = true
                    if (!loggedFirstTexMatrix) {
                        loggedFirstTexMatrix = true
                        AppLogger.i(
                            "LutGlView",
                            "First frame texMatrix=[%.2f,%.2f,%.2f,%.2f | %.2f,%.2f,%.2f,%.2f] mirror=$mirrorHorizontal srcAspect=%.2f"
                                .format(
                                    texMatrix[0], texMatrix[4], texMatrix[8], texMatrix[12],
                                    texMatrix[1], texMatrix[5], texMatrix[9], texMatrix[13],
                                    sourceAspect
                                )
                        )
                    }
                } catch (e: Exception) {
                    AppLogger.w("LutGlView", "updateTexImage failed", e)
                }
            }
        } else {
            Matrix.setIdentityM(texMatrix, 0)
        }

        // 1. Render main viewfinder to screen
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, viewWidth, viewHeight)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (!drawCamera && !hasStaticTexture) return

        val p = renderParams
        computeMvpMatrix(drawCamera, viewWidth, viewHeight)
        drawPass(
            drawCamera = drawCamera,
            targetW = viewWidth,
            targetH = viewHeight,
            mvp = mvpMatrix,
            params = p,
            allowOverlays = true
        )

        // 2. If recording Baked-LUT video, render clean LUT-graded frame (NO peaking/zebras/split line!)
        // directly into the MediaCodec EGL input surface with proper aspect-matched MVP!
        val encoder = activeEncoder
        if (encoder != null && encoder.isPrepared && (gotNewCameraFrame || !drawCamera)) {
            val cleanParams = p.copy(
                splitPos = -1f,
                focusPeaking = false,
                showZebras = false,
                showFalseColor = false
            )
            encoder.encodeFromDrawCallback(sourceTimestampNs = frameTimestampNs) { encW, encH ->
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                val encMvp = FloatArray(16)
                Matrix.setIdentityM(encMvp, 0)
                val encAspect = encW.toFloat() / max(1, encH).toFloat()
                val contentAspect = if (drawCamera) sourceAspect else staticAspect
                var sx = 1f
                var sy = 1f
                if (contentAspect > encAspect) {
                    sx = contentAspect / encAspect
                } else {
                    sy = encAspect / contentAspect
                }
                if (drawCamera && mirrorHorizontal) sx = -sx
                Matrix.scaleM(encMvp, 0, sx, sy, 1f)
                drawPass(
                    drawCamera = drawCamera,
                    targetW = encW,
                    targetH = encH,
                    mvp = encMvp,
                    params = cleanParams,
                    allowOverlays = false
                )
            }
        }

        // 3. Throttled FULL-FRAME histogram via 64×36 offscreen FBO (~6fps, ~9KB read)
        val now = System.currentTimeMillis()
        val histCb = onHistogramReady
        if (histCb != null && histFboId != 0 && now - lastHistogramMs > 160L) {
            lastHistogramMs = now
            sampleFullFrameHistogram(drawCamera, p, histCb)
        }

        // 4. Optional snapshot capture
        val snapCb = pendingSnapshot
        if (snapCb != null) {
            pendingSnapshot = null
            grabFramebufferBitmap()?.let { snapCb(it) }
        }
    }

    private fun drawPass(
        drawCamera: Boolean,
        targetW: Int,
        targetH: Int,
        mvp: FloatArray,
        params: GlRenderParams,
        allowOverlays: Boolean
    ) {
        val program = if (drawCamera) programOes else program2d
        val h = if (drawCamera) handlesOes else handles2d
        if (program == 0 || h == null) return
        GLES20.glUseProgram(program)

        if (h.aPosition >= 0) {
            GLES20.glEnableVertexAttribArray(h.aPosition)
            GLES20.glVertexAttribPointer(h.aPosition, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        }
        if (h.aTexCoord >= 0) {
            val uvBuf = if (drawCamera) cameraTexCoordBuffer else staticTexCoordBuffer
            GLES20.glEnableVertexAttribArray(h.aTexCoord)
            GLES20.glVertexAttribPointer(h.aTexCoord, 2, GLES20.GL_FLOAT, false, 0, uvBuf)
        }

        if (h.uTexMatrix >= 0) GLES20.glUniformMatrix4fv(h.uTexMatrix, 1, false, texMatrix, 0)
        if (h.uMvpMatrix >= 0) GLES20.glUniformMatrix4fv(h.uMvpMatrix, 1, false, mvp, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        if (drawCamera) {
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexId)
        } else {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, staticTexId)
        }
        if (h.uSourceTex >= 0) GLES20.glUniform1i(h.uSourceTex, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexId)
        if (h.uLutTex >= 0) GLES20.glUniform1i(h.uLutTex, 1)
        if (h.uLutSize >= 0) GLES20.glUniform1f(h.uLutSize, lutSize)

        if (h.uIntensity >= 0) GLES20.glUniform1f(h.uIntensity, params.intensity)
        if (h.uExposureEv >= 0) GLES20.glUniform1f(h.uExposureEv, params.exposureEv)
        if (h.uContrast >= 0) GLES20.glUniform1f(h.uContrast, params.contrast)
        if (h.uHighlights >= 0) GLES20.glUniform1f(h.uHighlights, params.highlights)
        if (h.uShadows >= 0) GLES20.glUniform1f(h.uShadows, params.shadows)
        if (h.uSaturation >= 0) GLES20.glUniform1f(h.uSaturation, params.saturation)
        if (h.uColorChrome >= 0) GLES20.glUniform1f(h.uColorChrome, params.colorChrome)
        if (h.uWbRed >= 0) GLES20.glUniform1f(h.uWbRed, params.wbRed)
        if (h.uWbBlue >= 0) GLES20.glUniform1f(h.uWbBlue, params.wbBlue)
        if (h.uFade >= 0) GLES20.glUniform1f(h.uFade, params.fade)
        if (h.uGrain >= 0) GLES20.glUniform1f(h.uGrain, params.grainIntensity)
        if (h.uGrainSize >= 0) GLES20.glUniform1f(h.uGrainSize, params.grainSize)
        if (h.uHalation >= 0) GLES20.glUniform1f(h.uHalation, params.halation)
        val elapsedSec = ((System.currentTimeMillis() - startTimeMs) % 100000L) / 1000f
        if (h.uTime >= 0) GLES20.glUniform1f(h.uTime, elapsedSec)

        if (h.uSplitPos >= 0) GLES20.glUniform1f(h.uSplitPos, if (allowOverlays) params.splitPos else -1f)
        if (h.uFocusPeaking >= 0) GLES20.glUniform1f(h.uFocusPeaking, if (allowOverlays && params.focusPeaking) 1f else 0f)
        if (h.uPeakingColor >= 0) {
            GLES20.glUniform3f(h.uPeakingColor, params.peakingColor[0], params.peakingColor[1], params.peakingColor[2])
        }
        if (h.uShowZebras >= 0) GLES20.glUniform1f(h.uShowZebras, if (allowOverlays && params.showZebras) 1f else 0f)
        if (h.uShowFalseColor >= 0) GLES20.glUniform1f(h.uShowFalseColor, if (allowOverlays && params.showFalseColor) 1f else 0f)
        if (h.uTexelSize >= 0) GLES20.glUniform2f(h.uTexelSize, 1f / max(1, targetW), 1f / max(1, targetH))

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        if (h.aPosition >= 0) GLES20.glDisableVertexAttribArray(h.aPosition)
        if (h.aTexCoord >= 0) GLES20.glDisableVertexAttribArray(h.aTexCoord)
    }

    private fun sampleFullFrameHistogram(
        drawCamera: Boolean,
        params: GlRenderParams,
        callback: (FloatArray) -> Unit
    ) {
        try {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, histFboId)
            GLES20.glViewport(0, 0, histW, histH)
            val clean = params.copy(
                splitPos = -1f,
                focusPeaking = false,
                showZebras = false,
                showFalseColor = false,
                grainIntensity = 0f,
                halation = 0f
            )
            drawPass(drawCamera, histW, histH, identityMatrix, clean, allowOverlays = false)
            histReadBuffer.rewind()
            GLES20.glReadPixels(0, 0, histW, histH, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, histReadBuffer)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, viewWidth, viewHeight)

            val bins = FloatArray(40)
            var maxVal = 1f
            val count = histW * histH
            for (i in 0 until count) {
                val base = i * 4
                val r = histReadBuffer.get(base).toInt() and 0xFF
                val g = histReadBuffer.get(base + 1).toInt() and 0xFF
                val b = histReadBuffer.get(base + 2).toInt() and 0xFF
                val luma = ((0.299f * r + 0.587f * g + 0.114f * b) / 255f).coerceIn(0f, 0.999f)
                val idx = (luma * bins.size).toInt()
                bins[idx] += 1f
                if (bins[idx] > maxVal) maxVal = bins[idx]
            }
            for (i in bins.indices) bins[i] /= maxVal
            callback(bins)
        } catch (_: Exception) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        }
    }

    private fun computeMvpMatrix(drawCamera: Boolean, outW: Int, outH: Int) {
        Matrix.setIdentityM(mvpMatrix, 0)
        val viewAspect = outW.toFloat() / max(1, outH).toFloat()
        val contentAspect = if (drawCamera) sourceAspect else staticAspect

        var scaleX = 1f
        var scaleY = 1f
        if (drawCamera) {
            // Center-crop fill matching actual sensor orientation & preview aspect
            if (contentAspect > viewAspect) {
                scaleX = contentAspect / viewAspect
            } else {
                scaleY = viewAspect / contentAspect
            }
            if (mirrorHorizontal) scaleX = -scaleX
        } else {
            // Fit inside viewfinder / studio without cutting subject
            if (contentAspect > viewAspect) {
                scaleY = viewAspect / contentAspect
            } else {
                scaleX = contentAspect / viewAspect
            }
        }
        Matrix.scaleM(mvpMatrix, 0, scaleX, scaleY, 1f)
    }

    fun startBakedEncoder(
        outputFile: File,
        width: Int,
        height: Int,
        fps: Int,
        bitrate: Int,
        orientationHintDeg: Int,
        recordAudio: Boolean,
        onAudioLevel: ((Float) -> Unit)? = null
    ): Boolean {
        stopBakedEncoder()
        val shared = EGL14.eglGetCurrentContext()
        if (shared == EGL14.EGL_NO_CONTEXT) return false
        val enc = BakedVideoEncoder(
            outputFile = outputFile,
            width = width,
            height = height,
            fps = fps,
            bitrate = bitrate,
            orientationHintDeg = orientationHintDeg,
            recordAudio = recordAudio,
            onAudioLevel = onAudioLevel
        )
        return if (enc.prepareWithSharedContext(shared)) {
            activeEncoder = enc
            true
        } else {
            enc.release()
            false
        }
    }

    @Synchronized
    fun detachBakedEncoder(): BakedVideoEncoder? {
        val enc = activeEncoder ?: return null
        activeEncoder = null
        return enc
    }

    fun stopBakedEncoder(): File? {
        return detachBakedEncoder()?.stopAndFinalize()
    }

    fun uploadLutBitmap(bitmap: Bitmap, size: Int) {
        if (lutTexId == 0 || bitmap.isRecycled) return
        lutSize = size.toFloat()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexId)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        hasLutTexture = true
    }

    fun uploadStaticBitmap(bitmap: Bitmap?) {
        if (staticTexId == 0 || bitmap == null || bitmap.isRecycled) return
        staticAspect = bitmap.width.toFloat() / max(1, bitmap.height).toFloat()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, staticTexId)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        hasStaticTexture = true
    }

    fun captureSnapshot(callback: ((Bitmap) -> Unit)?) {
        pendingSnapshot = callback
    }

    private fun grabFramebufferBitmap(): Bitmap? {
        return try {
            val buf = ByteBuffer.allocateDirect(viewWidth * viewHeight * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, viewWidth, viewHeight, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            val bmp = Bitmap.createBitmap(viewWidth, viewHeight, Bitmap.Config.ARGB_8888)
            buf.rewind()
            bmp.copyPixelsFromBuffer(buf)
            val m = android.graphics.Matrix().apply { postScale(1f, -1f) }
            val flipped = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, false)
            bmp.recycle()
            flipped
        } catch (_: Exception) {
            null
        }
    }

    fun release() {
        stopBakedEncoder()
        surfaceTexture?.release()
        surfaceTexture = null
        if (histFboId != 0) {
            GLES20.glDeleteFramebuffers(1, intArrayOf(histFboId), 0)
            histFboId = 0
        }
        if (programOes != 0) GLES20.glDeleteProgram(programOes)
        if (program2d != 0) GLES20.glDeleteProgram(program2d)
        programOes = 0
        program2d = 0
        handlesOes = null
        handles2d = null
    }

    private fun configureLinearTexture(texId: Int) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun buildProgram(vertexSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragSrc)
        if (vs == 0 || fs == 0) return 0
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val status = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return if (status[0] == GLES20.GL_TRUE) prog else {
            AppLogger.e("LutGlView", "Program link failed: ${GLES20.glGetProgramInfoLog(prog)}")
            GLES20.glDeleteProgram(prog)
            0
        }
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        return if (status[0] == GLES20.GL_TRUE) shader else {
            AppLogger.e("LutGlView", "Shader compile failed (type=$type): ${GLES20.glGetShaderInfoLog(shader)}")
            GLES20.glDeleteShader(shader)
            0
        }
    }
}
