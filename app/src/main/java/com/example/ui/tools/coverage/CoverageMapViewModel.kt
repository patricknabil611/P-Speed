package com.example.ui.tools.coverage

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.coverage.CoverageDateFilter
import com.example.core.coverage.CoverageDisplayMode
import com.example.core.coverage.CoverageGridCell
import com.example.core.coverage.CoverageMapPoint
import com.example.core.coverage.CoverageNetworkFilter
import com.example.core.coverage.CoveragePointSource
import com.example.core.coverage.CoverageRecordingService
import com.example.core.coverage.CoverageRecordingStateHolder
import com.example.core.coverage.CoverageTransferManager
import com.example.core.coverage.RecordingSessionStatus
import com.example.core.coverage.SignalQualityTier
import com.example.core.coverage.aggregateToGridCells
import com.example.core.coverage.normalizeCoverageNetworkType
import com.example.core.location.LocationHelper
import com.example.data.local.CoverageReadingEntity
import com.example.data.local.SpeedTestResultEntity
import com.example.data.repository.CoverageImportSummary
import com.example.data.repository.CoverageRepository
import com.example.data.repository.HistoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

private data class CoverageFilterState(
    val displayMode: CoverageDisplayMode = CoverageDisplayMode.POINTS,
    val networkFilter: CoverageNetworkFilter = CoverageNetworkFilter.ALL,
    val operatorFilter: String? = null,
    val dateFilter: CoverageDateFilter = CoverageDateFilter.ALL,
    val includeSpeedTests: Boolean = true
)

data class CoverageMapUiState(
    val recordingStatus: RecordingSessionStatus = RecordingSessionStatus(),
    val displayMode: CoverageDisplayMode = CoverageDisplayMode.POINTS,
    val networkFilter: CoverageNetworkFilter = CoverageNetworkFilter.ALL,
    val operatorFilter: String? = null,
    val dateFilter: CoverageDateFilter = CoverageDateFilter.ALL,
    val includeSpeedTests: Boolean = true,
    val availableOperators: List<String> = emptyList(),
    val filteredPoints: List<CoverageMapPoint> = emptyList(),
    val gridCells: List<CoverageGridCell> = emptyList(),
    val totalReadingsCount: Int = 0,
    val strongCount: Int = 0,
    val mediumCount: Int = 0,
    val weakCount: Int = 0
)

sealed interface CoverageExportOutcome {
    data class Success(val count: Int) : CoverageExportOutcome
    data object Empty : CoverageExportOutcome
    data object Failed : CoverageExportOutcome
}

sealed interface CoverageImportOutcome {
    data class Success(val summary: CoverageImportSummary) : CoverageImportOutcome
    data object Failed : CoverageImportOutcome
}

class CoverageMapViewModel(
    private val appContext: Context,
    private val coverageRepository: CoverageRepository,
    private val historyRepository: HistoryRepository,
    private val locationHelper: LocationHelper
) : ViewModel() {

    private val filters = MutableStateFlow(CoverageFilterState())

    val uiState: StateFlow<CoverageMapUiState> = combine(
        coverageRepository.allReadings,
        historyRepository.allResults,
        CoverageRecordingStateHolder.status,
        filters
    ) { readings, speedTests, recordingStatus, filterState ->
        val allCombined = buildCombinedPoints(
            readings = readings,
            speedTests = speedTests,
            includeSpeedTests = filterState.includeSpeedTests
        )

        val operators = allCombined
            .map { it.operatorName }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()

        val activeOperator = filterState.operatorFilter?.takeIf { it in operators }
        val cutoffMillis = computeDateCutoffMillis(filterState.dateFilter)

        val filtered = allCombined.filter { point ->
            matchesNetworkFilter(point.networkType, filterState.networkFilter) &&
                (activeOperator == null || point.operatorName.equals(activeOperator, ignoreCase = true)) &&
                (cutoffMillis == null || point.timestampMillis >= cutoffMillis)
        }

        val cells = if (filterState.displayMode == CoverageDisplayMode.GRID) {
            aggregateToGridCells(filtered)
        } else {
            emptyList()
        }

        var strong = 0
        var medium = 0
        var weak = 0
        for (p in filtered) {
            when (p.tier) {
                SignalQualityTier.STRONG -> strong++
                SignalQualityTier.MEDIUM -> medium++
                SignalQualityTier.WEAK -> weak++
            }
        }

        CoverageMapUiState(
            recordingStatus = recordingStatus,
            displayMode = filterState.displayMode,
            networkFilter = filterState.networkFilter,
            operatorFilter = activeOperator,
            dateFilter = filterState.dateFilter,
            includeSpeedTests = filterState.includeSpeedTests,
            availableOperators = operators,
            filteredPoints = filtered,
            gridCells = cells,
            totalReadingsCount = allCombined.size,
            strongCount = strong,
            mediumCount = medium,
            weakCount = weak
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CoverageMapUiState())

    fun setDisplayMode(mode: CoverageDisplayMode) {
        filters.update { it.copy(displayMode = mode) }
    }

    fun setNetworkFilter(filter: CoverageNetworkFilter) {
        filters.update { it.copy(networkFilter = filter) }
    }

    fun setOperatorFilter(operator: String?) {
        filters.update { it.copy(operatorFilter = operator) }
    }

    fun setDateFilter(dateFilter: CoverageDateFilter) {
        filters.update { it.copy(dateFilter = dateFilter) }
    }

    fun setIncludeSpeedTests(include: Boolean) {
        filters.update { it.copy(includeSpeedTests = include) }
    }

    private var pendingLocationJob: Job? = null

    fun hasPreciseLocationPermission(): Boolean = locationHelper.hasPreciseLocationPermission()

    fun hasApproximateOnlyLocationPermission(): Boolean =
        locationHelper.hasApproximateOnlyLocationPermission()

    fun startRecording() {
        CoverageRecordingService.start(appContext)
    }

    fun stopRecording() {
        CoverageRecordingService.stop(appContext)
    }

    fun fetchCurrentLocation(onResult: (Double, Double) -> Unit) {
        pendingLocationJob?.cancel()
        pendingLocationJob = viewModelScope.launch {
            val loc = locationHelper.fetchHighAccuracyLocationOrNull()
            if (loc != null) {
                onResult(loc.latitude, loc.longitude)
            }
        }
    }

    fun cancelPendingLocationFetch() {
        pendingLocationJob?.cancel()
        pendingLocationJob = null
    }

    override fun onCleared() {
        super.onCleared()
        cancelPendingLocationFetch()
    }

    fun exportReadingsToUri(
        uri: Uri,
        onComplete: (CoverageExportOutcome) -> Unit
    ) {
        viewModelScope.launch {
            val currentPoints = uiState.value.filteredPoints
            val payload = withContext(Dispatchers.Default) {
                CoverageTransferManager.buildAnonymizedExport(currentPoints)
            }
            if (payload.exportedCount == 0) {
                onComplete(CoverageExportOutcome.Empty)
                return@launch
            }
            val written = CoverageTransferManager.writeToUri(appContext, uri, payload.json)
            if (written) {
                onComplete(CoverageExportOutcome.Success(payload.exportedCount))
            } else {
                onComplete(CoverageExportOutcome.Failed)
            }
        }
    }

    fun importReadingsFromUri(
        uri: Uri,
        onComplete: (CoverageImportOutcome) -> Unit
    ) {
        viewModelScope.launch {
            val raw = CoverageTransferManager.readFromUri(appContext, uri)
            if (raw.isNullOrBlank()) {
                onComplete(CoverageImportOutcome.Failed)
                return@launch
            }
            val parsed = withContext(Dispatchers.Default) {
                runCatching { CoverageTransferManager.parseImportJson(raw) }.getOrNull()
            }
            if (parsed == null) {
                onComplete(CoverageImportOutcome.Failed)
                return@launch
            }
            val summary = coverageRepository.importReadings(
                readings = parsed.readings,
                ignoredInvalid = parsed.ignoredInvalidCount
            )
            onComplete(CoverageImportOutcome.Success(summary))
        }
    }

    private fun buildCombinedPoints(
        readings: List<CoverageReadingEntity>,
        speedTests: List<SpeedTestResultEntity>,
        includeSpeedTests: Boolean
    ): List<CoverageMapPoint> {
        val result = ArrayList<CoverageMapPoint>(readings.size + speedTests.size)

        for (r in readings) {
            result.add(
                CoverageMapPoint(
                    id = "cov_${r.id}",
                    timestampMillis = r.timestampMillis,
                    latitude = r.latitude,
                    longitude = r.longitude,
                    signalDbm = r.signalDbm,
                    signalLevel = r.signalLevel,
                    networkType = normalizeCoverageNetworkType(r.networkType),
                    operatorName = r.operatorName,
                    source = if (r.isImported) CoveragePointSource.IMPORTED else CoveragePointSource.RECORDED,
                    downloadMbps = r.downloadMbps,
                    uploadMbps = r.uploadMbps,
                    pingMs = r.pingMs,
                    signalQuality = r.signalQuality,
                    signalBand = r.signalBand,
                    locationAccuracyMeters = r.locationAccuracyMeters
                )
            )
        }

        if (includeSpeedTests) {
            for (st in speedTests) {
                val lat = st.latitude ?: continue
                val lon = st.longitude ?: continue
                if (lat == 0.0 && lon == 0.0) continue
                result.add(
                    CoverageMapPoint(
                        id = "spd_${st.id}",
                        timestampMillis = st.timestampMillis,
                        latitude = lat,
                        longitude = lon,
                        signalDbm = st.signalDbm,
                        signalLevel = st.signalLevel,
                        networkType = normalizeCoverageNetworkType(st.networkType),
                        operatorName = st.operatorName,
                        source = CoveragePointSource.SPEED_TEST,
                        downloadMbps = st.downloadMbps,
                        uploadMbps = st.uploadMbps,
                        pingMs = st.pingMs,
                        signalQuality = st.signalQuality,
                        signalBand = st.signalBand,
                        locationAccuracyMeters = st.locationAccuracyMeters
                    )
                )
            }
        }

        return result.sortedByDescending { it.timestampMillis }
    }

    private fun matchesNetworkFilter(
        networkType: String,
        filter: CoverageNetworkFilter
    ): Boolean {
        val norm = normalizeCoverageNetworkType(networkType)
        return when (filter) {
            CoverageNetworkFilter.ALL -> true
            CoverageNetworkFilter.FIVE_G -> norm == "5G" || norm == "5G_NSA"
            CoverageNetworkFilter.FIVE_G_NSA -> norm == "5G_NSA"
            CoverageNetworkFilter.FOUR_G -> norm == "4G"
            CoverageNetworkFilter.THREE_G -> norm == "3G"
            CoverageNetworkFilter.WIFI -> norm == "WIFI"
        }
    }

    private fun computeDateCutoffMillis(filter: CoverageDateFilter): Long? {
        return when (filter) {
            CoverageDateFilter.ALL -> null
            CoverageDateFilter.TODAY -> {
                Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
            }
            CoverageDateFilter.LAST_7_DAYS -> System.currentTimeMillis() - 7L * 24L * 60L * 60L * 1000L
            CoverageDateFilter.LAST_30_DAYS -> System.currentTimeMillis() - 30L * 24L * 60L * 60L * 1000L
        }
    }
}
