package com.jarvis.wakeword

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import org.json.JSONArray
import java.io.OutputStream
import java.util.Calendar

/** Tasks, documents, phone actions and the daily briefing. */
object Extras {

    /** Returns (agent name, reply), or null when the message is something else. */
    fun handle(context: Context, message: String): Pair<String, String>? {
        val text = message.trim().trimEnd('.', '!', '?')
        fun match(pattern: String) = Regex("^(?:please )?(?:$pattern)$", RegexOption.IGNORE_CASE).find(text)

        match("add (?:a )?task (.+)")?.let {
            save(context, tasks(context) + it.groupValues[1])
            return "PLANNER" to "Task added: ${it.groupValues[1]}."
        }
        match("(?:show|list)(?: my)? tasks")?.let {
            val all = tasks(context)
            return "PLANNER" to if (all.isEmpty()) "You have no tasks." else
                all.mapIndexed { i, task -> "${i + 1}. $task" }.joinToString("\n")
        }
        match("(?:done|complete|finish|delete) task (\\d+)")?.let {
            val all = tasks(context)
            val index = (it.groupValues[1].toIntOrNull() ?: 0) - 1
            if (index !in all.indices) return "PLANNER" to "There is no task with that number."
            save(context, all.filterIndexed { i, _ -> i != index })
            return "PLANNER" to "Removed: ${all[index]}."
        }
        match("(?:call|dial) (?!me\\b)(.+)")?.let {
            val who = it.groupValues[1]
            val number = numberFor(context, who)
                ?: return "DEVICE" to "I could not find a number for $who. Contacts permission may be needed."
            return "DEVICE" to open(
                context, Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(number)}")),
                "Dialler ready for $who. Press call to confirm."
            )
        }
        match("(?:send (?:a )?)?(?:message|text|sms) (?:to )?(.+?) (?:saying|that) (.+)")?.let {
            val who = it.groupValues[1]
            val number = numberFor(context, who).orEmpty()
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}"))
                .putExtra("sms_body", it.groupValues[2])
            return "DEVICE" to open(context, intent, "Draft ready. Check it and press send.")
        }
        match("(?:navigate|directions|take me) to (.+)")?.let {
            val place = Uri.encode(it.groupValues[1])
            return "DEVICE" to open(
                context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$place")),
                "Opening maps."
            )
        }
        match("(?:add|create) (?:an? )?(?:calendar )?event (.+)")?.let {
            val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, it.groupValues[1])
            return "DEVICE" to open(context, intent, "Check the event and save it.")
        }
        match("brief me (?:every ?day|daily) at (\\d{1,2})(?:[: ](\\d{2}))? ?(a\\.?m|p\\.?m)?\\.?")?.let {
            var hour = it.groupValues[1].toInt()
            val minute = it.groupValues[2].ifEmpty { "0" }.toInt()
            if (it.groupValues[3].startsWith("p", true) && hour < 12) hour += 12
            if (it.groupValues[3].startsWith("a", true) && hour == 12) hour = 0
            if (hour > 23 || minute > 59) return "BRIEF" to "That time does not look right."
            Brain.prefs(context).edit().putInt("daily", hour * 60 + minute).apply()
            scheduleDaily(context)
            return "BRIEF" to "Daily briefing set for %02d:%02d.".format(hour, minute)
        }
        match("(?:stop|cancel) (?:the )?daily (?:briefing|brief)")?.let {
            Brain.prefs(context).edit().remove("daily").apply()
            return "BRIEF" to "Daily briefing stopped."
        }
        return null
    }

    fun tasks(context: Context): List<String> {
        val array = JSONArray(Brain.prefs(context).getString("tasks", "[]"))
        return List(array.length()) { array.getString(it) }
    }

    private fun save(context: Context, tasks: List<String>) {
        Brain.prefs(context).edit().putString("tasks", JSONArray(tasks).toString()).apply()
    }

    private fun open(context: Context, intent: Intent, reply: String): String {
        if (!HudActivity.visible && !Settings.canDrawOverlays(context)) {
            return "Allow opening apps in background in Settings first."
        }
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Brain.handsOff = true
            reply
        } catch (e: Exception) {
            "No app on this phone can do that."
        }
    }

    private fun numberFor(context: Context, who: String): String? {
        if (who.matches(Regex("[+\\d ()-]{3,}"))) return who
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) return null
        val phone = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val uri = Uri.withAppendedPath(
            ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(who)
        )
        return context.contentResolver.query(
            uri, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
    }

    /** Writes [body] to the Downloads folder. */
    fun download(context: Context, name: String, mime: String, write: (OutputStream) -> Unit): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return false
        context.contentResolver.openOutputStream(uri)?.use(write) ?: return false
        return true
    }

    /** True when the file is in Downloads and is not empty. */
    fun saved(context: Context, name: String): Boolean = runCatching {
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Downloads.SIZE),
            "${MediaStore.Downloads.DISPLAY_NAME} = ?", arrayOf(name), null
        )?.use { it.moveToFirst() && it.getLong(0) > 0 } == true
    }.getOrDefault(false)

    fun pdf(context: Context, content: String? = null, fileName: String? = null): String {
        val last = content ?: Brain.log.lastOrNull { it.startsWith("JARVIS: ") }
            ?.removePrefix("JARVIS: ")?.substringBefore('\u0002')
            ?: return "There is no answer to save yet."
        val document = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f }
        val lines = last.split("\n").flatMap { paragraph ->
            if (paragraph.isEmpty()) listOf("") else buildList {
                var rest = paragraph
                while (rest.isNotEmpty()) {
                    var count = paint.breakText(rest, true, 515f, null).coerceAtLeast(1)
                    val space = rest.lastIndexOf(' ', count - 1)
                    if (count < rest.length && space > 0) count = space + 1
                    add(rest.take(count))
                    rest = rest.drop(count)
                }
            }
        }
        lines.chunked(44).forEachIndexed { number, chunk ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, number + 1).create())
            chunk.forEachIndexed { i, line -> page.canvas.drawText(line, 40f, 60f + i * 17, paint) }
            document.finishPage(page)
        }
        val name = fileName ?: "jarvis-${System.currentTimeMillis()}.pdf"
        val saved = download(context, name, "application/pdf") { document.writeTo(it) }
        document.close()
        return if (saved) "Saved $name in Downloads." else "I could not save the PDF."
    }

    fun scheduleDaily(context: Context) {
        val at = Brain.prefs(context).getInt("daily", -1)
        if (at < 0) return
        val time = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, at / 60)
            set(Calendar.MINUTE, at % 60)
            set(Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        val pending = PendingIntent.getBroadcast(
            context, 7001,
            Intent(context, ReminderReceiver::class.java).putExtra("daily", true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        context.getSystemService(AlarmManager::class.java)
            .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time.timeInMillis, pending)
    }
}
