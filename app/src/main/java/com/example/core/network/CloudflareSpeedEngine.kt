package com.example.core.network

import com.example.domain.model.SpeedServerProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

class CloudflareSpeedEngine {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val activeCalls: MutableList<Call> = Collections.synchronizedList(mutableListOf())

    fun cancelAll() {
        synchronized(activeCalls) {
            activeCalls.forEach { runCatching { it.cancel() } }
            activeCalls.clear()
        }
    }

    suspend fun runTest(
        onProgress: (SpeedTestProgress) -> Unit
    ): SpeedTestSummary = withContext(Dispatchers.IO) {
        val measId = System.currentTimeMillis()
        var pointCounter = 0

        try {
            onProgress(
                SpeedTestProgress(
                    phase = SpeedTestPhase.CONNECTING,
                    provider = SpeedServerProvider.CLOUDFLARE,
                    progressFraction = 0.03f
                )
            )

            // Phase 1: Ping & Jitter
            onProgress(
                SpeedTestProgress(
                    phase = SpeedTestPhase.PING,
                    provider = SpeedServerProvider.CLOUDFLARE,
                    progressFraction = 0.08f
                )
            )
            val (pingMs, jitterMs) = measurePingAndJitter(measId) { p, j, frac ->
                onProgress(
                    SpeedTestProgress(
                        phase = SpeedTestPhase.PING,
                        provider = SpeedServerProvider.CLOUDFLARE,
                        pingMs = p,
                        jitterMs = j,
                        progressFraction = 0.08f + frac * 0.14f
                    )
                )
            }

            // Phase 2: Multi-connection Parallel Download
            val downloadMbps = measureParallelDownload(measId) { instMbps, avgMbps, frac ->
                onProgress(
                    SpeedTestProgress(
                        phase = SpeedTestPhase.DOWNLOAD,
                        provider = SpeedServerProvider.CLOUDFLARE,
                        currentGaugeMbps = instMbps,
                        pingMs = pingMs,
                        jitterMs = jitterMs,
                        downloadMbps = avgMbps,
                        progressFraction = 0.22f + frac * 0.39f,
                        latestPoint = ThroughputPoint(pointCounter++, instMbps, isUpload = false)
                    )
                )
            }

            // Phase 3: Multi-connection Parallel Upload
            val uploadMbps = measureParallelUpload(measId) { instMbps, avgMbps, frac ->
                onProgress(
                    SpeedTestProgress(
                        phase = SpeedTestPhase.UPLOAD,
                        provider = SpeedServerProvider.CLOUDFLARE,
                        currentGaugeMbps = instMbps,
                        pingMs = pingMs,
                        jitterMs = jitterMs,
                        downloadMbps = downloadMbps,
                        uploadMbps = avgMbps,
                        progressFraction = 0.61f + frac * 0.39f,
                        latestPoint = ThroughputPoint(pointCounter++, instMbps, isUpload = true)
                    )
                )
            }

            val summary = SpeedTestSummary(
                provider = SpeedServerProvider.CLOUDFLARE,
                pingMs = pingMs,
                jitterMs = jitterMs,
                downloadMbps = downloadMbps,
                uploadMbps = uploadMbps
            )
            onProgress(
                SpeedTestProgress(
                    phase = SpeedTestPhase.DONE,
                    provider = SpeedServerProvider.CLOUDFLARE,
                    currentGaugeMbps = downloadMbps,
                    pingMs = pingMs,
                    jitterMs = jitterMs,
                    downloadMbps = downloadMbps,
                    uploadMbps = uploadMbps,
                    progressFraction = 1f
                )
            )
            summary
        } catch (ce: CancellationException) {
            cancelAll()
            throw ce
        } catch (ste: SpeedTestException) {
            cancelAll()
            throw ste
        } catch (e: SocketTimeoutException) {
            cancelAll()
            throw SpeedTestException("Connection timed out", isTimeout = true, cause = e)
        } catch (e: Exception) {
            cancelAll()
            throw SpeedTestException(e.message ?: "Cloudflare request failed", cause = e)
        } finally {
            cancelAll()
        }
    }

    private suspend fun measurePingAndJitter(
        measId: Long,
        onSample: (pingMs: Double, jitterMs: Double, progress: Float) -> Unit
    ): Pair<Double, Double> {
        // Warmup request to establish TLS and HTTP/2 session
        executeProbe("$BASE_URL/__down?bytes=0&measId=$measId&warm=1")

        val samples = mutableListOf<Double>()
        val totalProbes = 8
        for (i in 0 until totalProbes) {
            currentCoroutineContext().ensureActive()
            val rtt = executeProbe("$BASE_URL/__down?bytes=0&measId=$measId&p=$i")
            if (rtt != null && rtt > 0.0) {
                samples.add(rtt)
                val currentPing = samples.sorted().let { sorted ->
                    sorted[sorted.size / 2]
                }
                val currentJitter = computeJitter(samples)
                onSample(currentPing, currentJitter, (i + 1).toFloat() / totalProbes)
            }
            delay(60)
        }

        if (samples.isEmpty()) {
            throw SpeedTestException("Unable to reach speed.cloudflare.com")
        }

        val sorted = samples.sorted()
        val medianPing = if (sorted.size % 2 == 1) {
            sorted[sorted.size / 2]
        } else {
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        }
        val jitter = computeJitter(samples)
        return medianPing to jitter
    }

    private fun executeProbe(url: String): Double? {
        val request = Request.Builder()
            .url(url)
            .header("Cache-Control", "no-store")
            .get()
            .build()
        val call = client.newCall(request)
        activeCalls.add(call)
        return try {
            val startNs = System.nanoTime()
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw SpeedTestException("HTTP ${response.code} from Cloudflare")
                }
                response.body?.bytes()
            }
            (System.nanoTime() - startNs) / 1_000_000.0
        } finally {
            activeCalls.remove(call)
        }
    }

    private suspend fun measureParallelDownload(
        measId: Long,
        onTick: (instantMbps: Double, runningAvgMbps: Double, progress: Float) -> Unit
    ): Double = coroutineScope {
        val totalBytes = AtomicLong(0L)
        val steadyBytes = AtomicLong(0L)
        val workerErrors = AtomicInteger(0)
        val durationMs = 7_500L
        val rampUpMs = 1_000L
        val startMs = System.currentTimeMillis()
        val endMs = startMs + durationMs

        val workers = (0 until PARALLEL_CONNECTIONS).map { workerIdx ->
            launch(Dispatchers.IO) {
                val buffer = ByteArray(32 * 1024)
                var chunkSeq = 0
                while (isActive && System.currentTimeMillis() < endMs) {
                    val req = Request.Builder()
                        .url("$BASE_URL/__down?bytes=$DOWNLOAD_CHUNK_BYTES&measId=$measId&w=$workerIdx&c=${chunkSeq++}")
                        .header("Cache-Control", "no-store")
                        .get()
                        .build()
                    val call = client.newCall(req)
                    activeCalls.add(call)
                    try {
                        call.execute().use { response ->
                            if (!response.isSuccessful) {
                                workerErrors.incrementAndGet()
                                return@launch
                            }
                            val stream = response.body?.byteStream() ?: return@launch
                            while (isActive && System.currentTimeMillis() < endMs) {
                                val read = stream.read(buffer)
                                if (read == -1) break
                                totalBytes.addAndGet(read.toLong())
                                if (System.currentTimeMillis() - startMs >= rampUpMs) {
                                    steadyBytes.addAndGet(read.toLong())
                                }
                            }
                        }
                    } catch (e: IOException) {
                        if (!isActive || System.currentTimeMillis() >= endMs) break
                        workerErrors.incrementAndGet()
                        break
                    } finally {
                        activeCalls.remove(call)
                    }
                }
            }
        }

        val sampler = launch(Dispatchers.IO) {
            var prevBytes = 0L
            var prevTime = startMs
            var smoothedMbps = 0.0

            while (isActive && System.currentTimeMillis() < endMs) {
                delay(250)
                val now = System.currentTimeMillis()
                val currentBytes = totalBytes.get()
                val deltaBytes = (currentBytes - prevBytes).coerceAtLeast(0L)
                val deltaSec = ((now - prevTime).coerceAtLeast(1L)) / 1000.0
                val instMbps = (deltaBytes * 8.0) / (deltaSec * 1_000_000.0)
                smoothedMbps = if (smoothedMbps == 0.0) instMbps else (smoothedMbps * 0.45 + instMbps * 0.55)

                val elapsedMs = (now - startMs).coerceAtLeast(1L)
                val runningAvg = if (elapsedMs > rampUpMs + 250 && steadyBytes.get() > 0L) {
                    val steadySec = (elapsedMs - rampUpMs) / 1000.0
                    (steadyBytes.get() * 8.0) / (steadySec * 1_000_000.0)
                } else {
                    (currentBytes * 8.0) / ((elapsedMs / 1000.0) * 1_000_000.0)
                }
                val frac = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                onTick(smoothedMbps, runningAvg, frac)

                prevBytes = currentBytes
                prevTime = now
            }
            cancelAll()
        }

        sampler.join()
        workers.joinAll()

        val bytesMeasured = totalBytes.get()
        if (bytesMeasured <= 0L) {
            throw SpeedTestException("Download transfer failed (${workerErrors.get()} streams failed)")
        }

        val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(500L)
        return@coroutineScope if (elapsedMs > rampUpMs + 500L && steadyBytes.get() > 0L) {
            val steadySec = (elapsedMs - rampUpMs) / 1000.0
            (steadyBytes.get() * 8.0) / (steadySec * 1_000_000.0)
        } else {
            (bytesMeasured * 8.0) / ((elapsedMs / 1000.0) * 1_000_000.0)
        }
    }

    private suspend fun measureParallelUpload(
        measId: Long,
        onTick: (instantMbps: Double, runningAvgMbps: Double, progress: Float) -> Unit
    ): Double = coroutineScope {
        val totalBytes = AtomicLong(0L)
        val steadyBytes = AtomicLong(0L)
        val workerErrors = AtomicInteger(0)
        val durationMs = 7_500L
        val rampUpMs = 1_000L
        val startMs = System.currentTimeMillis()
        val endMs = startMs + durationMs

        // Pre-filled 32KB block to avoid GC churn during upload
        val payloadChunk = ByteArray(32 * 1024) { idx -> ((idx * 31 + 17) and 0xFF).toByte() }

        val workers = (0 until PARALLEL_CONNECTIONS).map { workerIdx ->
            launch(Dispatchers.IO) {
                var seq = 0
                while (isActive && System.currentTimeMillis() < endMs) {
                    val body = object : RequestBody() {
                        override fun contentType() = "application/octet-stream".toMediaType()
                        override fun contentLength(): Long = UPLOAD_CHUNK_BYTES.toLong()
                        override fun writeTo(sink: BufferedSink) {
                            var remaining = UPLOAD_CHUNK_BYTES
                            while (remaining > 0 && isActive && System.currentTimeMillis() < endMs) {
                                val toWrite = minOf(remaining, payloadChunk.size)
                                sink.write(payloadChunk, 0, toWrite)
                                sink.flush()
                                remaining -= toWrite
                                totalBytes.addAndGet(toWrite.toLong())
                                if (System.currentTimeMillis() - startMs >= rampUpMs) {
                                    steadyBytes.addAndGet(toWrite.toLong())
                                }
                            }
                        }
                    }

                    val req = Request.Builder()
                        .url("$BASE_URL/__up?measId=$measId&w=$workerIdx&c=${seq++}")
                        .header("Cache-Control", "no-store")
                        .post(body)
                        .build()
                    val call = client.newCall(req)
                    activeCalls.add(call)
                    try {
                        call.execute().use { response ->
                            if (!response.isSuccessful) {
                                workerErrors.incrementAndGet()
                                return@launch
                            }
                            response.body?.bytes()
                        }
                    } catch (e: IOException) {
                        if (!isActive || System.currentTimeMillis() >= endMs) break
                        workerErrors.incrementAndGet()
                        break
                    } finally {
                        activeCalls.remove(call)
                    }
                }
            }
        }

        val sampler = launch(Dispatchers.IO) {
            var prevBytes = 0L
            var prevTime = startMs
            var smoothedMbps = 0.0

            while (isActive && System.currentTimeMillis() < endMs) {
                delay(250)
                val now = System.currentTimeMillis()
                val currentBytes = totalBytes.get()
                val deltaBytes = (currentBytes - prevBytes).coerceAtLeast(0L)
                val deltaSec = ((now - prevTime).coerceAtLeast(1L)) / 1000.0
                val instMbps = (deltaBytes * 8.0) / (deltaSec * 1_000_000.0)
                smoothedMbps = if (smoothedMbps == 0.0) instMbps else (smoothedMbps * 0.45 + instMbps * 0.55)

                val elapsedMs = (now - startMs).coerceAtLeast(1L)
                val runningAvg = if (elapsedMs > rampUpMs + 250 && steadyBytes.get() > 0L) {
                    val steadySec = (elapsedMs - rampUpMs) / 1000.0
                    (steadyBytes.get() * 8.0) / (steadySec * 1_000_000.0)
                } else {
                    (currentBytes * 8.0) / ((elapsedMs / 1000.0) * 1_000_000.0)
                }
                val frac = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                onTick(smoothedMbps, runningAvg, frac)

                prevBytes = currentBytes
                prevTime = now
            }
            cancelAll()
        }

        sampler.join()
        workers.joinAll()

        val bytesMeasured = totalBytes.get()
        if (bytesMeasured <= 0L) {
            throw SpeedTestException("Upload transfer failed (${workerErrors.get()} streams failed)")
        }

        val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(500L)
        return@coroutineScope if (elapsedMs > rampUpMs + 500L && steadyBytes.get() > 0L) {
            val steadySec = (elapsedMs - rampUpMs) / 1000.0
            (steadyBytes.get() * 8.0) / (steadySec * 1_000_000.0)
        } else {
            (bytesMeasured * 8.0) / ((elapsedMs / 1000.0) * 1_000_000.0)
        }
    }

    private fun computeJitter(samples: List<Double>): Double {
        if (samples.size < 2) return 0.0
        var sumDiff = 0.0
        for (i in 1 until samples.size) {
            sumDiff += abs(samples[i] - samples[i - 1])
        }
        return sumDiff / (samples.size - 1)
    }

    companion object {
        private const val BASE_URL = "https://speed.cloudflare.com"
        private const val PARALLEL_CONNECTIONS = 4
        private const val DOWNLOAD_CHUNK_BYTES = 10_000_000 // 10 MB per chunk
        private const val UPLOAD_CHUNK_BYTES = 2_000_000 // 2 MB per chunk
    }
}
