package com.example.ui.latency

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.network.LatencyEngine
import com.example.core.network.NetworkMonitor
import com.example.data.local.LatencyPlatformEntity
import com.example.data.repository.LatencyPlatformRepository
import com.example.domain.model.LatencyQuality
import com.example.domain.model.PlatformCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class OverallLatencyStatus {
    IDLE,
    ALL_HEALTHY,
    PARTIAL_UNREACHABLE,
    ALL_DOWN
}

data class PlatformMeasurement(
    val isTesting: Boolean = false,
    val hasTested: Boolean = false,
    val averageMs: Double? = null,
    val successfulSamples: Int = 0,
    val totalSamples: Int = LatencyEngine.DEFAULT_SAMPLES,
    val quality: LatencyQuality = LatencyQuality.IDLE
)

data class LatencyPlatformUiItem(
    val entity: LatencyPlatformEntity,
    val category: PlatformCategory,
    val measurement: PlatformMeasurement
)

data class LatencyUiState(
    val apps: List<LatencyPlatformUiItem> = emptyList(),
    val games: List<LatencyPlatformUiItem> = emptyList(),
    val isTestingAll: Boolean = false,
    val overallStatus: OverallLatencyStatus = OverallLatencyStatus.IDLE,
    val testedCount: Int = 0,
    val isLoadingPlatforms: Boolean = true
)

class LatencyViewModel(
    private val platformRepository: LatencyPlatformRepository,
    private val latencyEngine: LatencyEngine,
    private val networkMonitor: NetworkMonitor
) : ViewModel() {

    private val measurements = MutableStateFlow<Map<Long, PlatformMeasurement>>(emptyMap())
    private val isTestingAll = MutableStateFlow(false)
    private val hasLoadedOnce = MutableStateFlow(false)

    private var batchJob: Job? = null
    private val singleJobs = mutableMapOf<Long, Job>()

    val uiState: StateFlow<LatencyUiState> = combine(
        platformRepository.allPlatforms,
        measurements,
        isTestingAll,
        hasLoadedOnce
    ) { platforms, measMap, testingAll, loaded ->
        val items = platforms.map { entity ->
            LatencyPlatformUiItem(
                entity = entity,
                category = PlatformCategory.fromKey(entity.category),
                measurement = measMap[entity.id] ?: PlatformMeasurement()
            )
        }
        val testedItems = items.filter { it.measurement.hasTested && !it.measurement.isTesting }
        val overall = when {
            testedItems.isEmpty() -> OverallLatencyStatus.IDLE
            testedItems.all { it.measurement.quality == LatencyQuality.UNREACHABLE } ->
                OverallLatencyStatus.ALL_DOWN
            testedItems.any { it.measurement.quality == LatencyQuality.UNREACHABLE } ->
                OverallLatencyStatus.PARTIAL_UNREACHABLE
            else -> OverallLatencyStatus.ALL_HEALTHY
        }

        LatencyUiState(
            apps = items.filter { it.category == PlatformCategory.APP },
            games = items.filter { it.category == PlatformCategory.GAME },
            isTestingAll = testingAll,
            overallStatus = overall,
            testedCount = testedItems.size,
            isLoadingPlatforms = !loaded && items.isEmpty()
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LatencyUiState()
    )

    init {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { platformRepository.ensureSeeded() }
            hasLoadedOnce.value = true
        }
    }

    fun testAll() {
        batchJob?.cancel()
        val currentPlatforms = uiState.value.apps + uiState.value.games
        if (currentPlatforms.isEmpty()) return

        batchJob = viewModelScope.launch {
            isTestingAll.value = true
            try {
                // Mark all platforms as testing
                measurements.update { current ->
                    current.toMutableMap().apply {
                        currentPlatforms.forEach { item ->
                            put(item.entity.id, PlatformMeasurement(isTesting = true))
                        }
                    }
                }

                if (!networkMonitor.snapshot.value.isConnected) {
                    measurements.update { current ->
                        current.toMutableMap().apply {
                            currentPlatforms.forEach { item ->
                                put(
                                    item.entity.id,
                                    PlatformMeasurement(
                                        isTesting = false,
                                        hasTested = true,
                                        averageMs = null,
                                        successfulSamples = 0,
                                        totalSamples = LatencyEngine.DEFAULT_SAMPLES,
                                        quality = LatencyQuality.UNREACHABLE
                                    )
                                )
                            }
                        }
                    }
                    return@launch
                }

                val semaphore = Semaphore(4)
                currentPlatforms.map { item ->
                    async {
                        semaphore.withPermit {
                            val result = latencyEngine.measurePlatform(item.entity.url)
                            measurements.update { current ->
                                current.toMutableMap().apply {
                                    put(
                                        item.entity.id,
                                        PlatformMeasurement(
                                            isTesting = false,
                                            hasTested = true,
                                            averageMs = result.averageMs,
                                            successfulSamples = result.successfulSamples,
                                            totalSamples = result.totalSamples,
                                            quality = LatencyQuality.fromLatencyMs(result.averageMs)
                                        )
                                    )
                                }
                            }
                        }
                    }
                }.awaitAll()
            } catch (_: CancellationException) {
                measurements.update { current ->
                    current.mapValues { (_, m) ->
                        if (m.isTesting) m.copy(isTesting = false) else m
                    }
                }
            } finally {
                isTestingAll.value = false
            }
        }
    }

    fun stopAll() {
        batchJob?.cancel()
        batchJob = null
        singleJobs.values.forEach { it.cancel() }
        singleJobs.clear()
        isTestingAll.value = false
        measurements.update { current ->
            current.mapValues { (_, m) ->
                if (m.isTesting) m.copy(isTesting = false) else m
            }
        }
    }

    fun testSingle(platform: LatencyPlatformEntity) {
        singleJobs[platform.id]?.cancel()
        singleJobs[platform.id] = viewModelScope.launch {
            measurements.update { it + (platform.id to PlatformMeasurement(isTesting = true)) }
            try {
                if (!networkMonitor.snapshot.value.isConnected) {
                    measurements.update {
                        it + (
                            platform.id to PlatformMeasurement(
                                isTesting = false,
                                hasTested = true,
                                averageMs = null,
                                successfulSamples = 0,
                                quality = LatencyQuality.UNREACHABLE
                            )
                        )
                    }
                    return@launch
                }
                val res = latencyEngine.measurePlatform(platform.url)
                measurements.update {
                    it + (
                        platform.id to PlatformMeasurement(
                            isTesting = false,
                            hasTested = true,
                            averageMs = res.averageMs,
                            successfulSamples = res.successfulSamples,
                            totalSamples = res.totalSamples,
                            quality = LatencyQuality.fromLatencyMs(res.averageMs)
                        )
                    )
                }
            } catch (_: CancellationException) {
                measurements.update { current ->
                    val prev = current[platform.id] ?: PlatformMeasurement()
                    current + (platform.id to prev.copy(isTesting = false))
                }
            }
        }
    }

    fun addPlatform(name: String, hostOrUrl: String, category: PlatformCategory) {
        viewModelScope.launch {
            platformRepository.addPlatform(name, hostOrUrl, category)
        }
    }

    fun removePlatform(id: Long) {
        singleJobs.remove(id)?.cancel()
        viewModelScope.launch {
            platformRepository.deletePlatform(id)
            measurements.update { it - id }
        }
    }

    fun resetDefaults() {
        stopAll()
        viewModelScope.launch {
            platformRepository.resetDefaults()
            measurements.value = emptyMap()
        }
    }
}
