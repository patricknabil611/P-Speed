package com.example.ui.tools.devices

import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DevicesOther
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Tv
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.lan.LanDeviceType
import com.example.domain.model.NetworkType
import com.example.ui.components.GradientActionButton
import com.example.ui.components.PSpeedGradientHeader
import com.example.ui.components.PermissionRationaleDialog
import com.example.ui.theme.LocalPSpeedUiConfig
import com.example.ui.theme.PSpeedGradients

private const val PERMISSION_ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

@Composable
fun ConnectedDevicesScreen(
    viewModel: ConnectedDevicesViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val uiConfig = LocalPSpeedUiConfig.current
    val haptic = LocalHapticFeedback.current

    var showLocalNetRationale by remember { mutableStateOf(false) }
    var editingDevice by remember { mutableStateOf<LanDeviceUiItem?>(null) }

    val localNetLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onPermissionResult(granted)
    }

    fun triggerScanWithPermissionCheck() {
        if (!state.isWifiConnected) return
        if (Build.VERSION.SDK_INT >= 37) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                PERMISSION_ACCESS_LOCAL_NETWORK
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                viewModel.startScan()
            } else {
                showLocalNetRationale = true
            }
        } else {
            viewModel.startScan()
        }
    }

    if (showLocalNetRationale) {
        PermissionRationaleDialog(
            title = stringResource(R.string.devices_perm_local_net_title),
            message = stringResource(R.string.devices_perm_local_net_rationale),
            icon = Icons.Rounded.Radar,
            onAllow = {
                showLocalNetRationale = false
                localNetLauncher.launch(PERMISSION_ACCESS_LOCAL_NETWORK)
            },
            onDismiss = {
                showLocalNetRationale = false
                viewModel.onPermissionResult(false)
            }
        )
    }

    editingDevice?.let { device ->
        EditDeviceDialog(
            device = device,
            onDismiss = { editingDevice = null },
            onSave = { newName, isKnown ->
                viewModel.updateDeviceMetadata(
                    ipAddress = device.ipAddress,
                    customName = newName,
                    isKnown = isKnown
                )
                editingDevice = null
            }
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Gradient Header
            item(key = "header") {
                PSpeedGradientHeader(
                    title = stringResource(R.string.devices_screen_title),
                    subtitle = stringResource(R.string.devices_screen_subtitle),
                    trailing = {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.16f))
                                .testTag("devices_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                                tint = Color.White
                            )
                        }
                    }
                ) {
                    if (state.isWifiConnected) {
                        val ssidLabel = state.network.operatorOrSsid
                            .takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.network_wifi)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            HeaderPill(
                                icon = Icons.Rounded.Wifi,
                                label = ssidLabel
                            )
                            state.subnet?.let { subnet ->
                                HeaderPill(
                                    icon = null,
                                    label = stringResource(R.string.devices_subnet_label, subnet.displayCidr)
                                )
                            }
                        }
                    }
                }
            }

            // Wi-Fi Only Guard
            if (!state.isWifiConnected) {
                item(key = "wifi_only_card") {
                    WifiOnlyMessageCard(
                        networkType = state.network.type,
                        isConnected = state.network.isConnected
                    )
                }
            } else {
                // Permission Denied Card (API 37+)
                if (state.permissionDenied && Build.VERSION.SDK_INT >= 37) {
                    item(key = "perm_denied") {
                        LocalNetworkDeniedCard(
                            onRequestAgain = { showLocalNetRationale = true }
                        )
                    }
                }

                // Scan Control & Progress Card
                item(key = "scan_controls") {
                    ScanControlCard(
                        state = state,
                        reduceAnimations = uiConfig.reduceAnimations,
                        onStartScan = { triggerScanWithPermissionCheck() },
                        onCancelScan = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.cancelScan()
                        }
                    )
                }

                // Sleeping / protected devices + MAC address notice
                item(key = "disclaimer") {
                    SleepingDevicesNoticeCard()
                }

                // Summary bar when devices have been discovered
                if (state.devices.isNotEmpty()) {
                    item(key = "summary_bar") {
                        DevicesSummaryBar(
                            totalCount = state.devices.size,
                            unknownCount = state.unknownCount
                        )
                    }
                }

                // Discovered Device Cards
                items(
                    items = state.devices,
                    key = { it.ipAddress }
                ) { device ->
                    LanDeviceCard(
                        device = device,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            editingDevice = device
                        }
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun HeaderPill(
    icon: ImageVector?,
    label: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color.White.copy(alpha = 0.16f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WifiOnlyMessageCard(
    networkType: NetworkType,
    isConnected: Boolean
) {
    val networkLabel = when (networkType) {
        NetworkType.FIVE_G -> stringResource(R.string.network_5g)
        NetworkType.FIVE_G_NSA -> stringResource(R.string.coverage_net_5g_nsa)
        NetworkType.FOUR_G -> stringResource(R.string.network_4g)
        NetworkType.THREE_G -> stringResource(R.string.network_3g)
        NetworkType.ETHERNET -> stringResource(R.string.network_ethernet)
        else -> stringResource(R.string.network_mobile)
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("devices_wifi_only_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.errorContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.WifiOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(32.dp)
                )
            }

            Text(
                text = stringResource(R.string.devices_wifi_only_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            Text(
                text = if (isConnected) {
                    stringResource(R.string.devices_wifi_only_desc_mobile, networkLabel)
                } else {
                    stringResource(R.string.devices_wifi_only_desc_offline)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun LocalNetworkDeniedCard(
    onRequestAgain: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
                Text(
                    text = stringResource(R.string.devices_perm_denied_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = stringResource(R.string.devices_perm_denied_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onRequestAgain,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("devices_request_permission_button")
            ) {
                Text(text = stringResource(R.string.devices_perm_request_again))
            }
        }
    }
}

@Composable
private fun ScanControlCard(
    state: ConnectedDevicesUiState,
    reduceAnimations: Boolean,
    onStartScan: () -> Unit,
    onCancelScan: () -> Unit
) {
    val animatedProgress by animateFloatAsState(
        targetValue = state.progressFraction,
        animationSpec = tween(durationMillis = if (reduceAnimations) 0 else 220),
        label = "lanScanProgress"
    )

    val statusText = when (state.phase) {
        LanScanPhase.IDLE -> stringResource(R.string.devices_scan_idle)
        LanScanPhase.SCANNING -> {
            if (state.totalHosts > 0 && state.scannedHosts >= state.totalHosts && state.isListeningDiscovery) {
                stringResource(R.string.devices_scanning_discovery)
            } else {
                stringResource(R.string.devices_scanning_progress, state.scannedHosts, state.totalHosts)
            }
        }
        LanScanPhase.COMPLETED -> stringResource(R.string.devices_scan_complete, state.devices.size)
        LanScanPhase.CANCELLED -> stringResource(R.string.devices_scan_cancelled, state.devices.size)
        LanScanPhase.ERROR -> stringResource(R.string.devices_scan_error)
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.phase == LanScanPhase.ERROR) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.weight(1f)
                )
                if (state.isScanning && state.totalHosts > 0) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${(state.progressFraction * 100).toInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            AnimatedVisibility(visible = state.isScanning) {
                if (state.totalHosts > 0 && state.scannedHosts < state.totalHosts) {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }

            if (state.isScanning) {
                OutlinedButton(
                    onClick = onCancelScan,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("devices_cancel_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.devices_cancel_button),
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            } else {
                val hasResults = state.phase == LanScanPhase.COMPLETED || state.phase == LanScanPhase.CANCELLED
                GradientActionButton(
                    text = if (hasResults) {
                        stringResource(R.string.devices_rescan_button)
                    } else {
                        stringResource(R.string.devices_scan_button)
                    },
                    icon = if (hasResults) Icons.Rounded.Refresh else Icons.Rounded.Radar,
                    brush = if (hasResults) PSpeedGradients.headerBlueToGrey else PSpeedGradients.actionRed,
                    onClick = onStartScan,
                    modifier = Modifier.fillMaxWidth(),
                    testTagName = if (hasResults) "devices_rescan_button" else "devices_scan_button"
                )
            }
        }
    }
}

@Composable
private fun SleepingDevicesNoticeCard() {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp)
            )
            Text(
                text = stringResource(R.string.devices_disclaimer_sleeping),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DevicesSummaryBar(
    totalCount: Int,
    unknownCount: Int
) {
    val uiConfig = LocalPSpeedUiConfig.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.devices_scan_complete, totalCount),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        val badgeBg = if (unknownCount > 0) {
            uiConfig.statusPoor.copy(alpha = 0.14f)
        } else {
            uiConfig.statusGood.copy(alpha = 0.14f)
        }
        val badgeFg = if (unknownCount > 0) uiConfig.statusPoor else uiConfig.statusGood

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = badgeBg
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = if (unknownCount > 0) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = badgeFg,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (unknownCount > 0) {
                        stringResource(R.string.devices_unknown_summary, unknownCount)
                    } else {
                        stringResource(R.string.devices_all_known_summary)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = badgeFg
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanDeviceCard(
    device: LanDeviceUiItem,
    onClick: () -> Unit
) {
    val uiConfig = LocalPSpeedUiConfig.current
    val isUnknownHighlight = !device.isKnown

    val cardColor = if (isUnknownHighlight) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.24f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val cardBorder = if (isUnknownHighlight) {
        BorderStroke(1.25.dp, uiConfig.statusPoor.copy(alpha = 0.55f))
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }

    val iconContainerColor = when {
        isUnknownHighlight -> uiConfig.statusPoor.copy(alpha = 0.16f)
        device.isRouter || device.isThisPhone -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val iconTint = when {
        isUnknownHighlight -> uiConfig.statusPoor
        device.isRouter || device.isThisPhone -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.primary
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cardColor,
        border = cardBorder,
        tonalElevation = if (isUnknownHighlight) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .testTag("device_card_${device.ipAddress}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(iconContainerColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = deviceTypeIcon(device.deviceType),
                    contentDescription = stringResource(device.deviceType.labelRes),
                    tint = iconTint,
                    modifier = Modifier.size(24.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = device.displayName ?: stringResource(R.string.devices_unnamed_device),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = "${device.ipAddress} • ${stringResource(device.deviceType.labelRes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    if (device.isThisPhone) {
                        DeviceBadge(
                            text = stringResource(R.string.devices_badge_this_phone),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    if (device.isRouter) {
                        DeviceBadge(
                            text = stringResource(R.string.devices_badge_router),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    if (isUnknownHighlight) {
                        DeviceBadge(
                            text = stringResource(R.string.devices_badge_unknown),
                            containerColor = uiConfig.statusPoor.copy(alpha = 0.16f),
                            contentColor = uiConfig.statusPoor
                        )
                    } else {
                        DeviceBadge(
                            text = stringResource(R.string.devices_badge_known),
                            containerColor = uiConfig.statusGood.copy(alpha = 0.14f),
                            contentColor = uiConfig.statusGood
                        )
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val rttLabel = when {
                    device.isThisPhone -> stringResource(R.string.devices_response_local)
                    device.responseTimeMs != null -> stringResource(R.string.devices_response_ms, device.responseTimeMs)
                    else -> stringResource(R.string.value_placeholder)
                }
                val rttColor = when {
                    device.isThisPhone -> MaterialTheme.colorScheme.primary
                    device.responseTimeMs == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    device.responseTimeMs <= 40 -> uiConfig.statusGood
                    device.responseTimeMs <= 120 -> uiConfig.statusFair
                    else -> uiConfig.statusPoor
                }

                Text(
                    text = rttLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = rttColor
                )

                IconButton(
                    onClick = onClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("device_edit_${device.ipAddress}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.cd_edit_device),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceBadge(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun EditDeviceDialog(
    device: LanDeviceUiItem,
    onDismiss: () -> Unit,
    onSave: (customName: String, isKnown: Boolean) -> Unit
) {
    var nameInput by remember(device.ipAddress) {
        mutableStateOf(device.customName ?: device.detectedName.orEmpty())
    }
    var knownChecked by remember(device.ipAddress) {
        mutableStateOf(device.isKnown)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.devices_edit_dialog_title),
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = device.ipAddress,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (!device.detectedName.isNullOrBlank()) {
                    Text(
                        text = stringResource(R.string.devices_edit_detected_name, device.detectedName),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text(stringResource(R.string.devices_edit_name_label)) },
                    placeholder = { Text(stringResource(R.string.devices_edit_name_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("device_edit_name_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.devices_edit_known_label),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.devices_edit_known_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = knownChecked,
                        onCheckedChange = { knownChecked = it },
                        modifier = Modifier.testTag("device_edit_known_switch")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(nameInput, knownChecked) },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("device_edit_save_button")
            ) {
                Text(text = stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("device_edit_cancel_button")
            ) {
                Text(text = stringResource(R.string.action_cancel))
            }
        }
    )
}

private fun deviceTypeIcon(type: LanDeviceType): ImageVector = when (type) {
    LanDeviceType.ROUTER -> Icons.Rounded.Router
    LanDeviceType.PHONE -> Icons.Rounded.Smartphone
    LanDeviceType.COMPUTER -> Icons.Rounded.Computer
    LanDeviceType.TV_MEDIA -> Icons.Rounded.Tv
    LanDeviceType.PRINTER -> Icons.Rounded.Print
    LanDeviceType.SMART_HOME -> Icons.Rounded.Home
    LanDeviceType.GAME_CONSOLE -> Icons.Rounded.SportsEsports
    LanDeviceType.UNKNOWN -> Icons.Rounded.DevicesOther
}
