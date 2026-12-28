package com.jarvis.wakeword

import android.content.Context
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What every agent is doing, so JARVIS can report it at any moment. */
object AgentBoard {

    private fun store(context: Context) = context.getSharedPreferences("board", Context.MODE_PRIVATE)

    @Synchronized
    fun set(context: Context, agent: String, task: String, working: Boolean, result: String = "") {
        val entry = JSONObject().put("task", task.take(120)).put("working", working)
            .put("result", result.replace('\n', ' ').take(160)).put("time", System.currentTimeMillis())
        store(context).edit().putString(agent, entry.toString()).apply()
    }

    @Synchronized
    fun clear(context: Context, agent: String) = store(context).edit().remove(agent).apply()

    private fun line(name: String, raw: String): Pair<Long, String>? = runCatching {
        val entry = JSONObject(raw)
        val time = entry.optLong("time")
        val at = SimpleDateFormat("HH:mm", Locale.US).format(Date(time))
        // A job that has been "working" for half an hour was cut off
        val stale = System.currentTimeMillis() - time > 30 * 60_000L
        val state = when {
            !entry.optBoolean("working") -> "done at $at"
            stale -> "stopped without finishing (started $at)"
            else -> "working since $at"
        }
        val result = entry.optString("result")
        time to "• $name: $state. Task: ${entry.optString("task")}" +
            (if (result.isEmpty()) "" else ". Result: $result")
    }.getOrNull()

    private val names get() = (Agents.all.map { it.name.lowercase() } + listOf("factory", "builder", "autopilot", "sentinel", "coder", "scout"))
        .distinct().joinToString("|") { Regex.escape(it) }

    private val ask get() = Regex(
        "^(?:(?:hey |ok )?jarvis[, ]+)?(?:" +
            "what(?:'s| is| are)? (?:he|you|your agents?|the agents?|my agents?|everyone|(?:the )?(?:$names)(?: agent)?) (?:doing|working on)(?: (?:right )?now)?|" +
            "what did (?:he|you|your agents|the agents|(?:the )?(?:$names)(?: agent)?) do(?: today)?|" +
            "(?:agents? |team )?status(?: report)?|report(?: back| status)?)[?.!]*$",
        RegexOption.IGNORE_CASE
    )

    /** The answer to "what is he doing", or null when [message] asks something else. */
    fun answer(context: Context, message: String): String? {
        val text = message.trim()
        if (!ask.matches(text)) return null
        val entries = store(context).all.mapNotNull { (name, raw) -> line(name, raw.toString())?.let { name to it } }
        val named = entries.filter { Regex("\\b${it.first}\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) }
        val missions = Missions.all(context)
            .filter { it.optString("status") in listOf("PENDING", "PLANNING", "RUNNING", "WAITING_FOR_APPROVAL") }
            .takeLast(3)
            .joinToString("\n") { "• Mission: ${it.optString("goal").take(80)} (${it.optString("status").lowercase().replace('_', ' ')})" }
        val lines = (named.ifEmpty { entries }).sortedByDescending { it.second.first }.take(6)
            .joinToString("\n") { it.second.second }
        val autopilot = "Autopilot is ${if (Autopilot.on(context)) "on" else "off"}."
        return listOf(lines.ifEmpty { "No agent has run a task yet." }, missions, autopilot)
            .filter { it.isNotEmpty() }.joinToString("\n")
    }
}
