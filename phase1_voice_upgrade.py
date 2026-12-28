from pathlib import Path
from datetime import datetime
import re
import shutil
import subprocess
import sys

target = Path(
    "app/src/main/java/com/jarvis/wakeword/WakeWordService.kt"
)

if not target.exists():
    sys.exit("ERROR: WakeWordService.kt not found. No changes made.")

source = target.read_text()

if "private fun listen()" not in source:
    sys.exit("ERROR: Expected voice function not found.")

if "private fun failed(error: Int)" not in source:
    sys.exit("ERROR: Expected recovery function not found.")

backup = target.with_name(
    target.name + ".phase1-" +
    datetime.now().strftime("%Y%m%d-%H%M%S") + ".bak"
)

shutil.copy2(target, backup)


def replace_function(text, signature, replacement, next_signature):
    start = text.find(signature)

    if start < 0:
        raise RuntimeError("Missing function: " + signature)

    end = text.find(next_signature, start)

    if end < 0:
        raise RuntimeError("Missing function boundary: " + next_signature)

    return text[:start] + replacement + "\n\n" + text[end:]


try:
    # Add recovery state.
    old = "    private var useOnDevice = false"
    new = """    private var useOnDevice = false
    private var recognitionGeneration = 0
    private var recognitionRetry = 0
    private var recognitionStartPending = false
    private var lastRecognitionError = 0"""

    if "private var recognitionGeneration" not in source:
        if old not in source:
            raise RuntimeError("Could not locate recognition state.")
        source = source.replace(old, new, 1)

    # A single cleanup path prevents stale recognizers from surviving.
    cleanup = r'''
    private fun destroyRecognizer() {
        recognitionGeneration++
        recognitionStartPending = false

        val old = recognizer
        recognizer = null

        if (old != null) {
            runCatching { old.cancel() }
            runCatching { old.destroy() }
        }
    }
'''

    if "private fun destroyRecognizer()" not in source:
        anchor = "    private fun listen() {"
        source = source.replace(anchor, cleanup + "\n" + anchor, 1)

    listen_code = r'''
    private fun listen() {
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
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, useOnDevice)

            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                1500L
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                1200L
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
'''

    failed_code = r'''
    private fun scheduleRecognitionRetry(message: String) {
        if (destroyed || !talking) return

        recognitionRetry++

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
'''

    source = replace_function(
        source,
        "    private fun listen() {",
        listen_code,
        "    private fun failed(error: Int) {"
    )

    source = replace_function(
        source,
        "    private fun failed(error: Int) {",
        failed_code,
        "    private fun missed() {"
    )

    # Reset recovery state when a new voice session begins.
    source = source.replace(
        "        misses = 0\n        turn++\n        bargeIn.stop()",
        "        misses = 0\n        recognitionRetry = 0\n        useOnDevice = false\n        turn++\n        bargeIn.stop()",
        1
    )

    # Use the central cleanup function on session stop.
    source = source.replace(
        """        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }

        recognizer = null
        tts?.stop()""",
        """        destroyRecognizer()
        tts?.stop()""",
        1
    )

    # Also clean up on service destruction.
    source = source.replace(
        """        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }

        recognizer = null
        tts?.stop()""",
        """        destroyRecognizer()
        tts?.stop()""",
        1
    )

    target.write_text(source)

    result = subprocess.run(
        ["git", "diff", "--check", "--", str(target)],
        capture_output=True,
        text=True
    )

    if result.returncode != 0:
        raise RuntimeError(result.stderr or result.stdout)

    print("\nPHASE 1 VOICE PATCH APPLIED")
    print("Backup:", backup)
    print("Updated:", target)
    print("\nNext: inspect the diff and run the GitHub Actions build.")

except Exception as error:
    shutil.copy2(backup, target)
    print("PATCH FAILED. Original source restored.")
    print("Reason:", error)
    sys.exit(1)
