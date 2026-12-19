package com.antigem.moviehub

import android.app.Application
import java.io.File

class MovieHubApp : Application() {
    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
        try {
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                .format(java.util.Date())
            val marker = "=== PROCESS START $stamp ===\n"
            getExternalFilesDir(null)?.let { it.mkdirs(); File(it, "crash.log").appendText(marker) }
            File(filesDir, "crash.log").appendText(marker)
        } catch (e: Throwable) { }
    }

    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                    .format(java.util.Date())
                val log = "=== CRASH $stamp (${thread.name}) ===\n" +
                    android.util.Log.getStackTraceString(error) + "\n"
                try { getExternalFilesDir(null)?.let { it.mkdirs(); File(it, "crash.log").appendText(log) } } catch (e: Throwable) { }
                try { File(filesDir, "crash.log").appendText(log) } catch (e: Throwable) { }
            } catch (e: Throwable) { }
            previous?.uncaughtException(thread, error)
        }
    }
}
