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
import com.example.data.FilterListEntity
import com.example.data.GridMode
import com.example.data.ImportedLutEntity
import com.example.data.PeakingColor
import com.example.data.ProcessingEngine
import com.example.lut.CubeLutExporter
import com.example.lut.FilmLook
import com.example.lut.GlRenderParams
import com.example.lut.GpuPhotoBaker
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
    val activeListId: Long? = null,
    val libraryCategory: LookCategory = LookCategory.ALL,
    val libraryListId: Long? = null,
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
    val isSavingInBackground: Boolean = false,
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
    val studioPhotoUri: Uri? = null,
    val studioIsLoading: Boolean = false,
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

    val filterLists: StateFlow<List<FilterListEntity>> = repository.allLists
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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
        listOf(LutCatalog.neutralLook) + recipeLooks + cubeLooks
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), listOf(LutCatalog.neutralLook))

    private val _capturedPhotos = MutableStateFlow<List<MediaOutputHelper.CapturedPhotoItem>>(emptyList())
    val capturedPhotos: StateFlow<List<MediaOutputHelper.CapturedPhotoItem>> = _capturedPhotos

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
        viewModelScope.launch(Dispatchers.IO) {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            val full = BitmapFactory.decodeResource(application.resources, R.drawable.img_lut_sample, opts)
            _referenceBitmap.value = full
            if (full != null) {
                val tw = 160
                val th = (tw * full.height / full.width.coerceAtLeast(1)).coerceAtLeast(90)
                smallSampleThumb = Bitmap.createScaledBitmap(full, tw, th, true)
                prewarmThumbnails(allLooks.value)
            }
            refreshCapturedPhotos()
        }

        // Restore last used look (from neutral, imported cubes, or recipes) & stabilization mode
        viewModelScope.launch {
            combine(repository.prefs, allLooks) { p, looks -> p to looks }.collect { (p, looks) ->
                if (!restoredInitialLook && (looks.size > 1 || p.lastLookId == LutCatalog.ORIGINAL_ID || p.lastLookId == "cine_rec709")) {
                    restoredInitialLook = true
                    val found = looks.find { it.id == p.lastLookId } ?: LutCatalog.neutralLook
                    selectLook(found, persist = false)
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

    fun refreshCapturedPhotos(autoLoadLatestIntoStudio: Boolean = false) {
        viewModelScope.launch {
            val list = MediaOutputHelper.queryOwnCapturedPhotos(getApplication())
            _capturedPhotos.value = list
            if (autoLoadLatestIntoStudio && _uiState.value.studioBitmap == null) {
                val targetUri = _uiState.value.lastSavedUri?.takeIf { _uiState.value.lastSavedMimeType.startsWith("image/") }
                    ?: list.firstOrNull()?.uri
                if (targetUri != null) {
                    loadStudioPhoto(targetUri, navigateToStudio = false)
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
        when (screen) {
            AppScreen.LUT_LIBRARY -> prewarmThumbnails(allLooks.value)
            AppScreen.GALLERY_STUDIO -> refreshCapturedPhotos(autoLoadLatestIntoStudio = true)
            else -> Unit
        }
    }

    fun openNewRecipeBuilder() {
        selectLook(LutCatalog.neutralLook, persist = false)
        navigateTo(AppScreen.RECIPE_EDITOR)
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

    fun setCarouselListFilter(listId: Long?) {
        _uiState.update { it.copy(activeListId = listId, activeCategory = LookCategory.ALL) }
    }

    fun setLibraryCategory(cat: LookCategory) {
        _uiState.update { it.copy(libraryCategory = cat, libraryListId = null) }
    }

    fun setLibraryListFilter(listId: Long?) {
        _uiState.update { it.copy(libraryListId = listId, libraryCategory = LookCategory.ALL) }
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
        if (persist) {
            viewModelScope.launch { repository.saveLastLook(look.id) }
        }
        lastBakedSig = adj.bakedSignature()
        rebuildLutStrip(look, adj, debounceMs = 0L)
    }

    fun switchBaseLookPreservingEdits(newBase: FilmLook) {
        val cur = _uiState.value
        val nextLook = if (cur.activeLook.recipeDbId != null) {
            newBase.copy(
                id = cur.activeLook.id,
                name = cur.activeLook.name,
                shortCode = cur.activeLook.shortCode,
                recipeDbId = cur.activeLook.recipeDbId,
                baseLookId = newBase.id,
                category = LookCategory.USER_RECIPE,
                listId = cur.activeLook.listId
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

    fun setProcessingEngine(engine: ProcessingEngine) = viewModelScope.launch {
        repository.updateProcessingEngine(engine)
        showToast(
            if (engine == ProcessingEngine.GPU) "محرك معالجة الصور: GPU (سريع مع بديل CPU تلقائي)"
            else "محرك معالجة الصور: CPU (احتياطي)"
        )
    }

    private suspend fun bakeBitmapWithSelectedEngine(
        source: Bitmap,
        look: FilmLook,
        adj: RecipeAdjustments
    ): Bitmap = withContext(Dispatchers.Default) {
        if (prefs.value.processingEngine == ProcessingEngine.GPU) {
            val gpuBaked = GpuPhotoBaker.applyLook(source, look, adj)
            if (gpuBaked != null) return@withContext gpuBaked
        }
        val target = if (source.isMutable && source.config == Bitmap.Config.ARGB_8888) {
            source
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }
        LutMath.applyLookToBitmap(target, look, adj)
    }

    fun toggleSaveRaw() = viewModelScope.launch {
        val next = !prefs.value.saveRawDng
        cameraController.setRawEnabled(next)
        repository.updateSaveRaw(next)
        showToast(if (next) "تم تفعيل حفظ RAW (DNG) فوراً" else "تم إيقاف RAW (DNG)")
    }

    fun setZoomRatio(zoom: Float) = cameraController.setZoomRatio(zoom)

    fun focusAndMeterAt(normX: Float, normY: Float) {
        if (isCameraLive.value) cameraController.focusAndMeterAt(normX, normY)
    }

    fun toggleAeAfLock() {
        val next = !_uiState.value.manualSettings.aeAfLocked
        _uiState.update { it.copy(manualSettings = it.manualSettings.copy(aeAfLocked = next)) }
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
        if (_uiState.value.timerCountdown != 0) _uiState.update { it.copy(timerCountdown = 0) }
    }

    fun toggleRecordAudio() = viewModelScope.launch { repository.updateRecordAudio(!prefs.value.recordAudio) }
    fun toggleHistogram() = viewModelScope.launch { repository.updateShowHistogram(!prefs.value.showHistogram) }
    fun toggleLeveler() = viewModelScope.launch { repository.updateShowLeveler(!prefs.value.showLeveler) }
    fun toggleFocusPeaking() = viewModelScope.launch { repository.updateFocusPeaking(!prefs.value.focusPeaking) }
    fun setPeakingColor(c: PeakingColor) = viewModelScope.launch { repository.updatePeakingColor(c) }
    fun toggleZebras() = viewModelScope.launch {
        val next = !prefs.value.showZebras
        repository.updateShowZebras(next)
        if (next && prefs.value.showFalseColor) repository.updateShowFalseColor(false)
    }

    fun toggleFalseColor() = viewModelScope.launch {
        val next = !prefs.value.showFalseColor
        repository.updateShowFalseColor(next)
        if (next && prefs.value.showZebras) repository.updateShowZebras(false)
    }

    fun setGridMode(g: GridMode) = viewModelScope.launch { repository.updateGridMode(g) }
    fun setAspectGuide(a: AspectGuide) = viewModelScope.launch { repository.updateAspectGuide(a) }
    fun setVideoProfile(profile: VideoProfile) = updateManualSettings { it.copy(videoProfile = profile) }

    // ---- Custom Filter Lists ----
    fun createFilterList(name: String, colorHex: Long, onCreated: ((Long) -> Unit)? = null) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val id = repository.createFilterList(clean, colorHex)
            showToast("تم إنشاء قائمة «$clean»")
            onCreated?.invoke(id)
        }
    }

    fun renameFilterList(id: Long, name: String, colorHex: Long) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            repository.renameFilterList(id, clean, colorHex)
            showToast("تم تحديث القائمة «$clean»")
        }
    }

    fun deleteFilterList(id: Long) {
        viewModelScope.launch {
            repository.deleteFilterList(id)
            if (_uiState.value.activeListId == id) _uiState.update { it.copy(activeListId = null) }
            if (_uiState.value.libraryListId == id) _uiState.update { it.copy(libraryListId = null) }
            showToast("تم حذف القائمة وبقيت الفلاتر في «الكل»")
        }
    }

    fun moveLookToList(look: FilmLook, listId: Long?) {
        viewModelScope.launch {
            when {
                look.recipeDbId != null -> repository.moveRecipeToList(look.recipeDbId, listId)
                look.cubeDbId != null -> repository.moveLutToList(look.cubeDbId, listId)
                else -> return@launch
            }
            if (_uiState.value.activeLook.id == look.id) {
                _uiState.update { it.copy(activeLook = it.activeLook.copy(listId = listId)) }
            }
            val listName = if (listId == null) "بدون قائمة" else filterLists.value.find { it.id == listId }?.name ?: "القائمة"
            showToast("نُقل «${look.name}» إلى $listName")
        }
    }

    // ---- Save / Update / Delete Custom Recipe & Export .cube ----
    fun saveCurrentAsRecipe(name: String, overwriteId: Long? = null, listId: Long? = null) {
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
                hslSerialized = adj.hueBands.serialize(),
                listId = listId
            )
            val savedId = repository.saveRecipe(entity)
            val newLook = entity.copy(id = savedId).toFilmLook(
                importedLuts.value.map { it.toFilmLook() }
            )
            _uiState.update { it.copy(activeLook = newLook) }
            requestThumbnail(newLook)
            showToast(if (overwriteId != null) "تم تحديث الوصفة «$clean»" else "تم حفظ الوصفة «$clean»")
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
                CubeLutExporter.writeToStream(cubeData, out)
            }
            showToast(if (uri != null) "تم تصدير $filename في Downloads/CineLUT" else "تعذر تصدير ملف .cube")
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

    // ---- Import / Delete .cube 3D LUT (single or batch) ----
    fun importCubeFile(uri: Uri, fallbackName: String, targetListId: Long? = null) {
        importMultipleCubeFiles(listOf(uri to fallbackName), targetListId)
    }

    fun importMultipleCubeFiles(items: List<Pair<Uri, String>>, targetListId: Long? = null) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            var okCount = 0
            var lastLook: FilmLook? = null
            var lastError: String? = null
            for ((uri, fallbackName) in items) {
                val res = repository.importCubeLut(uri, fallbackName, targetListId)
                res.onSuccess { entity ->
                    okCount++
                    val look = entity.toFilmLook()
                    lastLook = look
                    requestThumbnail(look)
                }.onFailure { err ->
                    lastError = err.message
                }
            }
            if (okCount > 0) {
                lastLook?.let { selectLook(it) }
                showToast(
                    if (okCount == 1) "تم استيراد LUT: ${lastLook?.name}"
                    else "تم استيراد $okCount ملفات .cube بنجاح"
                )
            } else {
                showToast(lastError ?: "تعذر قراءة ملف .cube")
            }
        }
    }

    fun deleteImportedLut(entity: ImportedLutEntity) {
        viewModelScope.launch {
            repository.deleteImportedLut(entity)
            LutMath.clearLutCache()
            if (_uiState.value.activeLook.id == "cube_${entity.id}") {
                selectLook(LutCatalog.defaultLook)
            }
            showToast("تم حذف ملف LUT")
        }
    }

    // ---- Photo Capture (fast zero-copy raw save OR optimized in-place LUT bake + instant Studio sync) ----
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
                val tone = try { ToneGenerator(AudioManager.STREAM_MUSIC, 65) } catch (_: Exception) { null }
                try {
                    for (rem in timerSec downTo 1) {
                        _uiState.update { it.copy(timerCountdown = rem) }
                        try {
                            tone?.startTone(
                                if (rem == 1) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP,
                                if (rem == 1) 180 else 90
                            )
                        } catch (_: Exception) {}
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
        val needsPixelBake = bake && !(look.isNeutralBaseline && adj.isDefault)
        val saveRaw = prefs.value.saveRawDng && (activeLens.value?.supportsRaw == true)

        if (isCameraLive.value) {
            cameraController.capturePhoto(
                saveRaw = saveRaw,
                onJpegReady = { jpegBytes, fallbackRot ->
                    // Release shutter immediately once sensor frame arrives so shooting feels instant!
                    _uiState.update { it.copy(isProcessingCapture = false, isSavingInBackground = true) }
                    if (jpegBytes == null || jpegBytes.isEmpty()) {
                        _uiState.update { it.copy(isSavingInBackground = false) }
                        showToast("فشل التقاط الصورة")
                        return@capturePhoto
                    }
                    viewModelScope.launch(Dispatchers.IO) {
                        val savedUri: Uri?
                        val studioPreview: Bitmap?
                        val miniThumb: Bitmap?

                        if (!needsPixelBake) {
                            // Fast zero-copy path: ~25-60ms!
                            savedUri = MediaOutputHelper.saveRawJpegBytesToGallery(ctx, jpegBytes, look.shortCode)
                            studioPreview = cameraController.decodeJpegWithOrientation(jpegBytes, fallbackRot, maxSide = 1600)
                            miniThumb = studioPreview?.let { createMiniThumb(it) }
                        } else {
                            // GPU offscreen bake (with automatic CPU fallback) or CPU bake based on Settings
                            val decoded = cameraController.decodeJpegWithOrientation(jpegBytes, fallbackRot, maxSide = 0)
                            if (decoded != null) {
                                val baked = bakeBitmapWithSelectedEngine(decoded, look, adj)
                                savedUri = MediaOutputHelper.saveJpegToGallery(ctx, baked, look.shortCode, quality = 92)
                                studioPreview = downscaleForStudio(baked, maxSide = 1600)
                                miniThumb = createMiniThumb(studioPreview)
                                if (baked !== studioPreview && baked !== decoded) baked.recycle()
                                if (decoded !== studioPreview && decoded !== baked) decoded.recycle()
                            } else {
                                savedUri = null
                                studioPreview = null
                                miniThumb = null
                            }
                        }

                        _uiState.update {
                            it.copy(
                                isSavingInBackground = false,
                                lastSavedThumbnail = miniThumb ?: it.lastSavedThumbnail,
                                lastSavedUri = savedUri ?: it.lastSavedUri,
                                lastSavedMimeType = "image/jpeg",
                                studioBitmap = studioPreview ?: it.studioBitmap,
                                studioPhotoUri = savedUri ?: it.studioPhotoUri
                            )
                        }
                        if (savedUri != null) refreshCapturedPhotos()
                        showToast(
                            when {
                                savedUri == null -> "تعذر حفظ الصورة"
                                saveRaw -> ctx.getString(R.string.saved_photo_raw_toast)
                                else -> ctx.getString(R.string.saved_photo_toast)
                            }
                        )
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
                    val out = if (needsPixelBake) bakeBitmapWithSelectedEngine(src, look, adj) else src
                    val uri = MediaOutputHelper.saveJpegToGallery(ctx, out, look.shortCode, quality = 92)
                    val studioBmp = downscaleForStudio(out, maxSide = 1600)
                    val thumb = createMiniThumb(studioBmp)
                    if (out !== src && out !== studioBmp) out.recycle()
                    _uiState.update {
                        it.copy(
                            isProcessingCapture = false,
                            lastSavedThumbnail = thumb,
                            lastSavedUri = uri ?: it.lastSavedUri,
                            lastSavedMimeType = "image/jpeg",
                            studioBitmap = studioBmp,
                            studioPhotoUri = uri ?: it.studioPhotoUri
                        )
                    }
                    if (uri != null) refreshCapturedPhotos()
                    showToast(if (uri != null) "تم حفظ لقطة المعاينة (${look.shortCode})" else "تعذر الحفظ")
                } else if (fallbackSnapshotProvider != null) {
                    fallbackSnapshotProvider { bmp ->
                        viewModelScope.launch {
                            val uri = MediaOutputHelper.saveJpegToGallery(ctx, bmp, look.shortCode, quality = 92)
                            _uiState.update {
                                it.copy(
                                    isProcessingCapture = false,
                                    lastSavedThumbnail = createMiniThumb(bmp),
                                    lastSavedUri = uri ?: it.lastSavedUri,
                                    lastSavedMimeType = "image/jpeg",
                                    studioBitmap = bmp,
                                    studioPhotoUri = uri ?: it.studioPhotoUri
                                )
                            }
                            if (uri != null) refreshCapturedPhotos()
                            showToast(ctx.getString(R.string.saved_photo_toast))
                        }
                    }
                } else {
                    _uiState.update { it.copy(isProcessingCapture = false) }
                }
            }
        }
    }

    // ---- Video Recording ----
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
        val bake = prefs.value.bakeLutOnCapture && !(_uiState.value.activeLook.isNeutralBaseline && _uiState.value.adjustments.isDefault)
        if (bake && glView != null) {
            val outFile = MediaOutputHelper.createTempVideoFile(ctx)
            val cfg = cameraController.getVideoOutputConfig(profile)
            val encW = if (cfg.orientationHintDeg == 90 || cfg.orientationHintDeg == 270) min(cfg.height, 1080) else min(cfg.width, 1920)
            val encH = if (cfg.orientationHintDeg == 90 || cfg.orientationHintDeg == 270) min(cfg.width, 1920) else min(cfg.height, 1080)
            glView.startBakedVideoEncoding(
                outputFile = outFile,
                width = encW,
                height = encH,
                fps = cfg.fps.coerceAtMost(30),
                bitrate = 18_000_000,
                orientationHintDeg = 0,
                recordAudio = prefs.value.recordAudio,
                onAudioLevel = { lvl -> _uiState.update { it.copy(audioLevel = lvl) } }
            ) { ok ->
                viewModelScope.launch {
                    if (ok) {
                        cameraController.markBakedRecordingState(true)
                        _uiState.update { it.copy(isBakedVideoRecording = true) }
                        showToast("تسجيل فيديو بالفلتر مدمجاً (GPU LUT)")
                    } else {
                        cameraController.startCleanVideoRecording(prefs.value.recordAudio, profile)
                        showToast("تم التبديل للتسجيل النظيف (معاينة LUT حية)")
                    }
                }
            }
        } else {
            val started = cameraController.startCleanVideoRecording(prefs.value.recordAudio, profile)
            if (started != null) showToast("تسجيل فيديو نظيف")
        }
    }

    // ---- Gallery Studio ----
    fun loadStudioPhoto(uri: Uri, navigateToStudio: Boolean = true) {
        _uiState.update {
            it.copy(
                studioIsLoading = true,
                currentScreen = if (navigateToStudio) AppScreen.GALLERY_STUDIO else it.currentScreen
            )
        }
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
                val bmp = if (raw.config == Bitmap.Config.ARGB_8888) raw
                else raw.copy(Bitmap.Config.ARGB_8888, false)
                _uiState.update {
                    it.copy(
                        studioBitmap = bmp,
                        studioPhotoUri = uri,
                        studioIsLoading = false
                    )
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(studioIsLoading = false) }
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
            val graded = bakeBitmapWithSelectedEngine(src, look, adj)
            val uri = MediaOutputHelper.saveJpegToGallery(ctx, graded, "STUDIO_${look.shortCode}", 94)
            val thumb = createMiniThumb(graded)
            if (graded !== src) graded.recycle()
            _uiState.update {
                it.copy(
                    studioIsExporting = false,
                    lastSavedThumbnail = thumb,
                    lastSavedUri = uri ?: it.lastSavedUri,
                    lastSavedMimeType = "image/jpeg"
                )
            }
            if (uri != null) refreshCapturedPhotos()
            showToast(if (uri != null) "تم حفظ النسخة المعدّلة بنجاح" else "فشل التصدير")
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

    private fun downscaleForStudio(src: Bitmap, maxSide: Int): Bitmap {
        val largest = maxOf(src.width, src.height)
        if (largest <= maxSide) return src.copy(Bitmap.Config.ARGB_8888, false)
        val scale = maxSide.toFloat() / largest
        return Bitmap.createScaledBitmap(
            src,
            (src.width * scale).toInt().coerceAtLeast(1),
            (src.height * scale).toInt().coerceAtLeast(1),
            true
        )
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
