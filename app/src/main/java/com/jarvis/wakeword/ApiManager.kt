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
    val integrated: Boolean = true,
    val preferenceName: String? = null
)

object ApiManager {

    val providers = listOf(
        ApiProvider("Gemini", ApiCategory.AI, emptyList(), true, "gemini"),
        ApiProvider("Groq", ApiCategory.AI, listOf("groq")),
        ApiProvider("OpenRouter", ApiCategory.AI, listOf("openrouter")),
        ApiProvider("Tavily", ApiCategory.SEARCH, emptyList(), true, "tavily"),
        ApiProvider("Fish Audio", ApiCategory.VOICE, listOf("fish")),
        ApiProvider("Vosk Offline", ApiCategory.SPEECH, emptyList(), true),
        ApiProvider("Cloudflare Workers AI", ApiCategory.IMAGES,
            listOf("cf_account", "cf_token")),
        ApiProvider("Finnhub", ApiCategory.FINANCE, listOf("finnhub")),
        ApiProvider("Alpha Vantage", ApiCategory.FINANCE, listOf("alpha")),
        ApiProvider("Webhook", ApiCategory.AUTOMATION, listOf("webhook"))
    )

    fun isConfigured(context: Context, provider: ApiProvider): Boolean {
        if (!provider.integrated) return false
        if (provider.name == "Vosk Offline") return true

        provider.preferenceName?.let { name ->
            return Keys.has(context, name)
        }

        if (provider.keyNames.isEmpty()) return false
        return provider.keyNames.all { !Vault.get(context, it).isBlank() }
    }

    fun configuredCount(context: Context): Int =
        providers.count { isConfigured(context, it) }

    fun dashboard(context: Context): String = buildString {
        val ready = configuredCount(context)
        appendLine("CONNECTED SERVICES: $ready / ${providers.size}")
        appendLine("")

        ApiCategory.entries.forEach { category ->
            val entries = providers.filter { it.category == category }
            if (entries.isNotEmpty()) {
                appendLine(category.label.uppercase())
                entries.forEach { provider ->
                    val status = when {
                        !provider.integrated -> "PLANNED"
                        isConfigured(context, provider) -> "READY"
                        else -> "NEEDS SETUP"
                    }
                    appendLine("  ${provider.name}  ·  $status")
                }
                appendLine("")
            }
        }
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

    fun summary(context: Context): String =
        ApiCategory.entries.joinToString("\n") { category ->
            "${category.label}: ${categorySummary(context, category)}"
        }

    /**
     * Task-aware routing with automatic failover.
     * Explicit provider selection is respected as the first choice.
     */
    fun routeChat(
        context: Context,
        selected: String,
        quick: Boolean,
        turns: List<Pair<String, String>>,
        extra: String = "",
        geminiFallback: () -> String
    ): String {
        val ready = Keys.ready(context)
        val prompt = turns.lastOrNull()?.second.orEmpty().lowercase()
        val complexTask = !quick && (
            prompt.length > 600 ||
            Regex(
                "\\b(code|coding|debug|program|developer|architecture|plan|planning|" +
                "analyze|analysis|compare|research|design|build|implement|explain in detail|" +
                "step by step|solve)\\b"
            ).containsMatchIn(prompt)
        )
        Routing.problem(selected, ready)?.let { return it }
        val available = Health.order(Routing.order(selected, quick, complexTask, ready))

        val failures = mutableListOf<String>()

        for (provider in available) {
            try {
                val answer = when (provider) {
                    "gemini" -> geminiFallback()
                    "groq" -> Providers.groqChat(
                        context,
                        "You are JARVIS. Be accurate, helpful and concise." + extra,
                        turns
                    )
                    "openrouter" -> Providers.chat(
                        context,
                        "You are JARVIS. Be accurate, helpful and concise." + extra,
                        turns
                    )
                    else -> continue
                }

                if (answer.isNotBlank()) {
                    Health.worked(provider)
                    return answer
                }
                failures += "$provider returned an empty response."
            } catch (e: Exception) {
                Health.failed(provider, e.message ?: e.javaClass.simpleName)
                failures += "$provider: ${e.message?.take(100) ?: "request failed"}"
            }
        }

        throw IllegalStateException(
            "The AI service failed. " +
            failures.joinToString(" | ").take(350)
        )
    }
}
