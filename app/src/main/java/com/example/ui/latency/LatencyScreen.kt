package com.example.ui.latency

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

internal enum class LatencySortColumn {
    PLATFORM,
    LATENCY,
    STATUS,
    OUTAGE
}

internal enum class LatencySortDirection {
    ASC,
    DESC
}

internal fun sortLatencyItems(
    items: List<LatencyPlatformUiItem>,
    column: LatencySortColumn?,
    direction: LatencySortDirection
): List<LatencyPlatformUiItem> {
    if (column == null) return items
    val nameKey: (LatencyPlatformUiItem) -> String = { it.entity.name.lowercase(Locale.ROOT) }

    return when (column) {
        LatencySortColumn.PLATFORM -> {
            if (direction == LatencySortDirection.ASC) {
                items.sortedBy(nameKey)
            } else {
                items.sortedByDescending(nameKey)
            }
        }
        LatencySortColumn.LATENCY -> {
            items.sortedWith(
                compareBy<LatencyPlatformUiItem>(
                    { it.measurement.averageMs == null },
                    {
                        val v = it.measurement.averageMs ?: Double.MAX_VALUE
                        if (direction == LatencySortDirection.ASC) v else -v
                    },
                    nameKey
                )
            )
        }
        LatencySortColumn.STATUS -> {
            fun statusRank(q: LatencyQuality): Int = when (q) {
                LatencyQuality.GOOD -> 0
                LatencyQuality.FAIR -> 1
                LatencyQuality.POOR -> 2
                LatencyQuality.UNREACHABLE -> 3
                LatencyQuality.IDLE -> 4
            }
            items.sortedWith(
                compareBy<LatencyPlatformUiItem>(
                    { it.measurement.quality == LatencyQuality.IDLE },
                    {
                        val rank = statusRank(it.measurement.quality)
                        if (direction == LatencySortDirection.ASC) rank else -rank
                    },
                    nameKey
                )
            )
        }
        LatencySortColumn.OUTAGE -> {
            items.sortedWith(
                compareBy<LatencyPlatformUiItem>(
                    {
                        val hasDirectPage = !it.entity.downdetectorSlug.isNullOrBlank()
                        if (direction == LatencySortDirection.ASC) !hasDirectPage else hasDirectPage
                    },
                    nameKey
                )
            )
        }
    }
}

private const val COL_PLATFORM_WEIGHT = 1.25f
private const val COL_LATENCY_WEIGHT = 0.85f
private const val COL_STATUS_WEIGHT = 0.95f
private val COL_OUTAGE_WIDTH = 48.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LatencyScreen(
    viewModel: LatencyViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var showAddDialog by remember { mutableStateOf(false) }
    var sortColumn by remember { mutableStateOf<LatencySortColumn?>(null) }
    var sortDirection by remember { mutableStateOf(LatencySortDirection.ASC) }

    val sortedApps = remember(uiState.apps, sortColumn, sortDirection) {
        sortLatencyItems(uiState.apps, sortColumn, sortDirection)
    }
    val sortedGames = remember(uiState.games, sortColumn, sortDirection) {
        sortLatencyItems(uiState.games, sortColumn, sortDirection)
    }

    val onColumnHeaderClick: (LatencySortColumn) -> Unit = { clicked ->
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (sortColumn == clicked) {
            sortDirection = if (sortDirection == LatencySortDirection.ASC) {
                LatencySortDirection.DESC
            } else {
                LatencySortDirection.ASC
            }
        } else {
            sortColumn = clicked
            sortDirection = LatencySortDirection.ASC
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            item(key = "latency_header") {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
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
            }

            // Overall Status Banner
            if (uiState.overallStatus != OverallLatencyStatus.IDLE) {
                item(key = "overall_status_banner") {
                    Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
                        OverallStatusBanner(
                            status = uiState.overallStatus,
                            testedCount = uiState.testedCount
                        )
                    }
                }
            }

            // Sticky column header stays visible while scrolling through Apps and Games
            stickyHeader(key = "latency_table_header") {
                LatencyTableHeaderRow(
                    activeColumn = sortColumn,
                    direction = sortDirection,
                    onSortClick = onColumnHeaderClick
                )
            }

            if (uiState.isLoadingPlatforms) {
                items(6) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .height(44.dp)
                            .shimmerPlaceholder(enabled = true, cornerRadiusDp = 10)
                    )
                }
            } else {
                // Section 1: Apps
                item(key = "section_apps") {
                    TableSectionRow(
                        icon = Icons.Rounded.Apps,
                        title = stringResource(R.string.latency_group_apps),
                        count = sortedApps.size
                    )
                }

                itemsIndexed(
                    items = sortedApps,
                    key = { _, item -> "app_${item.entity.id}" }
                ) { index, item ->
                    LatencyTableRow(
                        item = item,
                        showBottomDivider = index < sortedApps.lastIndex,
                        onRetest = { viewModel.testSingle(item.entity) },
                        onRemove = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.removePlatform(item.entity.id)
                        },
                        onCheckOutage = { openOutageReport(context, item.entity) }
                    )
                }

                // Section 2: Games
                item(key = "section_games") {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    TableSectionRow(
                        icon = Icons.Rounded.SportsEsports,
                        title = stringResource(R.string.latency_section_games),
                        count = sortedGames.size
                    )
                }

                item(key = "games_estimate_notice") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.latency_games_estimate_note),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                itemsIndexed(
                    items = sortedGames,
                    key = { _, item -> "game_${item.entity.id}" }
                ) { index, item ->
                    LatencyTableRow(
                        item = item,
                        showBottomDivider = index < sortedGames.lastIndex,
                        onRetest = { viewModel.testSingle(item.entity) },
                        onRemove = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.removePlatform(item.entity.id)
                        },
                        onCheckOutage = { openOutageReport(context, item.entity) }
                    )
                }

                item(key = "table_footer_hint") {
                    Text(
                        text = stringResource(R.string.latency_row_actions_hint),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    )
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
private fun LatencyTableHeaderRow(
    activeColumn: LatencySortColumn?,
    direction: LatencySortDirection,
    onSortClick: (LatencySortColumn) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("latency_table_header")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SortableHeaderCell(
                    label = stringResource(R.string.latency_col_platform),
                    isActive = activeColumn == LatencySortColumn.PLATFORM,
                    direction = direction,
                    alignment = Alignment.CenterStart,
                    onClick = { onSortClick(LatencySortColumn.PLATFORM) },
                    modifier = Modifier
                        .weight(COL_PLATFORM_WEIGHT)
                        .testTag("latency_sort_platform")
                )
                SortableHeaderCell(
                    label = stringResource(R.string.latency_col_latency),
                    isActive = activeColumn == LatencySortColumn.LATENCY,
                    direction = direction,
                    alignment = Alignment.CenterEnd,
                    onClick = { onSortClick(LatencySortColumn.LATENCY) },
                    modifier = Modifier
                        .weight(COL_LATENCY_WEIGHT)
                        .testTag("latency_sort_latency")
                )
                SortableHeaderCell(
                    label = stringResource(R.string.latency_col_status),
                    isActive = activeColumn == LatencySortColumn.STATUS,
                    direction = direction,
                    alignment = Alignment.CenterStart,
                    onClick = { onSortClick(LatencySortColumn.STATUS) },
                    modifier = Modifier
                        .weight(COL_STATUS_WEIGHT)
                        .padding(start = 10.dp)
                        .testTag("latency_sort_status")
                )
                SortableHeaderCell(
                    label = stringResource(R.string.latency_col_outage),
                    isActive = activeColumn == LatencySortColumn.OUTAGE,
                    direction = direction,
                    alignment = Alignment.Center,
                    onClick = { onSortClick(LatencySortColumn.OUTAGE) },
                    modifier = Modifier
                        .width(COL_OUTAGE_WIDTH)
                        .testTag("latency_sort_outage")
                )
            }
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
private fun SortableHeaderCell(
    label: String,
    isActive: Boolean,
    direction: LatencySortDirection,
    alignment: Alignment,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sortCd = stringResource(R.string.cd_sort_column, label)
    val textColor = if (isActive) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = sortCd }
            .padding(horizontal = 4.dp, vertical = 6.dp),
        contentAlignment = alignment
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold
                ),
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (isActive) {
                Icon(
                    imageVector = if (direction == LatencySortDirection.ASC) {
                        Icons.Rounded.ArrowUpward
                    } else {
                        Icons.Rounded.ArrowDownward
                    },
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}

@Composable
private fun TableSectionRow(
    icon: ImageVector,
    title: String,
    count: Int
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
            )
        }
    }
}

@Composable
private fun LatencyTableRow(
    item: LatencyPlatformUiItem,
    showBottomDivider: Boolean,
    onRetest: () -> Unit,
    onRemove: () -> Unit,
    onCheckOutage: () -> Unit
) {
    val uiConfig = LocalPSpeedUiConfig.current
    val meas = item.measurement
    var menuExpanded by remember { mutableStateOf(false) }

    val hostDisplay = remember(item.entity.url) {
        runCatching { Uri.parse(item.entity.url).host ?: item.entity.url }.getOrDefault(item.entity.url)
    }

    val statusColor = when (meas.quality) {
        LatencyQuality.GOOD -> uiConfig.statusGood
        LatencyQuality.FAIR -> uiConfig.statusFair
        LatencyQuality.POOR, LatencyQuality.UNREACHABLE -> uiConfig.statusPoor
        LatencyQuality.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    }

    val statusShortLabel = when {
        meas.isTesting -> stringResource(R.string.latency_testing)
        meas.quality == LatencyQuality.GOOD -> stringResource(R.string.latency_status_good)
        meas.quality == LatencyQuality.FAIR -> stringResource(R.string.latency_status_fair)
        meas.quality == LatencyQuality.POOR -> stringResource(R.string.latency_status_poor)
        meas.quality == LatencyQuality.UNREACHABLE -> stringResource(R.string.latency_status_unreachable_short)
        else -> stringResource(R.string.latency_status_idle_short)
    }

    val latencyReadout = when {
        meas.averageMs != null -> String.format(Locale.US, "%.0f", meas.averageMs)
        meas.hasTested -> "—"
        else -> stringResource(R.string.value_placeholder)
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("latency_row_${item.entity.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { menuExpanded = true }
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Column 1: Platform
                    Text(
                        text = item.entity.name,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 13.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(COL_PLATFORM_WEIGHT)
                            .padding(end = 4.dp)
                    )

                    // Column 2: Latency (ms)
                    Box(
                        modifier = Modifier
                            .weight(COL_LATENCY_WEIGHT)
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        if (meas.isTesting) {
                            Box(
                                modifier = Modifier
                                    .width(44.dp)
                                    .height(16.dp)
                                    .shimmerPlaceholder(enabled = true, cornerRadiusDp = 6)
                            )
                        } else {
                            Text(
                                text = latencyReadout,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 13.sp,
                                    lineHeight = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (meas.averageMs != null) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                textAlign = TextAlign.End
                            )
                        }
                    }

                    // Column 3: Status (colored dot + short word)
                    Row(
                        modifier = Modifier
                            .weight(COL_STATUS_WEIGHT)
                            .padding(start = 10.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Text(
                            text = statusShortLabel,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = if (meas.hasTested && !meas.isTesting) {
                                statusColor
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Column 4: Outage icon button
                    Box(
                        modifier = Modifier.width(COL_OUTAGE_WIDTH),
                        contentAlignment = Alignment.Center
                    ) {
                        IconButton(
                            onClick = onCheckOutage,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("outage_button_${item.entity.id}")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = stringResource(R.string.cd_outage_link),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Contextual row menu preserving single-platform Retest & Remove actions
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = item.entity.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (meas.hasTested && meas.successfulSamples > 0) {
                                "$hostDisplay • ${stringResource(R.string.latency_samples_info, meas.successfulSamples)}"
                            } else {
                                hostDisplay
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.latency_retest_one)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        enabled = !meas.isTesting,
                        onClick = {
                            menuExpanded = false
                            onRetest()
                        },
                        modifier = Modifier.testTag("retest_button_${item.entity.id}")
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.latency_remove)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onRemove()
                        },
                        modifier = Modifier.testTag("remove_platform_button_${item.entity.id}")
                    )
                }
            }

            if (showBottomDivider) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
        }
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
        shape = RoundedCornerShape(18.dp),
        color = bgColor,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("latency_overall_status_banner")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                        label = { Text(stringResource(R.string.latency_section_games)) }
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
