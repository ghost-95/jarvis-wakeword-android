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

    fun put(context: Context, name: String, value: String): Boolean {
        if (value.isBlank()) return store(context).edit().remove(name).commit()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secret()) }
        val sealed = cipher.iv + cipher.doFinal(value.trim().toByteArray())
        return store(context).edit().putString(name, Base64.encodeToString(sealed, Base64.NO_WRAP)).commit()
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

    // ---------- Fish Audio primary voice ----------

    fun voiceReady(context: Context): Boolean =
        Vault.get(context, "fish").isNotBlank() && !Offline.active(context) && !Offline.hybrid(context)

    private fun fishAudio(context: Context, text: String): ByteArray {
        check(!Offline.active(context) && !Offline.hybrid(context)) { "Cloud voice is off in this mode." }
        val key = Vault.get(context, "fish")
        check(key.isNotBlank()) { "Fish Audio API key is missing." }

        val model = Vault.get(context, "fish_model").ifBlank { "s2.1-pro-free" }
        val voice = Brain.prefs(context).getString("fish_voice_${Crew.shown(Brain.agent.name)}", "").orEmpty()
            .ifBlank { Vault.get(context, "fish_voice") }.trim()

        val body = JSONObject()
            .put("text", text.take(3000))
            .put("format", "mp3")

        if (voice.isNotBlank()) body.put("reference_id", voice)

        return request(
            "https://api.fish.audio/v1/tts",
            mapOf(
                "Authorization" to "Bearer $key",
                "Accept" to "audio/mpeg",
                "model" to model
            ),
            body,
            10000
        )
    }

    /** Fish is skipped for a while after it fails, so a bad key does not slow every answer. */
    @Volatile
    private var fishBlockedUntil = 0L

    private fun chunks(text: String): List<String> {
        val parts = mutableListOf<String>()
        var part = ""
        for (sentence in text.take(20000).split(Regex("(?<=[.!?\u0964])\\s+|\\n+"))) {
            if (sentence.isBlank()) continue
            // The first part is one sentence, so speech starts quickly
            val limit = if (parts.isEmpty()) 0 else 400
            if (part.isNotEmpty() && part.length + sentence.length > limit) {
                parts.add(part)
                part = sentence
            } else part = if (part.isEmpty()) sentence else "$part $sentence"
        }
        if (part.isNotEmpty()) parts.add(part)
        return parts
    }

    fun speak(context: Context, text: String, done: () -> Unit, failed: () -> Unit) {
        stop()
        val mine = ++round
        speaking = true
        val app = context.applicationContext
        val parts = chunks(text)

        if (Vault.get(app, "fish").isBlank() || parts.isEmpty() || System.currentTimeMillis() < fishBlockedUntil) {
            phoneSpeak(app, text, mine, done, failed)
            return
        }

        // Each part is fetched while the one before it is playing
        val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
        val files = parts.mapIndexed { index, part ->
            pool.submit(java.util.concurrent.Callable<File?> {
                if (mine != round) return@Callable null
                val audio = fishAudio(app, part)
                check(audio.isNotEmpty()) { "Fish Audio returned empty audio." }
                File(app.cacheDir, "jarvis-fish-$mine-$index.mp3").apply { writeBytes(audio) }
            })
        }
        pool.shutdown()

        fun playFrom(index: Int) {
            if (mine != round) return
            if (index >= parts.size) {
                speaking = false
                done()
                return
            }
            val rest = parts.drop(index).joinToString(" ")
            Thread {
                val result = runCatching { files[index].get() }
                main.post {
                    if (mine != round) {
                        result.getOrNull()?.delete()
                        return@post
                    }
                    val file = result.getOrNull()
                    fun giveUp(why: String) {
                        voiceError = why
                        phoneSpeak(app, rest, mine, done, failed)
                    }
                    if (file == null) {
                        val why = result.exceptionOrNull()?.cause?.message.orEmpty()
                        val refused = Regex("error 40[123]").containsMatchIn(why)
                        fishBlockedUntil = System.currentTimeMillis() + if (refused) 600_000L else 60_000L
                        giveUp("Fish Audio unavailable: ${why.take(120)}")
                        return@post
                    }
                    try {
                        onlineFile = file
                        val mp = MediaPlayer()
                        onlinePlayer = mp
                        mp.setAudioAttributes(
                            android.media.AudioAttributes.Builder()
                                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        val volume = Brain.speechVolume(app)
                        mp.setVolume(volume, volume)
                        mp.setOnCompletionListener {
                            if (mine == round) {
                                onlinePlayer = null
                                onlineFile = null
                                runCatching { it.release() }
                                file.delete()
                                playFrom(index + 1)
                            }
                        }
                        mp.setOnErrorListener { player, _, _ ->
                            runCatching { player.release() }
                            onlinePlayer = null
                            file.delete()
                            if (mine == round) giveUp("Fish Audio playback failed; using Android voice.")
                            true
                        }
                        mp.setDataSource(file.absolutePath)
                        mp.prepare()
                        mp.start()
                        voiceError = ""
                        lastVoice = "Fish Audio"
                    } catch (e: Exception) {
                        onlinePlayer = null
                        file.delete()
                        giveUp("Fish Audio playback failed: ${e.message?.take(100)}")
                    }
                }
            }.start()
        }
        playFrom(0)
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
            val pieces = text.take(20000).chunked(3000)
            pieces.dropLast(1).forEachIndexed { index, piece ->
                engine.speak(piece, if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                    Brain.speechParams(app), "$id-part$index")
            }
            val mode = if (pieces.size > 1) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH
            if (engine.speak(pieces.lastOrNull().orEmpty(), mode, Brain.speechParams(app), id) != TextToSpeech.SUCCESS) {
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
        fishBlockedUntil = 0L
        val app = context.applicationContext
        val audio = app.getSystemService(android.media.AudioManager::class.java)
        val volume = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        val top = audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
        val wireless = audio.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            .joinToString { it.productName.toString() }
        val facts = "Media volume: $volume of $top" +
            (if (volume == 0) "  <- TURN IT UP" else "") +
            "\nSound goes to: " +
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

    /** Claude wants the turns to start with the user and to alternate. */
    fun claudeChat(context: Context, system: String, turns: List<Pair<String, String>>): String {
        val merged = ArrayList<Pair<String, String>>()
        turns.forEach { (role, text) ->
            val who = if (role == "model") "assistant" else "user"
            if (merged.isEmpty() && who == "assistant") return@forEach
            if (merged.lastOrNull()?.first == who) merged[merged.lastIndex] = who to merged.last().second + "\n" + text
            else merged.add(who to text)
        }
        val messages = JSONArray()
        merged.forEach { messages.put(JSONObject().put("role", it.first).put("content", it.second)) }
        val reply = json(
            "https://api.anthropic.com/v1/messages",
            mapOf("x-api-key" to Vault.get(context, "claude"), "anthropic-version" to "2023-06-01"),
            JSONObject().put("model", Vault.get(context, "claude_model").ifBlank { "claude-haiku-5-5" })
                .put("max_tokens", 8000).put("system", system).put("messages", messages)
        )
        val content = reply.getJSONArray("content")
        val answer = (0 until content.length()).map { content.getJSONObject(it) }
            .filter { it.optString("type") == "text" }.joinToString("") { it.optString("text") }.trim()
        check(answer.isNotEmpty()) { "the model sent an empty reply" }
        return answer
    }

    fun openaiChat(context: Context, system: String, turns: List<Pair<String, String>>): String =
        compatibleChat(
            context,
            "https://api.openai.com/v1/chat/completions",
            "openai", "openai_model", "gpt-6.1-terra",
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
            "keys" -> "Gemini: " +
                (if (Keys.has(context, "gemini")) "saved" else "missing") +
                "\nTavily: " +
                (if (Keys.has(context, "tavily")) "saved" else "missing")
            "whisper" -> if (Vault.get(context, "openai").isNotBlank()) {
                "KEY SAVED: Whisper will be tested during your next voice session."
            } else {
                "OpenAI API key is missing."
            }
            "voice" -> if (Vault.get(context, "fish").isNotBlank()) {
                val audio = fishAudio(context, "JARVIS voice test.")
                check(audio.isNotEmpty()) { "Empty audio response." }
                "PASS: Fish Audio returned ${audio.size / 1000} KB of audio."
            } else {
                "Android TTS is active. Add a Fish Audio key to enable cloud voice."
            }
            "github" -> AppBuilder.check(context)
            "brain" -> "PASS: " + chat(context, "Reply briefly.", listOf("user" to "Say OK")).take(80)
            "claude" -> "PASS: " + claudeChat(context, "Reply briefly.", listOf("user" to "Say OK")).take(80)
            "openai_chat" -> "PASS: " + openaiChat(context, "Reply briefly.", listOf("user" to "Say OK")).take(80)
            "groq" -> "PASS: " + groqChat(context, "Reply briefly.", listOf("user" to "Say OK")).take(80)
            "image" -> "PASS: received a ${image(context, "a blue circle").size / 1000} KB image."
            "market" -> quote(context, if (Vault.has(context, "finnhub")) "AAPL" else "RELIANCE.BSE")
            else -> send(context, "Test from JARVIS")
        }
    }.getOrElse { "FAIL: ${it.message?.take(200)}" }
}
