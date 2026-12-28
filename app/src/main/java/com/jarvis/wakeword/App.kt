package com.jarvis.wakeword

import android.app.Application

/** Records why the app crashed, so it can be read without a computer. */
class App : Application() {

    override fun onCreate() {
        super.onCreate()
        SkillFactory.attach(this)
        // Clear disabled online voice credentials once, on the next app launch.
        val voiceCleanup = Brain.prefs(this)
        if (!voiceCleanup.getBoolean("voice_providers_removed_v1", false)) {
            listOf("eleven", "eleven_voice", "fish", "fish_voice", "fish_model")
                .forEach { Vault.put(this, it, "") }

            voiceCleanup.edit()
                .remove("voice_choice")
                .putBoolean("voice_providers_removed_v1", true)
                .apply()

            cacheDir.listFiles()
                ?.filter { it.name == "voice.mp3" || it.name.startsWith("voice-") }
                ?.forEach { runCatching { it.delete() } }
        }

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
