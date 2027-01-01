package com.example.lut

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import com.example.util.AppLogger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max

/**
 * Safe headless Offscreen OpenGL ES 2.0 photo baker.
 * Reuses the exact same GLSL 3D LUT shader as the live camera preview so baked photos
 * match the viewfinder 100%, finish in a fraction of CPU time, and keep peak Java heap low.
 *
 * Returns null if GL_MAX_TEXTURE_SIZE is exceeded or any EGL/GL error occurs so callers
 * can transparently fall back to the CPU LutMath pipeline.
 */
object GpuPhotoBaker {

    private val lock = Any()

    // Right-side-up mapping for glReadPixels -> Android Bitmap.copyPixelsFromBuffer:
    // GL row 0 (bottom of viewport, y=-1) maps to Bitmap row 0 (top of image, v=0).
    private val QUAD_VERTICES = floatArrayOf(
        -1f, -1f,
        1f, -1f,
        -1f, 1f,
        1f, 1f
    )
    private val QUAD_TEX_COORDS = floatArrayOf(
        0f, 0f,
        1f, 0f,
        0f, 1f,
        1f, 1f
    )

    fun applyLook(
        source: Bitmap,
        look: FilmLook,
        adj: RecipeAdjustments
    ): Bitmap? = synchronized(lock) {
        if (look.isNeutralBaseline && adj.isDefault) return source
        val startNs = System.nanoTime()
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) return null

        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        var program = 0
        var srcTex = 0
        var lutTex = 0
        var lutStrip: Bitmap? = null

        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) {
                AppLogger.w("GpuPhotoBaker", "EGL_NO_DISPLAY; falling back to CPU")
                return null
            }
            val versions = IntArray(2)
            if (!EGL14.eglInitialize(display, versions, 0, versions, 1)) {
                AppLogger.w("GpuPhotoBaker", "eglInitialize failed; falling back to CPU")
                return null
            }

            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) ||
                numConfigs[0] == 0 || configs[0] == null
            ) {
                AppLogger.w("GpuPhotoBaker", "eglChooseConfig failed; falling back to CPU")
                return null
            }
            val config = configs[0]!!

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (context == EGL14.EGL_NO_CONTEXT) {
                AppLogger.w("GpuPhotoBaker", "eglCreateContext failed; falling back to CPU")
                return null
            }

            val surfAttribs = intArrayOf(
                EGL14.EGL_WIDTH, width,
                EGL14.EGL_HEIGHT, height,
                EGL14.EGL_NONE
            )
            surface = EGL14.eglCreatePbufferSurface(display, config, surfAttribs, 0)
            if (surface == EGL14.EGL_NO_SURFACE) {
                AppLogger.w("GpuPhotoBaker", "eglCreatePbufferSurface failed for ${width}x${height}; falling back to CPU")
                return null
            }

            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
                AppLogger.w("GpuPhotoBaker", "eglMakeCurrent failed; falling back to CPU")
                return null
            }

            // Safety check: confirm hardware supports this photo dimension
            val maxTex = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTex, 0)
            if (max(width, height) > maxTex[0].coerceAtLeast(1024)) {
                AppLogger.w("GpuPhotoBaker", "Photo ${width}x${height} exceeds GL_MAX_TEXTURE_SIZE=${maxTex[0]}; falling back to CPU")
                return null
            }

            program = buildProgram(LutGlShaders.VERTEX_SHADER, LutGlShaders.FRAGMENT_SHADER_2D)
            if (program == 0) {
                AppLogger.w("GpuPhotoBaker", "Shader program link failed; falling back to CPU")
                return null
            }

            val texIds = IntArray(2)
            GLES20.glGenTextures(2, texIds, 0)
            srcTex = texIds[0]
            lutTex = texIds[1]

            // Upload source photo
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, srcTex)
            configureLinearTexture()
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, source, 0)

            // Build & upload 32³ 3D LUT strip (matching live preview identically)
            val lutSize = if (look.isCustomCube) 32 else LutMath.DEFAULT_LUT_SIZE
            val strip = LutMath.buildLutStripBitmap(look, lutSize, recipeAdj = adj)
            lutStrip = strip
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTex)
            configureLinearTexture()
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, strip, 0)

            GLES20.glViewport(0, 0, width, height)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glUseProgram(program)

            val vBuf = makeFloatBuffer(QUAD_VERTICES)
            val tBuf = makeFloatBuffer(QUAD_TEX_COORDS)
            val identity = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

            val posLoc = GLES20.glGetAttribLocation(program, "aPosition")
            val texLoc = GLES20.glGetAttribLocation(program, "aTexCoord")
            GLES20.glEnableVertexAttribArray(posLoc)
            GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, vBuf)
            GLES20.glEnableVertexAttribArray(texLoc)
            GLES20.glVertexAttribPointer(texLoc, 2, GLES20.GL_FLOAT, false, 0, tBuf)

            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uTexMatrix"), 1, false, identity, 0)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uMvpMatrix"), 1, false, identity, 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, srcTex)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uSourceTex"), 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTex)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uLutTex"), 1)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uLutSize"), strip.height.toFloat())

            val grain = (look.grainIntensity + adj.grainIntensity).coerceIn(0f, 1f)
            val grainSize = if (adj.grainIntensity != 0f) adj.grainSize else look.grainSize
            val halation = (look.halation + adj.halation).coerceIn(0f, 1f)

            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uIntensity"), adj.intensity.coerceIn(0f, 1f))
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uExposureEv"), adj.exposureEv)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uContrast"), adj.contrast)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uHighlights"), adj.highlights)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uShadows"), adj.shadows)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uSaturation"), adj.saturation)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uColorChrome"), adj.colorChrome)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uWbRed"), adj.wbRedShift)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uWbBlue"), adj.wbBlueShift)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uFade"), adj.fade)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uGrain"), grain)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uGrainSize"), grainSize)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uHalation"), halation)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uTime"), 1.0f)

            // Monitoring overlays MUST stay off when baking final photo
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uSplitPos"), -1f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uFocusPeaking"), 0f)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "uPeakingColor"), 1f, 0.63f, 0.11f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uShowZebras"), 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uShowFalseColor"), 0f)
            GLES20.glUniform2f(
                GLES20.glGetUniformLocation(program, "uTexelSize"),
                1f / width.toFloat(),
                1f / height.toFloat()
            )

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glFinish()

            val glErr = GLES20.glGetError()
            if (glErr != GLES20.GL_NO_ERROR) {
                AppLogger.w("GpuPhotoBaker", "GL error during draw: 0x${glErr.toString(16)}; falling back to CPU")
                return null
            }

            val outBuf = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, outBuf)
            outBuf.rewind()

            val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            result.copyPixelsFromBuffer(outBuf)

            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            AppLogger.i("GpuPhotoBaker", "GPU baked ${width}x${height} look=${look.shortCode} in ${elapsedMs}ms")
            result
        } catch (t: Throwable) {
            AppLogger.w("GpuPhotoBaker", "GPU bake failed (${t.message}); falling back to CPU", t)
            null
        } finally {
            try { lutStrip?.recycle() } catch (_: Exception) {}
            if (display != EGL14.EGL_NO_DISPLAY) {
                if (context != EGL14.EGL_NO_CONTEXT && surface != EGL14.EGL_NO_SURFACE) {
                    try {
                        if (srcTex != 0) GLES20.glDeleteTextures(1, intArrayOf(srcTex), 0)
                        if (lutTex != 0) GLES20.glDeleteTextures(1, intArrayOf(lutTex), 0)
                        if (program != 0) GLES20.glDeleteProgram(program)
                    } catch (_: Exception) {}
                }
                try {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                } catch (_: Exception) {}
                if (surface != EGL14.EGL_NO_SURFACE) {
                    try { EGL14.eglDestroySurface(display, surface) } catch (_: Exception) {}
                }
                if (context != EGL14.EGL_NO_CONTEXT) {
                    try { EGL14.eglDestroyContext(display, context) } catch (_: Exception) {}
                }
                // Do not call eglTerminate on shared EGL_DEFAULT_DISPLAY while GLSurfaceView/HWUI is active.
            }
        }
    }

    private fun configureLinearTexture() {
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun buildProgram(vsSource: String, fsSource: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSource)
        if (vs == 0) return 0
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSource)
        if (fs == 0) {
            GLES20.glDeleteShader(vs)
            return 0
        }
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val status = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        if (status[0] == 0) {
            AppLogger.w("GpuPhotoBaker", "Link log: ${GLES20.glGetProgramInfoLog(prog)}")
            GLES20.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val id = GLES20.glCreateShader(type)
        GLES20.glShaderSource(id, src)
        GLES20.glCompileShader(id)
        val status = IntArray(1)
        GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            AppLogger.w("GpuPhotoBaker", "Shader compile log: ${GLES20.glGetShaderInfoLog(id)}")
            GLES20.glDeleteShader(id)
            return 0
        }
        return id
    }

    private fun makeFloatBuffer(data: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }
}
