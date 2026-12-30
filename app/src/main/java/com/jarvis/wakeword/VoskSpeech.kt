package com.jarvis.wakeword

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
    private const val MAX_SECONDS = 180
    private const val SILENCE_MS = 2000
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

    /** Loads an installed model early, so the first question is not kept waiting. */
    fun warm(context: Context, language: String) {
        val app = context.applicationContext
        if (!isModelInstalled(app, language)) return
        Thread {
            runCatching { loadModel(downloadModel(app, modelFor(language), {}).absolutePath) }
        }.start()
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
                    // Nobody spoke: do not hold the microphone for the full limit
                    if (!speechDetected && elapsed >= 10000) break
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
