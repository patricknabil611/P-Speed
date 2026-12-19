package com.example.core.lan

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Real LAN subnet scanner combining:
 * 1. ICMP / InetAddress.isReachable ping probes
 * 2. Fast TCP connect / RST probes + live-host port fingerprinting
 * 3. mDNS service discovery via Android NsdManager
 * 4. SSDP (UPnP) UDP multicast M-SEARCH discovery
 *
 * Intentionally never reads, displays, or invents MAC addresses.
 */
class LanScannerEngine(private val context: Context) {

    private val connectivityManager: ConnectivityManager? by lazy {
        runCatching {
            context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        }.getOrNull()
    }
    private val wifiManager: WifiManager? by lazy {
        runCatching {
            context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        }.getOrNull()
    }
    private val nsdManager: NsdManager? by lazy {
        runCatching {
            context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun readActiveWifiSubnet(): SubnetInfo? = runCatching {
        val cm = connectivityManager ?: return@runCatching null
        val activeNetwork = runCatching { cm.activeNetwork }.getOrNull() ?: return@runCatching null
        val caps = runCatching { cm.getNetworkCapabilities(activeNetwork) }.getOrNull()
            ?: return@runCatching null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return@runCatching null

        val linkProps = runCatching { cm.getLinkProperties(activeNetwork) }.getOrNull()
        val ipv4Link = linkProps?.linkAddresses?.firstOrNull { addr ->
            val inet = addr.address
            inet is Inet4Address && !inet.isLoopbackAddress && !inet.isLinkLocalAddress
        }

        val localIp: String
        val prefixLength: Int
        if (ipv4Link != null) {
            localIp = ipv4Link.address.hostAddress ?: return@runCatching null
            prefixLength = ipv4Link.prefixLength.coerceIn(8, 30)
        } else {
            val dhcpIp = runCatching { wifiManager?.dhcpInfo?.ipAddress ?: 0 }.getOrDefault(0)
            if (dhcpIp == 0) return@runCatching null
            localIp = intToLittleEndianIpv4(dhcpIp)
            prefixLength = 24
        }

        val routeGateway = linkProps?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
            ?.gateway
            ?.hostAddress
            ?: linkProps?.routes
                ?.firstOrNull { it.gateway is Inet4Address && it.gateway?.hostAddress != "0.0.0.0" }
                ?.gateway
                ?.hostAddress

        val dhcpGateway = runCatching { wifiManager?.dhcpInfo?.gateway ?: 0 }
            .getOrDefault(0)
            .takeIf { it != 0 }
            ?.let { intToLittleEndianIpv4(it) }

        val routerIp = routeGateway ?: dhcpGateway

        // Clamp scan range to /24 centered on this phone's subnet if larger than /24
        val scanPrefix = prefixLength.coerceAtLeast(24)
        val localInt = ipv4ToInt(localIp) ?: return@runCatching null
        val mask = if (scanPrefix == 0) 0 else (-1 shl (32 - scanPrefix))
        val networkInt = localInt and mask
        val broadcastInt = networkInt or mask.inv()
        val networkIp = intToBigEndianIpv4(networkInt)
        val displayCidr = "$networkIp/$scanPrefix"

        val hosts = ArrayList<String>(256)
        // Always check router first so it surfaces immediately
        if (routerIp != null && routerIp != localIp) {
            hosts.add(routerIp)
        }
        val firstHost = networkInt + 1
        val lastHost = broadcastInt - 1
        if (firstHost <= lastHost) {
            var ipInt = firstHost
            while (ipInt <= lastHost) {
                val ipStr = intToBigEndianIpv4(ipInt)
                if (ipStr != localIp && ipStr != routerIp) {
                    hosts.add(ipStr)
                }
                ipInt++
            }
        }

        SubnetInfo(
            localIp = localIp,
            routerIp = routerIp,
            prefixLength = prefixLength,
            displayCidr = displayCidr,
            subnetKey = displayCidr,
            hostIps = hosts
        )
    }.getOrNull()

    fun scanSubnet(subnet: SubnetInfo): Flow<LanScanUpdate> = channelFlow {
        val stateMap = ConcurrentHashMap<String, MutableDeviceRecord>()
        val mapLock = Mutex()
        val scannedCount = AtomicInteger(0)
        val totalHosts = subnet.hostIps.size
        val discoveryActive = AtomicBoolean(true)

        suspend fun emitSnapshot(completed: Boolean = false) {
            val list = mapLock.withLock {
                stateMap.values.map { it.toImmutable(subnet) }
            }.sortedWith(
                compareByDescending<DiscoveredLanDevice> { it.isRouter }
                    .thenByDescending { it.isThisPhone }
                    .thenBy { ipv4ToUnsignedLong(it.ipAddress) }
            )
            trySend(
                LanScanUpdate(
                    subnet = subnet,
                    scannedHosts = scannedCount.get().coerceAtMost(totalHosts),
                    totalHosts = totalHosts,
                    isListeningDiscovery = discoveryActive.get() && !completed,
                    isCompleted = completed,
                    devices = list
                )
            )
        }

        suspend fun mergeFinding(
            ip: String,
            name: String? = null,
            mdnsService: String? = null,
            ssdpInfo: String? = null,
            openPorts: Set<Int> = emptySet(),
            responseTimeMs: Long? = null,
            source: DiscoverySource,
            isThisPhone: Boolean = ip == subnet.localIp,
            isRouter: Boolean = ip == subnet.routerIp
        ) {
            if (!isPrivateIpv4(ip)) return
            mapLock.withLock {
                val rec = stateMap.getOrPut(ip) { MutableDeviceRecord(ip) }
                if (isThisPhone) rec.isThisPhone = true
                if (isRouter) rec.isRouter = true
                rec.sources.add(source)
                rec.openPorts.addAll(openPorts)
                if (!mdnsService.isNullOrBlank()) rec.mdnsServices.add(mdnsService)
                if (!ssdpInfo.isNullOrBlank() && rec.ssdpInfo.isNullOrBlank()) {
                    rec.ssdpInfo = ssdpInfo
                }
                if (responseTimeMs != null) {
                    val existing = rec.responseTimeMs
                    if (existing == null || responseTimeMs < existing) {
                        rec.responseTimeMs = responseTimeMs
                    }
                }
                val cleanName = cleanDiscoveredName(name, ip)
                if (cleanName != null) {
                    // Prefer friendly mDNS / SSDP names over generic reverse-DNS
                    val shouldReplace = rec.detectedName.isNullOrBlank() ||
                        (source == DiscoverySource.MDNS || source == DiscoverySource.SSDP || source == DiscoverySource.SELF)
                    if (shouldReplace) {
                        rec.detectedName = cleanName
                    }
                }
            }
        }

        // 1. Seed this phone immediately
        val phoneModel = listOfNotNull(
            Build.MANUFACTURER?.takeIf { it.isNotBlank() },
            Build.MODEL?.takeIf { it.isNotBlank() }
        ).distinctBy { it.lowercase() }.joinToString(" ").ifBlank { null }

        mergeFinding(
            ip = subnet.localIp,
            name = phoneModel,
            responseTimeMs = 0L,
            source = DiscoverySource.SELF,
            isThisPhone = true
        )

        // Seed router immediately if known (will get updated with real RTT during scan)
        if (subnet.routerIp != null) {
            mergeFinding(
                ip = subnet.routerIp,
                source = DiscoverySource.GATEWAY,
                isRouter = true
            )
        }
        emitSnapshot(completed = false)

        // Acquire multicast lock for mDNS & SSDP
        val multicastLock = runCatching {
            wifiManager?.createMulticastLock("pspeed_lan_scan")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        try {
            coroutineScope {
                // 2. Concurrent mDNS discovery job
                val mdnsJob = launch(Dispatchers.IO) {
                    runMdnsDiscovery(
                        durationMs = 5_500L,
                        onServiceFound = { ip, serviceName, serviceType ->
                            launch {
                                mergeFinding(
                                    ip = ip,
                                    name = serviceName,
                                    mdnsService = serviceType,
                                    source = DiscoverySource.MDNS
                                )
                                emitSnapshot(completed = false)
                            }
                        }
                    )
                }

                // 3. Concurrent SSDP discovery job
                val ssdpJob = launch(Dispatchers.IO) {
                    runSsdpDiscovery(
                        durationMs = 4_000L,
                        onDeviceFound = { ip, friendlyName, serverHeader, rttMs ->
                            launch {
                                mergeFinding(
                                    ip = ip,
                                    name = friendlyName,
                                    ssdpInfo = serverHeader,
                                    responseTimeMs = rttMs,
                                    source = DiscoverySource.SSDP
                                )
                                emitSnapshot(completed = false)
                            }
                        }
                    )
                }

                // 4. Bounded parallel Ping + TCP subnet sweep
                val semaphore = Semaphore(32)
                val probeJobs = subnet.hostIps.map { ip ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            if (!currentCoroutineContext().isActive) return@withPermit
                            val probe = probeHostLiveness(ip)
                            if (probe.alive) {
                                val fingerprint = fingerprintLiveHost(ip)
                                mergeFinding(
                                    ip = ip,
                                    name = fingerprint.hostName,
                                    openPorts = fingerprint.openPorts + probe.openPorts,
                                    responseTimeMs = probe.rttMs,
                                    source = probe.source
                                )
                            }
                            val done = scannedCount.incrementAndGet()
                            if (probe.alive || done % 8 == 0 || done == totalHosts) {
                                emitSnapshot(completed = false)
                            }
                        }
                    }
                }

                probeJobs.awaitAll()
                // Wait briefly for mDNS & SSDP to wrap up if still running
                mdnsJob.join()
                ssdpJob.join()

                // Measure RTT & fingerprint any device discovered purely via mDNS/SSDP
                val passiveOnlyIps = mapLock.withLock {
                    stateMap.values
                        .filter { !it.isThisPhone && it.responseTimeMs == null }
                        .map { it.ipAddress }
                }
                if (passiveOnlyIps.isNotEmpty()) {
                    passiveOnlyIps.map { ip ->
                        async(Dispatchers.IO) {
                            val probe = probeHostLiveness(ip)
                            val fingerprint = fingerprintLiveHost(ip)
                            mergeFinding(
                                ip = ip,
                                name = fingerprint.hostName,
                                openPorts = fingerprint.openPorts + probe.openPorts,
                                responseTimeMs = probe.rttMs,
                                source = if (probe.alive) probe.source else DiscoverySource.PING
                            )
                        }
                    }.awaitAll()
                }

                discoveryActive.set(false)
                emitSnapshot(completed = true)
            }
        } finally {
            discoveryActive.set(false)
            runCatching {
                if (multicastLock?.isHeld == true) {
                    multicastLock.release()
                }
            }
        }

        awaitClose { /* All child coroutines and locks cleaned up in finally */ }
    }.flowOn(Dispatchers.IO)

    private data class HostLivenessResult(
        val alive: Boolean,
        val rttMs: Long? = null,
        val openPorts: Set<Int> = emptySet(),
        val source: DiscoverySource = DiscoverySource.PING
    )

    private fun probeHostLiveness(ip: String): HostLivenessResult {
        // 1. Ping via InetAddress.isReachable (ICMP echo / TCP port 7)
        val pingStart = SystemClock.elapsedRealtime()
        val reachable = runCatching {
            InetAddress.getByName(ip).isReachable(280)
        }.getOrDefault(false)
        if (reachable) {
            val rtt = (SystemClock.elapsedRealtime() - pingStart).coerceAtLeast(1L)
            return HostLivenessResult(
                alive = true,
                rttMs = rtt,
                source = DiscoverySource.PING
            )
        }

        // 2. Fast TCP connect / RST probes on ports common across routers, phones, PCs, TVs
        val quickPorts = intArrayOf(80, 443, 62078, 8008)
        for (port in quickPorts) {
            val tcpStart = SystemClock.elapsedRealtime()
            val tcpOutcome = checkTcpPort(ip, port, timeoutMs = 220)
            val rtt = (SystemClock.elapsedRealtime() - tcpStart).coerceAtLeast(1L)
            when (tcpOutcome) {
                TcpProbeOutcome.OPEN -> return HostLivenessResult(
                    alive = true,
                    rttMs = rtt,
                    openPorts = setOf(port),
                    source = DiscoverySource.TCP
                )
                TcpProbeOutcome.REFUSED -> {
                    // TCP RST received: host is definitely alive on the LAN!
                    return HostLivenessResult(
                        alive = true,
                        rttMs = rtt,
                        openPorts = emptySet(),
                        source = DiscoverySource.TCP
                    )
                }
                TcpProbeOutcome.UNREACHABLE -> { /* try next port */ }
            }
        }
        return HostLivenessResult(alive = false)
    }

    private data class HostFingerprint(
        val hostName: String?,
        val openPorts: Set<Int>
    )

    private suspend fun fingerprintLiveHost(ip: String): HostFingerprint = coroutineScope {
        val fingerprintPorts = listOf(80, 443, 53, 22, 445, 548, 62078, 8008, 8009, 554, 9100, 8080, 3389, 7000)
        val portChecks = fingerprintPorts.map { port ->
            async(Dispatchers.IO) {
                if (checkTcpPort(ip, port, timeoutMs = 190) == TcpProbeOutcome.OPEN) port else null
            }
        }
        val reverseDns = async(Dispatchers.IO) {
            withTimeoutOrNull(450L) {
                runCatching {
                    val host = InetAddress.getByName(ip).canonicalHostName
                    cleanDiscoveredName(host, ip)
                }.getOrNull()
            }
        }
        val open = portChecks.awaitAll().filterNotNull().toSet()
        val hostName = reverseDns.await()
        HostFingerprint(hostName = hostName, openPorts = open)
    }

    private enum class TcpProbeOutcome { OPEN, REFUSED, UNREACHABLE }

    private fun checkTcpPort(ip: String, port: Int, timeoutMs: Int): TcpProbeOutcome {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
            }
            TcpProbeOutcome.OPEN
        } catch (e: ConnectException) {
            val msg = e.message?.lowercase().orEmpty()
            if (msg.contains("refused") || msg.contains("econnrefused")) {
                TcpProbeOutcome.REFUSED
            } else {
                TcpProbeOutcome.UNREACHABLE
            }
        } catch (_: SocketTimeoutException) {
            TcpProbeOutcome.UNREACHABLE
        } catch (_: Exception) {
            TcpProbeOutcome.UNREACHABLE
        }
    }

    private suspend fun runMdnsDiscovery(
        durationMs: Long,
        onServiceFound: (ip: String, serviceName: String, serviceType: String) -> Unit
    ) {
        val manager = nsdManager ?: return
        val serviceTypes = listOf(
            "_http._tcp.",
            "_airplay._tcp.",
            "_raop._tcp.",
            "_googlecast._tcp.",
            "_androidtvremote2._tcp.",
            "_ipp._tcp.",
            "_printer._tcp.",
            "_smb._tcp.",
            "_afpovertcp._tcp.",
            "_ssh._tcp.",
            "_hap._tcp.",
            "_companion-link._tcp.",
            "_spotify-connect._tcp."
        )

        val activeListeners = mutableListOf<NsdManager.DiscoveryListener>()
        val api34Callbacks = mutableListOf<Any>()
        val executor = Executors.newSingleThreadExecutor()
        val legacyResolveMutex = Mutex()
        val scope = kotlinx.coroutines.CoroutineScope(currentCoroutineContext())

        try {
            for (serviceType in serviceTypes) {
                if (!currentCoroutineContext().isActive) break
                val listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(regType: String?) {}
                    override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {}
                    override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
                    override fun onDiscoveryStopped(serviceType: String?) {}
                    override fun onServiceLost(serviceInfo: NsdServiceInfo?) {}

                    override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                        val info = serviceInfo ?: return
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            val cb = object : NsdManager.ServiceInfoCallback {
                                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}
                                override fun onServiceLost() {}
                                override fun onServiceInfoCallbackUnregistered() {}
                                override fun onServiceUpdated(updated: NsdServiceInfo) {
                                    val ipv4 = updated.hostAddresses
                                        .filterIsInstance<Inet4Address>()
                                        .firstOrNull { !it.isLoopbackAddress }
                                        ?.hostAddress ?: return
                                    val cleanName = updated.serviceName.orEmpty().trim()
                                    onServiceFound(ipv4, cleanName, updated.serviceType ?: serviceType)
                                }
                            }
                            synchronized(api34Callbacks) { api34Callbacks.add(cb) }
                            runCatching {
                                manager.registerServiceInfoCallback(info, executor, cb)
                            }
                        } else {
                            scope.launch(Dispatchers.IO) {
                                legacyResolveMutex.withLock {
                                    resolveLegacyService(manager, info)?.let { resolved ->
                                        @Suppress("DEPRECATION")
                                        val host = resolved.host as? Inet4Address
                                        val ipv4 = host?.hostAddress
                                        if (ipv4 != null && !host.isLoopbackAddress) {
                                            onServiceFound(
                                                ipv4,
                                                resolved.serviceName.orEmpty().trim(),
                                                resolved.serviceType ?: serviceType
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                val started = runCatching {
                    manager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
                    true
                }.getOrDefault(false)
                if (started) {
                    activeListeners.add(listener)
                }
            }

            delay(durationMs)
        } finally {
            for (listener in activeListeners) {
                runCatching { manager.stopServiceDiscovery(listener) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                synchronized(api34Callbacks) {
                    for (cb in api34Callbacks) {
                        if (cb is NsdManager.ServiceInfoCallback) {
                            runCatching { manager.unregisterServiceInfoCallback(cb) }
                        }
                    }
                    api34Callbacks.clear()
                }
            }
            runCatching { executor.shutdownNow() }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolveLegacyService(
        manager: NsdManager,
        serviceInfo: NsdServiceInfo
    ): NsdServiceInfo? = withTimeoutOrNull(1_200L) {
        val deferred = CompletableDeferred<NsdServiceInfo?>()
        val listener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo?, errorCode: Int) {
                deferred.complete(null)
            }

            override fun onServiceResolved(info: NsdServiceInfo?) {
                deferred.complete(info)
            }
        }
        val ok = runCatching {
            manager.resolveService(serviceInfo, listener)
            true
        }.getOrDefault(false)
        if (!ok) return@withTimeoutOrNull null
        deferred.await()
    }

    private suspend fun runSsdpDiscovery(
        durationMs: Long,
        onDeviceFound: (ip: String, friendlyName: String?, serverHeader: String?, rttMs: Long) -> Unit
    ) {
        val socket = runCatching { DatagramSocket() }.getOrNull() ?: return
        val seenLocations = ConcurrentHashMap.newKeySet<String>()
        val scope = kotlinx.coroutines.CoroutineScope(currentCoroutineContext())

        try {
            socket.soTimeout = 450
            socket.broadcast = true
            val multicastAddr = InetAddress.getByName("239.255.255.250")
            val sendStart = SystemClock.elapsedRealtime()

            fun sendMSearch(st: String) {
                val payload = buildString {
                    append("M-SEARCH * HTTP/1.1\r\n")
                    append("HOST: 239.255.255.250:1900\r\n")
                    append("MAN: \"ssdp:discover\"\r\n")
                    append("MX: 2\r\n")
                    append("ST: $st\r\n\r\n")
                }.toByteArray(Charsets.UTF_8)
                runCatching {
                    socket.send(DatagramPacket(payload, payload.size, multicastAddr, 1900))
                }
            }

            sendMSearch("ssdp:all")
            sendMSearch("upnp:rootdevice")

            val buffer = ByteArray(4096)
            val deadline = sendStart + durationMs
            var resent = false

            while (currentCoroutineContext().isActive && SystemClock.elapsedRealtime() < deadline) {
                val now = SystemClock.elapsedRealtime()
                if (!resent && now - sendStart > 1_200L) {
                    resent = true
                    sendMSearch("ssdp:all")
                }

                val packet = DatagramPacket(buffer, buffer.size)
                val received = try {
                    socket.receive(packet)
                    true
                } catch (_: SocketTimeoutException) {
                    false
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    break
                }

                if (!received) continue
                val senderIp = (packet.address as? Inet4Address)?.hostAddress ?: continue
                if (!isPrivateIpv4(senderIp)) continue

                val rtt = (SystemClock.elapsedRealtime() - sendStart).coerceIn(1L, 1_500L)
                val responseText = String(packet.data, 0, packet.length, Charsets.UTF_8)
                val headers = parseHttpHeaders(responseText)
                val serverHeader = headers["server"]
                val location = headers["location"]

                // Report immediately with SERVER header
                onDeviceFound(senderIp, null, serverHeader, rtt)

                // Safely fetch UPnP XML description ONLY if location host matches the exact LAN sender IP
                if (!location.isNullOrBlank() && seenLocations.add("$senderIp|$location")) {
                    scope.launch(Dispatchers.IO) {
                        val xmlName = fetchLocalSsdpFriendlyName(location, expectedHostIp = senderIp)
                        if (!xmlName.isNullOrBlank()) {
                            onDeviceFound(senderIp, xmlName, serverHeader, rtt)
                        }
                    }
                }
            }
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun parseHttpHeaders(raw: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        raw.lineSequence().forEach { line ->
            val idx = line.indexOf(':')
            if (idx > 0) {
                val key = line.substring(0, idx).trim().lowercase()
                val value = line.substring(idx + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    result[key] = value
                }
            }
        }
        return result
    }

    private fun fetchLocalSsdpFriendlyName(locationUrl: String, expectedHostIp: String): String? {
        return runCatching {
            val url = URL(locationUrl)
            if (!url.protocol.equals("http", ignoreCase = true)) return null
            if (url.host != expectedHostIp || !isPrivateIpv4(url.host)) return null

            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 1_200
                readTimeout = 1_200
                instanceFollowRedirects = false
                requestMethod = "GET"
            }
            try {
                if (conn.responseCode !in 200..299) return null
                val body = conn.inputStream.bufferedReader().use { reader ->
                    val chars = CharArray(8192)
                    val read = reader.read(chars)
                    if (read > 0) String(chars, 0, read) else ""
                }
                val friendly = extractXmlTag(body, "friendlyName")
                val model = extractXmlTag(body, "modelName")
                val manufacturer = extractXmlTag(body, "manufacturer")
                when {
                    !friendly.isNullOrBlank() -> friendly
                    !manufacturer.isNullOrBlank() && !model.isNullOrBlank() -> "$manufacturer $model"
                    !model.isNullOrBlank() -> model
                    else -> null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun extractXmlTag(xml: String, tag: String): String? {
        val regex = Regex("<$tag[^>]*>([^<]{1,80})</$tag>", RegexOption.IGNORE_CASE)
        return regex.find(xml)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    private class MutableDeviceRecord(val ipAddress: String) {
        var detectedName: String? = null
        val mdnsServices: MutableSet<String> = LinkedHashSet()
        var ssdpInfo: String? = null
        val openPorts: MutableSet<Int> = LinkedHashSet()
        var responseTimeMs: Long? = null
        var isThisPhone: Boolean = false
        var isRouter: Boolean = false
        val sources: MutableSet<DiscoverySource> = LinkedHashSet()

        fun toImmutable(subnet: SubnetInfo): DiscoveredLanDevice {
            val type = inferDeviceType(
                isRouter = isRouter,
                isThisPhone = isThisPhone,
                detectedName = detectedName,
                mdnsServices = mdnsServices,
                ssdpInfo = ssdpInfo,
                openPorts = openPorts
            )
            return DiscoveredLanDevice(
                ipAddress = ipAddress,
                detectedName = detectedName,
                mdnsServices = mdnsServices.toSet(),
                ssdpInfo = ssdpInfo,
                openPorts = openPorts.toSet(),
                responseTimeMs = responseTimeMs,
                deviceType = type,
                isThisPhone = isThisPhone || ipAddress == subnet.localIp,
                isRouter = isRouter || ipAddress == subnet.routerIp,
                sources = sources.toSet()
            )
        }
    }

    companion object {
        fun inferDeviceType(
            isRouter: Boolean,
            isThisPhone: Boolean,
            detectedName: String?,
            mdnsServices: Set<String>,
            ssdpInfo: String?,
            openPorts: Set<Int>
        ): LanDeviceType {
            if (isRouter) return LanDeviceType.ROUTER
            if (isThisPhone) return LanDeviceType.PHONE

            val combinedText = buildString {
                if (!detectedName.isNullOrBlank()) append(detectedName).append(' ')
                if (!ssdpInfo.isNullOrBlank()) append(ssdpInfo).append(' ')
                mdnsServices.forEach { append(it).append(' ') }
            }.lowercase()

            val hasMdns = { token: String -> mdnsServices.any { it.lowercase().contains(token) } }

            // Printer
            if (hasMdns("_ipp") || hasMdns("_printer") || 9100 in openPorts ||
                listOf("printer", "epson", "canon", "brother", "laserjet", "deskjet", "officejet", "xerox")
                    .any { combinedText.contains(it) }
            ) {
                return LanDeviceType.PRINTER
            }

            // TV / Media Streamer
            if (hasMdns("_googlecast") || hasMdns("_airplay") || hasMdns("_raop") ||
                hasMdns("_androidtvremote2") || hasMdns("_spotify-connect") ||
                8008 in openPorts || 8009 in openPorts || 7000 in openPorts ||
                listOf(
                    "chromecast", "apple tv", "appletv", "roku", "fire tv", "firetv",
                    "bravia", "webos", "tizen", "smarttv", "android tv", "shield",
                    "sonos", "homepod", "nest hub", "mediarenderer", "samsung tv", "lg tv"
                ).any { combinedText.contains(it) }
            ) {
                return LanDeviceType.TV_MEDIA
            }

            // Game Console
            if (listOf("playstation", "ps4", "ps5", "xbox", "nintendo", "steamdeck")
                    .any { combinedText.contains(it) }
            ) {
                return LanDeviceType.GAME_CONSOLE
            }

            // Smart Home / IoT
            if (hasMdns("_hap") ||
                listOf(
                    "hue", "philips", "nest", "ring", "tuya", "esp_", "espressif",
                    "shelly", "sonoff", "camera", "ipcam", "thermostat", "yeelight",
                    "wemo", "alexa", "echo", "smartplug", "homekit", "matter"
                ).any { combinedText.contains(it) }
            ) {
                return LanDeviceType.SMART_HOME
            }

            // Phone / Tablet
            if (62078 in openPorts || hasMdns("_companion-link") ||
                listOf(
                    "iphone", "ipad", "galaxy", "pixel", "oneplus", "xiaomi",
                    "redmi", "poco", "huawei", "oppo", "realme", "vivo", "android", "phone"
                ).any { combinedText.contains(it) }
            ) {
                return LanDeviceType.PHONE
            }

            // Computer / Laptop
            if (hasMdns("_smb") || hasMdns("_afpovertcp") || hasMdns("_ssh") ||
                22 in openPorts || 445 in openPorts || 548 in openPorts || 3389 in openPorts ||
                listOf(
                    "macbook", "imac", "mac-mini", "mac studio", "desktop", "laptop",
                    "windows", "ubuntu", "linux", "thinkpad", "surface", "workstation", "pc"
                ).any { combinedText.contains(it) }
            ) {
                return LanDeviceType.COMPUTER
            }

            // Secondary Router / Access Point / Mesh node
            if ((53 in openPorts && (80 in openPorts || 443 in openPorts)) ||
                listOf(
                    "router", "gateway", "openwrt", "mikrotik", "ubiquiti", "unifi",
                    "tp-link", "tplink", "netgear", "asus", "linksys", "fritz", "eero", "deco", "orbi"
                ).any { combinedText.contains(it) }
            ) {
                return LanDeviceType.ROUTER
            }

            return LanDeviceType.UNKNOWN
        }

        private fun cleanDiscoveredName(raw: String?, ip: String): String? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim().trimEnd('.')
            if (trimmed.isBlank() || trimmed == ip) return null
            // Strip common mDNS ".local" or ".lan" suffix for cleaner display
            return trimmed
                .removeSuffix(".local")
                .removeSuffix(".lan")
                .removeSuffix(".home")
                .trim()
                .takeIf { it.isNotBlank() && it != ip }
        }

        fun isPrivateIpv4(ip: String): Boolean {
            val parts = ip.split('.')
            if (parts.size != 4) return false
            val a = parts[0].toIntOrNull() ?: return false
            val b = parts[1].toIntOrNull() ?: return false
            val c = parts[2].toIntOrNull() ?: return false
            val d = parts[3].toIntOrNull() ?: return false
            if (a !in 0..255 || b !in 0..255 || c !in 0..255 || d !in 0..255) return false
            return when {
                a == 10 -> true
                a == 172 && b in 16..31 -> true
                a == 192 && b == 168 -> true
                else -> false
            }
        }

        private fun ipv4ToInt(ip: String): Int? {
            val parts = ip.split('.')
            if (parts.size != 4) return null
            var result = 0
            for (part in parts) {
                val octet = part.toIntOrNull() ?: return null
                if (octet !in 0..255) return null
                result = (result shl 8) or octet
            }
            return result
        }

        fun ipv4ToUnsignedLong(ip: String): Long {
            val i = ipv4ToInt(ip) ?: return Long.MAX_VALUE
            return i.toLong() and 0xFFFFFFFFL
        }

        private fun intToBigEndianIpv4(value: Int): String {
            return "${(value ushr 24) and 0xFF}.${(value ushr 16) and 0xFF}.${(value ushr 8) and 0xFF}.${value and 0xFF}"
        }

        private fun intToLittleEndianIpv4(value: Int): String {
            return "${value and 0xFF}.${(value ushr 8) and 0xFF}.${(value ushr 16) and 0xFF}.${(value ushr 24) and 0xFF}"
        }
    }
}
