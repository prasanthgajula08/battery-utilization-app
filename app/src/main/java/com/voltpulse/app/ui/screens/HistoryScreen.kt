package com.voltpulse.app.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.voltpulse.app.data.AppUsageAnalyzer
import com.voltpulse.app.model.AppSettings
import com.voltpulse.app.model.BatterySession
import com.voltpulse.app.model.DrainAnalytics
import com.voltpulse.app.model.LiveBatterySnapshot
import com.voltpulse.app.ui.components.HourlyDrainBarChart
import com.voltpulse.app.ui.components.formatDrainRate
import com.voltpulse.app.ui.components.formatDurationShort
import com.voltpulse.app.ui.components.formatTemp
import com.voltpulse.app.ui.components.semanticChargeColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun HistoryScreen(
    snapshot: LiveBatterySnapshot?,
    analytics: DrainAnalytics,
    settings: AppSettings,
    usageAnalyzer: AppUsageAnalyzer,
    modifier: Modifier = Modifier
) {
    val chargeColor = semanticChargeColor()
    val dateFmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.US) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier.fillMaxSize()
    ) {
        // 1. Battery Health & Hardware Diagnostics
        item(key = "health_card") {
            Card(
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.padding(18.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.HealthAndSafety,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = "Battery Health & Hardware",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = android.os.Build.MODEL,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        HealthStatBox(
                            label = "Est. Health",
                            value = analytics.healthPercent?.let { "$it%" } ?: "Learning",
                            sub = analytics.estimatedCapacityMah?.let { "$it mAh" } ?: "Charge +15% to calibrate",
                            modifier = Modifier.weight(1f)
                        )
                        HealthStatBox(
                            label = "Design Capacity",
                            value = "${analytics.designCapacityMah}",
                            sub = "mAh rated",
                            modifier = Modifier.weight(1f)
                        )
                        HealthStatBox(
                            label = "Cycles",
                            value = snapshot?.cycleCount?.toString() ?: "--",
                            sub = snapshot?.healthStatus ?: "Good",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        HealthStatBox(
                            label = "Chemistry",
                            value = snapshot?.technology ?: "Li-ion",
                            sub = snapshot?.let { String.format(Locale.US, "%.2fV now", it.voltageMv / 1000.0) } ?: "",
                            modifier = Modifier.weight(1f)
                        )
                        HealthStatBox(
                            label = "Avg Temp",
                            value = formatTemp(analytics.avgTempC, settings.tempUnit),
                            sub = "Max ${formatTemp(analytics.maxTempC, settings.tempUnit)}",
                            modifier = Modifier.weight(1f)
                        )
                        HealthStatBox(
                            label = "Samples",
                            value = "${analytics.filteredSamples.size}",
                            sub = "in ${analytics.window.label}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 2. Hourly Drain Rate Bar Chart
        item(key = "hourly_chart") {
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
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Timeline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "12-Hour Drain Velocity",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    HourlyDrainBarChart(buckets = analytics.hourlyBuckets)
                }
            }
        }

        // 3. Charge & Discharge Sessions Header
        item(key = "sessions_header") {
            Text(
                text = "Charge & Discharge Sessions",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }

        if (analytics.sessions.isEmpty()) {
            item(key = "sessions_empty") {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Sessions appear automatically as your Pixel charges and discharges. Keep the lightweight live monitor active to log full history.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            items(analytics.sessions, key = { "${it.startMs}_${it.isCharging}" }) { session ->
                SessionHistoryCard(
                    session = session,
                    dateFmt = dateFmt,
                    settings = settings,
                    chargeColor = chargeColor,
                    resolveAppName = { usageAnalyzer.getAppLabel(it) }
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun HealthStatBox(
    label: String,
    value: String,
    sub: String,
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
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SessionHistoryCard(
    session: BatterySession,
    dateFmt: SimpleDateFormat,
    settings: AppSettings,
    chargeColor: androidx.compose.ui.graphics.Color,
    resolveAppName: (String) -> String
) {
    val accent = if (session.isCharging) chargeColor else MaterialTheme.colorScheme.primary
    val arrowLabel = "${session.startLevel}% → ${session.endLevel}%"
    val deltaPct = session.endLevel - session.startLevel
    val deltaBadge = if (deltaPct >= 0) "+${deltaPct}%" else "${deltaPct}%"

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .background(accent.copy(alpha = 0.16f), CircleShape)
            ) {
                Icon(
                    imageVector = if (session.isCharging) Icons.Outlined.BatteryChargingFull else Icons.Outlined.BatteryStd,
                    contentDescription = null,
                    tint = accent
                )
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${if (session.isCharging) "Charged" else "Discharged"} · $arrowLabel",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Surface(
                        color = accent.copy(alpha = 0.16f),
                        shape = CircleShape
                    ) {
                        Text(
                            text = deltaBadge,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }

                Text(
                    text = "${dateFmt.format(Date(session.startMs))} · ${formatDurationShort(session.durationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val metricsLine = buildString {
                    if (session.isCharging) {
                        append("Peak ${String.format(Locale.US, "%.1fW", session.peakPowerWatts)}")
                        append(" · Avg ${formatDrainRate(session.avgRatePctPerHr)}")
                    } else {
                        append("Avg ${formatDrainRate(session.avgRatePctPerHr)}")
                        if (session.screenOnMs >= 60_000L) {
                            append(" · SOT ${formatDurationShort(session.screenOnMs)}")
                        }
                    }
                    append(" · Max ${formatTemp(session.peakTempC, settings.tempUnit)}")
                }
                Text(
                    text = metricsLine,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!session.isCharging && !session.topPackage.isNullOrBlank()) {
                    Text(
                        text = "Top active app: ${resolveAppName(session.topPackage)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
