package com.jarvis.wakeword

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Fast, cached five-phase Universal Search core. Run search() on a worker thread. */
class UniversalSearchFivePhase(private val context: Context) {

    enum class Category { WEBSITE, NEWS, VIDEO, MUSIC, OTT, PRODUCT, SPORTS, COMMODITY, RESEARCH }

    data class Source(
        val title: String,
        val url: String,
        val snippet: String,
        val publishedDate: String?,
        val domain: String
    )

    data class SearchResult(
        val originalQuery: String,
        val refinedQuery: String,
        val category: Category,
        val answer: String?,
        val sources: List<Source>,
        val verification: String,
        val latencyMs: Long = 0L,
        val cached: Boolean = false,
        val generatedAt: Long = System.currentTimeMillis()
    )

    private data class CacheEntry(val expiresAt: Long, val result: SearchResult)

    @Volatile
    private var previousQuery: String? = null

    private val cacheLock = Any()
    private val cacheTtlMs = 5 * 60 * 1000L
    private val maxCacheSize = 40
    private val cache = object : LinkedHashMap<String, CacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>): Boolean =
            size > maxCacheSize
    }

    fun clearCache() {
        synchronized(cacheLock) { cache.clear() }
    }

    fun detectCategory(raw: String): Category {
        val q = raw.lowercase(Locale.ROOT)
        return when {
            listOf("netflix", "prime video", "hotstar", "jiohotstar", "apple tv", "sonyliv", "zee5", "imdb", "web series", "best movie", "best show", "ott")
                .any(q::contains) -> Category.OTT
            listOf("latest news", "breaking news", "news about", "headlines")
                .any(q::contains) -> Category.NEWS
            listOf("watch", "video", "youtube", "trailer", "tutorial video")
                .any(q::contains) -> Category.VIDEO
            listOf("play song", "play music", "listen to", "song", "music", "spotify", "trending songs")
                .any(q::contains) -> Category.MUSIC
            listOf("match", "score", "fixture", "standings", "cricket", "ipl", "football", "epl", "f1", "basketball", "nba", "tennis", "ufc", "sports")
                .any(q::contains) -> Category.SPORTS
            listOf("gold price", "silver price", "crude oil", "commodity", "copper price", "market price", "nifty", "sensex")
                .any(q::contains) -> Category.COMMODITY
            listOf("buy", "price of", "product", "best phone", "laptop", "shopping")
                .any(q::contains) -> Category.PRODUCT
            listOf("website", "open site", "official site", "homepage")
                .any(q::contains) -> Category.WEBSITE
            else -> Category.RESEARCH
        }
    }

    private fun wantsDeepScan(raw: String): Boolean {
        val q = raw.lowercase(Locale.ROOT)
        return listOf("verify", "fact-check", "fact check", "cross-check", "deep research", "compare in detail", "analysis")
            .any(q::contains)
    }

    fun search(
        rawQuery: String,
        tavilyApiKey: String,
        geminiVerifier: ((String) -> String)? = null
    ): SearchResult {
        require(tavilyApiKey.isNotBlank()) { "Tavily API key is missing. Add it in JARVIS Settings." }
        val startMs = System.currentTimeMillis()
        val category = detectCategory(rawQuery)
        val refined = buildQuery(rawQuery, category)
        val deep = wantsDeepScan(rawQuery)
        val cacheKey = "${category.name}:${deep}:${refined.lowercase(Locale.ROOT)}"

        synchronized(cacheLock) {
            val hit = cache[cacheKey]
            if (hit != null && hit.expiresAt > System.currentTimeMillis()) {
                return hit.result.copy(
                    latencyMs = System.currentTimeMillis() - startMs,
                    cached = true
                )
            }
        }

        val request = JSONObject().apply {
            put("api_key", tavilyApiKey)
            put("query", refined)
            put("search_depth", if (deep) "advanced" else "basic")
            put("topic", if (category == Category.NEWS || category == Category.SPORTS) "news" else "general")
            put("max_results", if (deep) 10 else 6)
            put("include_answer", true)
            put("include_raw_content", false)
            put("include_images", false)
        }

        val response = postJson("https://api.tavily.com/search", request)
        val answer = response.optString("answer").takeIf { it.isNotBlank() }
        val items = response.optJSONArray("results") ?: JSONArray()

        val rawSources = (0 until items.length()).mapNotNull { i ->
            val item = items.optJSONObject(i) ?: return@mapNotNull null
            val link = item.optString("url").trim()
            if (!isHttpUrl(link)) return@mapNotNull null
            val host = runCatching { Uri.parse(link).host.orEmpty().removePrefix("www.") }.getOrDefault("")
            val content = item.optString("content").trim()
            val date = item.optString("published_date").takeIf { it.isNotBlank() && it != "null" }
            Source(
                title = item.optString("title", "Untitled result").trim(),
                url = link,
                snippet = content,
                publishedDate = date,
                domain = host
            )
        }

        // Deduplicate & rank trusted / dated sources higher
        val sources = rawSources
            .distinctBy { it.url.substringBefore('#').trimEnd('/') }
            .sortedByDescending { sourceScore(it, category) }
            .take(if (deep) 10 else 6)

        val evidence = buildString {
            appendLine("Query: $refined")
            sources.forEachIndexed { i, s ->
                appendLine("${i + 1}. ${s.title} (${s.domain}) ${s.publishedDate.orEmpty()}")
                appendLine(s.snippet.take(650))
                appendLine("URL: ${s.url}")
            }
        }

        val verification = verifyEvidence(sources, evidence, if (deep) geminiVerifier else null)
        previousQuery = rawQuery.trim()

        val result = SearchResult(
            originalQuery = rawQuery,
            refinedQuery = refined,
            category = category,
            answer = answer,
            sources = sources,
            verification = verification,
            latencyMs = System.currentTimeMillis() - startMs,
            cached = false
        )

        synchronized(cacheLock) {
            cache[cacheKey] = CacheEntry(System.currentTimeMillis() + cacheTtlMs, result)
        }
        return result
    }

    private fun sourceScore(s: Source, category: Category): Int {
        var score = 0
        if (s.publishedDate != null) score += 2
        if (s.snippet.length >= 120) score += 1
        val d = s.domain.lowercase(Locale.ROOT)
        if (category == Category.OTT && (d.contains("imdb.com") || d.contains("rottentomatoes") || d.contains("justwatch"))) score += 4
        if (category == Category.SPORTS && (d.contains("espn") || d.contains("cricinfo") || d.contains("cricbuzz") || d.contains("bbc"))) score += 4
        if (category == Category.MUSIC && (d.contains("billboard") || d.contains("spotify") || d.contains("apple.com"))) score += 4
        if (d.endsWith(".gov") || d.endsWith(".edu") || d.contains("reuters") || d.contains("apnews")) score += 3
        return score
    }

    private fun buildQuery(raw: String, category: Category): String {
        val q = raw.trim()
        val lower = q.lowercase(Locale.ROOT)
        val isFollowUp = listOf("what about", "and ", "more", "compare them", "which is better", "latest update")
            .any(lower::startsWith)
        val base = if (isFollowUp && !previousQuery.isNullOrBlank()) "$previousQuery; follow-up: $q" else q
        return if (category == Category.OTT && !lower.contains("imdb")) {
            "$base IMDb rating streaming platform"
        } else {
            base
        }
    }

    fun openSource(source: Source) {
        require(isHttpUrl(source.url)) { "Invalid source URL." }
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(source.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun openMediaSearch(query: String, video: Boolean) {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val url = if (video) "https://www.youtube.com/results?search_query=$q" else "https://open.spotify.com/search/$q"
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun formatForAssistant(result: SearchResult): String = buildString {
        appendLine("${result.category.name.lowercase().replaceFirstChar { it.uppercase() }} search (${result.latencyMs}ms${if (result.cached) ", cached" else ""}): ${result.refinedQuery}")
        result.answer?.let { appendLine(it) }
        appendLine("\nSource check: ${result.verification}")
        result.sources.forEachIndexed { i, s ->
            appendLine("\n${i + 1}. ${s.title}")
            s.publishedDate?.let { appendLine("Published: $it") }
            if (s.snippet.isNotBlank()) appendLine(s.snippet.take(400))
            appendLine(s.url)
        }
    }

    private fun verifyEvidence(sources: List<Source>, evidence: String, verifier: ((String) -> String)?): String {
        if (sources.isEmpty()) return "Not verified: no sources returned."
        val domains = sources.map { it.domain }.filter { it.isNotBlank() }.distinct().size
        val dated = sources.count { it.publishedDate != null }
        val baseline = "$domains domain(s), $dated/${sources.size} dated."
        if (verifier == null) return baseline
        val prompt = "Review these search snippets briefly. Flag conflicts, stale dates, or unverified claims. Never invent facts.\n$evidence"
        return runCatching { verifier(prompt).take(1200) }.getOrElse { "Cross-check unavailable. $baseline" }
    }

    private fun postJson(address: String, body: JSONObject): JSONObject {
        val c = URL(address).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 8000
            c.readTimeout = 12000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("Accept", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Search error ($code): ${text.take(300)}")
            return JSONObject(text)
        } finally {
            c.disconnect()
        }
    }

    private fun isHttpUrl(value: String): Boolean = runCatching {
        val uri = Uri.parse(value)
        (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()
    }.getOrDefault(false)
}
