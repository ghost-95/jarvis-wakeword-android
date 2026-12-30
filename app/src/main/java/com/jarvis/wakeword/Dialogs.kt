package com.jarvis.wakeword

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import org.json.JSONArray

/** The settings pop-ups of the one interface. */
object Dialogs {

    fun keys(activity: Activity, saved: () -> Unit = {}) {
        fun field(label: String, key: String) = EditText(activity).apply {
            hint = label
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(Keys.get(activity, key))
        }
        val gemini = field("Gemini API key", "gemini")
        val tavily = field("Tavily API key", "tavily")
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val side = (20 * resources.displayMetrics.density).toInt()
            setPadding(side, side / 2, side, 0)
            addView(gemini)
            addView(tavily)
        }
        AlertDialog.Builder(activity).setTitle("Gemini and Tavily keys").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val first = Keys.set(activity, "gemini", gemini.text.toString())
                val second = Keys.set(activity, "tavily", tavily.text.toString())
                if (!first || !second) android.widget.Toast.makeText(
                    activity, "A key could not be saved securely. Nothing was lost; try again.",
                    android.widget.Toast.LENGTH_LONG
                ).show()
                saved()
            }
            .setNegativeButton("Cancel", null).show()
    }

    fun voiceLock(activity: Activity, stop: () -> Unit, resume: () -> Unit) {
        val on = SpeakerId.enabled(activity)
        val strict = SpeakerId.threshold(activity) > 0.5f
        val options = mutableListOf("Record my voice")
        if (on) {
            options.add(if (strict) "Make it less strict" else "Make it stricter")
            options.add("Turn voice lock off")
        }
        AlertDialog.Builder(activity)
            .setTitle("Voice lock: " + if (on) "ON" else "OFF")
            .setItems(options.toTypedArray()) { _, choice ->
                when (options[choice]) {
                    "Record my voice" -> {
                        // Free the microphone while recording
                        stop()
                        VoiceEnrol.start(activity) { resume() }
                    }
                    "Turn voice lock off" -> SpeakerId.save(activity, emptyList())
                    else -> Brain.prefs(activity).edit()
                        .putFloat("voice_threshold", if (strict) 0.45f else 0.55f).apply()
                }
            }
            .show()
    }

    fun backup(activity: Activity) {
        val list = JSONArray(Memory.get(activity).all().reversed().map { it.second })
        val ok = Extras.download(activity, "jarvis-memories-${System.currentTimeMillis()}.json", "application/json") {
            it.write(list.toString().toByteArray())
        }
        Toast.makeText(activity, if (ok) "Saved to Downloads." else "Backup failed.", Toast.LENGTH_LONG).show()
    }

    fun permissions(activity: Activity) {
        val items = arrayOf("Keep listening when app is closed", "Allow opening apps in background",
            "Allow full-screen reminder alerts")
        AlertDialog.Builder(activity).setTitle("Phone permissions").setItems(items) { _, choice ->
            when (choice) {
                0 -> activity.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                1 -> activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${activity.packageName}")))
                else -> CallActivity.request(activity)
            }
        }.show()
    }

    /** The report of the last crash, once. */
    fun crash(activity: Activity) {
        val report = Brain.prefs(activity).getString("crash", null) ?: return
        Brain.prefs(activity).edit().remove("crash").apply()
        AlertDialog.Builder(activity).setTitle("JARVIS crashed last time").setMessage(report.take(900))
            .setPositiveButton("Copy") { _, _ ->
                activity.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("crash", report))
            }
            .setNegativeButton("Close", null).show()
    }
}
