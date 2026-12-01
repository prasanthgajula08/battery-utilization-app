package com.voltpulse.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.voltpulse.app.data.AppUsageAnalyzer
import com.voltpulse.app.model.AppBatteryUsage
import com.voltpulse.app.model.AppSettings
import com.voltpulse.app.model.DrainAnalytics
import com.voltpulse.app.model.LiveBatterySnapshot
import com.voltpulse.app.model.TimeRangeWindow
import com.voltpulse.app.ui.screens.AppDrainDetailSheet
import com.voltpulse.app.ui.screens.AppsScreen
import com.voltpulse.app.ui.screens.HistoryScreen
import com.voltpulse.app.ui.screens.OverviewScreen
import com.voltpulse.app.ui.screens.SettingsScreen
import com.voltpulse.app.update.UpdateStatus

enum class MainTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    OVERVIEW("Overview", Icons.Filled.Bolt, Icons.Outlined.Bolt),
    APPS("Apps", Icons.Filled.Apps, Icons.Outlined.Apps),
    HISTORY("History", Icons.Filled.History, Icons.Outlined.History),
    SETTINGS("Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    activeTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    snapshot: LiveBatterySnapshot?,
    liveSparklineMa: List<Double>,
    analytics: DrainAnalytics,
    apps: List<AppBatteryUsage>,
    selectedAppDetail: AppBatteryUsage?,
    selectedWindow: TimeRangeWindow,
    settings: AppSettings,
    detectedCapacityMah: Int,
    totalStoredSamples: Int,
    hasUsagePermission: Boolean,
    hasNotificationPermission: Boolean,
    isIgnoringBatteryOptimizations: Boolean,
    updateStatus: UpdateStatus,
    usageAnalyzer: AppUsageAnalyzer,
    onSelectWindow: (TimeRangeWindow) -> Unit,
    onRefreshNow: () -> Unit,
    onSelectAppDetail: (AppBatteryUsage?) -> Unit,
    onOpenAppSettings: (String) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onRequestUsagePermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestBatteryOptimizationExemption: () -> Unit,
    onClearHistory: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onInstallUpdate: () -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (activeTab) {
                            MainTab.OVERVIEW -> "VoltPulse"
                            MainTab.APPS -> "App Battery Drain"
                            MainTab.HISTORY -> "Health & Sessions"
                            MainTab.SETTINGS -> "Settings"
                        },
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    if (activeTab != MainTab.SETTINGS) {
                        IconButton(onClick = onRefreshNow) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Refresh telemetry"
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior
            )
        },
        bottomBar = {
            NavigationBar {
                MainTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    NavigationBarItem(
                        selected = selected,
                        onClick = { onSelectTab(tab) },
                        icon = {
                            if (tab == MainTab.SETTINGS && updateStatus is UpdateStatus.Available) {
                                BadgedBox(badge = { Badge() }) {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label
                                )
                            }
                        },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Non-intrusive Material You update banner whenever a newer GitHub Release is detected
            AnimatedVisibility(visible = updateStatus is UpdateStatus.Available && activeTab != MainTab.SETTINGS) {
                val available = updateStatus as? UpdateStatus.Available
                if (available != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Update ${available.info.tagName} ready",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = "Tap to download and install via GitHub Releases",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                                )
                            }
                            FilledTonalButton(onClick = onInstallUpdate) {
                                Icon(
                                    Icons.Outlined.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(" Install")
                            }
                        }
                    }
                }
            }

            when (activeTab) {
                MainTab.OVERVIEW -> OverviewScreen(
                    snapshot = snapshot,
                    liveSparklineMa = liveSparklineMa,
                    analytics = analytics,
                    topApps = apps,
                    selectedWindow = selectedWindow,
                    settings = settings,
                    hasUsagePermission = hasUsagePermission,
                    usageAnalyzer = usageAnalyzer,
                    onSelectWindow = onSelectWindow,
                    onRequestUsagePermission = onRequestUsagePermission,
                    onEnableLiveMonitor = {
                        onUpdateSettings { it.copy(liveMonitorEnabled = true) }
                    },
                    onSeeAllApps = { onSelectTab(MainTab.APPS) },
                    onSelectApp = { onSelectAppDetail(it) }
                )

                MainTab.APPS -> AppsScreen(
                    apps = apps,
                    selectedWindow = selectedWindow,
                    showSystemApps = settings.showSystemApps,
                    hasUsagePermission = hasUsagePermission,
                    usageAnalyzer = usageAnalyzer,
                    onSelectWindow = onSelectWindow,
                    onToggleSystemApps = { show ->
                        onUpdateSettings { it.copy(showSystemApps = show) }
                    },
                    onRequestUsagePermission = onRequestUsagePermission,
                    onSelectApp = { onSelectAppDetail(it) }
                )

                MainTab.HISTORY -> HistoryScreen(
                    snapshot = snapshot,
                    analytics = analytics,
                    settings = settings,
                    usageAnalyzer = usageAnalyzer
                )

                MainTab.SETTINGS -> SettingsScreen(
                    settings = settings,
                    detectedCapacityMah = detectedCapacityMah,
                    sampleCount = totalStoredSamples,
                    hasUsagePermission = hasUsagePermission,
                    hasNotificationPermission = hasNotificationPermission,
                    isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                    updateStatus = updateStatus,
                    onUpdateSettings = onUpdateSettings,
                    onRequestUsagePermission = onRequestUsagePermission,
                    onRequestNotificationPermission = onRequestNotificationPermission,
                    onRequestBatteryOptimizationExemption = onRequestBatteryOptimizationExemption,
                    onClearHistory = onClearHistory,
                    onCheckForUpdates = onCheckForUpdates,
                    onInstallUpdate = onInstallUpdate
                )
            }
        }
    }

    if (selectedAppDetail != null) {
        AppDrainDetailSheet(
            app = selectedAppDetail,
            usageAnalyzer = usageAnalyzer,
            onDismiss = { onSelectAppDetail(null) },
            onOpenAppSettings = { pkg ->
                onSelectAppDetail(null)
                onOpenAppSettings(pkg)
            }
        )
    }
}
