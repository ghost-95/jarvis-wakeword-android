package com.jarvis.wakeword

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import java.io.File

/** Finds what is wrong, says what it would change, and changes it only after you approve. */
object Repair {

    private class Fix(val what: String, val apply: (Context) -> Unit)

    private var waiting: List<Fix> = emptyList()
    private var asked = 0L

    fun handle(context: Context, message: String): String? {
        val text = message.lowercase().trim().trimEnd('.', '!', '?').removePrefix("please ")
        return when {
            Regex("(?:repair|fix|heal) (?:yourself|jarvis)|check your weaknesses?|find your weaknesses?").matches(text) ->
                propose(context)
            text == "approve repair" || text == "approve repairs" -> run(context)
            text == "cancel repair" -> {
                waiting = emptyList()
                "Nothing was changed."
            }
            else -> null
        }
    }

    private fun size(folder: File) = folder.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    private fun online(context: Context): Boolean {
        val net = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return net.getNetworkCapabilities(net.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    private fun open(context: Context, action: String, own: Boolean) {
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (own) intent.data = Uri.parse("package:${context.packageName}")
        context.startActivity(intent)
    }

    private fun propose(context: Context): String {
        val fixes = ArrayList<Fix>()
        val notes = ArrayList<String>()
        val prefs = Brain.prefs(context)
        val ready = Keys.ready(context)
        if (ready.isEmpty()) notes.add("No AI key is saved. Say: api keys.")
        val chosen = prefs.getString("ai_provider", "auto").orEmpty()
        if (chosen != "auto" && chosen !in ready && ready.isNotEmpty())
            fixes.add(Fix("Switch the AI from $chosen, which has no key, to auto") {
                Brain.prefs(it).edit().putString("ai_provider", "auto").apply()
            })
        if (prefs.getBoolean("offline", false) && online(context))
            fixes.add(Fix("Turn offline mode off, as the internet is working") {
                Brain.prefs(it).edit().putBoolean("offline", false).apply()
            })
        val cache = size(context.cacheDir)
        if (cache > 50_000_000)
            fixes.add(Fix("Clear ${cache / 1_000_000} MB of temporary files, including unsaved documents") {
                it.cacheDir.listFiles()?.forEach { f -> f.deleteRecursively() }
            })
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            fixes.add(Fix("Open app settings so you can allow the microphone") {
                open(it, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true)
            })
        val power = context.getSystemService(PowerManager::class.java)
        if (power != null && !power.isIgnoringBatteryOptimizations(context.packageName))
            fixes.add(Fix("Open battery settings so Android stops putting JARVIS to sleep") {
                open(it, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, false)
            })
        val faults = FaultLog.report(context)
        waiting = fixes
        asked = System.currentTimeMillis()
        val seen = if (faults.startsWith("Nothing")) "" else "\n\nRecent failures:\n$faults"
        val plan = if (fixes.isEmpty()) "I found nothing I can repair by myself."
        else "I can do this:\n" + fixes.mapIndexed { i, f -> "${i + 1}. ${f.what}" }.joinToString("\n") +
            "\n\nSay: approve repair, or cancel repair."
        return (notes + plan).joinToString("\n") + seen +
            "\n\nFor a full test of every service, say: self test."
    }

    private fun run(context: Context): String {
        val fixes = waiting.takeIf { System.currentTimeMillis() - asked < 10 * 60_000 }.orEmpty()
        waiting = emptyList()
        if (fixes.isEmpty()) return "There is no repair waiting. Say: repair yourself."
        return fixes.joinToString("\n") { fix ->
            val done = runCatching { fix.apply(context) }.isSuccess
            if (done) ActionLog.add(context, "Repair: ${fix.what}")
            (if (done) "Done: " else "Failed: ") + fix.what
        }
    }
}
