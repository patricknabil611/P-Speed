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
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.CoverageReadingEntity
import com.example.data.local.PSpeedDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Battery-friendly foreground service that records cellular coverage readings (location, signal
 * strength, network type including 5G NSA via TelephonyDisplayInfo, operator, and timestamp)
 * strictly until the user taps Stop in the app or notification.
 */
class CoverageRecordingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var locationManager: LocationManager? = null
    private var telephonyManager: TelephonyManager? = null
    private var notificationManager: NotificationManager? = null

    private var locationListener: LocationListener? = null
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
        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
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
                    registerLocationUpdates()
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

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun registerTelephonyListeners() {
        val tm = telephonyManager ?: return
        val hasPhoneState = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        latestSignalStrength = runCatching { tm.signalStrength }.getOrNull()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val callback = if (hasPhoneState) {
                object : TelephonyCallback(),
                    TelephonyCallback.DisplayInfoListener,
                    TelephonyCallback.SignalStrengthsListener {
                    override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
                        latestDisplayInfo = telephonyDisplayInfo
                    }

                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                        latestSignalStrength = signalStrength
                    }
                }
            } else {
                object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                        latestSignalStrength = signalStrength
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
            }
            var events = PhoneStateListener.LISTEN_SIGNAL_STRENGTHS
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
    private fun registerLocationUpdates() {
        val lm = locationManager ?: return
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                handleLocationSample(location)
            }

            @Deprecated("Deprecated in API 29")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        locationListener = listener

        // Battery-friendly sampling: prefer FUSED_PROVIDER on API 31+, else GPS + Network
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                runCatching { lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) }.getOrDefault(false)
            ) {
                add(LocationManager.FUSED_PROVIDER)
            } else {
                if (runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) {
                    add(LocationManager.GPS_PROVIDER)
                }
                if (runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)) {
                    add(LocationManager.NETWORK_PROVIDER)
                }
            }
        }

        for (provider in providers) {
            runCatching {
                lm.requestLocationUpdates(
                    provider,
                    MIN_UPDATE_INTERVAL_MS,
                    MIN_UPDATE_DISTANCE_METERS,
                    listener,
                    Looper.getMainLooper()
                )
            }
        }

        // Capture one initial fix immediately if available so user sees instant confirmation
        val initialFix = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).mapNotNull { provider ->
            runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
        }.maxByOrNull { it.time }

        if (initialFix != null && System.currentTimeMillis() - initialFix.time < 5 * 60 * 1000L) {
            handleLocationSample(initialFix)
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleLocationSample(location: Location) {
        val nowElapsed = SystemClock.elapsedRealtime()
        // Keep battery & storage clean: skip fixes closer than 5 seconds or very inaccurate after first point
        if (lastSavedElapsedMs > 0L && nowElapsed - lastSavedElapsedMs < MIN_SAVE_GAP_MS) {
            return
        }
        if (sessionCount > 0 && location.hasAccuracy() && location.accuracy > 100f) {
            return
        }

        val snapshot = readCellularSnapshot() ?: return
        lastSavedElapsedMs = nowElapsed

        val ts = System.currentTimeMillis()
        val dedupKey = CoverageReadingEntity.buildDedupKey(
            timestampMillis = ts,
            latitude = location.latitude,
            longitude = location.longitude,
            networkType = snapshot.networkType,
            operatorName = snapshot.operatorName,
            signalDbm = snapshot.signalDbm
        )

        val entity = CoverageReadingEntity(
            dedupKey = dedupKey,
            timestampMillis = ts,
            latitude = location.latitude,
            longitude = location.longitude,
            signalDbm = snapshot.signalDbm,
            signalLevel = snapshot.signalLevel,
            networkType = snapshot.networkType,
            operatorName = snapshot.operatorName,
            isImported = false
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
                    lastLatitude = location.latitude,
                    lastLongitude = location.longitude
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
        val signalLevel: Int
    )

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun readCellularSnapshot(): CellularSnapshot? {
        val tm = telephonyManager ?: return null
        val hasPhoneState = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        val operator = runCatching {
            tm.networkOperatorName?.takeIf { it.isNotBlank() }
                ?: tm.simOperatorName?.takeIf { it.isNotBlank() }
                ?: ""
        }.getOrDefault("")

        val networkType = detectNetworkType(tm, hasPhoneState)
        val signalObj = latestSignalStrength ?: runCatching { tm.signalStrength }.getOrNull()
        val level = signalObj?.level?.takeIf { it in 0..4 } ?: -1
        val dbm = runCatching {
            val cells = signalObj?.cellSignalStrengths.orEmpty()
            cells.firstOrNull { it.dbm in -145..-30 }?.dbm
        }.getOrNull()

        return CellularSnapshot(
            networkType = networkType,
            operatorName = operator,
            signalDbm = dbm,
            signalLevel = level
        )
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun detectNetworkType(tm: TelephonyManager, hasPhoneState: Boolean): String {
        val displayInfo = latestDisplayInfo
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && displayInfo != null) {
            val baseType = displayInfo.networkType
            val overrideType = displayInfo.overrideNetworkType

            val isNsaOverride = overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA ||
                overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA_MMWAVE ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED &&
                    baseType == TelephonyManager.NETWORK_TYPE_LTE)

            if (isNsaOverride) return "5G_NSA"
            if (baseType == TelephonyManager.NETWORK_TYPE_NR ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED)
            ) {
                return "5G"
            }
            if (baseType == TelephonyManager.NETWORK_TYPE_LTE) return "4G"
            if (is3gNetworkType(baseType)) return "3G"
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
            .setSmallIcon(R.mipmap.ic_launcher)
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
    private fun unregisterListeners() {
        locationListener?.let { listener ->
            runCatching { locationManager?.removeUpdates(listener) }
        }
        locationListener = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = telephonyCallbackApi31 as? TelephonyCallback
            if (cb != null) {
                runCatching { telephonyManager?.unregisterTelephonyCallback(cb) }
            }
            telephonyCallbackApi31 = null
        } else {
            legacyPhoneStateListener?.let { listener ->
                runCatching { telephonyManager?.listen(listener, PhoneStateListener.LISTEN_NONE) }
            }
            legacyPhoneStateListener = null
        }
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

        // Battery-friendly cadence: 8s interval or 15m movement
        private const val MIN_UPDATE_INTERVAL_MS = 8_000L
        private const val MIN_UPDATE_DISTANCE_METERS = 15f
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
