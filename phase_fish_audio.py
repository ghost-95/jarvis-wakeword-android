from pathlib import Path
from datetime import datetime
import shutil
import re
import sys

ROOT = Path(".")
PROVIDERS = ROOT / "app/src/main/java/com/jarvis/wakeword/Providers.kt"
KEYS = ROOT / "app/src/main/java/com/jarvis/wakeword/KeysActivity.kt"
API = ROOT / "app/src/main/java/com/jarvis/wakeword/ApiManager.kt"

files = [PROVIDERS, KEYS, API]
for f in files:
    if not f.exists():
        sys.exit(f"ERROR: Missing {f}")

original = {f: f.read_text() for f in files}
updated = dict(original)

# Replace the existing ElevenLabs voice route with Fish Audio.
p = updated[PROVIDERS]
start = p.find("    // ---------- voice ----------")
end = p.find("    private var phone: TextToSpeech? = null")

if start < 0 or end < 0 or start >= end:
    sys.exit("ERROR: Voice section did not match. No files changed.")

fish_voice = r'''    // ---------- Fish Audio primary voice ----------

    fun voiceReady(context: Context): Boolean =
        Vault.get(context, "fish").isNotBlank()

    private fun fishAudio(context: Context, text: String): ByteArray {
        val key = Vault.get(context, "fish")
        check(key.isNotBlank()) { "Fish Audio API key is missing." }

        val model = Vault.get(context, "fish_model").ifBlank { "s3-pro" }
        val voice = Vault.get(context, "fish_voice").trim()

        val body = JSONObject()
            .put("text", text.take(3000))
            .put("format", "mp3")

        if (voice.isNotBlank()) body.put("reference_id", voice)

        return request(
            "https://api.fish.audio/v1/tts",
            mapOf(
                "Authorization" to "Bearer $key",
                "Accept" to "audio/mpeg",
                "model" to model
            ),
            body
        )
    }

    fun speak(context: Context, text: String, done: () -> Unit, failed: () -> Unit) {
        stop()
        val mine = ++round
        speaking = true

        if (Vault.get(context, "fish").isBlank()) {
            phoneSpeak(context.applicationContext, text, mine, done, failed)
            return
        }

        Thread {
            val file = File(context.cacheDir, "jarvis-fish-$mine.mp3")
            try {
                val audio = fishAudio(context, text)
                check(audio.isNotEmpty()) { "Fish Audio returned empty audio." }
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
                                lastVoice = "Fish Audio"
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

                        mp.setOnErrorListener { player, _, _ ->
                            runCatching { player.release() }
                            onlinePlayer = null
                            onlineFile = null
                            file.delete()
                            if (mine == round) {
                                voiceError = "Fish Audio playback failed; using Android voice."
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
                        voiceError = "Fish Audio playback failed: ${e.message?.take(100)}"
                        phoneSpeak(context.applicationContext, text, mine, done, failed)
                    }
                }
            } catch (e: Exception) {
                file.delete()
                main.post {
                    if (mine == round) {
                        voiceError = "Fish Audio unavailable: ${e.message?.take(120)}"
                        phoneSpeak(context.applicationContext, text, mine, done, failed)
                    }
                }
            }
        }.start()
    }

'''

updated[PROVIDERS] = p[:start] + fish_voice + p[end:]

# Replace the Settings voice section.
k = updated[KEYS]
old = '''        section("Voice: ElevenLabs",
            "elevenlabs.io → Developers → API Keys. Default model: eleven_flash_v2_5. Phone TTS remains the fallback.",
            "voice",
            "eleven" to "ElevenLabs API key",
            "eleven_voice" to "Voice ID (optional)",
            "eleven_model" to "Model (optional; default eleven_flash_v2_5)")'''

new = '''        section("Voice: Fish Audio",
            "fish.audio → API Keys. Recommended model: s3-pro. Speech uses API credit. Android TTS remains the automatic fallback.",
            "voice",
            "fish" to "Fish Audio API key",
            "fish_voice" to "Voice model ID (optional)",
            "fish_model" to "Model (default s3-pro; s3-pro-free for fair-use testing)")'''

if old not in k:
    sys.exit("ERROR: ElevenLabs Settings section not found. No files changed.")
updated[KEYS] = k.replace(old, new, 1)

# Replace the provider registry entry.
a = updated[API]
old_api = 'ApiProvider("ElevenLabs", ApiCategory.VOICE, listOf("eleven"))'
new_api = 'ApiProvider("Fish Audio", ApiCategory.VOICE, listOf("fish"))'

if old_api not in a:
    sys.exit("ERROR: ElevenLabs provider registry entry not found. No files changed.")
updated[API] = a.replace(old_api, new_api, 1)

# Update the real voice API test.
p = updated[PROVIDERS]
old_test = '''            "voice" -> if (Vault.get(context, "eleven").isNotBlank()) {
                val audio = elevenAudio(context, "JARVIS voice test.")
                check(audio.isNotEmpty()) { "Empty audio response." }
                "PASS: ElevenLabs returned ${audio.size / 1000} KB of audio."
            } else {
                "Phone TTS is active. Add an ElevenLabs key to enable cloud voice."
            }'''

new_test = '''            "voice" -> if (Vault.get(context, "fish").isNotBlank()) {
                val audio = fishAudio(context, "JARVIS voice test.")
                check(audio.isNotEmpty()) { "Empty audio response." }
                "PASS: Fish Audio returned ${audio.size / 1000} KB of audio."
            } else {
                "Android TTS is active. Add a Fish Audio key to enable cloud voice."
            }'''

if old_test not in p:
    sys.exit("ERROR: Existing voice test did not match. No files changed.")
updated[PROVIDERS] = p.replace(old_test, new_test, 1)

# Safety checks before writing.
if "elevenAudio(" in updated[PROVIDERS] or '"eleven"' in updated[KEYS]:
    sys.exit("ERROR: Old voice route still detected. No files changed.")

backup = ROOT / (".fish-audio-backup-" + datetime.now().strftime("%Y%m%d-%H%M%S"))
backup.mkdir()
for f in files:
    shutil.copy2(f, backup / f.name)

try:
    for f in files:
        f.write_text(updated[f])

    # Confirm the new route and fallback exist.
    checks = [
        ("Fish API endpoint", "https://api.fish.audio/v1/tts" in updated[PROVIDERS]),
        ("Fish Audio primary route", 'Vault.get(context, "fish")' in updated[PROVIDERS]),
        ("Android TTS fallback", "phoneSpeak(context.applicationContext, text, mine, done, failed)" in updated[PROVIDERS]),
        ("Fish Audio settings", "Voice: Fish Audio" in updated[KEYS]),
        ("Fish Audio registry", 'ApiProvider("Fish Audio"' in updated[API]),
        ("Fish Audio test", "PASS: Fish Audio returned" in updated[PROVIDERS]),
    ]

    failed = [name for name, ok in checks if not ok]
    if failed:
        raise RuntimeError("Verification failed: " + ", ".join(failed))

except Exception as e:
    for f in files:
        f.write_text(original[f])
    shutil.rmtree(backup, ignore_errors=True)
    sys.exit("ERROR: Patch rolled back: " + str(e))

print("\nSUCCESS: Fish Audio integration applied.")
for name, ok in checks:
    print("PASS:", name)
print("\nVosk recognition was not modified.")
print("Existing saved API keys were not deleted or overwritten.")
print("Backup:", backup)
