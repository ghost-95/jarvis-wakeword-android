package com.jarvis.wakeword

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Environment
import android.os.PersistableBundle
import android.os.StatFs
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.pow

/** Everyday tools. All offline, no extra permissions. */
object Tools {

    fun handle(context: Context, message: String): Pair<String, String>? {
        val text = message.trim().trimEnd('.', '!', '?')
        fun match(pattern: String) =
            Regex("^(?:please )?(?:$pattern)$", RegexOption.IGNORE_CASE).find(text)
        fun core(reply: String) = "CORE" to reply
        val number = "(\\d+(?:\\.\\d+)?)"

        match("(?:set |change )?theme(?: to)? (blue|gold|red|green|purple)")?.let {
            Brain.prefs(context).edit().putString("theme", it.groupValues[1].lowercase()).apply()
            return core("Theme set to ${it.groupValues[1].lowercase()}.")
        }
        match("help|what can you do|show commands")?.let {
            return core(
                "Try: calculate 25*4 · convert 5 km to miles · emi 100000 at 10 for 12 months · " +
                    "gst 500 at 18 · split 900 by 3 · note … · add milk to shopping list · journal … · " +
                    "countdown exam 2027-03-01 · start stopwatch · roll dice · new password · volume 50 · " +
                    "open wifi settings · phone report · search chat … · export chat · " +
                    "present Ravi · save customer Ravi 98… · share that"
            )
        }

        Sentinel.handle(context, message)?.let { return it }

        // 1. Calculator  2. Converter  3. EMI and GST  4. Bill split
        match("(?:calculate|what is|what's)? ?$number% of $number")?.let {
            return core(clean(it.groupValues[1].toDouble() * it.groupValues[2].toDouble() / 100))
        }
        match("(?:calculate|what is|what's) ([\\d.+\\-*/x() ]*\\d[\\d.+\\-*/x() ]*)")?.let {
            val sum = it.groupValues[1].replace("x", "*").replace(" ", "")
            if (sum.none { c -> c in "+-*/" }) return null
            return core(runCatching { clean(solve(sum)) }.getOrDefault("I could not work that out."))
        }
        match("convert $number ?([a-z]+) (?:to|into) ([a-z]+)")?.let {
            val result = convert(
                it.groupValues[1].toDouble(), it.groupValues[2].lowercase(), it.groupValues[3].lowercase()
            ) ?: return core("I can convert km/miles, m/feet, cm/inches, kg/pounds and celsius/fahrenheit.")
            return core("${clean(result)} ${it.groupValues[3]}")
        }
        match("emi (?:of |for )?$number at $number ?%? for (\\d+) months?")?.let {
            val (amount, yearly, months) = it.destructured
            val rate = yearly.toDouble() / 1200
            val count = months.toInt()
            if (count < 1) return core("Months must be at least 1.")
            val emi = if (rate == 0.0) amount.toDouble() / count
                else amount.toDouble() * rate * (1 + rate).pow(count) / ((1 + rate).pow(count) - 1)
            return core("EMI ₹%.0f a month, total ₹%.0f.".format(emi, emi * count))
        }
        match("(?:add )?gst (?:on )?$number at $number ?%?")?.let {
            val base = it.groupValues[1].toDouble()
            val tax = base * it.groupValues[2].toDouble() / 100
            return core("GST ₹%.2f, total ₹%.2f.".format(tax, base + tax))
        }
        match("split $number (?:by|between|among) (\\d+)(?: people)?")?.let {
            val people = it.groupValues[2].toInt()
            if (people < 1) return core("At least one person is needed.")
            return core("₹%.2f each.".format(it.groupValues[1].toDouble() / people))
        }

        // 5. Notes  6. Shopping list  7. Journal
        match("(?:take a )?note(?: that|:)? (.+)")?.let {
            add(context, "notes", it.groupValues[1])
            return "MEMORY" to "Note saved."
        }
        match("(?:show|read)(?: my)? notes")?.let { return "MEMORY" to show(context, "notes") }
        match("clear(?: my)? notes")?.let { return "MEMORY" to clear(context, "notes") }
        match("add (.+) to (?:my |the )?shopping list")?.let {
            add(context, "shopping", it.groupValues[1])
            return "PLANNER" to "Added ${it.groupValues[1]}."
        }
        match("(?:show )?(?:my )?shopping list")?.let { return "PLANNER" to show(context, "shopping") }
        match("clear (?:my |the )?shopping list")?.let { return "PLANNER" to clear(context, "shopping") }
        match("journal(?:\\s*:)? (.+)")?.let {
            add(context, "journal", "${today()}  ${it.groupValues[1]}")
            return "MEMORY" to "Written in your journal."
        }
        match("(?:show|read)(?: my)? journal")?.let { return "MEMORY" to show(context, "journal") }

        // 8. Countdowns  9. Stopwatch
        match("countdown (.+) (\\d{4}-\\d{2}-\\d{2})")?.let {
            val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
            runCatching { format.parse(it.groupValues[2]) }.getOrNull()
                ?: return "PLANNER" to "That date does not exist."
            add(context, "countdowns", "${it.groupValues[2]} ${it.groupValues[1]}")
            return "PLANNER" to "Countdown saved."
        }
        match("(?:show )?(?:my )?countdowns")?.let { return "PLANNER" to countdowns(context) }
        match("start (?:the )?stopwatch")?.let {
            Brain.prefs(context).edit().putLong("stopwatch", System.currentTimeMillis()).apply()
            return core("Stopwatch started.")
        }
        match("stop (?:the )?stopwatch")?.let {
            val start = Brain.prefs(context).getLong("stopwatch", 0)
            if (start == 0L) return core("The stopwatch is not running.")
            Brain.prefs(context).edit().remove("stopwatch").apply()
            val seconds = (System.currentTimeMillis() - start) / 1000
            return core("${seconds / 60} minutes ${seconds % 60} seconds.")
        }

        // 10. Random picks  11. Password
        match("(?:flip|toss) (?:a )?coin")?.let { return core(listOf("Heads.", "Tails.").random()) }
        match("roll (?:a |the )?dice")?.let { return core("You rolled ${(1..6).random()}.") }
        match("(?:choose|pick) between (.+)")?.let {
            val options = it.groupValues[1].split(Regex(",| or | and "))
                .map { o -> o.trim() }.filter { o -> o.isNotEmpty() }
            return core(if (options.isEmpty()) "Give me some options." else "I pick ${options.random()}.")
        }
        match("(?:new|generate(?: a)?) password")?.let {
            val letters = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789!@#%*?"
            val random = SecureRandom()
            val password = String(CharArray(16) { letters[random.nextInt(letters.length)] })
            val clip = ClipData.newPlainText("password", password)
            clip.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            // Never shown, so it does not end up in the chat history
            return core("A 16 character password is on your clipboard. Paste it into a password manager.")
        }

        // 12. Volume  13. Settings shortcuts  14. Phone report
        match("(?:set )?(?:media )?volume (?:to )?(\\d{1,3}) ?%?")?.let {
            val audio = context.getSystemService(AudioManager::class.java)
            val percent = it.groupValues[1].toInt().coerceIn(0, 100)
            val top = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, top * percent / 100, 0)
            return "DEVICE" to "Media volume $percent percent."
        }
        match("open (wi-?fi|bluetooth|display|battery|sound) settings")?.let {
            val action = when (it.groupValues[1].lowercase().replace("-", "")) {
                "wifi" -> Settings.ACTION_WIFI_SETTINGS
                "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                "display" -> Settings.ACTION_DISPLAY_SETTINGS
                "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
                else -> Settings.ACTION_SOUND_SETTINGS
            }
            return "DEVICE" to launch(context, Intent(action), "Opening settings.")
        }
        match("phone report|device report")?.let {
            val battery = context.getSystemService(BatteryManager::class.java)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val disk = StatFs(Environment.getDataDirectory().path)
            return "DEVICE" to "Battery $battery%. Free storage %.1f GB of %.1f GB."
                .format(disk.availableBytes / 1e9, disk.totalBytes / 1e9)
        }

        // 15. Chat search  16. Chat export  17. Share
        match("search (?:my )?chat (?:for )?(.+)")?.let {
            val found = Brain.log.map { line -> Brain.textOf(line) }
                .filter { line -> line.contains(it.groupValues[1], true) }
                .takeLast(5)
            return core(if (found.isEmpty()) "Nothing found." else found.joinToString("\n") { l -> l.take(200) })
        }
        match("export (?:my )?chat")?.let {
            val all = Brain.log.joinToString("\n\n") { Brain.textOf(it) }
            val name = "jarvis-chat-${System.currentTimeMillis()}.txt"
            val done = Extras.download(context, name, "text/plain") { it.write(all.toByteArray()) }
            return "FILES" to if (done) "Saved $name in Downloads." else "Export failed."
        }
        match("share (?:that|it|the last answer)")?.let {
            val last = Brain.log.lastOrNull { it.startsWith("JARVIS: ") }
                ?.let { Brain.textOf(it).removePrefix("JARVIS: ") }
                ?: return core("There is nothing to share yet.")
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, last)
            return core(launch(context, Intent.createChooser(send, "Share"), "Choose where to share it."))
        }

        // 18. Attendance  19. Customer book
        match("(present|absent) ([a-z ]+)")?.let {
            add(context, "attendance", "${today()} ${it.groupValues[2]}: ${it.groupValues[1].lowercase()}")
            return "BUSINESS" to "Marked ${it.groupValues[2]} ${it.groupValues[1].lowercase()}."
        }
        match("(?:show )?attendance")?.let { return "BUSINESS" to show(context, "attendance") }
        match("save customer (.+?) (\\+?\\d[\\d ]{6,})")?.let {
            add(context, "customers", "${it.groupValues[1]}: ${it.groupValues[2]}")
            return "BUSINESS" to "Customer saved."
        }
        match("(?:show )?(?:my )?customers")?.let { return "BUSINESS" to show(context, "customers") }
        return null
    }

    private fun launch(context: Context, intent: Intent, reply: String): String {
        if (!ChatActivity.visible && !Settings.canDrawOverlays(context)) return "Open JARVIS first."
        return runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Brain.handsOff = true
            reply
        }.getOrDefault("No app on this phone can do that.")
    }

    private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun list(context: Context, key: String): JSONArray {
        val saved = Brain.prefs(context).getString("list_$key", "[]")
        return JSONArray(saved)
    }

    private fun add(context: Context, key: String, value: String) {
        val all = list(context, key).put(value)
        Brain.prefs(context).edit().putString("list_$key", all.toString()).apply()
    }

    private fun show(context: Context, key: String): String {
        val all = list(context, key)
        if (all.length() == 0) return "Nothing saved yet."
        return (maxOf(0, all.length() - 20) until all.length()).joinToString("\n") { "• ${all.getString(it)}" }
    }

    private fun clear(context: Context, key: String): String {
        Brain.prefs(context).edit().remove("list_$key").apply()
        return "Cleared."
    }

    private fun countdowns(context: Context): String {
        val all = list(context, "countdowns")
        if (all.length() == 0) return "No countdowns yet."
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val now = format.parse(today())!!.time
        return (0 until all.length()).joinToString("\n") {
            val item = all.getString(it)
            val days = Math.round((format.parse(item.take(10))!!.time - now) / 86400000.0)
            "${item.drop(11)}: " + if (days < 0) "passed" else "$days days"
        }
    }

    private fun convert(value: Double, from: String, to: String): Double? {
        fun unit(name: String) = when (name) {
            "km", "kms" -> "km"; "mile", "miles" -> "mi"; "m", "meter", "meters", "metres" -> "m"
            "ft", "feet", "foot" -> "ft"; "cm" -> "cm"; "inch", "inches" -> "in"
            "kg", "kgs" -> "kg"; "lb", "lbs", "pound", "pounds" -> "lb"
            "c", "celsius" -> "c"; "f", "fahrenheit" -> "f"; else -> name
        }
        val factors = mapOf("km" to "mi" to 0.621371, "m" to "ft" to 3.28084,
            "cm" to "in" to 0.393701, "kg" to "lb" to 2.20462)
        val a = unit(from)
        val b = unit(to)
        if (a == "c" && b == "f") return value * 9 / 5 + 32
        if (a == "f" && b == "c") return (value - 32) * 5 / 9
        factors[a to b]?.let { return value * it }
        factors[b to a]?.let { return value / it }
        return null
    }

    private fun clean(value: Double) =
        if (value % 1.0 == 0.0 && value < 1e15 && value > -1e15) value.toLong().toString()
        else "%.4f".format(value).trimEnd('0').trimEnd('.')

    /** Plus, minus, times, divide and brackets. */
    private fun solve(sum: String): Double {
        var at = 0
        var depth = 0
        fun expression(): Double {
            fun factor(): Double {
                require(++depth < 50)
                val result = when {
                    at < sum.length && sum[at] == '-' -> { at++; -factor() }
                    at < sum.length && sum[at] == '(' -> {
                        at++
                        val inner = expression()
                        require(at < sum.length && sum[at++] == ')')
                        inner
                    }
                    else -> {
                        val start = at
                        while (at < sum.length && (sum[at].isDigit() || sum[at] == '.')) at++
                        sum.substring(start, at).toDouble()
                    }
                }
                depth--
                return result
            }
            fun term(): Double {
                var value = factor()
                while (at < sum.length && sum[at] in "*/") {
                    value = if (sum[at++] == '*') value * factor() else value / factor()
                }
                return value
            }
            var value = term()
            while (at < sum.length && sum[at] in "+-") {
                value = if (sum[at++] == '+') value + term() else value - term()
            }
            return value
        }
        val result = expression()
        require(at == sum.length && !result.isNaN() && !result.isInfinite())
        return result
    }
}
