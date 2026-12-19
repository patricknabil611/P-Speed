package com.example

import android.app.Application
import com.example.core.crash.CrashReporter
import com.example.core.di.AppContainer

/**
 * Application entry point for P Speed.
 * Keeps startup minimal: installs the uncaught exception crash reporter and
 * holds a single lazy AppContainer shared safely across Activity recreations.
 */
class PSpeedApplication : Application() {

    val appContainer: AppContainer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AppContainer(this)
    }

    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
    }
}
