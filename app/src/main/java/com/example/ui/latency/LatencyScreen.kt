package com.example.ui.latency

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.LatencyPlatformEntity
import com.example.domain.model.LatencyQuality
import com.example.domain.model.PlatformCategory
import com.example.ui.components.GradientActionButton
import com.example.ui.components.PSpeedGradientHeader
import com.example.ui.components.shimmerPlaceholder
import com.example.ui.theme.LocalPSpeedUiConfig
import com.example.ui.theme.PSpeedGradients
import java.net.URLEncoder
import java.util.Locale

@Composable
fun LatencyScreen(
    viewModel: LatencyViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var showAddDialog by remember { mutableStateOf(false) }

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
            item(key = "latency_header") {
                PSpeedGradientHeader(
                    title = stringResource(R.string.latency_screen_title),
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.resetDefaults()
                                },
                                modifier = Modifier.testTag("latency_reset_defaults_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = stringResource(R.string.latency_reset_defaults),
                                    tint = Color.White
                                )
                            }
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showAddDialog = true
                                },
                                modifier = Modifier.testTag("latency_add_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = stringResource(R.string.latency_add_platform),
                                    tint = Color.White
                                )
                            }
                        }
                    }
                ) {
                    GradientActionButton(
                        text = if (uiState.isTestingAll) {
                            stringResource(R.string.latency_stop)
                        } else {
                            stringResource(R.string.latency_test_all)
                        },
                        icon = if (uiState.isTestingAll) Icons.Rounded.Close else Icons.Rounded.PlayArrow,
                        onClick = {
                            if (uiState.isTestingAll) viewModel.stopAll() else viewModel.testAll()
                        },
                        brush = PSpeedGradients.actionRed,
                        modifier = Modifier.fillMaxWidth(),
                        testTagName = "latency_test_all_button"
                    )
                }
            }

            // Overall Status Banner
            if (uiState.overallStatus != OverallLatencyStatus.IDLE) {
                item(key = "overall_status_banner") {
                    OverallStatusBanner(
                        status = uiState.overallStatus,
                        testedCount = uiState.testedCount
                    )
                }
            }

            // Shimmer state while initial platforms seed
            if (uiState.isLoadingPlatforms) {
                items(4) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(88.dp)
                            .shimmerPlaceholder(enabled = true, cornerRadiusDp = 22)
                    )
                }
            } else {
                // Apps Section
                item(key = "section_apps") {
                    SectionHeaderRow(
                        icon = Icons.Rounded.Apps,
                        title = stringResource(R.string.latency_group_apps),
                        count = uiState.apps.size
                    )
                }

                items(uiState.apps, key = { "app_${it.entity.id}" }) { item ->
                    PlatformLatencyCard(
                        item = item,
                        onRetest = { viewModel.testSingle(item.entity) },
                        onRemove = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.removePlatform(item.entity.id)
                        },
                        onCheckOutage = { openOutageReport(context, item.entity) }
                    )
                }

                // Android Games Section
                item(key = "section_games") {
                    Spacer(modifier = Modifier.height(6.dp))
                    SectionHeaderRow(
                        icon = Icons.Rounded.SportsEsports,
                        title = stringResource(R.string.latency_group_games),
                        count = uiState.games.size
                    )
                }

                item(key = "games_estimate_notice") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.latency_games_estimate_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }

                items(uiState.games, key = { "game_${it.entity.id}" }) { item ->
                    PlatformLatencyCard(
                        item = item,
                        onRetest = { viewModel.testSingle(item.entity) },
                        onRemove = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.removePlatform(item.entity.id)
                        },
                        onCheckOutage = { openOutageReport(context, item.entity) }
                    )
                }

                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    if (showAddDialog) {
        AddPlatformDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { name, url, category ->
                viewModel.addPlatform(name, url, category)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun OverallStatusBanner(
    status: OverallLatencyStatus,
    testedCount: Int
) {
    val uiConfig = LocalPSpeedUiConfig.current
    val (bgColor, contentColor, icon, title, desc) = when (status) {
        OverallLatencyStatus.ALL_DOWN -> BannerMeta(
            bgColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            icon = Icons.Rounded.WifiOff,
            title = stringResource(R.string.latency_all_down_title),
            desc = stringResource(R.string.latency_all_down_desc)
        )
        OverallLatencyStatus.PARTIAL_UNREACHABLE -> BannerMeta(
            bgColor = uiConfig.statusFair.copy(alpha = 0.16f),
            contentColor = uiConfig.statusFair,
            icon = Icons.Rounded.WarningAmber,
            title = stringResource(R.string.latency_partial_down_title),
            desc = stringResource(R.string.latency_partial_down_desc)
        )
        OverallLatencyStatus.ALL_HEALTHY -> BannerMeta(
            bgColor = uiConfig.statusGood.copy(alpha = 0.15f),
            contentColor = uiConfig.statusGood,
            icon = Icons.Rounded.CheckCircle,
            title = stringResource(R.string.latency_all_ok_title),
            desc = stringResource(R.string.latency_all_ok_desc, testedCount)
        )
        OverallLatencyStatus.IDLE -> return
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = bgColor,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("latency_overall_status_banner")
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(22.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = contentColor
                )
                Text(
                    text = desc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

private data class BannerMeta(
    val bgColor: Color,
    val contentColor: Color,
    val icon: ImageVector,
    val title: String,
    val desc: String
)

@Composable
private fun SectionHeaderRow(
    icon: ImageVector,
    title: String,
    count: Int
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun PlatformLatencyCard(
    item: LatencyPlatformUiItem,
    onRetest: () -> Unit,
    onRemove: () -> Unit,
    onCheckOutage: () -> Unit
) {
    val uiConfig = LocalPSpeedUiConfig.current
    val meas = item.measurement
    val isGame = item.category == PlatformCategory.GAME
    val hostDisplay = remember(item.entity.url) {
        runCatching { Uri.parse(item.entity.url).host ?: item.entity.url }.getOrDefault(item.entity.url)
    }

    val statusColor = when (meas.quality) {
        LatencyQuality.GOOD -> uiConfig.statusGood
        LatencyQuality.FAIR -> uiConfig.statusFair
        LatencyQuality.POOR, LatencyQuality.UNREACHABLE -> uiConfig.statusPoor
        LatencyQuality.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val statusLabel = when (meas.quality) {
        LatencyQuality.GOOD -> stringResource(R.string.latency_status_good)
        LatencyQuality.FAIR -> stringResource(R.string.latency_status_fair)
        LatencyQuality.POOR -> stringResource(R.string.latency_status_poor)
        LatencyQuality.UNREACHABLE -> stringResource(R.string.latency_status_unreachable)
        LatencyQuality.IDLE -> stringResource(R.string.latency_status_idle)
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("latency_card_${item.entity.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = item.entity.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isGame) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    text = stringResource(R.string.latency_estimate_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = hostDisplay,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                if (meas.isTesting) {
                    Box(
                        modifier = Modifier
                            .width(84.dp)
                            .height(34.dp)
                            .shimmerPlaceholder(enabled = true, cornerRadiusDp = 12)
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = statusColor.copy(alpha = 0.14f)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            val readout = if (meas.averageMs != null) {
                                "${String.format(Locale.US, "%.0f", meas.averageMs)} ${stringResource(R.string.unit_ms)}"
                            } else if (meas.hasTested) {
                                "—"
                            } else {
                                stringResource(R.string.value_placeholder)
                            }
                            Text(
                                text = readout,
                                style = MaterialTheme.typography.titleSmall,
                                color = statusColor
                            )
                            if (meas.hasTested && meas.successfulSamples > 0) {
                                Text(
                                    text = stringResource(R.string.latency_samples_info, meas.successfulSamples),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor.copy(alpha = 0.9f)
                                )
                            }
                        }
                    }
                }
            }

            if (meas.hasTested && !meas.isTesting) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onCheckOutage,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("outage_button_${item.entity.id}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = stringResource(R.string.cd_outage_link),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.latency_check_outage),
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRetest,
                        enabled = !meas.isTesting,
                        modifier = Modifier.testTag("retest_button_${item.entity.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.latency_retest_one),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier.testTag("remove_platform_button_${item.entity.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.cd_delete_item),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AddPlatformDialog(
    onDismiss: () -> Unit,
    onAdd: (name: String, host: String, category: PlatformCategory) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(PlatformCategory.APP) }
    var showError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = { Text(stringResource(R.string.latency_add_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        showError = false
                    },
                    label = { Text(stringResource(R.string.latency_add_name_label)) },
                    placeholder = { Text(stringResource(R.string.latency_add_name_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_platform_name_input")
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = {
                        host = it
                        showError = false
                    },
                    label = { Text(stringResource(R.string.latency_add_url_label)) },
                    placeholder = { Text(stringResource(R.string.latency_add_url_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_platform_url_input")
                )
                Text(
                    text = stringResource(R.string.latency_add_group_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = category == PlatformCategory.APP,
                        onClick = { category = PlatformCategory.APP },
                        label = { Text(stringResource(R.string.latency_group_apps)) }
                    )
                    FilterChip(
                        selected = category == PlatformCategory.GAME,
                        onClick = { category = PlatformCategory.GAME },
                        label = { Text(stringResource(R.string.latency_group_games)) }
                    )
                }
                if (showError) {
                    Text(
                        text = stringResource(R.string.latency_add_invalid),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedName = name.trim()
                    val trimmedHost = host.trim()
                    if (trimmedName.isBlank() || trimmedHost.isBlank() || !trimmedHost.contains(".")) {
                        showError = true
                    } else {
                        onAdd(trimmedName, trimmedHost, category)
                    }
                },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("add_platform_confirm_button")
            ) {
                Text(stringResource(R.string.action_add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

private fun openOutageReport(context: Context, platform: LatencyPlatformEntity) {
    val targetUrl = if (!platform.downdetectorSlug.isNullOrBlank()) {
        "https://downdetector.com/status/${platform.downdetectorSlug}/"
    } else {
        val encoded = runCatching {
            URLEncoder.encode("${platform.name} down outage reports", "UTF-8")
        }.getOrDefault(platform.name)
        "https://www.google.com/search?q=$encoded"
    }
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}
