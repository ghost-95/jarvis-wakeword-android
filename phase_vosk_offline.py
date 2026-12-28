from pathlib import Path
import shutil
import sys

BASE = Path("app/src/main/java/com/jarvis/wakeword")
SERVICE = BASE / "WakeWordService.kt"
API = BASE / "ApiManager.kt"
KEYS = BASE / "KeysActivity.kt"
GRADLE = Path("app/build.gradle.kts")
WHISPER = BASE / "WhisperSpeech.kt"
VOSK = BASE / "VoskSpeech.kt"

files = [SERVICE, API, KEYS, GRADLE, WHISPER]
for p in files:
    if not p.exists():
        sys.exit(f"ERROR: Required file missing: {p}")

if VOSK.exists():
    sys.exit("ERROR: VoskSpeech.kt already exists. Refusing to overwrite.")

backups = {}
for p in files:
    b = p.with_name(p.name + ".vosk-backup")
    if not b.exists():
        shutil.copy2(p, b)
    backups[p] = b

try:
    # --------------------------------------------------
    # 1. Add Vosk Android dependency
    # --------------------------------------------------
    gradle = GRADLE.read_text()
    dependency = 'implementation("com.alphacephei:vosk-android:0.3.75")'

    if dependency not in gradle:
        anchor = 'dependencies {\n'
        if anchor not in gradle:
            raise RuntimeError("Gradle dependencies block not found.")
        gradle = gradle.replace(anchor, anchor + "    " + dependency + "\n", 1)

    GRADLE.write_text(gradle)

    # --------------------------------------------------
    # 2. Create offline Vosk speech engine
    # --------------------------------------------------
    VOSK.write_text(r'''package com.jarvis.wakeword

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
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipInputStream
import kotlin.math.sqrt

object VoskSpeech {
    private const val TAG = "JARVIS-Vosk"
    private const val RATE = 16000
    private const val MAX_SECONDS = 25
    private const val SILENCE_MS = 950
    private const val RMS_THRESHOLD = 380.0

    private val main = Handler(Looper.getMainLooper())
    private val modelLock = Any()

    private var cachedModel: Model? = null
    private var cachedModelPath = ""

    private data class ModelInfo(
        val name: String,
        val url: String
    )

    private fun modelFor(language: String): ModelInfo {
        return if (
            language.lowercase().contains("hindi") ||
            language.lowercase() == "hi"
        ) {
            ModelInfo(
                "vosk-model-small-hi-0.22",
                "https://alphacephei.com/vosk/models/vosk-model-small-hi-0.22.zip"
            )
        } else {
            ModelInfo(
                "vosk-model-small-en-us-0.15",
                "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
            )
        }
    }

    class Session(private val stopAction: () -> Unit) {
        fun cancel() = stopAction()
    }

    fun isModelInstalled(context: Context, language: String = "English"): Boolean {
        val info = modelFor(language)
        return File(
            context.filesDir,
            "vosk_models/${info.name}/am/final.mdl"
        ).isFile
    }

    private fun postStatus(callback: (String) -> Unit, message: String) {
        main.post { callback(message) }
    }

    private fun downloadModel(
        context: Context,
        info: ModelInfo,
        status: (String) -> Unit
    ): File {
        val root = File(context.filesDir, "vosk_models")
        val target = File(root, info.name)
        val required = File(target, "am/final.mdl")

        if (required.isFile) return target

        root.mkdirs()

        val zipFile = File(root, "${info.name}.zip.part")
        val completeZip = File(root, "${info.name}.zip")
        val staging = File(root, "${info.name}.extracting")

        zipFile.delete()
        staging.deleteRecursively()
        staging.mkdirs()

        val connection = URL(info.url).openConnection() as HttpURLConnection
        connection.connectTimeout = 20000
        connection.readTimeout = 120000
        connection.instanceFollowRedirects = true

        try {
            connection.connect()

            check(connection.responseCode in 200..299) {
                "Vosk model download failed: HTTP ${connection.responseCode}"
            }

            val total = connection.contentLengthLong
            var downloaded = 0L
            var lastPercent = -1

            connection.inputStream.use { input ->
                FileOutputStream(zipFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count

                        if (total > 0) {
                            val percent = (downloaded * 100 / total).toInt()
                            if (percent >= lastPercent + 10) {
                                lastPercent = percent
                                postStatus(
                                    status,
                                    "Downloading ${info.name}: $percent%"
                                )
                            }
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }

        check(zipFile.length() > 1_000_000L) {
            "Downloaded Vosk model archive is incomplete."
        }

        if (completeZip.exists()) completeZip.delete()
        check(zipFile.renameTo(completeZip)) {
            "Could not prepare Vosk model archive."
        }

        postStatus(status, "Installing offline speech model…")

        ZipInputStream(BufferedInputStream(completeZip.inputStream())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val output = File(staging, entry.name)

                val basePath = staging.canonicalPath + File.separator
                check(output.canonicalPath.startsWith(basePath)) {
                    "Unsafe path in Vosk model archive."
                }

                if (entry.isDirectory) {
                    output.mkdirs()
                } else {
                    output.parentFile?.mkdirs()
                    FileOutputStream(output).use { stream ->
                        zip.copyTo(stream)
                    }
                }
                zip.closeEntry()
            }
        }

        val modelFile = staging.walkTopDown().firstOrNull {
            it.isFile && it.name == "final.mdl" &&
                it.parentFile?.name == "am"
        } ?: throw Exception("Vosk model archive has an invalid structure.")

        val modelRoot = modelFile.parentFile!!.parentFile!!

        check(File(modelRoot, "conf/model.conf").isFile) {
            "Vosk model configuration is missing."
        }

        target.deleteRecursively()

        if (!modelRoot.renameTo(target)) {
            copyDirectory(modelRoot, target)
        }

        check(required.isFile) {
            "Vosk model installation did not complete."
        }

        staging.deleteRecursively()
        completeZip.delete()

        return target
    }

    private fun copyDirectory(source: File, target: File) {
        if (source.isDirectory) {
            target.mkdirs()
            source.listFiles()?.forEach {
                copyDirectory(it, File(target, it.name))
            }
        } else {
            source.inputStream().use { input ->
                FileOutputStream(target).use { output ->
                    input.copyTo(output)
                }
            }
        }
    }

    private fun loadModel(path: String): Model {
        synchronized(modelLock) {
            if (cachedModel != null && cachedModelPath == path) {
                return cachedModel!!
            }

            cachedModel?.let { runCatching { it.close() } }
            cachedModel = null
            cachedModelPath = ""

            val loaded = Model(path)
            cachedModel = loaded
            cachedModelPath = path
            return loaded
        }
    }

    fun start(
        context: Context,
        language: String,
        onStatus: (String) -> Unit,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ): Session {
        val cancelled = AtomicBoolean(false)
        val activeRecorder = AtomicReference<AudioRecord?>(null)
        val app = context.applicationContext
        val info = modelFor(language)

        Thread({
            var recognizer: Recognizer? = null
            var recorder: AudioRecord? = null

            try {
                check(
                    app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                ) { "Microphone permission is missing." }

                postStatus(
                    onStatus,
                    if (isModelInstalled(app, language))
                        "Loading offline speech recognition…"
                    else
                        "Preparing ${info.name} for offline use…"
                )

                val directory = downloadModel(app, info, onStatus)
                if (cancelled.get()) return@Thread

                val model = loadModel(directory.absolutePath)
                if (cancelled.get()) return@Thread

                recognizer = Recognizer(model, RATE.toFloat())

                val minBuffer = AudioRecord.getMinBufferSize(
                    RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )

                check(minBuffer > 0) {
                    "This device does not support the required microphone format."
                }

                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuffer, 6400)
                )
                activeRecorder.set(recorder)

                check(recorder.state == AudioRecord.STATE_INITIALIZED) {
                    "Could not initialize the microphone."
                }

                recorder.startRecording()
                postStatus(onStatus, "Listening offline with Vosk…")

                val buffer = ByteArray(3200)
                var elapsed = 0
                var silence = 0
                var speechDetected = false
                var transcript = ""

                while (!cancelled.get() && elapsed < MAX_SECONDS * 1000) {
                    val count = recorder.read(buffer, 0, buffer.size)

                    if (count < 0) {
                        throw Exception("Microphone read failed: $count")
                    }
                    if (count == 0) continue

                    var energy = 0.0
                    var samples = 0
                    var i = 0

                    while (i + 1 < count) {
                        val low = buffer[i].toInt() and 0xff
                        val high = buffer[i + 1].toInt()
                        val sample = (high shl 8) or low
                        energy += sample.toDouble() * sample.toDouble()
                        samples++
                        i += 2
                    }

                    val rms = if (samples > 0) sqrt(energy / samples) else 0.0
                    val duration = count * 1000 / (RATE * 2)
                    elapsed += duration

                    if (rms > RMS_THRESHOLD) {
                        speechDetected = true
                        silence = 0
                    } else if (speechDetected) {
                        silence += duration
                    }

                    val ended = recognizer.acceptWaveForm(buffer, count)

                    if (ended) {
                        val text = JSONObject(recognizer.result)
                            .optString("text")
                            .trim()

                        if (text.isNotBlank()) {
                            transcript = if (transcript.isBlank()) text
                                else "$transcript $text"
                        }

                        if (speechDetected) break
                    }

                    if (speechDetected && silence >= SILENCE_MS) break
                }

                if (cancelled.get()) return@Thread

                if (speechDetected) {
                    val finalText = JSONObject(recognizer.finalResult)
                        .optString("text")
                        .trim()

                    if (finalText.isNotBlank()) {
                        transcript = if (transcript.isBlank()) finalText
                            else "$transcript $finalText"
                    }
                }

                check(speechDetected && transcript.isNotBlank()) {
                    "No clear speech detected."
                }

                main.post {
                    if (!cancelled.get()) onResult(transcript.trim())
                }

            } catch (e: Exception) {
                Log.e(TAG, "Offline recognition failed", e)
                main.post {
                    if (!cancelled.get()) {
                        onError(e.message ?: "Vosk recognition failed.")
                    }
                }
            } finally {
                runCatching {
                    if (recorder?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        recorder?.stop()
                    }
                }
                runCatching { recorder?.release() }
                activeRecorder.set(null)
                runCatching { recognizer?.close() }
            }
        }, "JARVIS-Vosk").start()

        return Session {
            cancelled.set(true)
            runCatching {
                val current = activeRecorder.get()
                if (current?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    current.stop()
                }
            }
        }
    }
}
''')

    # --------------------------------------------------
    # 3. Replace Whisper service routing with Vosk
    # --------------------------------------------------
    service = SERVICE.read_text()

    old_fields = '''    private var whisperSession: WhisperSpeech.Session? = null
    private var whisperFailedThisSession = false'''

    new_fields = '''    private var voskSession: VoskSpeech.Session? = null
    private var voskFailedThisSession = false'''

    if old_fields not in service:
        raise RuntimeError("Whisper service state fields not found.")

    service = service.replace(old_fields, new_fields, 1)

    if "whisperFailedThisSession = false" not in service:
        raise RuntimeError("Whisper session reset not found.")

    service = service.replace(
        "whisperFailedThisSession = false",
        "voskFailedThisSession = false",
        1
    )

    old_destroy = '''    private fun destroyRecognizer() {
        whisperSession?.cancel()
        whisperSession = null
        recognitionGeneration++'''

    new_destroy = '''    private fun destroyRecognizer() {
        voskSession?.cancel()
        voskSession = null
        recognitionGeneration++'''

    if old_destroy not in service:
        raise RuntimeError("Recognizer cleanup block not found.")

    service = service.replace(old_destroy, new_destroy, 1)

    start = service.find("    private fun listen() {")
    end = service.find("    private fun listenAndroid() {", start)

    if start < 0 or end < 0:
        raise RuntimeError("Could not locate voice listening functions.")

    new_listen = '''    private fun listen() {
        if (destroyed || !talking) return

        if (voskFailedThisSession) {
            listenAndroid()
            return
        }

        voskSession?.cancel()
        lastPartial = ""

        val language = Brain.prefs(this)
            .getString("lang", "English") ?: "English"

        sendStatus(STATE_LISTENING, "Starting offline speech recognition…")

        voskSession = VoskSpeech.start(
            this,
            language,
            { message ->
                if (!destroyed && talking) {
                    sendStatus(STATE_LISTENING, message)
                }
            },
            { words ->
                main.post {
                    if (destroyed || !talking) return@post
                    voskSession = null
                    recognitionRetry = 0

                    if (words.isBlank()) {
                        missed()
                    } else {
                        note("Vosk heard: ${words.take(80)}")
                        heard(words)
                    }
                }
            },
            { message ->
                main.post {
                    if (destroyed || !talking) return@post

                    voskSession = null
                    voskFailedThisSession = true

                    note("Offline recognition unavailable; switching to Android speech.")
                    Log.w(TAG, "Vosk fallback: $message")

                    sendStatus(
                        STATE_LISTENING,
                        "Switching to phone speech recognition…"
                    )

                    listenAndroid()
                }
            }
        )
    }

'''
    service = service[:start] + new_listen + service[end:]

    # Cancel Vosk when the service is destroyed.
    anchor = '''        destroyed = true
        talking = false
        turn++'''

    replacement = '''        destroyed = true
        talking = false
        voskSession?.cancel()
        voskSession = null
        turn++'''

    if anchor not in service:
        raise RuntimeError("Service destruction anchor missing.")

    service = service.replace(anchor, replacement, 1)
    SERVICE.write_text(service)

    # --------------------------------------------------
    # 4. Remove Whisper key entry from Settings
    # --------------------------------------------------
    keys = KEYS.read_text()

    old_section = '''        section("Speech recognition: OpenAI Whisper",
            "platform.openai.com → API keys. Whisper transcribes microphone audio. API usage may incur charges; Android recognition remains the fallback.",
            "whisper",
            "openai" to "OpenAI API key")

'''

    if old_section not in keys:
        raise RuntimeError("Whisper Settings section not found.")

    keys = keys.replace(old_section, '''        section("Speech recognition: Vosk Offline",
            "Runs locally on your phone. English and Hindi models download once when first needed. No speech API key or per-request transcription charge.",
            "speech")

''', 1)
    KEYS.write_text(keys)

    # --------------------------------------------------
    # 5. Update central API registry
    # --------------------------------------------------
    api = API.read_text()

    old_provider = 'ApiProvider("Whisper", ApiCategory.SPEECH, listOf("openai"), true)'
    new_provider = 'ApiProvider("Vosk Offline", ApiCategory.SPEECH, emptyList(), true)'

    if old_provider not in api:
        raise RuntimeError("Whisper API registry entry not found.")

    api = api.replace(old_provider, new_provider, 1)

    anchor = '''        if (!provider.integrated) return false

        provider.preferenceName?.let { name ->'''

    replacement = '''        if (!provider.integrated) return false
        if (provider.name == "Vosk Offline") return true

        provider.preferenceName?.let { name ->'''

    if anchor not in api:
        raise RuntimeError("API configured-status anchor missing.")

    api = api.replace(anchor, replacement, 1)
    API.write_text(api)

    # --------------------------------------------------
    # 6. Remove old Whisper implementation
    # --------------------------------------------------
    remaining = []
    for source in BASE.rglob("*.kt"):
        if source == WHISPER:
            continue
        if "WhisperSpeech" in source.read_text(errors="ignore"):
            remaining.append(str(source))

    if remaining:
        raise RuntimeError(
            "Other WhisperSpeech references remain: " + ", ".join(remaining)
        )

    WHISPER.unlink()

    # --------------------------------------------------
    # 7. Verify final changes
    # --------------------------------------------------
    service = SERVICE.read_text()
    api = API.read_text()
    keys = KEYS.read_text()
    vosk = VOSK.read_text()
    gradle = GRADLE.read_text()

    assert "VoskSpeech.start(" in service
    assert "listenAndroid()" in service
    assert "voskFailedThisSession" in service
    assert "WhisperSpeech" not in service
    assert "Whisper" not in api
    assert "Vosk Offline" in api
    assert "OpenAI Whisper" not in keys
    assert "Vosk Offline" in keys
    assert "vosk-android:0.3.75" in gradle
    assert "vosk-model-small-hi-0.22" in vosk
    assert "vosk-model-small-en-us-0.15" in vosk

    print("SUCCESS: Vosk offline speech engine installed.")
    print("Whisper API transcription code and Settings entry removed.")
    print("Vosk is now the primary speech recognition engine.")
    print("Android SpeechRecognizer remains the automatic fallback.")
    print("Hindi and English models download only when first required.")
    print("No API keys were deleted or modified.")
    print("The old OpenAI key, if saved, is now unused by speech recognition.")

except Exception as e:
    print("ERROR:", e)
    print("Restoring original source files...")

    for p, b in backups.items():
        shutil.copy2(b, p)

    if VOSK.exists():
        VOSK.unlink()

    sys.exit(1)
