package com.jarvis.wakeword

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.Settings

object PhoneTools {

    /** Returns a reply if the message is a phone command, otherwise null. */
    fun handle(context: Context, message: String): String? {
        val text = message.lowercase().trim().trimEnd('.', '?', '!')
        val words = text.split(Regex("\\s+"))

        if (text in listOf("audio status", "check audio", "check audio status", "sound status")) {
            val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val current = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val maximum = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val percent = (current * 100 / maximum.coerceAtLeast(1))
            val route = when {
                manager.isBluetoothA2dpOn -> "Bluetooth audio"
                manager.isWiredHeadsetOn -> "wired headphones"
                else -> "phone speaker or active system audio route"
            }
            return "Media volume is $percent percent ($current of $maximum). Output route detected: $route. Check the phone's physical volume and Bluetooth settings if sound is still missing."
        }

        if (text in listOf("volume up", "increase volume", "turn up volume", "sound louder")) {
            val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            manager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_RAISE,
                AudioManager.FLAG_SHOW_UI
            )
            val current = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val maximum = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            return "Media volume increased. It is now ${(current * 100 / maximum.coerceAtLeast(1))} percent."
        }

        if (words.size <= 8 && Regex("\\b(torch|flashlight)\\b").containsMatchIn(text)) {
            if (Regex("\\b(off|band|bandh|bujhao)\\b").containsMatchIn(text)) {
                return torch(context, false)
            }
            if (Regex("\\b(on|chalu|jalao)\\b").containsMatchIn(text)) {
                return torch(context, true)
            }
        }

        if (words.size <= 8 && text.contains("battery") &&
            Regex("\\b(my|phone|level|percentage|status|kitni)\\b").containsMatchIn(text)
        ) {
            val manager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            return "Your battery is at $level percent."
        }

        if (Regex("^(please )?(set (an |the )?alarm|wake me|alarm lagao)").containsMatchIn(text)) {
            return alarm(context, text)
        }

        val open = Regex("^(please )?open (.+)$").find(text)
        if (open != null) return openApp(context, open.groupValues[2])

        return null
    }

    private fun torch(context: Context, on: Boolean): String {
        return try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = manager.cameraIdList.first {
                manager.getCameraCharacteristics(it)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            manager.setTorchMode(id, on)
            if (on) "Torch is on." else "Torch is off."
        } catch (e: Exception) {
            "I could not control the torch."
        }
    }

    private fun launch(context: Context, intent: Intent): Boolean {
        // Android blocks opening screens from the background without this permission
        if (!ChatActivity.visible && !Settings.canDrawOverlays(context)) return false
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            false
        }
    }

    private const val BLOCKED =
        "I could not do that. Please allow JARVIS to display over other apps in Settings."

    private fun alarm(context: Context, text: String): String {
        val match = Regex("(\\d{1,2})(?:[:. ]?(\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)?")
            .find(text) ?: return "Tell me the time, for example: set an alarm for 6 30 AM."
        var hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].ifEmpty { "0" }.toInt()
        val half = match.groupValues[3].replace(".", "")
        if (hour > 23 || minute > 59) return "That time does not look right."
        if (half.isEmpty() && hour in 1..12) return "Please repeat the alarm with AM or PM."
        if (half == "pm" && hour < 12) hour += 12
        if (half == "am" && hour == 12) hour = 0

        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val time = "%02d:%02d".format(hour, minute)
        return if (launch(context, intent)) {
            "I asked your clock app to set an alarm for $time. Please check it."
        } else BLOCKED
    }

    private fun openApp(context: Context, name: String): String {
        val manager = context.packageManager
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = manager.queryIntentActivities(query, 0).map {
            it.loadLabel(manager).toString() to it.activityInfo.packageName
        }
        val app = apps.firstOrNull { it.first.equals(name, true) }
            ?: apps.firstOrNull { it.first.contains(name, true) }
            ?: return "I could not find an app called $name."
        val intent = manager.getLaunchIntentForPackage(app.second)
            ?: return "I could not open ${app.first}."
        return if (launch(context, intent)) "Opening ${app.first}." else BLOCKED
    }
}
