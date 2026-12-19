package com.example.core.network

import com.example.domain.model.SpeedServerProvider

enum class SpeedTestPhase {
    IDLE,
    CONNECTING,
    PING,
    DOWNLOAD,
    UPLOAD,
    DONE,
    CANCELLED,
    ERROR
}

data class ThroughputPoint(
    val index: Int,
    val mbps: Double,
    val isUpload: Boolean
)

data class SpeedTestProgress(
    val phase: SpeedTestPhase,
    val provider: SpeedServerProvider,
    val currentGaugeMbps: Double = 0.0,
    val pingMs: Double? = null,
    val jitterMs: Double? = null,
    val packetLossPercent: Double? = null,
    val downloadLoadedPingMs: Double? = null,
    val uploadLoadedPingMs: Double? = null,
    val downloadMbps: Double? = null,
    val uploadMbps: Double? = null,
    val serverLocation: String? = null,
    val durationMillis: Long? = null,
    val connectionCount: Int? = null,
    val isLowConfidence: Boolean = false,
    val progressFraction: Float = 0f,
    val latestPoint: ThroughputPoint? = null
)

data class SpeedTestSummary(
    val provider: SpeedServerProvider,
    val pingMs: Double,
    val jitterMs: Double,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val packetLossPercent: Double = 0.0,
    val downloadLoadedPingMs: Double? = null,
    val uploadLoadedPingMs: Double? = null,
    val serverLocation: String = "",
    val durationMillis: Long = 0L,
    val connectionCount: Int = 1,
    val isLowConfidence: Boolean = false
)

class SpeedTestException(
    message: String,
    val isTimeout: Boolean = false,
    cause: Throwable? = null
) : Exception(message, cause)
