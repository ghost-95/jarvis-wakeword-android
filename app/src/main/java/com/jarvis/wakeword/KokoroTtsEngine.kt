package com.jarvis.wakeword

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import android.util.Log
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * TTS engine wrapper for JARVIS / FRIDAY with chunked playback.
 * Uses Android TextToSpeech by default so builds stay green until the
 * sherpa-onnx AAR/JNI symbols are linked in your Gradle build.
 */
class KokoroTtsEngine(private val context: Context) {

    companion object {
        private const val TAG = "KokoroTtsEngine"

        val VOICE_MAP = mapOf(
            "JARVIS"  to 26,
            "FRIDAY"  to 22,
            "XAVIER"  to 27,
            "ROCKET"  to 12,
            "ULTRON"  to 28,
            "FURY"    to 11,
            "VISION"  to 23,
            "STRANGE" to 26
        )
    }

    private var systemTts: TextToSpeech? = null
    private var isReady: Boolean = false
    private var currentTrack: AudioTrack? = null

    fun init(onReady: ((Boolean) -> Unit)? = null): Boolean {
        val modelDir = File(context.getExternalFilesDir(null), "models/kokoro-multi-lang-v1_1")
        val hasModelFiles = File(modelDir, "model.onnx").exists() &&
            File(modelDir, "voices.bin").exists() &&
            File(modelDir, "tokens.txt").exists()

        if (!hasModelFiles) {
            Log.w(TAG, "Kokoro model files not found at ${modelDir.absolutePath}; using fallback TTS.")
        }

        systemTts = TextToSpeech(context.applicationContext) { status ->
            isReady = (status == TextToSpeech.SUCCESS)
            if (isReady) {
                systemTts?.language = Locale.UK
            }
            Log.i(TAG, "Fallback TTS ready=$isReady")
            onReady?.invoke(isReady)
        }
        return true
    }

    fun speak(text: String, agent: String = "JARVIS", speed: Float = 1.0f) {
        if (!isReady) {
            Log.w(TAG, "TTS not ready yet.")
            return
        }
        val sid = VOICE_MAP[agent.uppercase()] ?: VOICE_MAP["JARVIS"]!!
        Log.d(TAG, "Speaking as $agent (sid=$sid)")

        val chunks = splitIntoChunks(text, maxChars = 240)
        systemTts?.setSpeechRate(speed.coerceIn(0.5f, 2.0f))

        chunks.forEachIndexed { index, chunk ->
            if (chunk.isBlank()) return@forEachIndexed
            val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            systemTts?.speak(chunk, queueMode, null, UUID.randomUUID().toString())
        }
    }

    fun stop() {
        systemTts?.stop()
        try {
            currentTrack?.pause()
            currentTrack?.flush()
            currentTrack?.release()
        } catch (_: Exception) {
        } finally {
            currentTrack = null
        }
    }

    fun release() {
        stop()
        systemTts?.shutdown()
        systemTts = null
        isReady = false
    }

    @Suppress("unused")
    private fun playPcm(samples: FloatArray, sampleRate: Int) {
        val pcm16 = ShortArray(samples.size) { i ->
            (samples[i].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
        }
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferSize = if (minBuf > 0) minBuf.coerceAtLeast(pcm16.size * 2) else pcm16.size * 2

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        currentTrack = track
        track.play()
        track.write(pcm16, 0, pcm16.size)
        track.stop()
        track.release()
        currentTrack = null
    }

    private fun splitIntoChunks(text: String, maxChars: Int): List<String> {
        val sentences = text.replace("\n", " ").split(Regex("(?<=[.!?])\\s+"))
        val out = mutableListOf<String>()
        val buf = StringBuilder()

        for (s in sentences) {
            if (buf.length + s.length + 1 > maxChars && buf.isNotEmpty()) {
                out.add(buf.toString().trim())
                buf.clear()
            }
            buf.append(s).append(" ")
        }
        if (buf.isNotBlank()) out.add(buf.toString().trim())
        return out
    }
}
