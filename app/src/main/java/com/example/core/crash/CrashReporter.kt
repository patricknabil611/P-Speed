package com.example.core.crash

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight uncaught-exception crash logger that writes the last crash report
 * atomically to app-private storage (no Room, DataStore, or third-party dependencies)
 * so the next launch can display it cleanly with Copy and Continue actions.
 */
object CrashReporter {
    private const val TAG = "PSpeedCrashReporter"
    private const val CRASH_FILE_NAME = "pspeed_last_crash.txt"
    private const val TEMP_FILE_NAME = "pspeed_last_crash.tmp"
    private const val MAX_REPORT_CHARS = 16_000

    @Volatile
    private var installed = false

    fun install(applicationContext: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            val appCtx = applicationContext.applicationContext
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    val report = formatReport(thread, throwable)
                    saveReport(appCtx, report)
                    Log.e(TAG, "Saved uncaught exception report", throwable)
                }
                if (previousHandler != null) {
                    previousHandler.uncaughtException(thread, throwable)
                } else {
                    android.os.Process.killProcess(android.os.Process.myPid())
                    kotlin.system.exitProcess(10)
                }
            }
            installed = true
        }
    }

    fun formatReport(thread: Thread, throwable: Throwable): String {
        val timestamp = runCatching {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date())
        }.getOrDefault("unknown")

        val stackTrace = runCatching {
            val sw = StringWriter()
            PrintWriter(sw).use { pw -> throwable.printStackTrace(pw) }
            sw.toString()
        }.getOrElse { "${throwable.javaClass.name}: ${throwable.message}" }

        val full = buildString {
            appendLine("P Speed Crash Report")
            appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Time: $timestamp")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Thread: ${thread.name}")
            appendLine()
            append(stackTrace)
        }
        return if (full.length > MAX_REPORT_CHARS) {
            full.take(MAX_REPORT_CHARS) + "\n… (truncated)"
        } else {
            full
        }
    }

    fun saveReport(context: Context, report: String) {
        val dir = context.filesDir ?: return
        val tempFile = File(dir, TEMP_FILE_NAME)
        val targetFile = File(dir, CRASH_FILE_NAME)
        tempFile.writeText(report, Charsets.UTF_8)
        if (!tempFile.renameTo(targetFile)) {
            targetFile.writeText(report, Charsets.UTF_8)
            runCatching { tempFile.delete() }
        }
    }

    fun readPendingReport(context: Context): String? {
        return runCatching {
            val file = File(context.filesDir, CRASH_FILE_NAME)
            if (!file.exists() || !file.isFile) return null
            file.readText(Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    fun clearPendingReport(context: Context) {
        runCatching {
            File(context.filesDir, CRASH_FILE_NAME).delete()
            File(context.filesDir, TEMP_FILE_NAME).delete()
        }
    }
}
