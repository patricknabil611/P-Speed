package com.example.core.coverage

import com.example.core.network.SignalAndLocationMetrics
import com.example.domain.model.SignalQuality
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.floor
import kotlin.math.roundToInt

enum class SignalQualityTier {
    STRONG,
    MEDIUM,
    WEAK
}

enum class CoveragePointSource {
    RECORDED,
    IMPORTED,
    SPEED_TEST
}

enum class CoverageDisplayMode {
    POINTS,
    GRID
}

enum class CoverageDateFilter {
    ALL,
    TODAY,
    LAST_7_DAYS,
    LAST_30_DAYS
}

enum class CoverageNetworkFilter {
    ALL,
    FIVE_G,
    FIVE_G_NSA,
    FOUR_G,
    THREE_G,
    WIFI
}

data class CoverageMapPoint(
    val id: String,
    val timestampMillis: Long,
    val latitude: Double,
    val longitude: Double,
    val signalDbm: Int?,
    val signalLevel: Int,
    val networkType: String,
    val operatorName: String,
    val source: CoveragePointSource,
    val downloadMbps: Double? = null,
    val uploadMbps: Double? = null,
    val pingMs: Double? = null,
    val signalQuality: String = "",
    val signalBand: String = "",
    val locationAccuracyMeters: Float? = null
) {
    val tier: SignalQualityTier
        get() = classifySignalTier(signalDbm, signalLevel, networkType)
}

data class CoverageGridCell(
    val cellKey: String,
    val southLat: Double,
    val northLat: Double,
    val westLon: Double,
    val eastLon: Double,
    val centerLat: Double,
    val centerLon: Double,
    val count: Int,
    val avgSignalDbm: Int?,
    val avgSignalLevel: Int,
    val tier: SignalQualityTier,
    val dominantNetwork: String,
    val dominantOperator: String,
    val latestTimestampMillis: Long
)

data class RecordingSessionStatus(
    val isRecording: Boolean = false,
    val sessionCount: Int = 0,
    val lastNetworkType: String = "",
    val lastSignalDbm: Int? = null,
    val lastOperator: String = "",
    val lastLatitude: Double? = null,
    val lastLongitude: Double? = null,
    val lastAccuracyMeters: Float? = null
)

object CoverageRecordingStateHolder {
    private val _status = MutableStateFlow(RecordingSessionStatus())
    val status: StateFlow<RecordingSessionStatus> = _status.asStateFlow()

    fun update(transform: (RecordingSessionStatus) -> RecordingSessionStatus) {
        _status.value = transform(_status.value)
    }

    fun reset() {
        _status.value = RecordingSessionStatus()
    }
}

fun classifySignalTier(
    signalDbm: Int?,
    signalLevel: Int,
    networkType: String = "MOBILE"
): SignalQualityTier {
    if (signalDbm != null) {
        val norm = normalizeCoverageNetworkType(networkType)
        val quality = if (norm == "WIFI") {
            SignalAndLocationMetrics.classifyWifiSignalQuality(signalDbm)
        } else {
            SignalAndLocationMetrics.classifyMobileSignalQuality(signalDbm)
        }
        return when (quality) {
            SignalQuality.EXCELLENT, SignalQuality.GOOD -> SignalQualityTier.STRONG
            SignalQuality.FAIR -> SignalQualityTier.MEDIUM
            SignalQuality.POOR, SignalQuality.UNAVAILABLE -> SignalQualityTier.WEAK
        }
    }
    return when {
        signalLevel >= 3 -> SignalQualityTier.STRONG
        signalLevel == 2 -> SignalQualityTier.MEDIUM
        else -> SignalQualityTier.WEAK
    }
}

fun normalizeCoverageNetworkType(raw: String): String {
    val upper = raw.trim().uppercase()
    return when (upper) {
        "5G_NSA", "5G NSA", "NR_NSA" -> "5G_NSA"
        "5G", "FIVE_G", "NR" -> "5G"
        "4G", "FOUR_G", "LTE" -> "4G"
        "3G", "THREE_G" -> "3G"
        "WIFI", "WI-FI" -> "WIFI"
        else -> "MOBILE"
    }
}

/**
 * Aggregates individual points into ~60m x 60m geographic grid squares for clean heatmap-style
 * visualization on OpenStreetMap.
 */
fun aggregateToGridCells(
    points: List<CoverageMapPoint>,
    cellSizeDegrees: Double = 0.00055
): List<CoverageGridCell> {
    if (points.isEmpty()) return emptyList()
    val grouped = points.groupBy { point ->
        val latIdx = floor(point.latitude / cellSizeDegrees).toLong()
        val lonIdx = floor(point.longitude / cellSizeDegrees).toLong()
        latIdx to lonIdx
    }
    return grouped.map { (cellIndices, bucket) ->
        val (latIdx, lonIdx) = cellIndices
        val south = latIdx * cellSizeDegrees
        val north = (latIdx + 1) * cellSizeDegrees
        val west = lonIdx * cellSizeDegrees
        val east = (lonIdx + 1) * cellSizeDegrees

        val dbmValues = bucket.mapNotNull { it.signalDbm }
        val avgDbm = if (dbmValues.isNotEmpty()) dbmValues.average().roundToInt() else null

        val levelValues = bucket.map { it.signalLevel }.filter { it >= 0 }
        val avgLevel = if (levelValues.isNotEmpty()) levelValues.average().roundToInt() else -1

        val dominantNet = bucket
            .groupingBy { it.networkType }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            .orEmpty()

        val dominantOp = bucket
            .map { it.operatorName }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            .orEmpty()

        val latestTs = bucket.maxOfOrNull { it.timestampMillis } ?: 0L

        CoverageGridCell(
            cellKey = "${latIdx}_${lonIdx}",
            southLat = south,
            northLat = north,
            westLon = west,
            eastLon = east,
            centerLat = (south + north) / 2.0,
            centerLon = (west + east) / 2.0,
            count = bucket.size,
            avgSignalDbm = avgDbm,
            avgSignalLevel = avgLevel,
            tier = classifySignalTier(avgDbm, avgLevel, dominantNet),
            dominantNetwork = dominantNet,
            dominantOperator = dominantOp,
            latestTimestampMillis = latestTs
        )
    }
}
