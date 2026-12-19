package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "speed_test_results")
data class SpeedTestResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMillis: Long = System.currentTimeMillis(),
    val networkType: String,
    val operatorName: String,
    val signalDbm: Int?,
    val signalLevel: Int,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val pingMs: Double,
    val jitterMs: Double,
    val serverProvider: String,
    val latitude: Double?,
    val longitude: Double?,
    @ColumnInfo(defaultValue = "''") val serverLocation: String = "",
    @ColumnInfo(defaultValue = "0") val durationMillis: Long = 0L,
    @ColumnInfo(defaultValue = "0") val connectionCount: Int = 0,
    val downloadLoadedPingMs: Double? = null,
    val uploadLoadedPingMs: Double? = null,
    val packetLossPercent: Double? = null,
    @ColumnInfo(defaultValue = "0") val isLowConfidence: Boolean = false,
    @ColumnInfo(defaultValue = "''") val signalQuality: String = "",
    @ColumnInfo(defaultValue = "''") val signalBand: String = "",
    val locationAccuracyMeters: Float? = null,
    @ColumnInfo(defaultValue = "0") val networkChanged: Boolean = false
)
