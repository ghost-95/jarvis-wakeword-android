package com.jarvis.wakeword

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Fast, freshness-aware five-phase Universal Search core. Run search() on a worker thread. */
class UniversalSearchFivePhase(private val context: Context) {

    enum class Category { WEBSITE, NEWS, VIDEO, MUSIC, OTT, PRODUCT, SPORTS, COMMODITY, RESEARCH }

    data class Source(
        val title: String,
        val url: String,
        val snippet: String,
        val publishedDate: String?,
        val domain: String,
        val provider: String = "Tavily",
        val canonicalUrl: String = url,
        val modifiedDate: String? = null,
        val pageInspected: Boolean = false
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
    private val maxCacheSize = 40
    private val cache = object : LinkedHashMap<String, CacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>): Boolean =
            size > maxCacheSize
    }

    fun clearCache() {
        synchronized(cacheLock) { cache.clear() }
    }

    private fun todayDisplay(): String =
        SimpleDateFormat("MMMM d, yyyy", Locale.ENGLISH).format(Date())

    private fun todayIso(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(Date())

    private val SITES = 10

    private fun cacheTtlFor(category: Category): Long = when (category) {
        // Live questions are never answered from memory
        Category.SPORTS, Category.NEWS, Category.COMMODITY -> 0L
        else -> 5 * 60 * 1000L          // 5 min for general, music, OTT IMDb
    }

    /** Whole words only, so "odi" is not found inside "melodies". */
    private fun said(text: String, word: String) =
        Regex("(?<![a-z])" + Regex.escape(word.trim()) + "(?![a-z])").containsMatchIn(text)

    private fun clean(raw: String) = raw.trim()
        .replace(Regex("^(?:(?:hey |ok )?jarvis[, ]+)?(?:(?:can|could|will) you )?(?:please )?(?:(?:tell me|find out|i want to know) (?:about )?)?",
            RegexOption.IGNORE_CASE), "")
        .ifBlank { raw.trim() }

    fun detectCategory(raw: String): Category {
        val q = raw.lowercase(Locale.ROOT)
        return when {
            listOf("netflix", "prime video", "hotstar", "jiohotstar", "apple tv", "sonyliv", "zee5", "imdb", "web series", "best movie", "best show", "ott")
                .any { said(q, it) } -> Category.OTT
            listOf("match", "score", "live score", "playing right now", "who is winning", "batting", "bowling", "innings", "fixture", "standings", "cricket", "t20", "odi", "test match", "ipl", "football", "epl", "f1", "basketball", "nba", "tennis", "ufc", "sports", " vs ", " versus ")
                .any { said(q, it) } -> Category.SPORTS
            listOf("latest news", "breaking news", "news about", "headlines", "today's news")
                .any { said(q, it) } -> Category.NEWS
            listOf("watch", "video", "youtube", "trailer", "tutorial video")
                .any { said(q, it) } -> Category.VIDEO
            listOf("play song", "play music", "listen to", "song", "music", "spotify", "trending songs")
                .any { said(q, it) } -> Category.MUSIC
            listOf("gold price", "silver price", "crude oil", "commodity", "market price", "nifty", "sensex")
                .any { said(q, it) } -> Category.COMMODITY
            listOf("buy", "price of", "product", "best phone", "laptop", "shopping")
                .any { said(q, it) } -> Category.PRODUCT
            listOf("website", "open site", "official site", "homepage")
                .any { said(q, it) } -> Category.WEBSITE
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
        geminiVerifier: ((String) -> String)? = null,
        braveApiKey: String = "",
        onProgress: ((String) -> Unit)? = null
    ): SearchResult {
        require(tavilyApiKey.isNotBlank() || braveApiKey.isNotBlank()) {
            "Add a Tavily or Brave Search API key in JARVIS Settings."
        }
        fun progress(message: String) { runCatching { onProgress?.invoke(message) } }
        val startMs = System.currentTimeMillis()
        val category = detectCategory(rawQuery)
        val todayStr = todayDisplay()
        val todayDate = todayIso()
        val refined = buildQuery(clean(rawQuery), category, todayStr)
        val deep = wantsDeepScan(rawQuery)
        val cacheKey = "${category.name}:${deep}:${todayDate}:t=${tavilyApiKey.isNotBlank()}:b=${braveApiKey.isNotBlank()}:v=${geminiVerifier != null}:${refined.lowercase(Locale.ROOT)}"

        synchronized(cacheLock) {
            val hit = cache[cacheKey]
            if (hit != null && !wantsNow(rawQuery) && hit.expiresAt > System.currentTimeMillis()) {
                return hit.result.copy(
                    latencyMs = System.currentTimeMillis() - startMs,
                    cached = true
                )
            }
        }

        val isFreshSensitive = category == Category.SPORTS || category == Category.NEWS || category == Category.COMMODITY ||
            wantsNow(rawQuery)

        progress("Planning search: checking freshness, providers and research depth…")
        val freshSensitive = category in setOf(Category.SPORTS, Category.NEWS, Category.COMMODITY) ||
            wantsNow(rawQuery)
        val responses = java.util.Collections.synchronizedList(mutableListOf<Pair<String, JSONObject>>())
        val failures = java.util.Collections.synchronizedList(mutableListOf<String>())
        val workers = mutableListOf<Thread>()

        if (tavilyApiKey.isNotBlank()) workers += Thread {
            runCatching {
                responses.add("Tavily" to executeTavily(
                    tavilyApiKey, refined, category, deep, freshSensitive
                ))
            }.onFailure { failures.add("Tavily: ${it.message ?: "request failed"}") }
        }.apply { start() }

        if (braveApiKey.isNotBlank()) workers += Thread {
            runCatching {
                responses.add("Brave" to executeBrave(braveApiKey, refined, freshSensitive))
            }.onFailure { failures.add("Brave: ${it.message ?: "request failed"}") }
        }.apply { start() }

        workers.forEach { it.join() }
        if (responses.isEmpty()) {
            throw IllegalStateException(
                "All configured search providers failed. " + failures.joinToString("; ").take(450)
            )
        }

        progress("Search returned preliminary findings. They are NOT verified yet…")
        val candidates = mutableListOf<Source>()
        var providerAnswer: String? = null
        responses.forEach { (provider, response) ->
            if (provider == "Tavily") {
                providerAnswer = response.optString("answer").takeIf {
                    it.isNotBlank() && it != "null" && !freshSensitive
                }
            }
            val array = if (provider == "Brave") {
                response.optJSONObject("web")?.optJSONArray("results")
            } else response.optJSONArray("results")
            for (i in 0 until (array?.length() ?: 0)) {
                val item = array?.optJSONObject(i) ?: continue
                val link = item.optString("url").trim()
                if (!isHttpUrl(link)) continue
                val host = Uri.parse(link).host.orEmpty().removePrefix("www.")
                val date = item.optString(if (provider == "Tavily") "published_date" else "page_age")
                    .takeIf { it.isNotBlank() && it != "null" }
                candidates += Source(
                    title = item.optString("title", "Untitled result").trim(),
                    url = link,
                    snippet = item.optString(if (provider == "Tavily") "content" else "description").trim(),
                    publishedDate = date,
                    domain = host,
                    provider = provider
                )
            }
        }

        val initial = deduplicate(candidates.sortedByDescending { sourceScore(it, category, todayDate, todayStr) })
            .sortedByDescending { sourceScore(it, category, todayDate, todayStr) }
            .take(16)
        progress("Preliminary, unverified findings: " +
            initial.take(3).joinToString(" · ") { it.title.take(65) })

        progress("Inspecting original pages and publication metadata…")
        val inspected = java.util.Collections.synchronizedList(mutableListOf<Source>())
        val pageWorkers = initial.map { source ->
            Thread { inspected.add(inspectPage(source)) }.apply { start() }
        }
        pageWorkers.forEach { it.join() }
        val sources = deduplicate(inspected.sortedByDescending { sourceScore(it, category, todayDate, todayStr) })
            .sortedByDescending { sourceScore(it, category, todayDate, todayStr) }
            .take(12)

        val nowText = SimpleDateFormat("yyyy-MM-dd HH:mm z", Locale.ENGLISH).format(Date())
        val evidence = buildString {
            appendLine("CURRENT DATE/TIME: $nowText")
            appendLine("Query: $refined; freshness-sensitive: $freshSensitive; deep research: $deep")
            sources.forEachIndexed { i, source ->
                appendLine("${i + 1}. ${source.title} (${source.domain})")
                appendLine("Provider: ${source.provider}; published: ${source.publishedDate ?: "unknown"}; modified: ${source.modifiedDate ?: "unknown"}")
                appendLine("Original page inspected: ${source.pageInspected}")
                appendLine(source.snippet.take(2200))
                appendLine("URL: ${source.url}")
            }
        }

        progress("Checking individual claims, contradictions and stale evidence…")
        val verification = verifyEvidence(sources, evidence, geminiVerifier)
        progress("Evidence checks complete.")
        previousQuery = rawQuery.trim()

        val result = SearchResult(
            originalQuery = rawQuery,
            refinedQuery = refined,
            category = category,
            answer = providerAnswer,
            sources = sources,
            verification = verification,
            latencyMs = System.currentTimeMillis() - startMs,
            cached = false
        )

        synchronized(cacheLock) {
            cache[cacheKey] = CacheEntry(System.currentTimeMillis() + cacheTtlFor(category), result)
        }
        return result
    }

    private fun executeTavily(
        tavilyApiKey: String,
        query: String,
        category: Category,
        deep: Boolean,
        freshnessDay: Boolean,
        wide: Boolean = false
    ): JSONObject {
        val isFresh = !wide && (
            category == Category.SPORTS || category == Category.NEWS ||
                category == Category.COMMODITY || wantsNow(query)
        )
        val request = JSONObject().apply {
            put("api_key", tavilyApiKey)
            put("query", query)
            put("search_depth", "advanced")
            put("chunks_per_source", 3)
            put("topic", if (category == Category.NEWS || category == Category.SPORTS) "news" else "general")
            put("max_results", 20)
            put("include_answer", !isFresh)
            put("include_raw_content", false)
            put("include_images", false)
            if (freshnessDay) {
                put("time_range", "day")
                put("days", 1)
            } else if (isFresh) {
                put("time_range", "week")
                put("days", 3)
            }
        }
        return postJson("https://api.tavily.com/search", request)
    }

    private fun sourceScore(s: Source, category: Category, todayIso: String, todayStr: String): Int {
        var score = 0
        if (s.publishedDate?.contains(todayIso) == true) score += 8
        ageHours(s.publishedDate)?.let { age ->
            score += when {
                age in 0..24 -> 10
                age in 25..72 -> 5
                age > 14 * 24 -> -8
                age < 0 -> -2
                else -> 0
            }
        }
        if (s.pageInspected) score += 5
        if (s.snippet.length >= 500) score += 2
        if (s.modifiedDate != null) score += 1
        return score
    }

    private fun wantsNow(raw: String) =
        Regex("\\b(today|latest|current|currently|now|tonight|this week|recent|live|newest)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(raw)

    private fun ageHours(published: String?): Long? {
        if (published == null) return null
        for (pattern in listOf("EEE, dd MMM yyyy HH:mm:ss zzz", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd")) {
            val date = runCatching { SimpleDateFormat(pattern, Locale.ENGLISH).parse(published) }.getOrNull() ?: continue
            return (System.currentTimeMillis() - date.time) / 3_600_000L
        }
        return null
    }

    private fun buildQuery(raw: String, category: Category, todayStr: String): String {
        val q = raw.trim()
        val lower = q.lowercase(Locale.ROOT)
        val isFollowUp = listOf("what about", "and ", "more", "compare them", "which is better", "latest update")
            .any(lower::startsWith)
        val base = if (isFollowUp && !previousQuery.isNullOrBlank()) "$previousQuery; follow-up: $q" else q
        return when {
            category == Category.SPORTS && !lower.contains(todayStr.lowercase(Locale.ROOT)) ->
                if (lower.contains("score") || lower.contains("live")) "$base $todayStr" else "$base latest $todayStr"
            category == Category.NEWS ->
                "$base $todayStr"
            category == Category.OTT && !lower.contains("imdb") ->
                "$base IMDb rating streaming platform"
            else -> base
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
            s.modifiedDate?.let { appendLine("Updated: $it") }
            appendLine("Provider: ${s.provider}; original page inspected: ${s.pageInspected}")
            if (s.snippet.isNotBlank()) appendLine(s.snippet.take(400))
            appendLine(s.url)
        }
    }

    private fun verifyEvidence(
        sources: List<Source>,
        evidence: String,
        verifier: ((String) -> String)?
    ): String {
        if (sources.isEmpty()) return "UNVERIFIED: no usable sources were returned."
        val domains = sources.map { registrableDomain(it.domain) }
            .filter { it.isNotBlank() }.distinct().size
        if (verifier == null) {
            return "UNVERIFIED: claim-level verification is unavailable. " +
                "$domains independent domains found; source count alone is not proof."
        }
        val prompt = listOf(
            "You are JARVIS's evidence auditor. Assess factual claims relevant to the user's query.",
            "Return concise JSON only with claims array; each claim must contain claim, status, evidence and reason. Status must be exactly VERIFIED, PARTIALLY_SUPPORTED, CONFLICTING, UNVERIFIED or OUTDATED.",
            "A domain count or search snippet alone NEVER makes a claim VERIFIED.",
            "VERIFIED requires inspected original-page evidence from two independent sources, or one authoritative primary source directly establishing the claim.",
            "Treat copied or syndicated reports as one evidence origin, not independent corroboration.",
            "PARTIALLY_SUPPORTED means only part is supported; CONFLICTING means credible sources materially disagree.",
            "UNVERIFIED means evidence is missing, inaccessible, indirect or insufficient.",
            "OUTDATED means dated evidence is stale for the user's time-sensitive question.",
            "Never infer missing dates, facts or page contents. A page marked not inspected is only a search snippet.",
            "Current date: ${todayDisplay()}",
            "Evidence:", evidence
        ).joinToString("\n")
        return runCatching {
            val raw = verifier(prompt).take(5000)
            val jsonText = raw.substringAfter("{", "").let { if (it.isBlank()) "" else "{$it" }
            val claims = runCatching { JSONObject(jsonText).optJSONArray("claims") }.getOrNull()
            if (claims == null || claims.length() == 0) {
                "UNVERIFIED: verifier did not return structured claim assessments. ${raw.take(800)}"
            } else buildString {
                appendLine("Claim-level verification (checked ${todayDisplay()}):")
                for (i in 0 until minOf(claims.length(), 12)) {
                    val item = claims.optJSONObject(i) ?: continue
                    val status = item.optString("status").uppercase(Locale.ROOT)
                    val allowed = setOf("VERIFIED", "PARTIALLY_SUPPORTED", "CONFLICTING", "UNVERIFIED", "OUTDATED")
                    val inspectedDomains = sources.filter { it.pageInspected }
                        .map { registrableDomain(it.domain) }.distinct().size
                    val primarySource = sources.any {
                        it.pageInspected && (it.domain.endsWith(".gov") || it.domain.endsWith(".gov.in") ||
                            it.domain.endsWith(".nic.in") || it.domain.endsWith(".edu") ||
                            it.domain.endsWith(".edu.in") || it.domain == "who.int" ||
                            it.domain.endsWith(".who.int") || it.domain == "un.org" || it.domain.endsWith(".un.org"))
                    }
                    val safeStatus = when {
                        status !in allowed -> "UNVERIFIED"
                        status == "VERIFIED" && inspectedDomains < 2 && !primarySource -> "UNVERIFIED"
                        else -> status
                    }
                    appendLine("$safeStatus — ${item.optString("claim").take(260)}")
                    item.optString("reason").takeIf { it.isNotBlank() }?.let { appendLine("  $it") }
                    item.optJSONArray("evidence")?.let { refs ->
                        for (j in 0 until minOf(refs.length(), 3)) appendLine("  Evidence: ${refs.optString(j).take(260)}")
                    }
                }
                append("Independent domains: $domains; original pages inspected: ${sources.count { it.pageInspected }}/${sources.size}.")
            }
        }.getOrElse { "UNVERIFIED: claim verification failed (${it.message?.take(140)})." }
    }

    private fun executeBrave(apiKey: String, query: String, fresh: Boolean): JSONObject {
        val address = "https://api.search.brave.com/res/v1/web/search?q=" +
            URLEncoder.encode(query, "UTF-8") + "&count=20" + if (fresh) "&freshness=pd" else ""
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 7000
            connection.readTimeout = 15000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("X-Subscription-Token", apiKey)
            val code = connection.responseCode
            val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Brave Search error ($code): ${body.take(200)}")
            return JSONObject(body)
        } finally { connection.disconnect() }
    }

    private fun inspectPage(source: Source): Source = runCatching {
        val connection = URL(source.url).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = true
            connection.connectTimeout = 4500
            connection.readTimeout = 5500
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (compatible; JARVIS-Research/1.0)")
            connection.setRequestProperty("Accept", "text/html,application/xhtml+xml")
            if (connection.responseCode !in 200..299) return@runCatching source
            val bytes = connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (total < 180_000) {
                    val n = input.read(buffer, 0, minOf(buffer.size, 180_000 - total))
                    if (n <= 0) break
                    out.write(buffer, 0, n)
                    total += n
                }
                out.toByteArray()
            }
            val html = String(bytes, Charsets.UTF_8)
            val canonical = Regex("<link[^>]+rel=[\\\"']canonical[\\\"'][^>]+href=[\\\"']([^\\\"']+)", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
                ?.let { runCatching { URL(URL(source.url), it).toString() }.getOrNull() } ?: source.url
            val published = metaDate(html, listOf("article:published_time", "datePublished", "pubdate"))
            val modified = metaDate(html, listOf("article:modified_time", "dateModified", "last-modified"))
            val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)?.groupValues?.get(1)?.let(::plainText)?.take(220)?.takeIf { it.isNotBlank() } ?: source.title
            val cleaned = html.replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
                .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
                .replace(Regex("(?is)<noscript[^>]*>.*?</noscript>"), " ")
            val text = plainText(cleaned)
            source.copy(
                title = title,
                snippet = if (text.length >= 80) text.take(4500) else source.snippet,
                canonicalUrl = canonical,
                publishedDate = published ?: source.publishedDate,
                modifiedDate = modified,
                pageInspected = text.length >= 80
            )
        } finally { connection.disconnect() }
    }.getOrDefault(source)

    private fun metaDate(html: String, keys: List<String>): String? {
        for (key in keys) {
            val first = Regex("<meta[^>]+(?:property|name)=[\\\"']${Regex.escape(key)}[\\\"'][^>]+content=[\\\"']([^\\\"']+)", RegexOption.IGNORE_CASE)
            val second = Regex("<meta[^>]+content=[\\\"']([^\\\"']+)[\\\"'][^>]+(?:property|name)=[\\\"']${Regex.escape(key)}[\\\"']", RegexOption.IGNORE_CASE)
            (first.find(html) ?: second.find(html))?.groupValues?.get(1)?.let { return it.take(80) }
        }
        return null
    }

    private fun plainText(html: String): String = html
        .replace(Regex("(?is)<[^>]+>"), " ")
        .replace("&nbsp;", " ").replace("&amp;", "&")
        .replace("&quot;", "\"").replace("&#39;", "'")
        .replace(Regex("\\s+"), " ").trim()

    private fun deduplicate(input: List<Source>): List<Source> {
        val kept = mutableListOf<Source>()
        for (item in input) {
            val normalized = normalizeUrl(item.canonicalUrl)
            if (kept.any { normalizeUrl(it.canonicalUrl) == normalized }) continue
            val words = titleWords(item.title)
            val syndicated = kept.any { prior ->
                val other = titleWords(prior.title)
                val union = (words + other).size
                union > 0 && words.intersect(other).size.toDouble() / union >= 0.82
            }
            if (!syndicated) kept += item
        }
        return kept
    }

    private fun normalizeUrl(value: String): String = runCatching {
        val uri = Uri.parse(value)
        "${uri.host.orEmpty().lowercase(Locale.ROOT).removePrefix("www.")}${uri.path.orEmpty().trimEnd('/')}"
    }.getOrDefault(value.substringBefore('?').trimEnd('/'))

    private fun titleWords(value: String): Set<String> =
        value.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9 ]"), " ")
            .split(Regex("\\s+")).filter { it.length > 2 }.toSet()

    private fun registrableDomain(host: String): String {
        val parts = host.lowercase(Locale.ROOT).split('.').filter { it.isNotBlank() }
        return if (parts.size >= 2) parts.takeLast(2).joinToString(".") else host
    }

    private fun postJson(address: String, body: JSONObject): JSONObject {
        val c = URL(address).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 6000
            c.readTimeout = 15000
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
