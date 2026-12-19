package com.example

import com.example.core.network.SpeedMeasurementStats
import com.example.core.network.SpeedTestSummary
import com.example.domain.model.SpeedServerProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedAccuracyStatsTest {

    @Test
    fun trimmedSteadyAverage_ignoresLowestTenPercentOfSamples() {
        // 10 steady samples: lowest 10% = 1 sample (5.0) should be dropped
        // Remaining 9 samples are all 100.0 -> exact average must be 100.0
        val samples = listOf(5.0, 100.0, 100.0, 100.0, 100.0, 100.0, 100.0, 100.0, 100.0, 100.0)
        val result = SpeedMeasurementStats.computeTrimmedSteadyAverageMbps(samples)
        assertEquals(100.0, result, 0.001)
    }

    @Test
    fun trimmedSteadyAverage_ignoresLowestFiveOfFifty200msSamples() {
        // 50 steady samples (10 seconds at 200ms): lowest 5 (10%) are 2.0 Mbps, remaining 45 are 80.0 Mbps
        val samples = List(5) { 2.0 } + List(45) { 80.0 }
        val result = SpeedMeasurementStats.computeTrimmedSteadyAverageMbps(samples.shuffled())
        assertEquals(80.0, result, 0.001)
    }

    @Test
    fun pingStats_ignoresFirstSample_computesMedianJitterAndPacketLoss() {
        // 20 attempts total:
        // index 0 is 350.0ms (cold handshake, must be ignored)
        // remaining 19 attempts: 17 valid (alternating 20.0 / 24.0 ms) + 2 failed (null)
        val attempts = mutableListOf<Double?>(350.0)
        for (i in 0 until 17) {
            attempts.add(if (i % 2 == 0) 20.0 else 24.0)
        }
        attempts.add(null)
        attempts.add(null)

        val stats = SpeedMeasurementStats.computePingStats(attempts)
        assertNotNull(stats)
        requireNotNull(stats)
        assertEquals(19, stats.evaluatedCount)
        assertEquals(17, stats.successfulCount)
        assertEquals(20.0, stats.medianPingMs, 0.001)
        assertEquals(4.0, stats.jitterMs, 0.001)
        // 2 / 19 = 10.526%
        assertEquals((2.0 / 19.0) * 100.0, stats.packetLossPercent, 0.01)
    }

    @Test
    fun pingStats_returnsNullWhenAllMeasuredProbesFail() {
        val attempts = listOf<Double?>(45.0, null, null, null)
        assertNull(SpeedMeasurementStats.computePingStats(attempts))
    }

    @Test
    fun lowConfidence_detectsSpeedDropOverThirtyPercentOfSteadyTest() {
        // 50 samples: 30 steady at 100 Mbps, 20 dropped to 30 Mbps (40% dropped > 30%)
        val fluctuating = List(30) { 100.0 } + List(20) { 30.0 }
        assertTrue(SpeedMeasurementStats.detectLowConfidence(fluctuating))

        // 50 samples: 45 steady at 100 Mbps, 5 brief dips to 40 Mbps (10% dropped <= 30%)
        val stable = List(45) { 100.0 } + List(5) { 40.0 }
        assertFalse(SpeedMeasurementStats.detectLowConfidence(stable))
    }

    @Test
    fun anomalyDetection_flagsUnusualFirstServerResults() {
        val normal = SpeedTestSummary(
            provider = SpeedServerProvider.CLOUDFLARE,
            pingMs = 18.0,
            jitterMs = 2.1,
            downloadMbps = 85.0,
            uploadMbps = 32.0,
            packetLossPercent = 0.0
        )
        assertFalse(SpeedMeasurementStats.isAnomalousResult(normal))

        val stalledUpload = normal.copy(uploadMbps = 0.02)
        assertTrue(SpeedMeasurementStats.isAnomalousResult(stalledUpload))

        val severeLoss = normal.copy(packetLossPercent = 60.0)
        assertTrue(SpeedMeasurementStats.isAnomalousResult(severeLoss))

        val brokenAsymmetry = normal.copy(downloadMbps = 120.0, uploadMbps = 0.10)
        assertTrue(SpeedMeasurementStats.isAnomalousResult(brokenAsymmetry))
    }
}
