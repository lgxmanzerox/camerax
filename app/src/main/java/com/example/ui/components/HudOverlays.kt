package com.example.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AspectGuide
import com.example.data.GridMode
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineSafeGreen
import com.example.ui.theme.CineSurface
import com.example.ui.theme.CineTextPrimary
import com.example.ui.theme.CineTextSecondary
import com.example.ui.theme.CineVoid
import com.example.ui.theme.TelemetryMonoFontFamily
import kotlin.math.abs
import kotlin.math.atan2

@Composable
fun TelemetryPill(
    label: String,
    value: String,
    active: Boolean = false,
    accent: Color = CineAmber,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (active) accent.copy(alpha = 0.20f) else CineVoid.copy(alpha = 0.62f)
    val borderColor = if (active) accent else CineBorder.copy(alpha = 0.65f)
    val valueColor = if (active) accent else CineTextPrimary

    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = CineTextSecondary,
            fontSize = 8.5.sp,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = valueColor,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1
        )
    }
}

@Composable
fun LiveHistogram(
    bins: FloatArray,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .width(104.dp)
            .height(44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(CineVoid.copy(alpha = 0.68f))
            .border(1.dp, CineBorder.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
            .padding(horizontal = 5.dp, vertical = 4.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (bins.isEmpty()) return@Canvas
            val w = size.width
            val h = size.height
            val path = Path().apply {
                moveTo(0f, h)
                bins.forEachIndexed { i, v ->
                    val x = (i.toFloat() / (bins.size - 1).coerceAtLeast(1)) * w
                    val y = h - (v.coerceIn(0f, 1f) * (h - 2f))
                    lineTo(x, y)
                }
                lineTo(w, h)
                close()
            }
            // Subtle quarter grid lines
            drawLine(
                color = CineBorder.copy(alpha = 0.5f),
                start = Offset(w * 0.25f, 0f),
                end = Offset(w * 0.25f, h),
                strokeWidth = 1f
            )
            drawLine(
                color = CineBorder.copy(alpha = 0.5f),
                start = Offset(w * 0.5f, 0f),
                end = Offset(w * 0.5f, h),
                strokeWidth = 1f
            )
            drawLine(
                color = CineBorder.copy(alpha = 0.5f),
                start = Offset(w * 0.75f, 0f),
                end = Offset(w * 0.75f, h),
                strokeWidth = 1f
            )
            drawPath(path = path, color = CineTextPrimary.copy(alpha = 0.30f))
            drawPath(
                path = path,
                color = CineAmber.copy(alpha = 0.90f),
                style = Stroke(width = 1.6f)
            )
        }
        Text(
            text = "LUMA",
            fontFamily = TelemetryMonoFontFamily,
            fontSize = 7.sp,
            color = CineTextSecondary.copy(alpha = 0.8f),
            modifier = Modifier.align(Alignment.TopStart)
        )
    }
}

@Composable
fun AudioVuMeter(
    level: Float,
    modifier: Modifier = Modifier
) {
    val segments = 12
    val clamped = level.coerceIn(0f, 1f)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(CineVoid.copy(alpha = 0.72f))
            .border(1.dp, CineBorder.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "AUD",
            fontFamily = TelemetryMonoFontFamily,
            fontSize = 7.5.sp,
            color = CineTextSecondary,
            modifier = Modifier.padding(end = 2.dp)
        )
        for (i in 0 until segments) {
            val threshold = (i + 1).toFloat() / segments.toFloat()
            val lit = clamped >= threshold - 0.04f
            val segColor = when {
                i >= 10 -> Color(0xFFEF4444) // Clipping red
                i >= 7 -> CineAmber          // Hot amber
                else -> CineSafeGreen        // Safe green
            }
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(10.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (lit) segColor else Color.White.copy(alpha = 0.14f))
            )
        }
    }
}

@Composable
fun FrameGuidesOverlay(
    gridMode: GridMode,
    aspectGuide: AspectGuide,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // Aspect ratio mask bars (cinema scope 2.39:1, 16:9, 4:3, 1:1)
        val targetRatio = aspectGuide.ratio
        if (targetRatio != null && w > 0f && h > 0f) {
            val viewRatio = w / h
            val maskColor = Color.Black.copy(alpha = 0.62f)
            val borderStroke = CineAmber.copy(alpha = 0.45f)
            if (targetRatio > viewRatio) {
                val frameH = w / targetRatio
                val barH = (h - frameH) / 2f
                drawRect(maskColor, topLeft = Offset.Zero, size = Size(w, barH))
                drawRect(maskColor, topLeft = Offset(0f, h - barH), size = Size(w, barH))
                drawLine(borderStroke, Offset(0f, barH), Offset(w, barH), strokeWidth = 1.5f)
                drawLine(borderStroke, Offset(0f, h - barH), Offset(w, h - barH), strokeWidth = 1.5f)
            } else {
                val frameW = h * targetRatio
                val barW = (w - frameW) / 2f
                drawRect(maskColor, topLeft = Offset.Zero, size = Size(barW, h))
                drawRect(maskColor, topLeft = Offset(w - barW, 0f), size = Size(barW, h))
                drawLine(borderStroke, Offset(barW, 0f), Offset(barW, h), strokeWidth = 1.5f)
                drawLine(borderStroke, Offset(w - barW, 0f), Offset(w - barW, h), strokeWidth = 1.5f)
            }
        }

        val lineColor = Color.White.copy(alpha = 0.28f)
        when (gridMode) {
            GridMode.NONE -> Unit
            GridMode.RULE_OF_THIRDS -> {
                for (i in 1..2) {
                    val x = w * i / 3f
                    val y = h * i / 3f
                    drawLine(lineColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1.1f)
                    drawLine(lineColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.1f)
                }
            }
            GridMode.GOLDEN -> {
                val r1 = 0.382f
                val r2 = 0.618f
                drawLine(lineColor, Offset(w * r1, 0f), Offset(w * r1, h), strokeWidth = 1.1f)
                drawLine(lineColor, Offset(w * r2, 0f), Offset(w * r2, h), strokeWidth = 1.1f)
                drawLine(lineColor, Offset(0f, h * r1), Offset(w, h * r1), strokeWidth = 1.1f)
                drawLine(lineColor, Offset(0f, h * r2), Offset(w, h * r2), strokeWidth = 1.1f)
            }
            GridMode.CROSSHAIR -> {
                val cx = w / 2f
                val cy = h / 2f
                val arm = 28.dp.toPx()
                drawLine(CineAmber.copy(alpha = 0.7f), Offset(cx - arm, cy), Offset(cx + arm, cy), strokeWidth = 1.5f)
                drawLine(CineAmber.copy(alpha = 0.7f), Offset(cx, cy - arm), Offset(cx, cy + arm), strokeWidth = 1.5f)
            }
        }
    }
}

/**
 * Real hardware accelerometer horizon spirit leveler.
 */
@Composable
fun HorizonLeveler(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var rollDegrees by remember { mutableFloatStateOf(0f) }

    DisposableEffect(context) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val v = event?.values ?: return
                val angle = Math.toDegrees(atan2(v[0].toDouble(), v[1].toDouble())).toFloat()
                // Smooth damping
                rollDegrees = rollDegrees * 0.80f + angle * 0.20f
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (accel != null) {
            sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose {
            sm?.unregisterListener(listener)
        }
    }

    val isLevel = abs(rollDegrees) < 1.2f
    val color = if (isLevel) CineSafeGreen else CineAmber.copy(alpha = 0.8f)

    Canvas(modifier = modifier.size(160.dp, 40.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        // Fixed outer ticks
        drawLine(Color.White.copy(alpha = 0.4f), Offset(0f, cy), Offset(24.dp.toPx(), cy), strokeWidth = 2f, cap = StrokeCap.Round)
        drawLine(Color.White.copy(alpha = 0.4f), Offset(size.width - 24.dp.toPx(), cy), Offset(size.width, cy), strokeWidth = 2f, cap = StrokeCap.Round)
        // Rotating horizon bar
        rotate(degrees = -rollDegrees.coerceIn(-35f, 35f), pivot = Offset(cx, cy)) {
            drawLine(
                color = color,
                start = Offset(cx - 46.dp.toPx(), cy),
                end = Offset(cx + 46.dp.toPx(), cy),
                strokeWidth = if (isLevel) 3.5f else 2.2f,
                cap = StrokeCap.Round
            )
            drawCircle(color = color, radius = 3.dp.toPx(), center = Offset(cx, cy))
        }
    }
}

@Composable
fun SplitCompareOverlay(
    splitPosition: Float,
    onSplitChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val pos = (change.position.x / size.width.toFloat()).coerceIn(0.05f, 0.95f)
                    onSplitChange(pos)
                }
            }
    ) {
        // Badges on top left/right
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(48.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(CineVoid.copy(alpha = 0.72f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text("أصل", style = MaterialTheme.typography.labelSmall, color = CineTextSecondary)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(CineAmber.copy(alpha = 0.85f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text("LUT", style = MaterialTheme.typography.labelSmall, color = CineVoid, fontWeight = FontWeight.Bold)
            }
        }

        // Visual handle near center-height aligned to splitPosition
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxSize(),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(splitPosition.coerceIn(0.05f, 0.95f)))
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(CineAmber)
                        .border(2.dp, CineVoid, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.CompareArrows,
                        contentDescription = "سحب للمقارنة",
                        tint = CineVoid,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Box(modifier = Modifier.weight((1f - splitPosition).coerceIn(0.05f, 0.95f)))
            }
        }
    }
}
