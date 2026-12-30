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
            return !Brain.prefs(context).getString(name, "").isNullOrBlank()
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
        ApiCategory.entries.joinToString("\\n") { category ->
            "${category.label}: ${categorySummary(context, category)}"
        }

    /**
     * Central AI routing.
     * Keeps the existing provider preference and Gemini fallback behavior.
     */
    fun routeChat(
        context: Context,
        selected: String,
        quick: Boolean,
        turns: List<Pair<String, String>>,
        geminiFallback: () -> String
    ): String {
        when (selected) {
            "groq" -> return runCatching {
                Providers.groqChat(context, "You are JARVIS. Be accurate and concise.", turns)
            }.getOrElse { geminiFallback() }

            "openrouter" -> return runCatching {
                Providers.chat(context, "You are JARVIS. Be accurate and concise.", turns)
            }.getOrElse { geminiFallback() }

            "gemini" -> return geminiFallback()
        }

        if (quick && Providers.groqReady(context)) {
            runCatching {
                return Providers.groqChat(
                    context, "You are JARVIS. Be accurate and concise.", turns
                )
            }
        }

        runCatching { return geminiFallback() }

        if (Providers.groqReady(context)) {
            runCatching {
                return Providers.groqChat(
                    context, "You are JARVIS. Be accurate and concise.", turns
                )
            }
        }

        if (Providers.brainReady(context)) {
            runCatching {
                return Providers.chat(
                    context, "You are JARVIS. Be accurate and concise.", turns
                )
            }
        }

        return geminiFallback()
    }
}
