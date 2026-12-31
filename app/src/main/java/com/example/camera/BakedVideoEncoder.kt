package com.example.camera

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.util.Log
import android.view.Surface
import com.example.util.AppLogger
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hardware-accelerated H.264 + AAC MP4 encoder that receives OpenGL ES frames
 * rendered directly from the live 3D LUT shader via a shared EGL14 context.
 *
 * This enables TRUE "Baked LUT" video recording on-device (every frame saved
 * with the exact Fujifilm / Cinema LUT, grain, halation, and recipe adjustments).
 */
class BakedVideoEncoder(
    private val outputFile: File,
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    private val bitrate: Int,
    private val orientationHintDeg: Int,
    private val recordAudio: Boolean,
    private val onAudioLevel: ((Float) -> Unit)? = null
) {
    private var videoCodec: MediaCodec? = null
    private var audioCodec: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var inputSurface: Surface? = null
    private var muxer: MediaMuxer? = null

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false
    private val muxerLock = Any()

    private val isRunning = AtomicBoolean(false)
    private var videoDrainThread: Thread? = null
    private var audioThread: Thread? = null
    private var startTimeNs = 0L
    private var firstSourceTsNs = 0L
    private var lastPtsNs = -1L

    private val videoBufferInfo = MediaCodec.BufferInfo()
    private val audioBufferInfo = MediaCodec.BufferInfo()

    val videoWidth: Int = ensureEven(width)
    val videoHeight: Int = ensureEven(height)

    @Volatile
    var isPrepared: Boolean = false
        private set

    fun prepareWithSharedContext(sharedContext: EGLContext): Boolean {
        return try {
            // 1. Configure H.264 video encoder
            val vFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, videoWidth, videoHeight).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            videoCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                inputSurface = createInputSurface()
                start()
            }

            // 2. Setup MediaMuxer
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
                if (orientationHintDeg != 0) {
                    setOrientationHint(orientationHintDeg)
                }
            }

            // 3. Optional AAC audio encoder
            if (recordAudio) {
                prepareAudioEncoder()
            }

            // 4. Create EGL14 context + window surface bound to MediaCodec input surface
            if (!setupEgl(sharedContext)) {
                release()
                return false
            }

            isRunning.set(true)
            startTimeNs = System.nanoTime()

            videoDrainThread = Thread({ drainVideoLoop() }, "CineLutVideoDrain").apply { start() }
            if (audioCodec != null && audioRecord != null) {
                audioThread = Thread({ recordAudioLoop() }, "CineLutAudioEnc").apply { start() }
            }

            isPrepared = true
            AppLogger.i(TAG, "BakedVideoEncoder prepared ${videoWidth}x${videoHeight} @${fps}fps audio=$recordAudio")
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "prepareWithSharedContext failed", e)
            release()
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun prepareAudioEncoder() {
        try {
            val sampleRate = 48_000
            val channelMask = AudioFormat.CHANNEL_IN_MONO
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) return

            val aFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(minBuf, 8192))
            }
            val ac = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            ac.configure(aFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            ac.start()

            val ar = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                channelMask,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, 8192)
            )
            if (ar.state != AudioRecord.STATE_INITIALIZED) {
                ar.release()
                ac.stop()
                ac.release()
                return
            }
            ar.startRecording()
            audioCodec = ac
            audioRecord = ar
        } catch (e: Exception) {
            AppLogger.w(TAG, "prepareAudioEncoder unavailable; continuing video-only", e)
            audioCodec = null
            audioRecord = null
        }
    }

    private fun setupEgl(sharedContext: EGLContext): Boolean {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false
        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false

        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            0x3142, 1, // EGL_RECORDABLE_ANDROID
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] == null) {
            return false
        }

        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], sharedContext, ctxAttribs, 0)
        if (eglContext == EGL14.EGL_NO_CONTEXT) return false

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], inputSurface, surfaceAttribs, 0)
        return eglSurface != EGL14.EGL_NO_SURFACE
    }

    /**
     * Must be called on the GLSurfaceView GL thread to draw the already-rendered LUT texture
     * onto the MediaCodec input surface and submit the timestamped frame.
     */
    fun encodeFromDrawCallback(
        sourceTimestampNs: Long = 0L,
        drawFrameToEncoder: (Int, Int) -> Unit
    ) {
        if (!isRunning.get() || !isPrepared) return
        val prevDisplay = EGL14.eglGetCurrentDisplay()
        val prevDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val prevRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        val prevCtx = EGL14.eglGetCurrentContext()

        try {
            if (EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                GLES20.glViewport(0, 0, videoWidth, videoHeight)
                drawFrameToEncoder(videoWidth, videoHeight)
                val rawPtsNs = if (sourceTimestampNs > 0L) {
                    if (firstSourceTsNs == 0L) firstSourceTsNs = sourceTimestampNs
                    (sourceTimestampNs - firstSourceTsNs).coerceAtLeast(0L)
                } else {
                    (System.nanoTime() - startTimeNs).coerceAtLeast(0L)
                }
                val ptsNs = if (rawPtsNs <= lastPtsNs) lastPtsNs + 1_000_000L else rawPtsNs
                lastPtsNs = ptsNs
                EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, ptsNs)
                EGL14.eglSwapBuffers(eglDisplay, eglSurface)
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "encodeFromDrawCallback failed", e)
        } finally {
            if (prevDisplay != EGL14.EGL_NO_DISPLAY && prevCtx != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglMakeCurrent(prevDisplay, prevDraw, prevRead, prevCtx)
            }
        }
    }

    private fun drainVideoLoop() {
        val codec = videoCodec ?: return
        while (isRunning.get()) {
            try {
                val outIdx = codec.dequeueOutputBuffer(videoBufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        synchronized(muxerLock) {
                            if (videoTrackIndex < 0) {
                                videoTrackIndex = muxer?.addTrack(codec.outputFormat) ?: -1
                                tryStartMuxerLocked()
                            }
                        }
                    }
                    outIdx >= 0 -> {
                        val buf = codec.getOutputBuffer(outIdx)
                        if (buf != null && videoBufferInfo.size > 0 &&
                            (videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            synchronized(muxerLock) {
                                if (muxerStarted && videoTrackIndex >= 0) {
                                    buf.position(videoBufferInfo.offset)
                                    buf.limit(videoBufferInfo.offset + videoBufferInfo.size)
                                    muxer?.writeSampleData(videoTrackIndex, buf, videoBufferInfo)
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "drainVideoLoop terminated", e)
                break
            }
        }
    }

    private fun recordAudioLoop() {
        val ac = audioCodec ?: return
        val ar = audioRecord ?: return
        val sampleRate = 48_000L
        var totalSamples = 0L
        var lastEmitMs = 0L
        val pcmBuf = ByteArray(4096)
        while (isRunning.get()) {
            try {
                val read = ar.read(pcmBuf, 0, pcmBuf.size)
                if (read > 0) {
                    val now = System.currentTimeMillis()
                    if (onAudioLevel != null && now - lastEmitMs >= 66L) {
                        lastEmitMs = now
                        val samples = read / 2
                        if (samples > 0) {
                            var sumSq = 0.0
                            var i = 0
                            while (i + 1 < read) {
                                val lo = pcmBuf[i].toInt() and 0xFF
                                val hi = pcmBuf[i + 1].toInt()
                                val s = ((hi shl 8) or lo).toShort().toDouble()
                                sumSq += s * s
                                i += 2
                            }
                            val rms = kotlin.math.sqrt(sumSq / samples) / 32768.0
                            // Boost perception via sqrt curve so normal speech reads cleanly
                            val level = kotlin.math.sqrt(rms).toFloat().coerceIn(0f, 1f)
                            onAudioLevel.invoke(level)
                        }
                    }
                    val inIdx = ac.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf: ByteBuffer? = ac.getInputBuffer(inIdx)
                        inBuf?.clear()
                        inBuf?.put(pcmBuf, 0, read)
                        val ptsUs = (totalSamples * 1_000_000L) / sampleRate
                        // 16-bit mono PCM = 2 bytes per sample
                        totalSamples += (read / 2).toLong()
                        ac.queueInputBuffer(inIdx, 0, read, ptsUs, 0)
                    }
                }
                while (true) {
                    val outIdx = ac.dequeueOutputBuffer(audioBufferInfo, 0L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            synchronized(muxerLock) {
                                if (audioTrackIndex < 0) {
                                    audioTrackIndex = muxer?.addTrack(ac.outputFormat) ?: -1
                                    tryStartMuxerLocked()
                                }
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = ac.getOutputBuffer(outIdx)
                            if (outBuf != null && audioBufferInfo.size > 0 &&
                                (audioBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                synchronized(muxerLock) {
                                    if (muxerStarted && audioTrackIndex >= 0) {
                                        outBuf.position(audioBufferInfo.offset)
                                        outBuf.limit(audioBufferInfo.offset + audioBufferInfo.size)
                                        muxer?.writeSampleData(audioTrackIndex, outBuf, audioBufferInfo)
                                    }
                                }
                            }
                            ac.releaseOutputBuffer(outIdx, false)
                        }
                        else -> break
                    }
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "recordAudioLoop terminated", e)
                break
            }
        }
    }

    private fun tryStartMuxerLocked() {
        if (muxerStarted) return
        val needsAudio = audioCodec != null && audioRecord != null
        val ready = videoTrackIndex >= 0 && (!needsAudio || audioTrackIndex >= 0)
        if (ready) {
            muxer?.start()
            muxerStarted = true
        }
    }

    fun stopAndFinalize(): File {
        if (!isRunning.compareAndSet(true, false)) {
            return outputFile
        }
        try {
            videoCodec?.signalEndOfInputStream()
        } catch (_: Exception) {
        }
        try {
            audioThread?.join(600L)
        } catch (_: InterruptedException) {
        }
        try {
            videoDrainThread?.join(1000L)
        } catch (_: InterruptedException) {
        }
        release()
        return outputFile
    }

    fun release() {
        isRunning.set(false)
        isPrepared = false
        onAudioLevel?.invoke(0f)
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        audioRecord = null

        try { audioCodec?.stop() } catch (_: Exception) {}
        try { audioCodec?.release() } catch (_: Exception) {}
        audioCodec = null

        try { videoCodec?.stop() } catch (_: Exception) {}
        try { videoCodec?.release() } catch (_: Exception) {}
        videoCodec = null

        synchronized(muxerLock) {
            if (muxerStarted) {
                try { muxer?.stop() } catch (_: Exception) {}
            }
            try { muxer?.release() } catch (_: Exception) {}
            muxer = null
            muxerStarted = false
        }

        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                eglSurface = EGL14.EGL_NO_SURFACE
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            // Do NOT call EGL14.eglTerminate(eglDisplay) on EGL_DEFAULT_DISPLAY;
            // it is process-shared with GLSurfaceView and HWUI RenderThread.
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
        inputSurface?.release()
        inputSurface = null
    }

    private fun ensureEven(v: Int): Int = (v and 1.inv()).coerceAtLeast(16)

    companion object {
        private const val TAG = "BakedVideoEncoder"
    }
}
