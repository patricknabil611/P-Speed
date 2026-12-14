package com.example.core.wifi

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.provider.Settings

sealed class WifiJoinPreparation {
    data class LaunchAddNetworksIntent(val intent: Intent) : WifiJoinPreparation()
    data class Android10FallbackDone(val ssid: String) : WifiJoinPreparation()
    data class UnsupportedFallbackOpened(val ssid: String) : WifiJoinPreparation()
}

object WifiJoinHelper {

    fun buildSuggestion(creds: WifiQrCredentials): WifiNetworkSuggestion? {
        return try {
            val builder = WifiNetworkSuggestion.Builder()
                .setSsid(creds.ssid)
                .setIsHiddenSsid(creds.isHidden)

            when (creds.security) {
                WifiSecurityType.WPA -> {
                    if (creds.password.length < 8) return null
                    builder.setWpa2Passphrase(creds.password)
                }
                WifiSecurityType.WPA3 -> {
                    if (creds.password.length < 8) return null
                    builder.setWpa3Passphrase(creds.password)
                }
                WifiSecurityType.OPEN -> {
                    // Open network: no passphrase
                }
                WifiSecurityType.WEP -> {
                    // Android WifiNetworkSuggestion does not support legacy WEP
                    return null
                }
            }
            builder.build()
        } catch (_: Exception) {
            null
        }
    }

    fun prepareJoin(context: Context, creds: WifiQrCredentials): WifiJoinPreparation {
        val suggestion = buildSuggestion(creds)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && suggestion != null) {
            val list = ArrayList<WifiNetworkSuggestion>().apply { add(suggestion) }
            val bundle = Bundle().apply {
                putParcelableArrayList(Settings.EXTRA_WIFI_NETWORK_LIST, list)
            }
            val intent = Intent(Settings.ACTION_WIFI_ADD_NETWORKS).apply {
                putExtras(bundle)
            }
            return WifiJoinPreparation.LaunchAddNetworksIntent(intent)
        }

        // Android 10 (API 29) fallback or unsupported legacy WEP fallback
        copyPasswordSensitively(context, creds.password)
        if (suggestion != null) {
            runCatching {
                val wifiManager =
                    context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                wifiManager?.addNetworkSuggestions(listOf(suggestion))
            }
        }
        openWifiSettingsPanel(context)

        return if (suggestion != null) {
            WifiJoinPreparation.Android10FallbackDone(creds.ssid)
        } else {
            WifiJoinPreparation.UnsupportedFallbackOpened(creds.ssid)
        }
    }

    private fun copyPasswordSensitively(context: Context, password: String) {
        if (password.isBlank()) return
        runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = ClipData.newPlainText("Wi-Fi Password", password)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                clip.description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
            clipboard?.setPrimaryClip(clip)
        }
    }

    private fun openWifiSettingsPanel(context: Context) {
        val panelIntent = Intent(Settings.Panel.ACTION_WIFI).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching { context.startActivity(panelIntent) }.isSuccess
        if (!opened) {
            val fallbackIntent = Intent(Settings.ACTION_WIFI_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(fallbackIntent) }
        }
    }
}
