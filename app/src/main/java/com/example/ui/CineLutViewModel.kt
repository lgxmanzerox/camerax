package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.camera.Camera2Controller
import com.example.camera.CameraLensInfo
import com.example.camera.ManualCameraSettings
import com.example.camera.MediaOutputHelper
import com.example.camera.StabilizationMode
import com.example.camera.VideoProfile
import com.example.data.AspectGuide
import com.example.data.CameraPrefs
import com.example.data.CineLutDatabase
import com.example.data.CineLutRepository
import com.example.data.FilmRecipeEntity
import com.example.data.GridMode
import com.example.data.ImportedLutEntity
import com.example.data.PeakingColor
import com.example.lut.FilmLook
import com.example.lut.GlRenderParams
import com.example.lut.LookCategory
import com.example.lut.LutCatalog
import com.example.lut.LutMath
import com.example.lut.RecipeAdjustments
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min

enum class AppScreen {
    CAMERA,
    LUT_LIBRARY,
    GALLERY_STUDIO,
    RECIPE_EDITOR,
    SETTINGS
}

enum class CaptureMode { PHOTO, VIDEO }

enum class ActiveDial { NONE, ISO, SHUTTER, EV, WB, FOCUS, INTENSITY }

enum class SelfTimerMode(val seconds: Int, val labelAr: String, val shortLabel: String) {
    OFF(0, "بدون", "OFF"),
    SEC_3(3, "3ث", "3s"),
    SEC_10(10, "10ث", "10s")
}

data class LutStripPayload(
    val lookId: String,
    val bitmap: Bitmap,
    val size: Int
)

data class MainUiState(
    val currentScreen: AppScreen = AppScreen.CAMERA,
    val captureMode: CaptureMode = CaptureMode.PHOTO,
    val activeDial: ActiveDial = ActiveDial.NONE,
    val activeCategory: LookCategory = LookCategory.ALL,
    val libraryCategory: LookCategory = LookCategory.ALL,
    val libraryQuery: String = "",
    val activeLook: FilmLook = LutCatalog.defaultLook,
    val adjustments: RecipeAdjustments = RecipeAdjustments(),
    val splitCompareEnabled: Boolean = false,
    val splitPosition: Float = 0.5f,
    val manualSettings: ManualCameraSettings = ManualCameraSettings(),
    val liveIso: Int = 400,
    val liveShutterDenom: Int = 50,
    val recordingSeconds: Int = 0,
    val selfTimerMode: SelfTimerMode = SelfTimerMode.OFF,
    val timerCountdown: Int = 0,
    val isProcessingCapture: Boolean = false,
    val lastSavedThumbnail: Bitmap? = null,
    val lastSavedUri: Uri? = null,
    val lastSavedMimeType: String = "image/jpeg",
    val isBakedVideoRecording: Boolean = false,
    val audioLevel: Float = 0f,
    val captureFlashToken: Int = 0,
    val histogramBins: FloatArray = FloatArray(40),
    val toastMessage: String? = null,
    // Gallery Studio state
    val studioBitmap: Bitmap? = null,
    val studioIsExporting: Boolean = false
)

class CineLutViewModel(application: Application) : AndroidViewModel(application) {

    private val db = CineLutDatabase.getInstance(application)
    val repository = CineLutRepository(application, db)
    val cameraController = Camera2Controller(application)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState

    val prefs: StateFlow<CameraPrefs> = repository.prefs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CameraPrefs())

    val savedRecipes: StateFlow<List<FilmRecipeEntity>> = repository.allRecipes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val importedLuts: StateFlow<List<ImportedLutEntity>> = repository.allImportedLuts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availableLenses: StateFlow<List<CameraLensInfo>> = cameraController.availableLenses
    val activeLens: StateFlow<CameraLensInfo?> = cameraController.activeLens
    val activePreviewSize: StateFlow<android.util.Size> = cameraController.activePreviewSize
    val zoomRatio: StateFlow<Float> = cameraController.zoomRatio
    val isCameraLive: StateFlow<Boolean> = cameraController.isCameraLive
    val isRecordingVideo: StateFlow<Boolean> = cameraController.isRecordingVideo

    val allLooks: StateFlow<List<FilmLook>> = combine(importedLuts, savedRecipes) { cubes, recipes ->
        val cubeLooks = cubes.map { it.toFilmLook() }
        val recipeLooks = recipes.map { it.toFilmLook(cubeLooks) }
        recipeLooks + cubeLooks + LutCatalog.allBuiltInLooks
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LutCatalog.allBuiltInLooks)

    private val _activeLutStrip = MutableStateFlow<LutStripPayload?>(null)
    val activeLutStrip: StateFlow<LutStripPayload?> = _activeLutStrip

    private val _referenceBitmap = MutableStateFlow<Bitmap?>(null)
    val referenceBitmap: StateFlow<Bitmap?> = _referenceBitmap

    private val _thumbnailCache = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val thumbnailCache: StateFlow<Map<String, Bitmap>> = _thumbnailCache

    private var lutJob: Job? = null
    private var lastBakedSig: Int = 0
    private var recordingTimerJob: Job? = null
    private var audioMeterJob: Job? = null
    private var selfTimerJob: Job? = null
    private var toastJob: Job? = null
    private var smallSampleThumb: Bitmap? = null
    private var restoredInitialLook = false

    init {
        // Load reference image once for instant GPU preview fallback & LUT thumbnails
        viewModelScope.launch(Dispatchers.IO) {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            val full = BitmapFactory.decodeResource(application.resources, R.drawable.img_lut_sample, opts)
            _referenceBitmap.value = full
            if (full != null) {
                val tw = 160
                val th = (tw * full.height / full.width.coerceAtLeast(1)).coerceAtLeast(90)
                smallSampleThumb = Bitmap.createScaledBitmap(full, tw, th, true)
                prewarmThumbnails(LutCatalog.allBuiltInLooks.take(12))
            }
        }

        // Restore last used look & stabilization mode from DataStore
        viewModelScope.launch {
            repository.prefs.collect { p ->
                if (!restoredInitialLook) {
                    restoredInitialLook = true
                    LutCatalog.findById(p.lastLookId)?.let { selectLook(it, persist = false) }
                        ?: selectLook(LutCatalog.defaultLook, persist = false)
                }
                if (_uiState.value.manualSettings.stabilizationMode != p.stabilizationMode) {
                    val updated = _uiState.value.manualSettings.copy(stabilizationMode = p.stabilizationMode)
                    _uiState.update { it.copy(manualSettings = updated) }
                    cameraController.manualSettings = updated
                    cameraController.applyRepeatingRequest()
                }
            }
        }

        // Feed live Camera2 telemetry into UI
        cameraController.onFrameTelemetry = { iso, denom ->
            val cur = _uiState.value
            if (kotlin.math.abs(cur.liveIso - iso) > 8 || kotlin.math.abs(cur.liveShutterDenom - denom) > 5) {
                _uiState.update { it.copy(liveIso = iso, liveShutterDenom = denom) }
            }
        }

        // Observe video recording state timer & clean audio VU meter
        viewModelScope.launch {
            isRecordingVideo.collect { recording ->
                if (recording) {
                    _uiState.update { it.copy(recordingSeconds = 0, audioLevel = 0f) }
                    recordingTimerJob?.cancel()
                    recordingTimerJob = viewModelScope.launch {
                        while (true) {
                            delay(1000L)
                            _uiState.update { it.copy(recordingSeconds = it.recordingSeconds + 1) }
                        }
                    }
                    audioMeterJob?.cancel()
                    audioMeterJob = viewModelScope.launch {
                        while (true) {
                            delay(80L)
                            if (!_uiState.value.isBakedVideoRecording && prefs.value.recordAudio) {
                                val amp = cameraController.getCleanAudioAmplitude()
                                _uiState.update { it.copy(audioLevel = amp) }
                            }
                        }
                    }
                } else {
                    recordingTimerJob?.cancel()
                    recordingTimerJob = null
                    audioMeterJob?.cancel()
                    audioMeterJob = null
                    _uiState.update { it.copy(audioLevel = 0f) }
                }
            }
        }
    }

    fun buildGlParams(p: CameraPrefs): GlRenderParams {
        val state = _uiState.value
        val look = state.activeLook
        val adj = state.adjustments
        val grain = (look.grainIntensity + adj.grainIntensity).coerceIn(0f, 1f)
        val halation = (look.halation + adj.halation).coerceIn(0f, 1f)
        return GlRenderParams(
            intensity = adj.intensity,
            exposureEv = adj.exposureEv,
            contrast = adj.contrast,
            highlights = adj.highlights,
            shadows = adj.shadows,
            saturation = adj.saturation,
            colorChrome = adj.colorChrome,
            wbRed = adj.wbRedShift,
            wbBlue = adj.wbBlueShift,
            fade = adj.fade,
            grainIntensity = grain,
            grainSize = if (adj.grainIntensity != 0f) adj.grainSize else look.grainSize,
            halation = halation,
            splitPos = if (state.splitCompareEnabled) state.splitPosition else -1f,
            focusPeaking = p.focusPeaking,
            peakingColor = p.peakingColor.rgb,
            showZebras = p.showZebras,
            showFalseColor = p.showFalseColor
        )
    }

    fun navigateTo(screen: AppScreen) {
        cancelSelfTimer()
        _uiState.update { it.copy(currentScreen = screen, activeDial = ActiveDial.NONE) }
        if (screen == AppScreen.LUT_LIBRARY) {
            prewarmThumbnails(allLooks.value)
        }
    }

    fun navigateBack() {
        cancelSelfTimer()
        _uiState.update {
            if (it.activeDial != ActiveDial.NONE && it.currentScreen == AppScreen.CAMERA) {
                it.copy(activeDial = ActiveDial.NONE)
            } else {
                it.copy(currentScreen = AppScreen.CAMERA)
            }
        }
    }

    fun setCaptureMode(mode: CaptureMode) {
        if (isRecordingVideo.value) return
        cancelSelfTimer()
        _uiState.update { it.copy(captureMode = mode) }
    }

    fun toggleDial(dial: ActiveDial) {
        _uiState.update {
            it.copy(activeDial = if (it.activeDial == dial) ActiveDial.NONE else dial)
        }
    }

    fun setCarouselCategory(cat: LookCategory) {
        _uiState.update { it.copy(activeCategory = cat) }
    }

    fun setLibraryCategory(cat: LookCategory) {
        _uiState.update { it.copy(libraryCategory = cat) }
    }

    fun setLibraryQuery(query: String) {
        _uiState.update { it.copy(libraryQuery = query) }
    }

    fun selectLook(look: FilmLook, persist: Boolean = true) {
        val recipeAdj = look.recipeDbId?.let { id ->
            savedRecipes.value.find { it.id == id }?.toAdjustments()
        }
        val adj = recipeAdj ?: RecipeAdjustments(
            intensity = 1f,
            grainSize = look.grainSize
        )
        _uiState.update { it.copy(activeLook = look, adjustments = adj) }
        if (persist && look.recipeDbId == null) {
            viewModelScope.launch { repository.saveLastLook(look.id) }
        }
        lastBakedSig = adj.bakedSignature()
        rebuildLutStrip(look, adj, debounceMs = 0L)
    }

    /** Changes the base film simulation inside the Recipe Studio without wiping current adjustments. */
    fun switchBaseLookPreservingEdits(newBase: FilmLook) {
        val cur = _uiState.value
        val nextLook = if (cur.activeLook.recipeDbId != null) {
            // Keep editing recipe metadata, just swap its underlying base look
            newBase.copy(
                id = cur.activeLook.id,
                name = cur.activeLook.name,
                shortCode = cur.activeLook.shortCode,
                recipeDbId = cur.activeLook.recipeDbId,
                baseLookId = newBase.id,
                category = LookCategory.USER_RECIPE
            )
        } else {
            newBase
        }
        val adj = cur.adjustments
        _uiState.update { it.copy(activeLook = nextLook) }
        lastBakedSig = adj.bakedSignature()
        rebuildLutStrip(nextLook, adj, debounceMs = 0L)
    }

    private fun rebuildLutStrip(look: FilmLook, adj: RecipeAdjustments, debounceMs: Long) {
        lutJob?.cancel()
        lutJob = viewModelScope.launch(Dispatchers.Default) {
            if (debounceMs > 0L) delay(debounceMs)
            val size = if (look.isCustomCube) 32 else LutMath.DEFAULT_LUT_SIZE
            val strip = LutMath.buildLutStripBitmap(look, size, recipeAdj = adj)
            _activeLutStrip.value = LutStripPayload(
                lookId = "${look.id}_${adj.bakedSignature()}",
                bitmap = strip,
                size = strip.height
            )
        }
    }

    fun updateAdjustments(transform: (RecipeAdjustments) -> RecipeAdjustments) {
        val updated = transform(_uiState.value.adjustments)
        _uiState.update { it.copy(adjustments = updated) }
        val sig = updated.bakedSignature()
        if (sig != lastBakedSig) {
            lastBakedSig = sig
            rebuildLutStrip(_uiState.value.activeLook, updated, debounceMs = 45L)
        }
    }

    fun resetAdjustments() {
        val look = _uiState.value.activeLook
        val adj = RecipeAdjustments(intensity = 1f, grainSize = look.grainSize)
        _uiState.update { it.copy(adjustments = adj) }
        lastBakedSig = adj.bakedSignature()
        rebuildLutStrip(look, adj, debounceMs = 0L)
        showToast("تمت إعادة ضبط الإعدادات اللونية")
    }

    fun toggleSplitCompare() {
        _uiState.update { it.copy(splitCompareEnabled = !it.splitCompareEnabled) }
    }

    fun setSplitPosition(pos: Float) {
        _uiState.update { it.copy(splitPosition = pos.coerceIn(0.05f, 0.95f)) }
    }

    fun updateManualSettings(transform: (ManualCameraSettings) -> ManualCameraSettings) {
        val updated = transform(_uiState.value.manualSettings)
        _uiState.update { it.copy(manualSettings = updated) }
        cameraController.manualSettings = updated
        cameraController.applyRepeatingRequest()
    }

    fun switchLens(lens: CameraLensInfo, surfaceTexture: android.graphics.SurfaceTexture?) {
        if (isRecordingVideo.value || surfaceTexture == null) return
        cameraController.openCamera(surfaceTexture, lens)
    }

    fun flipCamera(surfaceTexture: android.graphics.SurfaceTexture?) {
        if (isRecordingVideo.value || surfaceTexture == null) return
        val lenses = availableLenses.value
        val current = activeLens.value ?: return
        val target = if (current.isFront) {
            lenses.firstOrNull { !it.isFront && it.label == "1×" } ?: lenses.firstOrNull { !it.isFront }
        } else {
            lenses.firstOrNull { it.isFront }
        }
        if (target != null) {
            cameraController.openCamera(surfaceTexture, target)
        }
    }

    fun onHistogramUpdated(bins: FloatArray) {
        _uiState.update { it.copy(histogramBins = bins) }
    }

    // ---- Preferences ----
    fun toggleBakeLut() = viewModelScope.launch {
        val next = !prefs.value.bakeLutOnCapture
        repository.updateBakeLut(next)
        showToast(if (next) "وضع الحفظ: الفلتر مدمج في الصورة" else "وضع المعاينة فقط: حفظ الصورة الأصلية نظيفة")
    }
    fun toggleSaveRaw() = viewModelScope.launch {
        val next = !prefs.value.saveRawDng
        cameraController.setRawEnabled(next)
        repository.updateSaveRaw(next)
        showToast(if (next) "تم تفعيل حفظ RAW (DNG) فوراً" else "تم إيقاف RAW (DNG)")
    }

    fun setZoomRatio(zoom: Float) {
        cameraController.setZoomRatio(zoom)
    }

    fun focusAndMeterAt(normX: Float, normY: Float) {
        if (isCameraLive.value) {
            cameraController.focusAndMeterAt(normX, normY)
        }
    }
    fun toggleAeAfLock() {
        val next = !_uiState.value.manualSettings.aeAfLocked
        _uiState.update {
            it.copy(manualSettings = it.manualSettings.copy(aeAfLocked = next))
        }
        cameraController.setAeAfLock(next)
        showToast(if (next) "تم قفل التعريض والفوكس (AE/AF)" else "تم فك قفل AE/AF")
    }

    fun setStabilizationMode(mode: StabilizationMode) {
        viewModelScope.launch { repository.updateStabilizationMode(mode) }
        val updated = _uiState.value.manualSettings.copy(stabilizationMode = mode)
        _uiState.update { it.copy(manualSettings = updated) }
        cameraController.manualSettings = updated
        cameraController.applyRepeatingRequest()
        showToast("التثبيت: ${mode.labelAr}")
    }

    fun cycleSelfTimer() {
        val all = SelfTimerMode.entries
        val cur = _uiState.value.selfTimerMode
        val next = all[(all.indexOf(cur) + 1) % all.size]
        cancelSelfTimer()
        _uiState.update { it.copy(selfTimerMode = next) }
        showToast(if (next == SelfTimerMode.OFF) "المؤقت الذاتي: إيقاف" else "المؤقت الذاتي: ${next.labelAr}")
    }

    fun cancelSelfTimer() {
        selfTimerJob?.cancel()
        selfTimerJob = null
        if (_uiState.value.timerCountdown != 0) {
            _uiState.update { it.copy(timerCountdown = 0) }
        }
    }

    fun toggleRecordAudio() = viewModelScope.launch { repository.updateRecordAudio(!prefs.value.recordAudio) }
    fun toggleHistogram() = viewModelScope.launch { repository.updateShowHistogram(!prefs.value.showHistogram) }
    fun toggleLeveler() = viewModelScope.launch { repository.updateShowLeveler(!prefs.value.showLeveler) }
    fun toggleFocusPeaking() = viewModelScope.launch { repository.updateFocusPeaking(!prefs.value.focusPeaking) }
    fun setPeakingColor(c: PeakingColor) = viewModelScope.launch { repository.updatePeakingColor(c) }
    fun toggleZebras() = viewModelScope.launch {
        val next = !prefs.value.showZebras
        repository.updateShowZebras(next)
        if (next && prefs.value.showFalseColor) {
            repository.updateShowFalseColor(false)
        }
    }

    fun toggleFalseColor() = viewModelScope.launch {
        val next = !prefs.value.showFalseColor
        repository.updateShowFalseColor(next)
        if (next && prefs.value.showZebras) {
            repository.updateShowZebras(false)
        }
    }
    fun setGridMode(g: GridMode) = viewModelScope.launch { repository.updateGridMode(g) }
    fun setAspectGuide(a: AspectGuide) = viewModelScope.launch { repository.updateAspectGuide(a) }
    fun setVideoProfile(profile: VideoProfile) {
        updateManualSettings { it.copy(videoProfile = profile) }
    }

    // ---- Save / Update / Delete Custom Recipe & Export .cube ----
    fun saveCurrentAsRecipe(name: String, overwriteId: Long? = null) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val look = _uiState.value.activeLook
        val adj = _uiState.value.adjustments
        val baseId = look.baseLookId ?: look.id
        viewModelScope.launch {
            val entity = FilmRecipeEntity(
                id = overwriteId ?: 0L,
                name = clean,
                baseLookId = baseId,
                intensity = adj.intensity,
                exposureEv = adj.exposureEv,
                contrast = adj.contrast,
                highlights = adj.highlights,
                shadows = adj.shadows,
                saturation = adj.saturation,
                colorChrome = adj.colorChrome,
                wbRedShift = adj.wbRedShift,
                wbBlueShift = adj.wbBlueShift,
                fade = adj.fade,
                grainIntensity = adj.grainIntensity,
                grainSize = adj.grainSize,
                halation = adj.halation,
                temperature = adj.temperature,
                tint = adj.tint,
                vibrance = adj.vibrance,
                colorChromeBlue = adj.colorChromeBlue,
                shoulderRoll = adj.shoulderRoll,
                shadowHue = adj.shadowHue,
                shadowSat = adj.shadowSat,
                highlightHue = adj.highlightHue,
                highlightSat = adj.highlightSat,
                hslSerialized = adj.hueBands.serialize()
            )
            val savedId = repository.saveRecipe(entity)
            if (overwriteId != null) {
                showToast("تم تحديث الوصفة «$clean»")
            } else {
                val newLook = entity.copy(id = savedId).toFilmLook(
                    importedLuts.value.map { it.toFilmLook() }
                )
                _uiState.update { it.copy(activeLook = newLook) }
                showToast("تم حفظ الوصفة «$clean»")
            }
        }
    }

    fun exportCurrentRecipeAsCube(exportTitle: String? = null, onDone: (Uri?, String?) -> Unit = { _, _ -> }) {
        val ctx = getApplication<Application>()
        val look = _uiState.value.activeLook
        val adj = _uiState.value.adjustments
        val title = exportTitle?.trim().takeUnless { it.isNullOrEmpty() } ?: "${look.name} Recipe"
        viewModelScope.launch {
            showToast("جارٍ توليد ملف .cube بدقة 33×33×33...")
            val cubeData = withContext(Dispatchers.Default) {
                LutMath.buildExportCubeTable(title = title, look = look, adj = adj, exportSize = 33)
            }
            val (uri, filename) = MediaOutputHelper.saveCubeToDownloads(ctx, title) { out ->
                com.example.lut.CubeLutExporter.writeToStream(cubeData, out)
            }
            if (uri != null) {
                showToast("تم تصدير $filename في Downloads/CineLUT")
            } else {
                showToast("تعذر تصدير ملف .cube")
            }
            onDone(uri, filename)
        }
    }

    fun deleteRecipe(id: Long) {
        viewModelScope.launch {
            repository.deleteRecipe(id)
            if (_uiState.value.activeLook.recipeDbId == id) {
                selectLook(LutCatalog.defaultLook)
            }
            showToast("تم حذف الوصفة")
        }
    }

    // ---- Import / Delete .cube 3D LUT ----
    fun importCubeFile(uri: Uri, fallbackName: String) {
        viewModelScope.launch {
            val result = repository.importCubeLut(uri, fallbackName)
            result.onSuccess { entity ->
                val look = entity.toFilmLook()
                selectLook(look)
                requestThumbnail(look)
                showToast("تم استيراد LUT: ${entity.name}")
            }.onFailure { err ->
                showToast(err.message ?: "تعذر قراءة ملف .cube")
            }
        }
    }

    fun deleteImportedLut(entity: ImportedLutEntity) {
        viewModelScope.launch {
            repository.deleteImportedLut(entity)
            if (_uiState.value.activeLook.id == "cube_${entity.id}") {
                selectLook(LutCatalog.defaultLook)
            }
            showToast("تم حذف ملف LUT")
        }
    }

    // ---- Photo Capture (with optional self-timer countdown) ----
    fun capturePhoto(fallbackSnapshotProvider: (((Bitmap) -> Unit) -> Unit)? = null) {
        if (_uiState.value.isProcessingCapture) return
        if (_uiState.value.timerCountdown > 0) {
            cancelSelfTimer()
            showToast("تم إلغاء المؤقت")
            return
        }
        val timerSec = _uiState.value.selfTimerMode.seconds
        if (timerSec > 0) {
            selfTimerJob = viewModelScope.launch {
                val tone = try {
                    ToneGenerator(AudioManager.STREAM_MUSIC, 65)
                } catch (_: Exception) {
                    null
                }
                try {
                    for (rem in timerSec downTo 1) {
                        _uiState.update { it.copy(timerCountdown = rem) }
                        try {
                            tone?.startTone(
                                if (rem == 1) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP,
                                if (rem == 1) 180 else 90
                            )
                        } catch (_: Exception) {
                        }
                        delay(1000L)
                    }
                } finally {
                    try { tone?.release() } catch (_: Exception) {}
                }
                _uiState.update { it.copy(timerCountdown = 0) }
                selfTimerJob = null
                executePhotoCapture(fallbackSnapshotProvider)
            }
        } else {
            executePhotoCapture(fallbackSnapshotProvider)
        }
    }

    private fun executePhotoCapture(fallbackSnapshotProvider: (((Bitmap) -> Unit) -> Unit)? = null) {
        if (_uiState.value.isProcessingCapture) return
        _uiState.update { it.copy(isProcessingCapture = true, captureFlashToken = it.captureFlashToken + 1) }

        val ctx = getApplication<Application>()
        val look = _uiState.value.activeLook
        val adj = _uiState.value.adjustments
        val bake = prefs.value.bakeLutOnCapture
        val saveRaw = prefs.value.saveRawDng && (activeLens.value?.supportsRaw == true)

        if (isCameraLive.value) {
            cameraController.capturePhoto(
                saveRaw = saveRaw,
                onJpegReady = { bmp ->
                    viewModelScope.launch {
                        if (bmp != null) {
                            val finalBmp = if (bake) LutMath.applyLookToBitmap(bmp, look, adj) else bmp
                            val uri = MediaOutputHelper.saveJpegToGallery(ctx, finalBmp, look.shortCode)
                            val thumb = createMiniThumb(finalBmp)
                            if (finalBmp !== bmp) bmp.recycle()
                            _uiState.update {
                                it.copy(
                                    isProcessingCapture = false,
                                    lastSavedThumbnail = thumb,
                                    lastSavedUri = uri ?: it.lastSavedUri,
                                    lastSavedMimeType = "image/jpeg"
                                )
                            }
                            showToast(
                                when {
                                    uri == null -> "تعذر حفظ الصورة"
                                    saveRaw -> ctx.getString(R.string.saved_photo_raw_toast)
                                    else -> ctx.getString(R.string.saved_photo_toast)
                                }
                            )
                        } else {
                            _uiState.update { it.copy(isProcessingCapture = false) }
                            showToast("فشل التقاط الصورة")
                        }
                    }
                },
                onDngReady = { creator, image ->
                    viewModelScope.launch {
                        try {
                            MediaOutputHelper.saveDngBytesToGallery(ctx) { out ->
                                creator.writeImage(out, image)
                            }
                        } finally {
                            image.close()
                            creator.close()
                        }
                    }
                }
            )
        } else {
            viewModelScope.launch {
                val src = _referenceBitmap.value
                if (src != null) {
                    val out = if (bake) LutMath.applyLookToBitmap(src, look, adj) else src
                    val uri = MediaOutputHelper.saveJpegToGallery(ctx, out, look.shortCode)
                    val thumb = createMiniThumb(out)
                    _uiState.update {
                        it.copy(
                            isProcessingCapture = false,
                            lastSavedThumbnail = thumb,
                            lastSavedUri = uri ?: it.lastSavedUri,
                            lastSavedMimeType = "image/jpeg"
                        )
                    }
                    showToast(if (uri != null) "تم حفظ لقطة المعاينة (${look.shortCode})" else "تعذر الحفظ")
                } else if (fallbackSnapshotProvider != null) {
                    fallbackSnapshotProvider { bmp ->
                        viewModelScope.launch {
                            val uri = MediaOutputHelper.saveJpegToGallery(ctx, bmp, look.shortCode)
                            _uiState.update {
                                it.copy(
                                    isProcessingCapture = false,
                                    lastSavedThumbnail = createMiniThumb(bmp),
                                    lastSavedUri = uri ?: it.lastSavedUri,
                                    lastSavedMimeType = "image/jpeg"
                                )
                            }
                            showToast(ctx.getString(R.string.saved_photo_toast))
                        }
                    }
                } else {
                    _uiState.update { it.copy(isProcessingCapture = false) }
                }
            }
        }
    }

    // ---- Video Recording (TRUE Baked-LUT GPU Encoding OR Clean Monitor-Only!) ----
    fun toggleVideoRecording(glView: com.example.lut.LutGlView? = null) {
        if (!isCameraLive.value) {
            showToast("شغّل الكاميرا الحقيقية أولاً لتسجيل الفيديو")
            return
        }
        val ctx = getApplication<Application>()

        if (isRecordingVideo.value) {
            if (_uiState.value.isBakedVideoRecording && glView != null) {
                cameraController.markBakedRecordingState(false)
                _uiState.update { it.copy(isBakedVideoRecording = false) }
                glView.stopBakedVideoEncoding { file ->
                    if (file != null) {
                        viewModelScope.launch {
                            val uri = MediaOutputHelper.publishVideoToGallery(ctx, file)
                            _uiState.update {
                                if (uri != null) it.copy(lastSavedUri = uri, lastSavedMimeType = "video/mp4") else it
                            }
                            showToast(if (uri != null) "تم حفظ الفيديو مع الفلتر مدمجاً!" else "تعذر حفظ الفيديو")
                        }
                    }
                }
            } else {
                val file = cameraController.stopCleanVideoRecording()
                if (file != null) {
                    viewModelScope.launch {
                        val uri = MediaOutputHelper.publishVideoToGallery(ctx, file)
                        _uiState.update {
                            if (uri != null) it.copy(lastSavedUri = uri, lastSavedMimeType = "video/mp4") else it
                        }
                        showToast(if (uri != null) ctx.getString(R.string.saved_video_toast) else "تعذر حفظ الفيديو")
                    }
                }
            }
            return
        }

        val profile = _uiState.value.manualSettings.videoProfile
        val bake = prefs.value.bakeLutOnCapture
        if (bake && glView != null) {
            val outFile = MediaOutputHelper.createTempVideoFile(ctx)
            val cfg = cameraController.getVideoOutputConfig(profile)
            // Keep preview/encode dimensions crisp & matching device orientation
            val encW = if (cfg.orientationHintDeg == 90 || cfg.orientationHintDeg == 270) {
                min(cfg.height, 1080)
            } else {
                min(cfg.width, 1920)
            }
            val encH = if (cfg.orientationHintDeg == 90 || cfg.orientationHintDeg == 270) {
                min(cfg.width, 1920)
            } else {
                min(cfg.height, 1080)
            }
            glView.startBakedVideoEncoding(
                outputFile = outFile,
                width = encW,
                height = encH,
                fps = cfg.fps.coerceAtMost(30),
                bitrate = 18_000_000,
                orientationHintDeg = 0,
                recordAudio = prefs.value.recordAudio,
                onAudioLevel = { lvl ->
                    _uiState.update { it.copy(audioLevel = lvl) }
                }
            ) { ok ->
                viewModelScope.launch {
                    if (ok) {
                        cameraController.markBakedRecordingState(true)
                        _uiState.update { it.copy(isBakedVideoRecording = true) }
                        showToast("تسجيل فيديو بالفلتر مدمجاً (GPU LUT)")
                    } else {
                        // Graceful fallback to clean MediaRecorder if encoder rejects codec surface
                        cameraController.startCleanVideoRecording(prefs.value.recordAudio, profile)
                        showToast("تم التبديل للتسجيل النظيف (معاينة LUT حية)")
                    }
                }
            }
        } else {
            val started = cameraController.startCleanVideoRecording(prefs.value.recordAudio, profile)
            if (started != null) {
                showToast("تسجيل فيديو نظيف (معاينة LUT فقط)")
            }
        }
    }

    // ---- Gallery Studio ----
    fun loadStudioPhoto(uri: Uri, navigateToStudio: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val ctx = getApplication<Application>()
                val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val source = ImageDecoder.createSource(ctx.contentResolver, uri)
                    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val maxSide = 1800
                        val largest = maxOf(info.size.width, info.size.height)
                        if (largest > maxSide) {
                            val scale = maxSide.toFloat() / largest
                            decoder.setTargetSize(
                                (info.size.width * scale).toInt().coerceAtLeast(1),
                                (info.size.height * scale).toInt().coerceAtLeast(1)
                            )
                        }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Media.getBitmap(ctx.contentResolver, uri)
                }
                val mutable = if (raw.config == Bitmap.Config.ARGB_8888) raw
                else raw.copy(Bitmap.Config.ARGB_8888, false)
                _uiState.update {
                    it.copy(
                        studioBitmap = mutable,
                        currentScreen = if (navigateToStudio) AppScreen.GALLERY_STUDIO else it.currentScreen
                    )
                }
            } catch (_: Exception) {
                showToast("تعذر تحميل الصورة المختارة")
            }
        }
    }

    fun exportStudioPhoto() {
        val src = _uiState.value.studioBitmap ?: _referenceBitmap.value ?: return
        if (_uiState.value.studioIsExporting) return
        _uiState.update { it.copy(studioIsExporting = true) }
        val ctx = getApplication<Application>()
        val look = _uiState.value.activeLook
        val adj = _uiState.value.adjustments
        viewModelScope.launch {
            val graded = LutMath.applyLookToBitmap(src, look, adj)
            val uri = MediaOutputHelper.saveJpegToGallery(ctx, graded, "STUDIO_${look.shortCode}", 96)
            val thumb = createMiniThumb(graded)
            if (graded !== src) graded.recycle()
            _uiState.update { it.copy(studioIsExporting = false, lastSavedThumbnail = thumb) }
            showToast(if (uri != null) "تم تصدير الصورة المعدّلة بدقة كاملة" else "فشل التصدير")
        }
    }

    fun requestThumbnail(look: FilmLook) {
        if (_thumbnailCache.value.containsKey(look.id)) return
        val base = smallSampleThumb ?: return
        viewModelScope.launch(Dispatchers.Default) {
            if (_thumbnailCache.value.containsKey(look.id)) return@launch
            val rendered = LutMath.applyLookToThumbnailSync(base, look)
            _thumbnailCache.update { it + (look.id to rendered) }
        }
    }

    private fun prewarmThumbnails(looks: List<FilmLook>) {
        val base = smallSampleThumb ?: return
        viewModelScope.launch(Dispatchers.Default) {
            for (look in looks) {
                if (!_thumbnailCache.value.containsKey(look.id)) {
                    val rendered = LutMath.applyLookToThumbnailSync(base, look)
                    _thumbnailCache.update { it + (look.id to rendered) }
                }
            }
        }
    }

    private fun createMiniThumb(src: Bitmap): Bitmap {
        val side = min(src.width, src.height)
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        val sq = Bitmap.createBitmap(src, x, y, side, side)
        val scaled = Bitmap.createScaledBitmap(sq, 96, 96, true)
        if (scaled !== sq) sq.recycle()
        return scaled
    }

    fun showToast(msg: String) {
        toastJob?.cancel()
        _uiState.update { it.copy(toastMessage = msg) }
        toastJob = viewModelScope.launch {
            delay(2600L)
            _uiState.update { it.copy(toastMessage = null) }
        }
    }

    override fun onCleared() {
        cancelSelfTimer()
        cameraController.closeCamera()
        super.onCleared()
    }
}
