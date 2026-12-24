package com.jarvis.wakeword

/**
 * Category detection for JARVIS Universal Search.
 * Classification does not imply that a search result is a live data feed
 * or that media has been played.
 */
internal object UniversalSearch {
    enum class Kind(val label: String, val tavilyTopic: String, val guidance: String) {
        WEB("websites", "general", "Find useful official websites and explain what each offers."),
        NEWS("news", "news", "Prioritise recent reporting. Include publication dates when available."),
        VIDEO("videos", "general", "Find relevant video pages and platforms. Return links; do not claim playback."),
        MUSIC("songs and music", "general", "Find the requested song, artist or official listening pages. Return links; do not claim playback."),
        PRODUCT("products", "general", "Find product pages, specifications and published prices. Treat prices as time-sensitive."),
        SPORTS("sports", "news", "Find recent sports news, fixtures, results or statistics. State dates and do not call snippets live scores."),
        COMMODITY("commodity prices", "general", "Find dated commodity price information with its unit, market and source. Do not present snippets as live quotes."),
        RESEARCH("research", "general", "Compare credible sources, identify agreement and disagreement, and state uncertainty.")
    }

    data class Plan(val kind: Kind, val query: String)

    fun plan(raw: String): Plan {
        val q = raw.trim()
        val s = q.lowercase()
        val kind = when {
            listOf("song", "songs", "music", "listen to", "singer", "album", "track").any(s::contains) -> Kind.MUSIC
            listOf("video", "videos", "youtube", "watch ").any(s::contains) -> Kind.VIDEO
            listOf("news", "headlines", "breaking", "latest updates").any(s::contains) -> Kind.NEWS
            listOf("product", "buy ", "price of iphone", "laptop", "phone comparison", "shopping").any(s::contains) -> Kind.PRODUCT
            listOf("cricket", "football", "soccer", "basketball", "tennis", "match result", "sports").any(s::contains) -> Kind.SPORTS
            listOf("gold price", "silver price", "crude oil", "commodity", "copper price", "wheat price").any(s::contains) -> Kind.COMMODITY
            listOf("research", "study ", "compare sources", "deep dive").any(s::contains) -> Kind.RESEARCH
            listOf("website", "websites", "site for", "official site").any(s::contains) -> Kind.WEB
            else -> Kind.RESEARCH
        }
        return Plan(kind, q)
    }
}
