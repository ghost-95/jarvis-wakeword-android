package com.jarvis.wakeword

/** Turns an error into plain words, with keys removed. Plain Kotlin, so it can be tested. */
object Faults {

    private val SECRETS = listOf(
        Regex("(?i)(key|token|authorization|password)([=:]\\s*)[^\\s&\"']+"),
        Regex("(?i)bearer\\s+[A-Za-z0-9._-]+"),
        Regex("\\b(AIza|sk-|gsk_|tvly-|ghp_)[A-Za-z0-9_-]{6,}"),
        Regex("\\b[A-Za-z0-9_-]{32,}\\b")
    )

    fun scrub(text: String): String =
        SECRETS.fold(text) { value, secret -> secret.replace(value, "[hidden]") }.take(300)

    /** The likely cause and what to try. */
    fun explain(message: String): Pair<String, String> {
        val said = message.lowercase()
        fun has(vararg words: String) = words.any { it in said }
        fun code(number: String) = Regex("\\b$number\\b").containsMatchIn(said)
        return when {
            has("unable to resolve host", "failed to connect", "network", "could not reach") ->
                "no working internet connection" to "Check mobile data or Wi-Fi, then ask again."
            has("timeout", "timed out") -> "the service was too slow" to "Try again in a minute."
            code("429") || has("quota", "rate limit") ->
                "a free usage limit was reached" to "Wait, or add another key in the Keys screen."
            code("401") || code("403") || has("api key", "unauthor") ->
                "a key is missing or refused" to "Open the Keys screen and check that key."
            code("404") || has("not found") ->
                "something that was asked for is not there" to "Update the app, or check the name you gave."
            code("500") || code("502") || code("503") || has("overloaded", "unavailable") ->
                "the service itself is having trouble" to "Try again later."
            has("permission", "securityexception") ->
                "Android has not allowed this" to "Open the phone's settings for JARVIS and allow it."
            has("outofmemory", "no space", "enospc") ->
                "the phone ran short of memory or storage" to "Close other apps or free some space."
            else -> "not a cause I recognise" to "Say: run diagnostics. If it repeats, send me a screenshot."
        }
    }
}
