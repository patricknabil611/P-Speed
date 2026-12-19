package com.example.core.coverage

import android.content.Context
import android.net.Uri
import com.example.data.local.CoverageReadingEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.round

data class ExportPayload(
    val json: String,
    val exportedCount: Int
)

data class ParsedCoverageImport(
    val readings: List<CoverageReadingEntity>,
    val ignoredInvalidCount: Int
)

/**
 * Handles privacy-preserving export and duplicate-safe import of cellular coverage readings.
 * Personal names and all Wi-Fi details (SSIDs, Wi-Fi readings) are stripped from exports.
 */
object CoverageTransferManager {

    private const val FORMAT_ID = "pspeed_coverage_v1"
    private const val MAX_IMPORT_ITEMS = 50_000

    fun buildAnonymizedExport(points: List<CoverageMapPoint>): ExportPayload {
        val seenKeys = HashSet<String>()
        val array = JSONArray()

        for (point in points) {
            val normalizedNet = normalizeCoverageNetworkType(point.networkType)
            // Never export Wi-Fi readings or Wi-Fi details (SSID, home network names, etc.)
            if (normalizedNet == "WIFI") continue
            if (!isValidCoordinate(point.latitude, point.longitude)) continue

            val cleanOp = sanitizeOperator(point.operatorName)
            val roundedLat = roundToDecimals(point.latitude, 5)
            val roundedLon = roundToDecimals(point.longitude, 5)
            val key = CoverageReadingEntity.buildDedupKey(
                timestampMillis = point.timestampMillis,
                latitude = roundedLat,
                longitude = roundedLon,
                networkType = normalizedNet,
                operatorName = cleanOp,
                signalDbm = point.signalDbm
            )
            if (!seenKeys.add(key)) continue

            val obj = JSONObject().apply {
                put("ts", point.timestampMillis)
                put("lat", roundedLat)
                put("lon", roundedLon)
                put("net", normalizedNet)
                put("op", cleanOp)
                if (point.signalDbm != null) {
                    put("dbm", point.signalDbm)
                }
                put("lvl", point.signalLevel.coerceIn(-1, 4))
                if (point.signalQuality.isNotBlank()) {
                    put("qual", point.signalQuality)
                }
                if (point.signalBand.isNotBlank()) {
                    put("band", point.signalBand)
                }
                if (point.locationAccuracyMeters != null && point.locationAccuracyMeters > 0f) {
                    put("acc", roundToDecimals(point.locationAccuracyMeters.toDouble(), 1))
                }
                if (point.downloadMbps != null && point.downloadMbps > 0.0) {
                    put("dl", roundToDecimals(point.downloadMbps, 2))
                }
                if (point.uploadMbps != null && point.uploadMbps > 0.0) {
                    put("ul", roundToDecimals(point.uploadMbps, 2))
                }
                if (point.pingMs != null && point.pingMs > 0.0) {
                    put("ping", roundToDecimals(point.pingMs, 2))
                }
            }
            array.put(obj)
        }

        val root = JSONObject().apply {
            put("format", FORMAT_ID)
            put("exportedAt", System.currentTimeMillis())
            put("readings", array)
        }
        return ExportPayload(json = root.toString(2), exportedCount = array.length())
    }

    fun parseImportJson(rawJson: String): ParsedCoverageImport {
        val root = JSONObject(rawJson)
        val array = root.optJSONArray("readings")
            ?: throw IllegalArgumentException("Missing readings array")

        val limit = array.length().coerceAtMost(MAX_IMPORT_ITEMS)
        val results = ArrayList<CoverageReadingEntity>(limit)
        var ignoredInvalid = 0

        for (i in 0 until limit) {
            val item = array.optJSONObject(i)
            if (item == null) {
                ignoredInvalid++
                continue
            }

            val ts = item.optLong("ts", -1L)
            val lat = item.optDouble("lat", Double.NaN)
            val lon = item.optDouble("lon", Double.NaN)
            val rawNet = item.optString("net", "")
            val net = normalizeCoverageNetworkType(rawNet)

            if (ts <= 0L || !isValidCoordinate(lat, lon) || net == "WIFI") {
                ignoredInvalid++
                continue
            }

            val op = sanitizeOperator(item.optString("op", ""))
            val dbm = if (item.has("dbm") && !item.isNull("dbm")) {
                item.optInt("dbm", Int.MIN_VALUE).takeIf { it in -145..-30 }
            } else {
                null
            }
            val lvl = item.optInt("lvl", -1).coerceIn(-1, 4)
            val qual = sanitizeOperator(item.optString("qual", ""))
            val band = sanitizeOperator(item.optString("band", ""))
            val acc = item.optDouble("acc", Double.NaN)
                .takeIf { !it.isNaN() && it > 0.0 && it <= 500.0 }
                ?.toFloat()
            val dl = item.optDouble("dl", Double.NaN).takeIf { !it.isNaN() && it > 0.0 && it < 100_000.0 }
            val ul = item.optDouble("ul", Double.NaN).takeIf { !it.isNaN() && it > 0.0 && it < 100_000.0 }
            val ping = item.optDouble("ping", Double.NaN).takeIf { !it.isNaN() && it > 0.0 && it < 60_000.0 }

            val dedupKey = CoverageReadingEntity.buildDedupKey(
                timestampMillis = ts,
                latitude = lat,
                longitude = lon,
                networkType = net,
                operatorName = op,
                signalDbm = dbm
            )

            results.add(
                CoverageReadingEntity(
                    dedupKey = dedupKey,
                    timestampMillis = ts,
                    latitude = lat,
                    longitude = lon,
                    signalDbm = dbm,
                    signalLevel = lvl,
                    networkType = net,
                    operatorName = op,
                    isImported = true,
                    downloadMbps = dl,
                    uploadMbps = ul,
                    pingMs = ping,
                    signalQuality = qual,
                    signalBand = band,
                    locationAccuracyMeters = acc
                )
            )
        }

        return ParsedCoverageImport(
            readings = results,
            ignoredInvalidCount = ignoredInvalid
        )
    }

    suspend fun writeToUri(context: Context, uri: Uri, content: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: return@withContext false
                true
            }.getOrDefault(false)
        }

    suspend fun readFromUri(context: Context, uri: Uri): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                }
            }.getOrNull()
        }

    private fun isValidCoordinate(lat: Double, lon: Double): Boolean {
        if (lat.isNaN() || lon.isNaN() || lat.isInfinite() || lon.isInfinite()) return false
        if (lat == 0.0 && lon == 0.0) return false
        return lat in -90.0..90.0 && lon in -180.0..180.0
    }

    private fun sanitizeOperator(raw: String): String {
        val cleaned = raw
            .replace(Regex("[\\p{Cntrl}]"), "")
            .trim()
        return if (cleaned.length > 48) cleaned.substring(0, 48) else cleaned
    }

    private fun roundToDecimals(value: Double, decimals: Int): Double {
        var factor = 1.0
        repeat(decimals) { factor *= 10.0 }
        return round(value * factor) / factor
    }
}
