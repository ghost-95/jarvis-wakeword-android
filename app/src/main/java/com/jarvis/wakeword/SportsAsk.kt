package com.jarvis.wakeword

/** Understands a score question. Plain Kotlin, no Android, so it can be tested. */
object SportsAsk {

    private val SCORE = Regex(
        "\\b(score|scores|scorecard|who is winning|who's winning|whos winning|live match)\\b",
        RegexOption.IGNORE_CASE
    )
    // Older results come from web search, not the live board
    private val PAST = Regex("\\b(yesterday|last (week|month|year|season|match)|history|highest|record|20\\d\\d)\\b", RegexOption.IGNORE_CASE)
    private val OTHER = Regex("\\b(credit|cibil|test score|exam|iq|quiz|game score i|my score)\\b", RegexOption.IGNORE_CASE)
    private val IGNORED = setOf(
        "what", "whats", "the", "score", "scores", "scorecard", "live", "match", "current", "now", "today", "todays",
        "tell", "show", "give", "who", "winning", "please", "jarvis", "hey", "and", "for", "between", "can", "you",
        "cricket", "football", "soccer", "nba", "nfl", "isl", "ipl", "t20", "odi", "test", "league", "premier",
        "liga", "champions", "of", "is", "in", "me", "a", "latest", "right", "kya", "hai", "batao", "ka", "game"
    )

    fun isScore(message: String) = SCORE.containsMatchIn(message) &&
        !PAST.containsMatchIn(message) && !OTHER.containsMatchIn(message)

    /** The sport named in the question, or null when none is. */
    fun sport(message: String): String? {
        val q = message.lowercase()
        fun has(vararg words: String) = words.any { Regex("\\b$it\\b").containsMatchIn(q) }
        return when {
            has("cricket", "ipl", "t20", "odi") || has("test match") -> "Cricket"
            has("nba", "basketball") -> "NBA"
            has("nfl") -> "NFL"
            has("la liga") -> "La Liga"
            has("champions league") -> "Champions League"
            has("isl") -> "ISL"
            has("premier league", "football", "soccer", "epl") -> "Football"
            else -> null
        }
    }

    /** Words that may be team names. */
    fun teams(message: String) = message.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.length >= 2 && it !in IGNORED && it != "vs" }.toSet()

    /** How many of those words the match title has. */
    fun hits(title: String, teams: Set<String>): Int {
        val words = title.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).toSet()
        return teams.count { it in words }
    }
}
