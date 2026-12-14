package com.example.ui.speed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.location.LocationHelper
import com.example.core.network.CloudflareSpeedEngine
import com.example.core.network.MlabNdt7SpeedEngine
import com.example.core.network.NetworkMonitor
import com.example.core.network.SpeedTestException
import com.example.core.network.SpeedTestPhase
import com.example.core.network.SpeedTestProgress
import com.example.core.network.SpeedTestSummary
import com.example.core.network.ThroughputPoint
import com.example.data.local.SpeedTestResultEntity
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.HistoryRepository
import com.example.domain.model.NetworkSnapshot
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
    TIMEOUT,
    GENERIC
}

data class SpeedTestUiState(
    val phase: SpeedTestPhase = SpeedTestPhase.IDLE,
    val activeProvider: SpeedServerProvider = SpeedServerProvider.CLOUDFLARE,
    val gaugeMbps: Double = 0.0,
    val pingMs: Double? = null,
    val jitterMs: Double? = null,
    val downloadMbps: Double? = null,
    val uploadMbps: Double? = null,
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
    private var startedNetworkHandle: Long = -1L

    init {
        viewModelScope.launch {
            networkMonitor.snapshot.collect { snap ->
                val state = _uiState.value
                if (state.isRunning && startedNetworkHandle != -1L) {
                    if (!snap.isConnected || (snap.networkHandle != -1L && snap.networkHandle != startedNetworkHandle)) {
                        cancelForNetworkChange()
                    }
                }
            }
        }
    }

    fun refreshNetwork() {
        networkMonitor.refresh()
    }

    fun onStartClicked() {
        if (_uiState.value.isRunning) return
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
        cloudflareEngine.cancelAll()
        mlabEngine.cancelAll()
        startedNetworkHandle = -1L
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

    private fun cancelForNetworkChange() {
        activeTestJob?.cancel()
        activeTestJob = null
        cloudflareEngine.cancelAll()
        mlabEngine.cancelAll()
        startedNetworkHandle = -1L
        _uiState.update {
            it.copy(
                phase = SpeedTestPhase.ERROR,
                gaugeMbps = 0.0,
                progressFraction = 0f,
                errorType = SpeedErrorType.NETWORK_CHANGED,
                errorMessage = null
            )
        }
    }

    private fun launchSpeedTest(provider: SpeedServerProvider) {
        activeTestJob?.cancel()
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

        _uiState.value = SpeedTestUiState(
            phase = SpeedTestPhase.CONNECTING,
            activeProvider = provider
        )

        activeTestJob = viewModelScope.launch {
            try {
                val summary: SpeedTestSummary = when (provider) {
                    SpeedServerProvider.CLOUDFLARE -> cloudflareEngine.runTest(::handleProgress)
                    SpeedServerProvider.MLAB_NDT7 -> mlabEngine.runTest(::handleProgress)
                }
                startedNetworkHandle = -1L
                saveResultToHistory(summary, networkMonitor.snapshot.value)
            } catch (_: CancellationException) {
                // Handled by cancel caller
            } catch (e: SpeedTestException) {
                startedNetworkHandle = -1L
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
                    // Offer M-Lab NDT7 fallback with explicit IP publication disclosure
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
                startedNetworkHandle = -1L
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
        _uiState.update { prev ->
            val nextPoints = if (progress.latestPoint != null) {
                (prev.chartPoints + progress.latestPoint).takeLast(90)
            } else {
                prev.chartPoints
            }
            prev.copy(
                phase = progress.phase,
                activeProvider = progress.provider,
                gaugeMbps = progress.currentGaugeMbps,
                pingMs = progress.pingMs ?: prev.pingMs,
                jitterMs = progress.jitterMs ?: prev.jitterMs,
                downloadMbps = progress.downloadMbps ?: prev.downloadMbps,
                uploadMbps = progress.uploadMbps ?: prev.uploadMbps,
                progressFraction = progress.progressFraction,
                chartPoints = nextPoints,
                errorType = SpeedErrorType.NONE,
                errorMessage = null
            )
        }
    }

    private suspend fun saveResultToHistory(
        summary: SpeedTestSummary,
        snap: NetworkSnapshot
    ) {
        val prefs = preferences.value
        val coords = if (prefs.saveLocation && locationHelper.hasLocationPermission()) {
            locationHelper.fetchCurrentCoordinatesOrNull()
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
                latitude = coords?.first,
                longitude = coords?.second
            )
        )
    }

    override fun onCleared() {
        super.onCleared()
        cloudflareEngine.cancelAll()
        mlabEngine.cancelAll()
    }
}
