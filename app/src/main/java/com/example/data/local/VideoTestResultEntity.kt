package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "video_test_results")
data class VideoTestResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMillis: Long = System.currentTimeMillis(),
    val networkType: String,
    val operatorName: String,
    val streamName: String,
    val startupTimeMs: Long,
    val bufferingCount: Int,
    val bufferingDurationMs: Long,
    val averageBitrateMbps: Double,
    val maxResolutionHeight: Int,
    val maxResolutionLabel: String,
    val droppedFrames: Int,
    val recommendedQuality: String,
    val rating480p: String,
    val rating720p: String,
    val rating1080p: String,
    val rating4k: String
)
