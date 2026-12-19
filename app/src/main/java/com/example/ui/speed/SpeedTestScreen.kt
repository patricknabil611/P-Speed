package com.example.ui.speed

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.network.SpeedTestPhase
import com.example.domain.model.NetworkSnapshot
import com.example.domain.model.NetworkType
import com.example.domain.model.SignalQuality
import com.example.domain.model.SpeedServerProvider
import com.example.domain.model.SpeedUnit
import com.example.ui.components.GradientActionButton
import com.example.ui.components.PermissionRationaleDialog
import com.example.ui.components.shimmerPlaceholder
import com.example.ui.theme.BrandRedStart
import com.example.ui.theme.PSpeedGradients
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedTestScreen(
    viewModel: SpeedTestViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val network by viewModel.networkSnapshot.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val view = LocalView.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var showWifiPermRationale by remember { mutableStateOf(false) }
    var showPhonePermRationale by remember { mutableStateOf(false) }
    var showSignalDetailsSheet by remember { mutableStateOf(false) }

    val openLocationSettings: () -> Unit = {
        runCatching {
            val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            context.startActivity(intent)
        }
    }

    // Keep screen awake while a speed test is actively running
    DisposableEffect(view, uiState.isRunning) {
        view.keepScreenOn = uiState.isRunning
        onDispose {
            view.keepScreenOn = false
        }
    }

    // Run speed tests strictly while the app is in the foreground
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onAppForegrounded()
                Lifecycle.Event.ON_STOP -> viewModel.onAppBackgrounded()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Trigger a light haptic once when a running test completes
    var wasRunning by remember { mutableStateOf(uiState.isRunning) }
    LaunchedEffect(uiState.phase) {
        if (wasRunning && uiState.phase == SpeedTestPhase.DONE) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        wasRunning = uiState.isRunning
    }

    val wifiLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshNetwork()
    }

    val phoneStateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshNetwork()
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Scrollable content area above the fixed bottom banner (nothing can ever be hidden behind it)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Classic Needle Speed Gauge Card (first item at the top, below the status bar)
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val gaugeSpeedMbps = if (uiState.phase == SpeedTestPhase.DONE) {
                        uiState.downloadMbps ?: uiState.gaugeMbps
                    } else {
                        uiState.gaugeMbps
                    }
                    AnimatedSpeedGauge(
                        mbps = gaugeSpeedMbps,
                        phase = uiState.phase,
                        speedUnit = prefs.speedUnit,
                        modifier = Modifier.widthIn(max = 340.dp)
                    )

                    if (uiState.isRunning) {
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { uiState.progressFraction.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth(0.75f)
                                .height(5.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    }
                }
            }

            // 2. Ping, Jitter, and Upload Cards
            val unitLabel = if (prefs.speedUnit == SpeedUnit.MBPS) {
                stringResource(R.string.unit_mbps)
            } else {
                stringResource(R.string.unit_mbs)
            }
            val msLabel = stringResource(R.string.unit_ms)
            val placeholder = stringResource(R.string.value_placeholder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    label = stringResource(R.string.metric_ping),
                    value = uiState.pingMs?.let { String.format(Locale.US, "%.1f", it) } ?: placeholder,
                    unit = msLabel,
                    icon = Icons.Rounded.Speed,
                    isShimmering = uiState.phase == SpeedTestPhase.PING && uiState.pingMs == null,
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("metric_card_ping")
                )
                MetricTile(
                    label = stringResource(R.string.metric_jitter),
                    value = uiState.jitterMs?.let { String.format(Locale.US, "%.1f", it) } ?: placeholder,
                    unit = msLabel,
                    icon = Icons.Rounded.GraphicEq,
                    isShimmering = uiState.phase == SpeedTestPhase.PING && uiState.jitterMs == null,
                    accentColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("metric_card_jitter")
                )
                MetricTile(
                    label = stringResource(R.string.metric_upload),
                    value = uiState.uploadMbps?.let { prefs.speedUnit.formatValue(it) } ?: placeholder,
                    unit = unitLabel,
                    icon = Icons.Rounded.ArrowUpward,
                    isShimmering = uiState.phase == SpeedTestPhase.UPLOAD && uiState.uploadMbps == null,
                    accentColor = BrandRedStart,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("metric_card_upload")
                )
            }

            // 3. Start Button (red gradient, becomes Cancel during the test)
            if (uiState.isRunning) {
                GradientActionButton(
                    text = stringResource(R.string.speed_cancel),
                    icon = Icons.Rounded.Close,
                    onClick = { viewModel.onCancelClicked() },
                    brush = PSpeedGradients.actionRed,
                    modifier = Modifier.fillMaxWidth(),
                    testTagName = "speed_cancel_button"
                )
            } else {
                val buttonText = if (uiState.phase == SpeedTestPhase.DONE) {
                    stringResource(R.string.speed_retry)
                } else {
                    stringResource(R.string.speed_start)
                }
                GradientActionButton(
                    text = buttonText,
                    icon = Icons.Rounded.PlayArrow,
                    onClick = { viewModel.onStartClicked() },
                    brush = PSpeedGradients.actionRed,
                    modifier = Modifier.fillMaxWidth(),
                    testTagName = "speed_start_button"
                )
            }

            // Error Banner (if any)
            if (uiState.errorType != SpeedErrorType.NONE) {
                val errorText = when (uiState.errorType) {
                    SpeedErrorType.NO_INTERNET -> stringResource(R.string.error_no_internet)
                    SpeedErrorType.NETWORK_CHANGED -> stringResource(R.string.error_network_changed)
                    SpeedErrorType.BACKGROUNDED -> stringResource(R.string.error_backgrounded)
                    SpeedErrorType.TIMEOUT -> stringResource(R.string.error_timeout)
                    SpeedErrorType.GENERIC -> stringResource(
                        R.string.error_generic,
                        uiState.errorMessage.orEmpty()
                    )
                    SpeedErrorType.NONE -> ""
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = errorText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            // 4. Live Throughput Chart (fully visible when scrolling, never obscured by the bottom banner)
            LiveThroughputChart(
                points = uiState.chartPoints,
                speedUnit = prefs.speedUnit
            )

            // 5. Measurement Details Card (shown after test finishes, preserves core gauge & layout)
            if (uiState.phase == SpeedTestPhase.DONE) {
                val providerLabel = when (uiState.activeProvider) {
                    SpeedServerProvider.CLOUDFLARE -> stringResource(R.string.provider_cloudflare)
                    SpeedServerProvider.MLAB_NDT7 -> stringResource(R.string.provider_mlab)
                }
                SpeedResultDetailsCard(
                    providerLabel = providerLabel,
                    uiState = uiState,
                    msLabel = msLabel,
                    placeholder = placeholder
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
        }

        // Fixed compact blue Speed Test banner pinned just above the bottom navigation bar
        val providerName = when (uiState.activeProvider) {
            SpeedServerProvider.CLOUDFLARE -> stringResource(R.string.provider_cloudflare)
            SpeedServerProvider.MLAB_NDT7 -> stringResource(R.string.provider_mlab)
        }
        val providerWithLocation = if (uiState.serverLocation.isNotBlank()) {
            "$providerName • ${uiState.serverLocation}"
        } else {
            providerName
        }
        CompactSpeedBottomBanner(
            title = stringResource(R.string.speed_screen_title),
            serverText = stringResource(R.string.provider_label, providerWithLocation),
            snapshot = network,
            onRefresh = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                viewModel.refreshNetwork()
            },
            onOpenSignalDetails = { showSignalDetailsSheet = true },
            onFixWifiName = {
                if (network.needsLocationForSsid) {
                    showWifiPermRationale = true
                } else if (network.needsLocationEnabledForSsid) {
                    openLocationSettings()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }

    // Mobile Data Warning Dialog
    if (uiState.showMobileDataDialog) {
        val netLabel = networkTypeLabel(network.type)
        AlertDialog(
            onDismissRequest = { viewModel.onDismissMobileData() },
            shape = RoundedCornerShape(28.dp),
            icon = {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text(stringResource(R.string.mobile_data_warning_title)) },
            text = {
                Text(
                    text = stringResource(R.string.mobile_data_warning_message, netLabel),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.onConfirmMobileData() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.testTag("mobile_warning_continue_button")
                ) {
                    Text(stringResource(R.string.action_continue))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.onDismissMobileData() },
                    modifier = Modifier.testTag("mobile_warning_cancel_button")
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // M-Lab NDT7 Fallback Consent Dialog (Explicit IP publication notice)
    val fallbackReason = uiState.mlabFallbackReason
    if (fallbackReason != null) {
        AlertDialog(
            onDismissRequest = { viewModel.onDeclineMlabFallback() },
            shape = RoundedCornerShape(28.dp),
            icon = {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text(stringResource(R.string.mlab_fallback_title)) },
            text = {
                Text(
                    text = stringResource(R.string.mlab_fallback_message, fallbackReason),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.onAcceptMlabFallback() },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.testTag("mlab_fallback_accept_button")
                ) {
                    Text(stringResource(R.string.mlab_fallback_accept))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.onDeclineMlabFallback() },
                    modifier = Modifier.testTag("mlab_fallback_cancel_button")
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showWifiPermRationale) {
        PermissionRationaleDialog(
            title = stringResource(R.string.perm_wifi_ssid_title),
            message = stringResource(R.string.perm_wifi_ssid_rationale),
            icon = Icons.Rounded.LocationOn,
            onAllow = {
                showWifiPermRationale = false
                wifiLocationLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            },
            onDismiss = { showWifiPermRationale = false }
        )
    }

    if (showPhonePermRationale) {
        PermissionRationaleDialog(
            title = stringResource(R.string.perm_phone_state_title),
            message = stringResource(R.string.perm_phone_state_rationale),
            icon = Icons.Rounded.CellTower,
            onAllow = {
                showPhonePermRationale = false
                phoneStateLauncher.launch(Manifest.permission.READ_PHONE_STATE)
            },
            onDismiss = { showPhonePermRationale = false }
        )
    }

    if (showSignalDetailsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSignalDetailsSheet = false },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            SignalDetailsSheetContent(
                snapshot = network,
                onRequestLocationPermission = {
                    showSignalDetailsSheet = false
                    showWifiPermRationale = true
                },
                onOpenLocationSettings = {
                    showSignalDetailsSheet = false
                    openLocationSettings()
                },
                onRequestPhoneStatePermission = {
                    showSignalDetailsSheet = false
                    showPhonePermRationale = true
                },
                onClose = { showSignalDetailsSheet = false }
            )
        }
    }
}

@Composable
private fun CompactSpeedBottomBanner(
    title: String,
    serverText: String,
    snapshot: NetworkSnapshot,
    onRefresh: () -> Unit,
    onOpenSignalDetails: () -> Unit,
    onFixWifiName: () -> Unit,
    modifier: Modifier = Modifier
) {
    val typeIcon = when (snapshot.type) {
        NetworkType.WIFI -> Icons.Rounded.Wifi
        NetworkType.ETHERNET -> Icons.Rounded.Router
        NetworkType.OFFLINE -> Icons.Rounded.WifiOff
        else -> Icons.Rounded.SignalCellularAlt
    }
    val typeLabel = networkTypeLabel(snapshot.type)
    val notAvailable = stringResource(R.string.value_not_available)
    val operatorText = when {
        snapshot.type == NetworkType.OFFLINE -> stringResource(R.string.network_offline)
        snapshot.operatorOrSsid.isNotBlank() -> snapshot.operatorOrSsid
        snapshot.wifiNameHidden -> stringResource(R.string.wifi_name_hidden)
        else -> notAvailable
    }
    val signalQualityText = signalQualityLabel(snapshot.signalQuality)
    val signalDetail = if (snapshot.signalDbm != null) {
        "$signalQualityText • ${stringResource(R.string.unit_dbm, snapshot.signalDbm)}"
    } else {
        signalQualityText
    }
    val rfSummaryLine = buildCompactRfSummary(snapshot, notAvailable)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(PSpeedGradients.headerBlueToGrey)
            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 8.dp)
            .testTag("speed_bottom_banner")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            // Row 1: Title, Server, and Refresh button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "•",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.65f)
                )
                Text(
                    text = serverText,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("refresh_network_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_network),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Row 2: Network type, Operator, Signal, and compact real RF telemetry strip
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.White.copy(alpha = 0.14f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpenSignalDetails() }
                    .testTag("network_info_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = typeIcon,
                            contentDescription = stringResource(R.string.cd_signal_strength),
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color.White.copy(alpha = 0.24f)
                        ) {
                            Text(
                                text = typeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                        Text(
                            text = operatorText,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (snapshot.wifiNameHidden) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.White.copy(alpha = 0.28f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onFixWifiName() }
                                    .testTag("fix_wifi_name_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.action_fix),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = Color.White,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = signalDetail,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (rfSummaryLine != null) {
                        Text(
                            text = rfSummaryLine,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = Color.White.copy(alpha = 0.82f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("network_rf_summary_line")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun buildCompactRfSummary(
    snapshot: NetworkSnapshot,
    notAvailable: String
): String? {
    return when (snapshot.type) {
        NetworkType.WIFI -> {
            val band = snapshot.wifiBand ?: notAvailable
            val channel = snapshot.wifiChannel?.let {
                "${stringResource(R.string.signal_metric_wifi_channel)} $it"
            } ?: "${stringResource(R.string.signal_metric_wifi_channel)} $notAvailable"
            val speed = snapshot.wifiLinkSpeedMbps?.let {
                stringResource(R.string.unit_mbps_int, it)
            } ?: notAvailable
            "$band • $channel • $speed"
        }
        NetworkType.FIVE_G, NetworkType.FIVE_G_NSA -> {
            val rsrp = snapshot.nrSsRsrpDbm?.let { stringResource(R.string.unit_dbm, it) } ?: notAvailable
            val sinr = snapshot.nrSsSinrDb?.let { stringResource(R.string.unit_db, it) } ?: notAvailable
            val bandPart = snapshot.bandOrChannel?.let { " • $it" }.orEmpty()
            "${stringResource(R.string.signal_metric_ss_rsrp)} $rsrp • ${stringResource(R.string.signal_metric_ss_sinr)} $sinr$bandPart"
        }
        NetworkType.FOUR_G -> {
            val rsrp = snapshot.lteRsrpDbm?.let { stringResource(R.string.unit_dbm, it) } ?: notAvailable
            val rsrq = snapshot.lteRsrqDb?.let { stringResource(R.string.unit_db, it) } ?: notAvailable
            val sinr = snapshot.lteSinrDb?.let { stringResource(R.string.unit_db, it) } ?: notAvailable
            val bandPart = snapshot.bandOrChannel?.let { " • $it" }.orEmpty()
            "${stringResource(R.string.signal_metric_rsrp)} $rsrp • ${stringResource(R.string.signal_metric_rsrq)} $rsrq • ${stringResource(R.string.signal_metric_sinr)} $sinr$bandPart"
        }
        NetworkType.THREE_G, NetworkType.MOBILE -> {
            val band = snapshot.bandOrChannel ?: notAvailable
            "${stringResource(R.string.signal_detail_band)}: $band"
        }
        else -> null
    }
}

@Composable
private fun SignalDetailsSheetContent(
    snapshot: NetworkSnapshot,
    onRequestLocationPermission: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onRequestPhoneStatePermission: () -> Unit,
    onClose: () -> Unit
) {
    val notAvailable = stringResource(R.string.value_not_available)
    val operatorDisplay = when {
        snapshot.type == NetworkType.OFFLINE -> stringResource(R.string.network_offline)
        snapshot.operatorOrSsid.isNotBlank() -> snapshot.operatorOrSsid
        snapshot.wifiNameHidden -> stringResource(R.string.wifi_name_hidden)
        else -> notAvailable
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = stringResource(R.string.signal_sheet_title),
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        SpeedDetailLine(
            label = stringResource(R.string.history_detail_network),
            value = networkTypeLabel(snapshot.type)
        )
        SpeedDetailLine(
            label = stringResource(R.string.history_detail_operator),
            value = operatorDisplay
        )
        SpeedDetailLine(
            label = stringResource(R.string.signal_metric_quality),
            value = signalQualityLabel(snapshot.signalQuality)
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        when (snapshot.type) {
            NetworkType.WIFI -> {
                SpeedDetailLine(
                    label = stringResource(R.string.signal_metric_rssi),
                    value = snapshot.signalDbm?.let { stringResource(R.string.unit_dbm, it) } ?: notAvailable
                )
                SpeedDetailLine(
                    label = stringResource(R.string.signal_metric_wifi_band),
                    value = snapshot.wifiBand ?: notAvailable
                )
                SpeedDetailLine(
                    label = stringResource(R.string.signal_metric_wifi_channel),
                    value = snapshot.wifiChannel?.toString() ?: notAvailable
                )
                SpeedDetailLine(
                    label = stringResource(R.string.signal_metric_wifi_link_speed),
                    value = snapshot.wifiLinkSpeedMbps?.let { stringResource(R.string.unit_mbps_int, it) } ?: notAvailable
                )
            }
            NetworkType.FIVE_G, NetworkType.FIVE_G_NSA -> {
                SpeedDetailLine(
                    label = stringResource(R.string.signal_metric_ss_rsrp),
                    value = snapshot.nrSsRsrpDbm?.let { stringResource(R.string.unit_dbm, it) } ?: notAvailable
                )
                SpeedDetailLine(
                    label = stringResource(R.string.signal_metric_ss_sinr),
                    value = snapshot.nrSsSinrDb?.let { stringResource(R.string.unit_db, it) } ?: notAvailable
                )
                if (snapshot.type == NetworkType.FIVE_G_NSA || snapshot.lteRsrpDbm != null) {
                    SpeedDetailLine(
                        label = stringResource(R.string.signal_metric_rsrp),
                        value = snapshot.lteRsrpDbm?.let { stringResource(R.string.unit_dbm, it) } ?: notAvailable
                    )
                    SpeedDetailLine(
                        label = stringResource(R.string.signal_metric_rsrq),
                        value = snapshot.lteRsrqDb?.let { stringResource(R.string.unit_db, it) } ?: notAvailable
                    )
                    SpeedDetailLine(
                        label = stringResource(R.string.signal_metric_sinr),
                        value = snapshot.lteSinrDb?.let { stringResource(R.string.unit_db, it) } ?: notAvailable
                    )
                }
                SpeedDetailLine(
                    label = stringResource(R.string.signal_detail_band),
                    value = snapshot.bandOrChannel ?: notAvailable
                )
            }
            NetworkType.FOUR_G -> {
                SpeedDetailLine(
                    label = stringResource(R.string.signal_metric_rsrp),
                    value = snapshot.lteRsrpDbm?.let { stringResource(R.string.unit_dbm, it) } ?: notAvailable
                )
                SpeedDetailLine(
                    label = stringResource(R.string.signal_metric_rsrq),
                    value = snapshot.lteRsrqDb?.let { stringResource(R.string.unit_db, it) } ?: notAvailable
                )
                SpeedDetailLine(
                    label = stringResource(R.string.signal_metric_sinr),
                    value = snapshot.lteSinrDb?.let { stringResource(R.string.unit_db, it) } ?: notAvailable
                )
                SpeedDetailLine(
                    label = stringResource(R.string.signal_detail_band),
                    value = snapshot.bandOrChannel ?: notAvailable
                )
            }
            else -> {
                SpeedDetailLine(
                    label = stringResource(R.string.history_detail_signal),
                    value = snapshot.signalDbm?.let { stringResource(R.string.unit_dbm, it) } ?: notAvailable
                )
                SpeedDetailLine(
                    label = stringResource(R.string.signal_detail_band),
                    value = snapshot.bandOrChannel ?: notAvailable
                )
            }
        }

        if (snapshot.needsLocationForSsid) {
            OutlinedButton(
                onClick = onRequestLocationPermission,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sheet_fix_location_perm_button")
            ) {
                Text(stringResource(R.string.signal_fix_location_permission))
            }
        }
        if (snapshot.needsLocationEnabledForSsid) {
            OutlinedButton(
                onClick = onOpenLocationSettings,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sheet_fix_location_settings_button")
            ) {
                Text(stringResource(R.string.signal_fix_location_settings))
            }
        }
        if (snapshot.needsPhoneStateForMobileDetail) {
            OutlinedButton(
                onClick = onRequestPhoneStatePermission,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sheet_fix_phone_perm_button")
            ) {
                Text(stringResource(R.string.signal_fix_phone_permission))
            }
        }

        TextButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.End)
                .testTag("sheet_close_signal_details_button")
        ) {
            Text(stringResource(R.string.action_close))
        }
    }
}

@Composable
fun signalQualityLabel(quality: SignalQuality): String = when (quality) {
    SignalQuality.EXCELLENT -> stringResource(R.string.signal_excellent)
    SignalQuality.GOOD -> stringResource(R.string.signal_good)
    SignalQuality.FAIR -> stringResource(R.string.signal_fair)
    SignalQuality.POOR -> stringResource(R.string.signal_poor)
    SignalQuality.UNAVAILABLE -> stringResource(R.string.value_not_available)
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    unit: String,
    icon: ImageVector,
    isShimmering: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (isShimmering) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(26.dp)
                        .shimmerPlaceholder(enabled = true, cornerRadiusDp = 8)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = unit,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = unit,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun SpeedResultDetailsCard(
    providerLabel: String,
    uiState: SpeedTestUiState,
    msLabel: String,
    placeholder: String
) {
    val serverDisplay = if (uiState.serverLocation.isNotBlank()) {
        "$providerLabel • ${uiState.serverLocation}"
    } else {
        providerLabel
    }
    val dlLoadedText = uiState.downloadLoadedPingMs?.let {
        "${String.format(Locale.US, "%.1f", it)} $msLabel"
    } ?: placeholder
    val ulLoadedText = uiState.uploadLoadedPingMs?.let {
        "${String.format(Locale.US, "%.1f", it)} $msLabel"
    } ?: placeholder
    val packetLossText = uiState.packetLossPercent?.let {
        String.format(Locale.US, "%.1f%%", it)
    } ?: placeholder
    val durationText = if (uiState.durationMillis > 0L) {
        stringResource(R.string.speed_detail_seconds, uiState.durationMillis / 1000.0)
    } else {
        placeholder
    }
    val connectionsText = if (uiState.connectionCount > 0) {
        uiState.connectionCount.toString()
    } else {
        placeholder
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("speed_result_details_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.speed_details_title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )

            if (uiState.isLowConfidence) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("speed_low_confidence_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.speed_low_confidence_title),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = stringResource(R.string.speed_low_confidence_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
            }

            if (uiState.networkChanged) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("speed_network_changed_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.history_network_changed_badge),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = stringResource(R.string.history_network_changed_detail),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            if (uiState.retriedOnMlab) {
                Text(
                    text = stringResource(R.string.speed_retried_mlab_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            SpeedDetailLine(
                label = stringResource(R.string.history_detail_server),
                value = serverDisplay
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            SpeedDetailLine(
                label = stringResource(R.string.speed_detail_loaded_dl),
                value = dlLoadedText
            )
            SpeedDetailLine(
                label = stringResource(R.string.speed_detail_loaded_ul),
                value = ulLoadedText
            )
            SpeedDetailLine(
                label = stringResource(R.string.speed_detail_packet_loss),
                value = packetLossText
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            SpeedDetailLine(
                label = stringResource(R.string.speed_detail_duration),
                value = durationText
            )
            SpeedDetailLine(
                label = stringResource(R.string.speed_detail_connections),
                value = connectionsText
            )
        }
    }
}

@Composable
private fun SpeedDetailLine(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun networkTypeLabel(type: NetworkType): String = when (type) {
    NetworkType.WIFI -> stringResource(R.string.network_wifi)
    NetworkType.FIVE_G -> stringResource(R.string.network_5g)
    NetworkType.FIVE_G_NSA -> stringResource(R.string.coverage_net_5g_nsa)
    NetworkType.FOUR_G -> stringResource(R.string.network_4g)
    NetworkType.THREE_G -> stringResource(R.string.network_3g)
    NetworkType.MOBILE -> stringResource(R.string.network_mobile)
    NetworkType.ETHERNET -> stringResource(R.string.network_ethernet)
    NetworkType.OFFLINE -> stringResource(R.string.network_offline)
}
