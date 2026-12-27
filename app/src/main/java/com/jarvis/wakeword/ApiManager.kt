package com.jarvis.wakeword

import android.content.Context

enum class ApiCategory(val label: String) {
    AI("AI and language models"),
    SEARCH("Web search and research"),
    VOICE("Voice generation"),
    SPEECH("Speech recognition"),
    WEATHER("Weather and maps"),
    IMAGES("Images and media"),
    FINANCE("Finance and markets"),
    SPORTS("Sports data"),
    DEVELOPER("Developer tools"),
    AUTOMATION("Automation")
}

data class ApiProvider(
    val name: String,
    val category: ApiCategory,
    val keyNames: List<String>,
    val integrated: Boolean = true
)

object ApiManager {

    // Central registry. Add new integrations here as they are implemented.
    val providers = listOf(
        ApiProvider("OpenRouter", ApiCategory.AI, listOf("openrouter")),
        ApiProvider("Groq", ApiCategory.AI, listOf("groq")),
        ApiProvider("ElevenLabs", ApiCategory.VOICE, listOf("eleven")),
        ApiProvider("Whisper", ApiCategory.SPEECH, emptyList(), false),
        ApiProvider("Cloudflare Workers AI", ApiCategory.IMAGES,
            listOf("cf_account", "cf_token")),
        ApiProvider("Finnhub", ApiCategory.FINANCE, listOf("finnhub")),
        ApiProvider("Alpha Vantage", ApiCategory.FINANCE, listOf("alpha")),
        ApiProvider("Webhook", ApiCategory.AUTOMATION, listOf("webhook"))
    )

    fun isConfigured(context: Context, provider: ApiProvider): Boolean {
        if (!provider.integrated || provider.keyNames.isEmpty()) return false
        return provider.keyNames.all { Vault.has(context, it) }
    }

    fun categorySummary(context: Context, category: ApiCategory): String {
        val entries = providers.filter { it.category == category }
        if (entries.isEmpty()) return "Not connected yet"

        return entries.joinToString(" · ") { provider ->
            when {
                !provider.integrated -> "${provider.name}: planned"
                isConfigured(context, provider) -> "${provider.name}: configured"
                else -> "${provider.name}: needs key"
            }
        }
    }

    fun summary(context: Context): String {
        return ApiCategory.entries.joinToString("\n") { category ->
            "${category.label}: ${categorySummary(context, category)}"
        }
    }
}
