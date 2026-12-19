package com.example.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.export.HistoryExporter
import com.example.core.video.QualityRating
import com.example.data.local.SpeedTestResultEntity
import com.example.data.local.VideoTestResultEntity
import com.example.domain.model.NetworkType
import com.example.domain.model.SpeedServerProvider
import com.example.domain.model.SpeedUnit
import com.example.ui.components.FriendlyEmptyState
import com.example.ui.components.PSpeedGradientHeader
import com.example.ui.components.shimmerPlaceholder
import com.example.ui.speed.networkTypeLabel
import com.example.ui.tools.video.QualityTierChip
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    onNavigateToSpeed: () -> Unit,
    onNavigateToVideoTest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var selectedSpeedItem by remember { mutableStateOf<SpeedTestResultEntity?>(null) }
    var speedToDelete by remember { mutableStateOf<SpeedTestResultEntity?>(null) }
    var selectedVideoItem by remember { mutableStateOf<VideoTestResultEntity?>(null) }
    var videoToDelete by remember { mutableStateOf<VideoTestResultEntity?>(null) }

    val unitLabel = if (prefs.speedUnit == SpeedUnit.MBPS) {
        stringResource(R.string.unit_mbps)
    } else {
        stringResource(R.string.unit_mbs)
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
            item(key = "history_header") {
                PSpeedGradientHeader(
                    title = stringResource(R.string.history_screen_title),
                    trailing = {
                        if (uiState.activeCategory == HistoryCategoryTab.SPEED &&
                            uiState.filteredItems.isNotEmpty()
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                IconButton(
                                    onClick = {
                                        val text = HistoryExporter.formatListAsText(
                                            context,
                                            uiState.filteredItems,
                                            prefs.speedUnit
                                        )
                                        HistoryExporter.shareText(
                                            context,
                                            text,
                                            context.getString(R.string.history_share_chooser)
                                        )
                                    },
                                    modifier = Modifier.testTag("history_share_all_text")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Share,
                                        contentDescription = stringResource(R.string.history_export_text),
                                        tint = Color.White
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        HistoryExporter.shareCsv(
                                            context,
                                            uiState.filteredItems,
                                            context.getString(R.string.history_share_csv_chooser)
                                        )
                                    },
                                    modifier = Modifier.testTag("history_export_all_csv")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.TableChart,
                                        contentDescription = stringResource(R.string.history_export_csv),
                                        tint = Color.White
                                    )
                                }
                            }
                        }
                    }
                ) {
                    // Speed Tests vs Video Tests Switcher
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CategorySwitchButton(
                            label = stringResource(R.string.history_type_speed),
                            icon = Icons.Rounded.Speed,
                            selected = uiState.activeCategory == HistoryCategoryTab.SPEED,
                            onClick = { viewModel.setCategory(HistoryCategoryTab.SPEED) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("history_tab_speed")
                        )
                        CategorySwitchButton(
                            label = stringResource(R.string.history_type_video),
                            icon = Icons.Rounded.OndemandVideo,
                            selected = uiState.activeCategory == HistoryCategoryTab.VIDEO,
                            onClick = { viewModel.setCategory(HistoryCategoryTab.VIDEO) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("history_tab_video")
                        )
                    }

                    if (uiState.activeCategory == HistoryCategoryTab.SPEED) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HeaderStatPill(
                                label = stringResource(R.string.history_stat_tests),
                                value = uiState.filteredItems.size.toString(),
                                modifier = Modifier.weight(1f)
                            )
                            HeaderStatPill(
                                label = stringResource(R.string.history_stat_best_dl),
                                value = uiState.bestDownloadMbps?.let {
                                    "${prefs.speedUnit.formatValue(it)} $unitLabel"
                                } ?: stringResource(R.string.value_placeholder),
                                modifier = Modifier.weight(1f)
                            )
                            HeaderStatPill(
                                label = stringResource(R.string.history_stat_avg_ping),
                                value = uiState.avgPingMs?.let {
                                    "${String.format(Locale.US, "%.0f", it)} ${stringResource(R.string.unit_ms)}"
                                } ?: stringResource(R.string.value_placeholder),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Network filter chips
            item(key = "history_filters") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HistoryFilter.entries.forEach { filter ->
                        val label = when (filter) {
                            HistoryFilter.ALL -> stringResource(R.string.history_filter_all)
                            HistoryFilter.WIFI -> stringResource(R.string.network_wifi)
                            HistoryFilter.FIVE_G -> stringResource(R.string.network_5g)
                            HistoryFilter.FOUR_G -> stringResource(R.string.network_4g)
                            HistoryFilter.OTHER -> stringResource(R.string.history_filter_other)
                        }
                        FilterChip(
                            selected = uiState.selectedFilter == filter,
                            onClick = { viewModel.setFilter(filter) },
                            label = { Text(label) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("history_filter_${filter.name.lowercase()}")
                        )
                    }
                }
            }

            if (uiState.isLoading) {
                items(3) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp)
                            .shimmerPlaceholder(enabled = true, cornerRadiusDp = 22)
                    )
                }
            } else if (uiState.activeCategory == HistoryCategoryTab.SPEED) {
                if (uiState.allItems.isEmpty()) {
                    item(key = "history_empty") {
                        FriendlyEmptyState(
                            title = stringResource(R.string.history_empty_title),
                            description = stringResource(R.string.history_empty_desc),
                            illustrationRes = R.drawable.img_empty_history_1797241074443,
                            contentDescription = stringResource(R.string.cd_empty_history),
                            actionLabel = stringResource(R.string.history_go_to_speed),
                            onAction = onNavigateToSpeed
                        )
                    }
                } else if (uiState.filteredItems.isEmpty()) {
                    item(key = "history_filter_empty") {
                        FriendlyEmptyState(
                            title = stringResource(R.string.history_empty_filter_title),
                            description = stringResource(R.string.history_empty_filter_desc),
                            illustrationRes = R.drawable.img_empty_history_1797241074443,
                            contentDescription = stringResource(R.string.cd_empty_history)
                        )
                    }
                } else {
                    items(uiState.filteredItems, key = { "speed_${it.id}" }) { item ->
                        HistoryResultCard(
                            item = item,
                            speedUnit = prefs.speedUnit,
                            unitLabel = unitLabel,
                            onClick = { selectedSpeedItem = item },
                            onDeleteClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                speedToDelete = item
                            }
                        )
                    }
                }
            } else {
                // VIDEO TESTS TAB
                if (uiState.allVideoItems.isEmpty()) {
                    item(key = "video_history_empty") {
                        FriendlyEmptyState(
                            title = stringResource(R.string.history_video_empty_title),
                            description = stringResource(R.string.history_video_empty_desc),
                            illustrationRes = R.drawable.img_empty_history_1797241074443,
                            contentDescription = stringResource(R.string.cd_empty_history),
                            actionLabel = stringResource(R.string.history_go_to_video),
                            onAction = onNavigateToVideoTest
                        )
                    }
                } else if (uiState.filteredVideoItems.isEmpty()) {
                    item(key = "video_history_filter_empty") {
                        FriendlyEmptyState(
                            title = stringResource(R.string.history_empty_filter_title),
                            description = stringResource(R.string.history_empty_filter_desc),
                            illustrationRes = R.drawable.img_empty_history_1797241074443,
                            contentDescription = stringResource(R.string.cd_empty_history)
                        )
                    }
                } else {
                    items(uiState.filteredVideoItems, key = { "video_${it.id}" }) { item ->
                        VideoHistoryCard(
                            item = item,
                            onClick = { selectedVideoItem = item },
                            onDeleteClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                videoToDelete = item
                            }
                        )
                    }
                }
            }

            item(key = "history_bottom_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    // Speed Detail Bottom Sheet
    val detailSpeed = selectedSpeedItem
    if (detailSpeed != null) {
        ModalBottomSheet(
            onDismissRequest = { selectedSpeedItem = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            HistoryDetailSheet(
                item = detailSpeed,
                speedUnit = prefs.speedUnit,
                unitLabel = unitLabel,
                onShareText = {
                    val text = HistoryExporter.formatSingleAsText(context, detailSpeed, prefs.speedUnit)
                    HistoryExporter.shareText(
                        context,
                        text,
                        context.getString(R.string.history_share_chooser)
                    )
                },
                onShareCsv = {
                    HistoryExporter.shareCsv(
                        context,
                        listOf(detailSpeed),
                        context.getString(R.string.history_share_csv_chooser)
                    )
                },
                onDelete = {
                    selectedSpeedItem = null
                    speedToDelete = detailSpeed
                }
            )
        }
    }

    // Video Detail Bottom Sheet
    val detailVideo = selectedVideoItem
    if (detailVideo != null) {
        ModalBottomSheet(
            onDismissRequest = { selectedVideoItem = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            VideoHistoryDetailSheet(
                item = detailVideo,
                onDelete = {
                    selectedVideoItem = null
                    videoToDelete = detailVideo
                }
            )
        }
    }

    // Speed Delete Confirmation Dialog
    val pendingSpeedDelete = speedToDelete
    if (pendingSpeedDelete != null) {
        AlertDialog(
            onDismissRequest = { speedToDelete = null },
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.history_delete_confirm_title)) },
            text = { Text(stringResource(R.string.history_delete_confirm_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteResult(pendingSpeedDelete.id)
                        speedToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.testTag("history_delete_confirm_button")
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { speedToDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Video Delete Confirmation Dialog
    val pendingVideoDelete = videoToDelete
    if (pendingVideoDelete != null) {
        AlertDialog(
            onDismissRequest = { videoToDelete = null },
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.history_delete_confirm_title)) },
            text = { Text(stringResource(R.string.history_delete_confirm_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteVideoResult(pendingVideoDelete.id)
                        videoToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { videoToDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun CategorySwitchButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) Color.White else Color.White.copy(alpha = 0.16f),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) Color(0xFF1A1B24) else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HeaderStatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White.copy(alpha = 0.15f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.82f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun VideoHistoryCard(
    item: VideoTestResultEntity,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val netType = NetworkType.fromKey(item.networkType)
    val dateFormatted = remember(item.timestampMillis) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(item.timestampMillis))
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .testTag("video_history_item_${item.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.OndemandVideo,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = item.recommendedQuality,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "• ${networkTypeLabel(netType)}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = dateFormatted,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(onClick = onDeleteClick) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_delete_item),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                CompactMetric(
                    icon = Icons.Rounded.HighQuality,
                    label = stringResource(R.string.video_metric_resolution),
                    value = item.maxResolutionLabel,
                    tint = MaterialTheme.colorScheme.primary
                )
                CompactMetric(
                    icon = Icons.Rounded.Speed,
                    label = stringResource(R.string.video_metric_bitrate),
                    value = "${String.format(Locale.US, "%.1f", item.averageBitrateMbps)} ${stringResource(R.string.unit_mbps)}",
                    tint = MaterialTheme.colorScheme.secondary
                )
                CompactMetric(
                    icon = Icons.Rounded.Timer,
                    label = stringResource(R.string.video_metric_startup),
                    value = "${item.startupTimeMs} ${stringResource(R.string.unit_ms)}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun VideoHistoryDetailSheet(
    item: VideoTestResultEntity,
    onDelete: () -> Unit
) {
    val netType = NetworkType.fromKey(item.networkType)
    val dateFormatted = remember(item.timestampMillis) {
        DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT)
            .format(Date(item.timestampMillis))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.history_video_detail_title),
            style = MaterialTheme.typography.headlineSmall
        )

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DetailRow(stringResource(R.string.history_detail_date), dateFormatted)
                DetailRow(stringResource(R.string.history_detail_network), networkTypeLabel(netType))
                DetailRow(stringResource(R.string.history_video_stream), item.streamName)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                DetailRow(stringResource(R.string.video_recommended_title), item.recommendedQuality)
                DetailRow(stringResource(R.string.video_metric_resolution), item.maxResolutionLabel)
                DetailRow(
                    stringResource(R.string.video_metric_bitrate),
                    "${String.format(Locale.US, "%.1f", item.averageBitrateMbps)} ${stringResource(R.string.unit_mbps)}"
                )
                DetailRow(
                    stringResource(R.string.video_metric_startup),
                    "${item.startupTimeMs} ${stringResource(R.string.unit_ms)}"
                )
                DetailRow(
                    stringResource(R.string.video_metric_buffering),
                    stringResource(
                        R.string.video_buffering_value,
                        item.bufferingCount,
                        item.bufferingDurationMs / 1000.0
                    )
                )
                DetailRow(stringResource(R.string.video_metric_dropped), item.droppedFrames.toString())
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QualityTierChip("480p", QualityRating.fromKey(item.rating480p), Modifier.weight(1f))
            QualityTierChip("720p", QualityRating.fromKey(item.rating720p), Modifier.weight(1f))
            QualityTierChip("1080p", QualityRating.fromKey(item.rating1080p), Modifier.weight(1f))
            QualityTierChip("4K", QualityRating.fromKey(item.rating4k), Modifier.weight(1f))
        }

        TextButton(
            onClick = onDelete,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
        ) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.action_delete))
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun HistoryResultCard(
    item: SpeedTestResultEntity,
    speedUnit: SpeedUnit,
    unitLabel: String,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val netType = NetworkType.fromKey(item.networkType)
    val icon = when (netType) {
        NetworkType.WIFI -> Icons.Rounded.Wifi
        NetworkType.ETHERNET -> Icons.Rounded.Router
        else -> Icons.Rounded.SignalCellularAlt
    }
    val dateFormatted = remember(item.timestampMillis) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(item.timestampMillis))
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .testTag("history_item_${item.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = networkTypeLabel(netType),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (item.operatorName.isNotBlank()) {
                                Text(
                                    text = "• ${item.operatorName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = dateFormatted,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (item.latitude != null && item.longitude != null) {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            if (item.networkChanged) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.errorContainer
                                ) {
                                    Text(
                                        text = stringResource(R.string.history_network_changed_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier.testTag("history_delete_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_delete_item),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                CompactMetric(
                    icon = Icons.Rounded.ArrowDownward,
                    label = stringResource(R.string.metric_download),
                    value = "${speedUnit.formatValue(item.downloadMbps)} $unitLabel",
                    tint = MaterialTheme.colorScheme.primary
                )
                CompactMetric(
                    icon = Icons.Rounded.ArrowUpward,
                    label = stringResource(R.string.metric_upload),
                    value = "${speedUnit.formatValue(item.uploadMbps)} $unitLabel",
                    tint = MaterialTheme.colorScheme.secondary
                )
                CompactMetric(
                    icon = Icons.Rounded.Speed,
                    label = stringResource(R.string.metric_ping),
                    value = "${String.format(Locale.US, "%.0f", item.pingMs)} ${stringResource(R.string.unit_ms)}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CompactMetric(
    icon: ImageVector,
    label: String,
    value: String,
    tint: Color
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun HistoryDetailSheet(
    item: SpeedTestResultEntity,
    speedUnit: SpeedUnit,
    unitLabel: String,
    onShareText: () -> Unit,
    onShareCsv: () -> Unit,
    onDelete: () -> Unit
) {
    val netType = NetworkType.fromKey(item.networkType)
    val provider = SpeedServerProvider.fromKey(item.serverProvider)
    val providerLabel = when (provider) {
        SpeedServerProvider.CLOUDFLARE -> stringResource(R.string.provider_cloudflare)
        SpeedServerProvider.MLAB_NDT7 -> stringResource(R.string.provider_mlab)
    }
    val dateFormatted = remember(item.timestampMillis) {
        DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT)
            .format(Date(item.timestampMillis))
    }
    val locationText = if (item.latitude != null && item.longitude != null) {
        val coords = String.format(Locale.US, "%.5f, %.5f", item.latitude, item.longitude)
        val acc = item.locationAccuracyMeters?.let {
            " • ${stringResource(R.string.location_accuracy_meters, it)}"
        }.orEmpty()
        coords + acc
    } else {
        stringResource(R.string.history_location_not_saved)
    }
    val qualityLabel = when (item.signalQuality.uppercase()) {
        "EXCELLENT" -> stringResource(R.string.signal_excellent)
        "GOOD" -> stringResource(R.string.signal_good)
        "FAIR" -> stringResource(R.string.signal_fair)
        "POOR" -> stringResource(R.string.signal_poor)
        else -> ""
    }
    val signalText = when {
        item.signalDbm != null && qualityLabel.isNotBlank() ->
            "$qualityLabel • ${stringResource(R.string.unit_dbm, item.signalDbm)}"
        item.signalDbm != null -> stringResource(R.string.unit_dbm, item.signalDbm)
        else -> stringResource(R.string.value_not_available)
    }

    val serverDisplay = if (item.serverLocation.isNotBlank()) {
        "$providerLabel • ${item.serverLocation}"
    } else {
        providerLabel
    }
    val msLabel = stringResource(R.string.unit_ms)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.history_detail_title),
            style = MaterialTheme.typography.headlineSmall
        )

        if (item.networkChanged) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.history_network_changed_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }

        if (item.isLowConfidence) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.speed_low_confidence_title),
                        style = MaterialTheme.typography.labelMedium,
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

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DetailRow(stringResource(R.string.history_detail_date), dateFormatted)
                DetailRow(stringResource(R.string.history_detail_network), networkTypeLabel(netType))
                DetailRow(
                    stringResource(R.string.history_detail_operator),
                    item.operatorName.ifBlank { stringResource(R.string.value_not_available) }
                )
                DetailRow(stringResource(R.string.history_detail_signal), signalText)
                DetailRow(
                    stringResource(R.string.signal_detail_band),
                    item.signalBand.ifBlank { stringResource(R.string.value_not_available) }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                DetailRow(
                    stringResource(R.string.metric_download),
                    "${speedUnit.formatValue(item.downloadMbps)} $unitLabel"
                )
                DetailRow(
                    stringResource(R.string.metric_upload),
                    "${speedUnit.formatValue(item.uploadMbps)} $unitLabel"
                )
                DetailRow(
                    stringResource(R.string.metric_ping),
                    "${String.format(Locale.US, "%.1f", item.pingMs)} $msLabel"
                )
                DetailRow(
                    stringResource(R.string.metric_jitter),
                    "${String.format(Locale.US, "%.1f", item.jitterMs)} $msLabel"
                )
                if (item.packetLossPercent != null) {
                    DetailRow(
                        stringResource(R.string.speed_detail_packet_loss),
                        String.format(Locale.US, "%.1f%%", item.packetLossPercent)
                    )
                }
                if (item.downloadLoadedPingMs != null) {
                    DetailRow(
                        stringResource(R.string.speed_detail_loaded_dl),
                        "${String.format(Locale.US, "%.1f", item.downloadLoadedPingMs)} $msLabel"
                    )
                }
                if (item.uploadLoadedPingMs != null) {
                    DetailRow(
                        stringResource(R.string.speed_detail_loaded_ul),
                        "${String.format(Locale.US, "%.1f", item.uploadLoadedPingMs)} $msLabel"
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                DetailRow(stringResource(R.string.history_detail_server), serverDisplay)
                if (item.durationMillis > 0L) {
                    DetailRow(
                        stringResource(R.string.speed_detail_duration),
                        stringResource(R.string.speed_detail_seconds, item.durationMillis / 1000.0)
                    )
                }
                if (item.connectionCount > 0) {
                    DetailRow(
                        stringResource(R.string.speed_detail_connections),
                        item.connectionCount.toString()
                    )
                }
                DetailRow(stringResource(R.string.history_detail_location), locationText)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onShareText,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("detail_share_text_button")
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.history_export_text))
            }
            OutlinedButton(
                onClick = onShareCsv,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("detail_share_csv_button")
            ) {
                Icon(Icons.Rounded.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.history_export_csv))
            }
        }

        TextButton(
            onClick = onDelete,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("detail_delete_button")
        ) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.action_delete))
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
