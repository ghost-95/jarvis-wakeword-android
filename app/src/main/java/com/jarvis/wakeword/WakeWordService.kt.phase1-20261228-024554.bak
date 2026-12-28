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
    private var noted = ""

    /** Restarts the wake-word listener if the microphone dropped it. */
    private val watchdog = object : Runnable {
        override fun run() {
            val current = detector
            if (current != null && !talking && !destroyed) {
                if (!current.healthy()) {
                    note("Microphone listener had stopped. Restarted it.")
                    current.stop()
                    listenForWakeWord()
                } else if (current.silenced()) note("Another app is using the microphone")
                else if (noted.startsWith("Another app")) note("Microphone is back")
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

    override fun onCreate() {
        super.onCreate()

        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "JARVIS Listening",
                    NotificationManager.IMPORTANCE_LOW
                )
            )

        main.postDelayed(watchdog, 5000)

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

            if (detector == null) {
                detector = JarvisWakeWord.Builder(this)
                    .setModel(JarvisWakeWord.BuiltInModel.HEY_JARVIS)
                    .setThreshold(0.4f)
                    .setDebounceMs(2000L)
                    .build()
            }

            when (intent?.action) {
                ACTION_STOP -> stopVoiceSession()
                ACTION_STANDBY -> {
                    turn++
                    recognizer?.cancel()
                    recognizer?.destroy()
                    recognizer = null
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
        afterSpeech = null
        quietOthers(false)
        note("Waiting for Hey JARVIS")
        sendStatus(STATE_STANDBY, "Say Hey JARVIS to begin")
        listenForWakeWord()
    }

    private fun listenForWakeWord() {
        if (destroyed) return

        try {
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
        if (!SpeakerId.enabled(this)) {
            startTalking()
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
                    value == null -> startTalking()
                    value >= SpeakerId.threshold(this) -> startTalking()
                    !talking -> note("Voice lock rejected the voice (%.2f)".format(value)).also { sendStatus(
                        STATE_STANDBY,
                        "Voice not recognised (${"%.2f".format(value)})"
                    ) }
                }
            }
        }.start()
    }

    private fun startTalking() {
        if (destroyed || (talking && !interruptible)) return

        talking = true
        interruptible = false
        misses = 0
        turn++
        bargeIn.stop()

        note("Heard you")
        quietOthers(true)
        PlayerActivity.current?.pause()
        detector?.stop()
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null

        afterSpeech = null
        tts?.stop()
        Providers.stop()

        sendStatus(STATE_SPEAKING, "Yes?")
        say("Yes?") {
            listen()
        }
    }

    private fun interruptAndListen() {
        if (destroyed) return

        bargeIn.stop()
        turn++
        talking = true
        interruptible = false
        misses = 0
        afterSpeech = null

        detector?.stop()
        quietOthers(true)

        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }

        recognizer = null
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

        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }

        recognizer = null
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

        if (interruptible && Brain.prefs(this).getBoolean("talk_over_v2", false)) bargeIn.start()

        if (Providers.voiceReady(this)) {
            Providers.speak(this, text, { finishedSpeaking(id) }) {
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
        val result = tts?.speak(
            text.take(3000),
            TextToSpeech.QUEUE_FLUSH,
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

    private fun listen() {
        if (destroyed) return
        lastPartial = ""

        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }

        recognizer = null

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            val message = "Speech recognition is unavailable on this phone."
            Brain.show(message)
            sendStatus(STATE_ERROR, message)
            waitForWakeWord()
            return
        }

        sendStatus(STATE_LISTENING, "Listening…")

        // Fall back to the phone's offline recogniser if the usual one keeps disconnecting
        val current = if (useOnDevice && Build.VERSION.SDK_INT >= 31 &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        ) SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        else SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = current

        current.setRecognitionListener(
            object : RecognitionListener {

                override fun onReadyForSpeech(params: Bundle?) {
                    sendStatus(STATE_LISTENING, "Listening…")
                }

                override fun onBeginningOfSpeech() {
                    sendStatus(STATE_LISTENING, "Hearing you…")
                }

                override fun onRmsChanged(rmsdB: Float) {
                    val level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    sendStatus(STATE_LISTENING, lastPartial, level)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val words = partialResults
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

                    lastPartial = ""

                    if (words.isNullOrBlank()) {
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
                    sendStatus(STATE_THINKING, "Processing your request…")
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            }
        )

        val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (Brain.prefs(this@WakeWordService).getString("lang", "") == "hindi") {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            }
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }

        // Give the microphone and speech service a moment to be released
        main.postDelayed({
            if (!destroyed && recognizer === current) current.startListening(speechIntent)
        }, 350)
    }

    private fun failed(error: Int) {
        note("Speech recognition error $error")
        // Offline recogniser missing this language: go back to the normal one
        if (error == 12 || error == 13) useOnDevice = false
        if (
            error == SpeechRecognizer.ERROR_NO_MATCH ||
            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
        ) {
            // Android may return ERROR_NO_MATCH after delivering useful partial words.
            val partial = lastPartial.trim()
            lastPartial = ""
            if (partial.isNotBlank()) {
                heard(partial)
            } else {
                missed()
            }
            return
        }

        if (
            error == 11 ||
            error == SpeechRecognizer.ERROR_CLIENT
        ) {
            try {
                recognizer?.destroy()
            } catch (_: Exception) {
            }
            recognizer = null
            if (error == 11) useOnDevice = !useOnDevice
        }

        val reason = when (error) {
            11 -> "The speech service disconnected. Please try again."
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                "I cannot reach the speech service. Check your internet."

            SpeechRecognizer.ERROR_AUDIO ->
                "There is a problem with the microphone."

            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                "I do not have microphone permission."

            SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                "Speech recognition is busy."

            else -> "Speech recognition failed with error $error."
        }

        misses++

        if (error == 11 && misses >= 3) {
            // Do not fill the chat with service errors
            waitForWakeWord()
            return
        }

        if (misses < 3) {
            main.postDelayed({
                if (!destroyed && talking) listen()
            }, if (error == 11) 1500L else 1000L)
        } else {
            Brain.show("JARVIS: $reason")
            sendStatus(STATE_ERROR, reason)
            say(reason) {
                waitForWakeWord()
            }
        }
    }

    private fun missed() {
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
        listenForWakeWord()

        Thread {
            val answer = try {
                Brain.reply(this, words)
            } catch (e: Exception) {
                "I encountered a problem: ${e.message ?: "unknown error"}"
            }

            main.post {
                if (destroyed || question != turn) return@post

                note("Answered: ${answer.replace('\n', ' ').take(60)}")
                sendStatus(STATE_SPEAKING, answer)

                say(answer) {
                    interruptible = false
                    detector?.stop()
                    // Do not treat music or camera noise as a follow-up question
                    if (Brain.handsOff) waitForWakeWord() else listen()
                }
            }
        }.start()
    }

    override fun onDestroy() {
        destroyed = true
        talking = false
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

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
