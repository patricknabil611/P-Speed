package com.example

import com.example.core.network.SignalAndLocationMetrics
import com.example.domain.model.NetworkType
import com.example.domain.model.SignalQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalAndLocationMetricsTest {

    @Test
    fun mobileSignalQuality_followsRsrpThresholds() {
        assertEquals(SignalQuality.EXCELLENT, SignalAndLocationMetrics.classifyMobileSignalQuality(-79))
        assertEquals(SignalQuality.EXCELLENT, SignalAndLocationMetrics.classifyMobileSignalQuality(-65))
        assertEquals(SignalQuality.GOOD, SignalAndLocationMetrics.classifyMobileSignalQuality(-80))
        assertEquals(SignalQuality.GOOD, SignalAndLocationMetrics.classifyMobileSignalQuality(-85))
        assertEquals(SignalQuality.GOOD, SignalAndLocationMetrics.classifyMobileSignalQuality(-90))
        assertEquals(SignalQuality.FAIR, SignalAndLocationMetrics.classifyMobileSignalQuality(-91))
        assertEquals(SignalQuality.FAIR, SignalAndLocationMetrics.classifyMobileSignalQuality(-100))
        assertEquals(SignalQuality.POOR, SignalAndLocationMetrics.classifyMobileSignalQuality(-101))
        assertEquals(SignalQuality.POOR, SignalAndLocationMetrics.classifyMobileSignalQuality(-120))
        assertEquals(SignalQuality.UNAVAILABLE, SignalAndLocationMetrics.classifyMobileSignalQuality(null))
    }

    @Test
    fun wifiSignalQuality_followsRssiThresholds() {
        assertEquals(SignalQuality.EXCELLENT, SignalAndLocationMetrics.classifyWifiSignalQuality(-49))
        assertEquals(SignalQuality.EXCELLENT, SignalAndLocationMetrics.classifyWifiSignalQuality(-35))
        assertEquals(SignalQuality.GOOD, SignalAndLocationMetrics.classifyWifiSignalQuality(-50))
        assertEquals(SignalQuality.GOOD, SignalAndLocationMetrics.classifyWifiSignalQuality(-60))
        assertEquals(SignalQuality.FAIR, SignalAndLocationMetrics.classifyWifiSignalQuality(-61))
        assertEquals(SignalQuality.FAIR, SignalAndLocationMetrics.classifyWifiSignalQuality(-70))
        assertEquals(SignalQuality.POOR, SignalAndLocationMetrics.classifyWifiSignalQuality(-71))
        assertEquals(SignalQuality.POOR, SignalAndLocationMetrics.classifyWifiSignalQuality(-88))
        assertEquals(SignalQuality.UNAVAILABLE, SignalAndLocationMetrics.classifyWifiSignalQuality(null))
    }

    @Test
    fun wifiFrequencyToBandAndChannel_maps24_5_6GHzAccurately() {
        assertEquals("2.4 GHz" to 1, SignalAndLocationMetrics.wifiFrequencyToBandAndChannel(2412))
        assertEquals("2.4 GHz" to 6, SignalAndLocationMetrics.wifiFrequencyToBandAndChannel(2437))
        assertEquals("2.4 GHz" to 14, SignalAndLocationMetrics.wifiFrequencyToBandAndChannel(2484))
        assertEquals("5 GHz" to 36, SignalAndLocationMetrics.wifiFrequencyToBandAndChannel(5180))
        assertEquals("5 GHz" to 149, SignalAndLocationMetrics.wifiFrequencyToBandAndChannel(5745))
        assertEquals("6 GHz" to 2, SignalAndLocationMetrics.wifiFrequencyToBandAndChannel(5935))
        assertEquals("6 GHz" to 5, SignalAndLocationMetrics.wifiFrequencyToBandAndChannel(5975))
        assertEquals("6 GHz" to 37, SignalAndLocationMetrics.wifiFrequencyToBandAndChannel(6135))
        assertNull(SignalAndLocationMetrics.wifiFrequencyToBandAndChannel(null))
        assertNull(SignalAndLocationMetrics.wifiFrequencyToBandAndChannel(-1))
        assertNull(SignalAndLocationMetrics.wifiFrequencyToBandAndChannel(900))
    }

    @Test
    fun locationValidation_enforces30sFreshnessAnd50mAccuracy() {
        assertTrue(
            SignalAndLocationMetrics.isLocationReadingValid(
                ageMillis = 0L,
                accuracyMeters = 12f,
                hasAccuracy = true,
                latitude = 30.0444,
                longitude = 31.2357
            )
        )
        assertTrue(
            SignalAndLocationMetrics.isLocationReadingValid(
                ageMillis = 30_000L,
                accuracyMeters = 50f,
                hasAccuracy = true,
                latitude = 30.0444,
                longitude = 31.2357
            )
        )
        // Older than 30 seconds -> rejected
        assertFalse(
            SignalAndLocationMetrics.isLocationReadingValid(
                ageMillis = 30_001L,
                accuracyMeters = 10f,
                hasAccuracy = true,
                latitude = 30.0444,
                longitude = 31.2357
            )
        )
        // Worse than 50 m -> rejected
        assertFalse(
            SignalAndLocationMetrics.isLocationReadingValid(
                ageMillis = 1_000L,
                accuracyMeters = 50.1f,
                hasAccuracy = true,
                latitude = 30.0444,
                longitude = 31.2357
            )
        )
        // Missing accuracy -> rejected
        assertFalse(
            SignalAndLocationMetrics.isLocationReadingValid(
                ageMillis = 1_000L,
                accuracyMeters = 10f,
                hasAccuracy = false,
                latitude = 30.0444,
                longitude = 31.2357
            )
        )
        // Null island (0,0) -> rejected
        assertFalse(
            SignalAndLocationMetrics.isLocationReadingValid(
                ageMillis = 1_000L,
                accuracyMeters = 10f,
                hasAccuracy = true,
                latitude = 0.0,
                longitude = 0.0
            )
        )
    }

    @Test
    fun cellularClassification_detects5gStandaloneAnd5gNsa() {
        val nr = 20
        val lte = 13
        val overrideNsa = 3
        val overrideNsaMmwave = 4
        val overrideNrAdv = 5

        // Standalone 5G NR
        assertEquals(
            NetworkType.FIVE_G,
            SignalAndLocationMetrics.classifyCellularNetworkType(
                baseNetworkType = nr,
                overrideNetworkType = 0,
                networkTypeNr = nr,
                networkTypeLte = lte,
                overrideNrNsa = overrideNsa,
                overrideNrNsaMmwave = overrideNsaMmwave,
                overrideNrAdvanced = overrideNrAdv,
                is3g = false
            )
        )
        // 5G NSA (LTE anchor + NR NSA override)
        assertEquals(
            NetworkType.FIVE_G_NSA,
            SignalAndLocationMetrics.classifyCellularNetworkType(
                baseNetworkType = lte,
                overrideNetworkType = overrideNsa,
                networkTypeNr = nr,
                networkTypeLte = lte,
                overrideNrNsa = overrideNsa,
                overrideNrNsaMmwave = overrideNsaMmwave,
                overrideNrAdvanced = overrideNrAdv,
                is3g = false
            )
        )
        // 5G NSA mmWave override
        assertEquals(
            NetworkType.FIVE_G_NSA,
            SignalAndLocationMetrics.classifyCellularNetworkType(
                baseNetworkType = lte,
                overrideNetworkType = overrideNsaMmwave,
                networkTypeNr = nr,
                networkTypeLte = lte,
                overrideNrNsa = overrideNsa,
                overrideNrNsaMmwave = overrideNsaMmwave,
                overrideNrAdvanced = overrideNrAdv,
                is3g = false
            )
        )
        // Pure 4G LTE
        assertEquals(
            NetworkType.FOUR_G,
            SignalAndLocationMetrics.classifyCellularNetworkType(
                baseNetworkType = lte,
                overrideNetworkType = 0,
                networkTypeNr = nr,
                networkTypeLte = lte,
                overrideNrNsa = overrideNsa,
                overrideNrNsaMmwave = overrideNsaMmwave,
                overrideNrAdvanced = overrideNrAdv,
                is3g = false
            )
        )
        // 3G
        assertEquals(
            NetworkType.THREE_G,
            SignalAndLocationMetrics.classifyCellularNetworkType(
                baseNetworkType = 8,
                overrideNetworkType = 0,
                networkTypeNr = nr,
                networkTypeLte = lte,
                overrideNrNsa = overrideNsa,
                overrideNrNsaMmwave = overrideNsaMmwave,
                overrideNrAdvanced = overrideNrAdv,
                is3g = true
            )
        )
    }
}
