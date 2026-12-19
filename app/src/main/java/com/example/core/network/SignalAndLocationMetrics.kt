package com.example.core.network

import com.example.domain.model.NetworkType
import com.example.domain.model.SignalQuality

/**
 * Pure classification and validation helpers for mobile signal (4G/5G),
 * Wi-Fi RF metrics (RSSI, 2.4/5/6 GHz band & channel), and high-accuracy location filtering.
 */
object SignalAndLocationMetrics {

    const val MAX_LOCATION_AGE_MS = 30_000L
    const val MAX_LOCATION_ACCURACY_METERS = 50f
    const val LOCATION_WAIT_TIMEOUT_MS = 10_000L
    const val SIGNAL_UPDATE_MIN_INTERVAL_MS = 1_000L

    /**
     * Mobile signal quality strictly from RSRP (4G RSRP or 5G SS-RSRP):
     * - above -80 dBm: Excellent
     * - -80 to -90 dBm: Good
     * - -90 to -100 dBm: Fair
     * - below -100 dBm: Poor
     * Never invents a rating if RSRP is unavailable.
     */
    fun classifyMobileSignalQuality(rsrpDbm: Int?): SignalQuality {
        if (rsrpDbm == null) return SignalQuality.UNAVAILABLE
        return when {
            rsrpDbm > -80 -> SignalQuality.EXCELLENT
            rsrpDbm >= -90 -> SignalQuality.GOOD
            rsrpDbm >= -100 -> SignalQuality.FAIR
            else -> SignalQuality.POOR
        }
    }

    /**
     * Wi-Fi signal quality strictly from RSSI in dBm:
     * - above -50 dBm: Excellent
     * - -50 to -60 dBm: Good
     * - -60 to -70 dBm: Fair
     * - below -70 dBm: Poor
     */
    fun classifyWifiSignalQuality(rssiDbm: Int?): SignalQuality {
        if (rssiDbm == null) return SignalQuality.UNAVAILABLE
        return when {
            rssiDbm > -50 -> SignalQuality.EXCELLENT
            rssiDbm >= -60 -> SignalQuality.GOOD
            rssiDbm >= -70 -> SignalQuality.FAIR
            else -> SignalQuality.POOR
        }
    }

    /**
     * Converts a real Wi-Fi center frequency in MHz to IEEE 802.11 band label ("2.4 GHz", "5 GHz", "6 GHz")
     * and channel number. Returns null if the frequency is not reported or outside standard bands.
     */
    fun wifiFrequencyToBandAndChannel(frequencyMhz: Int?): Pair<String, Int>? {
        if (frequencyMhz == null || frequencyMhz <= 0) return null
        return when {
            frequencyMhz == 2484 -> "2.4 GHz" to 14
            frequencyMhz in 2412..2472 && (frequencyMhz - 2407) % 5 == 0 ->
                "2.4 GHz" to ((frequencyMhz - 2407) / 5)
            frequencyMhz in 2400..2500 ->
                "2.4 GHz" to (((frequencyMhz - 2407) / 5).coerceIn(1, 14))
            frequencyMhz in 5160..5885 ->
                "5 GHz" to ((frequencyMhz - 5000) / 5)
            frequencyMhz == 5935 ->
                "6 GHz" to 2
            frequencyMhz in 5955..7115 ->
                "6 GHz" to ((frequencyMhz - 5950) / 5)
            else -> null
        }
    }

    /**
     * Validates a device-reported location reading against freshness (<= 30s)
     * and accuracy (<= 50m) rules.
     */
    fun isLocationReadingValid(
        ageMillis: Long,
        accuracyMeters: Float?,
        hasAccuracy: Boolean,
        latitude: Double,
        longitude: Double
    ): Boolean {
        if (!latitude.isFinite() || !longitude.isFinite()) return false
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return false
        if (latitude == 0.0 && longitude == 0.0) return false
        if (!hasAccuracy || accuracyMeters == null || !accuracyMeters.isFinite()) return false
        if (accuracyMeters <= 0f || accuracyMeters > MAX_LOCATION_ACCURACY_METERS) return false
        if (ageMillis < -5_000L || ageMillis > MAX_LOCATION_AGE_MS) return false
        return true
    }

    /**
     * Maps raw Android TelephonyDisplayInfo networkType + overrideNetworkType constants
     * (passed as ints so this helper can be unit-tested on the JVM without Android framework stubs).
     */
    fun classifyCellularNetworkType(
        baseNetworkType: Int,
        overrideNetworkType: Int,
        networkTypeNr: Int,
        networkTypeLte: Int,
        overrideNrNsa: Int,
        overrideNrNsaMmwave: Int,
        overrideNrAdvanced: Int,
        is3g: Boolean
    ): NetworkType {
        val isNsaOverride = (overrideNrNsa > 0 && overrideNetworkType == overrideNrNsa) ||
            (overrideNrNsaMmwave > 0 && overrideNetworkType == overrideNrNsaMmwave) ||
            (overrideNrAdvanced > 0 && overrideNetworkType == overrideNrAdvanced && baseNetworkType == networkTypeLte)

        if (isNsaOverride) return NetworkType.FIVE_G_NSA
        if (baseNetworkType == networkTypeNr ||
            (overrideNrAdvanced > 0 && overrideNetworkType == overrideNrAdvanced)
        ) {
            return NetworkType.FIVE_G
        }
        if (baseNetworkType == networkTypeLte) return NetworkType.FOUR_G
        if (is3g) return NetworkType.THREE_G
        return NetworkType.MOBILE
    }
}
