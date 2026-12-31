package com.jarvis.wakeword

/** What is worth saying aloud. Tables, code and web addresses stay on the screen. */
object Spoken {

    private fun tabular(line: String) = line.trimStart().startsWith("|") || line.count { it == ',' } >= 2 &&
        line.split(",").drop(1).any { it.trim().toDoubleOrNull() != null }

    fun text(answer: String): String {
        val noCode = answer.replace(Regex("```.*?(```|$)", RegexOption.DOT_MATCHES_ALL), " The code is on your screen. ")
        val lines = noCode.split("\n")
        val out = mutableListOf<String>()
        var at = 0
        while (at < lines.size) {
            var end = at
            while (end < lines.size && tabular(lines[end])) end++
            if (end - at >= 3) {
                out.add("The table is on your screen.")
                at = end
            } else {
                out.add(lines[at])
                at++
            }
        }
        return Talk.speakable(out.joinToString("\n")).replace(Regex("https?://\\S+"), "").trim()
    }

    /** A typed or spoken word that only means "be quiet". */
    fun isHush(words: String) = words.lowercase().trim().trimEnd('.', '!') in
        listOf("stop", "stop talking", "quiet", "be quiet", "shut up", "chup")

    /** Silence is sometimes written down as "." and must not be answered. */
    fun isEmpty(words: String) = words.none { it.isLetterOrDigit() }
}
