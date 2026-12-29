package com.jarvis.wakeword

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Reminders {

    private const val CHANNEL = "jarvis_reminders"

    private val DURATION = Regex("\\b(?:in|after)\\s+(\\d{1,4}|an|a|one)\\s+(minutes?|mins?|hours?|hrs?|days?)\\b")
    private val CLOCK = Regex(
        "\\b(?:(tomorrow)\\s+)?at\\s+(\\d{1,2})(?:[:. ](\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)?(?:\\s+(tomorrow))?"
    )

    /** Returns a reply if the message is about reminders, otherwise null. */
    fun handle(context: Context, message: String): String? {
        val text = message.lowercase().trim().trimEnd('.', '?', '!')
        if (Regex("^(?:show |list |what are )?(?:my )?reminders$").matches(text)) return list(context)
        if (Regex("^(?:cancel|delete|remove) all (?:my )?reminders$").matches(text)) {
            return cancel(context, "")
        }
        val one = Regex("^(?:cancel|delete|remove) (?:the |my )?reminder (?:to |about |for )?(.+)$").find(text)
        if (one != null) return cancel(context, one.groupValues[1])
        if (!Regex("^(?:please )?remind me\\b").containsMatchIn(text)) return null

        var rest = text.substringAfter("remind me").trim()
        val time = Calendar.getInstance()
        val duration = DURATION.find(rest)
        val clock = CLOCK.find(rest)
        if (duration != null) {
            val amount = duration.groupValues[1].toIntOrNull() ?: 1
            val unit = duration.groupValues[2]
            val field = when {
                unit.startsWith("m") -> Calendar.MINUTE
                unit.startsWith("h") -> Calendar.HOUR_OF_DAY
                else -> Calendar.DAY_OF_YEAR
            }
            time.add(field, amount)
            rest = rest.removeRange(duration.range)
        } else if (clock != null) {
            var hour = clock.groupValues[2].toInt()
            val minute = clock.groupValues[3].ifEmpty { "0" }.toInt()
            val half = clock.groupValues[4].replace(".", "")
            if (hour > 23 || minute > 59) return "That time does not look right."
            if (half.isEmpty() && hour in 1..12) return "Please say the time with AM or PM."
            if (half == "pm" && hour < 12) hour += 12
            if (half == "am" && hour == 12) hour = 0
            time.set(Calendar.HOUR_OF_DAY, hour)
            time.set(Calendar.MINUTE, minute)
            time.set(Calendar.SECOND, 0)
            val tomorrow = clock.groupValues[1].isNotEmpty() || clock.groupValues[5].isNotEmpty()
            if (tomorrow || time.timeInMillis <= System.currentTimeMillis()) {
                time.add(Calendar.DAY_OF_YEAR, 1)
            }
            rest = rest.removeRange(clock.range)
        } else {
            return "Tell me when, for example: remind me in 10 minutes to drink water."
        }

        val task = rest.trim().removePrefix("to ").removePrefix("that ").removePrefix("about ")
            .trim().ifEmpty { "your reminder" }
        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        val all = load(context)
        all.add(JSONObject().put("id", id).put("time", time.timeInMillis).put("text", task))
        store(context, all)
        schedule(context, id, time.timeInMillis)
        return "I will remind you ${format(time.timeInMillis)}: $task."
    }

    /** Sets a reminder for an exact time. */
    fun add(context: Context, task: String, time: Long): String {
        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        val all = load(context)
        all.add(JSONObject().put("id", id).put("time", time).put("text", task))
        store(context, all)
        schedule(context, id, time)
        return "I will remind you ${format(time)}: $task."
    }

    /** The id and a description of each reminder that contains these words. */
    fun matching(context: Context, words: String): List<Pair<Int, String>> = load(context)
        .filter { it.getString("text").contains(words.trim(), true) }
        .map { it.getInt("id") to "${it.getString("text")} ${format(it.getLong("time"))}" }

    fun remove(context: Context, ids: Set<Int>): Int {
        val all = load(context)
        val found = all.filter { it.getInt("id") in ids }
        val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        found.forEach { manager.cancel(pending(context, it.getInt("id"))) }
        all.removeAll(found)
        store(context, all)
        return found.size
    }

    fun list(context: Context): String {
        val all = load(context).sortedBy { it.getLong("time") }
        if (all.isEmpty()) return "You have no reminders."
        return "Your reminders: " + all.joinToString(". ") {
            "${it.getString("text")}, ${format(it.getLong("time"))}"
        } + "."
    }

    private fun format(time: Long) = "on " + SimpleDateFormat("d MMMM 'at' h:mm a", Locale.US).format(Date(time))

    private fun cancel(context: Context, query: String): String {
        val all = load(context)
        val found = all.filter { it.getString("text").contains(query) }
        if (found.isEmpty()) return "I found no matching reminder."
        val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        found.forEach { manager.cancel(pending(context, it.getInt("id"))) }
        all.removeAll(found)
        store(context, all)
        return "Cancelled ${found.size} reminders."
    }

    private fun load(context: Context): MutableList<JSONObject> {
        val array = JSONArray(Brain.prefs(context).getString("reminders", "[]"))
        return MutableList(array.length()) { array.getJSONObject(it) }
    }

    private fun store(context: Context, all: List<JSONObject>) {
        val array = JSONArray()
        all.forEach { array.put(it) }
        Brain.prefs(context).edit().putString("reminders", array.toString()).apply()
    }

    private fun pending(context: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(
        context, id,
        Intent(context, ReminderReceiver::class.java).putExtra("id", id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun schedule(context: Context, id: Int, time: Long) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()) {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending(context, id))
        } else {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending(context, id))
        }
    }

    /** Alarms are lost on restart, so set them again. */
    fun restore(context: Context) {
        load(context).forEach { schedule(context, it.getInt("id"), it.getLong("time")) }
    }

    /** Today's briefing, shown like any other reminder. */
    fun daily(context: Context) {
        val tasks = Extras.tasks(context)
        val text = "Good day. " + list(context) +
            if (tasks.isEmpty()) "" else " Tasks: ${tasks.joinToString(", ")}."
        val all = load(context)
        all.add(JSONObject().put("id", 7002).put("time", System.currentTimeMillis()).put("text", text))
        store(context, all)
        fire(context, 7002)
    }

    /** Shows one occurrence of a daily reminder. */
    fun note(context: Context, text: String) {
        val id = 7200 + (text.hashCode() and 0xfff)
        val all = load(context)
        all.removeAll { it.getInt("id") == id }
        all.add(JSONObject().put("id", id).put("time", System.currentTimeMillis()).put("text", text))
        store(context, all)
        fire(context, id)
    }

    fun fire(context: Context, id: Int) {
        val all = load(context)
        val due = all.firstOrNull { it.getInt("id") == id } ?: return
        all.remove(due)
        store(context, all)

        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "JARVIS Reminders", NotificationManager.IMPORTANCE_HIGH)
        )
        val call = PendingIntent.getActivity(
            context, id,
            Intent(context, CallActivity::class.java)
                .putExtra(CallActivity.EXTRA_TEXT, due.getString("text"))
                .putExtra(CallActivity.EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        manager.notify(
            id,
            Notification.Builder(context, CHANNEL)
                .setContentTitle("Reminder")
                .setContentText(due.getString("text"))
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentIntent(call)
                .setFullScreenIntent(call, true)
                .setCategory(Notification.CATEGORY_ALARM)
                .setAutoCancel(true)
                .build()
        )
        Brain.load(context)
        Brain.show("JARVIS: Reminder: ${due.getString("text")}")
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) Daily.scheduleAll(context)
        val repeat = intent.getStringExtra("repeat")
        if (repeat != null) {
            Reminders.note(context, repeat)
        } else if (intent.getBooleanExtra("daily", false)) {
            if (Brain.prefs(context).contains("daily")) {
                Reminders.daily(context)
                Extras.scheduleDaily(context)
            }
        } else if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Reminders.restore(context)
            Extras.scheduleDaily(context)
        }
        else Reminders.fire(context, intent.getIntExtra("id", 0))
    }
}
