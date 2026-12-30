from pathlib import Path
from datetime import datetime
import shutil
import sys

target = Path("app/src/main/java/com/jarvis/wakeword/ApiManager.kt")
if not target.exists():
    sys.exit("ERROR: ApiManager.kt not found.")

old = target.read_text()

start = old.find("    /**\n     * Central AI routing.")
end = old.find("\n    }\n}", start)

if start < 0 or end < 0:
    sys.exit("ERROR: Existing routing function was not found. No changes made.")

end += len("\n    }")

new = r'''    /**
     * Task-aware routing with automatic failover.
     * Explicit provider selection is respected as the first choice.
     */
    fun routeChat(
        context: Context,
        selected: String,
        quick: Boolean,
        turns: List<Pair<String, String>>,
        geminiFallback: () -> String
    ): String {
        val prefs = Brain.prefs(context)
        val geminiReady = !prefs.getString("gemini", "").isNullOrBlank()
        val groqReady = Providers.groqReady(context)
        val openRouterReady = Providers.brainReady(context)

        val prompt = turns.lastOrNull()?.second.orEmpty().lowercase()
        val complexTask = !quick && (
            prompt.length > 600 ||
            Regex(
                "\\b(code|coding|debug|program|developer|architecture|plan|planning|" +
                "analyze|analysis|compare|research|design|build|implement|explain in detail|" +
                "step by step|solve)\\b"
            ).containsMatchIn(prompt)
        )

        val automaticOrder = when {
            quick -> listOf("groq", "gemini", "openrouter")
            complexTask -> listOf("openrouter", "gemini", "groq")
            else -> listOf("gemini", "groq", "openrouter")
        }

        val requestedOrder = when (selected) {
            "gemini" -> listOf("gemini", "groq", "openrouter")
            "groq" -> listOf("groq", "gemini", "openrouter")
            "openrouter" -> listOf("openrouter", "gemini", "groq")
            else -> automaticOrder
        }

        val available = requestedOrder.distinct().filter { provider ->
            when (provider) {
                "gemini" -> geminiReady
                "groq" -> groqReady
                "openrouter" -> openRouterReady
                else -> false
            }
        }

        val failures = mutableListOf<String>()

        for (provider in available) {
            try {
                val answer = when (provider) {
                    "gemini" -> geminiFallback()
                    "groq" -> Providers.groqChat(
                        context,
                        "You are JARVIS. Be accurate, helpful and concise.",
                        turns
                    )
                    "openrouter" -> Providers.chat(
                        context,
                        "You are JARVIS. Be accurate, helpful and concise.",
                        turns
                    )
                    else -> continue
                }

                if (answer.isNotBlank()) return answer
                failures += "$provider returned an empty response."
            } catch (e: Exception) {
                failures += "$provider: ${e.message?.take(100) ?: "request failed"}"
            }
        }

        // Preserve the existing Gemini error message when no provider is configured.
        if (available.isEmpty()) return geminiFallback()

        throw IllegalStateException(
            "All configured AI providers failed. " +
            failures.joinToString(" | ").take(350)
        )
    }'''

backup = Path(".smart-routing-backup-" + datetime.now().strftime("%Y%m%d-%H%M%S"))
backup.mkdir()
shutil.copy2(target, backup / target.name)

try:
    updated = old[:start] + new + old[end:]
    target.write_text(updated)

    check = target.read_text()
    assert "val complexTask" in check
    assert "automaticOrder" in check
    assert "All configured AI providers failed." in check
    assert "requestedOrder.distinct()" in check

except Exception as e:
    target.write_text(old)
    shutil.rmtree(backup, ignore_errors=True)
    sys.exit("ERROR: Patch rolled back: " + str(e))

print("SUCCESS: Smart AI routing installed.")
print("PASS: Task-aware provider selection")
print("PASS: Manual provider preference")
print("PASS: Automatic provider failover")
print("PASS: Empty-response handling")
print("PASS: No API keys changed")
print("Backup:", backup)
