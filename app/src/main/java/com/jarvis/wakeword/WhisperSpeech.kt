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
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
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

        val activeRecorder = AtomicReference<AudioRecord?>(null)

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
                activeRecorder.set(recorder)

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
                activeRecorder.set(null)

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
                activeRecorder.set(null)
            }
        }, "JARVIS-Whisper").start()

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
