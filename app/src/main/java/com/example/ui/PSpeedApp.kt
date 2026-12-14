package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.history.HistoryScreen
import com.example.ui.history.HistoryViewModel
import com.example.ui.latency.LatencyScreen
import com.example.ui.latency.LatencyViewModel
import com.example.ui.onboarding.AnimatedSplashScreen
import com.example.ui.onboarding.OnboardingScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.settings.SettingsViewModel
import com.example.ui.speed.SpeedTestScreen
import com.example.ui.speed.SpeedTestViewModel
import com.example.ui.theme.PSpeedTheme
import com.example.ui.tools.PSpeedTool
import com.example.ui.tools.ToolsHubScreen
import com.example.ui.tools.coverage.CoverageMapScreen
import com.example.ui.tools.coverage.CoverageMapViewModel
import com.example.ui.tools.devices.ConnectedDevicesScreen
import com.example.ui.tools.devices.ConnectedDevicesViewModel
import com.example.ui.tools.video.VideoTestScreen
import com.example.ui.tools.video.VideoTestViewModel
import com.example.ui.tools.wifiqr.WifiQrScreen
import com.example.ui.tools.wifiqr.WifiQrViewModel
import kotlinx.coroutines.launch

enum class PSpeedTab(
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    SPEED(R.string.nav_speed, Icons.Rounded.Speed, Icons.Outlined.Speed, "nav_speed"),
    LATENCY(R.string.nav_latency, Icons.Rounded.NetworkCheck, Icons.Outlined.NetworkCheck, "nav_latency"),
    TOOLS(R.string.nav_tools, Icons.Rounded.Build, Icons.Outlined.Build, "nav_tools"),
    HISTORY(R.string.nav_history, Icons.Rounded.History, Icons.Outlined.History, "nav_history"),
    SETTINGS(R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
}

@Composable
fun PSpeedApp(
    speedViewModel: SpeedTestViewModel,
    latencyViewModel: LatencyViewModel,
    videoTestViewModel: VideoTestViewModel,
    wifiQrViewModel: WifiQrViewModel,
    connectedDevicesViewModel: ConnectedDevicesViewModel,
    coverageMapViewModel: CoverageMapViewModel,
    historyViewModel: HistoryViewModel,
    settingsViewModel: SettingsViewModel
) {
    val prefs by settingsViewModel.preferences.collectAsStateWithLifecycle()
    var splashDone by rememberSaveable { mutableStateOf(false) }
    var currentTab by rememberSaveable { mutableStateOf(PSpeedTab.SPEED) }
    var activeTool by rememberSaveable { mutableStateOf<PSpeedTool?>(null) }

    PSpeedTheme(
        themeMode = prefs.themeMode,
        language = prefs.language,
        textSize = prefs.textSize,
        speedUnit = prefs.speedUnit,
        reduceAnimations = prefs.reduceAnimations
    ) {
        when {
            !splashDone -> {
                AnimatedSplashScreen(onFinished = { splashDone = true })
            }
            !prefs.hasCompletedOnboarding -> {
                OnboardingScreen(onFinish = { settingsViewModel.completeOnboarding() })
            }
            else -> {
                MainShell(
                    currentTab = currentTab,
                    activeTool = activeTool,
                    onSelectTab = { tab ->
                        if (tab != PSpeedTab.TOOLS || currentTab == PSpeedTab.TOOLS) {
                            activeTool = null
                        }
                        currentTab = tab
                    },
                    onSelectTool = { tool ->
                        activeTool = tool
                        if (tool != null) currentTab = PSpeedTab.TOOLS
                    },
                    reduceAnimations = prefs.reduceAnimations,
                    speedViewModel = speedViewModel,
                    latencyViewModel = latencyViewModel,
                    videoTestViewModel = videoTestViewModel,
                    wifiQrViewModel = wifiQrViewModel,
                    connectedDevicesViewModel = connectedDevicesViewModel,
                    coverageMapViewModel = coverageMapViewModel,
                    historyViewModel = historyViewModel,
                    settingsViewModel = settingsViewModel
                )
            }
        }
    }
}

@Composable
private fun MainShell(
    currentTab: PSpeedTab,
    activeTool: PSpeedTool?,
    onSelectTab: (PSpeedTab) -> Unit,
    onSelectTool: (PSpeedTool?) -> Unit,
    reduceAnimations: Boolean,
    speedViewModel: SpeedTestViewModel,
    latencyViewModel: LatencyViewModel,
    videoTestViewModel: VideoTestViewModel,
    wifiQrViewModel: WifiQrViewModel,
    connectedDevicesViewModel: ConnectedDevicesViewModel,
    coverageMapViewModel: CoverageMapViewModel,
    historyViewModel: HistoryViewModel,
    settingsViewModel: SettingsViewModel
) {
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    BackHandler(enabled = currentTab != PSpeedTab.SPEED && activeTool == null) {
        onSelectTab(PSpeedTab.SPEED)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 840.dp

        if (useNavRail) {
            Surface(
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxSize()
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        PSpeedTab.entries.forEach { tab ->
                            val selected = tab == currentTab
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectTab(tab)
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(tab.labelRes),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }

                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        containerColor = MaterialTheme.colorScheme.background,
                        contentWindowInsets = WindowInsets.safeDrawing,
                        modifier = Modifier.weight(1f)
                    ) { innerPadding ->
                        TabContent(
                            currentTab = currentTab,
                            activeTool = activeTool,
                            reduceAnimations = reduceAnimations,
                            speedViewModel = speedViewModel,
                            latencyViewModel = latencyViewModel,
                            videoTestViewModel = videoTestViewModel,
                            wifiQrViewModel = wifiQrViewModel,
                            connectedDevicesViewModel = connectedDevicesViewModel,
                            coverageMapViewModel = coverageMapViewModel,
                            historyViewModel = historyViewModel,
                            settingsViewModel = settingsViewModel,
                            onNavigateToSpeed = { onSelectTab(PSpeedTab.SPEED) },
                            onOpenTool = onSelectTool,
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }
            }
        } else {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        PSpeedTab.entries.forEach { tab ->
                            val selected = tab == currentTab
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectTab(tab)
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(tab.labelRes),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }
            ) { innerPadding ->
                TabContent(
                    currentTab = currentTab,
                    activeTool = activeTool,
                    reduceAnimations = reduceAnimations,
                    speedViewModel = speedViewModel,
                    latencyViewModel = latencyViewModel,
                    videoTestViewModel = videoTestViewModel,
                    wifiQrViewModel = wifiQrViewModel,
                    connectedDevicesViewModel = connectedDevicesViewModel,
                    coverageMapViewModel = coverageMapViewModel,
                    historyViewModel = historyViewModel,
                    settingsViewModel = settingsViewModel,
                    onNavigateToSpeed = { onSelectTab(PSpeedTab.SPEED) },
                    onOpenTool = onSelectTool,
                    onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                    modifier = Modifier.padding(innerPadding)
                )
            }
        }
    }
}

@Composable
private fun TabContent(
    currentTab: PSpeedTab,
    activeTool: PSpeedTool?,
    reduceAnimations: Boolean,
    speedViewModel: SpeedTestViewModel,
    latencyViewModel: LatencyViewModel,
    videoTestViewModel: VideoTestViewModel,
    wifiQrViewModel: WifiQrViewModel,
    connectedDevicesViewModel: ConnectedDevicesViewModel,
    coverageMapViewModel: CoverageMapViewModel,
    historyViewModel: HistoryViewModel,
    settingsViewModel: SettingsViewModel,
    onNavigateToSpeed: () -> Unit,
    onOpenTool: (PSpeedTool?) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Crossfade(
        targetState = currentTab to activeTool,
        animationSpec = tween(durationMillis = if (reduceAnimations) 0 else 200),
        label = "tabCrossfade",
        modifier = modifier.fillMaxSize()
    ) { (tab, tool) ->
        when (tab) {
            PSpeedTab.SPEED -> SpeedTestScreen(viewModel = speedViewModel)
            PSpeedTab.LATENCY -> LatencyScreen(viewModel = latencyViewModel)
            PSpeedTab.TOOLS -> when (tool) {
                null -> ToolsHubScreen(onOpenTool = { onOpenTool(it) })
                PSpeedTool.VIDEO_STREAMING -> VideoTestScreen(
                    viewModel = videoTestViewModel,
                    onBack = { onOpenTool(null) }
                )
                PSpeedTool.WIFI_QR -> WifiQrScreen(
                    viewModel = wifiQrViewModel,
                    onBack = { onOpenTool(null) },
                    onShowMessage = onShowMessage
                )
                PSpeedTool.CONNECTED_DEVICES -> ConnectedDevicesScreen(
                    viewModel = connectedDevicesViewModel,
                    onBack = { onOpenTool(null) }
                )
                PSpeedTool.COVERAGE_MAP -> CoverageMapScreen(
                    viewModel = coverageMapViewModel,
                    onBack = { onOpenTool(null) },
                    onShowMessage = onShowMessage
                )
            }
            PSpeedTab.HISTORY -> HistoryScreen(
                viewModel = historyViewModel,
                onNavigateToSpeed = onNavigateToSpeed,
                onNavigateToVideoTest = { onOpenTool(PSpeedTool.VIDEO_STREAMING) }
            )
            PSpeedTab.SETTINGS -> SettingsScreen(
                viewModel = settingsViewModel,
                onHistoryClearedMessage = onShowMessage
            )
        }
    }
}
