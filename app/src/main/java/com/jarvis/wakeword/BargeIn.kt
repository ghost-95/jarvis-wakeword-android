package com.jarvis.wakeword

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import kotlin.math.sqrt

/**
 * Experimental: notices someone talking over JARVIS. Echo cancellation differs
 * between phones, so it is off unless enabled in Settings.
 */
class BargeIn(private val onVoice: () -> Unit) {

    @Volatile
    private var running = false

    @SuppressLint("MissingPermission")
    fun start() {
        stop()
        running = true
        Thread {
            var record: AudioRecord? = null
            var echo: AcousticEchoCanceler? = null
            try {
                val size = maxOf(
                    AudioRecord.getMinBufferSize(
                        16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
                    ), 3840
                )
                record = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size
                )
                if (AcousticEchoCanceler.isAvailable()) {
                    echo = AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true }
                }
                record.startRecording()
                val frame = ShortArray(960) // 60 ms
                var count = 0
                var loud = 0
                var baseline = 0.0
                while (running) {
                    val read = record.read(frame, 0, frame.size)
                    if (read <= 0) break
                    var sum = 0.0
                    for (i in 0 until read) sum += frame[i].toDouble() * frame[i]
                    val level = sqrt(sum / read)
                    count++
                    // First 0.7 seconds: learn how loud JARVIS sounds to the microphone
                    if (count <= 12) {
                        baseline = maxOf(baseline, level)
                        continue
                    }
                    loud = if (level > maxOf(baseline * 1.8, 1800.0)) loud + 1 else 0
                    if (loud >= 5 && running) {
                        running = false
                        onVoice()
                    }
                }
            } catch (_: Exception) {
            } finally {
                echo?.release()
                runCatching { record?.stop() }
                record?.release()
            }
        }.start()
    }

    fun stop() {
        running = false
    }
}
