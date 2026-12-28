from pathlib import Path
import shutil
import sys

BASE = Path("app/src/main/java/com/jarvis/wakeword")
FILES = {
    "providers": BASE / "Providers.kt",
    "keys": BASE / "KeysActivity.kt",
}
BACKUPS = {}

for name, path in FILES.items():
    if not path.exists():
        sys.exit(f"ERROR: Missing {path}")
    backup = path.with_name(path.name + ".phase4-backup")
    if not backup.exists():
        shutil.copy2(path, backup)
    BACKUPS[path] = backup

try:
    # ---------- Universal API registry ----------
    registry = BASE / "ApiManager.kt"

    if not registry.exists():
        registry.write_text(r'''package com.jarvis.wakeword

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
''')
    else:
        raise RuntimeError("ApiManager.kt already exists; refusing to overwrite it.")

    # ---------- ElevenLabs TTS integration ----------
    p = FILES["providers"]
    s = p.read_text()

    if "PHASE4_ELEVENLABS" in s:
        raise RuntimeError("ElevenLabs integration already exists.")

    if "import android.media.MediaPlayer" not in s:
        s = s.replace(
            "import android.os.Looper",
            "import android.os.Looper\nimport android.media.MediaPlayer",
            1
        )

    anchor = "    private val main = Handler(Looper.getMainLooper())"
    if anchor not in s:
        raise RuntimeError("Providers main Handler anchor missing.")

    s = s.replace(
        anchor,
        anchor + '''

    // PHASE4_ELEVENLABS: cloud audio playback state.
    private var onlinePlayer: MediaPlayer? = null
    private var onlineFile: File? = null
''',
        1
    )

    old_speak = '''    fun speak(context: Context, text: String, done: () -> Unit, failed: () -> Unit) {
        stop()
        val mine = ++round
        speaking = true
        phoneSpeak(context.applicationContext, text, mine, done, failed)
    }'''

    new_speak = '''    // PHASE4_ELEVENLABS
    private fun elevenAudio(context: Context, text: String): ByteArray {
        val key = Vault.get(context, "eleven")
        check(key.isNotBlank()) { "ElevenLabs API key is missing." }

        val voice = Vault.get(context, "eleven_voice")
            .ifBlank { "JBFqnCBsd6RMkjVDRZzb" }
        val model = Vault.get(context, "eleven_model")
            .ifBlank { "eleven_flash_v2_5" }

        return request(
            "https://api.elevenlabs.io/v1/text-to-speech/$voice/stream?output_format=mp3_44100_128",
            mapOf(
                "xi-api-key" to key,
                "Accept" to "audio/mpeg"
            ),
            JSONObject()
                .put("text", text.take(3000))
                .put("model_id", model)
                .put("voice_settings", JSONObject()
                    .put("stability", 0.48)
                    .put("similarity_boost", 0.78))
        )
    }

    fun speak(context: Context, text: String, done: () -> Unit, failed: () -> Unit) {
        stop()
        val mine = ++round
        speaking = true

        if (Vault.get(context, "eleven").isBlank()) {
            phoneSpeak(context.applicationContext, text, mine, done, failed)
            return
        }

        Thread {
            val file = File(context.cacheDir, "jarvis-eleven-$mine.mp3")
            try {
                val audio = elevenAudio(context, text)
                check(audio.isNotEmpty()) { "ElevenLabs returned empty audio." }
                file.writeBytes(audio)

                main.post {
                    if (mine != round) {
                        file.delete()
                        return@post
                    }

                    try {
                        onlineFile = file
                        val mp = MediaPlayer()
                        onlinePlayer = mp

                        mp.setOnPreparedListener {
                            if (mine == round) {
                                voiceError = ""
                                lastVoice = "ElevenLabs"
                                it.start()
                            } else {
                                runCatching { it.release() }
                                file.delete()
                            }
                        }

                        mp.setOnCompletionListener {
                            if (mine == round) {
                                onlinePlayer = null
                                onlineFile = null
                                runCatching { it.release() }
                                file.delete()
                                speaking = false
                                done()
                            }
                        }

                        mp.setOnErrorListener { failedPlayer, _, _ ->
                            runCatching { failedPlayer.release() }
                            onlinePlayer = null
                            onlineFile = null
                            file.delete()
                            if (mine == round) {
                                voiceError = "ElevenLabs playback failed; using phone voice."
                                phoneSpeak(context.applicationContext, text, mine, done, failed)
                            }
                            true
                        }

                        mp.setDataSource(file.absolutePath)
                        mp.prepareAsync()
                    } catch (e: Exception) {
                        onlinePlayer = null
                        onlineFile = null
                        file.delete()
                        voiceError = "ElevenLabs playback failed: ${e.message?.take(100)}"
                        phoneSpeak(context.applicationContext, text, mine, done, failed)
                    }
                }
            } catch (e: Exception) {
                file.delete()
                main.post {
                    if (mine == round) {
                        voiceError = "ElevenLabs unavailable: ${e.message?.take(100)}"
                        phoneSpeak(context.applicationContext, text, mine, done, failed)
                    }
                }
            }
        }.start()
    }'''

    if old_speak not in s:
        raise RuntimeError("Exact Providers.speak function not found.")

    s = s.replace(old_speak, new_speak, 1)

    old_stop = '''        runCatching { phone?.stop() }
    }'''

    new_stop = '''        runCatching { phone?.stop() }
        runCatching { onlinePlayer?.stop() }
        runCatching { onlinePlayer?.release() }
        onlinePlayer = null
        runCatching { onlineFile?.delete() }
        onlineFile = null
    }'''

    if old_stop not in s:
        raise RuntimeError("Providers.stop cleanup anchor missing.")

    s = s.replace(old_stop, new_stop, 1)

    old_test = '''            "voice" -> "Phone text-to-speech is active."'''

    new_test = '''            "voice" -> if (Vault.get(context, "eleven").isNotBlank()) {
                val audio = elevenAudio(context, "JARVIS voice test.")
                check(audio.isNotEmpty()) { "Empty audio response." }
                "PASS: ElevenLabs returned ${audio.size / 1000} KB of audio."
            } else {
                "Phone TTS is active. Add an ElevenLabs key to enable cloud voice."
            }'''

    if old_test not in s:
        raise RuntimeError("Voice test branch anchor missing.")

    s = s.replace(old_test, new_test, 1)

    p.write_text(s)

    # ---------- Settings screen ----------
    p = FILES["keys"]
    k = p.read_text()

    heading = '''        page.addView(HudDesign.heading(this, "API KEYS", "ENCRYPTED ON THIS PHONE"))'''

    if heading not in k:
        raise RuntimeError("Settings heading anchor missing.")

    k = k.replace(
        heading,
        heading + '''
        page.addView(HudDesign.text(
            this,
            ApiManager.summary(this),
            11f,
            HudDesign.MUTED
        ))
''',
        1
    )

    groq_section_end = '''        section("Brain: Groq", "console.groq.com → API Keys. Default model: openai/gpt-oss-20b.",
            "groq", "groq" to "Groq API key", "groq_model" to "Model (blank = openai/gpt-oss-20b)")

'''

    voice_section = '''        section("Voice: ElevenLabs",
            "elevenlabs.io → Developers → API Keys. Default model: eleven_flash_v2_5. Phone TTS remains the fallback.",
            "voice",
            "eleven" to "ElevenLabs API key",
            "eleven_voice" to "Voice ID (optional)",
            "eleven_model" to "Model (optional; default eleven_flash_v2_5)")

'''

    if groq_section_end not in k:
        raise RuntimeError("Groq Settings insertion anchor missing.")

    k = k.replace(groq_section_end, groq_section_end + voice_section, 1)
    p.write_text(k)

    # ---------- Final safety checks ----------
    ps = FILES["providers"].read_text()
    ks = FILES["keys"].read_text()
    rs = registry.read_text()

    assert "fun elevenAudio(" in ps
    assert "fun speak(" in ps
    assert "MediaPlayer" in ps
    assert '"eleven" to "ElevenLabs API key"' in ks
    assert "ApiManager.summary(this)" in ks
    assert "enum class ApiCategory" in rs
    assert "Whisper" in rs and "planned" in rs

    print("SUCCESS: Phase 4A API Manager installed.")
    print("Central provider registry created.")
    print("ElevenLabs TTS integration added.")
    print("Phone TTS fallback preserved.")
    print("Fish Audio remains disabled.")
    print("Whisper is listed for the later speech-recognition integration.")
    print("Existing API credentials were not modified.")

except Exception as e:
    print("ERROR:", e)
    print("Restoring modified source files...")
    for path, backup in BACKUPS.items():
        shutil.copy2(backup, path)

    registry = BASE / "ApiManager.kt"
    if registry.exists():
        registry.unlink()

    sys.exit(1)
