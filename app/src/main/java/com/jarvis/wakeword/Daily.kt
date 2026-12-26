package com.jarvis.wakeword

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Repeating reminders, spending, habits, stock, payment QR and custom agents. All work offline. */
object Daily {

    fun handle(context: Context, message: String): Pair<String, String>? {
        val text = message.trim().trimEnd('.', '!', '?')
        fun match(pattern: String) =
            Regex("^(?:please )?(?:$pattern)$", RegexOption.IGNORE_CASE).find(text)

        match("remind me (?:every ?day|daily) at (\\d{1,2})(?:[: ](\\d{2}))? ?(a\\.?m\\.?|p\\.?m\\.?)? (?:to )?(.+)")?.let {
            var hour = it.groupValues[1].toInt()
            val minute = it.groupValues[2].ifEmpty { "0" }.toInt()
            if (it.groupValues[3].startsWith("p", true) && hour < 12) hour += 12
            if (it.groupValues[3].startsWith("a", true) && hour == 12) hour = 0
            if (hour > 23 || minute > 59) return "CHRONOS" to "That time does not look right."
            val all = list(context, "repeats")
            all.put(JSONObject().put("at", hour * 60 + minute).put("text", it.groupValues[4]))
            save(context, "repeats", all)
            scheduleAll(context)
            return "CHRONOS" to "I will remind you daily at %02d:%02d.".format(hour, minute)
        }
        match("(?:stop|cancel|delete) (?:all )?(?:daily|repeating) reminders")?.let {
            val all = list(context, "repeats")
            for (i in 0 until all.length()) alarm(context).cancel(pending(context, i, ""))
            save(context, "repeats", JSONArray())
            return "CHRONOS" to "Daily reminders stopped."
        }

        match("(?:i )?spent (\\d+)(?: rupees)? (?:on |for )?(.+)")?.let {
            val all = list(context, "spending")
            all.put(JSONObject().put("day", day()).put("amount", it.groupValues[1].toLong())
                .put("note", it.groupValues[2].lowercase()))
            save(context, "spending", all)
            return "BUSINESS" to "Noted ₹${it.groupValues[1]} on ${it.groupValues[2]}." + Skills.warning(context)
        }
        match("(?:show )?my spending")?.let {
            val all = list(context, "spending")
            val month = (0 until all.length()).map { all.getJSONObject(it) }
                .filter { it.getString("day").startsWith(day().take(7)) }
            val parts = month.groupBy { it.getString("note") }
                .map { group -> group.key to group.value.sumOf { it.getLong("amount") } }
                .sortedByDescending { it.second }
            return "BUSINESS" to "This month: ₹${month.sumOf { it.getLong("amount") }}" +
                parts.take(8).joinToString("") { "\n${it.first}: ₹${it.second}" }
        }

        match("(?:habit done|i did my habit) (.+)")?.let {
            val habits = map(context, "habits")
            val name = it.groupValues[1].lowercase()
            val old = habits.optJSONObject(name)
            val last = old?.getString("day")
            val streak = when (last) {
                day() -> old.getInt("streak")
                day(-1) -> old.getInt("streak") + 1
                else -> 1
            }
            habits.put(name, JSONObject().put("day", day()).put("streak", streak))
            save(context, "habits", habits)
            return "PLANNER" to "$name: $streak day streak."
        }
        match("(?:show )?my habits")?.let {
            val habits = map(context, "habits")
            val lines = habits.keys().asSequence().map { name ->
                val habit = habits.getJSONObject(name)
                val alive = habit.getString("day") in listOf(day(), day(-1))
                "$name: ${if (alive) habit.getInt("streak") else 0} days" +
                    if (habit.getString("day") == day()) " ✓" else ""
            }.toList()
            return "PLANNER" to if (lines.isEmpty()) "No habits yet. Say: habit done walking."
                else lines.joinToString("\n")
        }

        match("(?:add )?stock (\\d+) (.+)")?.let {
            return "BUSINESS" to stock(context, it.groupValues[2], it.groupValues[1].toLong())
        }
        match("(?:sold|used) (\\d+) (.+)")?.let {
            val name = it.groupValues[2].lowercase()
            if (map(context, "stock").has(name)) {
                return "BUSINESS" to stock(context, name, -it.groupValues[1].toLong())
            }
        }
        match("(?:show )?(?:my )?(?:stock|inventory)")?.let {
            val all = map(context, "stock")
            val lines = all.keys().asSequence().map { name ->
                val left = all.getLong(name)
                "$name: $left" + if (left < 5) "  ⚠ low" else ""
            }.toList()
            return "BUSINESS" to if (lines.isEmpty()) "No stock yet. Say: stock 20 tea."
                else lines.joinToString("\n")
        }

        match("(?:set )?(?:my )?upi(?: id)?(?: is| to)? ([\\w.\\-]+@\\w+)")?.let {
            Brain.prefs(context).edit().putString("upi", it.groupValues[1]).apply()
            return "BUSINESS" to "UPI ID saved: ${it.groupValues[1]}. Check it is correct."
        }
        match("(?:show |make )?(?:upi |payment )qr(?: code)?(?: (?:for )?(\\d+))?(?: rupees)?")?.let {
            return "BUSINESS" to qr(context, it.groupValues[1])
        }

        match("create agent (\\w+)\\s*(?::| who| that)\\s*(.+)")?.let {
            val agents = map(context, "agents").put(it.groupValues[1].lowercase(), it.groupValues[2])
            save(context, "agents", agents)
            return "CORE" to "Agent ready. Start with \"${it.groupValues[1]},\" to use it."
        }
        return null
    }

    /** The prompt of a custom agent the message is addressed to, plus the question. */
    fun custom(context: Context, message: String): String? {
        val found = Regex("^(\\w+)[,:] (.+)", RegexOption.DOT_MATCHES_ALL).find(message.trim()) ?: return null
        val role = map(context, "agents").optString(found.groupValues[1].lowercase())
        if (role.isEmpty()) return null
        return "Act as this assistant: $role\nQuestion: ${found.groupValues[2]}"
    }

    fun tasksAndReminders(context: Context) =
        "Tasks: ${Extras.tasks(context).joinToString("; ")}\nReminders: ${Reminders.list(context)}"

    fun scheduleAll(context: Context) {
        val all = list(context, "repeats")
        for (i in 0 until all.length()) {
            val item = all.getJSONObject(i)
            val at = item.getInt("at")
            val time = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, at / 60)
                set(Calendar.MINUTE, at % 60)
                set(Calendar.SECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
            }
            alarm(context).setInexactRepeating(
                AlarmManager.RTC_WAKEUP, time.timeInMillis, AlarmManager.INTERVAL_DAY,
                pending(context, i, item.getString("text"))
            )
        }
    }

    private fun alarm(context: Context) = context.getSystemService(AlarmManager::class.java)

    private fun pending(context: Context, index: Int, text: String) = PendingIntent.getBroadcast(
        context, 7100 + index,
        Intent(context, ReminderReceiver::class.java).putExtra("repeat", text),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun day(offset: Int = 0): String {
        val date = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, offset) }.time
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(date)
    }

    private fun list(context: Context, key: String) =
        JSONArray(Brain.prefs(context).getString(key, "[]").orEmpty())

    private fun map(context: Context, key: String) =
        JSONObject(Brain.prefs(context).getString(key, "{}").orEmpty())

    private fun save(context: Context, key: String, value: Any) {
        Brain.prefs(context).edit().putString(key, value.toString()).apply()
    }

    private fun stock(context: Context, item: String, change: Long): String {
        val all = map(context, "stock")
        val name = item.lowercase()
        val left = all.optLong(name) + change
        if (left < 0) return "Only ${all.optLong(name)} $name in stock."
        save(context, "stock", all.put(name, left))
        return "$name: $left left." + if (left < 5) " Running low." else ""
    }

    /** A QR the customer scans to pay. JARVIS never sends money. */
    private fun qr(context: Context, amount: String): String {
        val id = Brain.prefs(context).getString("upi", "").orEmpty()
        if (id.isEmpty()) return "First say: set UPI yourname@bank."
        if (Build.VERSION.SDK_INT < 29) return "This needs Android 10 or newer."
        val name = Brain.prefs(context).getString("brand", "").orEmpty().ifEmpty { "Payment" }
        var link = "upi://pay?pa=$id&pn=${Uri.encode(name)}&cu=INR"
        if (amount.isNotEmpty()) link += "&am=$amount"
        val bits = MultiFormatWriter().encode(link, BarcodeFormat.QR_CODE, 800, 800)
        val pixels = IntArray(800 * 800) { if (bits.get(it % 800, it / 800)) Color.BLACK else Color.WHITE }
        val picture = Bitmap.createBitmap(pixels, 800, 800, Bitmap.Config.ARGB_8888)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "upi-qr-${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return "I could not save the QR."
        context.contentResolver.openOutputStream(uri)
            ?.use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (ChatActivity.visible || Settings.canDrawOverlays(context)) {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/png")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                )
                Brain.handsOff = true
            }
        }
        return "QR for $id saved in Pictures. Check the name your customer sees before they pay."
    }
}
