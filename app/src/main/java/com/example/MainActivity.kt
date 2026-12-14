package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.core.di.AppContainer
import com.example.ui.PSpeedApp
import com.example.ui.history.HistoryViewModel
import com.example.ui.latency.LatencyViewModel
import com.example.ui.settings.SettingsViewModel
import com.example.ui.speed.SpeedTestViewModel
import com.example.ui.tools.coverage.CoverageMapViewModel
import com.example.ui.tools.devices.ConnectedDevicesViewModel
import com.example.ui.tools.video.VideoTestViewModel
import com.example.ui.tools.wifiqr.WifiQrViewModel

class MainActivity : ComponentActivity() {

    private lateinit var appContainer: AppContainer

    private lateinit var speedViewModel: SpeedTestViewModel
    private lateinit var latencyViewModel: LatencyViewModel
    private lateinit var videoTestViewModel: VideoTestViewModel
    private lateinit var wifiQrViewModel: WifiQrViewModel
    private lateinit var connectedDevicesViewModel: ConnectedDevicesViewModel
    private lateinit var coverageMapViewModel: CoverageMapViewModel
    private lateinit var historyViewModel: HistoryViewModel
    private lateinit var settingsViewModel: SettingsViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        appContainer = AppContainer(applicationContext)

        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return when {
                    modelClass.isAssignableFrom(SpeedTestViewModel::class.java) ->
                        SpeedTestViewModel(
                            networkMonitor = appContainer.networkMonitor,
                            cloudflareEngine = appContainer.cloudflareEngine,
                            mlabEngine = appContainer.mlabEngine,
                            historyRepository = appContainer.historyRepository,
                            settingsRepository = appContainer.settingsRepository,
                            locationHelper = appContainer.locationHelper
                        ) as T

                    modelClass.isAssignableFrom(LatencyViewModel::class.java) ->
                        LatencyViewModel(
                            platformRepository = appContainer.latencyPlatformRepository,
                            latencyEngine = appContainer.latencyEngine,
                            networkMonitor = appContainer.networkMonitor
                        ) as T

                    modelClass.isAssignableFrom(VideoTestViewModel::class.java) ->
                        VideoTestViewModel(
                            appContext = appContainer.appContext,
                            networkMonitor = appContainer.networkMonitor,
                            videoHistoryRepository = appContainer.videoHistoryRepository
                        ) as T

                    modelClass.isAssignableFrom(WifiQrViewModel::class.java) ->
                        WifiQrViewModel(
                            savedWifiRepository = appContainer.savedWifiRepository,
                            networkMonitor = appContainer.networkMonitor
                        ) as T

                    modelClass.isAssignableFrom(ConnectedDevicesViewModel::class.java) ->
                        ConnectedDevicesViewModel(
                            networkMonitor = appContainer.networkMonitor,
                            scannerEngine = appContainer.lanScannerEngine,
                            knownDeviceRepository = appContainer.knownLanDeviceRepository
                        ) as T

                    modelClass.isAssignableFrom(CoverageMapViewModel::class.java) ->
                        CoverageMapViewModel(
                            appContext = appContainer.appContext,
                            coverageRepository = appContainer.coverageRepository,
                            historyRepository = appContainer.historyRepository,
                            locationHelper = appContainer.locationHelper
                        ) as T

                    modelClass.isAssignableFrom(HistoryViewModel::class.java) ->
                        HistoryViewModel(
                            historyRepository = appContainer.historyRepository,
                            videoHistoryRepository = appContainer.videoHistoryRepository,
                            settingsRepository = appContainer.settingsRepository
                        ) as T

                    modelClass.isAssignableFrom(SettingsViewModel::class.java) ->
                        SettingsViewModel(
                            settingsRepository = appContainer.settingsRepository,
                            historyRepository = appContainer.historyRepository,
                            videoHistoryRepository = appContainer.videoHistoryRepository
                        ) as T

                    else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
            }
        }

        val provider = ViewModelProvider(this, factory)
        speedViewModel = provider[SpeedTestViewModel::class.java]
        latencyViewModel = provider[LatencyViewModel::class.java]
        videoTestViewModel = provider[VideoTestViewModel::class.java]
        wifiQrViewModel = provider[WifiQrViewModel::class.java]
        connectedDevicesViewModel = provider[ConnectedDevicesViewModel::class.java]
        coverageMapViewModel = provider[CoverageMapViewModel::class.java]
        historyViewModel = provider[HistoryViewModel::class.java]
        settingsViewModel = provider[SettingsViewModel::class.java]

        setContent {
            PSpeedApp(
                speedViewModel = speedViewModel,
                latencyViewModel = latencyViewModel,
                videoTestViewModel = videoTestViewModel,
                wifiQrViewModel = wifiQrViewModel,
                connectedDevicesViewModel = connectedDevicesViewModel,
                coverageMapViewModel = coverageMapViewModel,
                historyViewModel = historyViewModel,
                settingsViewModel = settingsViewModel
            )
        }
    }

    override fun onStart() {
        super.onStart()
        appContainer.networkMonitor.start()
    }

    override fun onStop() {
        super.onStop()
        appContainer.networkMonitor.stop()
    }
}
