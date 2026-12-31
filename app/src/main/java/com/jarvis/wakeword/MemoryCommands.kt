package com.jarvis.wakeword

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Spoken or typed control over what is remembered. */
object MemoryCommands {

    private fun day(millis: Long) =
        if (millis <= 0) "before dates were kept" else SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(millis))

    fun handle(context: Context, message: String): String? {
        val said = message.lowercase(Locale.ROOT).trim().trimEnd('.', '!', '?')
        val prefs = Brain.prefs(context)
        val memory = Memory.get(context)

        Regex("^(auto memory|meaning search) (on|off)$").find(said)?.let {
            val on = it.groupValues[2] == "on"
            val auto = it.groupValues[1] == "auto memory"
            prefs.edit().putBoolean(if (auto) "auto_memory" else "meaning_search", on).apply()
            return when {
                auto && on -> "I will now remember plain statements like: my city is Pune. Say: what did you pick up."
                auto -> "I will only remember what you ask me to."
                on -> "Meaning search is on. Memories and questions are sent to Google to compare them."
                else -> "Meaning search is off. I match memories by words."
            }
        }
        if (said == "what did you pick up") {
            val found = memory.records().filter { it.source == "chat" && it.active }
            return if (found.isEmpty()) "I have not picked up anything from chat."
            else found.take(20).joinToString("\n") { "• ${it.content} (${day(it.created)})" }
        }
        if (said == "memory history") {
            val old = memory.records().filter { !it.active }
            return if (old.isEmpty()) "No memory has been replaced yet."
            else "Replaced memories:\n" + old.take(20).joinToString("\n") { "• ${it.content} (${day(it.created)})" }
        }
        Regex("^when did i tell you (?:about |that )?(.+)$").find(said)?.let { found ->
            val matches = memory.find(found.groupValues[1])
            val all = memory.records().filter { r -> matches.any { it.first == r.id } }
            return if (all.isEmpty()) "I have no memory about that."
            else all.take(5).joinToString("\n") {
                "• ${it.content}: ${day(it.created)}, from ${if (it.source == "chat") "our chat" else "your request"}"
            }
        }
        if (prefs.getBoolean("auto_memory", false)) {
            Knowledge.extract(message).forEach { memory.remember(it, "chat") }
        }
        return null
    }
}
