package com.jarvis.wakeword

/** Remembers which AI service just failed, so the next request tries a healthy one first. Plain Kotlin. */
object Health {

    private val until = HashMap<String, Long>()

    /** How long to rest a service after this error. Zero for errors that waiting will not fix. */
    fun restFor(error: String?): Long {
        val text = error.orEmpty().lowercase()
        return when {
            "429" in text || "usage limit" in text || "rate limit" in text -> 120_000L
            Regex("error 5\\d\\d").containsMatchIn(text) || "timeout" in text || "timed out" in text -> 30_000L
            else -> 0L
        }
    }

    @Synchronized
    fun failed(name: String, error: String?, now: Long = System.currentTimeMillis()) {
        val rest = restFor(error)
        if (rest > 0) until[name] = now + rest
    }

    @Synchronized
    fun worked(name: String) {
        until.remove(name)
    }

    /** Healthy services first. A resting one is still tried if nothing else works. */
    @Synchronized
    fun order(names: List<String>, now: Long = System.currentTimeMillis()): List<String> =
        names.sortedBy { if ((until[it] ?: 0L) > now) 1 else 0 }
}
