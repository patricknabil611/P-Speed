package com.example.core.network

import com.example.domain.model.SpeedServerProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

class MlabNdt7SpeedEngine {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(2, 30, TimeUnit.SECONDS))
        .cache(null)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val activeSocket = AtomicReference<WebSocket?>(null)

    fun cancelAll() {
        activeSocket.getAndSet(null)?.close(1000, "Cancelled by user")
    }

    private data class LocatedServer(
        val downloadUrl: String,
        val uploadUrl: String,
        val locationLabel: String
    )

    private data class Ndt7DownloadResult(
        val finalMbps: Double,
        val minRttMs: Double?,
        val loadedRttMs: Double?,
        val isLowConfidence: Boolean
    )

    private data class Ndt7UploadResult(
        val finalMbps: Double,
        val loadedRttMs: Double?,
        val isLowConfidence: Boolean
    )

    suspend fun runTest(
        onProgress: (SpeedTestProgress) -> Unit
    ): SpeedTestSummary = withContext(Dispatchers.IO) {
        val testStartNs = System.nanoTime()
        var pointCounter = 0

        try {
            onProgress(
                SpeedTestProgress(
                    phase = SpeedTestPhase.CONNECTING,
                    provider = SpeedServerProvider.MLAB_NDT7,
                    connectionCount = 1,
                    progressFraction = 0.04f
                )
            )

            val server = locateNearestServer()
            val serverLocation = server.locationLabel

            // Phase 1: 20-sample reused-connection ping, ignoring 1st sample
            onProgress(
                SpeedTestProgress(
                    phase = SpeedTestPhase.PING,
                    provider = SpeedServerProvider.MLAB_NDT7,
                    serverLocation = serverLocation,
                    connectionCount = 1,
                    progressFraction = 0.08f
                )
            )
            val pingStats = measureInitialPing { stats, frac ->
                onProgress(
                    SpeedTestProgress(
                        phase = SpeedTestPhase.PING,
                        provider = SpeedServerProvider.MLAB_NDT7,
                        pingMs = stats.medianPingMs,
                        jitterMs = stats.jitterMs,
                        packetLossPercent = stats.packetLossPercent,
                        serverLocation = serverLocation,
                        connectionCount = 1,
                        progressFraction = 0.08f + frac * 0.12f
                    )
                )
            }

            // Phase 2: NDT7 Download WebSocket (12s, ignore first 2s, 200ms steady-state sampling)
            val downloadResult = runNdt7Download(server.downloadUrl) { smoothedMbps, avgMbps, loadedRtt, frac ->
                onProgress(
                    SpeedTestProgress(
                        phase = SpeedTestPhase.DOWNLOAD,
                        provider = SpeedServerProvider.MLAB_NDT7,
                        currentGaugeMbps = smoothedMbps,
                        pingMs = pingStats.medianPingMs,
                        jitterMs = pingStats.jitterMs,
                        packetLossPercent = pingStats.packetLossPercent,
                        downloadLoadedPingMs = loadedRtt,
                        downloadMbps = avgMbps,
                        serverLocation = serverLocation,
                        connectionCount = 1,
                        progressFraction = 0.20f + frac * 0.40f,
                        latestPoint = ThroughputPoint(pointCounter++, smoothedMbps, isUpload = false)
                    )
                )
            }

            val finalPing = downloadResult.minRttMs ?: pingStats.medianPingMs

            // Phase 3: NDT7 Upload WebSocket (12s, ignore first 2s, 200ms steady-state sampling)
            val uploadResult = runNdt7Upload(server.uploadUrl) { smoothedMbps, avgMbps, loadedRtt, frac ->
                onProgress(
                    SpeedTestProgress(
                        phase = SpeedTestPhase.UPLOAD,
                        provider = SpeedServerProvider.MLAB_NDT7,
                        currentGaugeMbps = smoothedMbps,
                        pingMs = finalPing,
                        jitterMs = pingStats.jitterMs,
                        packetLossPercent = pingStats.packetLossPercent,
                        downloadLoadedPingMs = downloadResult.loadedRttMs,
                        uploadLoadedPingMs = loadedRtt,
                        downloadMbps = downloadResult.finalMbps,
                        uploadMbps = avgMbps,
                        serverLocation = serverLocation,
                        connectionCount = 1,
                        progressFraction = 0.60f + frac * 0.40f,
                        latestPoint = ThroughputPoint(pointCounter++, smoothedMbps, isUpload = true)
                    )
                )
            }

            val totalDurationMs = ((System.nanoTime() - testStartNs) / 1_000_000L).coerceAtLeast(1L)
            val isLowConfidence = downloadResult.isLowConfidence || uploadResult.isLowConfidence

            val summary = SpeedTestSummary(
                provider = SpeedServerProvider.MLAB_NDT7,
                pingMs = finalPing,
                jitterMs = pingStats.jitterMs,
                downloadMbps = downloadResult.finalMbps,
                uploadMbps = uploadResult.finalMbps,
                packetLossPercent = pingStats.packetLossPercent,
                downloadLoadedPingMs = downloadResult.loadedRttMs,
                uploadLoadedPingMs = uploadResult.loadedRttMs,
                serverLocation = serverLocation,
                durationMillis = totalDurationMs,
                connectionCount = 1,
                isLowConfidence = isLowConfidence
            )
            onProgress(
                SpeedTestProgress(
                    phase = SpeedTestPhase.DONE,
                    provider = SpeedServerProvider.MLAB_NDT7,
                    currentGaugeMbps = downloadResult.finalMbps,
                    pingMs = finalPing,
                    jitterMs = pingStats.jitterMs,
                    packetLossPercent = pingStats.packetLossPercent,
                    downloadLoadedPingMs = downloadResult.loadedRttMs,
                    uploadLoadedPingMs = uploadResult.loadedRttMs,
                    downloadMbps = downloadResult.finalMbps,
                    uploadMbps = uploadResult.finalMbps,
                    serverLocation = serverLocation,
                    durationMillis = totalDurationMs,
                    connectionCount = 1,
                    isLowConfidence = isLowConfidence,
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
            throw SpeedTestException("M-Lab server timed out", isTimeout = true, cause = e)
        } catch (e: Exception) {
            cancelAll()
            throw SpeedTestException(e.message ?: "M-Lab NDT7 test failed", cause = e)
        } finally {
            cancelAll()
        }
    }

    private fun locateNearestServer(): LocatedServer {
        val request = Request.Builder()
            .url("$LOCATE_URL?cb=${System.nanoTime()}")
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Cache-Control", "no-store, no-cache")
            .header("User-Agent", "PSpeed-Android/1.0")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw SpeedTestException("M-Lab Locate returned HTTP ${response.code}")
            }
            val bodyStr = response.body?.string()
                ?: throw SpeedTestException("Empty M-Lab Locate response")
            val root = JSONObject(bodyStr)
            val results = root.optJSONArray("results")
                ?: throw SpeedTestException("No M-Lab servers available")
            if (results.length() == 0) {
                throw SpeedTestException("No M-Lab servers found")
            }
            val first = results.getJSONObject(0)
            val urls = first.getJSONObject("urls")
            val dl = urls.optString("wss:///ndt/v7/download")
            val ul = urls.optString("wss:///ndt/v7/upload")
            if (dl.isBlank() || ul.isBlank()) {
                throw SpeedTestException("Incomplete M-Lab server endpoints")
            }
            val locObj = first.optJSONObject("location")
            val city = locObj?.optString("city").orEmpty()
            val country = locObj?.optString("country").orEmpty()
            val machine = first.optString("machine").orEmpty()
            val place = listOf(city.trim(), country.trim()).filter { it.isNotEmpty() }.joinToString(", ")
            val label = place.ifEmpty { machine.substringBefore('.').ifEmpty { "M-Lab Edge" } }
            return LocatedServer(downloadUrl = dl, uploadUrl = ul, locationLabel = label)
        }
    }

    private suspend fun measureInitialPing(
        onSample: (PingStatsResult, Float) -> Unit
    ): PingStatsResult {
        val attempts = mutableListOf<Double?>()
        val total = SpeedMeasurementStats.PING_TOTAL_PROBES
        for (i in 0 until total) {
            currentCoroutineContext().ensureActive()
            val req = Request.Builder()
                .url("$LOCATE_URL?cb=${System.nanoTime()}_$i")
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("Cache-Control", "no-store, no-cache")
                .header("Connection", "keep-alive")
                .head()
                .build()
            val startNs = System.nanoTime()
            val rtt: Double? = runCatching {
                client.newCall(req).execute().use { response ->
                    response.body?.close()
                    if (response.isSuccessful || response.code == 405) {
                        (System.nanoTime() - startNs) / 1_000_000.0
                    } else {
                        null
                    }
                }
            }.getOrNull()
            attempts.add(rtt)
            if (attempts.size >= 2) {
                val stats = SpeedMeasurementStats.computePingStats(attempts)
                if (stats != null) {
                    onSample(stats, (i + 1).toFloat() / total.toFloat())
                }
            }
            if (i < total - 1) delay(40)
        }
        return SpeedMeasurementStats.computePingStats(attempts)
            ?: PingStatsResult(0.0, 0.0, 100.0, 0, (total - 1).coerceAtLeast(1))
    }

    private suspend fun runNdt7Download(
        wsUrl: String,
        onTick: (smoothedMbps: Double, runningAvgMbps: Double, loadedRttMs: Double?, progress: Float) -> Unit
    ): Ndt7DownloadResult = withContext(Dispatchers.IO) {
        val totalBytes = AtomicLong(0L)
        val minRttRef = AtomicReference<Double?>(null)
        val loadedRttSamples = Collections.synchronizedList(mutableListOf<Double>())
        val serverMeasuredMbps = AtomicReference<Double?>(null)
        val completed = CompletableDeferred<Unit>()
        val failed = AtomicReference<Throwable?>(null)

        val request = Request.Builder()
            .url(wsUrl)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Sec-WebSocket-Protocol", NDT7_SUBPROTOCOL)
            .build()

        val ws = client.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                totalBytes.addAndGet(bytes.size.toLong())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                totalBytes.addAndGet(text.toByteArray().size.toLong())
                runCatching {
                    val json = JSONObject(text)
                    val tcpInfo = json.optJSONObject("TCPInfo")
                    if (tcpInfo != null) {
                        val minRttUs = tcpInfo.optLong("MinRTT", 0L)
                        val rttUs = tcpInfo.optLong("RTT", 0L)
                        if (minRttUs > 0) {
                            minRttRef.set(minRttUs / 1000.0)
                        }
                        if (rttUs > 0) {
                            loadedRttSamples.add(rttUs / 1000.0)
                        }
                        val bytesAcked = tcpInfo.optLong("BytesAcked", 0L)
                        val elapsedUs = tcpInfo.optLong("ElapsedTime", 0L)
                        if (bytesAcked > 0 && elapsedUs > 2_000_000L) {
                            serverMeasuredMbps.set((bytesAcked * 8.0) / elapsedUs.toDouble())
                        }
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                completed.complete(Unit)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                completed.complete(Unit)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                failed.set(t)
                completed.complete(Unit)
            }
        })
        activeSocket.set(ws)

        val startNs = System.nanoTime()
        val durationMs = SpeedMeasurementStats.PHASE_DURATION_MS
        val slowStartMs = SpeedMeasurementStats.SLOW_START_IGNORE_MS
        val sampleIntervalMs = SpeedMeasurementStats.SAMPLE_INTERVAL_MS
        val endNs = startNs + durationMs * 1_000_000L

        var prevBytes = 0L
        var prevNs = startNs
        var smoothed = 0.0
        val steadySamples = mutableListOf<Double>()

        while (isActive && !completed.isCompleted && System.nanoTime() < endNs) {
            delay(sampleIntervalMs)
            val nowNs = System.nanoTime()
            val cur = totalBytes.get()
            val deltaBytes = (cur - prevBytes).coerceAtLeast(0L)
            val deltaSec = (nowNs - prevNs).coerceAtLeast(1_000_000L) / 1_000_000_000.0
            val instMbps = (deltaBytes * 8.0) / (deltaSec * 1_000_000.0)
            smoothed = SpeedMeasurementStats.smoothLiveMbps(smoothed, instMbps)

            val elapsedMs = ((nowNs - startNs) / 1_000_000L).coerceAtLeast(1L)
            if (elapsedMs >= slowStartMs) {
                steadySamples.add(instMbps)
            }

            val avgMbps = if (steadySamples.isNotEmpty()) {
                SpeedMeasurementStats.computeTrimmedSteadyAverageMbps(steadySamples)
            } else {
                serverMeasuredMbps.get() ?: ((cur * 8.0) / ((elapsedMs / 1000.0) * 1_000_000.0))
            }
            val loadedRtt = synchronized(loadedRttSamples) {
                if (loadedRttSamples.isNotEmpty()) SpeedMeasurementStats.computeMedian(loadedRttSamples) else null
            }
            val frac = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            onTick(smoothed, avgMbps, loadedRtt, frac)
            prevBytes = cur
            prevNs = nowNs
        }

        ws.close(1000, "Done")
        activeSocket.compareAndSet(ws, null)

        val bytes = totalBytes.get()
        if (bytes <= 0L) {
            throw SpeedTestException(failed.get()?.message ?: "M-Lab download failed", cause = failed.get())
        }
        val finalDl = if (steadySamples.isNotEmpty()) {
            SpeedMeasurementStats.computeTrimmedSteadyAverageMbps(steadySamples)
        } else {
            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.5)
            serverMeasuredMbps.get() ?: ((bytes * 8.0) / (elapsedSec * 1_000_000.0))
        }
        val finalLoadedRtt = synchronized(loadedRttSamples) {
            if (loadedRttSamples.isNotEmpty()) SpeedMeasurementStats.computeMedian(loadedRttSamples) else null
        }

        Ndt7DownloadResult(
            finalMbps = finalDl,
            minRttMs = minRttRef.get(),
            loadedRttMs = finalLoadedRtt,
            isLowConfidence = SpeedMeasurementStats.detectLowConfidence(steadySamples)
        )
    }

    private suspend fun runNdt7Upload(
        wsUrl: String,
        onTick: (smoothedMbps: Double, runningAvgMbps: Double, loadedRttMs: Double?, progress: Float) -> Unit
    ): Ndt7UploadResult = withContext(Dispatchers.IO) {
        val sentBytes = AtomicLong(0L)
        val loadedRttSamples = Collections.synchronizedList(mutableListOf<Double>())
        val serverReportedMbps = AtomicReference<Double?>(null)
        val openDeferred = CompletableDeferred<Boolean>()
        val closedDeferred = CompletableDeferred<Unit>()
        val failed = AtomicReference<Throwable?>(null)

        val request = Request.Builder()
            .url(wsUrl)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Sec-WebSocket-Protocol", NDT7_SUBPROTOCOL)
            .build()

        val ws = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                openDeferred.complete(true)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val json = JSONObject(text)
                    val tcpInfo = json.optJSONObject("TCPInfo")
                    val appInfo = json.optJSONObject("AppInfo")
                    val rttUs = tcpInfo?.optLong("RTT", 0L) ?: 0L
                    if (rttUs > 0L) {
                        loadedRttSamples.add(rttUs / 1000.0)
                    }
                    val bytes = tcpInfo?.optLong("BytesReceived", 0L)?.takeIf { it > 0 }
                        ?: appInfo?.optLong("NumBytes", 0L)
                        ?: 0L
                    val elapsedUs = tcpInfo?.optLong("ElapsedTime", 0L)?.takeIf { it > 0 }
                        ?: appInfo?.optLong("ElapsedTime", 0L)
                        ?: 0L
                    if (bytes > 0 && elapsedUs > 2_000_000L) {
                        serverReportedMbps.set((bytes * 8.0) / elapsedUs.toDouble())
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                closedDeferred.complete(Unit)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                closedDeferred.complete(Unit)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                failed.set(t)
                openDeferred.complete(false)
                closedDeferred.complete(Unit)
            }
        })
        activeSocket.set(ws)

        if (!openDeferred.await()) {
            throw SpeedTestException(failed.get()?.message ?: "Could not open M-Lab upload socket")
        }

        // Random payload chunks so upload cannot be compressed
        val rng = Random(System.nanoTime())
        val payloads = List(4) { ByteArray(16 * 1024).also { rng.nextBytes(it) }.toByteString() }
        var payloadIdx = 0

        val startNs = System.nanoTime()
        val durationMs = SpeedMeasurementStats.PHASE_DURATION_MS
        val slowStartMs = SpeedMeasurementStats.SLOW_START_IGNORE_MS
        val sampleIntervalMs = SpeedMeasurementStats.SAMPLE_INTERVAL_MS
        val endNs = startNs + durationMs * 1_000_000L

        var lastTickNs = startNs
        var prevEffectiveBytes = 0L
        var smoothed = 0.0
        val steadySamples = mutableListOf<Double>()

        while (isActive && !closedDeferred.isCompleted && System.nanoTime() < endNs) {
            if (ws.queueSize() < 128 * 1024) {
                val chunk = payloads[payloadIdx++ % payloads.size]
                if (ws.send(chunk)) {
                    sentBytes.addAndGet(chunk.size.toLong())
                } else {
                    break
                }
            } else {
                delay(10)
            }

            val nowNs = System.nanoTime()
            if ((nowNs - lastTickNs) >= sampleIntervalMs * 1_000_000L) {
                // Only count bytes dequeued from OkHttp's WebSocket send queue
                val effectiveSent = (sentBytes.get() - ws.queueSize()).coerceAtLeast(0L)
                val deltaBytes = (effectiveSent - prevEffectiveBytes).coerceAtLeast(0L)
                val deltaSec = (nowNs - lastTickNs).coerceAtLeast(1_000_000L) / 1_000_000_000.0
                val instMbps = (deltaBytes * 8.0) / (deltaSec * 1_000_000.0)
                smoothed = SpeedMeasurementStats.smoothLiveMbps(smoothed, instMbps)

                val elapsedMs = ((nowNs - startNs) / 1_000_000L).coerceAtLeast(1L)
                if (elapsedMs >= slowStartMs) {
                    steadySamples.add(instMbps)
                }

                val avgMbps = if (steadySamples.isNotEmpty()) {
                    SpeedMeasurementStats.computeTrimmedSteadyAverageMbps(steadySamples)
                } else {
                    serverReportedMbps.get() ?: ((effectiveSent * 8.0) / ((elapsedMs / 1000.0) * 1_000_000.0))
                }
                val loadedRtt = synchronized(loadedRttSamples) {
                    if (loadedRttSamples.isNotEmpty()) SpeedMeasurementStats.computeMedian(loadedRttSamples) else null
                }
                val frac = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                onTick(smoothed, avgMbps, loadedRtt, frac)
                prevEffectiveBytes = effectiveSent
                lastTickNs = nowNs
            }
        }

        val finalEffective = (sentBytes.get() - ws.queueSize()).coerceAtLeast(0L)
        ws.close(1000, "Done")
        activeSocket.compareAndSet(ws, null)

        val finalUl = if (steadySamples.isNotEmpty()) {
            SpeedMeasurementStats.computeTrimmedSteadyAverageMbps(steadySamples)
        } else {
            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.5)
            serverReportedMbps.get() ?: ((finalEffective * 8.0) / (elapsedSec * 1_000_000.0))
        }
        if (finalUl <= 0.0 && finalEffective <= 0L) {
            throw SpeedTestException("M-Lab upload transfer failed")
        }
        val finalLoadedRtt = synchronized(loadedRttSamples) {
            if (loadedRttSamples.isNotEmpty()) SpeedMeasurementStats.computeMedian(loadedRttSamples) else null
        }

        Ndt7UploadResult(
            finalMbps = finalUl,
            loadedRttMs = finalLoadedRtt,
            isLowConfidence = SpeedMeasurementStats.detectLowConfidence(steadySamples)
        )
    }

    companion object {
        private const val LOCATE_URL = "https://locate.measurementlab.net/v2/nearest/ndt/ndt7"
        private const val NDT7_SUBPROTOCOL = "net.measurementlab.ndt.v7"
    }
}
