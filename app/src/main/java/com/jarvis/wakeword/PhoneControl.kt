package com.jarvis.wakeword

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.telephony.SmsManager
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Phase 4: calls, messages, calendar and navigation by voice.
 * Nothing is called, sent or saved until the user says yes.
 */
object PhoneControl {

    enum class Kind { CALL, TEXT, EVENT, ROUTE, AGENDA }

    data class Person(val name: String, val number: String)

    /** What the user asked for, filled in step by step. */
    class Request(val kind: Kind) {
        var who = ""
        var person: Person? = null
        var body = ""
        var app = "sms"
        var title = ""
        var time = 0L
        var place = ""
    }

    private enum class Step { PICK, BODY, CONFIRM }

    private var request: Request? = null
    private var step = Step.CONFIRM
    private var choices: List<Person> = emptyList()
    private var asked = 0L
    private const val PATIENCE = 90_000L

    private val ignore = RegexOption.IGNORE_CASE
    private val yes = Regex(
        "^(yes|yeah|yep|yup|sure|ok|okay|confirm|do it|go ahead|send it|call (?:him|her|them)|haan|ha|ji haan|theek hai)\\b", ignore
    )
    private val no = Regex("^(no|nope|nah|cancel|stop|don't|do not|never ?mind|nahi|nahin|mat karo)\\b", ignore)

    private val callWords = Regex("^(?:please )?(?:call|ring|phone|dial|make a call to)\\s+(.+)$", ignore)
    private val textTo = Regex(
        "^(?:please )?(?:send (?:an? )?)?(text|message|sms|whatsapp)(?: message)?(?: to)?\\s+(.+)$", ignore
    )
    private val saying = Regex("\\s+(?:saying|that says|and say|and tell (?:him|her|them)|that)\\s+|\\s*[:,]\\s+", ignore)
    private val eventWords = Regex(
        "^(?:please )?(?:add|create|schedule|put|set up|book)\\s+(.*\\b(?:calendar|event|meeting|appointment)\\b.*)$", ignore
    )
    private val routeWords = Regex(
        "^(?:please )?(?:navigate|directions|get directions|take me|drive|route|start navigation)\\s+(?:me\\s+)?to\\s+(.+)$", ignore
    )
    private val agendaWords = Regex(
        "\\b(what(?:'s| is| do i have) on my (?:calendar|schedule)|my (?:calendar|schedule|agenda) for|" +
            "do i have (?:any|a) (?:meetings?|events?|appointments?)|what(?:'s| is) my (?:schedule|agenda))\\b", ignore
    )
    private val filler = Regex(
        "\\b(?:an?|the|new|calendar|event|meeting|appointment|to my|in my|on my|called|named|titled|for me)\\b", ignore
    )

    /** Reads the request out of a sentence. No Android calls, so it can be tested on a PC. */
    fun parse(message: String, now: Calendar = Calendar.getInstance()): Request? {
        val text = message.trim().trimEnd('.', '!', '?').trim()

        if (agendaWords.containsMatchIn(text)) {
            val day = now.clone() as Calendar
            if (text.contains("day after tomorrow", true)) day.add(Calendar.DAY_OF_YEAR, 2)
            else if (text.contains("tomorrow", true)) day.add(Calendar.DAY_OF_YEAR, 1)
            return Request(Kind.AGENDA).apply { time = startOfDay(day) }
        }
        eventWords.find(text)?.let { match ->
            val found = When.parse(match.groupValues[1], now) ?: return@let
            var title = filler.replace(found.rest, " ").replace(Regex("\\s+"), " ").trim()
            if (title.startsWith("with ", true)) title = "Meeting $title"
            return Request(Kind.EVENT).apply {
                this.title = title.ifBlank { "Meeting" }.replaceFirstChar { it.uppercase() }
                time = found.time
            }
        }
        routeWords.find(text)?.let {
            return Request(Kind.ROUTE).apply { place = it.groupValues[1].trim() }
        }
        textTo.find(text)?.let { match ->
            val rest = match.groupValues[2]
            val cut = saying.find(rest)
            val who: String
            val body: String
            if (cut != null) {
                who = rest.substring(0, cut.range.first)
                body = rest.substring(cut.range.last + 1)
            } else {
                // "text mum I am late": the first word is the name
                who = rest.substringBefore(' ')
                body = rest.substringAfter(' ', "")
            }
            if (who.lowercase() in listOf("me", "us", "it", "this", "that", "from")) return null
            return Request(Kind.TEXT).apply {
                this.who = who.trim()
                this.body = body.trim().replaceFirstChar { it.uppercase() }
                app = if (match.groupValues[1].equals("whatsapp", true)) "whatsapp" else "sms"
            }
        }
        callWords.find(text)?.let {
            val who = it.groupValues[1]
                .replace(Regex("\\s+(?:please|now|for me|on (?:the )?(?:phone|mobile|speaker))$", ignore), "").trim()
            if (who.lowercase() in listOf("me", "it", "us") || who.split(" ").size > 4) return null
            return Request(Kind.CALL).apply { this.who = who }
        }
        return null
    }

    /** Handles the reply to a question JARVIS asked. Null when nothing is waiting. */
    @Synchronized
    fun answer(context: Context, message: String): String? {
        val current = request ?: return null
        if (System.currentTimeMillis() - asked > PATIENCE) {
            request = null
            return null
        }
        val text = message.trim().trimEnd('.', '!', '?')
        // While dictating a message, "No, I can't come" is the message itself
        val stop = if (step == Step.BODY) Regex("^(cancel|never ?mind|stop)$", ignore).matches(text)
        else no.containsMatchIn(text)
        if (stop) {
            request = null
            return "Cancelled."
        }
        return when (step) {
            Step.PICK -> {
                val index = listOf("first", "second", "third", "fourth", "fifth")
                    .indexOfFirst { text.contains(it, true) }
                val person = choices.getOrNull(index)
                    ?: choices.firstOrNull { it.name.equals(text, true) }
                    ?: choices.singleOrNull { it.name.contains(text, true) }
                if (person == null) {
                    request = null
                    null
                } else {
                    current.person = person
                    advance(context, current)
                }
            }
            Step.BODY -> {
                current.body = text.replaceFirstChar { it.uppercase() }
                advance(context, current)
            }
            Step.CONFIRM -> {
                request = null
                if (yes.containsMatchIn(text)) run(context, current) else null
            }
        }
    }

    /** Starts a new request. Null when the message is not a phone command. */
    @Synchronized
    fun start(context: Context, message: String): String? {
        val wanted = parse(message) ?: return null
        if (wanted.kind == Kind.AGENDA) return agenda(context, wanted.time)
        return advance(context, wanted)
    }

    private fun advance(context: Context, wanted: Request): String {
        request = null
        if (wanted.kind == Kind.CALL || wanted.kind == Kind.TEXT) {
            if (wanted.person == null) {
                val number = wanted.who.takeIf { Regex("^\\+?[\\d\\s-]{3,}$").matches(it) }
                if (number != null) {
                    wanted.person = Person(number, number)
                } else {
                    if (!granted(context, Manifest.permission.READ_CONTACTS)) {
                        return "I need the Contacts permission to find ${wanted.who}. " +
                            "Turn it on in Setup, or say the number."
                    }
                    val people = contacts(context, wanted.who)
                    when (people.size) {
                        0 -> return "I could not find ${wanted.who} in your contacts."
                        1 -> wanted.person = people[0]
                        else -> {
                            choices = people.take(5)
                            return wait(wanted, Step.PICK, "I found " +
                                choices.joinToString(", ") { it.name } + ". Which one?")
                        }
                    }
                }
            }
            if (wanted.kind == Kind.TEXT && wanted.body.isBlank()) {
                return wait(wanted, Step.BODY, "What should the message to ${wanted.person!!.name} say?")
            }
        }
        val person = wanted.person
        val question = when (wanted.kind) {
            Kind.CALL -> "Call ${label(person!!)}?"
            Kind.TEXT -> (if (wanted.app == "whatsapp") "WhatsApp" else "Text") +
                " ${label(person!!)}: \"${wanted.body}\"?"
            Kind.EVENT -> "Add \"${wanted.title}\" to your calendar for ${spoken(wanted.time)}?"
            Kind.ROUTE -> "Start navigation to ${wanted.place}?"
            Kind.AGENDA -> return agenda(context, wanted.time)
        }
        return wait(wanted, Step.CONFIRM, "$question Say yes or no.")
    }

    private fun wait(wanted: Request, next: Step, question: String): String {
        request = wanted
        step = next
        asked = System.currentTimeMillis()
        return question
    }

    private fun label(person: Person) =
        if (person.name == person.number) person.number else "${person.name} on ${person.number}"

    private fun run(context: Context, wanted: Request): String = runCatching {
        when (wanted.kind) {
            Kind.CALL -> {
                val number = Uri.fromParts("tel", wanted.person!!.number, null)
                val direct = granted(context, Manifest.permission.CALL_PHONE)
                val intent = Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, number)
                open(context, intent, "Call ${wanted.person!!.name}",
                    if (direct) "Calling ${wanted.person!!.name}."
                    else "The number is ready. Press the call button.")
            }
            Kind.TEXT -> text(context, wanted)
            Kind.EVENT -> event(context, wanted)
            Kind.ROUTE -> {
                val place = Uri.encode(wanted.place)
                val maps = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$place"))
                    .setPackage("com.google.android.apps.maps")
                val intent = if (maps.resolveActivity(context.packageManager) != null) maps
                else Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$place"))
                open(context, intent, "Navigate to ${wanted.place}", "Starting navigation to ${wanted.place}.")
            }
            Kind.AGENDA -> agenda(context, wanted.time)
        }
    }.getOrElse {
        FaultLog.add(context, "A phone action", it.message)
        "That did not work: ${it.message ?: it.javaClass.simpleName}"
    }.also { result ->
        val who = wanted.person?.name?.let { " to $it" }.orEmpty()
        if (wanted.kind != Kind.AGENDA) ActionLog.add(context, "${wanted.kind}$who, after you said yes: $result")
    }

    private fun text(context: Context, wanted: Request): String {
        val person = wanted.person!!
        if (wanted.app == "whatsapp") {
            val digits = person.number.filter { it.isDigit() }
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://wa.me/$digits?text=${Uri.encode(wanted.body)}")
            )
            listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { name ->
                runCatching { context.packageManager.getPackageInfo(name, 0) }.isSuccess
            }?.let { intent.setPackage(it) }
            return open(context, intent, "WhatsApp to ${person.name}",
                "The WhatsApp message to ${person.name} is ready. Press send.")
        }
        if (granted(context, Manifest.permission.SEND_SMS)) {
            val sms = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java)
            else @Suppress("DEPRECATION") SmsManager.getDefault()
            sms.sendMultipartTextMessage(person.number, null, sms.divideMessage(wanted.body), null, null)
            return "Message sent to ${person.name}."
        }
        val draft = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", person.number, null))
            .putExtra("sms_body", wanted.body)
        return open(context, draft, "Message to ${person.name}",
            "The message to ${person.name} is ready. Press send.")
    }

    private fun event(context: Context, wanted: Request): String {
        val end = wanted.time + 60 * 60_000
        if (granted(context, Manifest.permission.WRITE_CALENDAR) &&
            granted(context, Manifest.permission.READ_CALENDAR)
        ) {
            val calendar = calendarId(context)
            if (calendar != null) {
                val values = ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, calendar)
                    put(CalendarContract.Events.TITLE, wanted.title)
                    put(CalendarContract.Events.DTSTART, wanted.time)
                    put(CalendarContract.Events.DTEND, end)
                    put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                }
                val saved = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                if (saved != null) {
                    val id = ContentUris.parseId(saved)
                    context.contentResolver.insert(
                        CalendarContract.Reminders.CONTENT_URI,
                        ContentValues().apply {
                            put(CalendarContract.Reminders.EVENT_ID, id)
                            put(CalendarContract.Reminders.MINUTES, 10)
                            put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                        }
                    )
                    return "Added \"${wanted.title}\" for ${spoken(wanted.time)}."
                }
            }
        }
        val editor = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, wanted.title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, wanted.time)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
        return open(context, editor, "Add ${wanted.title}", "The event is ready in your calendar. Press save.")
    }

    private fun calendarId(context: Context): Long? {
        val columns = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL
        )
        var fallback: Long? = null
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI, columns,
            "${CalendarContract.Calendars.VISIBLE} = 1", null, null
        )?.use { rows ->
            while (rows.moveToNext()) {
                if (rows.getInt(2) < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) continue
                if (rows.getInt(1) == 1) return rows.getLong(0)
                if (fallback == null) fallback = rows.getLong(0)
            }
        }
        return fallback
    }

    /** Events between [from] and [to], as start time and title. */
    fun events(context: Context, from: Long, to: Long): List<Pair<Long, String>> {
        if (!granted(context, Manifest.permission.READ_CALENDAR)) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .also { ContentUris.appendId(it, from); ContentUris.appendId(it, to) }.build()
        val found = mutableListOf<Pair<Long, String>>()
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(CalendarContract.Instances.BEGIN, CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.ALL_DAY),
                null, null, CalendarContract.Instances.BEGIN + " ASC"
            )?.use { rows ->
                while (rows.moveToNext()) {
                    val title = rows.getString(1)?.takeIf { it.isNotBlank() } ?: "Untitled event"
                    found.add((if (rows.getInt(2) == 1) 0L else rows.getLong(0)) to title)
                }
            }
        }
        return found.distinct()
    }

    /** "At 9:30 AM, Standup. At 2:00 PM, Dentist." Empty when the day is free. */
    fun eventsSpoken(context: Context, dayStart: Long): String {
        val clock = SimpleDateFormat("h:mm a", Locale.US)
        return events(context, dayStart, dayStart + 24 * 60 * 60_000L - 1).joinToString(" ") {
            if (it.first == 0L) "All day, ${it.second}." else "At ${clock.format(Date(it.first))}, ${it.second}."
        }
    }

    private fun agenda(context: Context, dayStart: Long): String {
        if (!granted(context, Manifest.permission.READ_CALENDAR)) {
            return "I need the Calendar permission to read your schedule. Turn it on in Setup."
        }
        val today = startOfDay(Calendar.getInstance())
        val day = when (dayStart) {
            today -> "today"
            today + 24 * 60 * 60_000L -> "tomorrow"
            else -> "on " + SimpleDateFormat("EEEE", Locale.US).format(Date(dayStart))
        }
        val list = eventsSpoken(context, dayStart)
        return if (list.isEmpty()) "Your calendar is clear $day." else "Here is your calendar $day. $list"
    }

    fun startOfDay(day: Calendar): Long = (day.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** "today at 5:00 PM", "tomorrow at 9:00 AM", "Monday 4 January at 9:00 AM" */
    fun spoken(time: Long): String {
        val today = startOfDay(Calendar.getInstance())
        val clock = SimpleDateFormat("h:mm a", Locale.US).format(Date(time))
        val day = when (time - today) {
            in 0 until 86_400_000L -> "today"
            in 86_400_000L until 2 * 86_400_000L -> "tomorrow"
            else -> SimpleDateFormat("EEEE d MMMM", Locale.US).format(Date(time))
        }
        return "$day at $clock"
    }

    private fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Android blocks apps in the background from opening screens; then an alert is shown to tap. */
    private fun open(context: Context, intent: Intent, title: String, done: String): String {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (context is Activity || Settings.canDrawOverlays(context)) {
            context.startActivity(intent)
            return done
        }
        return if (Notify.show(context, 4100, title, "Tap to continue", intent)) {
            "I have put it in your notifications. Tap it to continue."
        } else {
            "Android will not let me open that from the background. Allow \"Display over other apps\" in Setup."
        }
    }

    private fun contacts(context: Context, name: String): List<Person> {
        val rows = mutableListOf<Triple<String, String, Int>>()
        context.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE),
            "${Phone.DISPLAY_NAME} LIKE ?", arrayOf("%$name%"), null
        )?.use {
            while (it.moveToNext()) {
                val number = it.getString(1) ?: continue
                rows.add(Triple(it.getString(0) ?: continue, number, it.getInt(2)))
            }
        }
        val exact = rows.filter { it.first.equals(name, true) }
        val words = rows.filter { row -> row.first.split(" ").any { it.equals(name, true) } }
        return (exact.ifEmpty { words }.ifEmpty { rows })
            .sortedBy { if (it.third == Phone.TYPE_MOBILE) 0 else 1 }
            .distinctBy { it.first.lowercase() }
            .map { Person(it.first, it.second) }
    }
}
