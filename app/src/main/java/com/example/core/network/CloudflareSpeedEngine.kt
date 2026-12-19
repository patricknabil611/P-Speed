package com.example.core.network

import com.example.domain.model.SpeedServerProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.SocketFactory
import kotlin.random.Random

class CloudflareSpeedEngine {

    private val activeCalls: MutableList<Call> = Collections.synchronizedList(mutableListOf())
    private val cacheBusterSeq = AtomicLong(0L)

    fun cancelAll() {
        synchronized(activeCalls) {
            activeCalls.forEach { runCatching { it.cancel() } }
            activeCalls.clear()
        }
    }

    private fun nextCacheBuster(): String =
        "${System.nanoTime()}_${cacheBusterSeq.incrementAndGet()}"

    private fun buildHttp1Client(
        dns: Dns,
        boundedSendBuffer: Boolean = false,
        readTimeoutSec: Long = 15L,
        writeTimeoutSec: Long = 15L
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(1, 30, TimeUnit.SECONDS))
            .cache(null)
            .dns(dns)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .writeTimeout(writeTimeoutSec, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
        if (boundedSendBuffer) {
            builder.socketFactory(BoundedSendBufferSocketFactory(UPLOAD_SOCKET_SNDBUF_BYTES))
        }
        return builder.build()
    }

    suspend fun runTest(
        onProgress: (SpeedTestProgress) -> Unit
    ): SpeedTestSummary = withContext(Dispatchers.IO) {
        val testStartNs = System.nanoTime()
        val measId = System.currentTimeMillis()
        var pointCounter = 0

        try {
            onProgress(
                SpeedTestProgress(
                    phase = SpeedTestPhase.CONNECTING,
                    provider = SpeedServerProvider.CLOUDFLARE,
                    connectionCount = PARALLEL_DOWNLOAD_CONNECTIONS,
                    progressFraction = 0.02f
                )
            )

            // Phase 0: Select the lowest-latency Cloudflare edge & resolve server location
            val edgeSelection = selectLowestLatencyEdge(measId)
            val edgeDns = edgeSelection.dns
            val serverLocation = edgeSelection.locationLabel

            // Phase 1: Ping, Jitter & Packet Loss (20 samples on a reused connection, ignoring the 1st)
            onProgress(
                SpeedTestProgress(
                    phase = SpeedTestPhase.PING,
                    provider = SpeedServerProvider.CLOUDFLARE,
                    serverLocation = serverLocation,
                    connectionCount = PARALLEL_DOWNLOAD_CONNECTIONS,
                    progressFraction = 0.06f
                )
            )
            val pingStats = measurePingAndJitter(edgeDns, measId) { stats, frac ->
                onProgress(
                    SpeedTestProgress(
                        phase = SpeedTestPhase.PING,
                        provider = SpeedServerProvider.CLOUDFLARE,
                        pingMs = stats.medianPingMs,
                        jitterMs = stats.jitterMs,
                        packetLossPercent = stats.packetLossPercent,
                        serverLocation = serverLocation,
                        connectionCount = PARALLEL_DOWNLOAD_CONNECTIONS,
                        progressFraction = 0.06f + frac * 0.14f
                    )
                )
            }

            // Phase 2: 6-connection HTTP/1.1 Parallel Download (12s, ignore 2s, 200ms samples) + loaded latency
            val downloadPhase = measureParallelDownload(edgeDns, measId) { smoothedMbps, avgMbps, loadedPing, frac ->
                onProgress(
                    SpeedTestProgress(
                        phase = SpeedTestPhase.DOWNLOAD,
                        provider = SpeedServerProvider.CLOUDFLARE,
                        currentGaugeMbps = smoothedMbps,
                        pingMs = pingStats.medianPingMs,
                        jitterMs = pingStats.jitterMs,
                        packetLossPercent = pingStats.packetLossPercent,
                        downloadLoadedPingMs = loadedPing,
                        downloadMbps = avgMbps,
                        serverLocation = serverLocation,
                        connectionCount = PARALLEL_DOWNLOAD_CONNECTIONS,
                        progressFraction = 0.20f + frac * 0.40f,
                        latestPoint = ThroughputPoint(pointCounter++, smoothedMbps, isUpload = false)
                    )
                )
            }

            // Phase 3: 6-connection HTTP/1.1 Parallel Upload (12s, ignore 2s, 200ms samples) + loaded latency
            val uploadPhase = measureParallelUpload(edgeDns, measId) { smoothedMbps, avgMbps, loadedPing, frac ->
                onProgress(
                    SpeedTestProgress(
                        phase = SpeedTestPhase.UPLOAD,
                        provider = SpeedServerProvider.CLOUDFLARE,
                        currentGaugeMbps = smoothedMbps,
                        pingMs = pingStats.medianPingMs,
                        jitterMs = pingStats.jitterMs,
                        packetLossPercent = pingStats.packetLossPercent,
                        downloadLoadedPingMs = downloadPhase.loadedPingMs,
                        uploadLoadedPingMs = loadedPing,
                        downloadMbps = downloadPhase.finalMbps,
                        uploadMbps = avgMbps,
                        serverLocation = serverLocation,
                        connectionCount = PARALLEL_UPLOAD_CONNECTIONS,
                        progressFraction = 0.60f + frac * 0.40f,
                        latestPoint = ThroughputPoint(pointCounter++, smoothedMbps, isUpload = true)
                    )
                )
            }

            val totalDurationMs = ((System.nanoTime() - testStartNs) / 1_000_000L).coerceAtLeast(1L)
            val isLowConfidence = downloadPhase.isLowConfidence || uploadPhase.isLowConfidence

            val summary = SpeedTestSummary(
                provider = SpeedServerProvider.CLOUDFLARE,
                pingMs = pingStats.medianPingMs,
                jitterMs = pingStats.jitterMs,
                downloadMbps = downloadPhase.finalMbps,
                uploadMbps = uploadPhase.finalMbps,
                packetLossPercent = pingStats.packetLossPercent,
                downloadLoadedPingMs = downloadPhase.loadedPingMs,
                uploadLoadedPingMs = uploadPhase.loadedPingMs,
                serverLocation = serverLocation,
                durationMillis = totalDurationMs,
                connectionCount = PARALLEL_DOWNLOAD_CONNECTIONS,
                isLowConfidence = isLowConfidence
            )

            onProgress(
                SpeedTestProgress(
                    phase = SpeedTestPhase.DONE,
                    provider = SpeedServerProvider.CLOUDFLARE,
                    currentGaugeMbps = downloadPhase.finalMbps,
                    pingMs = pingStats.medianPingMs,
                    jitterMs = pingStats.jitterMs,
                    packetLossPercent = pingStats.packetLossPercent,
                    downloadLoadedPingMs = downloadPhase.loadedPingMs,
                    uploadLoadedPingMs = uploadPhase.loadedPingMs,
                    downloadMbps = downloadPhase.finalMbps,
                    uploadMbps = uploadPhase.finalMbps,
                    serverLocation = serverLocation,
                    durationMillis = totalDurationMs,
                    connectionCount = PARALLEL_DOWNLOAD_CONNECTIONS,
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
            throw SpeedTestException("Connection timed out", isTimeout = true, cause = e)
        } catch (e: Exception) {
            cancelAll()
            throw SpeedTestException(e.message ?: "Cloudflare request failed", cause = e)
        } finally {
            cancelAll()
        }
    }

    private data class EdgeSelection(
        val dns: Dns,
        val locationLabel: String
    )

    private data class EdgeProbeCandidate(
        val address: InetAddress,
        val rttMs: Double,
        val cfColo: String?
    )

    /**
     * Resolves candidate Cloudflare Anycast edge IPs for speed.cloudflare.com,
     * probes each over HTTPS with proper SNI, picks the lowest-latency edge,
     * and resolves the edge location from /meta or cf-ray.
     */
    private suspend fun selectLowestLatencyEdge(measId: Long): EdgeSelection = coroutineScope {
        val addresses = runCatching {
            Dns.SYSTEM.lookup(CLOUDFLARE_HOST).distinctBy { it.hostAddress }.take(4)
        }.getOrDefault(emptyList())

        var bestCandidate: EdgeProbeCandidate? = null

        if (addresses.size > 1) {
            val probeJobs = addresses.map { addr ->
                async(Dispatchers.IO) {
                    val pinnedDns = pinnedDnsFor(addr)
                    val probeClient = buildHttp1Client(pinnedDns, readTimeoutSec = 5L, writeTimeoutSec = 5L)
                    try {
                        // First probe warms TCP+TLS; second measures edge RTT
                        executeSingleProbe(
                            probeClient,
                            "$BASE_URL/__down?bytes=0&measId=$measId&edgeWarm=1&cb=${nextCacheBuster()}"
                        )
                        val second = executeSingleProbe(
                            probeClient,
                            "$BASE_URL/__down?bytes=0&measId=$measId&edgeProbe=1&cb=${nextCacheBuster()}"
                        )
                        if (second != null) {
                            EdgeProbeCandidate(addr, second.rttMs, second.cfColo)
                        } else {
                            null
                        }
                    } finally {
                        probeClient.connectionPool.evictAll()
                    }
                }
            }
            bestCandidate = probeJobs.mapNotNull { runCatching { it.await() }.getOrNull() }
                .minByOrNull { it.rttMs }
        }

        val selectedDns = if (bestCandidate != null) {
            pinnedDnsFor(bestCandidate.address)
        } else {
            Dns.SYSTEM
        }

        val locationLabel = fetchCloudflareMetaLocation(selectedDns, bestCandidate?.cfColo)
        EdgeSelection(dns = selectedDns, locationLabel = locationLabel)
    }

    private fun pinnedDnsFor(address: InetAddress): Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            if (hostname.equals(CLOUDFLARE_HOST, ignoreCase = true)) {
                listOf(address)
            } else {
                Dns.SYSTEM.lookup(hostname)
            }
    }

    private fun fetchCloudflareMetaLocation(dns: Dns, fallbackColo: String?): String {
        val metaClient = buildHttp1Client(dns, readTimeoutSec = 5L, writeTimeoutSec = 5L)
        val req = Request.Builder()
            .url("$BASE_URL/meta?cb=${nextCacheBuster()}")
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Cache-Control", "no-store, no-cache, must-revalidate")
            .header("Pragma", "no-cache")
            .get()
            .build()
        val call = metaClient.newCall(req)
        activeCalls.add(call)
        return try {
            call.execute().use { response ->
                val cfRayColo = parseCfRayColo(response.header("cf-ray")) ?: fallbackColo
                if (!response.isSuccessful) {
                    return cfRayColo?.let { "Edge ($it)" } ?: ""
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return cfRayColo?.let { "Edge ($it)" } ?: ""
                }
                val json = JSONObject(body)
                val colo = json.optString("colo").ifBlank { cfRayColo.orEmpty() }
                val city = json.optString("city")
                val country = json.optString("country")
                formatEdgeLocation(city, country, colo)
            }
        } catch (_: Exception) {
            fallbackColo?.let { "Edge ($it)" } ?: ""
        } finally {
            activeCalls.remove(call)
            metaClient.connectionPool.evictAll()
        }
    }

    private fun formatEdgeLocation(city: String, country: String, colo: String): String {
        val place = listOf(city.trim(), country.trim()).filter { it.isNotEmpty() }.joinToString(", ")
        return when {
            place.isNotEmpty() && colo.isNotBlank() -> "$place ($colo)"
            place.isNotEmpty() -> place
            colo.isNotBlank() -> "Edge ($colo)"
            else -> ""
        }
    }

    private fun parseCfRayColo(cfRay: String?): String? {
        if (cfRay.isNullOrBlank()) return null
        val idx = cfRay.lastIndexOf('-')
        if (idx < 0 || idx >= cfRay.lastIndex) return null
        return cfRay.substring(idx + 1).trim().takeIf { it.isNotEmpty() }
    }

    private data class ProbeSample(
        val rttMs: Double,
        val cfColo: String?
    )

    private fun executeSingleProbe(client: OkHttpClient, url: String): ProbeSample? {
        val request = Request.Builder()
            .url(url)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Cache-Control", "no-store, no-cache, must-revalidate")
            .header("Pragma", "no-cache")
            .header("Connection", "keep-alive")
            .get()
            .build()
        val call = client.newCall(request)
        activeCalls.add(call)
        return try {
            val startNs = System.nanoTime()
            call.execute().use { response ->
                val colo = parseCfRayColo(response.header("cf-ray"))
                if (!response.isSuccessful) {
                    return null
                }
                response.body?.bytes()
                val rttMs = (System.nanoTime() - startNs) / 1_000_000.0
                if (rttMs > 0.0) ProbeSample(rttMs, colo) else null
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: IOException) {
            null
        } finally {
            activeCalls.remove(call)
        }
    }

    /**
     * Measures 20 RTT samples over a single reused HTTP/1.1 connection,
     * ignoring the first sample (index 0) and reporting median ping, jitter, and packet loss.
     */
    private suspend fun measurePingAndJitter(
        dns: Dns,
        measId: Long,
        onSample: (stats: PingStatsResult, progress: Float) -> Unit
    ): PingStatsResult {
        val pingClient = buildHttp1Client(dns, readTimeoutSec = 6L, writeTimeoutSec = 6L)
        val attempts = mutableListOf<Double?>()
        val totalProbes = SpeedMeasurementStats.PING_TOTAL_PROBES

        try {
            for (i in 0 until totalProbes) {
                currentCoroutineContext().ensureActive()
                val sample = executeSingleProbe(
                    pingClient,
                    "$BASE_URL/__down?bytes=0&measId=$measId&p=$i&cb=${nextCacheBuster()}"
                )
                attempts.add(sample?.rttMs)
                if (attempts.size >= 2) {
                    val liveStats = SpeedMeasurementStats.computePingStats(attempts)
                    if (liveStats != null) {
                        onSample(liveStats, (i + 1).toFloat() / totalProbes.toFloat())
                    }
                }
                if (i < totalProbes - 1) {
                    delay(40)
                }
            }
        } finally {
            pingClient.connectionPool.evictAll()
        }

        return SpeedMeasurementStats.computePingStats(attempts)
            ?: throw SpeedTestException("Unable to reach $CLOUDFLARE_HOST")
    }

    private data class TransferPhaseResult(
        val finalMbps: Double,
        val loadedPingMs: Double?,
        val isLowConfidence: Boolean
    )

    private suspend fun measureParallelDownload(
        dns: Dns,
        measId: Long,
        onTick: (smoothedMbps: Double, runningAvgMbps: Double, loadedPingMs: Double?, progress: Float) -> Unit
    ): TransferPhaseResult = coroutineScope {
        val totalBytes = AtomicLong(0L)
        val workerErrors = AtomicInteger(0)
        val durationMs = SpeedMeasurementStats.PHASE_DURATION_MS
        val slowStartMs = SpeedMeasurementStats.SLOW_START_IGNORE_MS
        val sampleIntervalMs = SpeedMeasurementStats.SAMPLE_INTERVAL_MS
        val startNs = System.nanoTime()
        val endNs = startNs + durationMs * 1_000_000L

        val workerClients = List(PARALLEL_DOWNLOAD_CONNECTIONS) {
            buildHttp1Client(dns, readTimeoutSec = 15L, writeTimeoutSec = 15L)
        }
        val phaseCalls = Collections.synchronizedList(mutableListOf<Call>())
        val steadySamples = Collections.synchronizedList(mutableListOf<Double>())
        val latestLoadedPing = AtomicLong(java.lang.Double.doubleToRawLongBits(Double.NaN))

        // Concurrent loaded latency monitor on its own reused HTTP/1.1 connection
        val loadedLatencyDeferred = async(Dispatchers.IO) {
            measureLoadedLatencyDuringPhase(
                dns = dns,
                measId = measId,
                tag = "dl",
                startNs = startNs,
                endNs = endNs,
                slowStartMs = slowStartMs,
                onUpdate = { medianMs ->
                    latestLoadedPing.set(java.lang.Double.doubleToRawLongBits(medianMs))
                }
            )
        }

        val workers = workerClients.mapIndexed { workerIdx, workerClient ->
            launch(Dispatchers.IO) {
                val buffer = ByteArray(32 * 1024)
                var chunkSeq = 0
                while (isActive && System.nanoTime() < endNs) {
                    val fileSizeBytes = DOWNLOAD_RAMP_SIZES[
                        chunkSeq.coerceAtMost(DOWNLOAD_RAMP_SIZES.lastIndex)
                    ]
                    val req = Request.Builder()
                        .url("$BASE_URL/__down?bytes=$fileSizeBytes&measId=$measId&w=$workerIdx&c=${chunkSeq++}&cb=${nextCacheBuster()}")
                        .cacheControl(CacheControl.FORCE_NETWORK)
                        .header("Cache-Control", "no-store, no-cache, must-revalidate")
                        .header("Pragma", "no-cache")
                        .header("Connection", "keep-alive")
                        .get()
                        .build()
                    val call = workerClient.newCall(req)
                    activeCalls.add(call)
                    phaseCalls.add(call)
                    try {
                        call.execute().use { response ->
                            if (!response.isSuccessful) {
                                workerErrors.incrementAndGet()
                                return@launch
                            }
                            val stream = response.body?.byteStream() ?: return@launch
                            while (isActive && System.nanoTime() < endNs) {
                                val read = stream.read(buffer)
                                if (read == -1) break
                                totalBytes.addAndGet(read.toLong())
                            }
                        }
                    } catch (_: IOException) {
                        if (!isActive || System.nanoTime() >= endNs) break
                        workerErrors.incrementAndGet()
                        delay(100)
                    } finally {
                        activeCalls.remove(call)
                        phaseCalls.remove(call)
                    }
                }
            }
        }

        val sampler = launch(Dispatchers.IO) {
            var prevBytes = 0L
            var prevNs = startNs
            var smoothedMbps = 0.0

            while (isActive && System.nanoTime() < endNs) {
                delay(sampleIntervalMs)
                val nowNs = System.nanoTime()
                val currentBytes = totalBytes.get()
                val deltaBytes = (currentBytes - prevBytes).coerceAtLeast(0L)
                val deltaSec = (nowNs - prevNs).coerceAtLeast(1_000_000L) / 1_000_000_000.0
                val instMbps = (deltaBytes * 8.0) / (deltaSec * 1_000_000.0)
                smoothedMbps = SpeedMeasurementStats.smoothLiveMbps(smoothedMbps, instMbps)

                val elapsedMs = ((nowNs - startNs) / 1_000_000L).coerceAtLeast(1L)
                if (elapsedMs >= slowStartMs) {
                    steadySamples.add(instMbps)
                }

                val runningAvg = if (steadySamples.isNotEmpty()) {
                    SpeedMeasurementStats.computeTrimmedSteadyAverageMbps(steadySamples.toList())
                } else {
                    (currentBytes * 8.0) / ((elapsedMs / 1000.0) * 1_000_000.0)
                }
                val loadedPing = java.lang.Double.longBitsToDouble(latestLoadedPing.get())
                    .takeIf { it.isFinite() && it > 0.0 }
                val frac = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                onTick(smoothedMbps, runningAvg, loadedPing, frac)

                prevBytes = currentBytes
                prevNs = nowNs
            }
            synchronized(phaseCalls) {
                phaseCalls.forEach { runCatching { it.cancel() } }
                phaseCalls.clear()
            }
        }

        sampler.join()
        workers.joinAll()
        val loadedPingFinal = runCatching { loadedLatencyDeferred.await() }.getOrNull()
        workerClients.forEach { it.connectionPool.evictAll() }

        val bytesMeasured = totalBytes.get()
        if (bytesMeasured <= 0L) {
            throw SpeedTestException("Download transfer failed (${workerErrors.get()} streams failed)")
        }

        val steadyList = steadySamples.toList()
        val finalMbps = if (steadyList.isNotEmpty()) {
            SpeedMeasurementStats.computeTrimmedSteadyAverageMbps(steadyList)
        } else {
            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.5)
            (bytesMeasured * 8.0) / (elapsedSec * 1_000_000.0)
        }
        val lowConfidence = SpeedMeasurementStats.detectLowConfidence(steadyList)

        TransferPhaseResult(
            finalMbps = finalMbps,
            loadedPingMs = loadedPingFinal,
            isLowConfidence = lowConfidence
        )
    }

    private suspend fun measureParallelUpload(
        dns: Dns,
        measId: Long,
        onTick: (smoothedMbps: Double, runningAvgMbps: Double, loadedPingMs: Double?, progress: Float) -> Unit
    ): TransferPhaseResult = coroutineScope {
        val totalBytesSent = AtomicLong(0L)
        val workerErrors = AtomicInteger(0)
        val durationMs = SpeedMeasurementStats.PHASE_DURATION_MS
        val slowStartMs = SpeedMeasurementStats.SLOW_START_IGNORE_MS
        val sampleIntervalMs = SpeedMeasurementStats.SAMPLE_INTERVAL_MS
        val startNs = System.nanoTime()
        val endNs = startNs + durationMs * 1_000_000L

        // Dedicated HTTP/1.1 clients with bounded TCP send buffers so writes reflect wire rate
        val workerClients = List(PARALLEL_UPLOAD_CONNECTIONS) {
            buildHttp1Client(dns, boundedSendBuffer = true, readTimeoutSec = 15L, writeTimeoutSec = 15L)
        }
        val phaseCalls = Collections.synchronizedList(mutableListOf<Call>())
        val steadySamples = Collections.synchronizedList(mutableListOf<Double>())
        val latestLoadedPing = AtomicLong(java.lang.Double.doubleToRawLongBits(Double.NaN))

        // Concurrent loaded latency monitor during upload
        val loadedLatencyDeferred = async(Dispatchers.IO) {
            measureLoadedLatencyDuringPhase(
                dns = dns,
                measId = measId,
                tag = "ul",
                startNs = startNs,
                endNs = endNs,
                slowStartMs = slowStartMs,
                onUpdate = { medianMs ->
                    latestLoadedPing.set(java.lang.Double.doubleToRawLongBits(medianMs))
                }
            )
        }

        val workers = workerClients.mapIndexed { workerIdx, workerClient ->
            launch(Dispatchers.IO) {
                // Random incompressible payload pool per worker (256 KB) written in 16 KB flushed blocks
                val rng = Random(System.nanoTime() xor (workerIdx.toLong() * 0x7F4A7C15L + 31L))
                val randomPool = ByteArray(256 * 1024).also { rng.nextBytes(it) }
                var chunkSeq = 0

                while (isActive && System.nanoTime() < endNs) {
                    val uploadSizeBytes = UPLOAD_RAMP_SIZES[
                        chunkSeq.coerceAtMost(UPLOAD_RAMP_SIZES.lastIndex)
                    ]
                    val startOffset = rng.nextInt(randomPool.size - UPLOAD_WRITE_BLOCK_BYTES)
                    val body = object : RequestBody() {
                        override fun contentType() = "application/octet-stream".toMediaType()
                        override fun contentLength(): Long = uploadSizeBytes
                        override fun isOneShot(): Boolean = true

                        override fun writeTo(sink: BufferedSink) {
                            var remaining = uploadSizeBytes
                            var offset = startOffset
                            while (remaining > 0L && isActive && System.nanoTime() < endNs) {
                                val toWrite = minOf(remaining, UPLOAD_WRITE_BLOCK_BYTES.toLong()).toInt()
                                if (offset + toWrite > randomPool.size) {
                                    offset = 0
                                }
                                sink.write(randomPool, offset, toWrite)
                                sink.flush()
                                // Only count bytes after the bounded-buffer write+flush completes
                                totalBytesSent.addAndGet(toWrite.toLong())
                                remaining -= toWrite.toLong()
                                offset += toWrite
                            }
                        }
                    }

                    val req = Request.Builder()
                        .url("$BASE_URL/__up?measId=$measId&w=$workerIdx&c=${chunkSeq++}&cb=${nextCacheBuster()}")
                        .cacheControl(CacheControl.FORCE_NETWORK)
                        .header("Cache-Control", "no-store, no-cache, must-revalidate")
                        .header("Pragma", "no-cache")
                        .header("Connection", "keep-alive")
                        .post(body)
                        .build()
                    val call = workerClient.newCall(req)
                    activeCalls.add(call)
                    phaseCalls.add(call)
                    try {
                        call.execute().use { response ->
                            if (!response.isSuccessful) {
                                workerErrors.incrementAndGet()
                                return@launch
                            }
                            response.body?.bytes()
                        }
                    } catch (_: IOException) {
                        if (!isActive || System.nanoTime() >= endNs) break
                        workerErrors.incrementAndGet()
                        delay(100)
                    } finally {
                        activeCalls.remove(call)
                        phaseCalls.remove(call)
                    }
                }
            }
        }

        val sampler = launch(Dispatchers.IO) {
            var prevBytes = 0L
            var prevNs = startNs
            var smoothedMbps = 0.0

            while (isActive && System.nanoTime() < endNs) {
                delay(sampleIntervalMs)
                val nowNs = System.nanoTime()
                val currentBytes = totalBytesSent.get()
                val deltaBytes = (currentBytes - prevBytes).coerceAtLeast(0L)
                val deltaSec = (nowNs - prevNs).coerceAtLeast(1_000_000L) / 1_000_000_000.0
                val instMbps = (deltaBytes * 8.0) / (deltaSec * 1_000_000.0)
                smoothedMbps = SpeedMeasurementStats.smoothLiveMbps(smoothedMbps, instMbps)

                val elapsedMs = ((nowNs - startNs) / 1_000_000L).coerceAtLeast(1L)
                if (elapsedMs >= slowStartMs) {
                    steadySamples.add(instMbps)
                }

                val runningAvg = if (steadySamples.isNotEmpty()) {
                    SpeedMeasurementStats.computeTrimmedSteadyAverageMbps(steadySamples.toList())
                } else {
                    (currentBytes * 8.0) / ((elapsedMs / 1000.0) * 1_000_000.0)
                }
                val loadedPing = java.lang.Double.longBitsToDouble(latestLoadedPing.get())
                    .takeIf { it.isFinite() && it > 0.0 }
                val frac = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                onTick(smoothedMbps, runningAvg, loadedPing, frac)

                prevBytes = currentBytes
                prevNs = nowNs
            }
            synchronized(phaseCalls) {
                phaseCalls.forEach { runCatching { it.cancel() } }
                phaseCalls.clear()
            }
        }

        sampler.join()
        workers.joinAll()
        val loadedPingFinal = runCatching { loadedLatencyDeferred.await() }.getOrNull()
        workerClients.forEach { it.connectionPool.evictAll() }

        val bytesMeasured = totalBytesSent.get()
        if (bytesMeasured <= 0L) {
            throw SpeedTestException("Upload transfer failed (${workerErrors.get()} streams failed)")
        }

        val steadyList = steadySamples.toList()
        val finalMbps = if (steadyList.isNotEmpty()) {
            SpeedMeasurementStats.computeTrimmedSteadyAverageMbps(steadyList)
        } else {
            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.5)
            (bytesMeasured * 8.0) / (elapsedSec * 1_000_000.0)
        }
        val lowConfidence = SpeedMeasurementStats.detectLowConfidence(steadyList)

        TransferPhaseResult(
            finalMbps = finalMbps,
            loadedPingMs = loadedPingFinal,
            isLowConfidence = lowConfidence
        )
    }

    /**
     * Measures loaded latency (bufferbloat) over a dedicated reused HTTP/1.1 connection
     * while bulk download or upload traffic is saturating the link.
     */
    private suspend fun measureLoadedLatencyDuringPhase(
        dns: Dns,
        measId: Long,
        tag: String,
        startNs: Long,
        endNs: Long,
        slowStartMs: Long,
        onUpdate: (Double) -> Unit
    ): Double? {
        val probeClient = buildHttp1Client(dns, readTimeoutSec = 4L, writeTimeoutSec = 4L)
        val samples = mutableListOf<Double>()
        var seq = 0
        try {
            // Warm up TLS/TCP connection during slow-start window (ignored)
            executeSingleProbe(
                probeClient,
                "$BASE_URL/__down?bytes=0&measId=$measId&loaded=${tag}_warm&cb=${nextCacheBuster()}"
            )

            while (currentCoroutineContext().isActive && System.nanoTime() < endNs - 300_000_000L) {
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                if (elapsedMs < slowStartMs) {
                    delay(200)
                    continue
                }
                val sample = executeSingleProbe(
                    probeClient,
                    "$BASE_URL/__down?bytes=0&measId=$measId&loaded=${tag}_${seq++}&cb=${nextCacheBuster()}"
                )
                if (sample != null && sample.rttMs > 0.0) {
                    samples.add(sample.rttMs)
                    onUpdate(SpeedMeasurementStats.computeMedian(samples))
                }
                delay(400)
            }
        } finally {
            probeClient.connectionPool.evictAll()
        }
        return if (samples.isNotEmpty()) SpeedMeasurementStats.computeMedian(samples) else null
    }

    /**
     * Caps TCP SO_SNDBUF on upload sockets so writeTo() + flush() reflects bytes actually
     * pushed onto the network instead of megabytes buffered locally in kernel memory.
     */
    private class BoundedSendBufferSocketFactory(
        private val sendBufferSizeBytes: Int
    ) : SocketFactory() {
        private val delegate: SocketFactory = getDefault()

        private fun configure(socket: Socket): Socket {
            runCatching {
                socket.sendBufferSize = sendBufferSizeBytes
                socket.tcpNoDelay = true
            }
            return socket
        }

        override fun createSocket(): Socket = configure(delegate.createSocket())

        override fun createSocket(host: String?, port: Int): Socket =
            configure(delegate.createSocket(host, port))

        override fun createSocket(
            host: String?,
            port: Int,
            localHost: InetAddress?,
            localPort: Int
        ): Socket = configure(delegate.createSocket(host, port, localHost, localPort))

        override fun createSocket(host: InetAddress?, port: Int): Socket =
            configure(delegate.createSocket(host, port))

        override fun createSocket(
            address: InetAddress?,
            port: Int,
            localAddress: InetAddress?,
            localPort: Int
        ): Socket = configure(delegate.createSocket(address, port, localAddress, localPort))
    }

    companion object {
        private const val CLOUDFLARE_HOST = "speed.cloudflare.com"
        private const val BASE_URL = "https://$CLOUDFLARE_HOST"
        private const val PARALLEL_DOWNLOAD_CONNECTIONS = 6
        private const val PARALLEL_UPLOAD_CONNECTIONS = 6
        private const val UPLOAD_SOCKET_SNDBUF_BYTES = 64 * 1024
        private const val UPLOAD_WRITE_BLOCK_BYTES = 16 * 1024
        private val DOWNLOAD_RAMP_SIZES = longArrayOf(10_000_000L, 25_000_000L, 100_000_000L)
        private val UPLOAD_RAMP_SIZES = longArrayOf(2_000_000L, 5_000_000L, 10_000_000L, 25_000_000L)
    }
}
