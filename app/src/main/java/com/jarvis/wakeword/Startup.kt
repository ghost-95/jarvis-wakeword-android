package com.jarvis.wakeword

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.CalendarContract
import android.speech.SpeechRecognizer
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Real startup checks and the greeting. Nothing is reported as working without being looked at. */
object Startup {

    const val OK = 0
    const val LIMITED = 1
    const val DOWN = 2

    class Check(val name: String, val level: Int, val note: String)

    class Report(val agents: List<Check>, val system: List<Check>) {
        val problems get() = (system + agents).filter { it.level != OK }
    }

    private fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun key(context: Context, name: String) = Keys.has(context, name)

    fun online(context: Context): Boolean = runCatching {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        manager.getNetworkCapabilities(manager.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }.getOrDefault(false)

    /** Asks Google whether the Gemini key is accepted. Uses no chat quota. */
    private fun gemini(context: Context): Check {
        val value = Keys.get(context, "gemini").trim()
        if (value.isEmpty()) return Check("Gemini brain", DOWN, "no key saved")
        return runCatching {
            val connection = URL("https://generativelanguage.googleapis.com/v1beta/models?pageSize=1")
                .openConnection() as HttpURLConnection
            connection.connectTimeout = 6000
            connection.readTimeout = 6000
            connection.setRequestProperty("x-goog-api-key", value)
            val code = connection.responseCode
            connection.disconnect()
            when (code) {
                200 -> Check("Gemini brain", OK, "key accepted")
                429 -> Check("Gemini brain", LIMITED, "quota reached")
                else -> Check("Gemini brain", DOWN, "key refused ($code)")
            }
        }.getOrElse { Check("Gemini brain", LIMITED, "could not reach Google") }
    }

    /** Call from a background thread. */
    fun run(context: Context): Report {
        val net = online(context)
        val brain = if (net) gemini(context) else Check("Gemini brain", LIMITED, "no internet")
        val other = Vault.has(context, "groq") || Vault.has(context, "openrouter")
        val thinking = brain.level == OK || (net && other)
        val search = key(context, "tavily")
        val mic = granted(context, Manifest.permission.RECORD_AUDIO)
        val notices = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        val exact = Build.VERSION.SDK_INT < 31 ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        val location = granted(context, Manifest.permission.ACCESS_COARSE_LOCATION)

        val agents = Agents.all.map { agent ->
            fun check(level: Int, note: String) = Check(agent.name, level, note)
            runCatching {
                when (agent.name) {
                    "MEMORY" -> check(OK, "${Memory.get(context).all().size} memories readable")
                    "SCOUT", "MUSIC" -> when {
                        !search -> check(DOWN, "needs a Tavily key")
                        !net -> check(DOWN, "needs internet")
                        else -> check(OK, "key saved")
                    }
                    "CHRONOS" -> if (notices && exact) check(OK, "alarms and alerts allowed")
                        else check(LIMITED, if (notices) "exact alarms are off" else "notifications are off")
                    "DEVICE" -> check(OK, "battery ${Autopilot.battery(context)}%")
                    "LOCATE" -> if (location) check(OK, "location allowed") else check(DOWN, "location not allowed")
                    "BUSINESS" -> check(OK, "${JSONArray(Brain.prefs(context).getString("ledger", "[]")).length()} entries")
                    else -> if (thinking) check(OK, "ready")
                        else check(if (Offline.active(context)) LIMITED else DOWN, if (net) "no working AI key" else "offline")
                }
            }.getOrElse { check(DOWN, it.message?.take(60) ?: "failed") }
        }

        val free = Autopilot.freeGb(context)
        val battery = Autopilot.battery(context)
        val system = listOf(
            Check("Internet", if (net) OK else DOWN, if (net) "connected" else "not connected"),
            brain,
            Check("Microphone", if (mic) OK else DOWN, if (mic) "allowed" else "not allowed"),
            Check("Speech recognition", if (SpeechRecognizer.isRecognitionAvailable(context)) OK else DOWN, "Android service"),
            Check("Voice", if (Vault.has(context, "fish") || Vault.has(context, "eleven")) OK else LIMITED,
                if (Vault.has(context, "fish") || Vault.has(context, "eleven")) "online voice key saved" else "using the phone's voice"),
            Check("Storage", if (free >= 2) OK else LIMITED, "$free GB free"),
            Check("Battery", if (battery > 20) OK else LIMITED, "$battery%"),
            Check("Background autopilot", if (Autopilot.on(context)) OK else LIMITED,
                if (Autopilot.on(context)) "running" else "switched off")
        )
        return Report(agents, system)
    }

    private fun clock(time: Long) = SimpleDateFormat("h:mm a", Locale.US).format(Date(time))

    private fun endOfDay() = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59)
    }.timeInMillis

    /** Today's remaining calendar events and reminders, soonest first. */
    fun today(context: Context): List<String> {
        val now = System.currentTimeMillis()
        val end = endOfDay()
        val found = ArrayList<Pair<Long, String>>()
        if (granted(context, Manifest.permission.READ_CALENDAR)) runCatching {
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
                ContentUris.appendId(it, now)
                ContentUris.appendId(it, end)
            }.build()
            context.contentResolver.query(
                uri, arrayOf(CalendarContract.Instances.BEGIN, CalendarContract.Instances.TITLE),
                null, null, CalendarContract.Instances.BEGIN
            )?.use { while (it.moveToNext() && found.size < 8) found.add(it.getLong(0) to (it.getString(1) ?: "Event")) }
        }
        runCatching {
            val reminders = JSONArray(Brain.prefs(context).getString("reminders", "[]"))
            for (i in 0 until reminders.length()) {
                val item = reminders.getJSONObject(i)
                if (item.getLong("time") in now..end) found.add(item.getLong("time") to item.getString("text"))
            }
        }
        return found.sortedBy { it.first }.map { "${clock(it.first)}  ${it.second}" }
    }

    fun greeting(context: Context, report: Report): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val prefs = Brain.prefs(context)
        val name = prefs.getString("address", "").orEmpty().ifBlank { "Sir" }
        val now = System.currentTimeMillis()
        val back = Greet.isReturn(now, prefs.getLong("greeted_at", 0))
        prefs.edit().putLong("greeted_at", now).apply()
        val hello = if (back) "Welcome back, $name." else Greet.hello(hour, name)
        val words = StringBuilder(hello)
        val broken = report.problems.filter { it.level == DOWN }
        words.append(
            // A second greeting the same morning only mentions what is broken
            if (back && broken.isEmpty()) ""
            else if (report.problems.isEmpty()) " All systems and agents are working."
            else if (broken.isEmpty()) " Everything essential works, with ${report.problems.size} items limited."
            else " ${broken.size} items need attention, starting with ${Crew.shown(broken.first().name).lowercase()}: ${broken.first().note}."
        )
        val events = today(context)
        words.append(Greet.events(events.size, events.firstOrNull().orEmpty().replace("  ", ", ")))
        if (Missions.needingPermission(context) != null) words.append(" A task is waiting for your permission.")
        val ideas = Team.pending(context).size
        if (ideas > 0) words.append(" I also have ${if (ideas == 1) "an idea" else "$ideas ideas"} to share with you.")
        words.append(" " + Greet.closing(hour, (now / 3_600_000L).toInt()))
        return words.toString()
    }
}
