package com.jarvis.research

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

class ResearchEngine(
    private val providers: List<SearchProvider>,
    private val pageInspector: PageInspector,
    private val verifier: ClaimVerifier,
    private val deduper: SemanticDeduper,
    private val memory: ResearchMemory,
    private val liveData: Map<String, LiveDataAdapter>,
    private val onPreliminary: (ResearchReport) -> Unit = {},
    private val scope: CoroutineScope
) {
    private val pool = Semaphore(6)
    private val health = ConcurrentHashMap<String, Long>()

    suspend fun research(query: String, liveDomain: String? = null): ResearchReport {
        val expanded = QueryExpander.expand(query)
        memory.recall(query)?.takeIf { !it.isStale() }?.let { return it.report }

        val discovered = expanded.map { q ->
            scope.async {
                providers.filter { isHealthy(it.name) }.map { p ->
                    pool.withPermit {
                        runCatching { p.search(q) }
                            .onFailure { markUnhealthy(p.name) }
                            .getOrDefault(emptyList())
                    }
                }.flatten()
            }
        }.awaitAll().flatten()

        val deduped = deduper.dedupe(discovered)
        val scored = deduped.map { it.copy(credibility = CredibilityScorer.score(it)) }
            .filter { DateValidator.valid(it.publishedAt) }
            .sortedByDescending { it.credibility }
            .take(12)

        val inspected = scored.map { s ->
            scope.async { pool.withPermit { runCatching { pageInspector.inspect(s) }.getOrNull() } }
        }.awaitAll().filterNotNull()

        val liveFacts = liveDomain?.let { d ->
            liveData[d]?.let { a -> runCatching { a.fetch(query) }.getOrNull() }
        }

        val claims = verifier.verify(query, inspected, liveFacts)
        val citations = citationsFor(claims, inspected)

        val report = ResearchReport(
            query = query, expandedQueries = expanded, sources = inspected,
            claims = claims, citations = citations, generatedAt = System.currentTimeMillis()
        )
        onPreliminary(report.copy(preliminary = true))
        memory.store(query, report)
        return report
    }

    private fun citationsFor(claims: List<Claim>, pages: List<InspectedPage>): List<Citation> =
        claims.flatMapIndexed { i, c ->
            c.supporting.mapIndexed { j, url ->
                Citation(j, url, pages.firstOrNull { it.source.url == url }?.quoteFor(c.text) ?: "", i)
            }
        }

    private fun isHealthy(name: String) = (health[name] ?: 0L) < System.currentTimeMillis()
    private fun markUnhealthy(name: String) { health[name] = System.currentTimeMillis() + 60_000 }
}
