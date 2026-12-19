package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlin.math.roundToInt

@Entity(
    tableName = "coverage_readings",
    indices = [
        Index(value = ["dedupKey"], unique = true),
        Index(value = ["timestampMillis"])
    ]
)
data class CoverageReadingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dedupKey: String,
    val timestampMillis: Long,
    val latitude: Double,
    val longitude: Double,
    val signalDbm: Int?,
    val signalLevel: Int,
    val networkType: String,
    val operatorName: String,
    val isImported: Boolean = false,
    val downloadMbps: Double? = null,
    val uploadMbps: Double? = null,
    val pingMs: Double? = null,
    @ColumnInfo(defaultValue = "''") val signalQuality: String = "",
    @ColumnInfo(defaultValue = "''") val signalBand: String = "",
    val locationAccuracyMeters: Float? = null
) {
    companion object {
        /**
         * Deterministic deduplication key so friend imports and repeated imports merge cleanly
         * without creating duplicate readings.
         */
        fun buildDedupKey(
            timestampMillis: Long,
            latitude: Double,
            longitude: Double,
            networkType: String,
            operatorName: String,
            signalDbm: Int?
        ): String {
            val secBucket = timestampMillis / 1_000L
            val latE5 = (latitude * 100_000.0).roundToInt()
            val lonE5 = (longitude * 100_000.0).roundToInt()
            val normNet = networkType.trim().uppercase()
            val normOp = operatorName.trim().lowercase()
            val dbmPart = signalDbm?.toString() ?: "na"
            return "$secBucket|$latE5|$lonE5|$normNet|$normOp|$dbmPart"
        }
    }
}
