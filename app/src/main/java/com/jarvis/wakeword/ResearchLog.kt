package com.jarvis.wakeword

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What was looked up, and where the answers came from. Kept on the phone, last twenty only. */
object ResearchLog {

    private fun read(context: Context) =
        runCatching { JSONArray(Brain.prefs(context).getString("research_log", "[]")) }.getOrDefault(JSONArray())

    @Synchronized
    fun add(context: Context, query: String, links: List<String>) {
        val old = read(context)
        val entry = JSONObject().put("q", query.take(200)).put("at", System.currentTimeMillis())
            .put("links", JSONArray(links.take(12)))
        val kept = JSONArray().put(entry)
        for (i in 0 until minOf(old.length(), 19)) kept.put(old.get(i))
        Brain.prefs(context).edit().putString("research_log", kept.toString()).apply()
    }

    /** The pages behind the last search. */
    fun sources(context: Context): String {
        val last = read(context).optJSONObject(0) ?: return "Nothing has been searched yet."
        val links = last.optJSONArray("links") ?: JSONArray()
        return "Sources for \"${last.optString("q")}\":\n" +
            (0 until links.length()).joinToString("\n") { "${it + 1}. ${links.optString(it)}" }
    }

    fun history(context: Context): String {
        val all = read(context)
        if (all.length() == 0) return "Nothing has been searched yet."
        val day = SimpleDateFormat("d MMM, h:mm a", Locale.US)
        return (0 until all.length()).mapNotNull { all.optJSONObject(it) }
            .joinToString("\n") { "• ${it.optString("q")} (${day.format(Date(it.optLong("at")))})" }
    }
}
