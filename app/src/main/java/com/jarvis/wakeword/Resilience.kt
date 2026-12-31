package com.jarvis.wakeword

/** Remembers how each AI service has been doing, and rests one that keeps failing. Plain Kotlin. */
object Health {

    private const val LONGEST = 600_000L

    private class Record {
        var until = 0L
        var streak = 0
        var calls = 0
        var failures = 0
        var average = 0L
    }

    private val records = HashMap<String, Record>()
    private fun record(name: String) = records.getOrPut(name) { Record() }

    /** How long to rest a service after this error. Zero for errors that waiting will not fix. */
    fun restFor(error: String?): Long {
        val text = error.orEmpty().lowercase()
        return when {
            "429" in text || "usage limit" in text || "rate limit" in text -> 120_000L
            Regex("(error|http) 5\\d\\d").containsMatchIn(text) || "timeout" in text || "timed out" in text -> 30_000L
            else -> 0L
        }
    }

    /** Each further failure in a row doubles the rest, up to ten minutes. */
    @Synchronized
    fun failed(name: String, error: String?, now: Long = System.currentTimeMillis()) {
        val item = record(name)
        item.calls++
        item.failures++
        val rest = restFor(error)
        if (rest > 0) {
            item.until = now + (rest shl item.streak.coerceAtMost(4)).coerceAtMost(LONGEST)
            item.streak++
        }
    }

    @Synchronized
    fun worked(name: String, millis: Long = 0L) {
        val item = record(name)
        item.calls++
        item.streak = 0
        item.until = 0L
        if (millis > 0) item.average = if (item.average == 0L) millis else (item.average * 3 + millis) / 4
    }

    @Synchronized
    fun resting(name: String, now: Long = System.currentTimeMillis()) = (records[name]?.until ?: 0L) > now

    /** Measured answer time, or null before the first success. */
    @Synchronized
    fun speed(name: String): Long? = records[name]?.average?.takeIf { it > 0 }

    /** Healthy services first. A resting one is still tried if nothing else works. */
    fun order(names: List<String>, now: Long = System.currentTimeMillis()): List<String> =
        names.sortedBy { if (resting(it, now)) 1 else 0 }

    @Synchronized
    fun report(now: Long = System.currentTimeMillis()): List<String> = records.map { (name, item) ->
        "$name: ${item.calls} calls, ${item.failures} failed" +
            (if (item.average > 0) ", usually ${item.average / 100 / 10.0}s" else "") +
            (if (item.until > now) ", resting ${(item.until - now) / 1000}s" else "")
    }
}
