package com.jarvis.wakeword

import android.app.AlarmManager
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

/**
 * Phase 5: reminders, repeating tasks and the morning briefing.
 * Android wakes the app with an alarm, so this works with JARVIS closed and after a restart.
 */
object Schedule {

    data class Task(val id: Int, val text: String, val time: Long, val daily: Boolean, val briefing: Boolean)

    const val ACTION_DUE = "com.jarvis.wakeword.TASK_DUE"
    private const val BRIEFING_ID = 1
    private const val DAY = 24 * 60 * 60_000L

    /** Set this while the voice service runs to have alerts spoken as well as shown. */
    @Volatile
    var speak: ((String) -> Unit)? = null

    @Synchronized
    fun list(context: Context): List<Task> = runCatching {
        val all = JSONArray(Brain.prefs(context).getString("tasks", "[]"))
        List(all.length()) { i ->
            val one = all.getJSONObject(i)
            Task(
                one.getInt("id"), one.getString("text"), one.getLong("time"),
                one.optBoolean("daily"), one.optBoolean("briefing")
            )
        }.sortedBy { it.time }
    }.getOrDefault(emptyList())

    @Synchronized
    private fun store(context: Context, tasks: List<Task>) {
        val all = JSONArray()
        tasks.forEach {
            all.put(
                JSONObject().put("id", it.id).put("text", it.text).put("time", it.time)
                    .put("daily", it.daily).put("briefing", it.briefing)
            )
        }
        Brain.prefs(context).edit().putString("tasks", all.toString()).apply()
    }

    @Synchronized
    fun add(context: Context, text: String, time: Long, daily: Boolean, briefing: Boolean = false): Task {
        val prefs = Brain.prefs(context)
        val id = if (briefing) BRIEFING_ID else prefs.getInt("task_next", 100).also {
            prefs.edit().putInt("task_next", it + 1).apply()
        }
        val task = Task(id, text, time, daily, briefing)
        store(context, list(context).filter { it.id != id } + task)
        arm(context)
        return task
    }

    @Synchronized
    fun remove(context: Context, id: Int) {
        store(context, list(context).filter { it.id != id })
        alarms(context)?.cancel(pending(context, id))
    }

    /** Sets an alarm for every saved task. Safe to call any time; needed after a restart. */
    @Synchronized
    fun arm(context: Context) {
        val manager = alarms(context) ?: return
        val now = System.currentTimeMillis()
        val tasks = list(context).map { task ->
            // A repeating task missed while the phone was off moves to its next day
            if (task.daily && task.time < now - 60_000) task.copy(time = following(task.time, now)) else task
        }
        store(context, tasks)
        tasks.forEach { task ->
            val exact = Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()
            val at = maxOf(task.time, now + 1000)
            runCatching {
                if (exact) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context, task.id))
                else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context, task.id))
            }
        }
    }

    private fun following(time: Long, now: Long): Long {
        val next = Calendar.getInstance().apply { timeInMillis = time }
        while (next.timeInMillis <= now) next.add(Calendar.DAY_OF_YEAR, 1) // keeps the clock time across DST
        return next.timeInMillis
    }

    private fun alarms(context: Context) = context.getSystemService(AlarmManager::class.java)

    private fun pending(context: Context, id: Int) = PendingIntent.getBroadcast(
        context, id,
        Intent(context, ScheduleReceiver::class.java).setAction(ACTION_DUE).putExtra("id", id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Called by the alarm. May read the calendar, so it runs off the main thread. */
    fun due(context: Context, id: Int) {
        val task = list(context).firstOrNull { it.id == id } ?: return
        if (task.time > System.currentTimeMillis() + 60_000) {
            arm(context) // an old alarm for a task that has since moved
            return
        }
        val text = if (task.briefing) Briefing.build(context) else "Reminder: ${task.text}"
        Notify.show(context, 5000 + id, if (task.briefing) "Morning briefing" else "Reminder", text)
        runCatching { speak?.invoke(text) }
        if (task.daily) {
            store(context, list(context).map {
                if (it.id == id) it.copy(time = following(it.time, System.currentTimeMillis())) else it
            })
            arm(context)
        } else remove(context, id)
    }

    // ---- Voice and chat commands ----

    private val ignore = RegexOption.IGNORE_CASE
    private val briefingOff = Regex(
        "^(?:please )?(?:turn off|stop|cancel|disable|remove|no more)\\b.*\\bbriefings?\\b", ignore
    )
    private val briefingSet = Regex(
        "\\b(?:set|schedule|give me|turn on|enable|start|move|change|i want)\\b.*\\bbriefings?\\b|" +
            "\\bbrief me\\b.*\\b(?:every|daily|at)\\b|^(?:morning |daily )?briefing (?:at|every)\\b", ignore
    )
    private val briefingNow = Regex(
        "^(?:please )?(?:(?:give me |read |what(?:'s| is) )?(?:my |the )?(?:morning |daily )?briefing|brief me)(?: now| please)?$", ignore
    )
    private val listWords = Regex(
        "^(?:what are|what's|list|show|read|tell me)(?: me)? (?:my |the |all )*(?:reminders|scheduled tasks|tasks|schedule[sd]? tasks)", ignore
    )
    private val cancelAll = Regex("^(?:cancel|delete|remove|clear) all (?:my )?(?:reminders|tasks)", ignore)
    private val cancelOne = Regex(
        "^(?:cancel|delete|remove) (?:my |the )?(?:reminder|task)(?: (?:about|to|for|called))? (.+)$", ignore
    )
    private val remind = Regex(
        "^(?:please )?(?:remind me|set (?:a |an )?(?:reminder|alarm)|add (?:a )?reminder|remember to remind me)\\b[ ,]*(.*)$", ignore
    )

    /** The request in a sentence, without touching the phone, so it can be tested on a PC. */
    sealed class Ask {
        object BriefingOff : Ask()
        object BriefingNow : Ask()
        data class BriefingAt(val time: Long) : Ask()
        object ListAll : Ask()
        object CancelAll : Ask()
        data class Cancel(val words: String) : Ask()
        data class Remind(val text: String, val time: Long, val daily: Boolean) : Ask()
        object RemindWhen : Ask()
    }

    fun parse(message: String, now: Calendar = Calendar.getInstance()): Ask? {
        val text = message.trim().trimEnd('.', '!', '?').trim()
        if (briefingOff.containsMatchIn(text)) return Ask.BriefingOff
        if (briefingNow.matches(text)) return Ask.BriefingNow
        if (briefingSet.containsMatchIn(text)) {
            val found = When.parse(text.replace(Regex("(?:morning |daily )?briefings?", ignore), " "), now)
            if (found != null) return Ask.BriefingAt(found.time)
            // "turn on my morning briefing" with no time means 7 am
            val seven = (now.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 7); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                if (!after(now)) add(Calendar.DAY_OF_YEAR, 1)
            }
            return Ask.BriefingAt(seven.timeInMillis)
        }
        if (cancelAll.containsMatchIn(text)) return Ask.CancelAll
        cancelOne.find(text)?.let { return Ask.Cancel(it.groupValues[1].trim()) }
        if (listWords.containsMatchIn(text)) return Ask.ListAll
        remind.find(text)?.let { match ->
            val found = When.parse(match.groupValues[1], now) ?: return Ask.RemindWhen
            val what = found.rest.replace(Regex("^(?:to|that|about)\\s+", ignore), "")
                .replace(Regex("\\bmy\\b", ignore), "your").replace(Regex("\\bI\\b"), "you")
            return Ask.Remind(what.ifBlank { "your reminder" }, found.time, found.daily)
        }
        return null
    }

    /** Null when the message is not about reminders or the briefing. */
    fun handle(context: Context, message: String): String? {
        val clock = SimpleDateFormat("h:mm a", Locale.US)
        return when (val ask = parse(message) ?: return null) {
            Ask.BriefingOff -> {
                remove(context, BRIEFING_ID)
                "Morning briefing is off."
            }
            Ask.BriefingNow -> Briefing.build(context)
            is Ask.BriefingAt -> {
                add(context, "Morning briefing", ask.time, daily = true, briefing = true)
                "Morning briefing set for ${clock.format(Date(ask.time))} every day." + warning(context)
            }
            Ask.ListAll -> {
                val tasks = list(context)
                if (tasks.isEmpty()) "You have no reminders." else "You have ${tasks.size}. " +
                    tasks.joinToString(" ") { describe(it) }
            }
            Ask.CancelAll -> {
                val tasks = list(context).filter { !it.briefing }
                tasks.forEach { remove(context, it.id) }
                if (tasks.isEmpty()) "You have no reminders." else "Cancelled ${tasks.size} reminders."
            }
            is Ask.Cancel -> {
                val words = ask.words.lowercase().split(" ").filter { it.length > 2 }
                val hit = list(context).filter { !it.briefing }.maxByOrNull { task ->
                    words.count { task.text.lowercase().contains(it) }
                }?.takeIf { task -> words.any { task.text.lowercase().contains(it) } }
                if (hit == null) "I could not find a reminder about ${ask.words}." else {
                    remove(context, hit.id)
                    "Cancelled the reminder to ${hit.text}."
                }
            }
            is Ask.Remind -> {
                add(context, ask.text, ask.time, ask.daily)
                (if (ask.daily) "I will remind you to ${ask.text} every day at ${clock.format(Date(ask.time))}."
                else "I will remind you to ${ask.text} ${PhoneControl.spoken(ask.time)}.") + warning(context)
            }
            Ask.RemindWhen -> "Tell me when, for example: remind me to call the bank tomorrow at 10 am."
        }
    }

    fun describe(task: Task): String {
        val clock = SimpleDateFormat("h:mm a", Locale.US).format(Date(task.time))
        return when {
            task.briefing -> "Morning briefing every day at $clock."
            task.daily -> "${task.text.replaceFirstChar { it.uppercase() }}, every day at $clock."
            else -> "${task.text.replaceFirstChar { it.uppercase() }}, ${PhoneControl.spoken(task.time)}."
        }
    }

    private fun warning(context: Context) =
        if (Notify.allowed(context)) "" else " Allow notifications in Setup, or you will not see it."
}

/** Builds the spoken morning summary from what is on the phone. */
object Briefing {

    /**
     * Optional extra lines such as weather or news, e.g. an AI answer. It runs on a background
     * thread that Android stops after about ten seconds when the app is closed, so keep it quick.
     */
    @Volatile
    var extra: ((Context) -> String?)? = null

    fun build(context: Context): String {
        val now = Calendar.getInstance()
        val hour = now.get(Calendar.HOUR_OF_DAY)
        val greeting = when {
            hour < 12 -> "Good morning"
            hour < 17 -> "Good afternoon"
            else -> "Good evening"
        }
        val lines = mutableListOf(
            "$greeting. It is " + SimpleDateFormat("EEEE, d MMMM", Locale.US).format(now.time) + "."
        )
        val today = PhoneControl.startOfDay(now)
        val events = PhoneControl.eventsSpoken(context, today)
        lines.add(if (events.isEmpty()) "Nothing is on your calendar today." else "On your calendar: $events")
        val tasks = Schedule.list(context).filter {
            !it.briefing && it.time >= now.timeInMillis && it.time < today + 24 * 60 * 60_000L
        }
        if (tasks.isNotEmpty()) lines.add("Reminders today: " + tasks.joinToString(" ") { Schedule.describe(it) })
        runCatching { extra?.invoke(context) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { lines.add(it) }
        return lines.joinToString(" ")
    }
}

/** Receives alarms, and sets them again after a restart, an app update or a clock change. */
class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val result = goAsync()
        Thread {
            try {
                if (intent.action == Schedule.ACTION_DUE) Schedule.due(app, intent.getIntExtra("id", 0))
                else Schedule.arm(app)
            } finally {
                result.finish()
            }
        }.start()
    }
}
