package com.jarvis.wakeword

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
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
    private var player: MediaPlayer? = null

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
    var lastVoice = ""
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

    private const val DEFAULT_VOICE = "JBFqnCBsd6RMkjVDRZzb"

    /** "auto", "fish", "eleven" or "phone". */
    fun voiceChoice(context: Context): String = Brain.prefs(context).getString("voice_choice", "auto") ?: "auto"

    /** The online voices to try, best first. The phone's own voice always comes after them. */
    private fun onlineVoices(context: Context): List<String> {
        val choice = voiceChoice(context)
        if (choice == "phone") return emptyList()
        val order = if (choice == "eleven") listOf("eleven", "fish") else listOf("fish", "eleven")
        return order.filter { Vault.has(context, it) }
    }

    /** There is always a voice, because the phone can speak without any key. */
    fun voiceReady(context: Context): Boolean = true

    private fun speech(context: Context, provider: String, text: String): ByteArray =
        if (provider == "fish") fishSpeech(context, text) else elevenSpeech(context, text)

    private fun elevenSpeech(context: Context, text: String): ByteArray {
        val voice = Vault.get(context, "eleven_voice").ifBlank { DEFAULT_VOICE }
        return request(
            "https://api.elevenlabs.io/v1/text-to-speech/$voice?output_format=mp3_44100_128",
            mapOf("xi-api-key" to Vault.get(context, "eleven")),
            JSONObject().put("text", text.take(800)).put("model_id", "eleven_flash_v2_5"),
            12000
        )
    }

    private fun fishSpeech(context: Context, text: String): ByteArray {
        val voice = Vault.get(context, "fish_voice")
        val body = JSONObject().put("text", text.take(3000)).put("format", "mp3")
        if (voice.isNotBlank()) body.put("reference_id", voice)
        return request(
            "https://api.fish.audio/v1/tts",
            // The old free model name is now billed, so it is swapped for the current free one
            mapOf("Authorization" to "Bearer ${Vault.get(context, "fish")}", "model" to Vault.get(context, "fish_model")
                .let { if (it.isBlank() || it == "s2.1-pro-free") "s3-pro-free" else it }),
            body,
            // Silence is worse than the phone's own voice, so do not wait long
            12000
        )
    }

    /** Short lines such as "Yes?" are kept, so they play at once the next time. */
    private fun audio(context: Context, provider: String, text: String): File {
        val short = text.length <= 40
        val voice = Vault.get(context, "${provider}_voice")
        val name = if (short) "voice-${("$provider|$voice|$text").hashCode()}.mp3" else "voice.mp3"
        val file = File(context.cacheDir, name)
        if (!short || file.length() == 0L) file.writeBytes(speech(context, provider, text))
        return file
    }

    /** Speaks with an online voice, or the phone's voice if none works. [failed] means nothing could speak. */
    fun speak(context: Context, text: String, done: () -> Unit, failed: () -> Unit) {
        stop()
        val mine = ++round
        speaking = true
        val app = context.applicationContext
        Thread {
            var file: File? = null
            var problem = ""
            for (provider in onlineVoices(app)) {
                runCatching { audio(app, provider, text) }
                    .onSuccess { file = it; lastVoice = if (provider == "fish") "Fish Audio" else "ElevenLabs" }
                    .onFailure { problem += (if (provider == "fish") "Fish: " else "ElevenLabs: ") + it.message.orEmpty().take(120) + "\n" }
                if (file != null) break
            }
            main.post {
                if (mine != round) return@post
                voiceError = problem
                val ready = file
                if (ready == null) phoneSpeak(app, text, mine, done, failed)
                else runCatching { play(app, ready, text, mine, done, failed) }
                    .onFailure { phoneSpeak(app, text, mine, done, failed) }
            }
        }.start()
    }

    private fun play(app: Context, file: File, text: String, mine: Int, done: () -> Unit, failed: () -> Unit) {
        val volume = Brain.speechVolume(app)
        player = MediaPlayer().apply {
            // The media volume buttons control this
            setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            setDataSource(file.path)
            setVolume(volume, volume)
            setOnCompletionListener { if (mine == round) { stop(); done() } }
            setOnErrorListener { _, _, _ -> if (mine == round) phoneSpeak(app, text, mine, done, failed); true }
            prepare()
            start()
        }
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
        runCatching { player?.release() }
        player = null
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
        val facts = "Media volume: $volume of $top" + (if (volume == 0) "  <- TURN IT UP" else "") +
            "\nSound goes to: " + (if (wireless.isEmpty()) "phone or wire" else "Bluetooth ($wireless)") +
            "\nFish key: " + (if (Vault.has(app, "fish")) "saved" else "not saved") +
            "\nElevenLabs key: " + (if (Vault.has(app, "eleven")) "saved" else "not saved")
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
        runCatching { player?.release() }
        player = null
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
            "voice" -> {
                val provider = onlineVoices(context).firstOrNull()
                speak(context, "Online, sir.", {}, {})
                if (provider == null) "Using the phone's voice."
                else "PASS: ${provider} sent ${audio(context, provider, "Online, sir.").length() / 1000} KB of audio."
            }
            "brain" -> "PASS: " + chat(context, "Reply briefly.", listOf("user" to "Say OK")).take(80)
            "groq" -> "PASS: " + groqChat(context, "Reply briefly.", listOf("user" to "Say OK")).take(80)
            "image" -> "PASS: received a ${image(context, "a blue circle").size / 1000} KB image."
            "market" -> quote(context, if (Vault.has(context, "finnhub")) "AAPL" else "RELIANCE.BSE")
            else -> send(context, "Test from JARVIS")
        }
    }.getOrElse { "FAIL: ${it.message?.take(200)}" }
}
