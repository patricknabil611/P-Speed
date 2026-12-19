package com.example.core.network

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityNr
import android.telephony.CellIdentityWcdma
import android.telephony.CellInfo
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.example.domain.model.NetworkSnapshot
import com.example.domain.model.NetworkType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class NetworkMonitor(context: Context) {

    private val appContext: Context = context.applicationContext

    private val connectivityManager: ConnectivityManager? by lazy {
        runCatching {
            appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        }.getOrNull()
    }
    private val wifiManager: WifiManager? by lazy {
        runCatching {
            appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        }.getOrNull()
    }
    private val baseTelephonyManager: TelephonyManager? by lazy {
        runCatching {
            appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        }.getOrNull()
    }
    private val locationManager: LocationManager? by lazy {
        runCatching {
            appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        }.getOrNull()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Safe default without doing synchronous hardware/IPC reads on the main thread during construction
    private val _snapshot = MutableStateFlow(NetworkSnapshot())
    val snapshot: StateFlow<NetworkSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var registered = false

    @Volatile
    private var latestDisplayInfo: TelephonyDisplayInfo? = null

    @Volatile
    private var latestSignalStrength: SignalStrength? = null

    @Volatile
    private var registeredTelephonySubId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID

    @Volatile
    private var registeredWithPhoneState: Boolean = false

    @Volatile
    private var registeredTelephonyManager: TelephonyManager? = null

    private var telephonyCallbackApi31: Any? = null

    @Suppress("DEPRECATION")
    private var legacyPhoneStateListener: PhoneStateListener? = null

    private val throttleLock = Any()
    @Volatile
    private var lastEmitElapsedMs: Long = 0L
    private var pendingThrottleJob: Job? = null

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            scheduleThrottledRefresh()
        }

        override fun onLost(network: Network) {
            scheduleThrottledRefresh()
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            scheduleThrottledRefresh()
        }
    }

    fun start() {
        refreshImmediate()
        if (registered) return
        val cm = connectivityManager ?: return
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, networkCallback)
            registered = true
        }
        scope.launch {
            ensureTelephonyListenerRegistered()
        }
    }

    fun stop() {
        pendingThrottleJob?.cancel()
        pendingThrottleJob = null
        unregisterTelephonyListener()
        if (!registered) return
        val cm = connectivityManager
        runCatching {
            cm?.unregisterNetworkCallback(networkCallback)
        }
        registered = false
    }

    /**
     * Explicit user or lifecycle refresh — updates immediately and re-binds telephony listeners
     * if permissions or the default data SIM changed.
     */
    fun refresh() {
        refreshImmediate()
    }

    private fun refreshImmediate() {
        scope.launch {
            ensureTelephonyListenerRegistered()
            lastEmitElapsedMs = SystemClock.elapsedRealtime()
            _snapshot.value = readCurrentSnapshotSafely()
        }
    }

    /**
     * Throttles automatic signal/network callback updates so snapshots update on change,
     * never more than once per second.
     */
    private fun scheduleThrottledRefresh() {
        val now = SystemClock.elapsedRealtime()
        synchronized(throttleLock) {
            val elapsed = now - lastEmitElapsedMs
            if (elapsed >= SignalAndLocationMetrics.SIGNAL_UPDATE_MIN_INTERVAL_MS) {
                lastEmitElapsedMs = now
                pendingThrottleJob?.cancel()
                pendingThrottleJob = null
                scope.launch {
                    ensureTelephonyListenerRegistered()
                    _snapshot.value = readCurrentSnapshotSafely()
                }
            } else if (pendingThrottleJob?.isActive != true) {
                val waitMs = (SignalAndLocationMetrics.SIGNAL_UPDATE_MIN_INTERVAL_MS - elapsed)
                    .coerceAtLeast(50L)
                pendingThrottleJob = scope.launch {
                    delay(waitMs)
                    synchronized(throttleLock) {
                        lastEmitElapsedMs = SystemClock.elapsedRealtime()
                        pendingThrottleJob = null
                    }
                    ensureTelephonyListenerRegistered()
                    _snapshot.value = readCurrentSnapshotSafely()
                }
            }
        }
    }

    private fun resolveDataSubscriptionId(): Int {
        return runCatching {
            SubscriptionManager.getDefaultDataSubscriptionId()
        }.getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
    }

    private fun resolveActiveDataTelephonyManager(): Pair<TelephonyManager?, Int> {
        val base = baseTelephonyManager ?: return null to SubscriptionManager.INVALID_SUBSCRIPTION_ID
        val subId = resolveDataSubscriptionId()
        val activeTm = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            runCatching { base.createForSubscriptionId(subId) }.getOrDefault(base)
        } else {
            base
        }
        return activeTm to subId
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun ensureTelephonyListenerRegistered() {
        val (tm, subId) = resolveActiveDataTelephonyManager()
        if (tm == null) return
        val hasPhoneState = hasPhoneStatePermission()

        val alreadyBound = (telephonyCallbackApi31 != null || legacyPhoneStateListener != null) &&
            registeredTelephonySubId == subId &&
            registeredWithPhoneState == hasPhoneState

        if (alreadyBound) return

        unregisterTelephonyListener()

        registeredTelephonyManager = tm
        registeredTelephonySubId = subId
        registeredWithPhoneState = hasPhoneState

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val callback = if (hasPhoneState) {
                object : TelephonyCallback(),
                    TelephonyCallback.SignalStrengthsListener,
                    TelephonyCallback.DisplayInfoListener,
                    TelephonyCallback.ActiveDataSubscriptionIdListener {
                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                        latestSignalStrength = signalStrength
                        scheduleThrottledRefresh()
                    }

                    override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
                        latestDisplayInfo = telephonyDisplayInfo
                        scheduleThrottledRefresh()
                    }

                    override fun onActiveDataSubscriptionIdChanged(newSubId: Int) {
                        latestDisplayInfo = null
                        latestSignalStrength = null
                        scheduleThrottledRefresh()
                    }
                }
            } else {
                object : TelephonyCallback(),
                    TelephonyCallback.SignalStrengthsListener,
                    TelephonyCallback.ActiveDataSubscriptionIdListener {
                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                        latestSignalStrength = signalStrength
                        scheduleThrottledRefresh()
                    }

                    override fun onActiveDataSubscriptionIdChanged(newSubId: Int) {
                        latestDisplayInfo = null
                        latestSignalStrength = null
                        scheduleThrottledRefresh()
                    }
                }
            }
            runCatching {
                tm.registerTelephonyCallback(appContext.mainExecutor, callback)
                telephonyCallbackApi31 = callback
            }
        } else {
            val listener = object : PhoneStateListener() {
                override fun onSignalStrengthsChanged(signalStrength: SignalStrength?) {
                    if (signalStrength != null) {
                        latestSignalStrength = signalStrength
                        scheduleThrottledRefresh()
                    }
                }

                override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
                    latestDisplayInfo = telephonyDisplayInfo
                    scheduleThrottledRefresh()
                }

                override fun onActiveDataSubscriptionIdChanged(newSubId: Int) {
                    latestDisplayInfo = null
                    latestSignalStrength = null
                    scheduleThrottledRefresh()
                }
            }
            var events = PhoneStateListener.LISTEN_SIGNAL_STRENGTHS or
                PhoneStateListener.LISTEN_ACTIVE_DATA_SUBSCRIPTION_ID_CHANGE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasPhoneState) {
                events = events or PhoneStateListener.LISTEN_DISPLAY_INFO_CHANGED
            }
            runCatching {
                tm.listen(listener, events)
                legacyPhoneStateListener = listener
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun unregisterTelephonyListener() {
        val tm = registeredTelephonyManager ?: baseTelephonyManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = telephonyCallbackApi31 as? TelephonyCallback
            if (cb != null) {
                runCatching { tm?.unregisterTelephonyCallback(cb) }
            }
            telephonyCallbackApi31 = null
        } else {
            legacyPhoneStateListener?.let { listener ->
                runCatching { tm?.listen(listener, PhoneStateListener.LISTEN_NONE) }
            }
            legacyPhoneStateListener = null
        }
        registeredTelephonyManager = null
        registeredTelephonySubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }

    private fun readCurrentSnapshotSafely(): NetworkSnapshot {
        return runCatching { readCurrentSnapshot() }
            .getOrElse { NetworkSnapshot(type = NetworkType.OFFLINE, isConnected = false) }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun readCurrentSnapshot(): NetworkSnapshot {
        val cm = connectivityManager
            ?: return NetworkSnapshot(type = NetworkType.OFFLINE, isConnected = false)

        val activeNetwork = runCatching { cm.activeNetwork }.getOrNull()
            ?: return NetworkSnapshot(type = NetworkType.OFFLINE, isConnected = false)

        val caps = runCatching { cm.getNetworkCapabilities(activeNetwork) }.getOrNull()
            ?: return NetworkSnapshot(type = NetworkType.OFFLINE, isConnected = false)

        val hasInternet = runCatching {
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
        if (!hasInternet) {
            return NetworkSnapshot(type = NetworkType.OFFLINE, isConnected = false)
        }

        val handle = runCatching { activeNetwork.networkHandle }.getOrDefault(-1L)

        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                readWifiSnapshot(caps, handle)
            }

            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
                readCellularSnapshot(handle)
            }

            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> {
                NetworkSnapshot(
                    type = NetworkType.ETHERNET,
                    operatorOrSsid = "Ethernet",
                    signalDbm = null,
                    signalLevel = 4,
                    isConnected = true,
                    networkHandle = handle
                )
            }

            else -> {
                NetworkSnapshot(
                    type = NetworkType.MOBILE,
                    operatorOrSsid = "",
                    isConnected = true,
                    networkHandle = handle
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun readWifiSnapshot(caps: NetworkCapabilities, handle: Long): NetworkSnapshot {
        val hasLocation = hasLocationPermission()
        val locationEnabled = isLocationServicesEnabled()

        // Read WifiInfo for real RSSI, frequency, channel, and link speed (never fake values)
        val transportWifi = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                caps.transportInfo as? WifiInfo
            } else null
        }.getOrNull()
        val wifiInfo = transportWifi ?: runCatching { wifiManager?.connectionInfo }.getOrNull()

        val rawSsid = if (hasLocation && locationEnabled) {
            runCatching { wifiInfo?.ssid?.trim('"').orEmpty() }.getOrDefault("")
        } else {
            ""
        }
        val cleanSsid = if (rawSsid.isBlank() ||
            rawSsid.equals("<unknown ssid>", ignoreCase = true) ||
            rawSsid.equals("0x", ignoreCase = true)
        ) {
            ""
        } else {
            rawSsid
        }

        val capSignal = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                caps.signalStrength != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED
            ) {
                caps.signalStrength.takeIf { it in -126..-1 }
            } else null
        }.getOrNull()

        val rssi = runCatching {
            wifiInfo?.rssi?.takeIf { it in -126..-1 }
        }.getOrNull() ?: capSignal

        val frequencyMhz = runCatching {
            wifiInfo?.frequency?.takeIf { it > 0 }
        }.getOrNull()

        val bandAndChannel = SignalAndLocationMetrics.wifiFrequencyToBandAndChannel(frequencyMhz)
        val wifiBand = bandAndChannel?.first
        val wifiChannel = bandAndChannel?.second

        val linkSpeedMbps = runCatching {
            val primary = wifiInfo?.linkSpeed?.takeIf { it > 0 }
            if (primary != null) {
                primary
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                wifiInfo?.rxLinkSpeedMbps?.takeIf { it > 0 }
                    ?: wifiInfo?.txLinkSpeedMbps?.takeIf { it > 0 }
            } else {
                null
            }
        }.getOrNull()

        val bandSummary = when {
            wifiBand != null && wifiChannel != null -> "$wifiBand • Ch $wifiChannel"
            wifiBand != null -> wifiBand
            else -> null
        }

        val level = rssi?.let { dbm ->
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    wifiManager?.calculateSignalLevel(dbm)?.coerceIn(0, 4) ?: -1
                } else {
                    WifiManager.calculateSignalLevel(dbm, 5)
                }
            }.getOrDefault(-1)
        } ?: -1

        val ssidHidden = cleanSsid.isBlank() && (!hasLocation || !locationEnabled)

        return NetworkSnapshot(
            type = NetworkType.WIFI,
            operatorOrSsid = cleanSsid,
            needsLocationForSsid = cleanSsid.isBlank() && !hasLocation,
            needsLocationEnabledForSsid = cleanSsid.isBlank() && hasLocation && !locationEnabled,
            wifiNameHidden = ssidHidden,
            signalDbm = rssi,
            signalLevel = level,
            bandOrChannel = bandSummary,
            wifiFrequencyMhz = frequencyMhz,
            wifiBand = wifiBand,
            wifiChannel = wifiChannel,
            wifiLinkSpeedMbps = linkSpeedMbps,
            isConnected = true,
            networkHandle = handle
        )
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun readCellularSnapshot(handle: Long): NetworkSnapshot {
        val hasPhoneState = hasPhoneStatePermission()
        val hasFineLocation = hasFineLocationPermission()
        val (tm, dataSubId) = resolveActiveDataTelephonyManager()

        val operator = runCatching {
            tm?.networkOperatorName?.takeIf { it.isNotBlank() }
                ?: tm?.simOperatorName?.takeIf { it.isNotBlank() }
                ?: ""
        }.getOrDefault("")

        val mobileType = detectCellularNetworkType(tm, hasPhoneState)

        // Use real live SignalStrength from the default data SIM
        val sigObj = latestSignalStrength ?: runCatching { tm?.signalStrength }.getOrNull()
        val level = runCatching { sigObj?.level?.takeIf { it in 0..4 } ?: -1 }.getOrDefault(-1)

        var lteRsrp: Int? = null
        var lteRsrq: Int? = null
        var lteSinr: Int? = null
        var nrSsRsrp: Int? = null
        var nrSsSinr: Int? = null
        var fallbackDbm: Int? = null

        val strengths = runCatching { sigObj?.cellSignalStrengths.orEmpty() }.getOrDefault(emptyList())
        for (cs in strengths) {
            when (cs) {
                is CellSignalStrengthNr -> {
                    val sRsrp = cs.ssRsrp.takeIf { it != CellInfo.UNAVAILABLE && it in -140..-44 }
                    val sSinr = cs.ssSinr.takeIf { it != CellInfo.UNAVAILABLE && it in -23..40 }
                    if (nrSsRsrp == null && sRsrp != null) nrSsRsrp = sRsrp
                    if (nrSsSinr == null && sSinr != null) nrSsSinr = sSinr
                }
                is CellSignalStrengthLte -> {
                    val rsrp = cs.rsrp.takeIf { it != CellInfo.UNAVAILABLE && it in -140..-43 }
                    val rsrq = cs.rsrq.takeIf { it != CellInfo.UNAVAILABLE && it in -34..3 }
                    val sinr = cs.rssnr.takeIf { it != CellInfo.UNAVAILABLE && it in -20..30 }
                    if (lteRsrp == null && rsrp != null) lteRsrp = rsrp
                    if (lteRsrq == null && rsrq != null) lteRsrq = rsrq
                    if (lteSinr == null && sinr != null) lteSinr = sinr
                }
                else -> {
                    if (fallbackDbm == null) {
                        fallbackDbm = cs.dbm.takeIf { it != CellInfo.UNAVAILABLE && it in -145..-30 }
                    }
                }
            }
        }

        // Read real band / channel from registered cell info when fine location is granted
        val bandOrChannel = if (hasFineLocation && tm != null) {
            readRegisteredBandOrChannel(tm, mobileType)
        } else {
            null
        }

        val primaryDbm = when (mobileType) {
            NetworkType.FIVE_G, NetworkType.FIVE_G_NSA -> nrSsRsrp ?: lteRsrp ?: fallbackDbm
            NetworkType.FOUR_G -> lteRsrp ?: fallbackDbm
            else -> fallbackDbm ?: lteRsrp ?: nrSsRsrp
        }

        return NetworkSnapshot(
            type = mobileType,
            operatorOrSsid = operator,
            needsPhoneStateForMobileDetail = !hasPhoneState,
            signalDbm = primaryDbm,
            signalLevel = level,
            lteRsrpDbm = lteRsrp,
            lteRsrqDb = lteRsrq,
            lteSinrDb = lteSinr,
            nrSsRsrpDbm = nrSsRsrp,
            nrSsSinrDb = nrSsSinr,
            bandOrChannel = bandOrChannel,
            activeDataSubId = dataSubId,
            isConnected = true,
            networkHandle = handle
        )
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun detectCellularNetworkType(tm: TelephonyManager?, hasPhoneState: Boolean): NetworkType {
        val displayInfo = latestDisplayInfo
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && displayInfo != null) {
            val baseType = displayInfo.networkType
            val overrideType = displayInfo.overrideNetworkType
            val overrideAdvanced = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED
            } else {
                0
            }
            return SignalAndLocationMetrics.classifyCellularNetworkType(
                baseNetworkType = baseType,
                overrideNetworkType = overrideType,
                networkTypeNr = TelephonyManager.NETWORK_TYPE_NR,
                networkTypeLte = TelephonyManager.NETWORK_TYPE_LTE,
                overrideNrNsa = TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA,
                overrideNrNsaMmwave = TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA_MMWAVE,
                overrideNrAdvanced = overrideAdvanced,
                is3g = is3gNetworkType(baseType)
            )
        }

        if (!hasPhoneState || tm == null) return NetworkType.MOBILE
        val dataType = runCatching { tm.dataNetworkType }.getOrDefault(TelephonyManager.NETWORK_TYPE_UNKNOWN)
        return when {
            dataType == TelephonyManager.NETWORK_TYPE_NR -> NetworkType.FIVE_G
            dataType == TelephonyManager.NETWORK_TYPE_LTE -> NetworkType.FOUR_G
            is3gNetworkType(dataType) -> NetworkType.THREE_G
            else -> NetworkType.MOBILE
        }
    }

    @SuppressLint("MissingPermission")
    private fun readRegisteredBandOrChannel(tm: TelephonyManager, mobileType: NetworkType): String? {
        val cells = runCatching { tm.allCellInfo.orEmpty() }.getOrDefault(emptyList())
        val registeredCells = cells.filter { it.isRegistered }
        if (registeredCells.isEmpty()) return null

        var nrLabel: String? = null
        var lteLabel: String? = null
        var wcdmaLabel: String? = null

        for (cell in registeredCells) {
            when (cell) {
                is CellInfoNr -> {
                    val id = cell.cellIdentity as? CellIdentityNr ?: continue
                    val band = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        id.bands.firstOrNull { it > 0 }?.let { "n$it" }
                    } else null
                    val nrarfcn = id.nrarfcn.takeIf { it != CellInfo.UNAVAILABLE && it > 0 }
                        ?.let { "NR-ARFCN $it" }
                    val formatted = listOfNotNull(band, nrarfcn).joinToString(" • ").ifBlank { null }
                    if (nrLabel == null && formatted != null) nrLabel = formatted
                }
                is CellInfoLte -> {
                    val id: CellIdentityLte = cell.cellIdentity
                    val band = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        id.bands.firstOrNull { it > 0 }?.let { "B$it" }
                    } else null
                    val earfcn = id.earfcn.takeIf { it != CellInfo.UNAVAILABLE && it > 0 }
                        ?.let { "EARFCN $it" }
                    val formatted = listOfNotNull(band, earfcn).joinToString(" • ").ifBlank { null }
                    if (lteLabel == null && formatted != null) lteLabel = formatted
                }
                is CellInfoWcdma -> {
                    val id: CellIdentityWcdma = cell.cellIdentity
                    val uarfcn = id.uarfcn.takeIf { it != CellInfo.UNAVAILABLE && it > 0 }
                        ?.let { "UARFCN $it" }
                    if (wcdmaLabel == null && uarfcn != null) wcdmaLabel = uarfcn
                }
            }
        }

        return when (mobileType) {
            NetworkType.FIVE_G -> nrLabel ?: lteLabel
            NetworkType.FIVE_G_NSA -> nrLabel ?: lteLabel
            NetworkType.FOUR_G -> lteLabel
            NetworkType.THREE_G -> wcdmaLabel
            else -> nrLabel ?: lteLabel ?: wcdmaLabel
        }
    }

    @Suppress("DEPRECATION")
    private fun is3gNetworkType(type: Int): Boolean = when (type) {
        TelephonyManager.NETWORK_TYPE_UMTS,
        TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA,
        TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_HSPAP,
        TelephonyManager.NETWORK_TYPE_EVDO_0,
        TelephonyManager.NETWORK_TYPE_EVDO_A,
        TelephonyManager.NETWORK_TYPE_EVDO_B -> true
        else -> false
    }

    private fun hasLocationPermission(): Boolean {
        return runCatching {
            val fine = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            val coarse = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            fine || coarse
        }.getOrDefault(false)
    }

    private fun hasFineLocationPermission(): Boolean {
        return runCatching {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    private fun isLocationServicesEnabled(): Boolean {
        val lm = locationManager ?: return false
        return runCatching { LocationManagerCompat.isLocationEnabled(lm) }.getOrDefault(false)
    }

    private fun hasPhoneStatePermission(): Boolean {
        return runCatching {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.READ_PHONE_STATE
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }
}
