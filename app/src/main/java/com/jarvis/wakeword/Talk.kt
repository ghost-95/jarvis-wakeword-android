package com.jarvis.wakeword

/** Small rules that make talking feel natural. Plain Kotlin, so they can be tested. */
object Talk {

    const val SPOKEN_STYLE = "\nThis turn is spoken aloud. Answer the way you would say it: usually two to four " +
        "short sentences, no markdown, lists or web addresses. If the person asks for detail, steps or " +
        "the full answer, give all of it."

    private fun plain(words: String) = words.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N} ]"), " ")
        .trim().replace(Regex("\\s+"), " ")

    fun wantsRepeat(words: String) = plain(words) in setOf("repeat", "repeat that", "say that again",
        "say it again", "come again", "pardon", "what did you say", "phir se bolo", "dobara bolo")

    fun wantsTime(words: String) = plain(words) in setOf("wait", "hold on", "one second", "one minute",
        "give me a second", "give me a minute", "ruko", "ek minute")

    /** A sound that is not a question: keep listening. */
    fun onlyFiller(words: String) = plain(words) in setOf("um", "umm", "uh", "uhh", "hmm", "hm", "er",
        "thanks for watching", "jarvis", "jarvis hinglish")

    /** A question from JARVIS deserves a longer wait for the reply. */
    fun followUpWait(answer: String, handsFree: Boolean) = when {
        handsFree -> 20_000
        answer.trim().endsWith("?") -> 12_000
        else -> 8_000
    }

    /** Markdown signs should not be read out. */
    fun speakable(text: String) = text
        .replace(Regex("\\[([^\\]]+)]\\(https?://[^)]+\\)"), "$1")
        .replace(Regex("(?m)^\\s*#{1,6}\\s*"), "")
        .replace(Regex("(?m)^\\s*[-*•]\\s+"), "")
        .replace("**", "").replace("__", "").replace("`", "")
}
