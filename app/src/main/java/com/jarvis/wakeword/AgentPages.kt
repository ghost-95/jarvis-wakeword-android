package com.jarvis.wakeword

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import org.json.JSONArray

/** What each specialist's page shows. Every number is read from the phone; nothing is made up. */
object AgentPages {

    class Page(
        val name: String,
        val role: String,
        val tint: String,
        val art: Int,
        val focus: String,
        val stats: List<Pair<String, String>>,
        val capabilities: List<String>,
        val tasksTitle: String,
        val tasks: List<String>,
        val logTitle: String,
        val says: String,
        val metrics: List<Pair<String, String>>,
        /** Label and what it does: "ask:", "fill:", "open:" or "do:". */
        val actions: List<Pair<String, String>>
    )

    val names = listOf("FRIDAY", "XAVIER", "ROCKET", "FURY", "KAREN", "STRANGE", "VISION")

    /** The small picture alone, without gathering a whole page. */
    fun art(name: String) = when (name) {
        "FRIDAY" -> R.drawable.orb_friday
        "XAVIER" -> R.drawable.orb_xavier
        "ROCKET" -> R.drawable.orb_rocket
        "FURY" -> R.drawable.orb_fury
        "KAREN" -> R.drawable.orb_karen
        "STRANGE" -> R.drawable.orb_strange
        else -> R.drawable.orb_vision
    }

    private fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun list(context: Context, key: String) =
        runCatching { JSONArray(Brain.prefs(context).getString(key, "[]")) }.getOrDefault(JSONArray())

    private fun lines(text: String, count: Int) = text.lines().filter { it.isNotBlank() }.take(count)

    private fun yes(value: Boolean) = if (value) "Allowed" else "Not allowed"

    fun page(context: Context, name: String): Page = when (name) {
        "FRIDAY" -> friday(context)
        "XAVIER" -> xavier(context)
        "ROCKET" -> rocket(context)
        "FURY" -> fury(context)
        "KAREN" -> karen(context)
        "STRANGE" -> strange(context)
        else -> vision(context)
    }

    private fun friday(context: Context): Page {
        val voice = context.getSharedPreferences("voice", Context.MODE_PRIVATE)
        val count = { key: String -> voice.getInt("stat_$key", 0) }
        val answers = count("answers")
        val delay = if (answers == 0) "—" else "${count("answer_millis") / answers / 100 / 10.0}s"
        val log = voice.getString("log", "").orEmpty().lines().filter { it.isNotBlank() }
        return Page("FRIDAY", "Voice, conversation & hearing", "#D58CFF", R.drawable.hero_friday,
            "Operational Focus",
            listOf("STATUS" to if (Guardian.running) "LISTENING" else "OFF", "WAKE-UPS" to "${count("wakes")}",
                "ANSWER DELAY" to delay),
            listOf("Hands-free conversation with follow-ups", "Wake word and interruption",
                "Online hearing with offline backup"),
            "Conversation Counters", lines(VoiceFlow.report(count), 4),
            "Recent Activity", log.lastOrNull() ?: "No voice activity yet.",
            listOf("Follow-ups" to "${count("follow_ups")}", "Interrupts" to "${count("interrupts")}",
                "Retries" to "${count("retries")}",
                "Hands-free" to if (Brain.prefs(context).getBoolean("hands_free", false)) "On" else "Off"),
            listOf("Talk Now" to "do:talk", "Voice Lock" to "do:voicelock", "Voice Log" to "ask:voice log"))
    }

    private fun xavier(context: Context): Page {
        val searches = list(context, "research_log")
        val recent = (0 until minOf(searches.length(), 3)).mapNotNull { searches.optJSONObject(it) }
        val pages = recent.firstOrNull()?.optJSONArray("links")?.length() ?: 0
        return Page("XAVIER", "Research, search & reasoning", "#6FC3FF", R.drawable.hero_xavier,
            "Intelligence Focus",
            listOf("SEARCH KEY" to if (Keys.has(context, "tavily")) "SAVED" else "MISSING",
                "RECENT SEARCHES" to "${searches.length()}", "LAST SOURCES" to "$pages"),
            listOf("Searches several sites at once", "Reads the best pages, not only snippets",
                "Keeps the sources of every search"),
            "Recent Research", recent.map { it.optString("q") }.ifEmpty { listOf("Nothing searched yet.") },
            "Research Memory", "Say \"sources\" to see the pages behind my last search.",
            listOf("Pages read" to "up to 3", "Sites kept" to "up to 12", "Saved" to "${searches.length()}"),
            listOf("Search Web" to "fill:search ", "Check a Claim" to "fill:fact check ",
                "Sports Scores" to "open:SPORTS"))
    }

    private fun rocket(context: Context): Page {
        val faults = list(context, "fault_log")
        return Page("ROCKET", "Coding, automation & repair", "#FF9A4B", R.drawable.hero_rocket,
            "Specialization",
            listOf("BRAIN KEY" to if (Keys.has(context, "gemini")) "SAVED" else "MISSING",
                "FAILURES LOGGED" to "${faults.length()}", "MIC" to yes(granted(context, Manifest.permission.RECORD_AUDIO))),
            listOf("Writes and explains code", "Builds and learns new skills", "Finds why something failed"),
            "Engineering Notes", lines(FaultLog.report(context), 3),
            "Diagnostics", "Say \"what went wrong\" after any error.",
            listOf("Free space" to "${Autopilot.freeGb(context)} GB", "Battery" to "${Autopilot.battery(context)}%"),
            listOf("Write Code" to "fill:write code for ", "Learn a Skill" to "fill:learn a skill that ",
                "Self Test" to "ask:self test"))
    }

    private fun fury(context: Context): Page {
        val missions = Missions.all(context)
        val waiting = missions.count { it.optString("status") == "WAITING_FOR_APPROVAL" } +
            (if (Missions.needingPermission(context) != null) 1 else 0)
        val done = missions.count { it.optString("status") == "COMPLETED" }
        return Page("FURY", "Missions, approvals & safety", "#FF6B6B", R.drawable.hero_fury,
            "Safety Focus",
            listOf("APPROVALS WAITING" to "$waiting", "MISSIONS DONE" to "$done", "HIGH RISK" to "ALWAYS ASK"),
            listOf("Runs missions and checks the saved files", "Asks before sensitive actions",
                "Keeps a log of what was done"),
            "Missions", missions.takeLast(3).reversed().map {
                "${it.optString("goal").take(60)} — ${it.optString("status").lowercase().replace('_', ' ')}"
            }.ifEmpty { listOf("No missions yet.") },
            "Action Log", lines(ActionLog.report(context), 1).firstOrNull() ?: "No actions yet.",
            listOf("Camera" to yes(granted(context, Manifest.permission.CAMERA)),
                "Location" to yes(granted(context, Manifest.permission.ACCESS_COARSE_LOCATION)),
                "Contacts" to yes(granted(context, Manifest.permission.READ_CONTACTS))),
            listOf("Missions" to "do:missions", "Action Log" to "ask:action log", "Permissions" to "do:permissions"))
    }

    private fun karen(context: Context): Page {
        val reminders = list(context, "reminders")
        val now = System.currentTimeMillis()
        val next = (0 until reminders.length()).mapNotNull { reminders.optJSONObject(it) }
            .filter { it.optLong("time") >= now }.sortedBy { it.optLong("time") }
        val clock = java.text.SimpleDateFormat("d MMM, h:mm a", java.util.Locale.US)
        val memories = runCatching { Memory.get(context).all().size }.getOrDefault(0)
        return Page("KAREN", "Personal assistance & scheduling", "#FFC85C", R.drawable.hero_karen,
            "Assist Focus",
            listOf("REMINDERS" to "${next.size}", "MEMORIES" to "$memories", "DOCUMENTS" to "${Library.files(context).size}"),
            listOf("Reminders, calendar and daily brief", "Remembers what you tell it", "Answers from saved documents"),
            "Coming Up", next.take(3).map { "${clock.format(java.util.Date(it.optLong("time")))} — ${it.optString("text")}" }
                .ifEmpty { listOf("Nothing scheduled.") },
            "Assist Log", "Say \"remember ...\" and I will keep it.",
            listOf("Upcoming" to "${next.size}", "Saved facts" to "$memories"),
            listOf("Daily Brief" to "ask:brief me", "Reminders" to "ask:show reminders", "Documents" to "ask:my documents"))
    }

    private fun strange(context: Context): Page {
        val holdings = Portfolios.all(context)
        val watched = Skills.watched(context).count { it.optString("kind") == "stocks" }
        return Page("STRANGE", "Financial intelligence", "#B98CFF", R.drawable.hero_strange,
            "Market Focus",
            listOf("HOLDINGS" to "${holdings.size}", "WATCHED STOCKS" to "$watched",
                "SHARE KEY" to if (Vault.has(context, "finnhub")) "SAVED" else "MISSING"),
            listOf("Tracks your portfolio and watchlist", "Gold, silver, oil, Nifty and Sensex prices",
                "Records spending and budget"),
            "Your Holdings", holdings.take(3).map { it.name }.ifEmpty { listOf("No holdings added yet.") },
            "Insight", "This is information, not financial advice.",
            listOf("Stocks" to "Yahoo Finance", "Funds" to "AMFI", "Crypto" to "CoinGecko"),
            listOf("Finance Screen" to "open:FINANCE", "Portfolio Value" to "ask:my portfolio", "My Budget" to "ask:my budget"))
    }

    private fun vision(context: Context): Page {
        val documents = Library.files(context)
        return Page("VISION", "Camera, images & knowledge", "#5FE3B0", R.drawable.hero_vision,
            "Visual Intelligence",
            listOf("CAMERA" to yes(granted(context, Manifest.permission.CAMERA)), "DOCUMENTS" to "${documents.size}",
                "BRAIN KEY" to if (Keys.has(context, "gemini")) "SAVED" else "MISSING"),
            listOf("Names objects in a camera frame", "Reads photos, PDFs and text files", "Searches saved documents"),
            "Saved Documents", documents.take(3).map { it.name.removeSuffix(".txt") }.ifEmpty { listOf("None saved yet.") },
            "Camera", "I only look when you open the camera and press capture.",
            listOf("Vision" to "Cloud AI", "Documents" to "On phone"),
            listOf("Open Camera" to "open:VISION", "Knowledge Graph" to "do:graph", "Memories" to "do:memories"))
    }
}
