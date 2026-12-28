from pathlib import Path
import shutil
import sys

BASE = Path("app/src/main/java/com/jarvis/wakeword")
FILES = {
    "service": BASE / "WakeWordService.kt",
    "keys": BASE / "KeysActivity.kt",
    "api": BASE / "ApiManager.kt",
    "providers": BASE / "Providers.kt",
}
NEW = BASE / "WhisperSpeech.kt"

for p in FILES.values():
    if not p.exists():
        sys.exit(f"ERROR: Missing {p}")

if NEW.exists():
    sys.exit("ERROR: WhisperSpeech.kt already exists. Refusing to overwrite.")

backups = {}
for p in FILES.values():
    b = p.with_name(p.name + ".phase4c-backup")
    if not b.exists():
        shutil.copy2(p, b)
    backups[p] = b

try:
    # -------------------------------------------------
    # 1. Whisper audio recorder and transcription client
    # -------------------------------------------------
    NEW.write_text(r'''package com.jarvis.wakeword

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

object WhisperSpeech {
    private const val TAG = "JARVIS-Whisper"
    private const val RATE = 16000
    private const val MAX_SECONDS = 20
    private const val SILENCE_MS = 900
    private const val THRESHOLD = 650.0

    class Session(private val stopAction: () -> Unit) {
        fun cancel() = stopAction()
    }

    fun start(
        context: Context,
        apiKey: String,
        language: String,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ): Session {
        val cancelled = AtomicBoolean(false)
        val main = Handler(Looper.getMainLooper())
        val app = context.applicationContext

        @Volatile
        var activeRecorder: AudioRecord? = null

        fun result(text: String) {
            if (!cancelled.get()) main.post {
                if (!cancelled.get()) onResult(text)
            }
        }

        fun error(message: String) {
            if (!cancelled.get()) main.post {
                if (!cancelled.get()) onError(message)
            }
        }

        Thread({
            var recorder: AudioRecord? = null

            try {
                check(app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED) {
                    "Microphone permission is not granted."
                }
                check(apiKey.isNotBlank()) { "OpenAI API key is missing." }

                val minBuffer = AudioRecord.getMinBufferSize(
                    RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                check(minBuffer > 0) { "This device does not support the required audio format." }

                val bufferSize = maxOf(minBuffer, RATE * 2 / 5)
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
                activeRecorder = recorder

                check(recorder.state == AudioRecord.STATE_INITIALIZED) {
                    "Microphone recorder could not initialize."
                }

                recorder.startRecording()

                val samples = ByteArrayOutputStream()
                val buffer = ShortArray(1600)
                var heardSpeech = false
                var speechSamples = 0
                var silenceMs = 0
                var totalMs = 0

                while (!cancelled.get() && totalMs < MAX_SECONDS * 1000) {
                    val count = recorder.read(buffer, 0, buffer.size)
                    if (count <= 0) {
                        if (count < 0) throw Exception("Microphone read failed: $count")
                        continue
                    }

                    var energy = 0.0
                    for (i in 0 until count) {
                        val value = buffer[i].toInt()
                        energy += value.toDouble() * value.toDouble()
                    }
                    val rms = sqrt(energy / count)
                    val duration = count * 1000 / RATE
                    totalMs += duration

                    val voice = rms > THRESHOLD
                    if (voice) {
                        heardSpeech = true
                        speechSamples += count
                        silenceMs = 0
                    } else if (heardSpeech) {
                        silenceMs += duration
                    }

                    for (i in 0 until count) {
                        val value = buffer[i].toInt()
                        samples.write(value and 0xff)
                        samples.write((value shr 8) and 0xff)
                    }

                    if (heardSpeech && silenceMs >= SILENCE_MS) break
                }

                if (cancelled.get()) return@Thread

                check(heardSpeech && speechSamples >= RATE / 4) {
                    "No clear speech detected. Please try again."
                }

                recorder.stop()
                recorder.release()
                recorder = null
                activeRecorder = null

                val pcm = samples.toByteArray()
                val wav = makeWav(pcm)
                val transcript = transcribe(wav, apiKey, language)

                check(transcript.isNotBlank()) { "Whisper returned an empty transcript." }
                result(transcript)

            } catch (e: Exception) {
                Log.e(TAG, "Whisper transcription failed", e)
                error(e.message ?: "Whisper transcription failed.")
            } finally {
                runCatching {
                    if (recorder?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        recorder?.stop()
                    }
                }
                runCatching { recorder?.release() }
                activeRecorder = null
            }
        }, "JARVIS-Whisper").start()

        return Session {
            cancelled.set(true)
            runCatching {
                val current = activeRecorder
                if (current?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    current.stop()
                }
            }
        }
    }

    private fun makeWav(pcm: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        val dataSize = pcm.size
        val totalSize = dataSize + 36

        fun ascii(value: String) {
            output.write(value.toByteArray(Charsets.US_ASCII))
        }

        fun little(value: Int) {
            output.write(value and 0xff)
            output.write((value shr 8) and 0xff)
            output.write((value shr 16) and 0xff)
            output.write((value shr 24) and 0xff)
        }

        ascii("RIFF")
        little(totalSize)
        ascii("WAVE")
        ascii("fmt ")
        little(16)
        output.write(1)
        output.write(0)
        output.write(1)
        output.write(0)
        little(RATE)
        little(RATE * 2)
        output.write(2)
        output.write(0)
        output.write(16)
        output.write(0)
        ascii("data")
        little(dataSize)
        output.write(pcm)
        return output.toByteArray()
    }

    private fun transcribe(
        audio: ByteArray,
        apiKey: String,
        language: String
    ): String {
        val boundary = "JarvisWhisperBoundary2026"
        val connection = URL("https://api.openai.com/v1/audio/transcriptions")
            .openConnection() as HttpURLConnection

        connection.connectTimeout = 20000
        connection.readTimeout = 45000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer $apiKey")
        connection.setRequestProperty(
            "Content-Type", "multipart/form-data; boundary=$boundary"
        )

        DataOutputStream(connection.outputStream).use { out ->
            fun field(name: String, value: String) {
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                out.write(value.toByteArray(Charsets.UTF_8))
                out.writeBytes("\r\n")
            }

            field("model", "whisper-1")
            field("response_format", "json")

            when (language.lowercase()) {
                "hindi" -> field("language", "hi")
                "english" -> field("language", "en")
            }

            out.writeBytes("--$boundary\r\n")
            out.writeBytes(
                "Content-Disposition: form-data; name=\"file\"; filename=\"jarvis.wav\"\r\n"
            )
            out.writeBytes("Content-Type: audio/wav\r\n\r\n")
            out.write(audio)
            out.writeBytes("\r\n--$boundary--\r\n")
            out.flush()
        }

        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                val message = connection.errorStream?.use {
                    String(it.readBytes()).take(250)
                }.orEmpty()
                throw Exception("OpenAI error $code: $message")
            }

            val body = connection.inputStream.use {
                String(it.readBytes(), Charsets.UTF_8)
            }
            return JSONObject(body).optString("text").trim()
        } finally {
            connection.disconnect()
        }
    }
}
''')

    # -------------------------------------------------
    # 2. Wire Whisper into the existing voice service
    # -------------------------------------------------
    p = FILES["service"]
    s = p.read_text()

    anchor = "    private var recognitionStartPending = false"
    if anchor not in s:
        raise RuntimeError("Recognition state anchor missing.")

    s = s.replace(
        anchor,
        anchor + '''
    private var whisperSession: WhisperSpeech.Session? = null
    private var whisperFailedThisSession = false
''',
        1
    )

    anchor = "        useOnDevice = false\n"
    if anchor not in s:
        raise RuntimeError("New conversation reset anchor missing.")

    s = s.replace(
        anchor,
        anchor + "        whisperFailedThisSession = false\n",
        1
    )

    anchor = "    private fun listen() {"
    if s.count(anchor) != 1:
        raise RuntimeError("Expected exactly one existing listen() function.")

    wrapper = '''    private fun listen() {
        if (destroyed || !talking) return

        val key = Vault.get(this, "openai")
        if (key.isBlank() || whisperFailedThisSession) {
            listenAndroid()
            return
        }

        whisperSession?.cancel()
        lastPartial = ""
        sendStatus(STATE_LISTENING, "Listening with Whisper…")

        val language = Brain.prefs(this).getString("lang", "").orEmpty()

        whisperSession = WhisperSpeech.start(
            this,
            key,
            language,
            { words ->
                main.post {
                    if (destroyed || !talking) return@post
                    whisperSession = null
                    recognitionRetry = 0
                    if (words.isBlank()) missed() else {
                        note("Whisper heard: ${words.take(80)}")
                        heard(words)
                    }
                }
            },
            { message ->
                main.post {
                    if (destroyed || !talking) return@post
                    whisperSession = null
                    whisperFailedThisSession = true
                    note("Whisper unavailable; switching to Android recognition.")
                    sendStatus(
                        STATE_LISTENING,
                        "Whisper unavailable. Switching to phone speech recognition…"
                    )
                    Log.w(TAG, "Whisper fallback: $message")
                    listenAndroid()
                }
            }
        )
    }

'''
    s = s.replace(anchor, wrapper + anchor.replace("listen()", "listenAndroid()"), 1)

    # Stop any active Whisper recording whenever the recognizer is destroyed.
    anchor = "    private fun destroyRecognizer() {\n"
    if anchor not in s:
        raise RuntimeError("destroyRecognizer anchor missing.")

    s = s.replace(
        anchor,
        anchor + '''        whisperSession?.cancel()
        whisperSession = null
''',
        1
    )

    p.write_text(s)

    # -------------------------------------------------
    # 3. Add OpenAI key field to Settings
    # -------------------------------------------------
    p = FILES["keys"]
    k = p.read_text()

    anchor = '''        section("Voice: ElevenLabs",
            "elevenlabs.io → Developers → API Keys. Default model: eleven_flash_v2_5. Phone TTS remains the fallback.",
            "voice",
            "eleven" to "ElevenLabs API key",
            "eleven_voice" to "Voice ID (optional)",
            "eleven_model" to "Model (optional; default eleven_flash_v2_5)")
'''
    if anchor not in k:
        raise RuntimeError("ElevenLabs Settings section anchor missing.")

    k = k.replace(
        anchor,
        anchor + '''
        section("Speech recognition: OpenAI Whisper",
            "platform.openai.com → API keys. Whisper transcribes microphone audio. API usage may incur charges; Android recognition remains the fallback.",
            "whisper",
            "openai" to "OpenAI API key")
''',
        1
    )
    p.write_text(k)

    # -------------------------------------------------
    # 4. Update provider registry
    # -------------------------------------------------
    p = FILES["api"]
    a = p.read_text()

    old = 'ApiProvider("Whisper", ApiCategory.SPEECH, emptyList(), false)'
    new = 'ApiProvider("Whisper", ApiCategory.SPEECH, listOf("openai"), true)'

    if old not in a:
        raise RuntimeError("Whisper registry entry did not match.")

    a = a.replace(old, new, 1)
    p.write_text(a)

    # -------------------------------------------------
    # 5. Add honest key-presence test
    # -------------------------------------------------
    p = FILES["providers"]
    v = p.read_text()

    anchor = '''            "voice" -> if (Vault.get(context, "eleven").isNotBlank()) {'''
    if anchor not in v:
        raise RuntimeError("Voice test branch anchor missing.")

    v = v.replace(
        anchor,
        '''            "whisper" -> if (Vault.get(context, "openai").isNotBlank()) {
                "KEY SAVED: Whisper will be tested during your next voice session."
            } else {
                "OpenAI API key is missing."
            }
''' + anchor,
        1
    )
    p.write_text(v)

    # -------------------------------------------------
    # 6. Final source checks
    # -------------------------------------------------
    service = FILES["service"].read_text()
    keys = FILES["keys"].read_text()
    api = FILES["api"].read_text()
    whisper = NEW.read_text()

    assert "private fun listenAndroid()" in service
    assert "WhisperSpeech.start(" in service
    assert "whisperSession?.cancel()" in service
    assert 'Vault.get(this, "openai")' in service
    assert 'listOf("openai"), true' in api
    assert '"openai" to "OpenAI API key"' in keys
    assert "api.openai.com/v1/audio/transcriptions" in whisper
    assert "MAX_SECONDS = 20" in whisper
    assert "makeWav(" in whisper

    print("SUCCESS: Phase 4C Whisper integration installed.")
    print("Whisper microphone capture and transcription added.")
    print("English/Hindi language preference supported; auto-detection otherwise.")
    print("Android SpeechRecognizer remains the fallback.")
    print("Hey JARVIS wake-word engine is unchanged.")
    print("No existing API keys were modified.")
    print("Add your OpenAI key in Settings before testing Whisper.")

except Exception as e:
    print("ERROR:", e)
    print("Restoring original source files...")
    for p, b in backups.items():
        shutil.copy2(b, p)
    if NEW.exists():
        NEW.unlink()
    sys.exit(1)
