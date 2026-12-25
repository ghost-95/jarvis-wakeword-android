package com.jarvis.wakeword

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Language, natural voice, credit book, invoices, chart, routines and full backup. */
object More {

    private val secret = setOf("gemini", "tavily", "model", "smart_model", "face", "crash")

    fun handle(context: Context, message: String): Pair<String, String>? {
        val text = message.trim().trimEnd('.', '!', '?')
        val prefs = Brain.prefs(context)
        fun match(pattern: String) =
            Regex("^(?:please )?(?:$pattern)$", RegexOption.IGNORE_CASE).find(text)

        match("(?:speak|talk|reply)(?: in)? (hindi|hinglish|english)")?.let {
            val wanted = it.groupValues[1].lowercase()
            prefs.edit().putString("lang", wanted).apply()
            return "CORE" to "I will use $wanted from now on."
        }
        match("(?:read|say) (?:that|it)(?: naturally| again)?|natural voice")?.let {
            return "CORE" to speak(context)
        }

        // Credit book
        match("(?:udhaar|credit) (?:to )?(.+?) (\\d+)(?: rupees)?")?.let {
            return "BUSINESS" to credit(context, it.groupValues[1], it.groupValues[2].toLong())
        }
        match("(.+?) (?:paid|returned) (?:me )?(\\d+)(?: rupees)?")?.let {
            val name = it.groupValues[1].lowercase()
            if (book(context).has(name)) {
                return "BUSINESS" to credit(context, name, -it.groupValues[2].toLong())
            }
        }
        match("(?:show )?(?:udhaar|credit)(?: list| book)?")?.let {
            val all = book(context)
            val lines = all.keys().asSequence().filter { all.getLong(it) != 0L }
                .map { "$it: ₹${all.getLong(it)}" }.toList()
            return "BUSINESS" to
                if (lines.isEmpty()) "Nobody owes you anything." else lines.joinToString("\n")
        }
        match("(?:make |create )?(?:an )?invoice (?:for )?(.+?) (\\d+)(?: rupees)? for (.+)")?.let {
            val today = SimpleDateFormat("d MMMM yyyy", Locale.US).format(Date())
            val bill = "INVOICE\n${prefs.getString("brand", "")}\nDate: $today\n\n" +
                "Billed to: ${it.groupValues[1]}\nItem: ${it.groupValues[3]}\n\n" +
                "Total: Rs ${it.groupValues[2]}"
            return "BUSINESS" to Extras.pdf(context, bill)
        }
        match("(?:show )?(?:monthly |sales )chart")?.let { return "BUSINESS" to chart(context) }
        match("(?:set )?(?:my )?brand(?: name)?(?: is| to)? (.+)")?.let {
            prefs.edit().putString("brand", it.groupValues[1]).apply()
            return "CREATOR" to "Your posts and invoices will carry ${it.groupValues[1]}."
        }

        // Routines
        match("(?:create|make|add) (?:a )?routine (.+?)(?:\\s*:| to| does) (.+)")?.let {
            val all = routines(context).put(it.groupValues[1].lowercase(), it.groupValues[2])
            prefs.edit().putString("routines", all.toString()).apply()
            return "PLANNER" to "Saved. Say \"${it.groupValues[1]}\" to run it."
        }
        match("(?:show|list)(?: my)? routines")?.let {
            val all = routines(context)
            val lines = all.keys().asSequence().map { "$it: ${all.getString(it)}" }.toList()
            return "PLANNER" to if (lines.isEmpty()) "No routines yet." else lines.joinToString("\n")
        }
        match("delete routine (.+)")?.let {
            val all = routines(context)
            val name = it.groupValues[1].lowercase()
            if (!all.has(name)) return "PLANNER" to "There is no routine called $name."
            all.remove(name)
            prefs.edit().putString("routines", all.toString()).apply()
            return "PLANNER" to "Deleted routine $name."
        }
        match("(?:backup everything|full backup)")?.let { return "FILES" to backup(context) }
        return null
    }

    /** The steps of the routine the user named, or null. */
    fun steps(context: Context, message: String): List<String>? {
        val name = message.trim().trimEnd('.', '!').lowercase().removePrefix("run ").removeSuffix(" routine")
        val all = routines(context)
        if (!all.has(name)) return null
        return all.getString(name).split(Regex(",| then ", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            // A routine cannot start another routine, so it can never loop
            .filter { it.isNotEmpty() && !all.has(it.lowercase().removePrefix("run ")) }
    }

    private fun routines(context: Context) =
        JSONObject(Brain.prefs(context).getString("routines", "{}").orEmpty())

    private fun book(context: Context) =
        JSONObject(Brain.prefs(context).getString("udhaar", "{}").orEmpty())

    private fun credit(context: Context, who: String, amount: Long): String {
        val all = book(context)
        val name = who.lowercase()
        val due = all.optLong(name) + amount
        Brain.prefs(context).edit().putString("udhaar", all.put(name, due).toString()).apply()
        return "$name now owes you ₹$due."
    }

    private fun chart(context: Context): String {
        val all = JSONArray(Brain.prefs(context).getString("ledger", "[]"))
        val months = sortedMapOf<String, Double>()
        for (i in 0 until all.length()) {
            val entry = all.getJSONObject(i)
            if (entry.getString("kind") != "sale") continue
            val month = entry.getString("day").take(7)
            months[month] = (months[month] ?: 0.0) + entry.getDouble("amount")
        }
        if (months.isEmpty()) return "No sales recorded yet."
        val top = months.values.maxOf { it }.coerceAtLeast(1.0)
        return months.entries.toList().takeLast(6).joinToString("\n") {
            "${it.key}  ${"▇".repeat((it.value / top * 12).toInt().coerceAtLeast(1))}  ₹%.0f".format(it.value)
        }
    }

    private fun backup(context: Context): String {
        val saved = JSONObject()
        Brain.prefs(context).all.forEach { (key, value) ->
            if (key in secret || value == null || value is Set<*>) return@forEach
            val type = when (value) {
                is Boolean -> "b"
                is Int -> "i"
                is Long -> "l"
                is Float -> "f"
                else -> "s"
            }
            saved.put(key, JSONArray().put(type).put(value.toString()))
        }
        val all = JSONObject()
            .put("prefs", saved)
            .put("chat", JSONArray(Brain.log.toList()))
            .put("memories", JSONArray(Memory.get(context).all().reversed().map { it.second }))
        val name = "jarvis-backup-${System.currentTimeMillis()}.json"
        val done = Extras.download(context, name, "application/json") {
            it.write(all.toString().toByteArray())
        }
        return if (done) "Saved $name in Downloads. API keys are not included." else "Backup failed."
    }

    fun restore(context: Context, text: String): String {
        val all = runCatching { JSONObject(text) }.getOrNull()
        val saved = all?.optJSONObject("prefs") ?: return "That is not a JARVIS backup."
        val edit = Brain.prefs(context).edit()
        saved.keys().forEach { key ->
            if (key in secret) return@forEach
            val item = saved.getJSONArray(key)
            val value = item.getString(1)
            when (item.getString(0)) {
                "b" -> edit.putBoolean(key, value.toBoolean())
                "i" -> edit.putInt(key, value.toInt())
                "l" -> edit.putLong(key, value.toLong())
                "f" -> edit.putFloat(key, value.toFloat())
                else -> edit.putString(key, value)
            }
        }
        edit.apply()
        val memories = all.optJSONArray("memories") ?: JSONArray()
        val known = Memory.get(context).all().map { it.second }.toSet()
        for (i in 0 until memories.length()) {
            val memory = memories.getString(i)
            if (memory !in known) Memory.get(context).remember(memory)
        }
        all.optJSONArray("chat")?.let { chat ->
            Brain.restoreChat(List(chat.length()) { chat.getString(it) })
        }
        return "Backup restored."
    }

    /** Reads the last answer with a Gemini voice. Returns a short status. */
    private fun speak(context: Context): String {
        val prefs = Brain.prefs(context)
        val key = prefs.getString("gemini", "").orEmpty()
        if (key.isBlank()) return "Please add your Gemini API key in Settings."
        val last = Brain.log.lastOrNull { it.startsWith("JARVIS: ") }
            ?.let { Brain.textOf(it).removePrefix("JARVIS: ") }
            ?: return "There is nothing to read yet."
        return runCatching {
            val body = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts",
                    JSONArray().put(JSONObject().put("text", last.take(1500))))))
                .put("generationConfig", JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put("speechConfig", JSONObject().put("voiceConfig", JSONObject()
                        .put("prebuiltVoiceConfig", JSONObject().put("voiceName", "Charon")))))
            val url = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/" +
                    "gemini-3.8-flash-lite-tts:generateContent"
            )
            val connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.connectTimeout = 30000
            connection.readTimeout = 60000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("x-goog-api-key", key)
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            if (connection.responseCode != 200) {
                return "The natural voice is unavailable (error ${connection.responseCode})."
            }
            val reply = connection.inputStream.bufferedReader().use { it.readText() }
            val data = JSONObject(reply).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
                .getJSONObject("inlineData").getString("data")
            play(Base64.decode(data, Base64.DEFAULT))
            "Done."
        }.getOrElse { "The natural voice failed: ${it.message}" }
    }

    /** Plays 24 kHz mono 16-bit audio and waits for it to finish. */
    private fun play(audio: ByteArray) {
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(24000)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(audio.size)
            .build()
        track.write(audio, 0, audio.size)
        track.play()
        Thread.sleep(audio.size / 48L + 200)
        track.release()
    }
}
