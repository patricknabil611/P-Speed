package com.example.domain.model

enum class NetworkType(val storageKey: String) {
    WIFI("WIFI"),
    FIVE_G("5G"),
    FOUR_G("4G"),
    THREE_G("3G"),
    MOBILE("MOBILE"),
    ETHERNET("ETHERNET"),
    OFFLINE("OFFLINE");

    val isCellular: Boolean
        get() = this == FIVE_G || this == FOUR_G || this == THREE_G || this == MOBILE

    companion object {
        fun fromKey(key: String): NetworkType =
            entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: MOBILE
    }
}

enum class SignalQuality {
    EXCELLENT,
    GOOD,
    FAIR,
    WEAK,
    UNAVAILABLE
}

data class NetworkSnapshot(
    val type: NetworkType = NetworkType.OFFLINE,
    val operatorOrSsid: String = "",
    val needsLocationForSsid: Boolean = false,
    val needsPhoneStateForMobileDetail: Boolean = false,
    val signalDbm: Int? = null,
    val signalLevel: Int = -1, // 0..4 when available, -1 otherwise
    val isConnected: Boolean = false,
    val networkHandle: Long = -1L
) {
    val signalQuality: SignalQuality
        get() = when {
            signalLevel >= 4 -> SignalQuality.EXCELLENT
            signalLevel == 3 -> SignalQuality.GOOD
            signalLevel == 2 -> SignalQuality.FAIR
            signalLevel in 0..1 -> SignalQuality.WEAK
            signalDbm != null -> when {
                signalDbm >= -60 -> SignalQuality.EXCELLENT
                signalDbm >= -75 -> SignalQuality.GOOD
                signalDbm >= -90 -> SignalQuality.FAIR
                else -> SignalQuality.WEAK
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
