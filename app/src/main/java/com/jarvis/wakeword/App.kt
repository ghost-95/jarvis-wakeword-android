package com.jarvis.wakeword

import android.app.Application

/** Records why the app crashed, so it can be read without a computer. */
class App : Application() {

    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val report = error.stackTraceToString().take(4000)
                Brain.prefs(this).edit().putString("crash", report).commit()
                Extras.download(this, "jarvis-crash-${System.currentTimeMillis()}.txt", "text/plain") {
                    it.write(report.toByteArray())
                }
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
