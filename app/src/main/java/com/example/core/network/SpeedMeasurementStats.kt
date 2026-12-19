package com.example.core.network

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Pure statistical helpers for speed test accuracy:
 * - 200 ms steady-state trimmed averaging (ignoring first 2s slow-start and lowest 10% of steady samples)
 * - 20-sample reused-connection ping/jitter/packet-loss analysis (ignoring the first probe)
 * - Low-confidence variance / drop detection (>30% drop duration)
 * - Anomaly detection for automatic one-time retry on M-Lab NDT7
 */
data class PingStatsResult(
    val medianPingMs: Double,
    val jitterMs: Double,
    val packetLossPercent: Double,
    val successfulCount: Int,
    val evaluatedCount: Int
)

object SpeedMeasurementStats {

    const val PHASE_DURATION_MS = 12_000L
    const val SLOW_START_IGNORE_MS = 2_000L
    const val SAMPLE_INTERVAL_MS = 200L
    const val PING_TOTAL_PROBES = 20
    const val LOWEST_TRIM_FRACTION = 0.10
    const val LOW_CONFIDENCE_DROP_THRESHOLD = 0.30
    const val DROP_RATIO_TO_REFERENCE = 0.50

    /**
     * Computes the final throughput (Mbps) from steady-state 200 ms samples
     * by ignoring the lowest 10% of samples and averaging the rest.
     */
    fun computeTrimmedSteadyAverageMbps(steadySamples: List<Double>): Double {
        val valid = steadySamples.filter { it.isFinite() && it >= 0.0 }
        if (valid.isEmpty()) return 0.0
        val sorted = valid.sorted()
        val dropCount = floor(sorted.size * LOWEST_TRIM_FRACTION).toInt()
            .coerceIn(0, (sorted.size - 1).coerceAtLeast(0))
        val kept = sorted.drop(dropCount)
        if (kept.isEmpty()) return 0.0
        return kept.sum() / kept.size.toDouble()
    }

    /**
     * Computes EWMA smoothed throughput for the live gauge display only.
     * The final saved result is always computed from unsmoothed steady samples.
     */
    fun smoothLiveMbps(previousSmoothed: Double, instantMbps: Double): Double {
        if (!instantMbps.isFinite() || instantMbps < 0.0) return previousSmoothed
        if (previousSmoothed <= 0.0) return instantMbps
        return previousSmoothed * 0.45 + instantMbps * 0.55
    }

    /**
     * Evaluates a sequence of RTT probe attempts (null indicates a failed/timed-out probe).
     * Ignores the first sample (index 0) to discard TCP/TLS connection warm-up.
     * Reports median RTT, mean consecutive absolute variation (jitter), and packet loss %.
     */
    fun computePingStats(attempts: List<Double?>): PingStatsResult? {
        if (attempts.isEmpty()) return null
        val evaluated = if (attempts.size > 1) attempts.drop(1) else attempts
        val valid = evaluated.mapNotNull { rtt ->
            if (rtt != null && rtt.isFinite() && rtt > 0.0) rtt else null
        }
        if (valid.isEmpty()) return null

        val failedCount = evaluated.size - valid.size
        val packetLossPercent = (failedCount.toDouble() / evaluated.size.toDouble()) * 100.0
        val medianPing = computeMedian(valid)
        val jitter = computeJitter(valid)

        return PingStatsResult(
            medianPingMs = medianPing,
            jitterMs = jitter,
            packetLossPercent = packetLossPercent.coerceIn(0.0, 100.0),
            successfulCount = valid.size,
            evaluatedCount = evaluated.size
        )
    }

    fun computeMedian(values: List<Double>): Double {
        val sorted = values.filter { it.isFinite() }.sorted()
        if (sorted.isEmpty()) return 0.0
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        }
    }

    fun computeJitter(samples: List<Double>): Double {
        if (samples.size < 2) return 0.0
        var sumDiff = 0.0
        for (i in 1 until samples.size) {
            sumDiff += abs(samples[i] - samples[i - 1])
        }
        return sumDiff / (samples.size - 1).toDouble()
    }

    /**
     * Flags low confidence when steady-state throughput varies heavily, such as
     * when speed drops below 50% of the steady reference for more than 30% of samples
     * or when overall sample variance is unusually high.
     */
    fun detectLowConfidence(steadySamples: List<Double>): Boolean {
        val valid = steadySamples.filter { it.isFinite() && it >= 0.0 }
        if (valid.size < 5) return true

        val sorted = valid.sorted()
        val p75Index = ((sorted.size - 1) * 0.75).toInt().coerceIn(0, sorted.lastIndex)
        val reference = sorted[p75Index]
        if (reference <= 0.0) return true

        val dropThreshold = reference * DROP_RATIO_TO_REFERENCE
        val droppedSamples = valid.count { it < dropThreshold }
        val dropFraction = droppedSamples.toDouble() / valid.size.toDouble()
        if (dropFraction > LOW_CONFIDENCE_DROP_THRESHOLD) {
            return true
        }

        val mean = valid.sum() / valid.size.toDouble()
        if (mean <= 0.0) return true
        val variance = valid.sumOf { val d = it - mean; d * d } / valid.size.toDouble()
        val stdDev = sqrt(variance)
        val cv = stdDev / mean
        return cv > 0.55
    }

    /**
     * Detects unusual first-server results that warrant a single automatic retry
     * against M-Lab NDT7.
     */
    fun isAnomalousResult(summary: SpeedTestSummary): Boolean {
        if (!summary.downloadMbps.isFinite() || !summary.uploadMbps.isFinite() ||
            !summary.pingMs.isFinite() || !summary.jitterMs.isFinite()
        ) {
            return true
        }
        if (summary.downloadMbps <= 0.05 || summary.uploadMbps <= 0.05) {
            return true
        }
        if (summary.downloadMbps > 10_000.0 || summary.uploadMbps > 10_000.0) {
            return true
        }
        if (summary.packetLossPercent >= 50.0) {
            return true
        }
        // Extreme broken asymmetry where one direction is fast and the other nearly stalled
        if (summary.downloadMbps >= 50.0 && summary.uploadMbps < 0.15) {
            return true
        }
        if (summary.uploadMbps >= 50.0 && summary.downloadMbps < 0.15) {
            return true
        }
        return false
    }
}
