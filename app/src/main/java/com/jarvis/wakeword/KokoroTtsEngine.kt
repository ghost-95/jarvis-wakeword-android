package com.jarvis.wakeword

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import java.io.File

/**
 * Offline neural TTS wrapper powered by Sherpa-ONNX Kokoro-82M (multi-lang v1.1).
 * Works completely offline with zero API credits.
 *
 * Speaker IDs (sid) can be tuned per agent in VOICE_MAP.
 */
class KokoroTtsEngine(private val context: Context) {

    companion object {
        private const val TAG = "KokoroTtsEngine"

        // Default specialist voice mapping (speaker IDs in kokoro-multi-lang-v1_1)
        val VOICE_MAP = mapOf(
            "JARVIS"  to 26, // British male (calm command tone)
            "FRIDAY"  to 22, // British female (warm assistant tone)
            "XAVIER"  to 27, // Male analyst
            "ROCKET"  to 12, // Crisp male
            "ULTRON"  to 28, // Deep male
            "FURY"    to 11, // Authoritative male
            "VISION"  to 23, // Clear female/neutral
            "STRANGE" to 26  // British male
        )
    }

    private var tts: OfflineTts? = null
    private var currentTrack: AudioTrack? = null

    /**
     * Initialize Kokoro-82M from the extracted folder inside app external files dir:
     * /Android/data/com.jarvis.wakeword/files/models/kokoro-multi-lang-v1_1/
     */
    fun init(): Boolean {
        val modelDir = File(context.getExternalFilesDir(null), "models/kokoro-multi-lang-v1_1")
        val modelFile = File(modelDir, "model.onnx")
        val voicesFile = File(modelDir, "voices.bin")
        val tokensFile = File(modelDir, "tokens.txt")
        val dataDir = File(modelDir, "espeak-ng-data")
        val lexicons = listOf("lexicon-us-en.txt", "lexicon-gb-en.txt")
            .map { File(modelDir, it) }
            .filter { it.exists() }
            .joinToString(",") { it.absolutePath }

        if (!modelFile.exists() || !voicesFile.exists() || !tokensFile.exists()) {
            Log.e(TAG, "Kokoro model files missing in: ${modelDir.absolutePath}")
            return false
        }

        val kokoroConfig = OfflineTtsKokoroModelConfig(
            model = modelFile.absolutePath,
            voices = voicesFile.absolutePath,
            tokens = tokensFile.absolutePath,
            dataDir = if (dataDir.exists()) dataDir.absolutePath else "",
            lexicon = lexicons
        )

        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                kokoro = kokoroConfig,
                numThreads = 2,
                debug = false
            )
        )

        tts = OfflineTts(assetManager = null, config = config)
        Log.i(TAG, "Kokoro-82M initialized successfully.")
        return true
    }

    /**
     * Speak text chunk-by-chunk so long answers never truncate after 8–10 lines.
     */
    fun speak(text: String, agent: String = "JARVIS", speed: Float = 1.0f) {
        val engine = tts ?: run {
            Log.w(TAG, "TTS not initialized.")
            return
        }
        val sid = VOICE_MAP[agent.uppercase()] ?: VOICE_MAP["JARVIS"]!!
        val chunks = splitIntoChunks(text, maxChars = 240)

        for (chunk in chunks) {
            if (c#!/data/data/com.termux/files/usr/bin/bash
set -e

# 1. Locate your jarvis-wakeword-android repo
REPO_DIR="${HOME}/jarvis-wakeword-android"
if [ ! -d "$REPO_DIR/.git" ]; then
  echo "Repo not found at $REPO_DIR — set REPO_DIR manually."
  exit 1
fi
cd "$REPO_DIR"

# 2. Ensure required tools
pkg install -y curl tar git >/dev/null 2>&1 || true

# 3. Create model folder and keep large binaries out of Git
mkdir -p models/kokoro
grep -qxF "models/kokoro/" .gitignore 2>/dev/null || echo "models/kokoro/" >> .gitignore

# 4. Download & extract Sherpa-ONNX Kokoro-82M Multi-Lang v1.1 (103 voices)
MODEL_ARCHIVE="kokoro-multi-lang-v1_1.tar.bz2"
MODEL_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/${MODEL_ARCHIVE}"

if [ ! -f "models/kokoro/kokoro-multi-lang-v1_1/model.onnx" ]; then
  echo "Downloading Kokoro-82M (Sherpa-ONNX v1.1)..."
  curl -L --progress-bar -o "models/kokoro/${MODEL_ARCHIVE}" "$MODEL_URL"
  echo "Extracting..."
  tar -xjf "models/kokoro/${MODEL_ARCHIVE}" -C models/kokoro/
  rm -f "models/kokoro/${MODEL_ARCHIVE}"
  echo "Model ready at: $REPO_DIR/models/kokoro/kokoro-multi-lang-v1_1"
else
  echo "Kokoro-82M model already exists. Skipping download."
fi

# 5. Create Kotlin TTS engine wrapper for jarvis-wakeword-android
PKG_DIR="app/src/main/java/com/jarvis/wakeword"
mkdir -p "$PKG_DIR"

cat << 'EOF' > "${PKG_DIR}/KokoroTtsEngine.kt"
package com.jarvis.wakeword

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import java.io.File

/**
 * Offline neural TTS wrapper powered by Sherpa-ONNX Kokoro-82M (multi-lang v1.1).
 * Works completely offline with zero API credits.
 *
 * Speaker IDs (sid) can be tuned per agent in VOICE_MAP.
 */
class KokoroTtsEngine(private val context: Context) {

    companion object {
        private const val TAG = "KokoroTtsEngine"

        // Default specialist voice mapping (speaker IDs in kokoro-multi-lang-v1_1)
        val VOICE_MAP = mapOf(
            "JARVIS"  to 26, // British male (calm command tone)
            "FRIDAY"  to 22, // British female (warm assistant tone)
            "XAVIER"  to 27, // Male analyst
            "ROCKET"  to 12, // Crisp male
            "ULTRON"  to 28, // Deep male
            "FURY"    to 11, // Authoritative male
            "VISION"  to 23, // Clear female/neutral
            "STRANGE" to 26  // British male
        )
    }

    private var tts: OfflineTts? = null
    private var currentTrack: AudioTrack? = null

    /**
     * Initialize Kokoro-82M from the extracted folder inside app external files dir:
     * /Android/data/com.jarvis.wakeword/files/models/kokoro-multi-lang-v1_1/
     */
    fun init(): Boolean {
        val modelDir = File(context.getExternalFilesDir(null), "models/kokoro-multi-lang-v1_1")
        val modelFile = File(modelDir, "model.onnx")
        val voicesFile = File(modelDir, "voices.bin")
        val tokensFile = File(modelDir, "tokens.txt")
        val dataDir = File(modelDir, "espeak-ng-data")
        val lexicons = listOf("lexicon-us-en.txt", "lexicon-gb-en.txt")
            .map { File(modelDir, it) }
            .filter { it.exists() }
            .joinToString(",") { it.absolutePath }

        if (!modelFile.exists() || !voicesFile.exists() || !tokensFile.exists()) {
            Log.e(TAG, "Kokoro model files missing in: ${modelDir.absolutePath}")
            return false
        }

        val kokoroConfig = OfflineTtsKokoroModelConfig(
            model = modelFile.absolutePath,
            voices = voicesFile.absolutePath,
            tokens = tokensFile.absolutePath,
            dataDir = if (dataDir.exists()) dataDir.absolutePath else "",
            lexicon = lexicons
        )

        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                kokoro = kokoroConfig,
                numThreads = 2,
                debug = false
            )
        )

        tts = OfflineTts(assetManager = null, config = config)
        Log.i(TAG, "Kokoro-82M initialized successfully.")
        return true
    }

    /**
     * Speak text chunk-by-chunk so long answers never truncate after 8–10 lines.
     */
    fun speak(text: String, agent: String = "JARVIS", speed: Float = 1.0f) {
        val engine = tts ?: run {
            Log.w(TAG, "TTS not initialized.")
            return
        }
        val sid = VOICE_MAP[agent.uppercase()] ?: VOICE_MAP["JARVIS"]!!
        val chunks = splitIntoChunks(text, maxChars = 240)

        for (chunk in chunks) {
            if (chunk.isBlank()) continue
            val audio = engine.generate(text = chunk, sid = sid, speed = speed)
            playPcm(audio.samples, audio.sampleRate)
        }
    }

    fun stop() {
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
        tts?.release()
        tts = null
    }

    private fun playPcm(samples: FloatArray, sampleRate: Int) {
        val pcm16 = ShortArray(samples.size) { i ->
            (samples[i].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
        }
        val bufferSize = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(pcm16.size * 2)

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
