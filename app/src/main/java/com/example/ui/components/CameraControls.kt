package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.camera.Camera2Controller
import com.example.camera.ManualCameraSettings
import com.example.lut.FilmLook
import com.example.ui.ActiveDial
import com.example.ui.MainUiState
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineSafeGreen
import com.example.ui.theme.CineSurface
import com.example.ui.theme.CineSurfaceElevated
import com.example.ui.theme.CineTextMuted
import com.example.ui.theme.CineTextPrimary
import com.example.ui.theme.CineTextSecondary
import com.example.ui.theme.CineVoid
import com.example.ui.theme.TelemetryMonoFontFamily
import kotlin.math.roundToInt

@Composable
fun LookCarouselCard(
    look: FilmLook,
    thumbBitmap: android.graphics.Bitmap?,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(74.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) CineAmber.copy(alpha = 0.2f) else CineVoid.copy(alpha = 0.65f))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) CineAmber else CineBorder.copy(alpha = 0.7f),
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(CineSurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            if (thumbBitmap != null) {
                Image(
                    bitmap = thumbBitmap.asImageBitmap(),
                    contentDescription = look.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(look.badgeColor)
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(2.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(CineVoid.copy(alpha = 0.8f))
                    .padding(horizontal = 3.dp, vertical = 1.dp)
            ) {
                Text(
                    text = look.shortCode,
                    fontFamily = TelemetryMonoFontFamily,
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = look.badgeColor
                )
            }
        }
        Text(
            text = look.name.substringBefore(" /"),
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) CineAmber else CineTextPrimary,
            fontSize = 9.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp, bottom = 1.dp, start = 2.dp, end = 2.dp)
        )
    }
}

@Composable
fun ManualDialPanel(
    uiState: MainUiState,
    onUpdateManual: ((ManualCameraSettings) -> ManualCameraSettings) -> Unit,
    onUpdateIntensity: (Float) -> Unit,
    onClose: () -> Unit
) {
    val s = uiState.manualSettings
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CineSurface.copy(alpha = 0.94f))
            .border(1.dp, CineBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (uiState.activeDial) {
            ActiveDial.INTENSITY -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("قوة الفلتر (${uiState.activeLook.name})", style = MaterialTheme.typography.bodyMedium, color = CineTextPrimary)
                    Text("${(uiState.adjustments.intensity * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge, color = CineAmber)
                }
                Slider(
                    value = uiState.adjustments.intensity,
                    onValueChange = onUpdateIntensity,
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(thumbColor = CineAmber, activeTrackColor = CineAmber)
                )
            }
            ActiveDial.ISO -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("حساسية الضوء (ISO)", style = MaterialTheme.typography.bodyMedium, color = CineTextPrimary)
                    TelemetryPill(
                        label = "MODE",
                        value = if (s.autoExposure) "AUTO" else "MANUAL",
                        active = !s.autoExposure,
                        onClick = { onUpdateManual { it.copy(autoExposure = !it.autoExposure) } }
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Camera2Controller.ISO_STEPS.forEach { iso ->
                        val active = !s.autoExposure && s.iso == iso
                        TelemetryPill(
                            label = "ISO",
                            value = "$iso",
                            active = active,
                            onClick = { onUpdateManual { it.copy(autoExposure = false, iso = iso) } }
                        )
                    }
                }
            }
            ActiveDial.SHUTTER -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("سرعة الغالق (Shutter)", style = MaterialTheme.typography.bodyMedium, color = CineTextPrimary)
                    TelemetryPill(
                        label = "MODE",
                        value = if (s.autoExposure) "AUTO" else "MANUAL",
                        active = !s.autoExposure,
                        onClick = { onUpdateManual { it.copy(autoExposure = !it.autoExposure) } }
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Camera2Controller.SHUTTER_DENOMS.forEach { d ->
                        val active = !s.autoExposure && s.shutterDenom == d
                        TelemetryPill(
                            label = "SEC",
                            value = "1/$d",
                            active = active,
                            onClick = { onUpdateManual { it.copy(autoExposure = false, shutterDenom = d) } }
                        )
                    }
                }
            }
            ActiveDial.WB -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("توازن البياض (${s.kelvin}K)", style = MaterialTheme.typography.bodyMedium, color = CineTextPrimary)
                    TelemetryPill(
                        label = "WB",
                        value = if (s.autoWhiteBalance) "AUTO" else "MANUAL",
                        active = !s.autoWhiteBalance,
                        onClick = { onUpdateManual { it.copy(autoWhiteBalance = !it.autoWhiteBalance) } }
                    )
                }
                Slider(
                    value = s.kelvin.toFloat(),
                    onValueChange = { k -> onUpdateManual { it.copy(autoWhiteBalance = false, kelvin = k.roundToInt()) } },
                    valueRange = 2500f..8500f,
                    colors = SliderDefaults.colors(thumbColor = CineAmber, activeTrackColor = CineAmber)
                )
            }
            ActiveDial.EV -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("تعويض التعريض (EV)", style = MaterialTheme.typography.bodyMedium, color = CineTextPrimary)
                    Text(Camera2Controller.formatEv(s.evOffset), style = MaterialTheme.typography.labelLarge, color = CineAmber)
                }
                Slider(
                    value = s.evOffset,
                    onValueChange = { ev -> onUpdateManual { it.copy(autoExposure = true, evOffset = ev) } },
                    valueRange = -2f..2f,
                    colors = SliderDefaults.colors(thumbColor = CineAmber, activeTrackColor = CineAmber)
                )
            }
            ActiveDial.FOCUS -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("التركيز البؤري (Focus)", style = MaterialTheme.typography.bodyMedium, color = CineTextPrimary)
                    TelemetryPill(
                        label = "AF",
                        value = if (s.autoFocus) "AUTO" else "MF",
                        active = !s.autoFocus,
                        accent = CineSafeGreen,
                        onClick = { onUpdateManual { it.copy(autoFocus = !it.autoFocus) } }
                    )
                }
                Slider(
                    value = s.focusDistanceNorm,
                    onValueChange = { d -> onUpdateManual { it.copy(autoFocus = false, focusDistanceNorm = d) } },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(thumbColor = CineSafeGreen, activeTrackColor = CineSafeGreen)
                )
            }
            ActiveDial.NONE -> Unit
        }
    }
}

@Composable
fun ModeChip(
    label: String,
    selected: Boolean,
    color: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(13.dp))
            .background(if (selected) color.copy(alpha = 0.25f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) color else CineTextMuted,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            fontSize = 11.sp
        )
    }
}

@Composable
fun ToolChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) CineAmber.copy(alpha = 0.20f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) CineAmber else CineTextSecondary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (active) CineAmber else CineTextSecondary,
            fontSize = 10.sp
        )
    }
}
