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
import com.openwakeword.OpenWakeWord

class WakeWordService : Service() {

    companion object {
        const val ACTION_TALK = "com.jarvis.TALK"
        private const val CHANNEL_ID = "jarvis_listening"
        private const val TAG = "JARVIS"
    }

    private val main = Handler(Looper.getMainLooper())
    private var detector: OpenWakeWord? = null
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var afterSpeech: (() -> Unit)? = null
    private var talking = false
    private var destroyed = false
    private var misses = 0
    private var interruptible = false // true while an answer is being prepared or spoken
    private var turn = 0 // changes on every new question, so late answers are dropped
    private var utterance = ""
    private var utteranceCount = 0

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "JARVIS Listening", NotificationManager.IMPORTANCE_LOW)
        )
        tts = TextToSpeech(this) { }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = finishedSpeaking(utteranceId)

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = finishedSpeaking(utteranceId)
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val open = PendingIntent.getActivity(
                this, 0, Intent(this, ChatActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            val notification = Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("J.A.R.V.I.S")
                .setContentText("Listening for Hey JARVIS")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(open)
                .setOngoing(true)
                .build()
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(1, notification)
            }

            if (detector == null) {
                detector = OpenWakeWord.Builder(this)
                    .setModel(OpenWakeWord.BuiltInModel.HEY_JARVIS)
                    .setThreshold(0.4f)
                    .setDebounceMs(2000L)
                    .build()
                if (intent?.action != ACTION_TALK) waitForWakeWord()
            }
            if (intent?.action == ACTION_TALK) startTalking()
        } catch (e: Exception) {
            Log.e(TAG, "Service failed", e)
            Brain.show("Could not start listening: ${e.message}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun waitForWakeWord() {
        if (destroyed) return
        talking = false
        interruptible = false
        listenForWakeWord()
    }

    private fun listenForWakeWord() {
        detector?.start { _ -> startTalking() }
    }

    private fun startTalking() {
        if (destroyed || (talking && !interruptible)) return
        talking = true
        interruptible = false
        misses = 0
        turn++
        detector?.stop()
        afterSpeech = null
        tts?.stop()
        say("Yes?") { listen() }
    }

    private fun say(text: String, then: () -> Unit) {
        if (destroyed) return
        afterSpeech = then
        val id = "jarvis-${++utteranceCount}"
        utterance = id
        val result = tts?.speak(text.take(3000), TextToSpeech.QUEUE_FLUSH, Brain.speechParams(this), id)
        if (result != TextToSpeech.SUCCESS) finishedSpeaking(id)
    }

    private fun finishedSpeaking(id: String?) {
        main.post {
            if (id != utterance) return@post // an older, interrupted sentence
            val next = afterSpeech
            afterSpeech = null
            if (!destroyed) next?.invoke()
        }
    }

    private fun listen() {
        recognizer?.destroy()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Brain.show("Speech recognition is unavailable on this phone.")
            waitForWakeWord()
            return
        }
        val current = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = current
        current.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val words = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (words.isNullOrBlank()) missed() else heard(words)
            }

            override fun onError(error: Int) = failed(error)
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        current.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
        )
    }

    private fun failed(error: Int) {
        // Silence or unclear speech is normal, so just try again
        if (error == SpeechRecognizer.ERROR_NO_MATCH ||
            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
        ) {
            missed()
            return
        }
        // Drop a broken connection so the retry starts with a fresh one (11 = disconnected)
        if (error == 11 || error == SpeechRecognizer.ERROR_CLIENT) {
            recognizer?.destroy()
            recognizer = null
        }
        val reason = when (error) {
            11 -> "The speech service disconnected. Please try again."
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "I cannot reach the speech service. Check your internet."
            SpeechRecognizer.ERROR_AUDIO -> "There is a problem with the microphone."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "I do not have microphone permission."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognition is busy."
            else -> "Speech recognition failed with error $error."
        }
        misses++
        if (misses < 3) {
            main.postDelayed({ if (!destroyed) listen() }, 1000)
        } else {
            Brain.show("JARVIS: $reason")
            say(reason) { waitForWakeWord() }
        }
    }

    private fun missed() {
        misses++
        if (misses < 4) main.postDelayed({ if (!destroyed) listen() }, 300)
        else waitForWakeWord()
    }

    private fun heard(words: String) {
        misses = 0
        val command = words.lowercase().trim().trimEnd('.', '!')
        if (command in listOf("stop", "stop listening", "cancel")) {
            waitForWakeWord()
            return
        }
        if (command in listOf("thank you", "thanks", "thank you jarvis", "bye", "goodbye", "bas")) {
            say("Anytime.") { waitForWakeWord() }
            return
        }
        // Free the microphone, then allow "Hey Jarvis" to interrupt
        recognizer?.destroy()
        recognizer = null
        val question = ++turn
        interruptible = true
        listenForWakeWord()
        Thread {
            val answer = Brain.reply(this, words)
            main.post {
                if (destroyed || question != turn) return@post
                say(answer) {
                    interruptible = false
                    detector?.stop()
                    listen()
                }
            }
        }.start()
    }

    override fun onDestroy() {
        destroyed = true
        main.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        tts?.shutdown()
        detector?.stop()
        detector?.release()
        detector = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
