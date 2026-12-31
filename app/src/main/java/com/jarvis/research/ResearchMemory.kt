package com.jarvis.research

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ResearchMemory(private val store: (String, String) -> Unit, private val load: (String) -> String?) {
    private val json = Json { ignoreUnknownKeys = true }
    private val ttlMs = 24 * 3600 * 1000L

    data class Entry(val report: ResearchReport, val storedAt: Long) {
        fun isStale() = System.currentTimeMillis() - storedAt > ttlMs
    }

    fun recall(query: String): Entry? =
        load(key(query))?.let { runCatching { json.decodeFromString<Entry>(it) }.getOrNull() }

    fun store(query: String, report: ResearchReport) {
        store(key(query), json.encodeToString(Entry(report, System.currentTimeMillis())))
    }
    private fun key(q: String) = "research:" + q.lowercase().trim()
}
