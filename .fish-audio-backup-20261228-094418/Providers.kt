package com.jarvis.wakeword

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.media.MediaPlayer
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** API keys, encrypted with a key held by Android Keystore. They never leave the phone except to their own service. */
object Vault {
    private const val ALIAS = "jarvis_vault"

    private fun store(context: Context) = context.getSharedPreferences("vault", Context.MODE_PRIVATE)

    private fun secret(): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    fun put(context: Context, name: String, value: String) {
        if (value.isBlank()) return store(context).edit().remove(name).apply()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secret()) }
        val sealed = cipher.iv + cipher.doFinal(value.trim().toByteArray())
        store(context).edit().putString(name, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    fun get(context: Context, name: String): String = runCatching {
        val sealed = Base64.decode(store(context).getString(name, null)!!, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, sealed, 0, 12))
        String(cipher.doFinal(sealed, 12, sealed.size - 12))
    }.getOrDefault("")

    fun has(context: Context, name: String) = store(context).contains(name)
}

/** The optional services. Each is used only when its key is saved. */
object Providers {

    private val main = Handler(Looper.getMainLooper())

    // PHASE4_ELEVENLABS: cloud audio playback state.
    private var onlinePlayer: MediaPlayer? = null
    private var onlineFile: File? = null


    @Volatile
    private var round = 0

    @Volatile
    var speaking = false
        private set

    @Volatile
    var voiceError = ""
        private set

    /** Which voice spoke last. */
    @Volatile
    var lastVoice = "Phone voice"
        private set

    private fun request(
        address: String, headers: Map<String, String>, body: JSONObject? = null,
        wait: Int = 90000
    ): ByteArray {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = minOf(wait, 20000)
        connection.readTimeout = wait
        headers.forEach { connection.setRequestProperty(it.key, it.value) }
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val code = connection.responseCode
        if (code !in 200..299) {
            val why = connection.errorStream?.use { String(it.readBytes()) }.orEmpty()
            throw Exception("error $code ${why.take(200)}")
        }
        return connection.inputStream.use { it.readBytes() }
    }

    private fun json(address: String, headers: Map<String, String>, body: JSONObject? = null) =
        JSONObject(String(request(address, headers, body)))

    // ---------- voice ----------

    /** Active voice is currently Android's built-in text-to-speech. */


    fun voiceReady(context: Context): Boolean = true

    /** Uses the phone's built-in speech engine. */
    // PHASE4_ELEVENLABS
    private fun elevenAudio(context: Context, text: String): ByteArray {
        val key = Vault.get(context, "eleven")
        check(key.isNotBlank()) { "ElevenLabs API key is missing." }

        val voice = Vault.get(context, "eleven_voice")
            .ifBlank { "JBFqnCBsd6RMkjVDRZzb" }
        val model = Vault.get(context, "eleven_model")
            .ifBlank { "eleven_flash_v2_5" }

        return request(
            "https://api.elevenlabs.io/v1/text-to-speech/$voice/stream?output_format=mp3_44100_128",
            mapOf(
                "xi-api-key" to key,
                "Accept" to "audio/mpeg"
            ),
            JSONObject()
                .put("text", text.take(3000))
                .put("model_id", model)
                .put("voice_settings", JSONObject()
                    .put("stability", 0.48)
                    .put("similarity_boost", 0.78))
        )
    }

    fun speak(context: Context, text: String, done: () -> Unit, failed: () -> Unit) {
        stop()
        val mine = ++round
        speaking = true

        if (Vault.get(context, "eleven").isBlank()) {
            phoneSpeak(context.applicationContext, text, mine, done, failed)
            return
        }

        Thread {
            val file = File(context.cacheDir, "jarvis-eleven-$mine.mp3")
            try {
                val audio = elevenAudio(context, text)
                check(audio.isNotEmpty()) { "ElevenLabs returned empty audio." }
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
                                lastVoice = "ElevenLabs"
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

                        mp.setOnErrorListener { failedPlayer, _, _ ->
                            runCatching { failedPlayer.release() }
                            onlinePlayer = null
                            onlineFile = null
                            file.delete()
                            if (mine == round) {
                                voiceError = "ElevenLabs playback failed; using phone voice."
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
                        voiceError = "ElevenLabs playback failed: ${e.message?.take(100)}"
                        phoneSpeak(context.applicationContext, text, mine, done, failed)
                    }
                }
            } catch (e: Exception) {
                file.delete()
                main.post {
                    if (mine == round) {
                        voiceError = "ElevenLabs unavailable: ${e.message?.take(100)}"
                        phoneSpeak(context.applicationContext, text, mine, done, failed)
                    }
                }
            }
        }.start()
    }

    private var phone: TextToSpeech? = null
    private var phoneReady = false
    private var waiting: (() -> Unit)? = null
    private var phoneEnd: Pair<String, () -> Unit>? = null

    private fun finishPhone(id: String?, ok: Boolean, failed: () -> Unit) {
        main.post {
            val end = phoneEnd ?: return@post
            if (end.first != id) return@post
            phoneEnd = null
            speaking = false
            if (ok) end.second() else failed()
        }
    }

    private fun phoneSpeak(app: Context, text: String, mine: Int, done: () -> Unit, failed: () -> Unit) {
        var plain = false
        var say: () -> Unit = {}
        say = say@{
            val engine = phone
            if (mine != round || engine == null) return@say
            if (plain) engine.language = java.util.Locale.getDefault() else Voices.apply(app, engine)
            lastVoice = "Phone voice"
            val id = "speech-$mine"
            phoneEnd = id to done
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) = finishPhone(utteranceId, true, failed)
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    // Try once more with the phone's own default voice
                    if (!plain) {
                        plain = true
                        main.post { say() }
                    } else finishPhone(utteranceId, false) {
                        voiceError += "The phone's voice engine could not speak."
                        failed()
                    }
                }
            })
            if (engine.speak(text.take(3000), TextToSpeech.QUEUE_FLUSH, Brain.speechParams(app), id) != TextToSpeech.SUCCESS) {
                speaking = false
                failed()
            }
        }
        if (phoneReady) return say()
        // The phone's voice engine takes a moment to start the first time
        waiting = say
        if (phone == null) phone = TextToSpeech(app) { status ->
            main.post {
                if (status == TextToSpeech.SUCCESS) {
                    phoneReady = true
                    waiting?.invoke()
                } else {
                    phone = null
                    speaking = false
                    voiceError = "The phone has no voice engine."
                    failed()
                }
                waiting = null
            }
        }
    }

    /** Plays a test line and says what happened at each step. */
    fun diagnose(context: Context, report: (String) -> Unit) {
        val app = context.applicationContext
        val audio = app.getSystemService(android.media.AudioManager::class.java)
        val volume = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        val top = audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
        val wireless = audio.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            .joinToString { it.productName.toString() }
        val facts = "Media volume: $volume of $top" +
            (if (volume == 0) "  <- TURN IT UP" else "") +
            "\\nSound goes to: " +
            (if (wireless.isEmpty()) "phone or wire" else "Bluetooth ($wireless)")
        report("$facts\n\nPlaying a test line…")
        fun end(result: String) = report("$facts\n\n$result" +
            (if (voiceError.isBlank()) "" else "\n\nProblems:\n$voiceError"))
        speak(app, "Voice test. If you can hear this, Jarvis can speak.",
            { end("$lastVoice finished playing. If you heard nothing, check the volume and Bluetooth.") },
            { end("No voice could play.") })
    }

    fun stop() {
        round++
        speaking = false
        waiting = null
        phoneEnd = null
        runCatching { phone?.stop() }
        runCatching { onlinePlayer?.stop() }
        runCatching { onlinePlayer?.release() }
        onlinePlayer = null
        runCatching { onlineFile?.delete() }
        onlineFile = null
    }

    // ---------- coding and thinking ----------

    fun brainReady(context: Context) = Vault.has(context, "openrouter")
    fun groqReady(context: Context) = Vault.has(context, "groq")

    /** OpenAI-compatible chat request used by Groq and OpenRouter. */
    private fun compatibleChat(
        context: Context,
        endpoint: String,
        keyName: String,
        modelName: String,
        defaultModel: String,
        system: String,
        turns: List<Pair<String, String>>
    ): String {
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        turns.forEach {
            messages.put(JSONObject()
                .put("role", if (it.first == "model") "assistant" else "user")
                .put("content", it.second))
        }
        val model = Vault.get(context, modelName).ifBlank { defaultModel }
        val reply = json(
            endpoint,
            mapOf("Authorization" to "Bearer ${Vault.get(context, keyName)}"),
            JSONObject().put("model", model).put("messages", messages)
        )
        val answer = reply.getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").optString("content").trim()
        check(answer.isNotEmpty() && answer != "null") { "the model sent an empty reply" }
        return answer
    }

    fun groqChat(context: Context, system: String, turns: List<Pair<String, String>>): String =
        compatibleChat(
            context,
            "https://api.groq.com/openai/v1/chat/completions",
            "groq", "groq_model", "openai/gpt-oss-20b",
            system, turns
        )

    /** [turns] are (role, text) pairs, where role is "user" or "model". */
    fun chat(context: Context, system: String, turns: List<Pair<String, String>>): String =
        compatibleChat(
            context,
            "https://openrouter.ai/api/v1/chat/completions",
            "openrouter", "openrouter_model", "openrouter/free",
            system, turns
        )

    // ---------- images ----------

    fun imageReady(context: Context) = Vault.has(context, "cf_token") && Vault.has(context, "cf_account")

    fun image(context: Context, subject: String): ByteArray {
        val reply = json(
            "https://api.cloudflare.com/client/v4/accounts/${Vault.get(context, "cf_account")}" +
                "/ai/run/@cf/black-forest-labs/flux-1-schnell",
            mapOf("Authorization" to "Bearer ${Vault.get(context, "cf_token")}"),
            JSONObject().put("prompt", subject.take(2000))
        )
        return Base64.decode(reply.getJSONObject("result").getString("image"), Base64.DEFAULT)
    }

    // ---------- share prices ----------

    fun quote(context: Context, wanted: String): String = runCatching {
        val symbol = wanted.uppercase().filter { it.isLetterOrDigit() || it == '.' || it == '-' }
        val finnhub = Vault.get(context, "finnhub")
        val alpha = Vault.get(context, "alpha")
        when {
            '.' !in symbol && finnhub.isNotEmpty() -> {
                val q = json("https://finnhub.io/api/v1/quote?symbol=$symbol", mapOf("X-Finnhub-Token" to finnhub))
                if (q.optDouble("c", 0.0) == 0.0) "No price found for $symbol."
                else "$symbol: ${q.optDouble("c")} USD (${"%+.2f".format(q.optDouble("dp", 0.0))}% today). Source: Finnhub."
            }
            alpha.isNotEmpty() -> {
                val q = json(
                    "https://www.alphavantage.co/query?function=GLOBAL_QUOTE&symbol=${URLEncoder.encode(symbol, "UTF-8")}" +
                        "&apikey=${URLEncoder.encode(alpha, "UTF-8")}", emptyMap()
                ).optJSONObject("Global Quote")
                if (q == null || q.optString("05. price").isEmpty()) "No price for $symbol. The symbol may be wrong or the daily free limit is used up."
                else "$symbol: ${q.optString("05. price")} (${q.optString("10. change percent")}), " +
                    "last trading day ${q.optString("07. latest trading day")}. Source: Alpha Vantage."
            }
            else -> "Add a Finnhub or Alpha Vantage key first. Say: api keys."
        }
    }.getOrElse { "The price request failed: ${it.message?.take(80)?.replace(Regex("apikey=\\S+"), "")}" }

    // ---------- automation ----------

    fun hookReady(context: Context) = Vault.has(context, "webhook")

    fun send(context: Context, text: String): String = runCatching {
        val address = Vault.get(context, "webhook")
        check(address.startsWith("https://")) { "the webhook must start with https://" }
        request(address, emptyMap(), JSONObject().put("source", "jarvis").put("text", text))
        "Sent to your automation."
    }.getOrElse { "Not sent: ${it.message?.take(120)}" }

    // ---------- tests ----------

    /** A real request to the service, so PASS means the key works. */
    fun test(context: Context, which: String): String = runCatching {
        when (which) {
            "whisper" -> if (Vault.get(context, "openai").isNotBlank()) {
                "KEY SAVED: Whisper will be tested during your next voice session."
            } else {
                "OpenAI API key is missing."
            }
            "voice" -> if (Vault.get(context, "eleven").isNotBlank()) {
                val audio = elevenAudio(context, "JARVIS voice test.")
                check(audio.isNotEmpty()) { "Empty audio response." }
                "PASS: ElevenLabs returned ${audio.size / 1000} KB of audio."
            } else {
                "Phone TTS is active. Add an ElevenLabs key to enable cloud voice."
            }
            "brain" -> "PASS: " + chat(context, "Reply briefly.", listOf("user" to "Say OK")).take(80)
            "groq" -> "PASS: " + groqChat(context, "Reply briefly.", listOf("user" to "Say OK")).take(80)
            "image" -> "PASS: received a ${image(context, "a blue circle").size / 1000} KB image."
            "market" -> quote(context, if (Vault.has(context, "finnhub")) "AAPL" else "RELIANCE.BSE")
            else -> send(context, "Test from JARVIS")
        }
    }.getOrElse { "FAIL: ${it.message?.take(200)}" }
}
