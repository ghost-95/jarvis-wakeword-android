package com.jarvis.core.voice

import android.content.Context
import android.media.*
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.PowerManager
import com.jarvis.core.runtime.JarvisDispatchers
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.sqrt

enum class VoiceState {
    STANDBY_LOW_POWER, LISTENING_COMMAND, THINKING, SPEAKING_INTERRUPTIBLE,
    FOLLOW_UP_WINDOW, CLARIFYING, RECOVERING_MIC
}

data class VoiceTelemetry(
    var falseWakes: Int = 0,
    var missedWakes: Int = 0,
    var totalUtterances: Int = 0,
    var avgInterruptionLatencyMs: Long = 0L,
    var lastMicRecoveryMs: Long = 0L
)

class VoicePipeline(
    private val context: Context,
    private val sampleRate: Int = 16_000,
    private val onWakeDetected: () -> Unit,
    private val onBargeIn: () -> Unit,
    private val onEndOfTurn: (pcm: ShortArray, confidence: Float, langTag: String) -> Unit
) {
    private val _state = MutableStateFlow(VoiceState.STANDBY_LOW_POWER)
    val state: StateFlow<VoiceState> = _state
    val telemetry = VoiceTelemetry()

    private var audioRecord: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var captureJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile private var noiseFloorRms = 0.015f
    @Volatile private var adaptiveWakeThreshold = 0.62f
    @Volatile private var lastSpeechMs = 0L
    @Volatile private var followUpDeadlineMs = 0L

    fun startStandby() {
        if (captureJob?.isActive == true) return
        acquirePartialWakeLock()
        captureJob = JarvisDispatchers.appScope.launch(JarvisDispatchers.voicePool) { runLoopWithRecovery() }
    }

    fun stop() {
        captureJob?.cancel()
        releaseAudio()
        releaseWakeLock()
        _state.value = VoiceState.STANDBY_LOW_POWER
    }

    fun onTtsStarted() { _state.value = VoiceState.SPEAKING_INTERRUPTIBLE }
    fun onTtsFinished() {
        followUpDeadlineMs = System.currentTimeMillis() + 6_000L
        _state.value = VoiceState.FOLLOW_UP_WINDOW
    }
    fun requestClarification() { _state.value = VoiceState.CLARIFYING }

    private suspend fun runLoopWithRecovery() {
        while (currentCoroutineContext().isActive) {
            try {
                initAudioRecord()
                processAudioStream()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                val t0 = System.currentTimeMillis()
                _state.value = VoiceState.RECOVERING_MIC
                releaseAudio()
                delay(450L)
                telemetry.lastMicRecoveryMs = System.currentTimeMillis() - t0
            }
        }
    }

    private fun initAudioRecord() {
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf * 2, sampleRate / 5))
        check(record.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord init failed" }
        if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true }
        if (NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true }
        record.startRecording()
        audioRecord = record
    }

    private suspend fun processAudioStream() {
        val frame = ShortArray(320)
        val utterance = ArrayList<Short>(sampleRate * 4)
        var speaking = false
        while (currentCoroutineContext().isActive) {
            val read = audioRecord?.read(frame, 0, frame.size) ?: -1
            if (read <= 0) throw IllegalStateException("Mic read error: $read")
            val rms = computeRms(frame, read)
            noiseFloorRms = (noiseFloorRms * 0.96f) + (rms * 0.04f)
            adaptiveWakeThreshold = (0.55f + noiseFloorRms * 1.5f).coerceIn(0.55f, 0.85f)
            val now = System.currentTimeMillis()
            when (_state.value) {
                VoiceState.STANDBY_LOW_POWER -> {
                    if (rms > noiseFloorRms * 2.1f && (if (rms > 0.12f) 0.7f else 0f) >= adaptiveWakeThreshold) {
                        _state.value = VoiceState.LISTENING_COMMAND; onWakeDetected(); utterance.clear(); speaking = true; lastSpeechMs = now
                    } else delay(12)
                }
                VoiceState.SPEAKING_INTERRUPTIBLE -> {
                    if (rms > maxOf(0.08f, noiseFloorRms * 2.8f)) {
                        val t0 = System.currentTimeMillis(); onBargeIn(); telemetry.avgInterruptionLatencyMs = System.currentTimeMillis() - t0
                        _state.value = VoiceState.LISTENING_COMMAND; utterance.clear(); speaking = true; lastSpeechMs = now
                    }
                }
                VoiceState.FOLLOW_UP_WINDOW -> {
                    if (now > followUpDeadlineMs) _state.value = VoiceState.STANDBY_LOW_POWER
                    else if (rms > noiseFloorRms * 2.2f) {
                        _state.value = VoiceState.LISTENING_COMMAND; utterance.clear(); speaking = true; lastSpeechMs = now
                    }
                }
                VoiceState.LISTENING_COMMAND, VoiceState.CLARIFYING -> {
                    for (i in 0 until read) utterance.add(frame[i])
                    if (rms > noiseFloorRms * 1.9f) { lastSpeechMs = now; speaking = true }
                    else if (speaking && now - lastSpeechMs >= 950L) {
                        val pcm = utterance.toShortArray(); utterance.clear(); speaking = false
                        telemetry.totalUtterances++; _state.value = VoiceState.THINKING
                        onEndOfTurn(pcm, if (pcm.size > sampleRate / 2) 0.88f else 0.55f, java.util.Locale.getDefault().toLanguageTag())
                    }
                }
                else -> delay(20)
            }
        }
    }

    private fun computeRms(pcm: ShortArray, len: Int): Float {
        var sum = 0.0
        for (i in 0 until len) { val v = pcm[i] / 32768.0; sum += v * v }
        return sqrt(sum / len).toFloat()
    }

    private fun acquirePartialWakeLock() {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:voice_standby").apply {
            setReferenceCounted(false); acquire(60 * 60 * 1000L)
        }
    }
    private fun releaseWakeLock() { wakeLock?.takeIf { it.isHeld }?.release(); wakeLock = null }
    private fun releaseAudio() {
        runCatching { aec?.release() }; runCatching { ns?.release() }
        runCatching { audioRecord?.stop() }; runCatching { audioRecord?.release() }
        aec = null; ns = null; audioRecord = null
    }
}
