package com.example.core.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.example.core.network.SignalAndLocationMetrics
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class ValidatedLocation(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val timeMillis: Long
)

class LocationHelper(context: Context) {

    private val appContext: Context = context.applicationContext
    private val fusedClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(appContext)
    }
    private val locationManager: LocationManager? by lazy {
        runCatching {
            appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        }.getOrNull()
    }

    fun hasLocationPermission(): Boolean =
        hasPreciseLocationPermission() || hasCoarseLocationPermission()

    fun hasPreciseLocationPermission(): Boolean {
        return runCatching {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun hasCoarseLocationPermission(): Boolean {
        return runCatching {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun hasApproximateOnlyLocationPermission(): Boolean =
        hasCoarseLocationPermission() && !hasPreciseLocationPermission()

    fun isLocationEnabled(): Boolean {
        val lm = locationManager ?: return false
        return runCatching { LocationManagerCompat.isLocationEnabled(lm) }.getOrDefault(false)
    }

    /**
     * Fetches a real, high-accuracy location fix using Fused Location Provider.
     * Rejects readings older than 30 seconds or with accuracy worse than 50 m,
     * waiting up to 10 seconds for a qualifying fix. Always removes location updates
     * on completion, timeout, or cancellation. Never invents or returns an invalid location.
     */
    @SuppressLint("MissingPermission")
    suspend fun fetchHighAccuracyLocationOrNull(
        maxWaitMillis: Long = SignalAndLocationMetrics.LOCATION_WAIT_TIMEOUT_MS
    ): ValidatedLocation? = withContext(Dispatchers.IO) {
        if (!hasLocationPermission() || !isLocationEnabled()) return@withContext null

        // 1. Check Fused lastLocation first — accept only if <= 30s old and <= 50m accuracy
        val last = getLastFusedLocationOrNull()
        val validatedLast = last?.toValidatedOrNull()
        if (validatedLast != null) {
            return@withContext validatedLast
        }

        // 2. Request active high-accuracy Fused updates, waiting up to 10s for a qualifying fix
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
            .setMinUpdateIntervalMillis(500L)
            .setMaxUpdateDelayMillis(1_000L)
            .setWaitForAccurateLocation(true)
            .build()

        withTimeoutOrNull(maxWaitMillis) {
            suspendCancellableCoroutine<ValidatedLocation?> { cont ->
                val callback = object : LocationCallback() {
                    override fun onLocationResult(result: LocationResult) {
                        val valid = result.locations
                            .mapNotNull { it.toValidatedOrNull() }
                            .minByOrNull { it.accuracyMeters }
                        if (valid != null && cont.isActive) {
                            runCatching { fusedClient.removeLocationUpdates(this) }
                            cont.resume(valid)
                        }
                    }
                }

                cont.invokeOnCancellation {
                    runCatching { fusedClient.removeLocationUpdates(callback) }
                }

                runCatching {
                    fusedClient.requestLocationUpdates(
                        request,
                        callback,
                        Looper.getMainLooper()
                    ).addOnFailureListener {
                        runCatching { fusedClient.removeLocationUpdates(callback) }
                        if (cont.isActive) cont.resume(null)
                    }
                }.onFailure {
                    runCatching { fusedClient.removeLocationUpdates(callback) }
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    suspend fun fetchCurrentCoordinatesOrNull(): Pair<Double, Double>? {
        return fetchHighAccuracyLocationOrNull()?.let { it.latitude to it.longitude }
    }

    @SuppressLint("MissingPermission")
    private suspend fun getLastFusedLocationOrNull(): Location? {
        return withTimeoutOrNull(2_000L) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    fusedClient.lastLocation
                        .addOnSuccessListener { loc ->
                            if (cont.isActive) cont.resume(loc)
                        }
                        .addOnFailureListener {
                            if (cont.isActive) cont.resume(null)
                        }
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    companion object {
        fun Location.toValidatedOrNull(nowMillis: Long = System.currentTimeMillis()): ValidatedLocation? {
            val ageMs = nowMillis - time
            val valid = SignalAndLocationMetrics.isLocationReadingValid(
                ageMillis = ageMs,
                accuracyMeters = if (hasAccuracy()) accuracy else null,
                hasAccuracy = hasAccuracy(),
                latitude = latitude,
                longitude = longitude
            )
            if (!valid) return null
            return ValidatedLocation(
                latitude = latitude,
                longitude = longitude,
                accuracyMeters = accuracy,
                timeMillis = time
            )
        }
    }
}
