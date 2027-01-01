package com.example.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Display
import android.view.Surface
import com.example.util.AppLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.concurrent.Executor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

data class CameraLensInfo(
    val cameraId: String,
    val label: String,
    val isFront: Boolean,
    val focalLengthMm: Float,
    val supportsRaw: Boolean,
    val hardwareLevelLabel: String,
    val isoRange: IntRange,
    val shutterRangeNs: LongRange,
    val minFocusDistance: Float,
    val evRange: IntRange,
    val evStep: Float,
    val sensorOrientation: Int,
    val supports4k30: Boolean,
    val supports1080p60: Boolean,
    val maxPhotoSize: Size,
    val maxZoomRatio: Float,
    val activeArraySize: Rect?,
    val supportsOis: Boolean,
    val supportsEis: Boolean
)

enum class StabilizationMode(val labelAr: String, val shortLabel: String) {
    AUTO("تلقائي (OIS/EIS)", "AUTO"),
    OIS("بصري فقط (OIS)", "OIS"),
    EIS("إلكتروني فقط (EIS)", "EIS"),
    OFF("إيقاف", "OFF")
}

data class ManualCameraSettings(
    val autoExposure: Boolean = true,
    val iso: Int = 400,
    val shutterDenom: Int = 50,
    val evOffset: Float = 0f,
    val autoWhiteBalance: Boolean = true,
    val kelvin: Int = 5600,
    val autoFocus: Boolean = true,
    val focusDistanceNorm: Float = 0.5f,
    val aeAfLocked: Boolean = false,
    val flashTorch: Boolean = false,
    val stabilizationMode: StabilizationMode = StabilizationMode.AUTO,
    val videoProfile: VideoProfile = VideoProfile.FHD_30
)

enum class VideoProfile(val label: String, val width: Int, val height: Int, val fps: Int) {
    UHD_30("4K 30", 3840, 2160, 30),
    FHD_60("1080 60", 1920, 1080, 60),
    FHD_30("1080 30", 1920, 1080, 30)
}

data class ResolvedVideoConfig(
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrate: Int,
    val orientationHintDeg: Int
)

/**
 * Direct Camera2 engine tailored for Android 14 devices such as Redmi Note 12 Pro 5G (IMX766).
 * Features:
 * - Dynamic preview stream geometry reporting (eliminates orientation/aspect stretch)
 * - Real Tap-to-Focus & Tap-to-Meter using MeteringRectangle
 * - Real Pinch-to-Zoom (CONTROL_ZOOM_RATIO on API 30+, SCALER_CROP_REGION fallback)
 * - Instant RAW/DNG toggle & session restoration after video recording
 * - Clean MediaRecorder path (Monitor-Only LUT) + SurfaceTexture feed for BakedVideoEncoder (Baked LUT)
 */
class Camera2Controller(private val context: Context) {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var previewSurfaceTexture: SurfaceTexture? = null
    private var jpegReader: ImageReader? = null
    private var rawReader: ImageReader? = null
    private var mediaRecorder: MediaRecorder? = null
    private var currentVideoFile: File? = null

    private var lastCaptureResult: TotalCaptureResult? = null
    private var pendingPhotoCallback: ((ByteArray?, Int) -> Unit)? = null
    private var pendingDngSaveCallback: ((DngCreator, android.media.Image) -> Unit)? = null

    private val _availableLenses = MutableStateFlow<List<CameraLensInfo>>(emptyList())
    val availableLenses: StateFlow<List<CameraLensInfo>> = _availableLenses

    private val _activeLens = MutableStateFlow<CameraLensInfo?>(null)
    val activeLens: StateFlow<CameraLensInfo?> = _activeLens

    private val _activePreviewSize = MutableStateFlow(Size(1920, 1080))
    val activePreviewSize: StateFlow<Size> = _activePreviewSize

    private val _isCameraLive = MutableStateFlow(false)
    val isCameraLive: StateFlow<Boolean> = _isCameraLive

    private val _isRecordingVideo = MutableStateFlow(false)
    val isRecordingVideo: StateFlow<Boolean> = _isRecordingVideo

    private val _zoomRatio = MutableStateFlow(1f)
    val zoomRatio: StateFlow<Float> = _zoomRatio

    private val _cameraError = MutableStateFlow<String?>(null)
    val cameraError: StateFlow<String?> = _cameraError

    private val isOpeningCamera = java.util.concurrent.atomic.AtomicBoolean(false)
    private var openCameraId: String? = null
    private var sessionRetryCount = 0
    private var lastMeteringRegions: Array<MeteringRectangle>? = null

    var manualSettings = ManualCameraSettings()
    var enableRawStream: Boolean = false
        private set

    var onFrameTelemetry: ((iso: Int, shutterDenom: Int) -> Unit)? = null

    init {
        probeLenses()
    }

    fun probeLenses() {
        try {
            val found = mutableListOf<CameraLensInfo>()
            for (id in cameraManager.cameraIdList) {
                val chars = cameraManager.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: continue
                val isFront = facing == CameraCharacteristics.LENS_FACING_FRONT
                val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 4.5f
                val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
                val supportsRaw = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
                val level = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
                val levelLabel = when (level) {
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                    else -> "LEGACY"
                }

                val isoRangeObj = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                val isoRange = if (isoRangeObj != null) isoRangeObj.lower..isoRangeObj.upper else 50..3200
                val expObj = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
                val shutterRange = if (expObj != null) expObj.lower..expObj.upper else 125_000L..250_000_000L
                val minFocus = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                val evComp = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
                val evStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.333f
                val evRange = if (evComp != null) evComp.lower..evComp.upper else -6..6
                val orientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90

                val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val videoSizes = map?.getOutputSizes(MediaRecorder::class.java) ?: emptyArray()
                val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG) ?: arrayOf(Size(1920, 1080))
                val maxPhoto = jpegSizes.maxByOrNull { it.width.toLong() * it.height.toLong() } ?: Size(1920, 1080)
                val supports4k = videoSizes.any { it.width >= 3840 && it.height >= 2160 }
                val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
                val supports60 = fpsRanges.any { it.upper >= 60 } &&
                    videoSizes.any { it.width >= 1920 && it.height >= 1080 }

                val maxZoom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.upper ?: 4f
                } else {
                    chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 4f
                }.coerceIn(1f, 10f)
                val activeRect = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
                val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
                val supportsOis = oisModes.contains(CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON)
                val eisModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
                val supportsEis = eisModes.contains(CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_ON)

                val label = when {
                    isFront -> "أمامية"
                    focal < 2.8f -> "0.6×"
                    focal > 7.0f -> "2×"
                    else -> "1×"
                }

                if (found.none { it.label == label && it.isFront == isFront }) {
                    found.add(
                        CameraLensInfo(
                            cameraId = id,
                            label = label,
                            isFront = isFront,
                            focalLengthMm = focal,
                            supportsRaw = supportsRaw,
                            hardwareLevelLabel = levelLabel,
                            isoRange = isoRange,
                            shutterRangeNs = shutterRange,
                            minFocusDistance = minFocus,
                            evRange = evRange,
                            evStep = evStep,
                            sensorOrientation = orientation,
                            supports4k30 = supports4k,
                            supports1080p60 = supports60,
                            maxPhotoSize = maxPhoto,
                            maxZoomRatio = maxZoom,
                            activeArraySize = activeRect,
                            supportsOis = supportsOis,
                            supportsEis = supportsEis
                        )
                    )
                }
            }
            val sorted = found.sortedWith(compareBy({ it.isFront }, { it.focalLengthMm }))
            _availableLenses.value = sorted
            if (_activeLens.value == null) {
                _activeLens.value = sorted.firstOrNull { !it.isFront && it.label == "1×" }
                    ?: sorted.firstOrNull()
            }
            AppLogger.i(
                "Camera2",
                "Probed ${sorted.size} lenses: " + sorted.joinToString { l ->
                    "${l.label}(id=${l.cameraId},${l.hardwareLevelLabel},RAW=${l.supportsRaw},OIS=${l.supportsOis},EIS=${l.supportsEis},4K=${l.supports4k30},60fps=${l.supports1080p60})"
                }
            )
        } catch (e: Exception) {
            AppLogger.e("Camera2Controller", "probeLenses failed", e)
            _cameraError.value = e.message
        }
    }

    private fun startBgThread() {
        if (bgThread == null) {
            bgThread = HandlerThread("CineLutCamera2").apply { start() }
            bgHandler = Handler(bgThread!!.looper)
        }
    }

    private fun stopBgThread() {
        bgThread?.quitSafely()
        try {
            bgThread?.join(500)
        } catch (_: InterruptedException) {
        }
        bgThread = null
        bgHandler = null
    }

    fun setRawEnabled(enabled: Boolean) {
        enableRawStream = enabled
        if (cameraDevice != null && !_isRecordingVideo.value) {
            // Immediately rebuild session so RAW DNG stream activates or frees cleanly
            createPreviewSession(enableRaw = enabled)
        }
    }

    fun setZoomRatio(ratio: Float) {
        val lens = _activeLens.value ?: return
        val clamped = ratio.coerceIn(1f, lens.maxZoomRatio)
        _zoomRatio.value = clamped
        applyRepeatingRequest()
    }

    fun focusAndMeterAt(normX: Float, normY: Float) {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val surface = previewSurface ?: return
        val lens = _activeLens.value ?: return
        val array = lens.activeArraySize ?: return

        // Map normalized screen coordinates (0..1) into sensor active array accounting for rotation
        val mapped = when (lens.sensorOrientation) {
            90 -> normY to (1f - normX)
            270 -> (1f - normY) to normX
            180 -> (1f - normX) to (1f - normY)
            else -> normX to normY
        }
        val mx = (mapped.first.coerceIn(0f, 1f) * array.width()).roundToInt() + array.left
        val my = (mapped.second.coerceIn(0f, 1f) * array.height()).roundToInt() + array.top
        val halfSize = max(80, min(array.width(), array.height()) / 12)
        val left = (mx - halfSize).coerceIn(array.left, array.right - halfSize)
        val top = (my - halfSize).coerceIn(array.top, array.bottom - halfSize)
        val rect = Rect(left, top, min(array.right, left + halfSize * 2), min(array.bottom, top + halfSize * 2))
        val metering = arrayOf(MeteringRectangle(rect, MeteringRectangle.METERING_WEIGHT_MAX))
        lastMeteringRegions = metering

        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            builder.addTarget(surface)
            applyManualParamsToBuilder(builder, lens)
            builder.set(CaptureRequest.CONTROL_AF_REGIONS, metering)
            builder.set(CaptureRequest.CONTROL_AE_REGIONS, metering)
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
            session.capture(builder.build(), null, bgHandler)
            // Keep metering regions & resume repeating preview
            applyRepeatingRequest(meteringRegions = metering)
        } catch (e: Exception) {
            AppLogger.w("Camera2Controller", "focusAndMeterAt failed", e)
        }
    }

    fun setAeAfLock(locked: Boolean) {
        manualSettings = manualSettings.copy(aeAfLocked = locked)
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val surface = previewSurface ?: return
        val lens = _activeLens.value ?: return

        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            builder.addTarget(surface)
            applyManualParamsToBuilder(builder, lens)
            lastMeteringRegions?.let {
                builder.set(CaptureRequest.CONTROL_AF_REGIONS, it)
                builder.set(CaptureRequest.CONTROL_AE_REGIONS, it)
            }
            if (manualSettings.autoFocus && lens.minFocusDistance > 0f) {
                builder.set(
                    CaptureRequest.CONTROL_AF_TRIGGER,
                    if (locked) CaptureRequest.CONTROL_AF_TRIGGER_START else CaptureRequest.CONTROL_AF_TRIGGER_CANCEL
                )
            }
            session.capture(builder.build(), null, bgHandler)
            applyRepeatingRequest(meteringRegions = lastMeteringRegions)
        } catch (e: Exception) {
            AppLogger.w("Camera2Controller", "setAeAfLock failed", e)
        }
    }

    fun getVideoOutputConfig(profile: VideoProfile): ResolvedVideoConfig {
        val lens = _activeLens.value
        val w = if (profile == VideoProfile.UHD_30 && lens?.supports4k30 != true) 1920 else profile.width
        val h = if (profile == VideoProfile.UHD_30 && lens?.supports4k30 != true) 1080 else profile.height
        val fps = if (profile == VideoProfile.FHD_60 && lens?.supports1080p60 != true) 30 else profile.fps
        val bitrate = if (w >= 3840) 32_000_000 else if (fps >= 60) 20_000_000 else 14_000_000
        return ResolvedVideoConfig(
            width = w,
            height = h,
            fps = fps,
            bitrate = bitrate,
            orientationHintDeg = lens?.let { getJpegOrientation(it) } ?: 90
        )
    }

    @SuppressLint("MissingPermission")
    fun openCamera(surfaceTexture: SurfaceTexture, lensOverride: CameraLensInfo? = null) {
        val lens = lensOverride ?: _activeLens.value ?: return
        // Prevent duplicate concurrent opens for the exact same lens + surface
        if ((isOpeningCamera.get() || cameraDevice != null) &&
            openCameraId == lens.cameraId &&
            previewSurfaceTexture === surfaceTexture
        ) {
            return
        }
        if (!isOpeningCamera.compareAndSet(false, true)) {
            return
        }

        startBgThread()
        previewSurfaceTexture = surfaceTexture
        _activeLens.value = lens
        openCameraId = lens.cameraId
        _zoomRatio.value = 1f
        lastMeteringRegions = null
        _cameraError.value = null

        closeSessionOnly()
        cameraDevice?.close()
        cameraDevice = null

        try {
            cameraManager.openCamera(
                lens.cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        isOpeningCamera.set(false)
                        sessionRetryCount = 0
                        cameraDevice = camera
                        createPreviewSession(enableRaw = enableRawStream)
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        AppLogger.w("Camera2Controller", "Camera disconnected: id=${camera.id}")
                        isOpeningCamera.set(false)
                        openCameraId = null
                        camera.close()
                        cameraDevice = null
                        _isCameraLive.value = false
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        AppLogger.e("Camera2Controller", "CameraDevice.onError id=${camera.id} code=$error")
                        isOpeningCamera.set(false)
                        openCameraId = null
                        camera.close()
                        cameraDevice = null
                        _isCameraLive.value = false
                        _cameraError.value = "Camera2 error ($error)"
                    }
                },
                bgHandler
            )
        } catch (e: Exception) {
            AppLogger.e("Camera2Controller", "openCamera failed", e)
            isOpeningCamera.set(false)
            openCameraId = null
            _isCameraLive.value = false
            _cameraError.value = e.message
        }
    }

    private fun pickBestPreviewSize(lens: CameraLensInfo): Size {
        return try {
            val chars = cameraManager.getCameraCharacteristics(lens.cameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(SurfaceTexture::class.java) ?: return Size(1920, 1080)
            // Prefer 16:9 1080p stream for best balance between sharpness & 60fps GL LUT speed
            val target = sizes
                .filter { it.width in 1280..1920 && it.height in 720..1440 }
                .sortedByDescending {
                    val ratio = it.width.toFloat() / it.height.toFloat()
                    val is169 = abs(ratio - (16f / 9f)) < 0.08f
                    val exact1080p = if (it.width == 1920 && it.height == 1080) 5_000_000L else 0L
                    (if (is169) 10_000_000L else 0L) + exact1080p + it.width.toLong() * it.height.toLong()
                }
                .firstOrNull()
            target ?: Size(1920, 1080)
        } catch (_: Exception) {
            Size(1920, 1080)
        }
    }

    private fun createPreviewSession(enableRaw: Boolean) {
        val device = cameraDevice ?: return
        val lens = _activeLens.value ?: return
        val st = previewSurfaceTexture ?: return

        try {
            closeSessionOnly()
            val previewSize = pickBestPreviewSize(lens)
            _activePreviewSize.value = previewSize
            st.setDefaultBufferSize(previewSize.width, previewSize.height)
            previewSurface = Surface(st)

            val targetPhoto = pickPhotoSize(lens.maxPhotoSize)
            jpegReader = ImageReader.newInstance(targetPhoto.width, targetPhoto.height, ImageFormat.JPEG, 2).apply {
                setOnImageAvailableListener({ reader ->
                    val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    try {
                        val buf = img.planes[0].buffer
                        val bytes = ByteArray(buf.remaining())
                        buf.get(bytes)
                        pendingPhotoCallback?.invoke(bytes, getJpegOrientation(lens))
                    } finally {
                        img.close()
                    }
                }, bgHandler)
            }

            val targets = mutableListOf(previewSurface!!, jpegReader!!.surface)

            if (enableRaw && lens.supportsRaw) {
                val chars = cameraManager.getCameraCharacteristics(lens.cameraId)
                val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val rawSize = map?.getOutputSizes(ImageFormat.RAW_SENSOR)?.maxByOrNull { it.width * it.height }
                if (rawSize != null) {
                    rawReader = ImageReader.newInstance(rawSize.width, rawSize.height, ImageFormat.RAW_SENSOR, 2).apply {
                        setOnImageAvailableListener({ reader ->
                            val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                            val res = lastCaptureResult
                            if (res != null && pendingDngSaveCallback != null) {
                                try {
                                    val creator = DngCreator(chars, res)
                                    pendingDngSaveCallback?.invoke(creator, img)
                                } catch (e: Exception) {
                                    AppLogger.w("Camera2Controller", "DngCreator failed", e)
                                    img.close()
                                }
                            } else {
                                img.close()
                            }
                        }, bgHandler)
                    }
                    targets.add(rawReader!!.surface)
                }
            }

            createManagedCaptureSession(
                device = device,
                targets = targets,
                callback = object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        sessionRetryCount = 0
                        captureSession = session
                        _isCameraLive.value = true
                        AppLogger.i("Camera2Controller", "Preview session configured lens=${lens.label} size=${previewSize.width}x${previewSize.height} raw=$enableRaw")
                        applyRepeatingRequest()
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        AppLogger.e("Camera2Controller", "Preview session onConfigureFailed lens=${lens.label} raw=$enableRaw retry=$sessionRetryCount")
                        if (sessionRetryCount < 1 && cameraDevice != null) {
                            sessionRetryCount++
                            bgHandler?.postDelayed({
                                if (cameraDevice != null && !_isRecordingVideo.value) {
                                    createPreviewSession(enableRaw = enableRaw)
                                }
                            }, 300L)
                        } else {
                            _isCameraLive.value = false
                            _cameraError.value = "تعذر تهيئة جلسة الكاميرا"
                        }
                    }
                }
            )
        } catch (e: Exception) {
            AppLogger.e("Camera2Controller", "createPreviewSession failed retry=$sessionRetryCount", e)
            if (sessionRetryCount < 1 && cameraDevice != null) {
                sessionRetryCount++
                bgHandler?.postDelayed({
                    if (cameraDevice != null && !_isRecordingVideo.value) {
                        createPreviewSession(enableRaw = enableRaw)
                    }
                }, 300L)
            } else {
                _isCameraLive.value = false
                _cameraError.value = e.message
            }
        }
    }

    private fun createManagedCaptureSession(
        device: CameraDevice,
        targets: List<Surface>,
        callback: CameraCaptureSession.StateCallback
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val outputConfigs = targets.map { OutputConfiguration(it) }
            val executor = Executor { cmd -> bgHandler?.post(cmd) ?: cmd.run() }
            val config = SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR,
                outputConfigs,
                executor,
                callback
            )
            device.createCaptureSession(config)
        } else {
            @Suppress("DEPRECATION")
            device.createCaptureSession(targets, callback, bgHandler)
        }
    }

    fun applyRepeatingRequest(meteringRegions: Array<MeteringRectangle>? = null) {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val surface = previewSurface ?: return
        val lens = _activeLens.value ?: return

        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            builder.addTarget(surface)
            applyManualParamsToBuilder(builder, lens)
            val regions = meteringRegions ?: lastMeteringRegions
            if (regions != null) {
                builder.set(CaptureRequest.CONTROL_AF_REGIONS, regions)
                builder.set(CaptureRequest.CONTROL_AE_REGIONS, regions)
            }

            session.setRepeatingRequest(
                builder.build(),
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult
                    ) {
                        lastCaptureResult = result
                        val iso = result.get(CaptureResult.SENSOR_SENSITIVITY)
                        val exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                        if (iso != null && exp != null && exp > 0L) {
                            val denom = (1_000_000_000.0 / exp.toDouble()).roundToInt().coerceAtLeast(1)
                            onFrameTelemetry?.invoke(iso, denom)
                        }
                    }
                },
                bgHandler
            )
        } catch (e: Exception) {
            AppLogger.w("Camera2Controller", "applyRepeatingRequest failed", e)
        }
    }

    private fun applyManualParamsToBuilder(
        builder: CaptureRequest.Builder,
        lens: CameraLensInfo,
        isVideoTemplate: Boolean = false
    ) {
        val s = manualSettings

        // Apply zoom ratio (API 30+ hardware zoom ratio, fallback to SCALER_CROP_REGION)
        val z = _zoomRatio.value.coerceIn(1f, lens.maxZoomRatio)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, z)
        } else if (z > 1.01f && lens.activeArraySize != null) {
            val arr = lens.activeArraySize
            val cropW = (arr.width() / z).roundToInt()
            val cropH = (arr.height() / z).roundToInt()
            val left = (arr.width() - cropW) / 2
            val top = (arr.height() - cropH) / 2
            builder.set(CaptureRequest.SCALER_CROP_REGION, Rect(left, top, left + cropW, top + cropH))
        }

        if (s.autoExposure) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            val compSteps = (s.evOffset / lens.evStep.coerceAtLeast(0.05f)).roundToInt()
                .coerceIn(lens.evRange.first, lens.evRange.last)
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, compSteps)
            builder.set(CaptureRequest.CONTROL_AE_LOCK, s.aeAfLocked)
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            builder.set(CaptureRequest.CONTROL_AE_LOCK, false)
            val iso = s.iso.coerceIn(lens.isoRange.first, lens.isoRange.last)
            val expNs = (1_000_000_000L / s.shutterDenom.coerceAtLeast(1))
                .coerceIn(lens.shutterRangeNs.first, lens.shutterRangeNs.last)
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, iso)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, expNs)
        }

        if (s.autoWhiteBalance) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
        } else {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, kelvinToRggb(s.kelvin))
        }

        if (s.autoFocus || lens.minFocusDistance <= 0f) {
            builder.set(
                CaptureRequest.CONTROL_AF_MODE,
                if (s.aeAfLocked && lens.minFocusDistance > 0f) {
                    CaptureRequest.CONTROL_AF_MODE_AUTO
                } else {
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                }
            )
        } else {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, s.focusDistanceNorm * lens.minFocusDistance)
        }

        // Optical (OIS) & Electronic (EIS) stabilization without MediaTek conflict:
        // In AUTO mode prefer OIS when available (zero FOV crop); only fall back to EIS on video templates.
        val wantOis = lens.supportsOis && (
            s.stabilizationMode == StabilizationMode.AUTO ||
                s.stabilizationMode == StabilizationMode.OIS
            )
        val wantEis = lens.supportsEis && isVideoTemplate && (
            s.stabilizationMode == StabilizationMode.EIS ||
                (s.stabilizationMode == StabilizationMode.AUTO && !lens.supportsOis)
            )
        if (lens.supportsOis) {
            builder.set(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                if (wantOis) CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                else CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF
            )
        }
        if (lens.supportsEis) {
            builder.set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                if (wantEis) CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
                else CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
        }

        builder.set(
            CaptureRequest.FLASH_MODE,
            if (s.flashTorch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
        )
    }

    fun capturePhoto(
        saveRaw: Boolean,
        onJpegReady: (ByteArray?, Int) -> Unit,
        onDngReady: ((DngCreator, android.media.Image) -> Unit)? = null
    ) {
        val device = cameraDevice ?: run { onJpegReady(null, 0); return }
        val session = captureSession ?: run { onJpegReady(null, 0); return }
        val lens = _activeLens.value ?: run { onJpegReady(null, 0); return }
        val jpegTarget = jpegReader?.surface ?: run { onJpegReady(null, 0); return }

        pendingPhotoCallback = onJpegReady
        pendingDngSaveCallback = onDngReady

        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
            builder.addTarget(jpegTarget)
            if (saveRaw && rawReader != null && lens.supportsRaw) {
                builder.addTarget(rawReader!!.surface)
            }
            applyManualParamsToBuilder(builder, lens)
            builder.set(CaptureRequest.JPEG_QUALITY, 94.toByte())
            builder.set(CaptureRequest.JPEG_ORIENTATION, getJpegOrientation(lens))
            session.capture(builder.build(), null, bgHandler)
        } catch (e: Exception) {
            AppLogger.e("Camera2Controller", "capturePhoto failed", e)
            _cameraError.value = e.message
            onJpegReady(null, 0)
        }
    }

    fun markBakedRecordingState(active: Boolean) {
        _isRecordingVideo.value = active
    }

    @SuppressLint("MissingPermission")
    fun startCleanVideoRecording(recordAudio: Boolean, profile: VideoProfile): File? {
        val device = cameraDevice ?: return null
        val lens = _activeLens.value ?: return null
        val st = previewSurfaceTexture ?: return null

        val outFile = MediaOutputHelper.createTempVideoFile(context)
        currentVideoFile = outFile
        val cfg = getVideoOutputConfig(profile)

        try {
            closeSessionOnly()
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            if (recordAudio) mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setOutputFile(outFile.absolutePath)
            mr.setVideoEncodingBitRate(cfg.bitrate)
            mr.setVideoFrameRate(cfg.fps)
            mr.setVideoSize(cfg.width, cfg.height)
            mr.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            if (recordAudio) {
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                mr.setAudioEncodingBitRate(128_000)
                mr.setAudioSamplingRate(48_000)
            }
            mr.setOrientationHint(cfg.orientationHintDeg)
            mr.prepare()
            mediaRecorder = mr

            previewSurface = Surface(st)
            val targets = listOf(previewSurface!!, mr.surface)

            createManagedCaptureSession(
                device = device,
                targets = targets,
                callback = object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        try {
                            val surf = previewSurface ?: return
                            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
                            builder.addTarget(surf)
                            builder.addTarget(mr.surface)
                            builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(cfg.fps, cfg.fps))
                            applyManualParamsToBuilder(builder, lens, isVideoTemplate = true)
                            session.setRepeatingRequest(builder.build(), null, bgHandler)
                            mr.start()
                            _isRecordingVideo.value = true
                        } catch (e: Exception) {
                            AppLogger.e("Camera2Controller", "startCleanVideoRecording session start failed", e)
                            _cameraError.value = e.message
                            _isRecordingVideo.value = false
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        AppLogger.e("Camera2Controller", "startCleanVideoRecording configure failed profile=${profile.label}")
                        _isRecordingVideo.value = false
                        _cameraError.value = "فشل بدء تسجيل الفيديو"
                    }
                }
            )
            return outFile
        } catch (e: Exception) {
            AppLogger.e("Camera2Controller", "startCleanVideoRecording failed", e)
            _cameraError.value = e.message
            mediaRecorder?.release()
            mediaRecorder = null
            createPreviewSession(enableRaw = enableRawStream)
            return null
        }
    }

    fun getCleanAudioAmplitude(): Float {
        return try {
            val amp = mediaRecorder?.maxAmplitude ?: return 0f
            if (amp <= 0) 0f else (kotlin.math.sqrt(amp.toDouble() / 32767.0)).toFloat().coerceIn(0f, 1f)
        } catch (_: Exception) {
            0f
        }
    }

    fun stopCleanVideoRecording(): File? {
        val file = currentVideoFile
        try { mediaRecorder?.stop() } catch (_: Exception) {}
        try {
            mediaRecorder?.reset()
            mediaRecorder?.release()
        } catch (_: Exception) {}
        mediaRecorder = null
        currentVideoFile = null
        _isRecordingVideo.value = false
        // Restore RAW stream flag instead of hardcoding false!
        createPreviewSession(enableRaw = enableRawStream)
        return file
    }

    private fun closeSessionOnly() {
        try { captureSession?.close() } catch (_: Exception) {}
        captureSession = null
        try { previewSurface?.release() } catch (_: Exception) {}
        previewSurface = null
        jpegReader?.close()
        jpegReader = null
        rawReader?.close()
        rawReader = null
    }

    fun closeCamera() {
        isOpeningCamera.set(false)
        openCameraId = null
        if (_isRecordingVideo.value && mediaRecorder != null) {
            stopCleanVideoRecording()
        }
        closeSessionOnly()
        cameraDevice?.close()
        cameraDevice = null
        _isCameraLive.value = false
        _isRecordingVideo.value = false
        stopBgThread()
    }

    private fun pickPhotoSize(maxSize: Size): Size {
        return if (maxSize.width > 4096) Size(4096, 3072) else maxSize
    }

    private fun getJpegOrientation(lens: CameraLensInfo): Int {
        val dm = context.getSystemService(DisplayManager::class.java)
        val rotation = dm?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        val deviceDeg = when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return if (lens.isFront) {
            (lens.sensorOrientation + deviceDeg) % 360
        } else {
            (lens.sensorOrientation - deviceDeg + 360) % 360
        }
    }

    private fun rotateBitmap(bmp: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bmp
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        val res = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        if (res != bmp) bmp.recycle()
        return res
    }

    /**
     * Decodes a JPEG byte array respecting EXIF orientation (handles MediaTek devices where
     * JPEG_ORIENTATION may already be applied physically OR written in EXIF header).
     */
    fun decodeJpegWithOrientation(bytes: ByteArray, fallbackRotationDeg: Int, maxSide: Int = 0): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val longest = max(bounds.outWidth, bounds.outHeight)
        var sample = 1
        if (maxSide > 0 && longest > maxSide) {
            while (longest / (sample * 2) >= maxSide) sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        // Check EXIF orientation tag if available; otherwise leave as encoded to avoid double-rotating
        val exifDeg = try {
            val exif = android.media.ExifInterface(java.io.ByteArrayInputStream(bytes))
            when (
                exif.getAttributeInt(
                    android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_UNDEFINED
                )
            ) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270
                android.media.ExifInterface.ORIENTATION_NORMAL -> 0
                else -> fallbackRotationDeg
            }
        } catch (_: Exception) {
            fallbackRotationDeg
        }
        return if (exifDeg != 0) rotateBitmap(bmp, exifDeg) else bmp
    }

    private fun kelvinToRggb(kelvin: Int): RggbChannelVector {
        val t = ((kelvin.coerceIn(2500, 8500) - 5500f) / 3000f)
        val rGain = (1.9f + t * 0.65f).coerceIn(1.0f, 3.0f)
        val bGain = (1.9f - t * 0.65f).coerceIn(1.0f, 3.0f)
        return RggbChannelVector(rGain, 1.0f, 1.0f, bGain)
    }

    companion object {
        val ISO_STEPS = listOf(50, 100, 200, 400, 800, 1600, 3200, 6400)
        val SHUTTER_DENOMS = listOf(8, 15, 25, 30, 50, 60, 100, 125, 250, 500, 1000, 2000, 4000)

        fun nearestShutterLabel(denom: Int): String =
            "1/${SHUTTER_DENOMS.minByOrNull { abs(it - denom) } ?: denom}"

        fun formatEv(ev: Float): String {
            val rounded = (ev * 10f).roundToInt() / 10f
            return if (rounded > 0f) "+%.1f".format(rounded) else "%.1f".format(rounded)
        }
    }
}
