package com.jarvis.wakeword

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/** Records one sentence and has an online speech model write it down. */
object CloudSpeech {
    private const val RATE = 16000
    private val main = Handler(Looper.getMainLooper())

    fun ready(context: Context): Boolean {
        val prefs = Brain.prefs(context)
        if (!prefs.getBoolean("cloud_hearing", true) || Offline.active(context) || Offline.hybrid(context)) return false
        val net = context.getSystemService(ConnectivityManager::class.java)
        val online = net.getNetworkCapabilities(net.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        return online && (Vault.has(context, "groq") || Keys.has(context, "gemini"))
    }

    fun start(
        context: Context,
        wait: Int,
        onStatus: (String) -> Unit,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ): VoskSpeech.Session {
        val app = context.applicationContext
        val cancelled = AtomicBoolean(false)
        fun post(block: () -> Unit) = main.post { if (!cancelled.get()) block() }
        Thread({
            try {
                val sound = record(app, cancelled, wait) { post { onStatus("Listening…") } }
                if (cancelled.get()) return@Thread
                if (sound == null) {
                    post { onResult("") }
                    return@Thread
                }
                post { onStatus("Understanding…") }
                val words = transcribe(app, wav(sound))
                post { onResult(words) }
            } catch (e: Exception) {
                post { onError(e.message ?: "Online hearing failed.") }
            }
        }, "JARVIS-Hearing").start()
        return VoskSpeech.Session { cancelled.set(true) }
    }

    /** Null when nobody spoke. */
    private fun record(context: Context, cancelled: AtomicBoolean, wait: Int, started: () -> Unit): ByteArray? {
        check(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED) { "Microphone permission is missing." }
        val smallest = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(smallest > 0) { "Microphone format not supported." }
        val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(smallest, 6400))
        // Uses the phone's own noise suppression where it has one
        val quieter = runCatching {
            if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(recorder.audioSessionId)
                ?.apply { enabled = true } else null
        }.getOrNull()
        // Takes JARVIS's own voice out of what it hears, and lifts quiet speech
        val echo = runCatching {
            if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(recorder.audioSessionId)
                ?.apply { enabled = true } else null
        }.getOrNull()
        val gain = runCatching {
            if (AutomaticGainControl.isAvailable()) AutomaticGainControl.create(recorder.audioSessionId)
                ?.apply { enabled = true } else null
        }.getOrNull()
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Could not open the microphone." }
            recorder.startRecording()
            started()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(3200) // a tenth of a second
            var elapsed = 0
            var silence = 0
            var voiced = 0
            var noise = 250.0
            while (!cancelled.get() && elapsed < 180_000) {
                val count = recorder.read(buffer, 0, buffer.size)
                check(count >= 0) { "Microphone read failed." }
                if (count == 0) continue
                out.write(buffer, 0, count)
                val samples = ByteBuffer.wrap(buffer, 0, count).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                var energy = 0.0
                val total = samples.remaining()
                while (samples.hasRemaining()) samples.get().toDouble().let { energy += it * it }
                val level = if (total > 0) sqrt(energy / total) else 0.0
                val length = count * 1000 / (RATE * 2)
                elapsed += length
                if (level > (noise * 2.2).coerceIn(300.0, 1500.0)) {
                    voiced += length
                    silence = 0
                } else {
                    // Follows the room's background noise
                    noise = noise * 0.9 + level * 0.1
                    silence += length
                }
                if (voiced >= 250 && silence >= VoiceFlow.silenceNeeded(voiced)) break
                if (voiced < 250 && elapsed >= wait) break
            }
            return if (voiced >= 250) out.toByteArray() else null
        } finally {
            runCatching { recorder.stop() }
            quieter?.release()
            echo?.release()
            gain?.release()
            recorder.release()
        }
    }

    private fun wav(sound: ByteArray): ByteArray {
        val head = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        head.put("RIFF".toByteArray()).putInt(36 + sound.size).put("WAVEfmt ".toByteArray())
        head.putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        head.put("data".toByteArray()).putInt(sound.size)
        return head.array() + sound
    }

    /** Groq's Whisper first, then Gemini. */
    private fun transcribe(context: Context, wav: ByteArray): String {
        var problem = "No speech key."
        if (Vault.has(context, "groq")) {
            try {
                return whisper(context, wav)
            } catch (e: Exception) {
                problem = e.message ?: "Groq failed."
            }
        }
        val key = Keys.get(context, "gemini")
        check(key.isNotBlank()) { problem }
        val model = Brain.prefs(context).getString("model", "").orEmpty().ifBlank { "gemini-3.5-flash-lite" }
        val parts = JSONArray()
            .put(JSONObject().put("text", "Write down exactly the words spoken in this audio. The speaker " +
                "uses English, Hindi or a mix, with an Indian accent. Reply with the words only. " +
                "Reply with nothing if there is no clear speech."))
            .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/wav")
                .put("data", Base64.encodeToString(wav, Base64.NO_WRAP))))
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
        val reply = JSONObject(send(
            "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
            "x-goog-api-key", key, "application/json", body.toString().toByteArray()
        ))
        val answer = reply.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").optJSONArray("parts")
            ?: return ""
        return (0 until answer.length()).joinToString("") { answer.getJSONObject(it).optString("text") }.trim()
    }

    private fun whisper(context: Context, wav: ByteArray): String {
        val edge = "jarvis" + System.currentTimeMillis()
        val out = ByteArrayOutputStream()
        fun field(name: String, value: String) = out.write(
            "--$edge\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
        field("model", "whisper-large-v3-turbo")
        field("temperature", "0")
        // Names it would otherwise mishear
        field("prompt", "Jarvis, Hinglish.")
        when (Brain.prefs(context).getString("lang", "")) {
            "hindi" -> field("language", "hi")
            "english" -> field("language", "en")
        }
        out.write(("--$edge\r\nContent-Disposition: form-data; name=\"file\"; filename=\"speech.wav\"\r\n" +
            "Content-Type: audio/wav\r\n\r\n").toByteArray())
        out.write(wav)
        out.write("\r\n--$edge--\r\n".toByteArray())
        return JSONObject(send(
            "https://api.groq.com/openai/v1/audio/transcriptions",
            "Authorization", "Bearer ${Vault.get(context, "groq")}",
            "multipart/form-data; boundary=$edge", out.toByteArray()
        )).optString("text").trim()
    }

    private fun send(address: String, header: String, value: String, type: String, body: ByteArray): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 90000
        connection.doOutput = true
        connection.setRequestProperty(header, value)
        connection.setRequestProperty("Content-Type", type)
        connection.outputStream.use { it.write(body) }
        val code = connection.responseCode
        check(code in 200..299) { "Speech service error $code" }
        return connection.inputStream.use { String(it.readBytes()) }
    }
}
