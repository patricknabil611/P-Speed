package com.example.core.network

import com.example.domain.model.SpeedServerProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

class MlabNdt7SpeedEngine {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val activeSocket = AtomicReference<WebSocket?>(null)

    fun cancelAll() {
        activeSocket.getAndSet(null)?.close(1000, "Cancelled by user")
    }

    suspend fun runTest(
        onProgress: (SpeedTestProgress) -> Unit
    ): SpeedTestSummary = withContext(Dispatchers.IO) {
        var pointCounter = 0

        try {
            onProgress(
                SpeedTestProgress(
                    phase = SpeedTestPhase.CONNECTING,
                    provider = SpeedServerProvider.MLAB_NDT7,
                    progressFraction = 0.05f
                )
            )

            val (downloadUrl, uploadUrl) = locateNearestServer()

            // Measure initial ping & jitter against M-Lab Locate / server RTT
            onProgress(
                SpeedTestProgress(
                    phase = SpeedTestPhase.PING,
                    provider = SpeedServerProvider.MLAB_NDT7,
                    progressFraction = 0.12f
                )
            )
            val (probePingMs, probeJitterMs) = measureInitialPing()
            onProgress(
                SpeedTestProgress(
                    phase = SpeedTestPhase.PING,
                    provider = SpeedServerProvider.MLAB_NDT7,
                    pingMs = probePingMs,
                    jitterMs = probeJitterMs,
                    progressFraction = 0.20f
                )
            )

            // Phase 2: NDT7 Download WebSocket
            val (downloadMbps, serverRttMs) = runNdt7Download(downloadUrl) { instMbps, avgMbps, frac, rttMs ->
                onProgress(
                    SpeedTestProgress(
                        phase = SpeedTestPhase.DOWNLOAD,
                        provider = SpeedServerProvider.MLAB_NDT7,
                        currentGaugeMbps = instMbps,
                        pingMs = rttMs ?: probePingMs,
                        jitterMs = probeJitterMs,
                        downloadMbps = avgMbps,
                        progressFraction = 0.20f + frac * 0.40f,
                        latestPoint = ThroughputPoint(pointCounter++, instMbps, isUpload = false)
                    )
                )
            }

            val finalPing = serverRttMs ?: probePingMs

            // Phase 3: NDT7 Upload WebSocket
            val uploadMbps = runNdt7Upload(uploadUrl) { instMbps, avgMbps, frac ->
                onProgress(
                    SpeedTestProgress(
                        phase = SpeedTestPhase.UPLOAD,
                        provider = SpeedServerProvider.MLAB_NDT7,
                        currentGaugeMbps = instMbps,
                        pingMs = finalPing,
                        jitterMs = probeJitterMs,
                        downloadMbps = downloadMbps,
                        uploadMbps = avgMbps,
                        progressFraction = 0.60f + frac * 0.40f,
                        latestPoint = ThroughputPoint(pointCounter++, instMbps, isUpload = true)
                    )
                )
            }

            val summary = SpeedTestSummary(
                provider = SpeedServerProvider.MLAB_NDT7,
                pingMs = finalPing,
                jitterMs = probeJitterMs,
                downloadMbps = downloadMbps,
                uploadMbps = uploadMbps
            )
            onProgress(
                SpeedTestProgress(
                    phase = SpeedTestPhase.DONE,
                    provider = SpeedServerProvider.MLAB_NDT7,
                    currentGaugeMbps = downloadMbps,
                    pingMs = finalPing,
                    jitterMs = probeJitterMs,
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
            throw SpeedTestException("M-Lab server timed out", isTimeout = true, cause = e)
        } catch (e: Exception) {
            cancelAll()
            throw SpeedTestException(e.message ?: "M-Lab NDT7 test failed", cause = e)
        } finally {
            cancelAll()
        }
    }

    private fun locateNearestServer(): Pair<String, String> {
        val request = Request.Builder()
            .url(LOCATE_URL)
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
            val urls = results.getJSONObject(0).getJSONObject("urls")
            val dl = urls.optString("wss:///ndt/v7/download")
            val ul = urls.optString("wss:///ndt/v7/upload")
            if (dl.isBlank() || ul.isBlank()) {
                throw SpeedTestException("Incomplete M-Lab server endpoints")
            }
            return dl to ul
        }
    }

    private suspend fun measureInitialPing(): Pair<Double, Double> {
        val samples = mutableListOf<Double>()
        repeat(5) {
            val req = Request.Builder()
                .url(LOCATE_URL)
                .head()
                .build()
            val startNs = System.nanoTime()
            runCatching {
                client.newCall(req).execute().use { it.body?.close() }
                val rttMs = (System.nanoTime() - startNs) / 1_000_000.0
                if (rttMs > 0) samples.add(rttMs)
            }
            delay(50)
        }
        if (samples.isEmpty()) return 0.0 to 0.0
        val avg = samples.sorted()[samples.size / 2]
        val jitter = if (samples.size > 1) {
            (1 until samples.size).sumOf { abs(samples[it] - samples[it - 1]) } / (samples.size - 1)
        } else 0.0
        return avg to jitter
    }

    private suspend fun runNdt7Download(
        wsUrl: String,
        onTick: (instantMbps: Double, runningAvgMbps: Double, progress: Float, rttMs: Double?) -> Unit
    ): Pair<Double, Double?> = withContext(Dispatchers.IO) {
        val totalBytes = AtomicLong(0L)
        val serverRttRef = AtomicReference<Double?>(null)
        val serverMeasuredMbps = AtomicReference<Double?>(null)
        val completed = CompletableDeferred<Unit>()
        val failed = AtomicReference<Throwable?>(null)

        val request = Request.Builder()
            .url(wsUrl)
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
                        val chosenUs = if (minRttUs > 0) minRttUs else rttUs
                        if (chosenUs > 0) {
                            serverRttRef.set(chosenUs / 1000.0)
                        }
                        val bytesAcked = tcpInfo.optLong("BytesAcked", 0L)
                        val elapsedUs = tcpInfo.optLong("ElapsedTime", 0L)
                        if (bytesAcked > 0 && elapsedUs > 500_000L) {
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

        val startMs = System.currentTimeMillis()
        val maxDurationMs = 9_500L
        var prevBytes = 0L
        var prevTime = startMs
        var smoothed = 0.0

        while (isActive && !completed.isCompleted && System.currentTimeMillis() - startMs < maxDurationMs) {
            delay(250)
            val now = System.currentTimeMillis()
            val cur = totalBytes.get()
            val deltaBytes = (cur - prevBytes).coerceAtLeast(0L)
            val deltaSec = ((now - prevTime).coerceAtLeast(1L)) / 1000.0
            val instMbps = (deltaBytes * 8.0) / (deltaSec * 1_000_000.0)
            smoothed = if (smoothed == 0.0) instMbps else (smoothed * 0.45 + instMbps * 0.55)
            val elapsedSec = ((now - startMs).coerceAtLeast(1L)) / 1000.0
            val avgMbps = serverMeasuredMbps.get() ?: ((cur * 8.0) / (elapsedSec * 1_000_000.0))
            val frac = ((now - startMs).toFloat() / maxDurationMs.toFloat()).coerceIn(0f, 1f)
            onTick(smoothed, avgMbps, frac, serverRttRef.get())
            prevBytes = cur
            prevTime = now
        }

        ws.close(1000, "Done")
        activeSocket.compareAndSet(ws, null)

        val bytes = totalBytes.get()
        if (bytes <= 0L) {
            throw SpeedTestException(failed.get()?.message ?: "M-Lab download failed", cause = failed.get())
        }
        val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(500L)) / 1000.0
        val finalDl = serverMeasuredMbps.get() ?: ((bytes * 8.0) / (elapsedSec * 1_000_000.0))
        finalDl to serverRttRef.get()
    }

    private suspend fun runNdt7Upload(
        wsUrl: String,
        onTick: (instantMbps: Double, runningAvgMbps: Double, progress: Float) -> Unit
    ): Double = withContext(Dispatchers.IO) {
        val sentBytes = AtomicLong(0L)
        val serverReportedMbps = AtomicReference<Double?>(null)
        val openDeferred = CompletableDeferred<Boolean>()
        val closedDeferred = CompletableDeferred<Unit>()
        val failed = AtomicReference<Throwable?>(null)

        val request = Request.Builder()
            .url(wsUrl)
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
                    val bytes = tcpInfo?.optLong("BytesReceived", 0L)?.takeIf { it > 0 }
                        ?: appInfo?.optLong("NumBytes", 0L)
                        ?: 0L
                    val elapsedUs = tcpInfo?.optLong("ElapsedTime", 0L)?.takeIf { it > 0 }
                        ?: appInfo?.optLong("ElapsedTime", 0L)
                        ?: 0L
                    if (bytes > 0 && elapsedUs > 500_000L) {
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

        val payload = ByteArray(32 * 1024) { idx -> ((idx * 13 + 7) and 0xFF).toByte() }.toByteString()
        val startMs = System.currentTimeMillis()
        val durationMs = 8_000L
        var lastTickMs = startMs
        var prevEffectiveBytes = 0L
        var smoothed = 0.0

        while (isActive && !closedDeferred.isCompleted && System.currentTimeMillis() - startMs < durationMs) {
            if (ws.queueSize() < 512 * 1024) {
                if (ws.send(payload)) {
                    sentBytes.addAndGet(payload.size.toLong())
                } else {
                    break
                }
            } else {
                delay(10)
            }

            val now = System.currentTimeMillis()
            if (now - lastTickMs >= 250) {
                val effectiveSent = (sentBytes.get() - ws.queueSize()).coerceAtLeast(0L)
                val deltaBytes = (effectiveSent - prevEffectiveBytes).coerceAtLeast(0L)
                val deltaSec = ((now - lastTickMs).coerceAtLeast(1L)) / 1000.0
                val instMbps = (deltaBytes * 8.0) / (deltaSec * 1_000_000.0)
                smoothed = if (smoothed == 0.0) instMbps else (smoothed * 0.45 + instMbps * 0.55)
                val elapsedSec = ((now - startMs).coerceAtLeast(1L)) / 1000.0
                val avgMbps = serverReportedMbps.get()
                    ?: ((effectiveSent * 8.0) / (elapsedSec * 1_000_000.0))
                val frac = ((now - startMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                onTick(smoothed, avgMbps, frac)
                prevEffectiveBytes = effectiveSent
                lastTickMs = now
            }
        }

        val finalEffective = (sentBytes.get() - ws.queueSize()).coerceAtLeast(0L)
        ws.close(1000, "Done")
        activeSocket.compareAndSet(ws, null)

        val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(500L)) / 1000.0
        val finalUl = serverReportedMbps.get()
            ?: ((finalEffective * 8.0) / (elapsedSec * 1_000_000.0))
        if (finalUl <= 0.0 && finalEffective <= 0L) {
            throw SpeedTestException("M-Lab upload transfer failed")
        }
        finalUl
    }

    companion object {
        private const val LOCATE_URL = "https://locate.measurementlab.net/v2/nearest/ndt/ndt7"
        private const val NDT7_SUBPROTOCOL = "net.measurementlab.ndt.v7"
    }
}
