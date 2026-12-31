package com.jarvis.wakeword

import android.content.Context
import android.content.Intent
import java.util.UUID

/**
 * The home screen is open to other apps (launcher and sharing), so its commands are obeyed
 * only when they carry a secret that only JARVIS knows.
 */
object Guard {

    private const val EXTRA = "jarvis_token"
    const val PREF = "internal_token"

    @Synchronized
    private fun token(context: Context): String {
        val prefs = Brain.prefs(context)
        return prefs.getString(PREF, null)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString(PREF, it).commit() }
    }

    fun mark(context: Context, intent: Intent): Intent = intent.putExtra(EXTRA, token(context))

    fun trusted(context: Context, intent: Intent): Boolean = intent.getStringExtra(EXTRA) == token(context)
}
