package com.example.core.lan

import androidx.annotation.StringRes
import com.example.R

enum class LanDeviceType(@StringRes val labelRes: Int) {
    ROUTER(R.string.devices_type_router),
    PHONE(R.string.devices_type_phone),
    COMPUTER(R.string.devices_type_computer),
    TV_MEDIA(R.string.devices_type_tv),
    PRINTER(R.string.devices_type_printer),
    SMART_HOME(R.string.devices_type_smart_home),
    GAME_CONSOLE(R.string.devices_type_console),
    UNKNOWN(R.string.devices_type_unknown)
}

enum class DiscoverySource {
    SELF,
    GATEWAY,
    PING,
    TCP,
    MDNS,
    SSDP
}

data class SubnetInfo(
    val localIp: String,
    val routerIp: String?,
    val prefixLength: Int,
    val displayCidr: String,
    val subnetKey: String,
    val hostIps: List<String>
)

data class DiscoveredLanDevice(
    val ipAddress: String,
    val detectedName: String?,
    val mdnsServices: Set<String> = emptySet(),
    val ssdpInfo: String? = null,
    val openPorts: Set<Int> = emptySet(),
    val responseTimeMs: Long? = null,
    val deviceType: LanDeviceType = LanDeviceType.UNKNOWN,
    val isThisPhone: Boolean = false,
    val isRouter: Boolean = false,
    val sources: Set<DiscoverySource> = emptySet()
)

data class LanScanUpdate(
    val subnet: SubnetInfo,
    val scannedHosts: Int,
    val totalHosts: Int,
    val isListeningDiscovery: Boolean,
    val isCompleted: Boolean,
    val devices: List<DiscoveredLanDevice>
)
