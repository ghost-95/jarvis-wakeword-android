package com.jarvis.wakeword

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** How much a search result can be trusted. Plain Kotlin, so it can be tested. */
object SearchQuality {

    private val OFFICIAL = listOf(".gov", ".gov.in", ".nic.in", ".edu", ".ac.in", ".int")
    private val ESTABLISHED = listOf("reuters.com", "apnews.com", "bbc.com", "bbc.co.uk", "thehindu.com",
        "indianexpress.com", "espncricinfo.com", "espn.com", "icc-cricket.com", "britannica.com", "nature.com")
    private val OPEN = listOf("reddit.com", "quora.com", "facebook.com", "instagram.com", "tiktok.com",
        "pinterest.com", "x.com", "twitter.com")

    private fun under(domain: String, site: String) = domain == site || domain.endsWith(".$site")

    fun credibility(domain: String): Int {
        val name = domain.lowercase(Locale.ROOT)
        return when {
            OFFICIAL.any { name.endsWith(it) } -> 30
            ESTABLISHED.any { under(name, it) } -> 20
            OPEN.any { under(name, it) } -> -20
            else -> 0
        }
    }

    private fun shingles(text: String): Set<String> {
        val words = text.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.isNotEmpty() }
        return if (words.size < 5) setOf(words.joinToString(" "))
        else words.windowed(5).map { it.joinToString(" ") }.toSet()
    }

    /** The same story copied to another site should not count twice. */
    fun sameStory(first: String, second: String): Boolean {
        if (first.length < 60 || second.length < 60) return false
        val a = shingles(first)
        val b = shingles(second)
        val shared = a.count { it in b }
        return shared.toDouble() / (a.size + b.size - shared) > 0.6
    }

    private fun millis(date: String): Long? = listOf("yyyy-MM-dd", "EEE, dd MMM yyyy HH:mm:ss z")
        .firstNotNullOfOrNull { pattern ->
            runCatching {
                SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(date)?.time
            }.getOrNull()
        }

    /** A warning to put beside a date, or nothing when it is recent. */
    fun ageNote(date: String?, now: Long): String {
        if (date == null) return "date unknown"
        val at = millis(date) ?: return date
        val days = (now - at) / 86_400_000
        return when {
            days < -1 -> "$date, dated in the future, so doubtful"
            days > 30 -> "$date, $days days old"
            else -> date
        }
    }

    fun links(text: String): List<String> = Regex("https?://[^\\s)\\]>\"']+").findAll(text)
        .map { it.value.trimEnd('.', ',', ';', ':') }.distinct().take(20).toList()
}
