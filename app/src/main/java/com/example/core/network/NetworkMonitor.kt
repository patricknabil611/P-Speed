package com.example.core.network

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.domain.model.NetworkSnapshot
import com.example.domain.model.NetworkType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class NetworkMonitor(private val context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val telephonyManager =
        context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

    private val _snapshot = MutableStateFlow(readCurrentSnapshot())
    val snapshot: StateFlow<NetworkSnapshot> = _snapshot.asStateFlow()

    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refresh()
        }

        override fun onLost(network: Network) {
            refresh()
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            refresh()
        }
    }

    fun start() {
        if (registered) return
        refresh()
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, callback)
            registered = true
        }
    }

    fun stop() {
        if (!registered) return
        runCatching {
            connectivityManager.unregisterNetworkCallback(callback)
        }
        registered = false
    }

    fun refresh() {
        _snapshot.value = readCurrentSnapshot()
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun readCurrentSnapshot(): NetworkSnapshot {
        val activeNetwork = runCatching { connectivityManager.activeNetwork }.getOrNull()
            ?: return NetworkSnapshot(type = NetworkType.OFFLINE, isConnected = false)

        val caps = runCatching { connectivityManager.getNetworkCapabilities(activeNetwork) }.getOrNull()
            ?: return NetworkSnapshot(type = NetworkType.OFFLINE, isConnected = false)

        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (!hasInternet) {
            return NetworkSnapshot(type = NetworkType.OFFLINE, isConnected = false)
        }

        val handle = activeNetwork.networkHandle

        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                val hasLocation = hasLocationPermission()
                val transportWifiInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    caps.transportInfo as? WifiInfo
                } else null
                val legacyWifiInfo = runCatching { wifiManager?.connectionInfo }.getOrNull()
                val wifiInfo = transportWifiInfo ?: legacyWifiInfo

                val rawSsid = wifiInfo?.ssid?.trim('"').orEmpty()
                val cleanSsid = if (rawSsid.isBlank() ||
                    rawSsid.equals("<unknown ssid>", ignoreCase = true) ||
                    rawSsid.equals("0x", ignoreCase = true)
                ) {
                    ""
                } else {
                    rawSsid
                }

                val capSignal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    caps.signalStrength != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED
                ) {
                    caps.signalStrength
                } else null
                val rssi = capSignal ?: wifiInfo?.rssi?.takeIf { it in -126..-1 }
                val level = rssi?.let {
                    runCatching { WifiManager.calculateSignalLevel(it, 5) }.getOrDefault(-1)
                } ?: -1

                NetworkSnapshot(
                    type = NetworkType.WIFI,
                    operatorOrSsid = cleanSsid,
                    needsLocationForSsid = cleanSsid.isBlank() && !hasLocation,
                    signalDbm = rssi,
                    signalLevel = level,
                    isConnected = true,
                    networkHandle = handle
                )
            }

            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
                val hasPhoneState = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_PHONE_STATE
                ) == PackageManager.PERMISSION_GRANTED

                val operator = runCatching {
                    telephonyManager?.networkOperatorName?.takeIf { it.isNotBlank() }
                        ?: telephonyManager?.simOperatorName?.takeIf { it.isNotBlank() }
                        ?: ""
                }.getOrDefault("")

                val mobileType = if (hasPhoneState) {
                    when (runCatching { telephonyManager?.dataNetworkType }.getOrNull()) {
                        TelephonyManager.NETWORK_TYPE_NR -> NetworkType.FIVE_G
                        TelephonyManager.NETWORK_TYPE_LTE -> NetworkType.FOUR_G
                        TelephonyManager.NETWORK_TYPE_UMTS,
                        TelephonyManager.NETWORK_TYPE_HSDPA,
                        TelephonyManager.NETWORK_TYPE_HSUPA,
                        TelephonyManager.NETWORK_TYPE_HSPA,
                        TelephonyManager.NETWORK_TYPE_HSPAP,
                        TelephonyManager.NETWORK_TYPE_EVDO_0,
                        TelephonyManager.NETWORK_TYPE_EVDO_A,
                        TelephonyManager.NETWORK_TYPE_EVDO_B -> NetworkType.THREE_G
                        else -> NetworkType.MOBILE
                    }
                } else {
                    NetworkType.MOBILE
                }

                val sigObj = runCatching { telephonyManager?.signalStrength }.getOrNull()
                val level = sigObj?.level?.takeIf { it in 0..4 } ?: -1
                val dbm = runCatching {
                    sigObj?.cellSignalStrengths?.firstOrNull()?.dbm?.takeIf { it in -145..-30 }
                }.getOrNull()

                NetworkSnapshot(
                    type = mobileType,
                    operatorOrSsid = operator,
                    needsPhoneStateForMobileDetail = !hasPhoneState,
                    signalDbm = dbm,
                    signalLevel = level,
                    isConnected = true,
                    networkHandle = handle
                )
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

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }
}
