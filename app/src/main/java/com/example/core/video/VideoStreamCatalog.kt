package com.example.core.video

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class PublicTestStream(
    val id: String,
    val name: String,
    val protocol: String, // "DASH" or "HLS"
    val maxTierLabel: String, // e.g. "480p–4K"
    val url: String
)

enum class StreamLinkStatus {
    IDLE,
    CHECKING,
    REACHABLE,
    UNAVAILABLE
}

enum class QualityRating(val key: String) {
    SMOOTH("SMOOTH"),
    FAIR("FAIR"),
    POOR("POOR");

    companion object {
        fun fromKey(key: String): QualityRating =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: POOR
    }
}

data class QualityRecommendation(
    val recommendedQuality: String, // "480p", "720p", "1080p", "4K"
    val rating480p: QualityRating,
    val rating720p: QualityRating,
    val rating1080p: QualityRating,
    val rating4k: QualityRating
)

object VideoStreamCatalog {

    val streams: List<PublicTestStream> = listOf(
        PublicTestStream(
            id = "akamai_bbb_4k",
            name = "Big Buck Bunny (Akamai)",
            protocol = "DASH",
            maxTierLabel = "360p–4K",
            url = "https://dash.akamaized.net/akamai/bbb_30fps/bbb_30fps.mpd"
        ),
        PublicTestStream(
            id = "shaka_sintel_4k",
            name = "Sintel 4K (Shaka GCS)",
            protocol = "DASH",
            maxTierLabel = "480p–4K",
            url = "https://storage.googleapis.com/shaka-demo-assets/sintel/dash.mpd"
        ),
        PublicTestStream(
            id = "shaka_angel_hls",
            name = "Angel One (Shaka HLS)",
            protocol = "HLS",
            maxTierLabel = "480p–1080p",
            url = "https://storage.googleapis.com/shaka-demo-assets/angel-one-hls/hls.m3u8"
        ),
        PublicTestStream(
            id = "mux_bbb_hls",
            name = "Big Buck Bunny (Mux HLS)",
            protocol = "HLS",
            maxTierLabel = "480p–1080p",
            url = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
        )
    )

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun verifyStreamLoads(stream: PublicTestStream): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(stream.url)
                .header("Range", "bytes=0-2048")
                .header("User-Agent", "PSpeed-Android/1.0")
                .get()
                .build()
            probeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext false
                val snippet = resp.body?.string().orEmpty()
                if (snippet.isBlank()) return@withContext false
                when (stream.protocol) {
                    "HLS" -> snippet.contains("#EXTM3U", ignoreCase = true)
                    "DASH" -> snippet.contains("<MPD", ignoreCase = true) ||
                        snippet.contains("<?xml", ignoreCase = true)
                    else -> true
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    fun formatResolutionLabel(heightPx: Int): String = when {
        heightPx >= 2000 -> "4K (${heightPx}p)"
        heightPx >= 1400 -> "1440p"
        heightPx >= 1000 -> "1080p"
        heightPx >= 680 -> "720p"
        heightPx >= 440 -> "480p"
        heightPx > 0 -> "${heightPx}p"
        else -> "--"
    }

    fun evaluateQuality(
        averageBitrateMbps: Double,
        estimatedBandwidthMbps: Double,
        maxResolutionHeight: Int,
        startupTimeMs: Long,
        bufferingCount: Int,
        bufferingDurationMs: Long,
        droppedFrames: Int
    ): QualityRecommendation {
        // Combine actual played video bitrate with observed download throughput
        val measuredCapacityMbps = maxOf(
            averageBitrateMbps,
            estimatedBandwidthMbps * 0.85
        ).coerceAtLeast(0.0)

        // Penalize for stalls or heavy frame drops
        val stallPenalty = when {
            bufferingDurationMs >= 4_000L || bufferingCount >= 3 -> 0.55
            bufferingDurationMs >= 1_500L || bufferingCount >= 2 -> 0.75
            bufferingCount == 1 -> 0.88
            else -> 1.0
        }
        val dropPenalty = when {
            droppedFrames >= 45 -> 0.75
            droppedFrames >= 20 -> 0.90
            else -> 1.0
        }
        val startupPenalty = if (startupTimeMs > 4_500L) 0.90 else 1.0

        val effectiveMbps = measuredCapacityMbps * stallPenalty * dropPenalty * startupPenalty

        fun rateTier(smoothMinMbps: Double, fairMinMbps: Double, minHeightBonus: Int = 0): QualityRating {
            val highResolutionAchieved = maxResolutionHeight >= minHeightBonus && minHeightBonus > 0
            return when {
                (effectiveMbps >= smoothMinMbps || (highResolutionAchieved && bufferingCount == 0 && droppedFrames < 15)) &&
                    bufferingCount <= 1 && droppedFrames < 35 -> QualityRating.SMOOTH
                effectiveMbps >= fairMinMbps -> QualityRating.FAIR
                else -> QualityRating.POOR
            }
        }

        val r480 = rateTier(smoothMinMbps = 2.0, fairMinMbps = 0.9)
        val r720 = rateTier(smoothMinMbps = 5.0, fairMinMbps = 2.6, minHeightBonus = 720)
        val r1080 = rateTier(smoothMinMbps = 10.0, fairMinMbps = 5.5, minHeightBonus = 1080)
        val r4k = when {
            effectiveMbps >= 22.0 && bufferingCount == 0 && droppedFrames < 20 &&
                (maxResolutionHeight >= 1440 || effectiveMbps >= 28.0) -> QualityRating.SMOOTH
            effectiveMbps >= 14.0 && bufferingCount <= 1 -> QualityRating.FAIR
            else -> QualityRating.POOR
        }

        val recommended = when {
            r4k == QualityRating.SMOOTH -> "4K"
            r1080 == QualityRating.SMOOTH -> "1080p"
            r720 == QualityRating.SMOOTH -> "720p"
            r480 == QualityRating.SMOOTH -> "480p"
            r1080 == QualityRating.FAIR -> "1080p"
            r720 == QualityRating.FAIR -> "720p"
            else -> "480p"
        }

        return QualityRecommendation(
            recommendedQuality = recommended,
            rating480p = r480,
            rating720p = r720,
            rating1080p = r1080,
            rating4k = r4k
        )
    }
}
