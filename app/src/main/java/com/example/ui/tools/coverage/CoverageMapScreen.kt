package com.example.ui.tools.coverage

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.ScatterPlot
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.coverage.CoverageDateFilter
import com.example.core.coverage.CoverageDisplayMode
import com.example.core.coverage.CoverageGridCell
import com.example.core.coverage.CoverageMapPoint
import com.example.core.coverage.CoverageNetworkFilter
import com.example.core.coverage.CoveragePointSource
import com.example.core.coverage.SignalQualityTier
import com.example.ui.components.GradientActionButton
import com.example.ui.components.PSpeedGradientHeader
import com.example.ui.components.PermissionRationaleDialog
import com.example.ui.theme.LocalPSpeedUiConfig
import com.example.ui.theme.PSpeedGradients
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CoverageMapScreen(
    viewModel: CoverageMapViewModel,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val uiConfig = LocalPSpeedUiConfig.current

    var showFilters by remember { mutableStateOf(false) }
    var showPermRationale by remember { mutableStateOf(false) }
    var showPreciseLocRationale by remember { mutableStateOf(false) }
    var centerTarget by remember { mutableStateOf<MapCenterTarget?>(null) }
    var selectedPoint by remember { mutableStateOf<CoverageMapPoint?>(null) }
    var selectedCell by remember { mutableStateOf<CoverageGridCell?>(null) }

    // Always stop pending high-accuracy location requests when leaving the Coverage Map screen
    DisposableEffect(viewModel) {
        onDispose {
            viewModel.cancelPendingLocationFetch()
        }
    }

    val recordingPermissions = remember {
        buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.READ_PHONE_STATE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val hasLocation = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        if (hasLocation) {
            viewModel.startRecording()
        } else {
            onShowMessage(context.getString(R.string.coverage_perm_location_denied))
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.exportReadingsToUri(uri) { outcome ->
                val msg = when (outcome) {
                    is CoverageExportOutcome.Success ->
                        context.getString(R.string.coverage_export_success, outcome.count)
                    CoverageExportOutcome.Empty ->
                        context.getString(R.string.coverage_export_empty)
                    CoverageExportOutcome.Failed ->
                        context.getString(R.string.coverage_export_failed)
                }
                onShowMessage(msg)
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importReadingsFromUri(uri) { outcome ->
                val msg = when (outcome) {
                    is CoverageImportOutcome.Success -> {
                        if (outcome.summary.insertedCount > 0) {
                            context.getString(
                                R.string.coverage_import_success,
                                outcome.summary.insertedCount,
                                outcome.summary.skippedDuplicates
                            )
                        } else {
                            context.getString(
                                R.string.coverage_import_none,
                                outcome.summary.skippedDuplicates
                            )
                        }
                    }
                    CoverageImportOutcome.Failed ->
                        context.getString(R.string.coverage_import_failed)
                }
                onShowMessage(msg)
            }
        }
    }

    fun requestStartRecording() {
        val hasPrecise = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        // If only approximate location is granted, ask explicitly for precise location for coverage mapping
        if (hasCoarse && !hasPrecise) {
            showPreciseLocRationale = true
            return
        }

        val needsPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) != PackageManager.PERMISSION_GRANTED

        val needsNotifications = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED

        if (hasPrecise && !needsPhoneState && !needsNotifications) {
            viewModel.startRecording()
        } else {
            showPermRationale = true
        }
    }

    if (showPreciseLocRationale) {
        PermissionRationaleDialog(
            title = stringResource(R.string.coverage_precise_location_title),
            message = stringResource(R.string.coverage_precise_location_rationale),
            icon = Icons.Rounded.MyLocation,
            onAllow = {
                showPreciseLocRationale = false
                permLauncher.launch(recordingPermissions)
            },
            onDismiss = {
                showPreciseLocRationale = false
            }
        )
    }

    if (showPermRationale) {
        PermissionRationaleDialog(
            title = stringResource(R.string.coverage_perm_location_title),
            message = stringResource(R.string.coverage_perm_location_rationale),
            icon = Icons.Rounded.MyLocation,
            onAllow = {
                showPermRationale = false
                permLauncher.launch(recordingPermissions)
            },
            onDismiss = {
                showPermRationale = false
                val hasPrecise = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (hasPrecise) {
                    viewModel.startRecording()
                }
            }
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            PSpeedGradientHeader(
                title = stringResource(R.string.coverage_screen_title),
                subtitle = stringResource(R.string.coverage_screen_subtitle),
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showFilters = !showFilters
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    if (showFilters) Color.White.copy(alpha = 0.30f)
                                    else Color.White.copy(alpha = 0.16f)
                                )
                                .testTag("coverage_toggle_filters_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FilterList,
                                contentDescription = stringResource(R.string.cd_toggle_filters),
                                tint = Color.White
                            )
                        }
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.16f))
                                .testTag("coverage_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                                tint = Color.White
                            )
                        }
                    }
                }
            )

            // Measured-places-only disclaimer
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.coverage_disclaimer),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Interactive OpenStreetMap Card
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp)
                    .clip(RoundedCornerShape(22.dp))
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    CoverageOsmMap(
                        points = state.filteredPoints,
                        gridCells = state.gridCells,
                        displayMode = state.displayMode,
                        centerTarget = centerTarget,
                        onSelectPoint = { pt ->
                            selectedCell = null
                            selectedPoint = pt
                        },
                        onSelectCell = { cell ->
                            selectedPoint = null
                            selectedCell = cell
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Top-start Points / Grid Squares toggle
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        shadowElevation = 3.dp,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            ModeTogglePill(
                                label = stringResource(R.string.coverage_mode_points),
                                icon = Icons.Rounded.ScatterPlot,
                                selected = state.displayMode == CoverageDisplayMode.POINTS,
                                onClick = {
                                    selectedCell = null
                                    viewModel.setDisplayMode(CoverageDisplayMode.POINTS)
                                },
                                tag = "coverage_mode_points"
                            )
                            ModeTogglePill(
                                label = stringResource(R.string.coverage_mode_grid),
                                icon = Icons.Rounded.GridView,
                                selected = state.displayMode == CoverageDisplayMode.GRID,
                                onClick = {
                                    selectedPoint = null
                                    viewModel.setDisplayMode(CoverageDisplayMode.GRID)
                                },
                                tag = "coverage_mode_grid"
                            )
                        }
                    }

                    // Top-end Recenter button
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        shadowElevation = 3.dp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                    ) {
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val rec = state.recordingStatus
                                when {
                                    rec.lastLatitude != null && rec.lastLongitude != null -> {
                                        centerTarget = MapCenterTarget(rec.lastLatitude, rec.lastLongitude, 16.0)
                                    }
                                    state.filteredPoints.isNotEmpty() -> {
                                        val first = state.filteredPoints.first()
                                        centerTarget = MapCenterTarget(first.latitude, first.longitude, 15.0)
                                    }
                                    else -> {
                                        viewModel.fetchCurrentLocation { lat, lon ->
                                            centerTarget = MapCenterTarget(lat, lon, 15.5)
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("coverage_center_map_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MyLocation,
                                contentDescription = stringResource(R.string.cd_center_map),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    // Bottom-start Signal Legend
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LegendDot(color = uiConfig.statusGood, label = stringResource(R.string.coverage_legend_strong))
                            LegendDot(color = uiConfig.statusFair, label = stringResource(R.string.coverage_legend_medium))
                            LegendDot(color = uiConfig.statusPoor, label = stringResource(R.string.coverage_legend_weak))
                        }
                    }

                    // Bottom-end OpenStreetMap Attribution (mandatory OSM requirement)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                val intent = Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://www.openstreetmap.org/copyright")
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { context.startActivity(intent) }
                            }
                            .testTag("coverage_osm_attribution")
                    ) {
                        Text(
                            text = stringResource(R.string.coverage_osm_attribution),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            // Selected Point or Grid Square Detail Card
            selectedPoint?.let { pt ->
                SelectedPointCard(
                    point = pt,
                    onClose = { selectedPoint = null }
                )
            }
            selectedCell?.let { cell ->
                SelectedCellCard(
                    cell = cell,
                    onClose = { selectedCell = null }
                )
            }

            // Recording Controls Card
            RecordingControlsCard(
                state = state,
                onStartRecording = { requestStartRecording() },
                onStopRecording = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    viewModel.stopRecording()
                }
            )

            // Filters Panel (expandable via top filter button or always accessible)
            AnimatedVisibility(visible = showFilters) {
                CoverageFiltersCard(
                    state = state,
                    onNetworkFilter = viewModel::setNetworkFilter,
                    onOperatorFilter = viewModel::setOperatorFilter,
                    onDateFilter = viewModel::setDateFilter,
                    onIncludeSpeedTests = viewModel::setIncludeSpeedTests
                )
            }

            // Summary / Empty Hint
            if (state.filteredPoints.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.coverage_empty_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (state.displayMode == CoverageDisplayMode.GRID) {
                                stringResource(
                                    R.string.coverage_cells_count,
                                    state.gridCells.size,
                                    state.filteredPoints.size
                                )
                            } else {
                                stringResource(R.string.coverage_points_count, state.filteredPoints.size)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CountPill(count = state.strongCount, color = uiConfig.statusGood)
                            CountPill(count = state.mediumCount, color = uiConfig.statusFair)
                            CountPill(count = state.weakCount, color = uiConfig.statusPoor)
                        }
                    }
                }
            }

            // Export & Import Card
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
                    Text(
                        text = stringResource(R.string.coverage_export_privacy_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                exportLauncher.launch("pspeed_coverage_$stamp.json")
                            },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("coverage_export_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileUpload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.coverage_export_button))
                        }

                        OutlinedButton(
                            onClick = {
                                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("coverage_import_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileDownload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.coverage_import_button))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ModeTogglePill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun CountPill(count: Int, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.14f)
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun RecordingControlsCard(
    state: CoverageMapUiState,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit
) {
    val rec = state.recordingStatus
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
            if (rec.isRecording) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error)
                        )
                        Text(
                            text = stringResource(R.string.coverage_recording_live, rec.sessionCount),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (rec.lastNetworkType.isNotBlank()) {
                        val dbm = rec.lastSignalDbm?.let { stringResource(R.string.unit_dbm, it) }.orEmpty()
                        Text(
                            text = listOf(networkDisplayLabel(rec.lastNetworkType), dbm)
                                .filter { it.isNotBlank() }
                                .joinToString(" • "),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                OutlinedButton(
                    onClick = onStopRecording,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.25.dp, MaterialTheme.colorScheme.error),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .testTag("coverage_stop_recording_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.StopCircle,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.coverage_stop_recording),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            } else {
                GradientActionButton(
                    text = stringResource(R.string.coverage_start_recording),
                    icon = Icons.Rounded.RadioButtonChecked,
                    brush = PSpeedGradients.actionRed,
                    onClick = onStartRecording,
                    modifier = Modifier.fillMaxWidth(),
                    testTagName = "coverage_start_recording_button"
                )
            }

            Text(
                text = stringResource(R.string.coverage_recording_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CoverageFiltersCard(
    state: CoverageMapUiState,
    onNetworkFilter: (CoverageNetworkFilter) -> Unit,
    onOperatorFilter: (String?) -> Unit,
    onDateFilter: (CoverageDateFilter) -> Unit,
    onIncludeSpeedTests: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Network Filter
            Text(
                text = stringResource(R.string.coverage_filter_network),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val netOptions = listOf(
                    CoverageNetworkFilter.ALL to R.string.coverage_filter_all,
                    CoverageNetworkFilter.FIVE_G to R.string.coverage_filter_5g,
                    CoverageNetworkFilter.FIVE_G_NSA to R.string.coverage_filter_5g_nsa,
                    CoverageNetworkFilter.FOUR_G to R.string.coverage_filter_4g,
                    CoverageNetworkFilter.THREE_G to R.string.coverage_filter_3g,
                    CoverageNetworkFilter.WIFI to R.string.coverage_filter_wifi
                )
                netOptions.forEach { (filter, labelRes) ->
                    FilterChip(
                        selected = state.networkFilter == filter,
                        onClick = { onNetworkFilter(filter) },
                        label = { Text(stringResource(labelRes)) },
                        modifier = Modifier.testTag("coverage_net_${filter.name.lowercase()}")
                    )
                }
            }

            // Operator Filter
            if (state.availableOperators.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.coverage_filter_operator),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = state.operatorFilter == null,
                        onClick = { onOperatorFilter(null) },
                        label = { Text(stringResource(R.string.coverage_filter_all)) }
                    )
                    state.availableOperators.forEach { op ->
                        FilterChip(
                            selected = state.operatorFilter.equals(op, ignoreCase = true),
                            onClick = { onOperatorFilter(op) },
                            label = {
                                Text(
                                    text = op,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }

            // Date Filter
            Text(
                text = stringResource(R.string.coverage_filter_date),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val dateOptions = listOf(
                    CoverageDateFilter.ALL to R.string.coverage_filter_date_all,
                    CoverageDateFilter.TODAY to R.string.coverage_filter_date_today,
                    CoverageDateFilter.LAST_7_DAYS to R.string.coverage_filter_date_7d,
                    CoverageDateFilter.LAST_30_DAYS to R.string.coverage_filter_date_30d
                )
                dateOptions.forEach { (filter, labelRes) ->
                    FilterChip(
                        selected = state.dateFilter == filter,
                        onClick = { onDateFilter(filter) },
                        label = { Text(stringResource(labelRes)) }
                    )
                }
            }

            // Include Speed Tests Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.coverage_include_speed_tests),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Switch(
                    checked = state.includeSpeedTests,
                    onCheckedChange = onIncludeSpeedTests,
                    modifier = Modifier.testTag("coverage_include_speed_tests_switch")
                )
            }
        }
    }
}

@Composable
private fun SelectedPointCard(
    point: CoverageMapPoint,
    onClose: () -> Unit
) {
    val uiConfig = LocalPSpeedUiConfig.current
    val tierColor = when (point.tier) {
        SignalQualityTier.STRONG -> uiConfig.statusGood
        SignalQualityTier.MEDIUM -> uiConfig.statusFair
        SignalQualityTier.WEAK -> uiConfig.statusPoor
    }
    val dateText = remember(point.timestampMillis) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(point.timestampMillis))
    }
    val sourceLabel = when (point.source) {
        CoveragePointSource.SPEED_TEST -> stringResource(R.string.coverage_source_speed_test)
        CoveragePointSource.IMPORTED -> stringResource(R.string.coverage_source_imported)
        CoveragePointSource.RECORDED -> stringResource(R.string.coverage_source_recorded)
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.25.dp, tierColor.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(tierColor)
                    )
                    Text(
                        text = listOf(
                            networkDisplayLabel(point.networkType),
                            point.operatorName.ifBlank { stringResource(R.string.network_unknown_operator) }
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_close)
                    )
                }
            }

            val signalText = point.signalDbm?.let { stringResource(R.string.unit_dbm, it) }
                ?: stringResource(R.string.value_not_available)
            val qualityText = when (point.signalQuality.uppercase()) {
                "EXCELLENT" -> stringResource(R.string.signal_excellent)
                "GOOD" -> stringResource(R.string.signal_good)
                "FAIR" -> stringResource(R.string.signal_fair)
                "POOR" -> stringResource(R.string.signal_poor)
                else -> ""
            }
            val accuracyText = point.locationAccuracyMeters?.let {
                stringResource(R.string.location_accuracy_meters, it)
            }
            val metaLine = listOfNotNull(
                signalText,
                qualityText.takeIf { it.isNotBlank() },
                point.signalBand.takeIf { it.isNotBlank() },
                accuracyText,
                sourceLabel,
                dateText
            ).joinToString(" • ")
            Text(
                text = metaLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (point.downloadMbps != null && point.uploadMbps != null) {
                Text(
                    text = String.format(
                        Locale.US,
                        "↓ %.1f Mbps  •  ↑ %.1f Mbps  •  %.0f ms",
                        point.downloadMbps,
                        point.uploadMbps,
                        point.pingMs ?: 0.0
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun SelectedCellCard(
    cell: CoverageGridCell,
    onClose: () -> Unit
) {
    val uiConfig = LocalPSpeedUiConfig.current
    val tierColor = when (cell.tier) {
        SignalQualityTier.STRONG -> uiConfig.statusGood
        SignalQualityTier.MEDIUM -> uiConfig.statusFair
        SignalQualityTier.WEAK -> uiConfig.statusPoor
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.25.dp, tierColor.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(tierColor)
                    )
                    Text(
                        text = stringResource(R.string.coverage_cell_detail_title, cell.count),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_close)
                    )
                }
            }

            val avgSignalStr = cell.avgSignalDbm?.let { stringResource(R.string.unit_dbm, it) }
                ?: stringResource(R.string.signal_unavailable)
            Text(
                text = stringResource(R.string.coverage_cell_avg_signal, avgSignalStr),
                style = MaterialTheme.typography.bodyMedium,
                color = tierColor
            )
            Text(
                text = listOf(
                    networkDisplayLabel(cell.dominantNetwork),
                    cell.dominantOperator.ifBlank { stringResource(R.string.network_unknown_operator) }
                ).joinToString(" • "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun networkDisplayLabel(networkType: String): String = when (networkType) {
    "5G_NSA" -> stringResource(R.string.coverage_net_5g_nsa)
    "5G" -> stringResource(R.string.network_5g)
    "4G" -> stringResource(R.string.network_4g)
    "3G" -> stringResource(R.string.network_3g)
    "WIFI" -> stringResource(R.string.network_wifi)
    else -> stringResource(R.string.network_mobile)
}
