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
        ApiProvider("Claude", ApiCategory.AI, listOf("claude")),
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
     * Tries the services in the router's order. Every one gets the same instructions, so a
     * fallback still knows the date, your memories and your language.
     */
    fun routeChat(
        context: Context,
        selected: String,
        target: Router.Target,
        turns: List<Pair<String, String>>,
        system: String,
        geminiFallback: () -> String
    ): String {
        val ready = Keys.ready(context)
        Routing.problem(selected, ready)?.let { return it }
        val causes = mutableListOf<Failure.Cause>()

        for (provider in Router.order(selected, target, ready)) {
            val started = System.currentTimeMillis()
            try {
                val answer = when (provider) {
                    "gemini" -> geminiFallback()
                    "groq" -> Providers.groqChat(context, system, turns)
                    "openrouter" -> Providers.chat(context, system, turns)
                    "claude" -> Providers.claudeChat(context, system, turns)
                    "openai" -> Providers.openaiChat(context, system, turns)
                    else -> continue
                }
                check(answer.isNotBlank()) { "the service sent an empty reply" }
                val millis = System.currentTimeMillis() - started
                Health.worked(provider, millis)
                Router.last = "${target.name.lowercase()} request answered by $provider in ${millis / 100 / 10.0}s" +
                    if (causes.isEmpty()) "" else " after ${causes.size} failed"
                return answer
            } catch (e: Exception) {
                Health.failed(provider, e.message ?: e.javaClass.simpleName)
                causes.add(Failure.cause(e))
            }
        }

        // The network can look connected and still not work, so the phone's own model is the last resort
        if (Failure.Cause.INTERNET in causes && selected !in Routing.PROVIDERS && Offline.ready(context)) {
            val answer = Offline.ask(context, system, turns.lastOrNull()?.second.orEmpty())
            if (!answer.startsWith("The offline model failed")) {
                Router.last = "answered on the phone because the internet failed"
                return "(Offline answer) $answer"
            }
        }

        Router.last = "${target.name.lowercase()} request failed on every service"
        throw IllegalStateException(Failure.advice(causes))
    }
}
