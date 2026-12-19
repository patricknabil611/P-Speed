package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.core.crash.CrashReporter
import com.example.core.di.AppContainer
import com.example.ui.PSpeedApp
import com.example.ui.PSpeedViewModels
import com.example.ui.crash.CrashReportScreen
import com.example.ui.history.HistoryViewModel
import com.example.ui.latency.LatencyViewModel
import com.example.ui.settings.SettingsViewModel
import com.example.ui.speed.SpeedTestViewModel
import com.example.ui.tools.coverage.CoverageMapViewModel
import com.example.ui.tools.devices.ConnectedDevicesViewModel
import com.example.ui.tools.video.VideoTestViewModel
import com.example.ui.tools.wifiqr.WifiQrViewModel

class MainActivity : ComponentActivity() {

    private val appContainer: AppContainer by lazy {
        (application as? PSpeedApplication)?.appContainer ?: AppContainer(applicationContext)
    }

    private var networkMonitorStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val initialCrashReport = CrashReporter.readPendingReport(applicationContext)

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
                            historyRepositoryProvider = { appContainer.historyRepository },
                            videoHistoryRepositoryProvider = { appContainer.videoHistoryRepository }
                        ) as T

                    else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
            }
        }

        val provider = ViewModelProvider(this, factory)

        // Create ViewModels lazily so Room, ExoPlayer, osmdroid, CameraX, and LAN scanner
        // are NEVER touched at app launch until their screen is actually opened.
        val viewModels = PSpeedViewModels(
            settings = { provider[SettingsViewModel::class.java] },
            speed = { provider[SpeedTestViewModel::class.java] },
            latency = { provider[LatencyViewModel::class.java] },
            videoTest = { provider[VideoTestViewModel::class.java] },
            wifiQr = { provider[WifiQrViewModel::class.java] },
            connectedDevices = { provider[ConnectedDevicesViewModel::class.java] },
            coverageMap = { provider[CoverageMapViewModel::class.java] },
            history = { provider[HistoryViewModel::class.java] }
        )

        setContent {
            var pendingCrashReport by remember { mutableStateOf(initialCrashReport) }

            val report = pendingCrashReport
            if (report != null) {
                CrashReportScreen(
                    crashReport = report,
                    onContinue = {
                        CrashReporter.clearPendingReport(applicationContext)
                        pendingCrashReport = null
                    }
                )
            } else {
                PSpeedApp(
                    viewModels = viewModels,
                    onMainContentReady = { ensureNetworkMonitorStarted() }
                )
            }
        }
    }

    private fun ensureNetworkMonitorStarted() {
        if (!networkMonitorStarted) {
            networkMonitorStarted = true
            runCatching { appContainer.networkMonitor.start() }
        }
    }

    override fun onStart() {
        super.onStart()
        if (networkMonitorStarted) {
            runCatching { appContainer.networkMonitor.start() }
        }
    }

    override fun onStop() {
        super.onStop()
        if (networkMonitorStarted) {
            runCatching { appContainer.networkMonitor.stop() }
        }
    }
}
