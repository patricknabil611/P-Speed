package com.example.core.coverage

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.core.location.LocationHelper.Companion.toValidatedOrNull
import com.example.core.network.SignalAndLocationMetrics
import com.example.data.local.CoverageReadingEntity
import com.example.data.local.PSpeedDatabase
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that records real cellular coverage readings using the Fused Location Provider
 * (high accuracy, <= 30s old, <= 50m accuracy) and default data SIM telephony APIs (including
 * 5G NSA via TelephonyDisplayInfo, real RSRP/SS-RSRP, signal quality, band/channel, and accuracy),
 * strictly until the user taps Stop in the app or notification.
 */
class CoverageRecordingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var fusedLocationClient: FusedLocationProviderClient? = null
    private var baseTelephonyManager: TelephonyManager? = null
    private var activeTelephonyManager: TelephonyManager? = null
    private var notificationManager: NotificationManager? = null

    private var fusedLocationCallback: LocationCallback? = null
    private var telephonyCallbackApi31: Any? = null

    @Suppress("DEPRECATION")
    private var legacyPhoneStateListener: PhoneStateListener? = null

    @Volatile
    private var latestDisplayInfo: TelephonyDisplayInfo? = null

    @Volatile
    private var latestSignalStrength: SignalStrength? = null

    @Volatile
    private var lastSavedElapsedMs: Long = 0L

    @Volatile
    private var sessionCount: Int = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        baseTelephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopRecordingAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                if (!hasLocationPermission()) {
                    CoverageRecordingStateHolder.reset()
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!promoteToForeground()) {
                    CoverageRecordingStateHolder.reset()
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!CoverageRecordingStateHolder.status.value.isRecording) {
                    sessionCount = 0
                    lastSavedElapsedMs = 0L
                    CoverageRecordingStateHolder.update {
                        RecordingSessionStatus(isRecording = true, sessionCount = 0)
                    }
                    registerTelephonyListeners()
                    registerFusedLocationUpdates()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteToForeground(): Boolean {
        return try {
            val notification = buildNotification(
                count = sessionCount,
                networkLabel = null,
                signalDbm = null
            )
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                } else {
                    0
                }
            )
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun resolveDataTelephonyManager(): TelephonyManager? {
        val base = baseTelephonyManager ?: return null
        val subId = runCatching {
            SubscriptionManager.getDefaultDataSubscriptionId()
        }.getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        return if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            runCatching { base.createForSubscriptionId(subId) }.getOrDefault(base)
        } else {
            base
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun registerTelephonyListeners() {
        unregisterTelephonyOnly()
        val tm = resolveDataTelephonyManager() ?: return
        activeTelephonyManager = tm

        val hasPhoneState = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        latestSignalStrength = runCatching { tm.signalStrength }.getOrNull()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val callback = if (hasPhoneState) {
                object : TelephonyCallback(),
                    TelephonyCallback.DisplayInfoListener,
                    TelephonyCallback.SignalStrengthsListener,
                    TelephonyCallback.ActiveDataSubscriptionIdListener {
                    override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
                        latestDisplayInfo = telephonyDisplayInfo
                    }

                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                        latestSignalStrength = signalStrength
                    }

                    override fun onActiveDataSubscriptionIdChanged(subId: Int) {
                        latestDisplayInfo = null
                        latestSignalStrength = null
                        registerTelephonyListeners()
                    }
                }
            } else {
                object : TelephonyCallback(),
                    TelephonyCallback.SignalStrengthsListener,
                    TelephonyCallback.ActiveDataSubscriptionIdListener {
                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                        latestSignalStrength = signalStrength
                    }

                    override fun onActiveDataSubscriptionIdChanged(subId: Int) {
                        latestDisplayInfo = null
                        latestSignalStrength = null
                        registerTelephonyListeners()
                    }
                }
            }
            runCatching {
                tm.registerTelephonyCallback(mainExecutor, callback)
                telephonyCallbackApi31 = callback
            }
        } else {
            val listener = object : PhoneStateListener() {
                override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
                    latestDisplayInfo = telephonyDisplayInfo
                }

                override fun onSignalStrengthsChanged(signalStrength: SignalStrength?) {
                    if (signalStrength != null) {
                        latestSignalStrength = signalStrength
                    }
                }

                override fun onActiveDataSubscriptionIdChanged(subId: Int) {
                    latestDisplayInfo = null
                    latestSignalStrength = null
                    registerTelephonyListeners()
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

    @SuppressLint("MissingPermission")
    private fun registerFusedLocationUpdates() {
        val client = fusedLocationClient ?: return
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, MIN_UPDATE_INTERVAL_MS)
            .setMinUpdateIntervalMillis(1_000L)
            .setMinUpdateDistanceMeters(MIN_UPDATE_DISTANCE_METERS)
            .setWaitForAccurateLocation(true)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val best = result.locations
                    .filter { it.toValidatedOrNull() != null }
                    .minByOrNull { it.accuracy }
                    ?: return
                handleLocationSample(best)
            }
        }
        fusedLocationCallback = callback

        runCatching {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        }

        // Capture one initial fix immediately only if it passes <= 30s age and <= 50m accuracy
        runCatching {
            client.lastLocation.addOnSuccessListener { loc ->
                if (loc != null && loc.toValidatedOrNull() != null) {
                    handleLocationSample(loc)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleLocationSample(location: Location) {
        val validated = location.toValidatedOrNull() ?: return
        val nowElapsed = SystemClock.elapsedRealtime()
        // Keep battery & storage clean: skip fixes closer than 5 seconds
        if (lastSavedElapsedMs > 0L && nowElapsed - lastSavedElapsedMs < MIN_SAVE_GAP_MS) {
            return
        }

        val snapshot = readCellularSnapshot() ?: return
        lastSavedElapsedMs = nowElapsed

        val ts = validated.timeMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
        val dedupKey = CoverageReadingEntity.buildDedupKey(
            timestampMillis = ts,
            latitude = validated.latitude,
            longitude = validated.longitude,
            networkType = snapshot.networkType,
            operatorName = snapshot.operatorName,
            signalDbm = snapshot.signalDbm
        )

        val entity = CoverageReadingEntity(
            dedupKey = dedupKey,
            timestampMillis = ts,
            latitude = validated.latitude,
            longitude = validated.longitude,
            signalDbm = snapshot.signalDbm,
            signalLevel = snapshot.signalLevel,
            networkType = snapshot.networkType,
            operatorName = snapshot.operatorName,
            isImported = false,
            signalQuality = snapshot.signalQualityKey,
            signalBand = snapshot.signalBand,
            locationAccuracyMeters = validated.accuracyMeters
        )

        serviceScope.launch {
            val dao = PSpeedDatabase.getInstance(applicationContext).coverageReadingDao()
            val rowId = dao.insertIgnore(entity)
            if (rowId != -1L) {
                sessionCount += 1
            }
            CoverageRecordingStateHolder.update {
                it.copy(
                    isRecording = true,
                    sessionCount = sessionCount,
                    lastNetworkType = snapshot.networkType,
                    lastSignalDbm = snapshot.signalDbm,
                    lastOperator = snapshot.operatorName,
                    lastLatitude = validated.latitude,
                    lastLongitude = validated.longitude,
                    lastAccuracyMeters = validated.accuracyMeters
                )
            }
            updateNotification(
                count = sessionCount,
                networkType = snapshot.networkType,
                signalDbm = snapshot.signalDbm
            )
        }
    }

    private data class CellularSnapshot(
        val networkType: String,
        val operatorName: String,
        val signalDbm: Int?,
        val signalLevel: Int,
        val signalQualityKey: String,
        val signalBand: String
    )

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun readCellularSnapshot(): CellularSnapshot? {
        val tm = activeTelephonyManager ?: resolveDataTelephonyManager() ?: return null
        val hasPhoneState = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        val hasFineLocation = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val operator = runCatching {
            tm.networkOperatorName?.takeIf { it.isNotBlank() }
                ?: tm.simOperatorName?.takeIf { it.isNotBlank() }
                ?: ""
        }.getOrDefault("")

        val networkType = detectNetworkType(tm, hasPhoneState)
        val signalObj = latestSignalStrength ?: runCatching { tm.signalStrength }.getOrNull()
        val level = signalObj?.level?.takeIf { it in 0..4 } ?: -1

        var lteRsrp: Int? = null
        var nrSsRsrp: Int? = null
        var fallbackDbm: Int? = null

        val cells = runCatching { signalObj?.cellSignalStrengths.orEmpty() }.getOrDefault(emptyList())
        for (cs in cells) {
            when (cs) {
                is CellSignalStrengthNr -> {
                    val v = cs.ssRsrp.takeIf { it != CellInfo.UNAVAILABLE && it in -140..-44 }
                    if (nrSsRsrp == null && v != null) nrSsRsrp = v
                }
                is CellSignalStrengthLte -> {
                    val v = cs.rsrp.takeIf { it != CellInfo.UNAVAILABLE && it in -140..-43 }
                    if (lteRsrp == null && v != null) lteRsrp = v
                }
                else -> {
                    if (fallbackDbm == null) {
                        fallbackDbm = cs.dbm.takeIf { it != CellInfo.UNAVAILABLE && it in -145..-30 }
                    }
                }
            }
        }

        val dbm = when (networkType) {
            "5G", "5G_NSA" -> nrSsRsrp ?: lteRsrp ?: fallbackDbm
            "4G" -> lteRsrp ?: fallbackDbm
            else -> fallbackDbm ?: lteRsrp ?: nrSsRsrp
        }
        val quality = SignalAndLocationMetrics.classifyMobileSignalQuality(dbm)
        val band = if (hasFineLocation) readRegisteredBandOrChannel(tm, networkType).orEmpty() else ""

        return CellularSnapshot(
            networkType = networkType,
            operatorName = operator,
            signalDbm = dbm,
            signalLevel = level,
            signalQualityKey = quality.storageKey,
            signalBand = band
        )
    }

    @SuppressLint("MissingPermission")
    private fun readRegisteredBandOrChannel(tm: TelephonyManager, networkType: String): String? {
        val cells = runCatching { tm.allCellInfo.orEmpty() }.getOrDefault(emptyList())
        val registered = cells.filter { it.isRegistered }
        if (registered.isEmpty()) return null

        var nrLabel: String? = null
        var lteLabel: String? = null
        var wcdmaLabel: String? = null

        for (cell in registered) {
            when (cell) {
                is CellInfoNr -> {
                    val id = cell.cellIdentity as? CellIdentityNr ?: continue
                    val band = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        id.bands.firstOrNull { it > 0 }?.let { "n$it" }
                    } else null
                    val arfcn = id.nrarfcn.takeIf { it != CellInfo.UNAVAILABLE && it > 0 }
                        ?.let { "NR-ARFCN $it" }
                    val formatted = listOfNotNull(band, arfcn).joinToString(" • ").ifBlank { null }
                    if (nrLabel == null && formatted != null) nrLabel = formatted
                }
                is CellInfoLte -> {
                    val id: CellIdentityLte = cell.cellIdentity
                    val band = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        id.bands.firstOrNull { it > 0 }?.let { "B$it" }
                    } else null
                    val arfcn = id.earfcn.takeIf { it != CellInfo.UNAVAILABLE && it > 0 }
                        ?.let { "EARFCN $it" }
                    val formatted = listOfNotNull(band, arfcn).joinToString(" • ").ifBlank { null }
                    if (lteLabel == null && formatted != null) lteLabel = formatted
                }
                is CellInfoWcdma -> {
                    val id: CellIdentityWcdma = cell.cellIdentity
                    val arfcn = id.uarfcn.takeIf { it != CellInfo.UNAVAILABLE && it > 0 }
                        ?.let { "UARFCN $it" }
                    if (wcdmaLabel == null && arfcn != null) wcdmaLabel = arfcn
                }
            }
        }
        return when (networkType) {
            "5G", "5G_NSA" -> nrLabel ?: lteLabel
            "4G" -> lteLabel
            "3G" -> wcdmaLabel
            else -> nrLabel ?: lteLabel ?: wcdmaLabel
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun detectNetworkType(tm: TelephonyManager, hasPhoneState: Boolean): String {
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
            ).storageKey
        }

        if (!hasPhoneState) return "MOBILE"
        val dataType = runCatching { tm.dataNetworkType }.getOrDefault(TelephonyManager.NETWORK_TYPE_UNKNOWN)
        return when {
            dataType == TelephonyManager.NETWORK_TYPE_NR -> "5G"
            dataType == TelephonyManager.NETWORK_TYPE_LTE -> "4G"
            is3gNetworkType(dataType) -> "3G"
            else -> "MOBILE"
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

    private fun updateNotification(count: Int, networkType: String, signalDbm: Int?) {
        val label = when (networkType) {
            "5G_NSA" -> getString(R.string.coverage_net_5g_nsa)
            "5G" -> getString(R.string.network_5g)
            "4G" -> getString(R.string.network_4g)
            "3G" -> getString(R.string.network_3g)
            else -> getString(R.string.network_mobile)
        }
        val notif = buildNotification(count = count, networkLabel = label, signalDbm = signalDbm)
        runCatching {
            notificationManager?.notify(NOTIFICATION_ID, notif)
        }
    }

    private fun buildNotification(
        count: Int,
        networkLabel: String?,
        signalDbm: Int?
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, CoverageRecordingService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = if (!networkLabel.isNullOrBlank()) {
            val dbmText = signalDbm?.let { getString(R.string.unit_dbm, it) }
                ?: getString(R.string.value_placeholder)
            getString(R.string.coverage_notif_body, count, networkLabel, dbmText)
        } else {
            getString(R.string.coverage_notif_body_waiting, count)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_signal)
            .setContentTitle(getString(R.string.coverage_notif_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPending)
            .addAction(
                0,
                getString(R.string.coverage_notif_stop),
                stopPending
            )
            .build()
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.coverage_notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.coverage_notif_channel_desc)
            setShowBadge(false)
        }
        notificationManager?.createNotificationChannel(channel)
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun stopRecordingAndSelf() {
        unregisterListeners()
        CoverageRecordingStateHolder.reset()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    @Suppress("DEPRECATION")
    private fun unregisterTelephonyOnly() {
        val tm = activeTelephonyManager ?: baseTelephonyManager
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
        activeTelephonyManager = null
    }

    private fun unregisterListeners() {
        fusedLocationCallback?.let { cb ->
            runCatching { fusedLocationClient?.removeLocationUpdates(cb) }
        }
        fusedLocationCallback = null
        unregisterTelephonyOnly()
    }

    override fun onDestroy() {
        unregisterListeners()
        CoverageRecordingStateHolder.reset()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "pspeed_coverage_recording"
        private const val NOTIFICATION_ID = 4102
        private const val ACTION_START = "com.patricknabil.pspeed.action.START_COVERAGE_RECORDING"
        private const val ACTION_STOP = "com.patricknabil.pspeed.action.STOP_COVERAGE_RECORDING"

        private const val MIN_UPDATE_INTERVAL_MS = 5_000L
        private const val MIN_UPDATE_DISTANCE_METERS = 10f
        private const val MIN_SAVE_GAP_MS = 5_000L

        fun start(context: Context) {
            val intent = Intent(context.applicationContext, CoverageRecordingService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context.applicationContext, CoverageRecordingService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.applicationContext.startService(intent) }
        }
    }
}
