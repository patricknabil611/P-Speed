package com.example.ui.tools.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.lan.DiscoveredLanDevice
import com.example.core.lan.LanDeviceType
import com.example.core.lan.LanScannerEngine
import com.example.core.lan.SubnetInfo
import com.example.core.network.NetworkMonitor
import com.example.data.local.KnownLanDeviceEntity
import com.example.data.repository.KnownLanDeviceRepository
import com.example.domain.model.NetworkSnapshot
import com.example.domain.model.NetworkType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LanScanPhase {
    IDLE,
    SCANNING,
    COMPLETED,
    CANCELLED,
    ERROR
}

data class LanDeviceUiItem(
    val ipAddress: String,
    val detectedName: String?,
    val customName: String?,
    val deviceType: LanDeviceType,
    val responseTimeMs: Long?,
    val isThisPhone: Boolean,
    val isRouter: Boolean,
    val isKnown: Boolean
) {
    val displayName: String?
        get() = customName?.takeIf { it.isNotBlank() } ?: detectedName?.takeIf { it.isNotBlank() }
}

data class ConnectedDevicesUiState(
    val network: NetworkSnapshot = NetworkSnapshot(),
    val subnet: SubnetInfo? = null,
    val phase: LanScanPhase = LanScanPhase.IDLE,
    val scannedHosts: Int = 0,
    val totalHosts: Int = 0,
    val isListeningDiscovery: Boolean = false,
    val devices: List<LanDeviceUiItem> = emptyList(),
    val permissionDenied: Boolean = false
) {
    val isWifiConnected: Boolean
        get() = network.isConnected && network.type == NetworkType.WIFI

    val isScanning: Boolean
        get() = phase == LanScanPhase.SCANNING

    val progressFraction: Float
        get() = if (totalHosts <= 0) 0f else (scannedHosts.toFloat() / totalHosts.toFloat()).coerceIn(0f, 1f)

    val unknownCount: Int
        get() = devices.count { !it.isKnown }
}

private data class RawScanState(
    val subnet: SubnetInfo? = null,
    val phase: LanScanPhase = LanScanPhase.IDLE,
    val scannedHosts: Int = 0,
    val totalHosts: Int = 0,
    val isListeningDiscovery: Boolean = false,
    val discovered: List<DiscoveredLanDevice> = emptyList(),
    val permissionDenied: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectedDevicesViewModel(
    private val networkMonitor: NetworkMonitor,
    private val scannerEngine: LanScannerEngine,
    private val knownDeviceRepository: KnownLanDeviceRepository
) : ViewModel() {

    private val rawState = MutableStateFlow(RawScanState())
    private val activeSubnetKey = MutableStateFlow<String?>(null)
    private var scanJob: Job? = null

    private val savedDevicesFlow: StateFlow<List<KnownLanDeviceEntity>> =
        activeSubnetKey
            .flatMapLatest { key ->
                if (key.isNullOrBlank()) flowOf(emptyList())
                else knownDeviceRepository.observeBySubnet(key)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val uiState: StateFlow<ConnectedDevicesUiState> = combine(
        networkMonitor.snapshot,
        rawState,
        savedDevicesFlow
    ) { snapshot, raw, savedEntities ->
        val savedByIp = savedEntities.associateBy { it.ipAddress }
        val merged = raw.discovered.map { device ->
            val saved = savedByIp[device.ipAddress]
            val defaultKnown = device.isThisPhone || device.isRouter
            LanDeviceUiItem(
                ipAddress = device.ipAddress,
                detectedName = device.detectedName,
                customName = saved?.customName?.takeIf { it.isNotBlank() },
                deviceType = device.deviceType,
                responseTimeMs = device.responseTimeMs,
                isThisPhone = device.isThisPhone,
                isRouter = device.isRouter,
                isKnown = saved?.isKnown ?: defaultKnown
            )
        }.sortedWith(
            compareByDescending<LanDeviceUiItem> { it.isRouter }
                .thenByDescending { it.isThisPhone }
                .thenBy { it.isKnown } // Highlighted unknown devices appear before known ones
                .thenBy { LanScannerEngine.ipv4ToUnsignedLong(it.ipAddress) }
        )

        ConnectedDevicesUiState(
            network = snapshot,
            subnet = raw.subnet,
            phase = raw.phase,
            scannedHosts = raw.scannedHosts,
            totalHosts = raw.totalHosts,
            isListeningDiscovery = raw.isListeningDiscovery,
            devices = merged,
            permissionDenied = raw.permissionDenied
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConnectedDevicesUiState())

    init {
        viewModelScope.launch {
            networkMonitor.snapshot.collect { snapshot ->
                if (snapshot.isConnected && snapshot.type == NetworkType.WIFI) {
                    val info = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        scannerEngine.readActiveWifiSubnet()
                    }
                    if (info != null) {
                        val previousKey = activeSubnetKey.value
                        activeSubnetKey.value = info.subnetKey
                        rawState.update { state ->
                            if (previousKey != null && previousKey != info.subnetKey) {
                                // Switched to a different Wi-Fi subnet: cancel any ongoing scan & clear stale list
                                scanJob?.cancel()
                                state.copy(
                                    subnet = info,
                                    phase = LanScanPhase.IDLE,
                                    scannedHosts = 0,
                                    totalHosts = info.hostIps.size,
                                    isListeningDiscovery = false,
                                    discovered = emptyList()
                                )
                            } else {
                                state.copy(subnet = info)
                            }
                        }
                    }
                } else {
                    // Left Wi-Fi: cancel active scan cleanly
                    if (scanJob?.isActive == true) {
                        scanJob?.cancel()
                    }
                    rawState.update {
                        it.copy(
                            subnet = null,
                            phase = LanScanPhase.IDLE,
                            scannedHosts = 0,
                            totalHosts = 0,
                            isListeningDiscovery = false,
                            discovered = emptyList()
                        )
                    }
                }
            }
        }
    }

    fun onPermissionResult(granted: Boolean) {
        rawState.update { it.copy(permissionDenied = !granted) }
        if (granted) {
            startScan()
        }
    }

    fun startScan() {
        networkMonitor.refresh()
        val snapshot = networkMonitor.snapshot.value
        if (!snapshot.isConnected || snapshot.type != NetworkType.WIFI) {
            return
        }

        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            val subnet = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                scannerEngine.readActiveWifiSubnet()
            }
            if (subnet == null) {
                rawState.update {
                    it.copy(
                        phase = LanScanPhase.ERROR,
                        isListeningDiscovery = false
                    )
                }
                return@launch
            }

            activeSubnetKey.value = subnet.subnetKey

            rawState.update {
                it.copy(
                    subnet = subnet,
                    phase = LanScanPhase.SCANNING,
                    scannedHosts = 0,
                    totalHosts = subnet.hostIps.size,
                    isListeningDiscovery = true,
                    discovered = emptyList(),
                    permissionDenied = false
                )
            }

            try {
                scannerEngine.scanSubnet(subnet).collect { update ->
                    rawState.update { current ->
                        current.copy(
                            subnet = update.subnet,
                            scannedHosts = update.scannedHosts,
                            totalHosts = update.totalHosts,
                            isListeningDiscovery = update.isListeningDiscovery,
                            discovered = update.devices,
                            phase = if (update.isCompleted) LanScanPhase.COMPLETED else LanScanPhase.SCANNING
                        )
                    }
                }
            } catch (_: CancellationException) {
                rawState.update { current ->
                    if (current.phase == LanScanPhase.SCANNING) {
                        current.copy(
                            phase = LanScanPhase.CANCELLED,
                            isListeningDiscovery = false
                        )
                    } else {
                        current
                    }
                }
            } catch (_: Exception) {
                rawState.update {
                    it.copy(
                        phase = LanScanPhase.ERROR,
                        isListeningDiscovery = false
                    )
                }
            }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
        rawState.update {
            if (it.phase == LanScanPhase.SCANNING) {
                it.copy(
                    phase = LanScanPhase.CANCELLED,
                    isListeningDiscovery = false
                )
            } else {
                it
            }
        }
    }

    fun updateDeviceMetadata(
        ipAddress: String,
        customName: String,
        isKnown: Boolean
    ) {
        val subnetKey = activeSubnetKey.value ?: rawState.value.subnet?.subnetKey ?: return
        viewModelScope.launch {
            knownDeviceRepository.saveDeviceMetadata(
                subnetKey = subnetKey,
                ipAddress = ipAddress,
                customName = customName,
                isKnown = isKnown
            )
        }
    }

    override fun onCleared() {
        scanJob?.cancel()
        super.onCleared()
    }
}
