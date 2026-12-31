package com.jarvis.wakeword

import kotlin.math.sqrt

/** Rules about what a memory means. Plain Kotlin, so they can be tested. */
object Knowledge {

    private val SUBJECT = Regex("^(my [\\p{L}\\p{M} ']{2,40}?) (?:is|are)(?: now)? .+", RegexOption.IGNORE_CASE)

    /** "my city is Pune" and "my city is now Delhi" are about the same thing. */
    fun subject(memory: String): String? =
        SUBJECT.find(memory.trim())?.groupValues?.get(1)?.lowercase()?.replace(Regex("\\s+"), " ")

    fun importance(memory: String): Int =
        if (Regex("\\b(deadline|always|never|important|prefer|goal|decision)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(memory)) 3 else 1

    private val SECRET = Regex(
        "\\b(password|passcode|pin|otp|cvv|card|account number|aadhaar|passport|pan number|api key|token)\\b|\\d{6,}",
        RegexOption.IGNORE_CASE
    )

    private val PERSONAL = Regex(
        "^(?:my [\\p{L}\\p{M} ']{2,40}? (?:is|are) .{1,120}|i (?:prefer|like|love|work at|work as|live in|study) .{2,120})$",
        RegexOption.IGNORE_CASE
    )

    /** Plain statements about yourself worth keeping. Never secrets, questions or requests. */
    fun extract(message: String): List<String> = message.split(Regex("(?<=[.!?\\n])\\s+"))
        .map { it.trim().trimEnd('.', '!') }
        .filter { PERSONAL.matches(it) && !it.endsWith("?") && !SECRET.containsMatchIn(it) }
        .take(3)

    fun similarity(a: FloatArray, b: FloatArray): Double {
        if (a.size != b.size || a.isEmpty()) return 0.0
        var dot = 0.0
        var first = 0.0
        var second = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            first += a[i] * a[i]
            second += b[i] * b[i]
        }
        return if (first == 0.0 || second == 0.0) 0.0 else dot / (sqrt(first) * sqrt(second))
    }
}
