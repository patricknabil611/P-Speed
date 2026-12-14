package com.example.core.di

import android.content.Context
import com.example.core.lan.LanScannerEngine
import com.example.core.location.LocationHelper
import com.example.core.network.CloudflareSpeedEngine
import com.example.core.network.LatencyEngine
import com.example.core.network.MlabNdt7SpeedEngine
import com.example.core.network.NetworkMonitor
import com.example.core.security.WifiCryptoManager
import com.example.data.local.PSpeedDatabase
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.CoverageRepository
import com.example.data.repository.HistoryRepository
import com.example.data.repository.KnownLanDeviceRepository
import com.example.data.repository.LatencyPlatformRepository
import com.example.data.repository.SavedWifiRepository
import com.example.data.repository.VideoHistoryRepository

/**
 * Manual dependency container organized for multi-phase growth.
 */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    val database: PSpeedDatabase by lazy { PSpeedDatabase.getInstance(appContext) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext) }
    val historyRepository: HistoryRepository by lazy { HistoryRepository(database.speedTestDao()) }
    val videoHistoryRepository: VideoHistoryRepository by lazy {
        VideoHistoryRepository(database.videoTestDao())
    }
    val wifiCryptoManager: WifiCryptoManager by lazy { WifiCryptoManager() }
    val savedWifiRepository: SavedWifiRepository by lazy {
        SavedWifiRepository(database.savedWifiDao(), wifiCryptoManager)
    }
    val latencyPlatformRepository: LatencyPlatformRepository by lazy {
        LatencyPlatformRepository(database.latencyPlatformDao())
    }
    val knownLanDeviceRepository: KnownLanDeviceRepository by lazy {
        KnownLanDeviceRepository(database.knownLanDeviceDao())
    }
    val coverageRepository: CoverageRepository by lazy {
        CoverageRepository(database.coverageReadingDao())
    }

    val networkMonitor: NetworkMonitor by lazy { NetworkMonitor(appContext) }
    val locationHelper: LocationHelper by lazy { LocationHelper(appContext) }
    val cloudflareEngine: CloudflareSpeedEngine by lazy { CloudflareSpeedEngine() }
    val mlabEngine: MlabNdt7SpeedEngine by lazy { MlabNdt7SpeedEngine() }
    val latencyEngine: LatencyEngine by lazy { LatencyEngine() }
    val lanScannerEngine: LanScannerEngine by lazy { LanScannerEngine(appContext) }
}
