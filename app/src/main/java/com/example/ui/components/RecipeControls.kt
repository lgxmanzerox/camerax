package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.lut.FilmLook
import com.example.lut.LookCategory
import com.example.ui.theme.CineAmber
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

/**
 * Fujifilm-style interactive 2D White Balance Shift Grid (Red/Cyan on X, Blue/Amber on Y).
 */
@Composable
fun FujiWbShiftGrid(
    redShift: Float,
    blueShift: Float,
    onShiftChange: (red: Float, blue: Float) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val curOnShift by rememberUpdatedState(onShiftChange)
    val rInt = (redShift * 9f).roundToInt()
    val bInt = (blueShift * 9f).roundToInt()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CineSurface)
            .border(1.dp, CineBorder.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "شبكة WB Shift (Fuji 2D)",
                    style = MaterialTheme.typography.bodySmall,
                    color = CineTextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "R:${if (rInt > 0) "+$rInt" else "$rInt"}  •  B:${if (bInt > 0) "+$bInt" else "$bInt"}",
                    fontFamily = TelemetryMonoFontFamily,
                    fontSize = 11.sp,
                    color = CineAmber,
                    fontWeight = FontWeight.Bold
                )
            }
            IconButton(
                onClick = onReset,
                modifier = Modifier.testTag("wb_grid_reset_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.RestartAlt,
                    contentDescription = "تصفير WB Shift",
                    tint = CineTextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CineVoid)
                .border(1.dp, CineBorder, RoundedCornerShape(10.dp))
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val nx = ((offset.x / size.width.toFloat()) * 2f - 1f).coerceIn(-1f, 1f)
                        val ny = -((offset.y / size.height.toFloat()) * 2f - 1f).coerceIn(-1f, 1f)
                        curOnShift(nx, ny)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val nx = ((change.position.x / size.width.toFloat()) * 2f - 1f).coerceIn(-1f, 1f)
                        val ny = -((change.position.y / size.height.toFloat()) * 2f - 1f).coerceIn(-1f, 1f)
                        curOnShift(nx, ny)
                    }
                }
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                // Subtle color quadrant tint background
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color(0xFF0EA5E9).copy(alpha = 0.14f), Color.Transparent, Color(0xFFEF4444).copy(alpha = 0.16f))
                    )
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(Color(0xFF3B82F6).copy(alpha = 0.18f), Color.Transparent, Color(0xFFF59E0B).copy(alpha = 0.16f))
                    )
                )

                // Grid lines
                val gridColor = Color.White.copy(alpha = 0.10f)
                for (i in 1..5) {
                    val x = w * i / 6f
                    val y = h * i / 6f
                    drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                    drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                }
                // Center axes
                drawLine(Color.White.copy(alpha = 0.30f), Offset(w / 2f, 0f), Offset(w / 2f, h), strokeWidth = 1.4f)
                drawLine(Color.White.copy(alpha = 0.30f), Offset(0f, h / 2f), Offset(w, h / 2f), strokeWidth = 1.4f)

                // Draggable indicator dot
                val px = ((redShift + 1f) * 0.5f).coerceIn(0f, 1f) * w
                val py = ((1f - blueShift) * 0.5f).coerceIn(0f, 1f) * h
                drawCircle(color = CineAmber.copy(alpha = 0.25f), radius = 16.dp.toPx(), center = Offset(px, py))
                drawCircle(color = CineAmber, radius = 7.dp.toPx(), center = Offset(px, py))
                drawCircle(color = CineVoid, radius = 7.dp.toPx(), center = Offset(px, py), style = Stroke(width = 2.dp.toPx()))
            }

            Text("B+", fontSize = 10.sp, fontFamily = TelemetryMonoFontFamily, color = Color(0xFF93C5FD), modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp))
            Text("Y+", fontSize = 10.sp, fontFamily = TelemetryMonoFontFamily, color = Color(0xFFFCD34D), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp))
            Text("C", fontSize = 10.sp, fontFamily = TelemetryMonoFontFamily, color = Color(0xFF67E8F9), modifier = Modifier.align(Alignment.CenterStart).padding(start = 6.dp))
            Text("R+", fontSize = 10.sp, fontFamily = TelemetryMonoFontFamily, color = Color(0xFFFCA5A5), modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp))
        }
    }
}

/**
 * Full-spectrum hue slider used for split toning (Shadows & Highlights independently).
 */
@Composable
fun HueSpectrumSlider(
    label: String,
    hueDeg: Float,
    strength: Float,
    onHueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val curOnHue by rememberUpdatedState(onHueChange)
    val swatchColor = Color.hsl(((hueDeg % 360f) + 360f) % 360f, 0.85f, 0.55f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CineSurface)
            .border(1.dp, CineBorder.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(if (strength > 0.01f) swatchColor else swatchColor.copy(alpha = 0.35f))
                        .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                )
                Text(text = label, style = MaterialTheme.typography.bodySmall, color = CineTextPrimary)
            }
            Text(
                text = "${hueDeg.roundToInt()}°",
                fontFamily = TelemetryMonoFontFamily,
                fontSize = 11.sp,
                color = CineAmber,
                fontWeight = FontWeight.Bold
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .clip(RoundedCornerShape(12.dp))
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        curOnHue(((offset.x / size.width.toFloat()).coerceIn(0f, 1f)) * 360f)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        curOnHue(((change.position.x / size.width.toFloat()).coerceIn(0f, 1f)) * 360f)
                    }
                }
        ) {
            val rainbow = List(13) { i -> Color.hsl(i * 30f % 360f, 0.85f, 0.54f) }
            drawRoundRect(
                brush = Brush.horizontalGradient(rainbow),
                cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
            )
            val x = (hueDeg.coerceIn(0f, 360f) / 360f) * size.width
            drawCircle(color = Color.White, radius = 9.dp.toPx(), center = Offset(x, size.height / 2f))
            drawCircle(color = swatchColor, radius = 6.dp.toPx(), center = Offset(x, size.height / 2f))
        }
    }
}

data class HslBandMeta(
    val index: Int,
    val labelAr: String,
    val color: Color
)

val HSL_BAND_METAS = listOf(
    HslBandMeta(0, "أحمر", Color(0xFFEF4444)),
    HslBandMeta(1, "أصفر", Color(0xFFEAB308)),
    HslBandMeta(2, "أخضر", Color(0xFF22C55E)),
    HslBandMeta(3, "سماوي", Color(0xFF06B6D4)),
    HslBandMeta(4, "أزرق", Color(0xFF3B82F6)),
    HslBandMeta(5, "أرجواني", Color(0xFFD946EF))
)

@Composable
fun HslBandSelector(
    selectedBand: Int,
    isBandModified: (Int) -> Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HSL_BAND_METAS.forEach { band ->
            val selected = selectedBand == band.index
            val edited = isBandModified(band.index)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) band.color.copy(alpha = 0.22f) else CineSurface)
                    .border(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) band.color else CineBorder.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable { onSelect(band.index) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(band.color)
                )
                Text(
                    text = band.labelAr,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) CineTextPrimary else CineTextSecondary
                )
                if (edited) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(CineAmber)
                    )
                }
            }
        }
    }
}

@Composable
fun RecipeSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = CineAmber,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

@Composable
fun RecipeSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    defaultValue: Float? = null,
    onValueChange: (Float) -> Unit
) {
    val isEdited = defaultValue != null && abs(value - defaultValue) > 0.005f
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CineSurface)
            .border(
                1.dp,
                if (isEdited) CineAmber.copy(alpha = 0.45f) else CineBorder.copy(alpha = 0.7f),
                RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = CineTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (isEdited && defaultValue != null) {
                    Text(
                        text = "↺",
                        fontSize = 13.sp,
                        color = CineTextSecondary,
                        modifier = Modifier
                            .clickable { onValueChange(defaultValue) }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = valueLabel,
                    fontFamily = TelemetryMonoFontFamily,
                    fontSize = 11.sp,
                    color = if (isEdited) CineAmber else CineTextSecondary,
                    fontWeight = FontWeight.Bold
                )
            }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BaseLookPickerSheet(
    looks: List<FilmLook>,
    currentBaseId: String,
    onSelect: (FilmLook) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CineSurfaceElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "اختر الفلتر الأساسي للوصفة",
                style = MaterialTheme.typography.titleLarge,
                color = CineTextPrimary
            )
            Text(
                text = "اختر «أصلي» لبناء وصفة من الصفر أو اختر أحد ملفات .cube المستوردة",
                style = MaterialTheme.typography.bodySmall,
                color = CineTextSecondary
            )
            Spacer(modifier = Modifier.height(12.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val baseLooks = looks.filter { it.category != LookCategory.USER_RECIPE }
                items(baseLooks, key = { it.id }) { look ->
                    val selected = look.id == currentBaseId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) CineAmber.copy(alpha = 0.16f) else CineSurface)
                            .border(
                                1.dp,
                                if (selected) CineAmber else CineBorder.copy(alpha = 0.6f),
                                RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                onSelect(look)
                                onDismiss()
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(42.dp)
                                .height(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(look.badgeColor.copy(alpha = 0.22f))
                                .border(1.dp, look.badgeColor.copy(alpha = 0.7f), RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = look.shortCode,
                                fontFamily = TelemetryMonoFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = look.badgeColor
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = look.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = CineTextPrimary
                            )
                            Text(
                                text = look.descriptionAr,
                                style = MaterialTheme.typography.bodySmall,
                                color = CineTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = CineAmber,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
