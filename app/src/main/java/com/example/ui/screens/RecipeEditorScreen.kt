package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.lut.HueBandShifts
import com.example.lut.LutGlView
import com.example.ui.CineLutViewModel
import com.example.ui.components.BaseLookPickerSheet
import com.example.ui.components.FujiWbShiftGrid
import com.example.ui.components.HSL_BAND_METAS
import com.example.ui.components.HslBandSelector
import com.example.ui.components.HueSpectrumSlider
import com.example.ui.components.LiveHistogram
import com.example.ui.components.RecipeSectionTitle
import com.example.ui.components.RecipeSlider
import com.example.ui.components.SplitCompareOverlay
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBackground
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineOnAmber
import com.example.ui.theme.CineSurface
import com.example.ui.theme.CineSurfaceElevated
import com.example.ui.theme.CineTextPrimary
import com.example.ui.theme.CineTextSecondary
import com.example.ui.theme.CineVoid
import com.example.ui.theme.TelemetryMonoFontFamily
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class RecipeTab(val labelAr: String) {
    TONE("الضوء"),
    COLOR("الألوان"),
    HSL("HSL"),
    TEXTURE("الملمس")
}

@Composable
fun RecipeEditorScreen(
    viewModel: CineLutViewModel,
    modifier: Modifier = Modifier
) {
    BackHandler { viewModel.navigateBack() }

    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val allLooks by viewModel.allLooks.collectAsStateWithLifecycle()
    val filterLists by viewModel.filterLists.collectAsStateWithLifecycle()
    val activeLutStrip by viewModel.activeLutStrip.collectAsStateWithLifecycle()
    val refBitmap by viewModel.referenceBitmap.collectAsStateWithLifecycle()

    var glViewRef by remember { mutableStateOf<LutGlView?>(null) }
    var activeTab by remember { mutableStateOf(RecipeTab.TONE) }
    var selectedHslBand by remember { mutableIntStateOf(0) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showBasePicker by remember { mutableStateOf(false) }
    var showCubeExportDialog by remember { mutableStateOf(false) }
    var recipeName by remember { mutableStateOf("") }
    var selectedSaveListId by remember { mutableStateOf<Long?>(null) }
    var exportCubeName by remember { mutableStateOf("") }
    var editorHistogram by remember { mutableStateOf(FloatArray(40)) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.loadStudioPhoto(uri, navigateToStudio = false)
        }
    }

    val previewBitmap = uiState.studioBitmap ?: refBitmap
    val adj = uiState.adjustments
    val editCount = remember(adj) { adj.activeEditCount() }
    val currentBaseId = uiState.activeLook.baseLookId ?: uiState.activeLook.id
    val currentBaseName = remember(allLooks, currentBaseId, uiState.activeLook) {
        allLooks.find { it.id == currentBaseId }?.name ?: uiState.activeLook.name
    }

    LaunchedEffect(activeLutStrip, glViewRef) {
        activeLutStrip?.let { glViewRef?.setLutStrip(it.bitmap, it.size) }
    }
    LaunchedEffect(previewBitmap, glViewRef) {
        previewBitmap?.let { glViewRef?.setStaticSourceBitmap(it) }
    }
    val glParams = remember(uiState.adjustments, uiState.splitCompareEnabled, uiState.splitPosition, uiState.activeLook, prefs) {
        viewModel.buildGlParams(prefs).copy(focusPeaking = false, showZebras = false, showFalseColor = false)
    }
    LaunchedEffect(glParams, glViewRef) {
        glViewRef?.setUseCameraSource(false)
        glViewRef?.updateParams(glParams)
    }
    DisposableEffect(glViewRef) {
        glViewRef?.onResume()
        onDispose {
            glViewRef?.setOnHistogramReady(null)
            glViewRef?.onPause()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CineBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(
                onClick = { viewModel.navigateBack() },
                modifier = Modifier.testTag("recipe_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = CineTextPrimary)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showBasePicker = true }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Text(
                    text = stringResource(R.string.recipe_editor_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = CineTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "الأساس: $currentBaseName",
                        style = MaterialTheme.typography.bodySmall,
                        color = CineAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        imageVector = Icons.Filled.ExpandMore,
                        contentDescription = "تغيير الفلتر الأساسي",
                        tint = CineAmber,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            IconButton(
                onClick = {
                    exportCubeName = "${uiState.activeLook.shortCode}_Recipe"
                    showCubeExportDialog = true
                },
                modifier = Modifier.testTag("recipe_export_cube_button")
            ) {
                Icon(Icons.Filled.Download, contentDescription = "تصدير .cube", tint = CineTextSecondary)
            }
            IconButton(
                onClick = { viewModel.resetAdjustments() },
                modifier = Modifier.testTag("recipe_reset_button")
            ) {
                Icon(Icons.Filled.RestartAlt, contentDescription = "إعادة ضبط", tint = CineTextSecondary)
            }
            Button(
                onClick = {
                    recipeName = if (uiState.activeLook.recipeDbId != null) {
                        uiState.activeLook.name
                    } else {
                        "وصفة ${uiState.activeLook.shortCode}"
                    }
                    selectedSaveListId = uiState.activeLook.listId
                    showSaveDialog = true
                },
                colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineOnAmber),
                shape = RoundedCornerShape(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("recipe_save_button")
            ) {
                Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text("حفظ", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Live GPU Preview with Histogram, Photo Picker & Split Compare
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.39f)
                .padding(horizontal = 14.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(CineVoid)
                .border(1.dp, CineBorder, RoundedCornerShape(16.dp))
        ) {
            AndroidView(
                factory = { ctx ->
                    LutGlView(ctx).apply {
                        glViewRef = this
                        setUseCameraSource(false)
                        setOnHistogramReady { bins ->
                            post { editorHistogram = bins }
                        }
                        activeLutStrip?.let { setLutStrip(it.bitmap, it.size) }
                        previewBitmap?.let { setStaticSourceBitmap(it) }
                        updateParams(glParams)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            if (uiState.splitCompareEnabled) {
                SplitCompareOverlay(
                    splitPosition = uiState.splitPosition,
                    onSplitChange = { viewModel.setSplitPosition(it) }
                )
            }

            // Edit count pill (top-start)
            if (editCount > 0) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CineVoid.copy(alpha = 0.78f))
                        .border(1.dp, CineAmber.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Filled.Tune, contentDescription = null, tint = CineAmber, modifier = Modifier.size(12.dp))
                    Text(
                        text = "$editCount تعديل",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = CineAmber
                    )
                }
            }

            // Pick Reference Photo (top-end)
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(CineVoid.copy(alpha = 0.78f))
                    .border(1.dp, CineBorder, RoundedCornerShape(8.dp))
                    .clickable {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("recipe_pick_photo_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Filled.Image, contentDescription = "اختيار صورة مرجعية", tint = CineTextPrimary, modifier = Modifier.size(15.dp))
                Text("صورة", fontSize = 11.sp, color = CineTextPrimary, fontWeight = FontWeight.Medium)
            }

            // Live Luma Histogram (bottom-start)
            LiveHistogram(
                bins = editorHistogram,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
            )

            // Split Compare toggle (bottom-end)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (uiState.splitCompareEnabled) CineAmber else CineVoid.copy(alpha = 0.78f))
                    .border(1.dp, if (uiState.splitCompareEnabled) CineAmber else CineBorder, RoundedCornerShape(8.dp))
                    .clickable { viewModel.toggleSplitCompare() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("recipe_split_compare_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    Icons.Filled.Compare,
                    contentDescription = "مقارنة قبل وبعد",
                    tint = if (uiState.splitCompareEnabled) CineOnAmber else CineTextPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "قبل/بعد",
                    fontSize = 11.sp,
                    color = if (uiState.splitCompareEnabled) CineOnAmber else CineTextPrimary,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 4-Tab Pro Selector Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(CineSurface)
                .border(1.dp, CineBorder.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            RecipeTab.entries.forEach { tab ->
                val selected = activeTab == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (selected) CineAmber else CineSurface)
                        .clickable { activeTab = tab }
                        .padding(vertical = 8.dp)
                        .testTag("recipe_tab_${tab.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.labelAr,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) CineOnAmber else CineTextSecondary,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Tabbed Scrollable Controls
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.61f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (activeTab) {
                RecipeTab.TONE -> {
                    RecipeSectionTitle("الأساس والتباين")
                    RecipeSlider("قوة الفلتر (LUT Intensity)", adj.intensity, 0f..1f, "${(adj.intensity * 100).roundToInt()}%", defaultValue = 1f) { v ->
                        viewModel.updateAdjustments { it.copy(intensity = v) }
                    }
                    RecipeSlider("التعريض (Exposure EV)", adj.exposureEv, -1.5f..1.5f, formatSigned(adj.exposureEv), defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(exposureEv = v) }
                    }
                    RecipeSlider("التباين (Contrast)", adj.contrast, -0.8f..0.8f, formatSigned(adj.contrast), defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(contrast = v) }
                    }
                    RecipeSlider("الإضاءة العالية (Highlights)", adj.highlights, -1f..1f, formatSigned(adj.highlights), defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(highlights = v) }
                    }
                    RecipeSlider("الظلال (Shadows)", adj.shadows, -1f..1f, formatSigned(adj.shadows), defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(shadows = v) }
                    }
                    RecipeSlider("نعومة الإضاءة (Shoulder Roll)", adj.shoulderRoll, 0f..0.4f, "${(adj.shoulderRoll * 100).roundToInt()}%", defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(shoulderRoll = v) }
                    }
                    RecipeSlider("رفع الأسود (Film Fade)", adj.fade, 0f..0.35f, "${(adj.fade * 100).roundToInt()}%", defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(fade = v) }
                    }
                }

                RecipeTab.COLOR -> {
                    FujiWbShiftGrid(
                        redShift = adj.wbRedShift,
                        blueShift = adj.wbBlueShift,
                        onShiftChange = { r, b ->
                            viewModel.updateAdjustments { it.copy(wbRedShift = r, wbBlueShift = b) }
                        },
                        onReset = {
                            viewModel.updateAdjustments { it.copy(wbRedShift = 0f, wbBlueShift = 0f) }
                        }
                    )
                    RecipeSectionTitle("الحرارة والتشبع")
                    RecipeSlider("الحرارة (Temperature)", adj.temperature, -1f..1f, formatSigned(adj.temperature), defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(temperature = v) }
                    }
                    RecipeSlider("الصبغة (Green / Magenta Tint)", adj.tint, -1f..1f, formatSigned(adj.tint), defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(tint = v) }
                    }
                    RecipeSlider("التشبع (Saturation)", adj.saturation, -1f..1f, formatSigned(adj.saturation), defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(saturation = v) }
                    }
                    RecipeSlider("الحيوية (Vibrance)", adj.vibrance, -1f..1f, formatSigned(adj.vibrance), defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(vibrance = v) }
                    }
                    RecipeSlider("Color Chrome Effect", adj.colorChrome, 0f..1f, "${(adj.colorChrome * 100).roundToInt()}%", defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(colorChrome = v) }
                    }
                    RecipeSlider("Color Chrome FX Blue", adj.colorChromeBlue, 0f..1f, "${(adj.colorChromeBlue * 100).roundToInt()}%", defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(colorChromeBlue = v) }
                    }

                    RecipeSectionTitle("تلوين الظلال والإضاءة (Split Toning)")
                    HueSpectrumSlider(
                        label = "لون الظلال (Shadows Hue)",
                        hueDeg = adj.shadowHue,
                        strength = adj.shadowSat,
                        onHueChange = { h -> viewModel.updateAdjustments { it.copy(shadowHue = h) } }
                    )
                    RecipeSlider("قوة تلوين الظلال", adj.shadowSat, 0f..1f, "${(adj.shadowSat * 100).roundToInt()}%", defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(shadowSat = v) }
                    }
                    HueSpectrumSlider(
                        label = "لون الإضاءة (Highlights Hue)",
                        hueDeg = adj.highlightHue,
                        strength = adj.highlightSat,
                        onHueChange = { h -> viewModel.updateAdjustments { it.copy(highlightHue = h) } }
                    )
                    RecipeSlider("قوة تلوين الإضاءة", adj.highlightSat, 0f..1f, "${(adj.highlightSat * 100).roundToInt()}%", defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(highlightSat = v) }
                    }
                }

                RecipeTab.HSL -> {
                    RecipeSectionTitle("تعديل الألوان الانتقائي (6 نطاقات)")
                    Text(
                        text = "عدّل كل لون وحده بدون التأثير على الأبيض أو الرمادي أو بقية ألوان الصورة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CineTextSecondary
                    )
                    HslBandSelector(
                        selectedBand = selectedHslBand,
                        isBandModified = { idx ->
                            abs(adj.hueBands.hueDeg[idx]) > 0.2f ||
                                abs(adj.hueBands.satMult[idx] - 1f) > 0.01f ||
                                abs(adj.hueBands.lumShift[idx]) > 0.005f
                        },
                        onSelect = { selectedHslBand = it }
                    )
                    val meta = HSL_BAND_METAS[selectedHslBand]
                    val curHue = adj.hueBands.hueDeg[selectedHslBand]
                    val curSat = adj.hueBands.satMult[selectedHslBand]
                    val curLum = adj.hueBands.lumShift[selectedHslBand]

                    RecipeSlider(
                        label = "انزياح اللون — ${meta.labelAr} (Hue)",
                        value = curHue,
                        range = -35f..35f,
                        valueLabel = "${if (curHue > 0.2f) "+" else ""}${curHue.roundToInt()}°",
                        defaultValue = 0f
                    ) { v ->
                        viewModel.updateAdjustments { it.copy(hueBands = copyBand(it.hueBands, selectedHslBand, hue = v)) }
                    }
                    RecipeSlider(
                        label = "تشبع ${meta.labelAr} (Saturation)",
                        value = curSat,
                        range = 0f..2f,
                        valueLabel = "${((curSat - 1f) * 100).roundToInt().let { if (it > 0) "+$it" else "$it" }}%",
                        defaultValue = 1f
                    ) { v ->
                        viewModel.updateAdjustments { it.copy(hueBands = copyBand(it.hueBands, selectedHslBand, sat = v)) }
                    }
                    RecipeSlider(
                        label = "سطوع ${meta.labelAr} (Luminance)",
                        value = curLum,
                        range = -0.3f..0.3f,
                        valueLabel = formatSigned(curLum),
                        defaultValue = 0f
                    ) { v ->
                        viewModel.updateAdjustments { it.copy(hueBands = copyBand(it.hueBands, selectedHslBand, lum = v)) }
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.updateAdjustments {
                                it.copy(hueBands = copyBand(it.hueBands, selectedHslBand, hue = 0f, sat = 1f, lum = 0f))
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("تصفير لون «${meta.labelAr}»", color = CineTextPrimary, fontSize = 12.sp)
                    }
                }

                RecipeTab.TEXTURE -> {
                    RecipeSectionTitle("ملمس الفيلم (Texture)")
                    RecipeSlider("كثافة التحبيب (Grain)", adj.grainIntensity, -0.4f..1f, formatSigned(adj.grainIntensity), defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(grainIntensity = v) }
                    }
                    RecipeSlider("حجم التحبيب (Grain Size)", adj.grainSize, 0f..1f, "${(adj.grainSize * 100).roundToInt()}%", defaultValue = uiState.activeLook.grainSize) { v ->
                        viewModel.updateAdjustments { it.copy(grainSize = v) }
                    }
                    RecipeSlider("توهج الفيلم (Halation)", adj.halation, 0f..1f, "${(adj.halation * 100).roundToInt()}%", defaultValue = 0f) { v ->
                        viewModel.updateAdjustments { it.copy(halation = v) }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    RecipeSectionTitle("تصدير 3D LUT حقيقي")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(CineSurface)
                            .border(1.dp, CineBorder, RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "حوّل وصفتك إلى ملف .cube قياسي بدقة 33×33×33 (Rec.709) يمكنك استخدامه في DaVinci Resolve أو Blackmagic Camera أو مشاركته.",
                            style = MaterialTheme.typography.bodySmall,
                            color = CineTextSecondary
                        )
                        Button(
                            onClick = {
                                exportCubeName = "${uiState.activeLook.shortCode}_Recipe"
                                showCubeExportDialog = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineOnAmber),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("تصدير .cube إلى Downloads/CineLUT", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showBasePicker) {
        BaseLookPickerSheet(
            looks = allLooks,
            currentBaseId = currentBaseId,
            onSelect = { chosen -> viewModel.switchBaseLookPreservingEdits(chosen) },
            onDismiss = { showBasePicker = false }
        )
    }

    if (showSaveDialog) {
        val editingExistingId = uiState.activeLook.recipeDbId
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = CineSurfaceElevated,
            title = {
                Text(
                    text = if (editingExistingId != null) "حفظ تعديلات الوصفة" else "حفظ كوصفة مخصصة",
                    color = CineTextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = recipeName,
                        onValueChange = { recipeName = it },
                        label = { Text("اسم الوصفة") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CineAmber,
                            unfocusedBorderColor = CineBorder,
                            focusedTextColor = CineTextPrimary,
                            unfocusedTextColor = CineTextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (filterLists.isNotEmpty()) {
                        Text(
                            text = "القائمة:",
                            style = MaterialTheme.typography.bodySmall,
                            color = CineTextSecondary
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val noneSelected = selectedSaveListId == null
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (noneSelected) CineAmber.copy(alpha = 0.2f) else CineSurface)
                                    .border(1.dp, if (noneSelected) CineAmber else CineBorder, RoundedCornerShape(8.dp))
                                    .clickable { selectedSaveListId = null }
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("بدون", fontSize = 11.sp, color = if (noneSelected) CineAmber else CineTextSecondary)
                            }
                            filterLists.forEach { list ->
                                val picked = selectedSaveListId == list.id
                                val col = androidx.compose.ui.graphics.Color(list.colorHex)
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (picked) col.copy(alpha = 0.22f) else CineSurface)
                                        .border(1.dp, if (picked) col else CineBorder, RoundedCornerShape(8.dp))
                                        .clickable { selectedSaveListId = list.id }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = list.name,
                                        fontSize = 11.sp,
                                        color = if (picked) CineTextPrimary else CineTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    if (editingExistingId != null) {
                        Text(
                            text = "يمكنك تحديث الوصفة الحالية أو حفظ نسخة جديدة باسم مختلف.",
                            style = MaterialTheme.typography.bodySmall,
                            color = CineTextSecondary
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveCurrentAsRecipe(recipeName, overwriteId = editingExistingId, listId = selectedSaveListId)
                        showSaveDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineOnAmber)
                ) {
                    Text(if (editingExistingId != null) "تحديث" else "حفظ")
                }
            },
            dismissButton = {
                Row {
                    if (editingExistingId != null) {
                        TextButton(onClick = {
                            viewModel.saveCurrentAsRecipe(recipeName, overwriteId = null, listId = selectedSaveListId)
                            showSaveDialog = false
                        }) {
                            Text("حفظ كجديدة", color = CineAmber)
                        }
                    }
                    TextButton(onClick = { showSaveDialog = false }) {
                        Text("إلغاء", color = CineTextSecondary)
                    }
                }
            }
        )
    }

    if (showCubeExportDialog) {
        AlertDialog(
            onDismissRequest = { showCubeExportDialog = false },
            containerColor = CineSurfaceElevated,
            title = { Text("تصدير ملف .cube", color = CineTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = exportCubeName,
                        onValueChange = { exportCubeName = it },
                        label = { Text("اسم الملف (بدون .cube)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CineAmber,
                            unfocusedBorderColor = CineBorder,
                            focusedTextColor = CineTextPrimary,
                            unfocusedTextColor = CineTextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "سيُحفظ بدقة 33×33×33 (Rec.709) في مجلد Downloads/CineLUT مع إمكانية مشاركته مباشرة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CineTextSecondary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val title = exportCubeName
                        showCubeExportDialog = false
                        viewModel.exportCurrentRecipeAsCube(title) { uri, _ ->
                            if (uri != null) {
                                try {
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/octet-stream"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(share, "مشاركة ملف .cube"))
                                } catch (_: Exception) {
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineOnAmber)
                ) {
                    Text("تصدير ومشاركة")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCubeExportDialog = false }) {
                    Text("إلغاء", color = CineTextSecondary)
                }
            }
        )
    }
}

private fun copyBand(
    src: HueBandShifts,
    band: Int,
    hue: Float? = null,
    sat: Float? = null,
    lum: Float? = null
): HueBandShifts {
    val h = src.hueDeg.copyOf()
    val s = src.satMult.copyOf()
    val l = src.lumShift.copyOf()
    if (hue != null) h[band] = hue
    if (sat != null) s[band] = sat
    if (lum != null) l[band] = lum
    return HueBandShifts(hueDeg = h, satMult = s, lumShift = l)
}

private fun formatSigned(v: Float): String {
    val r = (v * 100).roundToInt()
    return if (r > 0) "+$r" else "$r"
}
