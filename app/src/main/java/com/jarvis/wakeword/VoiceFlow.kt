package com.jarvis.wakeword

/** The rules of a spoken conversation. Plain Kotlin, so they can be tested. */
object VoiceFlow {

    /** How long to wait for someone to start speaking, in milliseconds. */
    const val FIRST_WAIT = 10_000
    const val FOLLOW_UP_WAIT = 6_000

    /** Quiet time that ends a sentence. A very short start gets longer, in case more is coming. */
    fun silenceNeeded(voicedMillis: Int) = if (voicedMillis < 900) 1800 else 1200

    private fun plain(words: String) = words.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N}' ]"), " ")
        .trim().replace(Regex("\\s+"), " ")

    private val DONE = setOf("no", "no thanks", "nothing", "that's all", "that is all", "that's it", "nahi", "bas")

    /** Speech writers often invent these from plain noise. */
    private val NOISE = setOf("you", "thank you", "thanks", "thanks for watching", "okay", "ok", "hmm", "um", "uh", "bye")

    /** In a follow-up, these end the conversation quietly instead of being answered. */
    fun endsFollowUp(words: String) = plain(words).let { it.isEmpty() || it in DONE || it in NOISE }

    /** Lines for the "voice stats" command. */
    fun report(count: (String) -> Int): String {
        val wakes = count("wakes")
        val answers = count("answers")
        return "Wake-ups: $wakes\n" +
            "Woke but heard nothing: ${count("false_wakes")}\n" +
            "Follow-ups without the wake phrase: ${count("follow_ups")}\n" +
            "Interrupted by the wake phrase: ${count("interrupts")}\n" +
            "Hearing retries: ${count("retries")}\n" +
            "Questions answered: $answers" +
            (if (answers > 0) "\nUsual answer delay: ${count("answer_millis") / answers / 100 / 10.0}s" else "")
    }
}
