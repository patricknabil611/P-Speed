package com.example.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class LatencySampleResult(
    val averageMs: Double?,
    val successfulSamples: Int,
    val totalSamples: Int
)

class LatencyEngine {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectionPool(ConnectionPool(0, 1, TimeUnit.MILLISECONDS))
        .build()

    suspend fun measurePlatform(
        url: String,
        samplesCount: Int = DEFAULT_SAMPLES
    ): LatencySampleResult = withContext(Dispatchers.IO) {
        val measured = mutableListOf<Double>()

        for (i in 0 until samplesCount) {
            currentCoroutineContext().ensureActive()
            val sampleMs = measureSingleHttpsConnection(url)
            if (sampleMs != null) {
                measured.add(sampleMs)
            }
            if (i < samplesCount - 1) {
                delay(100)
            }
        }

        val average = if (measured.isNotEmpty()) {
            measured.average()
        } else {
            null
        }
        LatencySampleResult(
            averageMs = average,
            successfulSamples = measured.size,
            totalSamples = samplesCount
        )
    }

    private fun measureSingleHttpsConnection(url: String): Double? {
        // Use Connection: close so each sample measures genuine HTTPS handshake + response time
        val headRequest = Request.Builder()
            .url(url)
            .header("Connection", "close")
            .header("Cache-Control", "no-store")
            .header("User-Agent", "Mozilla/5.0 (Android) PSpeed/1.0")
            .head()
            .build()

        val headResult = executeTimed(headRequest)
        if (headResult != null) return headResult

        // Fallback to lightweight GET in case a server rejects HEAD
        val getRequest = Request.Builder()
            .url(url)
            .header("Connection", "close")
            .header("Cache-Control", "no-store")
            .header("Range", "bytes=0-0")
            .header("User-Agent", "Mozilla/5.0 (Android) PSpeed/1.0")
            .get()
            .build()

        return executeTimed(getRequest)
    }

    private fun executeTimed(request: Request): Double? {
        return try {
            val startNs = System.nanoTime()
            client.newCall(request).execute().use { response ->
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
                // Any HTTP response code (even 301/302/403/405) proves the HTTPS server is reachable
                if (response.code in 100..599) elapsedMs else null
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val DEFAULT_SAMPLES = 3
    }
}
