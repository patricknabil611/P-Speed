package com.example.ui.speed

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.ArrowDownward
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.network.SpeedTestPhase
import com.example.domain.model.NetworkSnapshot
import com.example.domain.model.NetworkType
import com.example.domain.model.SignalQuality
import com.example.domain.model.SpeedServerProvider
import com.example.domain.model.SpeedUnit
import com.example.ui.components.GradientActionButton
import com.example.ui.components.PSpeedGradientHeader
import com.example.ui.components.PermissionRationaleDialog
import com.example.ui.components.shimmerPlaceholder
import com.example.ui.theme.PSpeedGradients
import java.util.Locale

@Composable
fun SpeedTestScreen(
    viewModel: SpeedTestViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val network by viewModel.networkSnapshot.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current

    var showWifiPermRationale by remember { mutableStateOf(false) }
    var showPhonePermRationale by remember { mutableStateOf(false) }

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

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Gradient Header + Live Network Details
            val providerName = when (uiState.activeProvider) {
                SpeedServerProvider.CLOUDFLARE -> stringResource(R.string.provider_cloudflare)
                SpeedServerProvider.MLAB_NDT7 -> stringResource(R.string.provider_mlab)
            }
            PSpeedGradientHeader(
                title = stringResource(R.string.speed_screen_title),
                subtitle = stringResource(R.string.provider_label, providerName),
                trailing = {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.refreshNetwork()
                        },
                        modifier = Modifier.testTag("refresh_network_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.cd_refresh_network),
                            tint = Color.White
                        )
                    }
                }
            ) {
                NetworkInfoStrip(
                    snapshot = network,
                    onRequestSsidPermission = { showWifiPermRationale = true },
                    onRequestMobileDetailPermission = { showPhonePermRationale = true }
                )
            }

            // Main Animated Gauge Card
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AnimatedSpeedGauge(
                        mbps = uiState.gaugeMbps,
                        phase = uiState.phase,
                        speedUnit = prefs.speedUnit,
                        modifier = Modifier.widthIn(max = 320.dp)
                    )

                    if (uiState.isRunning) {
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { uiState.progressFraction.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth(0.75f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Red Gradient Start Button or Cancel Button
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
                }
            }

            // Error Banner (if any)
            if (uiState.errorType != SpeedErrorType.NONE) {
                val errorText = when (uiState.errorType) {
                    SpeedErrorType.NO_INTERNET -> stringResource(R.string.error_no_internet)
                    SpeedErrorType.NETWORK_CHANGED -> stringResource(R.string.error_network_changed)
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

            // 2x2 Metrics Grid: Download, Upload, Ping, Jitter
            val unitLabel = if (prefs.speedUnit == SpeedUnit.MBPS) {
                stringResource(R.string.unit_mbps)
            } else {
                stringResource(R.string.unit_mbs)
            }
            val msLabel = stringResource(R.string.unit_ms)
            val placeholder = stringResource(R.string.value_placeholder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    label = stringResource(R.string.metric_download),
                    value = uiState.downloadMbps?.let { prefs.speedUnit.formatValue(it) } ?: placeholder,
                    unit = unitLabel,
                    icon = Icons.Rounded.ArrowDownward,
                    isShimmering = uiState.phase == SpeedTestPhase.DOWNLOAD && uiState.downloadMbps == null,
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = stringResource(R.string.metric_upload),
                    value = uiState.uploadMbps?.let { prefs.speedUnit.formatValue(it) } ?: placeholder,
                    unit = unitLabel,
                    icon = Icons.Rounded.ArrowUpward,
                    isShimmering = uiState.phase == SpeedTestPhase.UPLOAD && uiState.uploadMbps == null,
                    accentColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    label = stringResource(R.string.metric_ping),
                    value = uiState.pingMs?.let { String.format(Locale.US, "%.1f", it) } ?: placeholder,
                    unit = msLabel,
                    icon = Icons.Rounded.Speed,
                    isShimmering = uiState.phase == SpeedTestPhase.PING && uiState.pingMs == null,
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = stringResource(R.string.metric_jitter),
                    value = uiState.jitterMs?.let { String.format(Locale.US, "%.1f", it) } ?: placeholder,
                    unit = msLabel,
                    icon = Icons.Rounded.GraphicEq,
                    isShimmering = uiState.phase == SpeedTestPhase.PING && uiState.jitterMs == null,
                    accentColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
            }

            // Live Throughput Chart
            LiveThroughputChart(
                points = uiState.chartPoints,
                speedUnit = prefs.speedUnit
            )

            Spacer(modifier = Modifier.height(12.dp))
        }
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
}

@Composable
private fun NetworkInfoStrip(
    snapshot: NetworkSnapshot,
    onRequestSsidPermission: () -> Unit,
    onRequestMobileDetailPermission: () -> Unit
) {
    val typeIcon = when (snapshot.type) {
        NetworkType.WIFI -> Icons.Rounded.Wifi
        NetworkType.ETHERNET -> Icons.Rounded.Router
        NetworkType.OFFLINE -> Icons.Rounded.WifiOff
        else -> Icons.Rounded.SignalCellularAlt
    }
    val typeLabel = networkTypeLabel(snapshot.type)
    val operatorText = when {
        snapshot.type == NetworkType.OFFLINE -> stringResource(R.string.network_offline)
        snapshot.operatorOrSsid.isNotBlank() -> snapshot.operatorOrSsid
        snapshot.needsLocationForSsid -> stringResource(R.string.network_wifi_hidden_ssid)
        else -> stringResource(R.string.network_unknown_operator)
    }
    val signalQualityText = when (snapshot.signalQuality) {
        SignalQuality.EXCELLENT -> stringResource(R.string.signal_excellent)
        SignalQuality.GOOD -> stringResource(R.string.signal_good)
        SignalQuality.FAIR -> stringResource(R.string.signal_fair)
        SignalQuality.WEAK -> stringResource(R.string.signal_weak)
        SignalQuality.UNAVAILABLE -> stringResource(R.string.signal_unavailable)
    }
    val signalDetail = if (snapshot.signalDbm != null) {
        "$signalQualityText • ${stringResource(R.string.unit_dbm, snapshot.signalDbm)}"
    } else {
        signalQualityText
    }

    val clickableModifier = when {
        snapshot.needsLocationForSsid -> Modifier.clickable { onRequestSsidPermission() }
        snapshot.needsPhoneStateForMobileDetail -> Modifier.clickable { onRequestMobileDetailPermission() }
        else -> Modifier
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White.copy(alpha = 0.14f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .then(clickableModifier)
            .testTag("network_info_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.White.copy(alpha = 0.2f),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = typeIcon,
                        contentDescription = stringResource(R.string.cd_signal_strength),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color.White.copy(alpha = 0.24f)
                    ) {
                        Text(
                            text = typeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = operatorText,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = signalDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.84f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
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
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            if (isShimmering) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.72f)
                        .height(28.dp)
                        .shimmerPlaceholder(enabled = true, cornerRadiusDp = 8)
                )
            } else {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = value,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    Text(
                        text = unit,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun networkTypeLabel(type: NetworkType): String = when (type) {
    NetworkType.WIFI -> stringResource(R.string.network_wifi)
    NetworkType.FIVE_G -> stringResource(R.string.network_5g)
    NetworkType.FOUR_G -> stringResource(R.string.network_4g)
    NetworkType.THREE_G -> stringResource(R.string.network_3g)
    NetworkType.MOBILE -> stringResource(R.string.network_mobile)
    NetworkType.ETHERNET -> stringResource(R.string.network_ethernet)
    NetworkType.OFFLINE -> stringResource(R.string.network_offline)
}
