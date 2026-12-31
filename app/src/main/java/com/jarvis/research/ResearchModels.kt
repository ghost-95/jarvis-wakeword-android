package com.jarvis.research

import kotlinx.serialization.Serializable

@Serializable enum class ClaimStatus { SUPPORTED, CONTRADICTED, UNVERIFIED, STALE }
@Serializable enum class Freshness { LIVE, RECENT, EVERGREEN, EXPIRED }

@Serializable
data class Source(
    val url: String, val title: String, val publisher: String,
    val publishedAt: Long?, val fetchedAt: Long, val credibility: Double
)

@Serializable
data class Claim(
    val text: String, val status: ClaimStatus,
    val supporting: List<String>, val contradicting: List<String>,
    val freshness: Freshness
)

@Serializable
data class Citation(val index: Int, val url: String, val quote: String, val claimIndex: Int)

@Serializable
data class ResearchReport(
    val query: String, val expandedQueries: List<String>,
    val sources: List<Source>, val claims: List<Claim>,
    val citations: List<Citation>, val generatedAt: Long,
    val preliminary: Boolean = false
)

interface SearchProvider {
    val name: String
    suspend fun search(query: String, limit: Int = 8): List<Source>
    suspend fun healthy(): Boolean
}

interface LiveDataAdapter {
    val domain: String
    suspend fun fetch(key: String): LiveFact
}

@Serializable
data class LiveFact(val domain: String, val key: String, val value: String, val asOf: Long, val ttlMs: Long) {
    val expired get() = System.currentTimeMillis() - asOf > ttlMs
}
