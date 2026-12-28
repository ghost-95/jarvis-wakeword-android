from pathlib import Path
import shutil
import sys

BASE = Path("app/src/main/java/com/jarvis/wakeword")
API = BASE / "ApiManager.kt"
BRAIN = BASE / "Brain.kt"

for p in (API, BRAIN):
    if not p.exists():
        sys.exit(f"ERROR: Missing {p}")

backups = {}
for p in (API, BRAIN):
    b = p.with_name(p.name + ".phase4b-backup")
    if not b.exists():
        shutil.copy2(p, b)
    backups[p] = b

try:
    # Central provider registry and credential status.
    api = API.read_text()

    start = api.index("data class ApiProvider(")
    end = api.index("\nobject ApiManager", start)

    api = api[:start] + '''data class ApiProvider(
    val name: String,
    val category: ApiCategory,
    val keyNames: List<String>,
    val integrated: Boolean = true,
    val preferenceName: String? = null
)
''' + api[end:]

    start = api.index("object ApiManager {")
    api = api[:start] + '''object ApiManager {

    val providers = listOf(
        ApiProvider("Gemini", ApiCategory.AI, emptyList(), true, "gemini"),
        ApiProvider("Groq", ApiCategory.AI, listOf("groq")),
        ApiProvider("OpenRouter", ApiCategory.AI, listOf("openrouter")),
        ApiProvider("Tavily", ApiCategory.SEARCH, emptyList(), true, "tavily"),
        ApiProvider("ElevenLabs", ApiCategory.VOICE, listOf("eleven")),
        ApiProvider("Whisper", ApiCategory.SPEECH, emptyList(), false),
        ApiProvider("Cloudflare Workers AI", ApiCategory.IMAGES,
            listOf("cf_account", "cf_token")),
        ApiProvider("Finnhub", ApiCategory.FINANCE, listOf("finnhub")),
        ApiProvider("Alpha Vantage", ApiCategory.FINANCE, listOf("alpha")),
        ApiProvider("Webhook", ApiCategory.AUTOMATION, listOf("webhook"))
    )

    fun isConfigured(context: Context, provider: ApiProvider): Boolean {
        if (!provider.integrated) return false

        provider.preferenceName?.let { name ->
            return !Brain.prefs(context).getString(name, "").isNullOrBlank()
        }

        if (provider.keyNames.isEmpty()) return false
        return provider.keyNames.all { !Vault.get(context, it).isBlank() }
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
        ApiCategory.entries.joinToString("\\\\n") { category ->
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
'''
    API.write_text(api)

    # Move Brain's existing provider selection into ApiManager.
    brain = BRAIN.read_text()

    old = '''        // Attachments remain on Gemini. Text-only requests can use the selected provider.
        if (file == null) {
            val turns = history.takeLast(if (quick) 4 else 16).map { it.first to it.second.take(2000) } +
                ("user" to prompt)
            val selected = prefs(context).getString("ai_provider", "auto") ?: "auto"

            when (selected) {
                "groq" -> return runCatching {
                    Providers.groqChat(context, system, turns)
                }.getOrElse { geminiReply() }

                "openrouter" -> return runCatching {
                    Providers.chat(context, system, turns)
                }.getOrElse { geminiReply() }

                "auto" -> {
                    // Groq answers much faster, which matters after a web search
                    if (quick && Providers.groqReady(context)) {
                        runCatching { return Providers.groqChat(context, system, turns) }
                    }
                    runCatching { return geminiReply() }
                    if (Providers.groqReady(context)) {
                        runCatching { return Providers.groqChat(context, system, turns) }
                    }
                    if (Providers.brainReady(context)) {
                        runCatching { return Providers.chat(context, system, turns) }
                    }
                    return geminiReply()
                }
            }
        }

        return geminiReply()'''

    new = '''        // Text-only AI requests use the central API router.
        // Attachments continue through Gemini's existing upload pipeline.
        if (file == null) {
            val turns = history.takeLast(if (quick) 4 else 16)
                .map { it.first to it.second.take(2000) } + ("user" to prompt)

            val selected = prefs(context)
                .getString("ai_provider", "auto") ?: "auto"

            return ApiManager.routeChat(
                context = context,
                selected = selected,
                quick = quick,
                turns = turns,
                geminiFallback = { geminiReply() }
            )
        }

        return geminiReply()'''

    if old not in brain:
        raise RuntimeError("Brain AI routing block did not match current source.")

    brain = brain.replace(old, new, 1)
    BRAIN.write_text(brain)

    # Verify key integration and routing.
    check_api = API.read_text()
    check_brain = BRAIN.read_text()

    assert "fun routeChat(" in check_api
    assert "ApiManager.routeChat(" in check_brain
    assert 'ApiProvider("Gemini"' in check_api
    assert 'ApiProvider("Tavily"' in check_api
    assert 'ApiProvider("Whisper"' in check_api
    assert "geminiFallback = { geminiReply() }" in check_brain

    print("SUCCESS: Phase 4B API routing installed.")
    print("Gemini, Groq and OpenRouter now use the central router.")
    print("Automatic fallback behavior preserved.")
    print("Gemini and Tavily credential status included in registry.")
    print("Attachments continue using Gemini.")
    print("Whisper remains planned until its microphone audio pipeline is implemented.")
    print("No API keys or saved credentials were changed.")

except Exception as e:
    print("ERROR:", e)
    print("Restoring original files...")
    for p, b in backups.items():
        shutil.copy2(b, p)
    sys.exit(1)
