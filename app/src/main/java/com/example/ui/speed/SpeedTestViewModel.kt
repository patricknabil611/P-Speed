package com.example.ui.speed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.location.LocationHelper
import com.example.core.network.CloudflareSpeedEngine
import com.example.core.network.MlabNdt7SpeedEngine
import com.example.core.network.NetworkMonitor
import com.example.core.network.SpeedMeasurementStats
import com.example.core.network.SpeedTestException
import com.example.core.network.SpeedTestPhase
import com.example.core.network.SpeedTestProgress
import com.example.core.network.SpeedTestSummary
import com.example.core.network.ThroughputPoint
import com.example.data.local.SpeedTestResultEntity
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.HistoryRepository
import com.example.domain.model.NetworkSnapshot
import com.example.domain.model.NetworkType
import com.example.domain.model.SpeedServerProvider
import com.example.domain.model.UserPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SpeedErrorType {
    NONE,
    NO_INTERNET,
    NETWORK_CHANGED,
    BACKGROUNDED,
    TIMEOUT,
    GENERIC
}

data class SpeedTestUiState(
    val phase: SpeedTestPhase = SpeedTestPhase.IDLE,
    val activeProvider: SpeedServerProvider = SpeedServerProvider.CLOUDFLARE,
    val gaugeMbps: Double = 0.0,
    val pingMs: Double? = null,
    val jitterMs: Double? = null,
    val packetLossPercent: Double? = null,
    val downloadLoadedPingMs: Double? = null,
    val uploadLoadedPingMs: Double? = null,
    val downloadMbps: Double? = null,
    val uploadMbps: Double? = null,
    val serverLocation: String = "",
    val durationMillis: Long = 0L,
    val connectionCount: Int = 0,
    val isLowConfidence: Boolean = false,
    val networkChanged: Boolean = false,
    val retriedOnMlab: Boolean = false,
    val progressFraction: Float = 0f,
    val chartPoints: List<ThroughputPoint> = emptyList(),
    val showMobileDataDialog: Boolean = false,
    val mlabFallbackReason: String? = null,
    val errorType: SpeedErrorType = SpeedErrorType.NONE,
    val errorMessage: String? = null,
    val isRefreshingNetwork: Boolean = false
) {
    val isRunning: Boolean
        get() = phase == SpeedTestPhase.CONNECTING ||
            phase == SpeedTestPhase.PING ||
            phase == SpeedTestPhase.DOWNLOAD ||
            phase == SpeedTestPhase.UPLOAD
}

class SpeedTestViewModel(
    private val networkMonitor: NetworkMonitor,
    private val cloudflareEngine: CloudflareSpeedEngine,
    private val mlabEngine: MlabNdt7SpeedEngine,
    private val historyRepository: HistoryRepository,
    private val settingsRepository: SettingsRepository,
    private val locationHelper: LocationHelper
) : ViewModel() {

    val networkSnapshot: StateFlow<NetworkSnapshot> = networkMonitor.snapshot
    val preferences: StateFlow<UserPreferences> = settingsRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    private val _uiState = MutableStateFlow(SpeedTestUiState())
    val uiState: StateFlow<SpeedTestUiState> = _uiState.asStateFlow()

    private var activeTestJob: Job? = null
    private var locationSaveJob: Job? = null
    private var startedNetworkHandle: Long = -1L
    private var startedNetworkType: NetworkType? = null
    private var startedDataSubId: Int = -1
    private var testStartedAtMillis: Long = 0L
    @Volatile
    private var isInForeground: Boolean = true

    init {
        viewModelScope.launch {
            networkMonitor.snapshot.collect { snap ->
                val state = _uiState.value
                if (state.isRunning) {
                    val handleChanged = startedNetworkHandle != -1L &&
                        snap.networkHandle != -1L &&
                        snap.networkHandle != startedNetworkHandle
                    val typeChanged = startedNetworkType != null &&
                        snap.type != NetworkType.OFFLINE &&
                        snap.type != startedNetworkType
                    val simChanged = startedDataSubId != -1 &&
                        snap.activeDataSubId != -1 &&
                        snap.activeDataSubId != startedDataSubId

                    if (!snap.isConnected || handleChanged || typeChanged || simChanged) {
                        cancelForNetworkChange(snap)
                    }
                }
            }
        }
    }

    fun onAppForegrounded() {
        isInForeground = true
        networkMonitor.refresh()
    }

    fun onAppBackgrounded() {
        isInForeground = false
        locationSaveJob?.cancel()
        if (_uiState.value.isRunning) {
            cancelForBackground()
        }
    }

    fun refreshNetwork() {
        networkMonitor.refresh()
    }

    fun onStartClicked() {
        if (_uiState.value.isRunning || !isInForeground) return
        networkMonitor.refresh()
        val snap = networkMonitor.snapshot.value
        if (!snap.isConnected) {
            _uiState.update {
                it.copy(
                    phase = SpeedTestPhase.ERROR,
                    errorType = SpeedErrorType.NO_INTERNET,
                    errorMessage = null
                )
            }
            return
        }

        if (snap.type.isCellular) {
            _uiState.update { it.copy(showMobileDataDialog = true) }
        } else {
            launchSpeedTest(SpeedServerProvider.CLOUDFLARE)
        }
    }

    fun onConfirmMobileData() {
        _uiState.update { it.copy(showMobileDataDialog = false) }
        launchSpeedTest(SpeedServerProvider.CLOUDFLARE)
    }

    fun onDismissMobileData() {
        _uiState.update { it.copy(showMobileDataDialog = false) }
    }

    fun onAcceptMlabFallback() {
        _uiState.update { it.copy(mlabFallbackReason = null) }
        launchSpeedTest(SpeedServerProvider.MLAB_NDT7)
    }

    fun onDeclineMlabFallback() {
        _uiState.update {
            it.copy(
                mlabFallbackReason = null,
                phase = SpeedTestPhase.IDLE
            )
        }
    }

    fun onCancelClicked() {
        activeTestJob?.cancel()
        activeTestJob = null
        locationSaveJob?.cancel()
        cloudflareEngine.cancelAll()
        mlabEngine.cancelAll()
        resetStartedNetworkTracking()
        _uiState.update {
            it.copy(
                phase = SpeedTestPhase.CANCELLED,
                gaugeMbps = 0.0,
                progressFraction = 0f,
                errorType = SpeedErrorType.NONE,
                errorMessage = null
            )
        }
    }

    private fun resetStartedNetworkTracking() {
        startedNetworkHandle = -1L
        startedNetworkType = null
        startedDataSubId = -1
    }

    private fun cancelForNetworkChange(latestSnap: NetworkSnapshot) {
        val currentState = _uiState.value
        val elapsedMs = if (testStartedAtMillis > 0L) {
            (System.currentTimeMillis() - testStartedAtMillis).coerceAtLeast(0L)
        } else 0L

        activeTestJob?.cancel()
        activeTestJob = null
        cloudflareEngine.cancelAll()
        mlabEngine.cancelAll()
        resetStartedNetworkTracking()

        _uiState.update {
            it.copy(
                phase = SpeedTestPhase.ERROR,
                gaugeMbps = 0.0,
                progressFraction = 0f,
                networkChanged = true,
                errorType = SpeedErrorType.NETWORK_CHANGED,
                errorMessage = null
            )
        }

        // Save the interrupted result marked as "network changed" if real measurements were already gathered
        val hasAnyRealMetric = currentState.pingMs != null ||
            currentState.downloadMbps != null ||
            currentState.uploadMbps != null
        if (hasAnyRealMetric) {
            val partialSummary = SpeedTestSummary(
                provider = currentState.activeProvider,
                pingMs = currentState.pingMs ?: 0.0,
                jitterMs = currentState.jitterMs ?: 0.0,
                downloadMbps = currentState.downloadMbps ?: 0.0,
                uploadMbps = currentState.uploadMbps ?: 0.0,
                packetLossPercent = currentState.packetLossPercent ?: 0.0,
                downloadLoadedPingMs = currentState.downloadLoadedPingMs,
                uploadLoadedPingMs = currentState.uploadLoadedPingMs,
                serverLocation = currentState.serverLocation,
                durationMillis = elapsedMs,
                connectionCount = currentState.connectionCount,
                isLowConfidence = true
            )
            locationSaveJob?.cancel()
            locationSaveJob = viewModelScope.launch {
                saveResultToHistory(
                    summary = partialSummary,
                    snap = latestSnap,
                    networkChanged = true
                )
            }
        }
    }

    private fun cancelForBackground() {
        activeTestJob?.cancel()
        activeTestJob = null
        cloudflareEngine.cancelAll()
        mlabEngine.cancelAll()
        resetStartedNetworkTracking()
        _uiState.update {
            it.copy(
                phase = SpeedTestPhase.ERROR,
                gaugeMbps = 0.0,
                progressFraction = 0f,
                errorType = SpeedErrorType.BACKGROUNDED,
                errorMessage = null
            )
        }
    }

    private fun launchSpeedTest(provider: SpeedServerProvider) {
        if (!isInForeground) return
        activeTestJob?.cancel()
        locationSaveJob?.cancel()
        val snap = networkMonitor.snapshot.value
        if (!snap.isConnected) {
            _uiState.update {
                it.copy(
                    phase = SpeedTestPhase.ERROR,
                    errorType = SpeedErrorType.NO_INTERNET,
                    errorMessage = null
                )
            }
            return
        }
        startedNetworkHandle = snap.networkHandle
        startedNetworkType = snap.type
        startedDataSubId = snap.activeDataSubId
        testStartedAtMillis = System.currentTimeMillis()

        _uiState.value = SpeedTestUiState(
            phase = SpeedTestPhase.CONNECTING,
            activeProvider = provider
        )

        activeTestJob = viewModelScope.launch {
            try {
                var retried = false
                var summary: SpeedTestSummary = when (provider) {
                    SpeedServerProvider.CLOUDFLARE -> cloudflareEngine.runTest(::handleProgress)
                    SpeedServerProvider.MLAB_NDT7 -> mlabEngine.runTest(::handleProgress)
                }

                // If the first Cloudflare server yields unusual/anomalous results, retry once on M-Lab NDT7
                if (provider == SpeedServerProvider.CLOUDFLARE &&
                    SpeedMeasurementStats.isAnomalousResult(summary) &&
                    isInForeground &&
                    networkMonitor.snapshot.value.isConnected
                ) {
                    retried = true
                    _uiState.update {
                        it.copy(
                            phase = SpeedTestPhase.CONNECTING,
                            activeProvider = SpeedServerProvider.MLAB_NDT7,
                            gaugeMbps = 0.0,
                            pingMs = null,
                            jitterMs = null,
                            packetLossPercent = null,
                            downloadLoadedPingMs = null,
                            uploadLoadedPingMs = null,
                            downloadMbps = null,
                            uploadMbps = null,
                            serverLocation = "",
                            progressFraction = 0.02f,
                            chartPoints = emptyList(),
                            retriedOnMlab = true
                        )
                    }
                    val retrySummary = try {
                        mlabEngine.runTest(::handleProgress)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                        retried = false
                        null
                    }
                    if (retrySummary != null) {
                        summary = retrySummary
                    }
                }

                val endSnap = networkMonitor.snapshot.value
                val changedAtEnd = (startedNetworkType != null && endSnap.type != startedNetworkType) ||
                    (startedDataSubId != -1 && endSnap.activeDataSubId != -1 && endSnap.activeDataSubId != startedDataSubId) ||
                    (startedNetworkHandle != -1L && endSnap.networkHandle != -1L && endSnap.networkHandle != startedNetworkHandle)

                resetStartedNetworkTracking()

                // Commit authoritative real final measurements (never smoothed live gauge numbers)
                _uiState.update { prev ->
                    prev.copy(
                        phase = SpeedTestPhase.DONE,
                        activeProvider = summary.provider,
                        gaugeMbps = summary.downloadMbps,
                        pingMs = summary.pingMs,
                        jitterMs = summary.jitterMs,
                        packetLossPercent = summary.packetLossPercent,
                        downloadLoadedPingMs = summary.downloadLoadedPingMs,
                        uploadLoadedPingMs = summary.uploadLoadedPingMs,
                        downloadMbps = summary.downloadMbps,
                        uploadMbps = summary.uploadMbps,
                        serverLocation = summary.serverLocation,
                        durationMillis = summary.durationMillis,
                        connectionCount = summary.connectionCount,
                        isLowConfidence = summary.isLowConfidence,
                        networkChanged = changedAtEnd,
                        retriedOnMlab = retried,
                        progressFraction = 1f,
                        errorType = SpeedErrorType.NONE,
                        errorMessage = null
                    )
                }

                locationSaveJob = viewModelScope.launch {
                    saveResultToHistory(
                        summary = summary,
                        snap = endSnap,
                        networkChanged = changedAtEnd
                    )
                }
            } catch (_: CancellationException) {
                // Handled by cancel caller
            } catch (e: SpeedTestException) {
                resetStartedNetworkTracking()
                val stillConnected = networkMonitor.snapshot.value.isConnected
                if (!stillConnected) {
                    _uiState.update {
                        it.copy(
                            phase = SpeedTestPhase.ERROR,
                            gaugeMbps = 0.0,
                            errorType = SpeedErrorType.NO_INTERNET,
                            errorMessage = null
                        )
                    }
                } else if (provider == SpeedServerProvider.CLOUDFLARE) {
                    _uiState.update {
                        it.copy(
                            phase = SpeedTestPhase.ERROR,
                            gaugeMbps = 0.0,
                            mlabFallbackReason = e.message ?: "Server unreachable",
                            errorType = if (e.isTimeout) SpeedErrorType.TIMEOUT else SpeedErrorType.GENERIC,
                            errorMessage = e.message
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            phase = SpeedTestPhase.ERROR,
                            gaugeMbps = 0.0,
                            errorType = if (e.isTimeout) SpeedErrorType.TIMEOUT else SpeedErrorType.GENERIC,
                            errorMessage = e.message
                        )
                    }
                }
            } catch (e: Exception) {
                resetStartedNetworkTracking()
                _uiState.update {
                    it.copy(
                        phase = SpeedTestPhase.ERROR,
                        gaugeMbps = 0.0,
                        errorType = SpeedErrorType.GENERIC,
                        errorMessage = e.message
                    )
                }
            }
        }
    }

    private fun handleProgress(progress: SpeedTestProgress) {
        // Authoritative DONE state is committed by launchSpeedTest after any anomaly retry
        if (progress.phase == SpeedTestPhase.DONE) return
        _uiState.update { prev ->
            val nextPoints = if (progress.latestPoint != null) {
                (prev.chartPoints + progress.latestPoint).takeLast(140)
            } else {
                prev.chartPoints
            }
            prev.copy(
                phase = progress.phase,
                activeProvider = progress.provider,
                gaugeMbps = progress.currentGaugeMbps,
                pingMs = progress.pingMs ?: prev.pingMs,
                jitterMs = progress.jitterMs ?: prev.jitterMs,
                packetLossPercent = progress.packetLossPercent ?: prev.packetLossPercent,
                downloadLoadedPingMs = progress.downloadLoadedPingMs ?: prev.downloadLoadedPingMs,
                uploadLoadedPingMs = progress.uploadLoadedPingMs ?: prev.uploadLoadedPingMs,
                downloadMbps = progress.downloadMbps ?: prev.downloadMbps,
                uploadMbps = progress.uploadMbps ?: prev.uploadMbps,
                serverLocation = progress.serverLocation?.takeIf { it.isNotBlank() } ?: prev.serverLocation,
                durationMillis = progress.durationMillis ?: prev.durationMillis,
                connectionCount = progress.connectionCount ?: prev.connectionCount,
                isLowConfidence = progress.isLowConfidence,
                progressFraction = progress.progressFraction,
                chartPoints = nextPoints,
                errorType = SpeedErrorType.NONE,
                errorMessage = null
            )
        }
    }

    private suspend fun saveResultToHistory(
        summary: SpeedTestSummary,
        snap: NetworkSnapshot,
        networkChanged: Boolean
    ) {
        val prefs = preferences.value
        // High-accuracy Fused Location (<= 30s, <= 50m, max 10s wait); History still saves cleanly without location
        val validatedLocation = if (prefs.saveLocation && locationHelper.hasLocationPermission()) {
            locationHelper.fetchHighAccuracyLocationOrNull()
        } else {
            null
        }

        historyRepository.saveResult(
            SpeedTestResultEntity(
                timestampMillis = System.currentTimeMillis(),
                networkType = snap.type.storageKey,
                operatorName = snap.operatorOrSsid,
                signalDbm = snap.signalDbm,
                signalLevel = snap.signalLevel,
                downloadMbps = summary.downloadMbps,
                uploadMbps = summary.uploadMbps,
                pingMs = summary.pingMs,
                jitterMs = summary.jitterMs,
                serverProvider = summary.provider.storageKey,
                latitude = validatedLocation?.latitude,
                longitude = validatedLocation?.longitude,
                serverLocation = summary.serverLocation,
                durationMillis = summary.durationMillis,
                connectionCount = summary.connectionCount,
                downloadLoadedPingMs = summary.downloadLoadedPingMs,
                uploadLoadedPingMs = summary.uploadLoadedPingMs,
                packetLossPercent = summary.packetLossPercent,
                isLowConfidence = summary.isLowConfidence,
                signalQuality = snap.signalQuality.storageKey,
                signalBand = snap.bandOrChannel.orEmpty(),
                locationAccuracyMeters = validatedLocation?.accuracyMeters,
                networkChanged = networkChanged
            )
        )
    }

    override fun onCleared() {
        super.onCleared()
        locationSaveJob?.cancel()
        cloudflareEngine.cancelAll()
        mlabEngine.cancelAll()
    }
}
