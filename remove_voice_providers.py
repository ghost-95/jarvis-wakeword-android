from pathlib import Path
import shutil
import sys

BASE = Path("app/src/main/java/com/jarvis/wakeword")
FILES = {
    "providers": BASE / "Providers.kt",
    "keys": BASE / "KeysActivity.kt",
    "app": BASE / "App.kt",
}

for name, path in FILES.items():
    if not path.exists():
        sys.exit(f"ERROR: Missing {path}")

def backup(path):
    b = path.with_name(path.name + ".voice-removal-backup")
    if not b.exists():
        shutil.copy2(path, b)

def replace_region(src, start, end, replacement, label):
    a = src.find(start)
    if a < 0:
        raise RuntimeError(f"Start anchor missing: {label}")
    b = src.find(end, a + len(start))
    if b < 0:
        raise RuntimeError(f"End anchor missing: {label}")
    return src[:a] + replacement + src[b:]

for p in FILES.values():
    backup(p)

try:
    # ---------- Providers.kt ----------
    p = FILES["providers"]
    s = p.read_text()

    s = s.replace("import android.media.MediaPlayer\n", "")
    s = s.replace("    private var player: MediaPlayer? = null\n", "")

    # Replace the entire online voice implementation ONCE.
    s = replace_region(
        s,
        '    private const val DEFAULT_VOICE = "JBFqnCBsd6RMkjVDRZzb"',
        "    private var phone: TextToSpeech? = null",
        '''    /** Active voice is currently Android's built-in text-to-speech. */
    @Volatile
    var lastVoice = "Phone voice"
        private set

    fun voiceReady(context: Context): Boolean = true

    /** Uses the phone's built-in speech engine. */
    fun speak(context: Context, text: String, done: () -> Unit, failed: () -> Unit) {
        stop()
        val mine = ++round
        speaking = true
        phoneSpeak(context.applicationContext, text, mine, done, failed)
    }

''',
        "online voice implementation"
    )

    # Remove old MediaPlayer cleanup from phone fallback and stop().
    s = s.replace(
        "        runCatching { player?.release() }\n        player = null\n", ""
    )

    # Remove online-provider key reporting from diagnostics.
    facts_start = "        val facts = "
    facts_end = '        report("$facts\\n\\nPlaying a test line…")'
    s = replace_region(
        s,
        facts_start,
        facts_end,
        '''        val facts = "Media volume: $volume of $top" +
            (if (volume == 0) "  <- TURN IT UP" else "") +
            "\\\\nSound goes to: " +
            (if (wireless.isEmpty()) "phone or wire" else "Bluetooth ($wireless)")
''',
        "voice diagnostics"
    )

    # Replace the old online voice test branch.
    s = replace_region(
        s,
        '            "voice" -> {',
        '            "brain" ->',
        '            "voice" -> "Phone text-to-speech is active."\\n',
        "voice test branch"
    )

    if any(x in s for x in (
        "MediaPlayer", "player?.", "elevenSpeech(", "fishSpeech(",
        "onlineVoices(", "elevenlabs.io", "api.fish.audio"
    )):
        raise RuntimeError("Online voice implementation remains in Providers.kt")

    p.write_text(s)

    # ---------- KeysActivity.kt ----------
    p = FILES["keys"]
    s = p.read_text()

    s = replace_region(
        s,
        "        val voices = listOf(",
        '        section("Brain and coding: OpenRouter"',
        "",
        "voice selector and voice provider key sections"
    )

    if "ElevenLabs" in s or "Fish Audio" in s:
        raise RuntimeError("Voice provider settings remain in KeysActivity.kt")

    p.write_text(s)

    # ---------- App.kt ----------
    p = FILES["app"]
    s = p.read_text()
    marker = "voice_providers_removed_v1"

    if marker not in s:
        anchor = "        super.onCreate()"
        if anchor not in s:
            raise RuntimeError("Application startup anchor missing")

        s = s.replace(
            anchor,
            anchor + '''
        // Clear disabled online voice credentials once, on the next app launch.
        val voiceCleanup = Brain.prefs(this)
        if (!voiceCleanup.getBoolean("voice_providers_removed_v1", false)) {
            listOf("eleven", "eleven_voice", "fish", "fish_voice", "fish_model")
                .forEach { Vault.put(this, it, "") }

            voiceCleanup.edit()
                .remove("voice_choice")
                .putBoolean("voice_providers_removed_v1", true)
                .apply()

            cacheDir.listFiles()
                ?.filter { it.name == "voice.mp3" || it.name.startsWith("voice-") }
                ?.forEach { runCatching { it.delete() } }
        }
''',
            1
        )

    p.write_text(s)

    # Final checks.
    providers_text = FILES["providers"].read_text()
    keys_text = FILES["keys"].read_text()
    app_text = FILES["app"].read_text()

    assert "fun speak(" in providers_text
    assert "phoneSpeak(" in providers_text
    assert "ElevenLabs" not in keys_text
    assert "Fish Audio" not in keys_text
    assert marker in app_text

    print("SUCCESS: Voice-provider removal patch applied.")
    print("ElevenLabs and Fish Audio code removed from voice routing and Settings.")
    print("Phone TTS remains as the active voice.")
    print("Saved voice keys will be cleared on the next app launch.")
    print("Other provider keys were not modified.")

except Exception as error:
    print(f"ERROR: {error}")
    print("Restoring original files...")
    for path in FILES.values():
        b = path.with_name(path.name + ".voice-removal-backup")
        if b.exists():
            shutil.copy2(b, path)
    sys.exit(1)
