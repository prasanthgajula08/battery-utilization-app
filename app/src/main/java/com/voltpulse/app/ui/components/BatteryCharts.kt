package com.voltpulse.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.voltpulse.app.model.BatterySample
import com.voltpulse.app.model.HourlyDrainBucket
import com.voltpulse.app.model.TempUnit
import com.voltpulse.app.ui.theme.ChargeEmeraldDark
import com.voltpulse.app.ui.theme.ChargeEmeraldLight
import com.voltpulse.app.ui.theme.DrainAmberDark
import com.voltpulse.app.ui.theme.DrainAmberLight
import com.voltpulse.app.ui.theme.DrainHotDark
import com.voltpulse.app.ui.theme.DrainHotLight
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

fun formatDurationShort(ms: Long?): String {
    if (ms == null || ms <= 0L) return "--"
    val totalMins = (ms / 60_000L).coerceAtLeast(1L)
    val days = totalMins / (60L * 24L)
    val hours = (totalMins % (60L * 24L)) / 60L
    val mins = totalMins % 60L
    return when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> "${hours}h ${mins}m"
        else -> "${mins}m"
    }
}

fun formatTemp(tempC: Double?, unit: TempUnit): String {
    if (tempC == null) return "--"
    return when (unit) {
        TempUnit.CELSIUS -> String.format(Locale.US, "%.1f°C", tempC)
        TempUnit.FAHRENHEIT -> String.format(Locale.US, "%.1f°F", tempC * 9.0 / 5.0 + 32.0)
    }
}

fun formatCurrentMa(ma: Double?): String {
    if (ma == null) return "--"
    val rounded = ma.roundToInt()
    val sign = when {
        rounded > 0 -> "+"
        rounded < 0 -> "-"
        else -> ""
    }
    return "$sign${abs(rounded)} mA"
}

fun formatWatts(watts: Double?): String {
    if (watts == null) return "--"
    val sign = when {
        watts > 0.05 -> "+"
        watts < -0.05 -> "-"
        else -> ""
    }
    return String.format(Locale.US, "%s%.2f W", sign, abs(watts))
}

fun formatDrainRate(pctPerHr: Double?): String {
    if (pctPerHr == null) return "--"
    return String.format(Locale.US, "%.1f%%/hr", pctPerHr)
}

@Composable
fun semanticChargeColor(): Color = if (isSystemInDarkTheme()) ChargeEmeraldDark else ChargeEmeraldLight

@Composable
fun semanticAmberColor(): Color = if (isSystemInDarkTheme()) DrainAmberDark else DrainAmberLight

@Composable
fun semanticHotColor(): Color = if (isSystemInDarkTheme()) DrainHotDark else DrainHotLight

@Composable
fun HeroBatteryGauge(
    levelPercent: Int,
    isCharging: Boolean,
    drainSeverityColor: Color,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val animatedSweep by animateFloatAsState(
        targetValue = (levelPercent.coerceIn(0, 100) / 100f) * 250f,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "battery_arc"
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val activeColor = if (isCharging) semanticChargeColor() else drainSeverityColor

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(164.dp)
    ) {
        Canvas(modifier = Modifier.size(156.dp)) {
            val strokeWidth = 14.dp.toPx()
            val inset = strokeWidth / 2f
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            val topLeft = Offset(inset, inset)

            // Background track
            drawArc(
                color = trackColor,
                startAngle = 145f,
                sweepAngle = 250f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )

            // Active progress arc
            drawArc(
                color = activeColor,
                startAngle = 145f,
                sweepAngle = animatedSweep.coerceAtLeast(4f),
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (isCharging) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = "Charging",
                    tint = activeColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = "$levelPercent%",
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = activeColor,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun LiveCurrentSparkline(
    readingsMa: List<Double>,
    isCharging: Boolean,
    modifier: Modifier = Modifier
) {
    val accent = if (isCharging) semanticChargeColor() else MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

    if (readingsMa.size < 2) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .fillMaxWidth()
                .height(84.dp)
        ) {
            Text(
                text = "Sampling live current sensor...",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val magnitudes = readingsMa.map { abs(it) }
    val minVal = (magnitudes.minOrNull() ?: 0.0) * 0.85
    val maxVal = max((magnitudes.maxOrNull() ?: 100.0) * 1.12, minVal + 80.0)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(92.dp)
    ) {
        val w = size.width
        val h = size.height
        val padTop = 10.dp.toPx()
        val padBottom = 10.dp.toPx()
        val usableH = (h - padTop - padBottom).coerceAtLeast(1f)

        // Subtle dashed mid reference line
        drawLine(
            color = gridColor,
            start = Offset(0f, padTop + usableH * 0.5f),
            end = Offset(w, padTop + usableH * 0.5f),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
        )

        val stepX = w / (magnitudes.size - 1).coerceAtLeast(1)
        val points = magnitudes.mapIndexed { idx, value ->
            val norm = ((value - minVal) / (maxVal - minVal)).toFloat().coerceIn(0f, 1f)
            Offset(
                x = idx * stepX,
                y = padTop + usableH * (1f - norm)
            )
        }

        val linePath = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 1 until points.size) {
                val p0 = points[i - 1]
                val p1 = points[i]
                val midX = (p0.x + p1.x) / 2f
                cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
            }
        }

        val fillPath = Path().apply {
            addPath(linePath)
            lineTo(points.last().x, h)
            lineTo(points.first().x, h)
            close()
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(accent.copy(alpha = 0.28f), accent.copy(alpha = 0.01f)),
                startY = padTop,
                endY = h
            )
        )

        drawPath(
            path = linePath,
            color = accent,
            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
        )

        // Live pulse tip dot
        val lastPt = points.last()
        drawCircle(color = accent.copy(alpha = 0.24f), radius = 8.dp.toPx(), center = lastPt)
        drawCircle(color = accent, radius = 4.dp.toPx(), center = lastPt)
    }
}

@Composable
fun BatteryTimelineChart(
    samples: List<BatterySample>,
    tempUnit: TempUnit,
    resolveAppName: (String) -> String,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val chargeColor = semanticChargeColor()
    val screenBarColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerHigh

    var scrubbedIndex by remember(samples.size) { mutableStateOf<Int?>(null) }
    val timeFormatter = remember { SimpleDateFormat("h:mm a", Locale.US) }

    if (samples.size < 2) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(18.dp),
            modifier = modifier.fillMaxWidth()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 28.dp)
            ) {
                Text(
                    text = "Building your battery timeline",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "VoltPulse records event-driven snapshots whenever your battery level, screen, or charger changes. Leave the live monitor on for a rich interactive curve.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    val startTs = samples.first().ts
    val endTs = samples.last().ts
    val spanTs = max(endTs - startTs, 60_000L)

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        val selected = scrubbedIndex?.let { samples.getOrNull(it) }
        if (selected != null) {
            Surface(
                color = surfaceColor,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${timeFormatter.format(Date(selected.ts))} · ${selected.lvl}% · ${formatCurrentMa(selected.ma.toDouble())}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val stateText = buildString {
                            append(if (selected.chg) "Charging" else if (selected.scr) "Screen On" else "Screen Off")
                            append(" · ${formatTemp(selected.temperatureC, tempUnit)}")
                            if (selected.pkg.isNotBlank() && selected.scr) {
                                append(" · ${resolveAppName(selected.pkg)}")
                            }
                        }
                        Text(
                            text = stateText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            Text(
                text = "Touch & drag chart to inspect exact drain, temp & active app",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .pointerInput(samples) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val targetTs = startTs + (spanTs * frac).toLong()
                        scrubbedIndex = samples.indices.minByOrNull { abs(samples[it].ts - targetTs) }
                    }
                }
                .pointerInput(samples) {
                    detectHorizontalDragGestures(
                        onDragEnd = { },
                        onHorizontalDrag = { change, _ ->
                            val frac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val targetTs = startTs + (spanTs * frac).toLong()
                            scrubbedIndex = samples.indices.minByOrNull { abs(samples[it].ts - targetTs) }
                        }
                    )
                }
        ) {
            val w = size.width
            val h = size.height
            val padTop = 12.dp.toPx()
            val screenStripH = 8.dp.toPx()
            val padBottom = 18.dp.toPx()
            val chartH = (h - padTop - padBottom).coerceAtLeast(1f)

            // 25%, 50%, 75%, 100% gridlines
            listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { frac ->
                val y = padTop + chartH * (1f - frac)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = if (frac > 0f) PathEffect.dashPathEffect(floatArrayOf(6f, 8f)) else null
                )
            }

            val pts = samples.map { s ->
                val x = ((s.ts - startTs).toFloat() / spanTs.toFloat()).coerceIn(0f, 1f) * w
                val y = padTop + chartH * (1f - (s.lvl.coerceIn(0, 100) / 100f))
                Offset(x, y)
            }

            // Soft gradient fill under entire curve
            val fullPath = Path().apply {
                moveTo(pts.first().x, pts.first().y)
                for (i in 1 until pts.size) {
                    val p0 = pts[i - 1]
                    val p1 = pts[i]
                    val midX = (p0.x + p1.x) / 2f
                    cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                }
            }
            val fillPath = Path().apply {
                addPath(fullPath)
                lineTo(pts.last().x, padTop + chartH)
                lineTo(pts.first().x, padTop + chartH)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(primaryColor.copy(alpha = 0.24f), primaryColor.copy(alpha = 0.02f)),
                    startY = padTop,
                    endY = padTop + chartH
                )
            )

            // Draw color-coded curve segments (charging vs discharging) + Screen-On activity strip
            for (i in 1 until pts.size) {
                val p0 = pts[i - 1]
                val p1 = pts[i]
                val sPrev = samples[i - 1]
                val sCurr = samples[i]
                val segColor = if (sCurr.chg || sPrev.chg) chargeColor else primaryColor

                val segPath = Path().apply {
                    moveTo(p0.x, p0.y)
                    val midX = (p0.x + p1.x) / 2f
                    cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                }
                drawPath(
                    path = segPath,
                    color = segColor,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                )

                if (sPrev.scr) {
                    val barY = h - screenStripH
                    drawRoundRect(
                        color = screenBarColor.copy(alpha = 0.65f),
                        topLeft = Offset(p0.x, barY),
                        size = Size((p1.x - p0.x).coerceAtLeast(2f), screenStripH * 0.65f),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }
            }

            // Crosshair for scrubbed point
            scrubbedIndex?.let { idx ->
                val pt = pts.getOrNull(idx) ?: return@let
                drawLine(
                    color = primaryColor.copy(alpha = 0.6f),
                    start = Offset(pt.x, padTop),
                    end = Offset(pt.x, padTop + chartH),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                )
                drawCircle(color = primaryColor.copy(alpha = 0.25f), radius = 10.dp.toPx(), center = pt)
                drawCircle(color = primaryColor, radius = 5.dp.toPx(), center = pt)
            }
        }

        // Axis time labels + legend
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = timeFormatter.format(Date(startTs)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot(color = primaryColor, label = "Drain")
                LegendDot(color = chargeColor, label = "Charge")
                LegendDot(color = screenBarColor, label = "Screen On")
            }
            Text(
                text = timeFormatter.format(Date(endTs)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun HourlyDrainBarChart(
    buckets: List<HourlyDrainBucket>,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val chargeColor = semanticChargeColor()
    val amber = semanticAmberColor()
    val hot = semanticHotColor()
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest

    var selectedIdx by remember { mutableStateOf<Int?>(null) }
    val maxDrain = max(buckets.maxOfOrNull { it.drainPctPerHr } ?: 12.0, 10.0)

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        val selected = selectedIdx?.let { buckets.getOrNull(it) }
        if (selected != null) {
            val detail = if (selected.wasCharging) {
                "${selected.label}: Charging hour"
            } else if (selected.drainPctPerHr > 0.05) {
                "${selected.label}: ${formatDrainRate(selected.drainPctPerHr)} · ${selected.avgMa.roundToInt()} mA avg · ${(selected.screenOnFraction * 100).roundToInt()}% screen on"
            } else {
                "${selected.label}: No discharge samples recorded"
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Text(
                text = "Tap any hour bar to inspect drain rate (%/hr)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
                .pointerInput(buckets) {
                    detectTapGestures { offset ->
                        if (buckets.isEmpty()) return@detectTapGestures
                        val idx = ((offset.x / size.width.coerceAtLeast(1)) * buckets.size)
                            .toInt()
                            .coerceIn(0, buckets.lastIndex)
                        selectedIdx = idx
                    }
                }
        ) {
            if (buckets.isEmpty()) return@Canvas
            val barSlot = size.width / buckets.size
            val barWidth = (barSlot * 0.56f).coerceAtLeast(6.dp.toPx())
            val maxBarH = size.height - 8.dp.toPx()

            buckets.forEachIndexed { idx, bucket ->
                val x = idx * barSlot + (barSlot - barWidth) / 2f
                // Background track
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(x, 4.dp.toPx()),
                    size = Size(barWidth, maxBarH),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                )

                val frac = when {
                    bucket.wasCharging -> 0.45f
                    bucket.drainPctPerHr > 0.05 -> (bucket.drainPctPerHr / maxDrain).toFloat().coerceIn(0.08f, 1f)
                    else -> 0f
                }

                if (frac > 0f) {
                    val barH = maxBarH * frac
                    val color = when {
                        bucket.wasCharging -> chargeColor
                        bucket.drainPctPerHr >= 14.0 -> hot
                        bucket.drainPctPerHr >= 8.5 -> amber
                        else -> primary
                    }
                    val alpha = if (selectedIdx == null || selectedIdx == idx) 1f else 0.45f
                    drawRoundRect(
                        color = color.copy(alpha = alpha),
                        topLeft = Offset(x, 4.dp.toPx() + (maxBarH - barH)),
                        size = Size(barWidth, barH),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            buckets.forEachIndexed { idx, bucket ->
                if (idx % 3 == 0 || idx == buckets.lastIndex) {
                    Text(
                        text = bucket.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
