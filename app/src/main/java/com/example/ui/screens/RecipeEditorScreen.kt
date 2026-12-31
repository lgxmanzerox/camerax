package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.lut.LutGlView
import com.example.ui.CineLutViewModel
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
import kotlin.math.roundToInt

@Composable
fun RecipeEditorScreen(
    viewModel: CineLutViewModel,
    modifier: Modifier = Modifier
) {
    BackHandler { viewModel.navigateBack() }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val activeLutStrip by viewModel.activeLutStrip.collectAsStateWithLifecycle()
    val refBitmap by viewModel.referenceBitmap.collectAsStateWithLifecycle()

    var glViewRef by remember { mutableStateOf<LutGlView?>(null) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var recipeName by remember { mutableStateOf("") }

    val previewBitmap = uiState.studioBitmap ?: refBitmap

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
        onDispose { glViewRef?.onPause() }
    }

    val adj = uiState.adjustments

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CineBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = { viewModel.navigateBack() },
                modifier = Modifier.testTag("recipe_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = CineTextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.recipe_editor_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = CineTextPrimary
                )
                Text(
                    text = "الأساس: ${uiState.activeLook.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = CineAmber
                )
            }
            IconButton(
                onClick = { viewModel.resetAdjustments() },
                modifier = Modifier.testTag("recipe_reset_button")
            ) {
                Icon(Icons.Filled.RestartAlt, contentDescription = "إعادة ضبط", tint = CineTextSecondary)
            }
            Button(
                onClick = {
                    recipeName = "${uiState.activeLook.shortCode} Custom"
                    showSaveDialog = true
                },
                colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineOnAmber),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("recipe_save_button")
            ) {
                Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text("حفظ", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Live GPU Preview window
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.42f)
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
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (uiState.splitCompareEnabled) CineAmber else CineVoid.copy(alpha = 0.78f))
                    .border(1.dp, if (uiState.splitCompareEnabled) CineAmber else CineBorder, RoundedCornerShape(8.dp))
                    .clickable { viewModel.toggleSplitCompare() }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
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

        // Scrollable Fuji-style Recipe Sliders
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.58f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RecipeSectionTitle("الأساس والتباين")
            RecipeSlider("قوة الفلتر (LUT Intensity)", adj.intensity, 0f..1f, "${(adj.intensity * 100).roundToInt()}%") { v ->
                viewModel.updateAdjustments { it.copy(intensity = v) }
            }
            RecipeSlider("التعريض (Exposure EV)", adj.exposureEv, -1.5f..1.5f, formatSigned(adj.exposureEv)) { v ->
                viewModel.updateAdjustments { it.copy(exposureEv = v) }
            }
            RecipeSlider("التباين (Contrast)", adj.contrast, -0.8f..0.8f, formatSigned(adj.contrast)) { v ->
                viewModel.updateAdjustments { it.copy(contrast = v) }
            }
            RecipeSlider("الإضاءة العالية (Highlights)", adj.highlights, -1f..1f, formatSigned(adj.highlights)) { v ->
                viewModel.updateAdjustments { it.copy(highlights = v) }
            }
            RecipeSlider("الظلال (Shadows)", adj.shadows, -1f..1f, formatSigned(adj.shadows)) { v ->
                viewModel.updateAdjustments { it.copy(shadows = v) }
            }
            RecipeSlider("رفع الأسود (Film Fade)", adj.fade, 0f..0.35f, "${(adj.fade * 100).roundToInt()}%") { v ->
                viewModel.updateAdjustments { it.copy(fade = v) }
            }

            RecipeSectionTitle("الألوان وتوازن البياض (Fuji Shift)")
            RecipeSlider("التشبع (Color / Saturation)", adj.saturation, -1f..1f, formatSigned(adj.saturation)) { v ->
                viewModel.updateAdjustments { it.copy(saturation = v) }
            }
            RecipeSlider("Color Chrome Effect", adj.colorChrome, 0f..1f, "${(adj.colorChrome * 100).roundToInt()}%") { v ->
                viewModel.updateAdjustments { it.copy(colorChrome = v) }
            }
            RecipeSlider("WB Shift Red (أحمر)", adj.wbRedShift, -1f..1f, formatSigned(adj.wbRedShift)) { v ->
                viewModel.updateAdjustments { it.copy(wbRedShift = v) }
            }
            RecipeSlider("WB Shift Blue (أزرق)", adj.wbBlueShift, -1f..1f, formatSigned(adj.wbBlueShift)) { v ->
                viewModel.updateAdjustments { it.copy(wbBlueShift = v) }
            }

            RecipeSectionTitle("ملمس الفيلم (Texture)")
            RecipeSlider("كثافة التحبيب (Grain)", adj.grainIntensity, -0.4f..1f, formatSigned(adj.grainIntensity)) { v ->
                viewModel.updateAdjustments { it.copy(grainIntensity = v) }
            }
            RecipeSlider("حجم التحبيب (Grain Size)", adj.grainSize, 0f..1f, "${(adj.grainSize * 100).roundToInt()}%") { v ->
                viewModel.updateAdjustments { it.copy(grainSize = v) }
            }
            RecipeSlider("توهج الفيلم (Halation)", adj.halation, 0f..1f, "${(adj.halation * 100).roundToInt()}%") { v ->
                viewModel.updateAdjustments { it.copy(halation = v) }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = CineSurfaceElevated,
            title = { Text("حفظ كوصفة مخصصة", color = CineTextPrimary) },
            text = {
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
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveCurrentAsRecipe(recipeName)
                        showSaveDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineOnAmber)
                ) {
                    Text("حفظ")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("إلغاء", color = CineTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun RecipeSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = CineAmber,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun RecipeSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onValueChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CineSurface)
            .border(1.dp, CineBorder.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, style = MaterialTheme.typography.bodySmall, color = CineTextPrimary)
            Text(
                text = valueLabel,
                fontFamily = TelemetryMonoFontFamily,
                fontSize = 11.sp,
                color = CineAmber,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = CineAmber,
                activeTrackColor = CineAmber,
                inactiveTrackColor = CineBorder
            )
        )
    }
}

private fun formatSigned(v: Float): String {
    val r = (v * 100).roundToInt()
    return if (r > 0) "+$r" else "$r"
}
