package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.camera.Camera2Controller
import com.example.camera.StabilizationMode
import com.example.camera.VideoProfile
import com.example.data.GridMode
import com.example.lut.FilmLook
import com.example.lut.LookCategory
import com.example.lut.LutGlView
import com.example.ui.ActiveDial
import com.example.ui.AppScreen
import com.example.ui.CaptureMode
import com.example.ui.CineLutViewModel
import com.example.ui.SelfTimerMode
import com.example.ui.components.AudioVuMeter
import com.example.ui.components.FrameGuidesOverlay
import com.example.ui.components.HorizonLeveler
import com.example.ui.components.LiveHistogram
import com.example.ui.components.LookCarouselCard
import com.example.ui.components.ManualDialPanel
import com.example.ui.components.ModeChip
import com.example.ui.components.SplitCompareOverlay
import com.example.ui.components.TelemetryPill
import com.example.ui.components.ToolChip
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineOnAmber
import com.example.ui.theme.CinePeakingCyan
import com.example.ui.theme.CineSafeGreen
import com.example.ui.theme.CineSurface
import com.example.ui.theme.CineSurfaceElevated
import com.example.ui.theme.CineTallyRed
import com.example.ui.theme.CineTextMuted
import com.example.ui.theme.CineTextPrimary
import com.example.ui.theme.CineTextSecondary
import com.example.ui.theme.CineVoid
import com.example.ui.theme.TelemetryMonoFontFamily
import kotlin.math.roundToInt

@Composable
fun CameraScreen(
    viewModel: CineLutViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val allLooks by viewModel.allLooks.collectAsStateWithLifecycle()
    val filterLists by viewModel.filterLists.collectAsStateWithLifecycle()
    val activeLutStrip by viewModel.activeLutStrip.collectAsStateWithLifecycle()
    val refBitmap by viewModel.referenceBitmap.collectAsStateWithLifecycle()
    val lenses by viewModel.availableLenses.collectAsStateWithLifecycle()
    val activeLens by viewModel.activeLens.collectAsStateWithLifecycle()
    val previewSize by viewModel.activePreviewSize.collectAsStateWithLifecycle()
    val zoomRatio by viewModel.zoomRatio.collectAsStateWithLifecycle()
    val isCameraLive by viewModel.isCameraLive.collectAsStateWithLifecycle()
    val isRecording by viewModel.isRecordingVideo.collectAsStateWithLifecycle()
    val thumbs by viewModel.thumbnailCache.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var glSurfaceRef by remember { mutableStateOf<LutGlView?>(null) }
    var cameraSurfaceTexture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var showToolsBar by remember { mutableStateOf(false) }
    var focusTapOffset by remember { mutableStateOf<Offset?>(null) }
    var showShutterFlash by remember { mutableStateOf(false) }

    LaunchedEffect(focusTapOffset) {
        if (focusTapOffset != null) {
            delay(1600L)
            focusTapOffset = null
        }
    }

    LaunchedEffect(uiState.captureFlashToken) {
        if (uiState.captureFlashToken > 0) {
            showShutterFlash = true
            delay(120L)
            showShutterFlash = false
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val camOk = result[Manifest.permission.CAMERA] == true || hasCameraPermission
        val micOk = result[Manifest.permission.RECORD_AUDIO] == true || hasAudioPermission
        hasCameraPermission = camOk
        hasAudioPermission = micOk
    }

    // Single source of truth: open camera once when permission + SurfaceTexture are both ready
    LaunchedEffect(hasCameraPermission, cameraSurfaceTexture) {
        val st = cameraSurfaceTexture
        if (hasCameraPermission && st != null) {
            viewModel.cameraController.openCamera(st)
        }
    }

    // Push updated 3D LUT strip into live OpenGL renderer
    LaunchedEffect(activeLutStrip, glSurfaceRef) {
        val strip = activeLutStrip ?: return@LaunchedEffect
        glSurfaceRef?.setLutStrip(strip.bitmap, strip.size)
    }

    // Push reference bitmap into GL renderer so preview is always vibrant & interactive
    LaunchedEffect(refBitmap, glSurfaceRef) {
        val bmp = refBitmap ?: return@LaunchedEffect
        glSurfaceRef?.setStaticSourceBitmap(bmp)
    }

    // Keep live shader parameters synced instantaneously
    val glParams = remember(uiState.adjustments, uiState.splitCompareEnabled, uiState.splitPosition, prefs, uiState.activeLook) {
        viewModel.buildGlParams(prefs)
    }
    LaunchedEffect(glParams, isCameraLive, activeLens, previewSize, glSurfaceRef) {
        glSurfaceRef?.let { view ->
            view.setUseCameraSource(isCameraLive)
            view.setCameraStreamGeometry(
                width = previewSize.width,
                height = previewSize.height,
                sensorOrientation = activeLens?.sensorOrientation ?: 90,
                mirrorHorizontal = activeLens?.isFront == true
            )
            view.updateParams(glParams)
        }
    }

    DisposableEffect(glSurfaceRef) {
        glSurfaceRef?.onResume()
        onDispose {
            glSurfaceRef?.stopBakedVideoEncoding { }
            glSurfaceRef?.onPause()
            viewModel.cameraController.closeCamera()
        }
    }

    val filteredCarouselLooks = remember(allLooks, uiState.activeListId) {
        val lid = uiState.activeListId
        if (lid == null) allLooks
        else allLooks.filter { it.isNeutralBaseline || it.listId == lid }
    }

    val currentZoom by rememberUpdatedState(zoomRatio)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CineVoid)
    ) {
        // ==================== 1. FULL-BLEED LIVE GPU 3D LUT VIEWFINDER ====================
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isCameraLive, uiState.splitCompareEnabled) {
                    if (!uiState.splitCompareEnabled) {
                        detectTapGestures { pos ->
                            focusTapOffset = pos
                            val nx = (pos.x / size.width.toFloat()).coerceIn(0f, 1f)
                            val ny = (pos.y / size.height.toFloat()).coerceIn(0f, 1f)
                            viewModel.focusAndMeterAt(nx, ny)
                        }
                    }
                }
                .pointerInput(isCameraLive) {
                    detectTransformGestures { _, _, zoom, _ ->
                        if (isCameraLive && zoom != 1f) {
                            viewModel.setZoomRatio(currentZoom * zoom)
                        }
                    }
                }
        ) {
            AndroidView(
                factory = { ctx ->
                    LutGlView(ctx).apply {
                        glSurfaceRef = this
                        setOnCameraSurfaceReady { st ->
                            cameraSurfaceTexture = st
                        }
                        setOnHistogramReady { bins ->
                            viewModel.onHistogramUpdated(bins)
                        }
                        activeLutStrip?.let { setLutStrip(it.bitmap, it.size) }
                        refBitmap?.let { setStaticSourceBitmap(it) }
                        setUseCameraSource(isCameraLive)
                        updateParams(glParams)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            // Animated Tap-to-Focus & Meter Reticle
            AnimatedVisibility(
                visible = focusTapOffset != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                focusTapOffset?.let { pt ->
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((pt.x - 32.dp.toPx()).roundToInt(), (pt.y - 32.dp.toPx()).roundToInt()) }
                            .size(64.dp)
                            .border(2.dp, CineAmber, RoundedCornerShape(10.dp))
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(CineAmber)
                        )
                    }
                }
            }
        }

        // Frame guides & aspect mask
        FrameGuidesOverlay(
            gridMode = prefs.gridMode,
            aspectGuide = prefs.aspectGuide,
            modifier = Modifier.fillMaxSize()
        )

        // Horizon leveler (real accelerometer)
        if (prefs.showLeveler) {
            HorizonLeveler(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 32.dp)
            )
        }

        // Draggable Before / After Split Compare overlay
        if (uiState.splitCompareEnabled) {
            SplitCompareOverlay(
                splitPosition = uiState.splitPosition,
                onSplitChange = { viewModel.setSplitPosition(it) },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Subtle top & bottom gradient scrims for razor-sharp telemetry legibility
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(CineVoid.copy(alpha = 0.88f), Color.Transparent)
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, CineVoid.copy(alpha = 0.94f))
                    )
                )
        )

        // ==================== 2. TOP BLACKMAGIC-STYLE TELEMETRY CONSOLE ====================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Active LUT / Bake mode pill
                val modeColor = if (prefs.bakeLutOnCapture) CineAmber else CinePeakingCyan
                TelemetryPill(
                    label = if (prefs.bakeLutOnCapture) stringResource(R.string.lut_baked) else stringResource(R.string.lut_monitor),
                    value = uiState.activeLook.shortCode,
                    active = true,
                    accent = modeColor,
                    onClick = { viewModel.toggleBakeLut() },
                    modifier = Modifier.testTag("bake_mode_pill")
                )

                // FPS / Video resolution toggle
                TelemetryPill(
                    label = "FPS",
                    value = uiState.manualSettings.videoProfile.label,
                    active = false,
                    onClick = {
                        val all = VideoProfile.entries
                        val next = all[(all.indexOf(uiState.manualSettings.videoProfile) + 1) % all.size]
                        viewModel.setVideoProfile(next)
                    },
                    modifier = Modifier.testTag("fps_pill")
                )

                // Shutter
                TelemetryPill(
                    label = "SHUTTER",
                    value = if (uiState.manualSettings.autoExposure)
                        "A ${Camera2Controller.nearestShutterLabel(uiState.liveShutterDenom)}"
                    else "1/${uiState.manualSettings.shutterDenom}",
                    active = uiState.activeDial == ActiveDial.SHUTTER,
                    onClick = { viewModel.toggleDial(ActiveDial.SHUTTER) },
                    modifier = Modifier.testTag("shutter_pill")
                )

                // ISO
                TelemetryPill(
                    label = "ISO",
                    value = if (uiState.manualSettings.autoExposure) "A ${uiState.liveIso}"
                    else "${uiState.manualSettings.iso}",
                    active = uiState.activeDial == ActiveDial.ISO,
                    onClick = { viewModel.toggleDial(ActiveDial.ISO) },
                    modifier = Modifier.testTag("iso_pill")
                )

                // WB
                TelemetryPill(
                    label = "WB",
                    value = if (uiState.manualSettings.autoWhiteBalance) "AUTO"
                    else "${uiState.manualSettings.kelvin}K",
                    active = uiState.activeDial == ActiveDial.WB,
                    onClick = { viewModel.toggleDial(ActiveDial.WB) },
                    modifier = Modifier.testTag("wb_pill")
                )

                // EV
                TelemetryPill(
                    label = "EV",
                    value = Camera2Controller.formatEv(uiState.manualSettings.evOffset),
                    active = uiState.activeDial == ActiveDial.EV,
                    onClick = { viewModel.toggleDial(ActiveDial.EV) },
                    modifier = Modifier.testTag("ev_pill")
                )

                // FOCUS (AF / MF)
                TelemetryPill(
                    label = "FOCUS",
                    value = if (uiState.manualSettings.autoFocus) "AF" else "MF",
                    active = uiState.activeDial == ActiveDial.FOCUS,
                    accent = CineSafeGreen,
                    onClick = { viewModel.toggleDial(ActiveDial.FOCUS) },
                    modifier = Modifier.testTag("focus_pill")
                )

                // Tools drawer toggle
                IconButton(
                    onClick = { showToolsBar = !showToolsBar },
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (showToolsBar) CineAmber.copy(alpha = 0.2f) else CineVoid.copy(alpha = 0.62f))
                        .border(1.dp, if (showToolsBar) CineAmber else CineBorder.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .testTag("tools_toggle_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = "أدوات المراقبة",
                        tint = if (showToolsBar) CineAmber else CineTextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Settings button
                IconButton(
                    onClick = { viewModel.navigateTo(AppScreen.SETTINGS) },
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(CineVoid.copy(alpha = 0.62f))
                        .border(1.dp, CineBorder.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .testTag("settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = "الإعدادات",
                        tint = CineTextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Expandable Pro Monitoring Tools row
            AnimatedVisibility(visible = showToolsBar, enter = fadeIn(), exit = fadeOut()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .clip(RoundedCornerShape(10.dp))
                        .background(CineVoid.copy(alpha = 0.78f))
                        .border(1.dp, CineBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ToolChip(
                        icon = Icons.Filled.Compare,
                        label = "قبل/بعد",
                        active = uiState.splitCompareEnabled,
                        onClick = { viewModel.toggleSplitCompare() }
                    )
                    ToolChip(
                        icon = Icons.Outlined.CenterFocusWeak,
                        label = "Peaking",
                        active = prefs.focusPeaking,
                        onClick = { viewModel.toggleFocusPeaking() }
                    )
                    ToolChip(
                        icon = Icons.Filled.Warning,
                        label = "Zebras",
                        active = prefs.showZebras,
                        onClick = { viewModel.toggleZebras() }
                    )
                    ToolChip(
                        icon = Icons.Filled.Palette,
                        label = "False",
                        active = prefs.showFalseColor,
                        onClick = { viewModel.toggleFalseColor() }
                    )
                    ToolChip(
                        icon = Icons.Filled.Equalizer,
                        label = "Hist",
                        active = prefs.showHistogram,
                        onClick = { viewModel.toggleHistogram() }
                    )
                    ToolChip(
                        icon = Icons.Outlined.Straighten,
                        label = "ميزان",
                        active = prefs.showLeveler,
                        onClick = { viewModel.toggleLeveler() }
                    )
                    ToolChip(
                        icon = Icons.Filled.GridOn,
                        label = prefs.gridMode.labelAr,
                        active = prefs.gridMode != GridMode.NONE,
                        onClick = {
                            val all = GridMode.entries
                            viewModel.setGridMode(all[(all.indexOf(prefs.gridMode) + 1) % all.size])
                        }
                    )
                    ToolChip(
                        icon = if (uiState.manualSettings.flashTorch) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        label = "إضاءة",
                        active = uiState.manualSettings.flashTorch,
                        onClick = {
                            viewModel.updateManualSettings { it.copy(flashTorch = !it.flashTorch) }
                        }
                    )
                    ToolChip(
                        icon = Icons.Filled.Vibration,
                        label = "تثبيت: ${uiState.manualSettings.stabilizationMode.shortLabel}",
                        active = uiState.manualSettings.stabilizationMode != StabilizationMode.OFF,
                        onClick = {
                            val all = StabilizationMode.entries
                            val next = all[(all.indexOf(uiState.manualSettings.stabilizationMode) + 1) % all.size]
                            viewModel.setStabilizationMode(next)
                        }
                    )
                    ToolChip(
                        icon = Icons.Filled.Timer,
                        label = "مؤقت: ${uiState.selfTimerMode.shortLabel}",
                        active = uiState.selfTimerMode != SelfTimerMode.OFF,
                        onClick = { viewModel.cycleSelfTimer() }
                    )
                }
            }

            // Secondary row: Recording Tally OR Live Reference Badge + Live Histogram + Lenses
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isRecording) {
                        val m = uiState.recordingSeconds / 60
                        val s = uiState.recordingSeconds % 60
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(CineTallyRed.copy(alpha = 0.9f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                            )
                            Text(
                                text = (if (uiState.isBakedVideoRecording) "LUT REC %02d:%02d" else "REC %02d:%02d").format(m, s),
                                fontFamily = TelemetryMonoFontFamily,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else if (!isCameraLive) {
                        // Clear, honest indicator when previewing on reference scene before granting camera
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(CineVoid.copy(alpha = 0.72f))
                                .border(1.dp, CineAmber.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                .clickable {
                                    permLauncher.launch(
                                        arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                    )
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(CineAmber)
                            )
                            Text(
                                text = stringResource(R.string.reference_mode_badge),
                                style = MaterialTheme.typography.bodySmall,
                                color = CineAmber,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // Always-visible AE/AF Lock pill + lens selector
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TelemetryPill(
                            label = "AE/AF",
                            value = if (uiState.manualSettings.aeAfLocked) "LOCK" else "OPEN",
                            active = uiState.manualSettings.aeAfLocked,
                            accent = CineTallyRed,
                            onClick = { viewModel.toggleAeAfLock() },
                            modifier = Modifier.testTag("ae_af_lock_pill")
                        )

                        if (isCameraLive && lenses.count { !it.isFront } > 1) {
                            lenses.filter { !it.isFront }.forEach { lens ->
                                val selected = activeLens?.cameraId == lens.cameraId
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(CircleShape)
                                        .background(if (selected) CineAmber else CineVoid.copy(alpha = 0.65f))
                                        .border(1.dp, if (selected) CineAmber else CineBorder, CircleShape)
                                        .clickable { viewModel.switchLens(lens, cameraSurfaceTexture) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = lens.label,
                                        fontFamily = TelemetryMonoFontFamily,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) CineOnAmber else CineTextPrimary
                                    )
                                }
                            }
                        }
                    }

                    // Live Audio VU Meter during recording
                    if (isRecording && prefs.recordAudio) {
                        AudioVuMeter(level = uiState.audioLevel)
                    }
                }

                if (prefs.showHistogram) {
                    LiveHistogram(bins = uiState.histogramBins)
                }
            }
        }

        // Camera activation prompt banner (compact, non-blocking — user can already test all 31 LUTs!)
        if (!hasCameraPermission) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(CineVoid.copy(alpha = 0.82f))
                    .border(1.dp, CineBorder, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.grant_camera_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = CineTextPrimary
                    )
                    Text(
                        text = "استورد ملفات .cube أو ابنِ وصفاتك اللونية أو شغّل العدسة المباشرة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CineTextSecondary
                    )
                }
                Button(
                    onClick = {
                        permLauncher.launch(
                            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineOnAmber),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("grant_camera_button")
                ) {
                    Text(
                        text = stringResource(R.string.grant_camera_button),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Self-timer countdown overlay (tap to cancel)
        AnimatedVisibility(
            visible = uiState.timerCountdown > 0,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(
                modifier = Modifier
                    .size(132.dp)
                    .clip(CircleShape)
                    .background(CineVoid.copy(alpha = 0.78f))
                    .border(3.dp, CineAmber, CircleShape)
                    .clickable { viewModel.cancelSelfTimer() }
                    .testTag("timer_countdown_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${uiState.timerCountdown}",
                        fontFamily = TelemetryMonoFontFamily,
                        fontSize = 54.sp,
                        fontWeight = FontWeight.Bold,
                        color = CineAmber
                    )
                    Text(
                        text = "إلغاء",
                        style = MaterialTheme.typography.bodySmall,
                        color = CineTextSecondary,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // Toast pill feedback
        AnimatedVisibility(
            visible = uiState.toastMessage != null,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier
                .align(Alignment.Center)
                .padding(top = 130.dp)
        ) {
            uiState.toastMessage?.let { msg ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(CineSurfaceElevated.copy(alpha = 0.94f))
                        .border(1.dp, CineAmber.copy(alpha = 0.7f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CineTextPrimary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Live Pinch-to-Zoom readout pill (tap to reset to 1.0×)
        AnimatedVisibility(
            visible = isCameraLive && zoomRatio > 1.03f,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(top = 210.dp)
        ) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(16.dp))
                    .background(CineVoid.copy(alpha = 0.78f))
                    .border(1.dp, CineAmber.copy(alpha = 0.8f), RoundedCornerShape(16.dp))
                    .clickable { viewModel.setZoomRatio(1f) }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "%.1f×".format(zoomRatio),
                    fontFamily = TelemetryMonoFontFamily,
                    color = CineAmber,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // ==================== 3. BOTTOM CONSOLE: DIAL + LUT CAROUSEL + SHUTTER DECK ====================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Slide-up Manual Pro Dial Panel
            AnimatedVisibility(visible = uiState.activeDial != ActiveDial.NONE) {
                ManualDialPanel(
                    uiState = uiState,
                    onUpdateManual = { viewModel.updateManualSettings(it) },
                    onUpdateIntensity = { v -> viewModel.updateAdjustments { it.copy(intensity = v) } },
                    onClose = { viewModel.toggleDial(ActiveDial.NONE) }
                )
            }

            // Quick custom-list chips + intensity pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val allSelected = uiState.activeListId == null
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (allSelected) CineAmber.copy(alpha = 0.22f) else CineVoid.copy(alpha = 0.5f))
                            .border(1.dp, if (allSelected) CineAmber else CineBorder.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .clickable { viewModel.setCarouselListFilter(null) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "الكل",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (allSelected) CineAmber else CineTextSecondary,
                            fontWeight = if (allSelected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }

                    filterLists.forEach { list ->
                        val selected = uiState.activeListId == list.id
                        val dotColor = Color(list.colorHex)
                        Row(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) dotColor.copy(alpha = 0.22f) else CineVoid.copy(alpha = 0.5f))
                                .border(1.dp, if (selected) dotColor else CineBorder.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                .clickable { viewModel.setCarouselListFilter(list.id) }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Text(
                                text = list.name,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) CineTextPrimary else CineTextSecondary,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(8.dp))
                            .background(CineVoid.copy(alpha = 0.5f))
                            .border(1.dp, CineAmber.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                            .clickable { viewModel.navigateTo(AppScreen.LUT_LIBRARY) }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "+ قوائم / .cube",
                            style = MaterialTheme.typography.bodySmall,
                            color = CineAmber,
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                TelemetryPill(
                    label = "قوة",
                    value = "${(uiState.adjustments.intensity * 100).roundToInt()}%",
                    active = uiState.activeDial == ActiveDial.INTENSITY,
                    onClick = { viewModel.toggleDial(ActiveDial.INTENSITY) },
                    modifier = Modifier.testTag("intensity_pill")
                )
            }

            // Real-time Film Carousel (Original + User .cube + Recipes)
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(filteredCarouselLooks, key = { it.id }) { look ->
                    LaunchedEffect(look.id) { viewModel.requestThumbnail(look) }
                    val isSelected = uiState.activeLook.id == look.id
                    LookCarouselCard(
                        look = look,
                        thumbBitmap = thumbs[look.id],
                        selected = isSelected,
                        onClick = { viewModel.selectLook(look) }
                    )
                }
                if (allLooks.size == 1) {
                    item(key = "quick_import_card") {
                        Column(
                            modifier = Modifier
                                .height(68.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CineVoid.copy(alpha = 0.72f))
                                .border(1.dp, CineAmber.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                .clickable { viewModel.navigateTo(AppScreen.LUT_LIBRARY) }
                                .padding(horizontal = 12.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("استيراد .cube", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CineAmber)
                            Text("أو بناء وصفة", fontSize = 9.5.sp, color = CineTextSecondary)
                        }
                    }
                }
            }

            // Primary Action Deck (Gallery | Mode + Shutter/REC | Recipe + LUT Library + Flip)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left: Gallery Photo Studio + quick share badge for last saved capture
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Box {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(CineSurfaceElevated)
                                .border(1.5.dp, CineBorder, RoundedCornerShape(12.dp))
                                .clickable { viewModel.navigateTo(AppScreen.GALLERY_STUDIO) }
                                .testTag("gallery_studio_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            val lastThumb = uiState.lastSavedThumbnail
                            if (lastThumb != null) {
                                Image(
                                    bitmap = lastThumb.asImageBitmap(),
                                    contentDescription = "آخر صورة محفوظة",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.PhotoLibrary,
                                    contentDescription = "استوديو تعديل الصور",
                                    tint = CineTextPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        if (uiState.lastSavedUri != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 12.dp, y = (-12).dp)
                                    .minimumInteractiveComponentSize()
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(CineAmber)
                                    .border(1.dp, CineVoid, CircleShape)
                                    .clickable {
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = uiState.lastSavedMimeType
                                            putExtra(Intent.EXTRA_STREAM, uiState.lastSavedUri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(share, "مشاركة اللقطة"))
                                    }
                                    .testTag("quick_share_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Share,
                                    contentDescription = "مشاركة آخر لقطة",
                                    tint = CineOnAmber,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                    Text("الاستوديو", style = MaterialTheme.typography.bodySmall, color = CineTextSecondary, fontSize = 10.sp)
                }

                // Recipe Editor quick shortcut
                IconButton(
                    onClick = { viewModel.navigateTo(AppScreen.RECIPE_EDITOR) },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(CineSurfaceElevated.copy(alpha = 0.85f))
                        .border(1.dp, CineBorder, CircleShape)
                        .testTag("recipe_editor_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = "محرر الوصفة اللونية",
                        tint = CineAmber,
                        modifier = Modifier.size(21.dp)
                    )
                }

                // Center: Shutter / REC button + Mode switch
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Mode toggle pills
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(CineVoid.copy(alpha = 0.72f))
                            .border(1.dp, CineBorder, RoundedCornerShape(16.dp))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        ModeChip(
                            label = stringResource(R.string.mode_photo),
                            selected = uiState.captureMode == CaptureMode.PHOTO,
                            color = CineAmber,
                            onClick = { viewModel.setCaptureMode(CaptureMode.PHOTO) }
                        )
                        ModeChip(
                            label = stringResource(R.string.mode_video),
                            selected = uiState.captureMode == CaptureMode.VIDEO,
                            color = CineTallyRed,
                            onClick = { viewModel.setCaptureMode(CaptureMode.VIDEO) }
                        )
                    }

                    // Cinema Shutter / REC Ring
                    val ringColor = if (uiState.captureMode == CaptureMode.VIDEO) CineTallyRed else CineAmber
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .border(3.5.dp, ringColor, CircleShape)
                            .background(CineVoid.copy(alpha = 0.4f))
                            .clickable(enabled = !uiState.isProcessingCapture) {
                                if (uiState.captureMode == CaptureMode.PHOTO) {
                                    viewModel.capturePhoto { cb -> glSurfaceRef?.setOnSnapshotListener(cb) }
                                } else {
                                    if (!isRecording && prefs.recordAudio && !hasAudioPermission) {
                                        viewModel.showToast("تسجيل الفيديو بدون صوت (إذن الميكروفون غير مفعّل)")
                                    }
                                    viewModel.toggleVideoRecording(glSurfaceRef)
                                }
                            }
                            .testTag("shutter_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            uiState.isProcessingCapture -> {
                                CircularProgressIndicator(
                                    color = CineAmber,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                            uiState.captureMode == CaptureMode.VIDEO && isRecording -> {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(CineTallyRed)
                                )
                            }
                            uiState.captureMode == CaptureMode.VIDEO -> {
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(CircleShape)
                                        .background(CineTallyRed),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Videocam,
                                        contentDescription = "بدء التسجيل",
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            uiState.timerCountdown > 0 -> {
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(CircleShape)
                                        .background(CineAmber.copy(alpha = 0.25f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${uiState.timerCountdown}",
                                        fontFamily = TelemetryMonoFontFamily,
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = CineAmber
                                    )
                                }
                            }
                            else -> {
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(CircleShape)
                                        .background(CineTextPrimary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (uiState.selfTimerMode != SelfTimerMode.OFF) {
                                        Text(
                                            text = uiState.selfTimerMode.shortLabel,
                                            fontFamily = TelemetryMonoFontFamily,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = CineVoid
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Flip camera shortcut
                IconButton(
                    onClick = { viewModel.flipCamera(cameraSurfaceTexture) },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(CineSurfaceElevated.copy(alpha = 0.85f))
                        .border(1.dp, CineBorder, CircleShape)
                        .testTag("flip_camera_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Cameraswitch,
                        contentDescription = "تبديل الكاميرا",
                        tint = CineTextPrimary,
                        modifier = Modifier.size(21.dp)
                    )
                }

                // Right: Full LUT Library (all 20 Fuji + 11 Cinema + .cube import)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CineAmber.copy(alpha = 0.16f))
                            .border(1.5.dp, CineAmber.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                            .clickable { viewModel.navigateTo(AppScreen.LUT_LIBRARY) }
                            .testTag("lut_library_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FilterVintage,
                            contentDescription = "مكتبة الفلاتر",
                            tint = CineAmber,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Text("الفلاتر", style = MaterialTheme.typography.bodySmall, color = CineAmber, fontSize = 10.sp)
                }
            }
        }

        // Crisp shutter flash pulse feedback on photo capture
        AnimatedVisibility(
            visible = showShutterFlash,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = 0.72f))
            )
        }
    }
}

