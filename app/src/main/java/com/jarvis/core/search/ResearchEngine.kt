package com.jarvis.core.search

import com.jarvis.core.runtime.JarvisDispatchers
import com.jarvis.core.runtime.withRetryAndTimeout
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.URI

enum class LiveDomain { SPORTS, COMMODITIES, STOCKS, WEATHER, NEWS, PRODUCT_PRICING }

data class SearchDocument(
    val title: String, val url: String, val snippet: String,
    val bodyText: String? = null, val publishedAtMs: Long? = null,
    val isLiveFeed: Boolean = false, val credibilityScore: Float = 0.5f
)

data class ResearchResult(val query: String, val verifiedClaims: List<String>, val citations: List<SearchDocument>, val liveFeedUsed: Boolean)

interface SearchProvider { val name: String; suspend fun search(query: String): List<SearchDocument> }
interface LiveDataAdapter { val domain: LiveDomain; fun matches(query: String): Boolean; suspend fun fetchLive(query: String): SearchDocument? }

class ResearchEngine(private val providers: List<SearchProvider>, private val liveAdapters: List<LiveDataAdapter>) {
    private val highTrustHosts = setOf("gov", "edu", "reuters.com", "apnews.com", "bbc.com", "espncricinfo.com")

    suspend fun research(query: String): ResearchResult = coroutineScope {
        val liveDoc = liveAdapters.firstOrNull { it.matches(query) }?.let {
            runCatching { withRetryAndTimeout(4000L, maxRetries = 1) { it.fetchLive(query) } }.getOrNull()
        }
        val expanded = listOf(query, "$query official source")
        val raw = providers.flatMap { p ->
            expanded.map { q -> async(JarvisDispatchers.searchPool) { runCatching { withRetryAndTimeout(5000L, maxRetries = 1) { p.search(q) } }.getOrDefault(emptyList()) } }
        }.awaitAll().flatten()

        val seenUrls = mutableSetOf<String>(); val seenTitles = mutableSetOf<String>()
        val deduped = raw.filter { d ->
            val key = d.title.lowercase().replace(Regex("[^a-z0-9]"), "").take(40)
            seenUrls.add(d.url.substringBefore("?")) && seenTitles.add(key)
        }.map { d ->
            val host = runCatching { URI(d.url).host?.removePrefix("www.") ?: "" }.getOrDefault("")
            val score = ((if (highTrustHosts.any { host.endsWith(it) }) 0.85f else 0.55f) + if (d.publishedAtMs != null) 0.1f else 0f).coerceIn(0f, 1f)
            d.copy(credibilityScore = score)
        }.sortedByDescending { it.credibilityScore }

        val citations = buildList {
            if (liveDoc != null) add(liveDoc.copy(isLiveFeed = true, credibilityScore = 1.0f))
            addAll(deduped.take(6))
        }
        val claims = citations.map { d ->
            val host = runCatching { URI(d.url).host?.removePrefix("www.") ?: "" }.getOrDefault("")
            "${if (d.isLiveFeed) "[LIVE]" else ""} ${d.title}: ${d.bodyText?.take(180) ?: d.snippet}"
        }
        ResearchResult(query, claims, citations, liveDoc != null)
    }
}
