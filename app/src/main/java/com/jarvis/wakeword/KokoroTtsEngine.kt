package com.jarvis.wakeword

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal object KokoroTtsPolicy {
    fun supportsEnglish(text: String, language: String): Boolean {
        if (language.trim().lowercase(Locale.ROOT) !in setOf("", "english")) return false
        return text.any(Char::isLetter) &&
            text.none { it.isLetter() && it.code !in 0x41..0x5A && it.code !in 0x61..0x7A }
    }

    fun prefersPhoneVoice(text: String, language: String): Boolean =
        language.trim().lowercase(Locale.ROOT) in setOf("hindi", "hinglish") ||
            text.any { it in '\u0900'..'\u097F' }
}

internal object KokoroModelInstaller {
    private const val MODEL_FOLDER = "kokoro-int8-multi-lang-v1_1"
    private const val ARCHIVE_BYTES = 147_082_503L
    private const val ARCHIVE_SHA256 = "6ea79a9e7384721688b715d0fd4075a057559ca98e82b17760ead993918c777c"
    private const val ARCHIVE_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/" +
            "kokoro-int8-multi-lang-v1_1.tar.bz2"
    private const val MIN_FREE_BYTES = 350L * 1024L * 1024L
    private const val TAG = "KokoroModel"
    private val requiredFiles = setOf(
        "model.int8.onnx",
        "voices.bin",
        "tokens.txt",
        "lexicon-gb-en.txt",
        "LICENSE"
    )
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "KokoroModelDownload") }
    private val cancelled = AtomicBoolean(false)
    private val lock = Any()

    @Volatile
    var downloading = false
        private set

    @Volatile
    var progress = 0
        private set

    @Volatile
    private var connection: HttpURLConnection? = null

    fun modelDirectory(context: Context) =
        File(File(context.filesDir, "models"), MODEL_FOLDER)

    fun isInstalled(context: Context): Boolean {
        val directory = modelDirectory(context)
        return File(directory, "model.int8.onnx").length() > 50_000_000L &&
            File(directory, "voices.bin").length() > 10_000_000L &&
            File(directory, "tokens.txt").length() > 0L &&
            File(directory, "lexicon-gb-en.txt").length() > 0L &&
            File(directory, "LICENSE").length() > 0L
    }

    fun status(context: Context): String = when {
        downloading -> "Downloading: $progress%"
        isInstalled(context) -> "Ready • English"
        else -> "Not downloaded • about 147 MB"
    }

    fun download(
        context: Context,
        onProgress: (Int) -> Unit,
        onComplete: (String?) -> Unit
    ) {
        val app = context.applicationContext
        synchronized(lock) {
            if (downloading) {
                main.post { onProgress(progress) }
                return
            }
            if (isInstalled(app)) {
                main.post { onComplete(null) }
                return
            }
            downloading = true
            progress = 0
            cancelled.set(false)
        }

        executor.execute {
            val archive = File(app.filesDir, "models/.kokoro-download.part")
            val staging = File(app.filesDir, "models/.kokoro-stage")
            var failure: String? = null
            try {
                if (StatFs(app.filesDir.path).availableBytes < MIN_FREE_BYTES) {
                    throw IOException("Free at least 350 MB of phone storage, then try again.")
                }
                archive.parentFile?.mkdirs()
                staging.deleteRecursively()
                downloadArchive(archive, onProgress)
                if (cancelled.get()) throw IOException("Download cancelled")
                extractModel(archive, staging)
                if (!requiredFiles.all { File(staging, it).length() > 0L }) {
                    throw IOException("The downloaded voice model is missing required files.")
                }

                val installed = modelDirectory(app)
                installed.deleteRecursively()
                if (!staging.renameTo(installed)) {
                    throw IOException("Could not install the voice model in app storage.")
                }
                Brain.prefs(app).edit().putBoolean("kokoro_voice_enabled", true).apply()
                progress = 100
            } catch (e: Exception) {
                failure = if (cancelled.get()) "Download cancelled" else
                    (e.message ?: "Kokoro voice setup failed.")
                Log.e(TAG, "Model installation failed", e)
                staging.deleteRecursively()
            } finally {
                archive.delete()
                connection?.disconnect()
                connection = null
                downloading = false
                val result = failure
                main.post { onComplete(result) }
            }
        }
    }

    fun cancelDownload() {
        cancelled.set(true)
        connection?.disconnect()
    }

    private fun downloadArchive(file: File, onProgress: (Int) -> Unit) {
        val conn = (URL(ARCHIVE_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "JARVIS Android")
        }
        connection = conn
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Model download returned HTTP ${conn.responseCode}.")
            }
            if (conn.contentLengthLong > 0L && conn.contentLengthLong != ARCHIVE_BYTES) {
                throw IOException("The model download size did not match the official file.")
            }

            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var previousProgress = -1
            conn.inputStream.use { input ->
                FileOutputStream(file).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelled.get()) throw IOException("Download cancelled")
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        downloaded += count
                        val currentProgress = ((downloaded * 100L) / ARCHIVE_BYTES)
                            .toInt().coerceIn(0, 99)
                        if (currentProgress != previousProgress) {
                            previousProgress = currentProgress
                            progress = currentProgress
                            main.post { onProgress(currentProgress) }
                        }
                    }
                }
            }
            if (downloaded != ARCHIVE_BYTES) {
                throw IOException("The model download was incomplete.")
            }
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (actualHash != ARCHIVE_SHA256) {
                throw IOException("The model download failed its integrity check.")
            }
        } finally {
            conn.disconnect()
            connection = null
        }
    }

    private fun extractModel(archive: File, destination: File) {
        destination.mkdirs()
        val prefix = "$MODEL_FOLDER/"
        val found = mutableSetOf<String>()
        TarArchiveInputStream(
            BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive)))
        ).use { tar ->
            while (true) {
                if (cancelled.get()) throw IOException("Download cancelled")
                val entry = tar.nextTarEntry ?: break
                val name = entry.name
                if (!entry.isFile || name.startsWith('/') ||
                    name.contains('\\') || name.split('/').contains("..") ||
                    !name.startsWith(prefix)
                ) continue

                val relativeName = name.removePrefix(prefix)
                if (relativeName.contains('/') || relativeName !in requiredFiles) continue
                val target = File(destination, relativeName)
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var remaining = entry.size
                    while (remaining > 0L) {
                        if (cancelled.get()) throw IOException("Download cancelled")
                        val count = tar.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (count < 0) throw EOFException("Model archive ended unexpectedly.")
                        output.write(buffer, 0, count)
                        remaining -= count
                    }
                }
                found += relativeName
            }
        }
        if (found != requiredFiles) {
            throw IOException("The official model archive did not contain all required files.")
        }
    }
}

internal class KokoroTtsEngine(context: Context) {
    private companion object {
        val END_OF_AUDIO = FloatArray(0)
    }

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "JarvisKokoroTts") }
    private val generation = AtomicLong()
    private val trackLock = Any()
    @Volatile private var offlineTts: OfflineTts? = null
    @Volatile private var currentTrack: AudioTrack? = null
    @Volatile private var released = false

    @Volatile
    var speaking = false
        private set

    fun speak(text: String, onDone: () -> Unit, onError: (Exception) -> Unit) {
        if (released) {
            main.post { onError(IllegalStateException("Kokoro voice is shutting down.")) }
            return
        }
        val request = generation.incrementAndGet()
        speaking = true
        executor.execute {
            var track: AudioTrack? = null
            var playbackThread: Thread? = null
            val playbackReady = CountDownLatch(1)
            try {
                val engine = offlineTts ?: createOfflineTts().also { offlineTts = it }
                if (request != generation.get()) return@execute
                val sampleRate = engine.sampleRate()
                val audioTrack = createTrack(sampleRate)
                track = audioTrack
                synchronized(trackLock) { currentTrack = audioTrack }
                audioTrack.play()

                val audioQueue = ArrayBlockingQueue<FloatArray>(3)
                val playbackFailure = AtomicReference<Exception?>()
                val playedSamples = AtomicLong()
                val player = Thread({
                    try {
                        playbackReady.await()
                        while (request == generation.get()) {
                            val samples = audioQueue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                            if (samples === END_OF_AUDIO) break
                            var offset = 0
                            while (offset < samples.size) {
                                if (request != generation.get()) return@Thread
                                val written = audioTrack.write(
                                    samples,
                                    offset,
                                    samples.size - offset,
                                    AudioTrack.WRITE_BLOCKING
                                )
                                if (written <= 0) {
                                    throw IOException("Audio playback stopped unexpectedly.")
                                }
                                offset += written
                                playedSamples.addAndGet(written.toLong())
                            }
                        }
                    } catch (e: Exception) {
                        if (request == generation.get()) playbackFailure.compareAndSet(null, e)
                    }
                }, "JarvisKokoroPlayback")
                playbackThread = player
                player.start()

                for (chunk in splitIntoChunks(text, 1_000)) {
                    if (request != generation.get()) return@execute
                    val audio = engine.generateWithCallback(chunk, 0, 1.0f) { samples ->
                        if (request != generation.get()) return@generateWithCallback 0
                        if (playbackFailure.get() != null) return@generateWithCallback 0
                        try {
                            while (request == generation.get()) {
                                if (playbackFailure.get() != null) return@generateWithCallback 0
                                if (audioQueue.offer(samples, 100, TimeUnit.MILLISECONDS)) {
                                    if (audioQueue.size >= 2) playbackReady.countDown()
                                    return@generateWithCallback 1
                                }
                            }
                            0
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            0
                        }
                    }
                    playbackFailure.get()?.let { throw it }
                    if (audio.samples.isEmpty()) throw IOException("Kokoro generated no audio.")
                }

                if (request != generation.get()) return@execute
                playbackReady.countDown()
                playbackFailure.get()?.let { throw it }
                while (request == generation.get() &&
                    !audioQueue.offer(END_OF_AUDIO, 100, TimeUnit.MILLISECONDS)
                ) {
                    playbackFailure.get()?.let { throw it }
                }
                player.join()
                playbackFailure.get()?.let { throw it }
                val renderedSamples = playedSamples.get()
                if (renderedSamples <= 0L) throw IOException("Kokoro generated no audio.")
                val timeout = SystemClock.elapsedRealtime() +
                    maxOf(5_000L, renderedSamples * 1_000L / sampleRate + 2_000L)
                while (request == generation.get() &&
                    audioTrack.playbackHeadPosition.toLong() < renderedSamples &&
                    SystemClock.elapsedRealtime() < timeout
                ) {
                    Thread.sleep(20)
                }
                if (request != generation.get()) return@execute
                if (audioTrack.playbackHeadPosition.toLong() < renderedSamples) {
                    throw IOException("Kokoro playback did not finish.")
                }
                main.post { if (request == generation.get()) onDone() }
            } catch (e: Exception) {
                if (request == generation.get()) {
                    main.post { if (request == generation.get()) onError(e) }
                }
            } finally {
                playbackReady.countDown()
                playbackThread?.let { player ->
                    if (player.isAlive) {
                        track?.let(::releaseTrack)
                        player.interrupt()
                        try {
                            player.join(1_000)
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                        }
                    }
                }
                track?.let(::releaseTrack)
                if (request == generation.get()) speaking = false
            }
        }
    }

    fun stop() {
        generation.incrementAndGet()
        speaking = false
        val track = synchronized(trackLock) {
            currentTrack.also { currentTrack = null }
        }
        track?.let(::releaseTrack)
    }

    fun release() {
        if (released) return
        released = true
        stop()
        executor.execute {
            offlineTts?.release()
            offlineTts = null
        }
        executor.shutdown()
    }

    private fun createOfflineTts(): OfflineTts {
        val directory = KokoroModelInstaller.modelDirectory(app)
        val kokoro = OfflineTtsKokoroModelConfig(
            model = File(directory, "model.int8.onnx").absolutePath,
            voices = File(directory, "voices.bin").absolutePath,
            tokens = File(directory, "tokens.txt").absolutePath,
            lexicon = File(directory, "lexicon-gb-en.txt").absolutePath,
            lang = "en"
        )
        return OfflineTts(
            config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    kokoro = kokoro,
                    numThreads = 4,
                    provider = "cpu"
                ),
                maxNumSentences = 1,
                silenceScale = 0.15f
            )
        )
    }

    private fun createTrack(sampleRate: Int): AudioTrack {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT
        )
        if (minBuffer <= 0) throw IOException("The phone cannot create Kokoro audio output.")
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuffer * 4, 128 * 1024))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .apply { setVolume(Brain.speechVolume(app)) }
    }

    private fun releaseTrack(track: AudioTrack) {
        synchronized(trackLock) {
            if (currentTrack === track) currentTrack = null
        }
        runCatching { track.pause() }
        runCatching { track.flush() }
        runCatching { track.release() }
    }

    private fun splitIntoChunks(text: String, limit: Int): List<String> {
        val output = mutableListOf<String>()
        var current = StringBuilder()
        val sentences = text.replace('\n', ' ').split(Regex("(?<=[.!?])\\s+"))
        for (sentence in sentences) {
            val words = sentence.split(Regex("\\s+")).filter { it.isNotBlank() }
            for (word in words) {
                if (word.length > limit) {
                    if (current.isNotEmpty()) {
                        output += current.toString().trim()
                        current = StringBuilder()
                    }
                    output += word.chunked(limit)
                    continue
                }
                if (current.isNotEmpty() && current.length + word.length + 1 > limit) {
                    output += current.toString().trim()
                    current = StringBuilder()
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(word)
            }
            if (current.isNotEmpty()) {
                output += current.toString().trim()
                current = StringBuilder()
            }
        }
        if (current.isNotEmpty()) output += current.toString().trim()
        return output
    }
}
