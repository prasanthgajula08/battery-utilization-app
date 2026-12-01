package com.voltpulse.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeviceThermostat
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.voltpulse.app.data.AppUsageAnalyzer
import com.voltpulse.app.model.AppBatteryUsage
import com.voltpulse.app.model.AppSettings
import com.voltpulse.app.model.DrainAnalytics
import com.voltpulse.app.model.LiveBatterySnapshot
import com.voltpulse.app.model.TimeRangeWindow
import com.voltpulse.app.ui.components.BatteryTimelineChart
import com.voltpulse.app.ui.components.HeroBatteryGauge
import com.voltpulse.app.ui.components.LiveCurrentSparkline
import com.voltpulse.app.ui.components.formatCurrentMa
import com.voltpulse.app.ui.components.formatDrainRate
import com.voltpulse.app.ui.components.formatDurationShort
import com.voltpulse.app.ui.components.formatTemp
import com.voltpulse.app.ui.components.formatWatts
import com.voltpulse.app.ui.components.semanticAmberColor
import com.voltpulse.app.ui.components.semanticChargeColor
import com.voltpulse.app.ui.components.semanticHotColor
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun OverviewScreen(
    snapshot: LiveBatterySnapshot?,
    liveSparklineMa: List<Double>,
    analytics: DrainAnalytics,
    topApps: List<AppBatteryUsage>,
    selectedWindow: TimeRangeWindow,
    settings: AppSettings,
    hasUsagePermission: Boolean,
    usageAnalyzer: AppUsageAnalyzer,
    onSelectWindow: (TimeRangeWindow) -> Unit,
    onRequestUsagePermission: () -> Unit,
    onEnableLiveMonitor: () -> Unit,
    onSeeAllApps: () -> Unit,
    onSelectApp: (AppBatteryUsage) -> Unit,
    modifier: Modifier = Modifier
) {
    val level = snapshot?.levelPercent ?: 0
    val isCharging = snapshot?.isCharging == true
    val chargeColor = semanticChargeColor()
    val amberColor = semanticAmberColor()
    val hotColor = semanticHotColor()

    val drainRateNow = analytics.combinedDrainPctPerHr
    val drainSeverityColor = when {
        isCharging -> chargeColor
        level <= 15 || (drainRateNow != null && drainRateNow >= 15.0) -> hotColor
        level <= 30 || (drainRateNow != null && drainRateNow >= 10.0) -> amberColor
        else -> MaterialTheme.colorScheme.primary
    }

    val drainStatusLabel = when {
        snapshot == null -> "Reading sensors..."
        snapshot.isFull -> "Charged Full"
        isCharging -> {
            val w = abs(snapshot.powerWatts)
            when {
                w >= 15.0 -> "Rapid Charge"
                w >= 7.0 -> "Fast Charge"
                else -> "Charging"
            }
        }
        drainRateNow == null -> snapshot.plugType.label
        drainRateNow < 4.5 -> "Ultra Efficient"
        drainRateNow < 9.5 -> "Steady Drain"
        drainRateNow < 14.5 -> "Elevated Drain"
        else -> "Heavy Drain"
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier.fillMaxSize()
    ) {
        // Guided setup card if Usage Access hasn't been granted yet
        if (!hasUsagePermission) {
            item(key = "usage_perm_card") {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .background(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                    CircleShape
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "Unlock Per-App Drain Intelligence",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Grant Usage Access so VoltPulse can attribute drain speed and mAh to each app.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                            Spacer(Modifier.height(4.dp))
                            Button(onClick = onRequestUsagePermission) {
                                Text("Grant Usage Access")
                            }
                        }
                    }
                }
            }
        }

        // 1. Hero Expressive Battery & Live Power Card
        item(key = "hero_card") {
            Card(
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(18.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        HeroBatteryGauge(
                            levelPercent = level,
                            isCharging = isCharging,
                            drainSeverityColor = drainSeverityColor,
                            subtitle = drainStatusLabel
                        )

                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                color = drainSeverityColor.copy(alpha = 0.15f),
                                shape = CircleShape
                            ) {
                                Text(
                                    text = if (isCharging) {
                                        "${snapshot?.plugType?.label ?: "Charging"} · ${formatWatts(snapshot?.powerWatts)}"
                                    } else {
                                        "Rate: ${formatDrainRate(drainRateNow)}"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = drainSeverityColor,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }

                            Column {
                                Text(
                                    text = if (isCharging) "Estimated to full" else "Estimated remaining",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatDurationShort(analytics.estimatedRemainingMs),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            if (!isCharging && analytics.estimatedScreenOnRemainingMs != null) {
                                Text(
                                    text = "Active screen left: ~${formatDurationShort(analytics.estimatedScreenOnRemainingMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (snapshot?.chargeCounterMah != null) {
                                Text(
                                    text = "${snapshot.chargeCounterMah.roundToInt()} / ${analytics.designCapacityMah} mAh",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Live Hardware Telemetry Strip
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TelemetryPill(
                            label = "Current",
                            value = formatCurrentMa(snapshot?.currentNowMa),
                            highlightColor = drainSeverityColor,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryPill(
                            label = "Power",
                            value = formatWatts(snapshot?.powerWatts),
                            highlightColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryPill(
                            label = "Voltage",
                            value = snapshot?.let { String.format(Locale.US, "%.2f V", it.voltageMv / 1000.0) } ?: "--",
                            highlightColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryPill(
                            label = "Temp",
                            value = formatTemp(snapshot?.temperatureC, settings.tempUnit),
                            highlightColor = if ((snapshot?.temperatureC ?: 0.0) >= 40.0) hotColor else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 2. Live Power Pulse Sparkline Card
        item(key = "live_pulse") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Bolt,
                                contentDescription = null,
                                tint = if (isCharging) chargeColor else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = if (isCharging) "Live Charge Current" else "Live Drain Pulse",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        val avgMa = liveSparklineMa.takeIf { it.isNotEmpty() }?.map { abs(it) }?.average()
                        Text(
                            text = avgMa?.let { "Avg ${it.roundToInt()} mA" } ?: "Live",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    LiveCurrentSparkline(
                        readingsMa = liveSparklineMa,
                        isCharging = isCharging
                    )
                }
            }
        }

        // 3. Drain Speed Breakdown (2x2 Expressive Grid)
        item(key = "drain_grid") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MetricTileCard(
                        icon = Icons.Outlined.PhoneAndroid,
                        title = "Screen On Drain",
                        primaryValue = formatDrainRate(analytics.screenOnDrainPctPerHr),
                        secondaryValue = buildString {
                            analytics.screenOnAvgMa?.let { append("-${it.roundToInt()} mA") }
                            if (analytics.screenOnDurationMs > 0) {
                                if (isNotEmpty()) append(" · ")
                                append(formatDurationShort(analytics.screenOnDurationMs))
                            }
                            if (isEmpty()) append("Active usage")
                        },
                        accent = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTileCard(
                        icon = Icons.Outlined.AccessTime,
                        title = "Screen Off Drain",
                        primaryValue = formatDrainRate(analytics.screenOffDrainPctPerHr),
                        secondaryValue = buildString {
                            analytics.screenOffAvgMa?.let { append("-${it.roundToInt()} mA") }
                            if (analytics.screenOffDurationMs > 0) {
                                if (isNotEmpty()) append(" · ")
                                append(formatDurationShort(analytics.screenOffDurationMs))
                            }
                            if (isEmpty()) append("Standby idle")
                        },
                        accent = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MetricTileCard(
                        icon = Icons.Outlined.Bedtime,
                        title = "Deep Sleep",
                        primaryValue = analytics.deepSleepRatioPct?.let { "${it.roundToInt()}%" } ?: "--",
                        secondaryValue = if (analytics.deepSleepDurationMs > 0) {
                            "${formatDurationShort(analytics.deepSleepDurationMs)} in Doze"
                        } else {
                            "Awaiting standby"
                        },
                        accent = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTileCard(
                        icon = if (snapshot?.cycleCount != null) Icons.Outlined.Speed else Icons.Outlined.DeviceThermostat,
                        title = if (snapshot?.cycleCount != null) "Battery Cycles" else "Thermal Range",
                        primaryValue = snapshot?.cycleCount?.toString()
                            ?: formatTemp(analytics.maxTempC, settings.tempUnit),
                        secondaryValue = if (snapshot?.cycleCount != null) {
                            val healthPart = analytics.healthPercent?.let { "$it% est. health" } ?: snapshot.healthStatus
                            "$healthPart · Max ${formatTemp(analytics.maxTempC, settings.tempUnit)}"
                        } else {
                            "Min ${formatTemp(analytics.minTempC, settings.tempUnit)} · ${snapshot?.healthStatus ?: "Good"}"
                        },
                        accent = if ((analytics.maxTempC ?: 0.0) >= 40.0) hotColor else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 4. Interactive Battery Timeline Chart
        item(key = "timeline_chart") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Battery Curve",
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (analytics.totalMahDischarged > 1.0) {
                            Text(
                                text = "-${analytics.totalMahDischarged.roundToInt()} mAh",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TimeRangeWindow.entries.forEach { w ->
                            FilterChip(
                                selected = selectedWindow == w,
                                onClick = { onSelectWindow(w) },
                                label = { Text(w.label) }
                            )
                        }
                    }

                    BatteryTimelineChart(
                        samples = analytics.filteredSamples,
                        tempUnit = settings.tempUnit,
                        resolveAppName = { usageAnalyzer.getAppLabel(it) }
                    )
                }
            }
        }

        // 5. Top Battery Drainers Preview
        item(key = "top_apps_preview") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Apps,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Top App Drainers",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        TextButton(onClick = onSeeAllApps) {
                            Text("See all")
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    if (!hasUsagePermission) {
                        Text(
                            text = "Grant Usage Access above to see which apps are draining your Pixel fastest.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (topApps.isEmpty()) {
                        Text(
                            text = "No significant app drain recorded in this time window yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        topApps.take(4).forEach { appUsage ->
                            CompactAppUsageRow(
                                app = appUsage,
                                usageAnalyzer = usageAnalyzer,
                                onClick = { onSelectApp(appUsage) }
                            )
                        }
                    }
                }
            }
        }

        // Optional prompt if background live monitor is disabled
        if (!settings.liveMonitorEnabled) {
            item(key = "monitor_prompt") {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Live Background Telemetry Paused",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Enable the zero-poll monitor to capture Screen-Off drain, Deep Sleep, and full battery curves.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        FilledTonalButton(onClick = onEnableLiveMonitor) {
                            Text("Enable")
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun TelemetryPill(
    label: String,
    value: String,
    highlightColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = highlightColor,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MetricTileCard(
    icon: ImageVector,
    title: String,
    primaryValue: String,
    secondaryValue: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = primaryValue,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = secondaryValue,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactAppUsageRow(
    app: AppBatteryUsage,
    usageAnalyzer: AppUsageAnalyzer,
    onClick: () -> Unit
) {
    val iconBitmap = remember(app.packageName) {
        runCatching { usageAnalyzer.getAppIcon(app.packageName)?.toBitmap(72, 72)?.asImageBitmap() }.getOrNull()
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp)
    ) {
        if (iconBitmap != null) {
            Image(
                bitmap = iconBitmap,
                contentDescription = app.appName,
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(10.dp))
            ) {
                Text(
                    text = app.appName.take(1).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = app.appName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = String.format(Locale.US, "%.1f%% · %d mAh", app.drainSharePct, app.estimatedMah.roundToInt()),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            LinearProgressIndicator(
                progress = { (app.drainSharePct / 100.0).toFloat().coerceIn(0.03f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
            )

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Active ${formatDurationShort(app.foregroundTimeMs)}" +
                        if (app.backgroundServiceTimeMs >= 60_000L) " · Bg ${formatDurationShort(app.backgroundServiceTimeMs)}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                app.activeDrainPctPerHr?.let { rate ->
                    Text(
                        text = "${formatDrainRate(rate)} active",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (rate >= 13.0) semanticHotColor() else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
