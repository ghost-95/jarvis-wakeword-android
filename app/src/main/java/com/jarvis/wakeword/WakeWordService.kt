package com.jarvis.wakeword

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log

class WakeWordService : Service() {

    companion object {
        /** True while a voice conversation is running. */
        @Volatile
        var conversing = false
            private set

        const val ACTION_TALK = "com.jarvis.TALK"
        const val ACTION_INTERRUPT = "com.jarvis.INTERRUPT"
        const val ACTION_STOP = "com.jarvis.STOP"
        const val ACTION_STANDBY = "com.jarvis.STANDBY"

        const val ACTION_STATUS = "com.jarvis.VOICE_STATUS"
        const val EXTRA_STATE = "state"
        const val EXTRA_TEXT = "text"
        const val EXTRA_LEVEL = "level"

        const val STATE_STANDBY = "standby"
        const val STATE_LISTENING = "listening"
        const val STATE_THINKING = "thinking"
        const val STATE_SPEAKING = "speaking"
        const val STATE_STOPPED = "stopped"
        const val STATE_ERROR = "error"

        private const val CHANNEL_ID = "jarvis_listening"
        private const val TAG = "JARVIS"
    }

    private val main = Handler(Looper.getMainLooper())

    private var detector: JarvisWakeWord? = null
    private var detectorThreshold: Float? = null
    private var detectorStartedAt = 0L
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var afterSpeech: (() -> Unit)? = null

    private var talking = false
        set(value) {
            field = value
            conversing = value
        }
    private var destroyed = false
    private var misses = 0
    private var interruptible = false
    private var turn = 0
    private var utterance = ""
    private var utteranceCount = 0
    private var lastPartial = ""
    private val bargeIn = BargeIn {
        main.post { if (!destroyed && interruptible) interruptAndListen() }
    }
    private var useOnDevice = false
    private var recognitionGeneration = 0
    private var recognitionRetry = 0
    private var followingUp = false
    private var followUpWait = VoiceFlow.FOLLOW_UP_WAIT
    private var lastAnswer = ""

    private fun handsFree() = Brain.prefs(this).getBoolean("hands_free", false)
    private var wokeByPhrase = false

    private fun count(name: String, by: Int = 1) {
        val prefs = getSharedPreferences("voice", MODE_PRIVATE)
        prefs.edit().putInt("stat_$name", prefs.getInt("stat_$name", 0) + by).apply()
    }
    private var recognitionStartPending = false
    private var voskSession: VoskSpeech.Session? = null
    private var voskFailedThisSession = false

    private var lastRecognitionError = 0
    private var noted = ""

    /** Restarts the wake-word listener if the microphone dropped it. */
    private val watchdog = object : Runnable {
        override fun run() {
            if (!talking && !destroyed) {
                val current = detector
                if (current == null) {
                    note("Wake-word listener was missing. Restarting it.")
                    listenForWakeWord()
                } else if (!current.healthy() &&
                    System.currentTimeMillis() - detectorStartedAt > 15_000L
                ) {
                    note("Microphone listener stopped. Restarting it.")
                    current.stop()
                    listenForWakeWord()
                } else if (current.healthy() && current.silenced()) {
                    note("Another app may be using the microphone")
                } else if (current.healthy() && noted.startsWith("Another app")) {
                    note("Microphone is receiving audio again")
                }
            }
            unstick()
            main.postDelayed(this, 5000)
        }
    }

    private var silentChecks = 0

    /** If another screen cut off the voice, carry on instead of waiting for ever. */
    private fun unstick() {
        val quiet = talking && afterSpeech != null && !Providers.speaking && tts?.isSpeaking != true
        silentChecks = if (quiet) silentChecks + 1 else 0
        if (silentChecks >= 2) {
            silentChecks = 0
            finishedSpeaking(utterance)
        }
    }

    /** Shown in the notification and kept for the "voice log" command. */
    private fun note(line: String) {
        if (line == noted) return
        noted = line
        val prefs = getSharedPreferences("voice", MODE_PRIVATE)
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        val old = prefs.getString("log", "").orEmpty().lines().filter { it.isNotEmpty() }
        prefs.edit().putString("log", (old + "$time  $line").takeLast(20).joinToString("\n")).apply()
        runCatching {
            getSystemService(NotificationManager::class.java).notify(
                1, Notification.Builder(this, CHANNEL_ID).setContentTitle("J.A.R.V.I.S").setContentText(line)
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now).setOngoing(true)
                    .setContentIntent(PendingIntent.getActivity(
                        this, 0, Intent(this, HudActivity::class.java), PendingIntent.FLAG_IMMUTABLE
                    ))
                    .addAction(control("Talk / Interrupt", ACTION_TALK, 1))
                    .addAction(control("Quiet", ACTION_STANDBY, 2))
                    .addAction(control("Turn off", ACTION_STOP, 3))
                    .build()
            )
        }
    }

    private var focus: android.media.AudioFocusRequest? = null

    /** Pauses music and video from other apps while you are talking to JARVIS. */
    private fun quietOthers(on: Boolean) {
        val audio = getSystemService(android.media.AudioManager::class.java)
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
        if (on) {
            focus = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .build().also { audio.requestAudioFocus(it) }
        }
    }

    private var stopWatching: (() -> Unit)? = null
    private var awake: android.os.PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        Guardian.running = true
        SkillFactory.attach(this)

        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "JARVIS Listening",
                    NotificationManager.IMPORTANCE_LOW
                )
            )

        main.postDelayed(watchdog, 5000)
        stopWatching = Guardian.watch(this) { words ->
            main.post { if (!talking && !destroyed) Providers.speak(this, words, {}, {}) }
        }
        // Keeps listening with the screen off
        awake = getSystemService(android.os.PowerManager::class.java)
            .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "jarvis:listen")
            .apply { acquire() }
        VoskSpeech.warm(this, Brain.prefs(this).getString("lang", "English") ?: "English")

        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            sendStatus(STATE_SPEAKING)
                        }

                        override fun onDone(utteranceId: String?) {
                            finishedSpeaking(utteranceId)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            finishedSpeaking(utteranceId)
                        }
                    }
                )
            }
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        try {
            val open = PendingIntent.getActivity(
                this,
                0,
                Intent(this, HudActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val notification = Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("J.A.R.V.I.S")
                .setContentText("Voice assistant is active")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(control("Talk / Interrupt", ACTION_TALK, 1))
                .addAction(control("Quiet", ACTION_STANDBY, 2))
                .addAction(control("Turn off", ACTION_STOP, 3))
                .build()

            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(
                    1,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(1, notification)
            }

            // Only "Turn off" ends the listening for good
            Guardian.want(this, intent?.action != ACTION_STOP)

            when (intent?.action) {
                ACTION_STOP -> stopVoiceSession()
                ACTION_STANDBY -> {
                    turn++
                    destroyRecognizer()
                    tts?.stop()
                    Providers.stop()
                    detector?.stop()
                    waitForWakeWord()
                }
                ACTION_INTERRUPT -> interruptAndListen()
                ACTION_TALK -> {
                    if (talking) interruptAndListen() else startTalking()
                }
                else -> {
                    if (!talking) waitForWakeWord()
                }
            }

        } catch (e: Exception) {
            Log.e(TAG, "Service failed", e)
            sendStatus(STATE_ERROR, "Could not start listening: ${e.message}")
            Brain.show("Could not start listening: ${e.message}")
            stopSelf()
        }

        // Ask Android to bring the listener back if it is closed for memory
        return START_STICKY
    }

    private fun control(title: String, action: String, code: Int) = Notification.Action.Builder(
        null as android.graphics.drawable.Icon?, title,
        PendingIntent.getService(
            this, code, Intent(this, WakeWordService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    ).build()

    private fun sendStatus(
        state: String,
        text: String = "",
        level: Float = 0f
    ) {
        if (destroyed) return

        val intent = Intent(ACTION_STATUS).apply {
            setPackage(packageName)
            putExtra(EXTRA_STATE, state)
            putExtra(EXTRA_TEXT, text)
            putExtra(EXTRA_LEVEL, level.coerceIn(0f, 1f))
        }

        sendBroadcast(intent)
    }

    private fun waitForWakeWord() {
        if (destroyed) return

        bargeIn.stop()
        talking = false
        interruptible = false
        followingUp = false
        wokeByPhrase = false
        afterSpeech = null
        quietOthers(false)
        val threshold = wakeThreshold()
        val sensitivity = when {
            threshold <= 0.35f -> "high"
            threshold <= 0.45f -> "balanced"
            else -> "low"
        }
        note("Waiting for Hey JARVIS • $sensitivity sensitivity")
        sendStatus(STATE_STANDBY, "Say Hey JARVIS to begin")
        listenForWakeWord()
    }

    private fun wakeThreshold() = Brain.prefs(this)
        .getFloat("wake_word_threshold", 0.3f)
        .coerceIn(0.2f, 0.8f)

    private fun ensureDetector() {
        val threshold = wakeThreshold()
        if (detector == null || detectorThreshold != threshold) {
            detector?.release()
            detector = JarvisWakeWord.Builder(this)
                .setModel(JarvisWakeWord.BuiltInModel.HEY_JARVIS)
                .setThreshold(threshold)
                .setDebounceMs(2000L)
                .build()
            detectorThreshold = threshold
        }
    }

    private fun listenForWakeWord() {
        if (destroyed) return

        try {
            ensureDetector()
            detectorStartedAt = System.currentTimeMillis()
            detector?.start {
                main.post {
                    if (!destroyed) onWakeWord()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Wake-word listener failed", e)
            sendStatus(STATE_ERROR, "Wake-word listener unavailable")
        }
    }

    /** With voice lock on, only the enrolled voice can wake JARVIS. */
    private fun onWakeWord() {
        note("Wake word detected")
        if (!SpeakerId.enabled(this)) {
            startTalking(true)
            return
        }
        val audio = detector?.recentAudio(2.0f) ?: return
        Thread {
            val score = runCatching { SpeakerId.score(this, audio) }
            main.post {
                if (destroyed) return@post
                val value = score.getOrNull()
                when {
                    // A broken model must not leave JARVIS deaf
                    value == null -> startTalking(true)
                    value >= SpeakerId.threshold(this) -> startTalking(true)
                    !talking -> note("Voice lock rejected the voice (%.2f)".format(value)).also { sendStatus(
                        STATE_STANDBY,
                        "Voice not recognised (${"%.2f".format(value)})"
                    ) }
                }
            }
        }.start()
    }

    private fun startTalking(byPhrase: Boolean = false) {
        if (destroyed || (talking && !interruptible)) return
        if (byPhrase) count(if (talking) "interrupts" else "wakes")
        wokeByPhrase = byPhrase
        followingUp = false

        talking = true
        interruptible = false
        misses = 0
        recognitionRetry = 0
        useOnDevice = false
        voskFailedThisSession = false
        turn++
        bargeIn.stop()

        note("Heard you")
        quietOthers(true)
        PlayerActivity.current?.pause()
        detector?.stop()
        destroyRecognizer()

        afterSpeech = null
        tts?.stop()
        Providers.stop()

        // A short beep instead of a spoken "Yes?", so listening starts at once
        runCatching {
            val tone = android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 70)
            tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 120)
            main.postDelayed({ tone.release() }, 400)
        }
        sendStatus(STATE_LISTENING, "Listening…")
        val started = turn
        main.postDelayed({
            if (!destroyed && talking && turn == started) listen()
        }, 180)
    }

    private fun interruptAndListen() {
        if (destroyed) return

        bargeIn.stop()
        turn++
        talking = true
        interruptible = false
        misses = 0
        followingUp = false
        wokeByPhrase = false
        afterSpeech = null

        detector?.stop()
        quietOthers(true)

        destroyRecognizer()
        tts?.stop()
        Providers.stop()

        sendStatus(STATE_LISTENING, "Interrupted. I'm listening.")
        listen()
    }

    private fun stopVoiceSession() {
        bargeIn.stop()
        turn++
        talking = false
        interruptible = false
        afterSpeech = null

        detector?.stop()

        destroyRecognizer()
        tts?.stop()
        Providers.stop()

        sendStatus(STATE_STOPPED, "Voice session stopped")
        stopSelf()
    }

    private fun say(text: String, then: () -> Unit) {
        if (destroyed) return

        afterSpeech = then
        Voices.apply(this, tts)
        val id = "jarvis-${++utteranceCount}"
        utterance = id

        sendStatus(STATE_SPEAKING, text)

        // Only one of the two may hold the microphone while JARVIS speaks
        if (interruptible) {
            if (Brain.prefs(this).getBoolean("talk_over_v2", false)) bargeIn.start()
            else if (!text.contains("hey jarvis", ignoreCase = true)) listenForWakeWord()
        }

        if (Providers.voiceReady(this)) {
            Providers.speak(this, Spoken.text(text), { finishedSpeaking(id) }) {
                if (id == utterance && !destroyed) {
                    note("Fish voice failed: ${Providers.voiceError.take(80)}")
                    phoneVoice(text, id)
                }
            }
            return
        }
        phoneVoice(text, id)
    }

    private fun phoneVoice(text: String, id: String) {
        val pieces = Spoken.text(text).take(20000).chunked(3000)
        pieces.dropLast(1).forEachIndexed { index, piece ->
            tts?.speak(
                piece,
                if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                Brain.speechParams(this).apply {
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, Brain.speechVolume(this@WakeWordService))
                },
                "$id-part$index"
            )
        }
        val result = tts?.speak(
            pieces.lastOrNull().orEmpty(),
            if (pieces.size > 1) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH,
            // Slightly quieter, so "Hey JARVIS" can be heard over the answer
            Brain.speechParams(this).apply {
                val key = TextToSpeech.Engine.KEY_PARAM_VOLUME
                putFloat(key, Brain.speechVolume(this@WakeWordService))
            },
            id
        )

        if (result != TextToSpeech.SUCCESS) {
            finishedSpeaking(id)
        }
    }

    private fun finishedSpeaking(id: String?) {
        main.post {
            if (id != utterance) return@post
            bargeIn.stop()

            val next = afterSpeech
            afterSpeech = null

            if (!destroyed) next?.invoke()
        }
    }


    private fun destroyRecognizer() {
        voskSession?.cancel()
        voskSession = null
        recognitionGeneration++
        recognitionStartPending = false

        val old = recognizer
        recognizer = null

        if (old != null) {
            runCatching { old.cancel() }
            runCatching { old.destroy() }
        }
    }


    private fun listen() {
        if (destroyed || !talking) return

        // The online speech model hears far better than the offline one
        if (System.currentTimeMillis() >= cloudDownUntil && CloudSpeech.ready(this)) {
            listenCloud()
            return
        }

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

    private var cloudDownUntil = 0L

    private fun listenCloud() {
        voskSession?.cancel()
        destroyRecognizer()
        lastPartial = ""
        sendStatus(STATE_LISTENING, "Listening…")
        voskSession = CloudSpeech.start(
            this,
            if (followingUp) followUpWait else VoiceFlow.FIRST_WAIT,
            { message -> if (!destroyed && talking) sendStatus(STATE_LISTENING, message) },
            { words ->
                if (!destroyed && talking) {
                    voskSession = null
                    recognitionRetry = 0
                    if (words.isBlank()) missed() else {
                        note("Heard: ${words.take(80)}")
                        heard(words)
                    }
                }
            },
            { message ->
                if (!destroyed && talking) {
                    voskSession = null
                    cloudDownUntil = System.currentTimeMillis() + 60_000
                    note("Online hearing failed: ${message.take(80)}")
                    sendStatus(STATE_LISTENING, "Online hearing failed. Please say that again.")
                    listen()
                }
            }
        )
    }

    private fun listenAndroid() {
        if (destroyed || !talking) return

        lastPartial = ""
        destroyRecognizer()

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            val message = "Speech recognition is unavailable. Check your phone's speech service."
            Brain.show("JARVIS: $message")
            sendStatus(STATE_ERROR, message)
            waitForWakeWord()
            return
        }

        sendStatus(STATE_LISTENING, "Listening…")

        val generation = recognitionGeneration
        val current = try {
            SpeechRecognizer.createSpeechRecognizer(this)
        } catch (e: Exception) {
            Log.e(TAG, "Could not create speech recognizer", e)
            scheduleRecognitionRetry("Speech service could not start.")
            return
        }

        recognizer = current

        current.setRecognitionListener(
            object : RecognitionListener {

                override fun onReadyForSpeech(params: Bundle?) {
                    if (destroyed || recognizer !== current) return
                    recognitionRetry = 0
                    sendStatus(STATE_LISTENING, "Listening…")
                }

                override fun onBeginningOfSpeech() {
                    if (destroyed || recognizer !== current) return
                    sendStatus(STATE_LISTENING, "Hearing you…")
                }

                override fun onRmsChanged(rmsdB: Float) {
                    if (destroyed || recognizer !== current) return
                    val level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    sendStatus(STATE_LISTENING, lastPartial, level)
                }

                override fun onPartialResults(results: Bundle?) {
                    if (destroyed || recognizer !== current) return

                    val words = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()

                    if (words.isNotBlank()) {
                        lastPartial = words
                        sendStatus(STATE_LISTENING, words)
                    }
                }

                override fun onResults(results: Bundle?) {
                    if (destroyed || recognizer !== current) return

                    val words = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                        .trim()

                    recognitionRetry = 0
                    recognitionStartPending = false
                    lastPartial = ""

                    if (words.isBlank()) {
                        missed()
                    } else {
                        heard(words)
                    }
                }

                override fun onError(error: Int) {
                    if (destroyed || recognizer !== current) return
                    failed(error)
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    if (!destroyed && recognizer === current) {
                        sendStatus(STATE_THINKING, "Processing your request…")
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            }
        )

        val speechIntent = Intent(
            RecognizerIntent.ACTION_RECOGNIZE_SPEECH
        ).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)

            // Android may use an offline recognizer when available.
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, useOnDevice ||
                Offline.active(this@WakeWordService) || Offline.hybrid(this@WakeWordService))

            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                2500L
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                2000L
            )

            when (Brain.prefs(this@WakeWordService).getString("lang", "")) {
                "hindi" -> putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                "english" -> putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            }
        }

        recognitionStartPending = true

        main.postDelayed({
            if (
                !destroyed &&
                talking &&
                recognizer === current &&
                generation == recognitionGeneration
            ) {
                try {
                    current.startListening(speechIntent)
                    recognitionStartPending = false
                } catch (e: Exception) {
                    Log.e(TAG, "startListening failed", e)
                    failed(SpeechRecognizer.ERROR_CLIENT)
                }
            }
        }, 450)
    }



    private fun scheduleRecognitionRetry(message: String) {
        if (destroyed || !talking) return

        recognitionRetry++
        count("retries")

        if (recognitionRetry >= 5) {
            recognitionRetry = 0
            sendStatus(STATE_ERROR, message)
            say(message) {
                waitForWakeWord()
            }
            return
        }

        val delay = (500L * (1L shl (recognitionRetry - 1)))
            .coerceAtMost(5000L)

        sendStatus(
            STATE_LISTENING,
            "Reconnecting speech service…"
        )

        main.postDelayed({
            if (!destroyed && talking) listen()
        }, delay)
    }

    private fun failed(error: Int) {
        if (destroyed || !talking) return

        lastRecognitionError = error
        note("Speech recognition error $error")

        // ERROR_NO_MATCH and SPEECH_TIMEOUT are often ordinary silence.
        if (
            error == SpeechRecognizer.ERROR_NO_MATCH ||
            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
        ) {
            val partial = lastPartial.trim()
            lastPartial = ""

            if (partial.isNotBlank()) {
                heard(partial)
            } else {
                missed()
            }
            return
        }

        // Preserve a useful partial transcript before rebuilding the recognizer.
        val partial = lastPartial.trim()
        lastPartial = ""

        if (partial.length >= 3 &&
            error != SpeechRecognizer.ERROR_AUDIO &&
            error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
        ) {
            heard(partial)
            return
        }

        when (error) {
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            11 -> {
                // Prefer offline recognition after network/disconnection failures.
                useOnDevice = true
            }

            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_SERVER -> {
                // Recreate the recognition service on the next attempt.
            }

            SpeechRecognizer.ERROR_AUDIO -> {
                scheduleRecognitionRetry(
                    "Microphone error. Check microphone access and try again."
                )
                return
            }

            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                sendStatus(
                    STATE_ERROR,
                    "Microphone permission is missing. Enable it in Android settings."
                )
                waitForWakeWord()
                return
            }

            10 -> {
                scheduleRecognitionRetry(
                    "Speech service is busy. Reconnecting…"
                )
                return
            }

            else -> {
                Log.w(TAG, "Unclassified recognition error: $error")
            }
        }

        destroyRecognizer()

        val message = when (error) {
            11 -> "Speech service disconnected. Reconnecting…"
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                "Network recognition failed. Trying offline mode…"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                "Speech service is busy. Reconnecting…"
            else -> "Reconnecting speech recognition…"
        }

        scheduleRecognitionRetry(message)
    }


    private fun missed() {
        // One wait for a follow-up, or three when hands-free, then back to standby
        if (followingUp) {
            if (!handsFree() || ++misses >= 3) return waitForWakeWord()
            main.postDelayed({
                if (!destroyed && talking) listen()
            }, 300)
            return
        }
        if (wokeByPhrase && misses == 0) {
            count("false_wakes")
            wokeByPhrase = false
        }
        misses++

        if (misses < 7) {
            main.postDelayed({
                if (!destroyed && talking) listen()
            }, 700)
        } else {
            waitForWakeWord()
        }
    }

    private fun heard(words: String) {
        if (destroyed) return
        if (Spoken.isEmpty(words)) return missed()
        if (Talk.onlyFiller(words)) return missed()
        if (Talk.wantsTime(words)) {
            followingUp = true
            followUpWait = 30_000
            misses = 0
            say("Take your time.") { listen() }
            return
        }
        if (Talk.wantsRepeat(words) && lastAnswer.isNotBlank()) {
            interruptible = true
            say(lastAnswer) {
                interruptible = false
                detector?.stop()
                listenForFollowUp()
            }
            return
        }
        if (followingUp) {
            if (VoiceFlow.endsFollowUp(words)) {
                if (!handsFree()) return waitForWakeWord()
                // Hands-free stays open through a stray word
                if (words.lowercase().trim().trimEnd('.', '!') !in listOf("bas", "that's all", "that is all"))
                    return missed()
                return waitForWakeWord()
            }
            count("follow_ups")
            followingUp = false
        }
        wokeByPhrase = false

        misses = 0

        val command = words.lowercase().trim().trimEnd('.', '!')

        if (
            command in listOf(
                "stop",
                "stop listening",
                "cancel",
                "go to sleep"
            )
        ) {
            waitForWakeWord()
            return
        }

        if (
            command in listOf(
                "thank you",
                "thanks",
                "thank you jarvis",
                "bye",
                "goodbye",
                "bas"
            )
        ) {
            say("Anytime.") {
                waitForWakeWord()
            }
            return
        }

        try {
            recognizer?.destroy()
        } catch (_: Exception) {
        }

        recognizer = null

        note("You said: ${words.take(80)}")
        val question = ++turn
        interruptible = true

        sendStatus(STATE_THINKING, "Thinking…")
        val asked = android.os.SystemClock.elapsedRealtime()

        // A slow answer should not sound like silence
        main.postDelayed({
            if (!destroyed && talking && question == turn && afterSpeech == null && !Providers.voiceReady(this))
                tts?.speak("One moment.", TextToSpeech.QUEUE_FLUSH, null, "filler")
        }, 4500)

        Thread {
            Brain.spokenTurn.set(true)
            val answer = try {
                Brain.reply(this, words)
            } catch (e: Exception) {
                "I encountered a problem: ${e.message ?: "unknown error"}"
            }

            main.post {
                if (destroyed || question != turn) return@post

                lastAnswer = answer
                followUpWait = Talk.followUpWait(answer, handsFree())
                count("answers")
                count("answer_millis", (android.os.SystemClock.elapsedRealtime() - asked).toInt())
                note("Answered: ${answer.replace('\n', ' ').take(60)}")
                sendStatus(STATE_SPEAKING, answer)

                say(answer) {
                    interruptible = false
                    bargeIn.stop()
                    detector?.stop()
                    listenForFollowUp()
                }
            }
        }.start()
    }

    /** After an answer, listens once without the wake phrase. Not while anything is playing. */
    private fun listenForFollowUp() {
        val started = turn
        main.postDelayed({
            if (destroyed || !talking || turn != started) return@postDelayed
            val audio = getSystemService(android.media.AudioManager::class.java)
            if (!Brain.prefs(this).getBoolean("follow_up", true) || audio.isMusicActive ||
                PlayerActivity.current != null
            ) return@postDelayed waitForWakeWord()
            followingUp = true
            misses = 0
            sendStatus(STATE_LISTENING, if (handsFree()) "Hands-free. Say: stop listening." else "Anything else?")
            listen()
        }, 400)
    }

    override fun onDestroy() {
        destroyed = true
        talking = false
        Guardian.running = false
        stopWatching?.invoke()
        awake?.let { if (it.isHeld) it.release() }
        voskSession?.cancel()
        voskSession = null
        turn++
        quietOthers(false)

        main.removeCallbacksAndMessages(null)

        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }

        recognizer = null
        tts?.stop()
        Providers.stop()
        tts?.shutdown()

        bargeIn.stop()
        detector?.stop()
        detector?.release()
        detector = null
        detectorThreshold = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
