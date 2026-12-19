package com.example.domain.model

import com.example.core.network.SignalAndLocationMetrics

enum class NetworkType(val storageKey: String) {
    WIFI("WIFI"),
    FIVE_G("5G"),
    FIVE_G_NSA("5G_NSA"),
    FOUR_G("4G"),
    THREE_G("3G"),
    MOBILE("MOBILE"),
    ETHERNET("ETHERNET"),
    OFFLINE("OFFLINE");

    val isCellular: Boolean
        get() = this == FIVE_G || this == FIVE_G_NSA || this == FOUR_G || this == THREE_G || this == MOBILE

    companion object {
        fun fromKey(key: String): NetworkType {
            val upper = key.trim().uppercase()
            return when (upper) {
                "5G_NSA", "5G NSA", "NR_NSA" -> FIVE_G_NSA
                "5G", "FIVE_G", "NR" -> FIVE_G
                "4G", "FOUR_G", "LTE" -> FOUR_G
                "3G", "THREE_G" -> THREE_G
                "WIFI", "WI-FI" -> WIFI
                "ETHERNET" -> ETHERNET
                "OFFLINE" -> OFFLINE
                else -> MOBILE
            }
        }
    }
}

enum class SignalQuality(val storageKey: String) {
    EXCELLENT("EXCELLENT"),
    GOOD("GOOD"),
    FAIR("FAIR"),
    POOR("POOR"),
    UNAVAILABLE("UNAVAILABLE");

    companion object {
        fun fromKey(key: String): SignalQuality =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: UNAVAILABLE
    }
}

data class NetworkSnapshot(
    val type: NetworkType = NetworkType.OFFLINE,
    val operatorOrSsid: String = "",
    val needsLocationForSsid: Boolean = false,
    val needsLocationEnabledForSsid: Boolean = false,
    val wifiNameHidden: Boolean = false,
    val needsPhoneStateForMobileDetail: Boolean = false,
    val signalDbm: Int? = null,
    val signalLevel: Int = -1, // 0..4 when available, -1 otherwise
    // Real 4G LTE metrics (null when not reported by the phone)
    val lteRsrpDbm: Int? = null,
    val lteRsrqDb: Int? = null,
    val lteSinrDb: Int? = null,
    // Real 5G NR metrics (null when not reported by the phone)
    val nrSsRsrpDbm: Int? = null,
    val nrSsSinrDb: Int? = null,
    // Real band/channel (cellular e.g. "B3 • EARFCN 1300" or "n78", Wi-Fi e.g. "5 GHz • Ch 36")
    val bandOrChannel: String? = null,
    // Real Wi-Fi RF details
    val wifiFrequencyMhz: Int? = null,
    val wifiBand: String? = null,
    val wifiChannel: Int? = null,
    val wifiLinkSpeedMbps: Int? = null,
    // Active default data SIM subscription ID (-1 when unavailable or non-cellular)
    val activeDataSubId: Int = -1,
    val isConnected: Boolean = false,
    val networkHandle: Long = -1L
) {
    val signalQuality: SignalQuality
        get() = when {
            type == NetworkType.WIFI -> SignalAndLocationMetrics.classifyWifiSignalQuality(signalDbm)
            type.isCellular -> {
                val primaryRsrp = when (type) {
                    NetworkType.FIVE_G, NetworkType.FIVE_G_NSA -> nrSsRsrpDbm ?: lteRsrpDbm ?: signalDbm
                    NetworkType.FOUR_G -> lteRsrpDbm ?: signalDbm
                    else -> signalDbm
                }
                SignalAndLocationMetrics.classifyMobileSignalQuality(primaryRsrp)
            }
            else -> SignalQuality.UNAVAILABLE
        }
}

enum class SpeedServerProvider(val storageKey: String) {
    CLOUDFLARE("CLOUDFLARE"),
    MLAB_NDT7("MLAB_NDT7");

    companion object {
        fun fromKey(key: String): SpeedServerProvider =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: CLOUDFLARE
    }
}

enum class PlatformCategory(val storageKey: String) {
    APP("APP"),
    GAME("GAME");

    companion object {
        fun fromKey(key: String): PlatformCategory =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: APP
    }
}

enum class LatencyQuality {
    IDLE,
    GOOD,
    FAIR,
    POOR,
    UNREACHABLE;

    companion object {
        fun fromLatencyMs(ms: Double?): LatencyQuality = when {
            ms == null -> UNREACHABLE
            ms < 120.0 -> GOOD
            ms <= 280.0 -> FAIR
            else -> POOR
        }
    }
}
