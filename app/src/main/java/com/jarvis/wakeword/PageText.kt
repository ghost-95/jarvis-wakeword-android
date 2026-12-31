package com.jarvis.wakeword

/** Picks the readable, relevant part of a web page. Plain Kotlin, so it can be tested. */
object PageText {

    fun paragraphs(html: String): List<String> = html
        .replace(Regex("(?is)<(script|style|noscript|svg|nav|header|footer|form)\\b.*?</\\1>"), " ")
        .replace(Regex("(?i)</(p|div|li|h[1-6]|tr|article|section)>|<br\\s*/?>"), "\n")
        .replace(Regex("<[^>]*>"), " ")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">")
        .lines().map { it.trim().replace(Regex("\\s+"), " ") }
        // Menus and buttons are short; sentences are not
        .filter { it.length >= 60 }.distinct()

    fun relevant(html: String, query: String, limit: Int = 1500): String {
        val words = query.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.length >= 3 }.toSet()
        val all = paragraphs(html)
        val best = all.indices.map { it to words.count { word -> word in all[it].lowercase() } }
            .filter { it.second > 0 }.sortedByDescending { it.second }
        val chosen = mutableListOf<Int>()
        var used = 0
        for ((index, _) in best) {
            if (used >= limit) break
            chosen.add(index)
            used += all[index].length
        }
        return chosen.sorted().joinToString("\n") { all[it] }.take(limit)
    }

    /** Only public web addresses are opened. */
    fun publicHost(host: String): Boolean {
        val name = host.lowercase()
        if ('.' !in name || ':' in name || name.endsWith(".local") || name.endsWith(".internal")) return false
        return !Regex("^(127|10|0|192\\.168|169\\.254|172\\.(1[6-9]|2\\d|3[01]))\\..*|^\\d+$").containsMatchIn(name)
    }
}
