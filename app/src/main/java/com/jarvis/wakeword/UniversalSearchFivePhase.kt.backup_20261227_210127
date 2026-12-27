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

/** Five-phase Universal Search core. Run search() on a worker thread. */
class UniversalSearchFivePhase(private val context: Context) {
    enum class Category { WEBSITE, NEWS, VIDEO, MUSIC, PRODUCT, SPORTS, COMMODITY, RESEARCH }
    data class Source(val title: String, val url: String, val snippet: String, val publishedDate: String?, val domain: String)
    data class SearchResult(val originalQuery: String, val refinedQuery: String, val category: Category,
        val answer: String?, val sources: List<Source>, val verification: String,
        val generatedAt: Long = System.currentTimeMillis())

    private var previousQuery: String? = null

    fun detectCategory(raw: String): Category {
        val q = raw.lowercase(Locale.ROOT)
        return when {
            listOf("latest news", "breaking news", "news about", "headlines").any(q::contains) -> Category.NEWS
            listOf("watch", "video", "youtube", "trailer", "tutorial video").any(q::contains) -> Category.VIDEO
            listOf("play song", "play music", "listen to", "song", "music", "spotify").any(q::contains) -> Category.MUSIC
            listOf("buy", "price of", "product", "best phone", "laptop", "shopping").any(q::contains) -> Category.PRODUCT
            listOf("match", "score", "fixture", "standings", "cricket", "football", "basketball", "tennis", "sports").any(q::contains) -> Category.SPORTS
            listOf("gold price", "silver price", "crude oil", "commodity", "copper price", "market price").any(q::contains) -> Category.COMMODITY
            listOf("research", "compare", "explain in detail", "study", "analysis").any(q::contains) -> Category.RESEARCH
            listOf("website", "open site", "official site", "homepage").any(q::contains) -> Category.WEBSITE
            else -> Category.RESEARCH
        }
    }

    /** Tavily search + structured results. Supply existing Gemini verifier callback if available. */
    fun search(rawQuery: String, tavilyApiKey: String, geminiVerifier: ((String) -> String)? = null): SearchResult {
        require(tavilyApiKey.isNotBlank()) { "Tavily API key is missing. Add it in JARVIS Settings." }
        val category = detectCategory(rawQuery)
        val query = refineFollowUp(rawQuery)
        val request = JSONObject().apply {
            put("api_key", tavilyApiKey); put("query", query); put("search_depth", "advanced")
            put("topic", if (category == Category.NEWS || category == Category.SPORTS) "news" else "general")
            put("max_results", 10); put("include_answer", true); put("include_raw_content", false)
            put("include_images", category == Category.VIDEO || category == Category.PRODUCT)
        }
        val response = postJson("https://api.tavily.com/search", request)
        val answer = response.optString("answer").takeIf { it.isNotBlank() }
        val items = response.optJSONArray("results") ?: JSONArray()
        val sources = (0 until items.length()).mapNotNull { i ->
            val item = items.optJSONObject(i) ?: return@mapNotNull null
            val link = item.optString("url")
            if (!isHttpUrl(link)) return@mapNotNull null
            val host = Uri.parse(link).host.orEmpty().removePrefix("www.")
            Source(item.optString("title", "Untitled result"), link, item.optString("content"),
                item.optString("published_date").takeIf { it.isNotBlank() && it != "null" }, host)
        }.distinctBy { it.url }.take(10)
        val evidence = buildString {
            appendLine("Query: $query")
            sources.forEachIndexed { i, s ->
                appendLine("${i + 1}. ${s.title} (${s.domain}) ${s.publishedDate.orEmpty()}")
                appendLine(s.snippet.take(900)); appendLine("URL: ${s.url}")
            }
        }
        val verification = verifyEvidence(sources, evidence, geminiVerifier)
        previousQuery = query
        return SearchResult(rawQuery, query, category, answer, sources, verification)
    }

    /** Open a verified HTTP(S) source in the user's browser/app chooser. */
    fun openSource(source: Source) {
        require(isHttpUrl(source.url)) { "Invalid source URL." }
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(source.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Opens provider search; provider controls playback and permissions. */
    fun openMediaSearch(query: String, video: Boolean) {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val url = if (video) "https://www.youtube.com/results?search_query=$q" else "https://open.spotify.com/search/$q"
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun formatForAssistant(result: SearchResult): String = buildString {
        appendLine("${result.category.name.lowercase().replaceFirstChar { it.uppercase() }} search: ${result.refinedQuery}")
        result.answer?.let { appendLine(it) }
        appendLine("\nSource check: ${result.verification}")
        if (result.sources.isEmpty()) appendLine("No usable source links were returned.")
        result.sources.forEachIndexed { i, s ->
            appendLine("\n${i + 1}. ${s.title}")
            s.publishedDate?.let { appendLine("Published: $it") }
            if (s.snippet.isNotBlank()) appendLine(s.snippet.take(500))
            appendLine(s.url)
        }
        if (result.category == Category.SPORTS || result.category == Category.COMMODITY)
            appendLine("These are web search results, not a guaranteed live score or live market feed.")
        if (result.category == Category.MUSIC || result.category == Category.VIDEO)
            appendLine("Playback is controlled by the provider app; this result opens its search page.")
    }

    private fun refineFollowUp(raw: String): String {
        val q = raw.trim()
        val followUp = listOf("what about", "and ", "more", "compare them", "which is better", "latest update")
            .any(q.lowercase(Locale.ROOT)::startsWith)
        return if (followUp && !previousQuery.isNullOrBlank()) "${previousQuery}; follow-up: $q" else q
    }

    private fun verifyEvidence(sources: List<Source>, evidence: String, verifier: ((String) -> String)?): String {
        if (sources.isEmpty()) return "Not verified: no sources were returned."
        val domains = sources.map { it.domain }.filter { it.isNotBlank() }.distinct().size
        val dated = sources.count { it.publishedDate != null }
        val baseline = when {
            domains >= 4 -> "Multiple domains found ($domains); compare original sources."
            domains >= 2 -> "Some independent coverage found ($domains domains); corroboration is limited."
            else -> "Low source diversity; treat the result as preliminary."
        } + " Dates available for $dated/${sources.size} results."
        if (verifier == null) return "$baseline Gemini cross-check not run."
        val prompt = "Review these search snippets. Identify agreement, factual conflicts, stale dates and unsupported claims. Do not invent facts; state uncertainty.\n$evidence"
        return runCatching { verifier(prompt).take(1800) }.getOrElse { "Gemini cross-check unavailable. $baseline" }
    }

    private fun postJson(address: String, body: JSONObject): JSONObject {
        val c = URL(address).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.connectTimeout = 15000; c.readTimeout = 25000; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("Accept", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Search service error ($code): ${text.take(400)}")
            return JSONObject(text)
        } finally { c.disconnect() }
    }

    private fun isHttpUrl(value: String): Boolean = runCatching {
        val uri = Uri.parse(value); (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()
    }.getOrDefault(false)
}
