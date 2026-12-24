package com.jarvis.wakeword

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.widget.Toast

/** Records five "Hey Jarvis" samples to learn the owner's voice. */
object VoiceEnrol {

    private const val NEEDED = 5

    fun start(activity: Activity, done: () -> Unit) {
        val prints = mutableListOf<FloatArray>()
        fun step() {
            AlertDialog.Builder(activity)
                .setTitle("Voice sample ${prints.size + 1} of $NEEDED")
                .setMessage("Tap Record, then say \"Hey Jarvis\" the way you normally do.")
                .setCancelable(false)
                .setNegativeButton("Cancel") { _, _ -> done() }
                .setPositiveButton("Record") { _, _ ->
                    Toast.makeText(activity, "Speak now", Toast.LENGTH_SHORT).show()
                    Thread {
                        val result = runCatching { SpeakerId.embed(activity, record()) }
                        activity.runOnUiThread {
                            if (activity.isDestroyed) return@runOnUiThread
                            val print = result.getOrNull()
                            if (print != null) prints.add(print)
                            else Toast.makeText(
                                activity,
                                result.exceptionOrNull()?.message ?: "I did not hear you. Try again.",
                                Toast.LENGTH_LONG
                            ).show()
                            if (prints.size < NEEDED) step() else {
                                SpeakerId.save(activity, prints)
                                Toast.makeText(activity, "Voice lock is on.", Toast.LENGTH_LONG).show()
                                done()
                            }
                        }
                    }.start()
                }
                .show()
        }
        step()
    }

    @SuppressLint("MissingPermission")
    private fun record(): FloatArray {
        val total = 16000 * 5 / 2 // 2.5 seconds
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, total * 2
        )
        try {
            val buffer = ShortArray(total)
            var filled = 0
            recorder.startRecording()
            while (filled < total) {
                val count = recorder.read(buffer, filled, total - filled)
                if (count <= 0) break
                filled += count
            }
            return FloatArray(filled) { buffer[it].toFloat() }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
    }
}
