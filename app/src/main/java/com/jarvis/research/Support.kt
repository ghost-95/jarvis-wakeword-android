package com.jarvis.research

import kotlin.math.abs

data class InspectedPage(val source: Source, val text: String) {
    fun quoteFor(claim: String): String =
        text.split(". ").firstOrNull { it.contains(claim.take(24), ignoreCase = true) } ?: text.take(160)
}

interface PageInspector { suspend fun inspect(source: Source): InspectedPage? }

object CredibilityScorer {
    private val trusted = listOf("reuters.com", "apnews.com", "bbc.com", "thehindu.com", "espncricinfo.com", "nseindia.com")
    fun score(s: Source): Double {
        var v = 0.4
        if (trusted.any { s.url.contains(it) }) v += 0.35
        if (s.publishedAt != null) v += 0.15
        if (!s.url.contains("blog") && !s.url.contains("forum")) v += 0.1
        return v.coerceIn(0.0, 1.0)
    }
}

object DateValidator {
    private const val MAX_AGE_MS = 3 * 365L * 24 * 3600 * 1000
    fun valid(publishedAt: Long?): Boolean =
        publishedAt == null || abs(System.currentTimeMillis() - publishedAt) < MAX_AGE_MS
}

class SemanticDeduper {
    fun dedupe(sources: List<Source>): List<Source> {
        val seen = mutableListOf<Source>()
        for (s in sources) {
            val dup = seen.any { jaccard(s.title, it.title) > 0.75 || normalize(s.url) == normalize(it.url) }
            if (!dup) seen += s
        }
        return seen
    }
    private fun normalize(u: String) = u.substringBefore("?").trimEnd('/').lowercase()
    private fun jaccard(a: String, b: String): Double {
        val x = a.lowercase().split(" ").toSet(); val y = b.lowercase().split(" ").toSet()
        val i = (x intersect y).size.toDouble(); val u = (x union y).size.toDouble()
        return if (u == 0.0) 0.0 else i / u
    }
}

object QueryExpander {
    fun expand(q: String): List<String> = listOf(q, "$q latest", "$q 2026 review", "$q comparison")
}

interface ClaimVerifier {
    fun verify(query: String, pages: List<InspectedPage>, live: LiveFact?): List<Claim>
}

class DefaultClaimVerifier : ClaimVerifier {
    override fun verify(query: String, pages: List<InspectedPage>, live: LiveFact?): List<Claim> {
        val claims = mutableListOf<Claim>()
        if (live != null) {
            claims += Claim("${live.domain} ${live.key}: ${live.value}", ClaimStatus.SUPPORTED,
                supporting = listOf("live:${live.domain}"), contradicting = emptyList(),
                freshness = if (live.expired) Freshness.EXPIRED else Freshness.LIVE)
        }
        pages.groupBy { it.source.url }.forEach { (url, p) ->
            val text = p.first().text
            claims += Claim(
                text = text.take(160),
                status = if (text.isNotBlank()) ClaimStatus.SUPPORTED else ClaimStatus.UNVERIFIED,
                supporting = listOf(url), contradicting = emptyList(), freshness = Freshness.RECENT
            )
        }
        return claims
    }
}
