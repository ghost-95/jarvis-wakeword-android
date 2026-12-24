package com.jarvis.wakeword

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import org.json.JSONArray
import java.nio.FloatBuffer
import kotlin.math.sqrt

/**
 * On-device voice match (WeSpeaker CAM++ model). It keeps other people from waking
 * JARVIS by accident; it is not a security lock and a recording could pass it.
 */
object SpeakerId {
    private var session: OrtSession? = null

    fun enabled(context: Context) =
        Brain.prefs(context).getBoolean("voice_lock", false) && samples(context).isNotEmpty()

    fun threshold(context: Context) = Brain.prefs(context).getFloat("voice_threshold", 0.45f)

    /** Voiceprint of 16 kHz audio, or null when there is too little speech. Slow: use a thread. */
    @Synchronized
    fun embed(context: Context, audio: FloatArray): FloatArray? {
        val speech = Fbank.trim(audio)
        if (speech.size < 8000) return null
        val features = Fbank.compute(speech)
        val env = OrtEnvironment.getEnvironment()
        val model = session ?: env.createSession(
            context.assets.open("speaker/campplus.onnx").use { it.readBytes() },
            OrtSession.SessionOptions()
        ).also { session = it }
        val flat = FloatBuffer.allocate(features.size * Fbank.BINS)
        features.forEach { flat.put(it) }
        flat.rewind()
        val shape = longArrayOf(1, features.size.toLong(), Fbank.BINS.toLong())
        OnnxTensor.createTensor(env, flat, shape).use { input ->
            model.run(mapOf("feats" to input)).use { result ->
                val output = (result[0] as OnnxTensor).floatBuffer
                val vector = FloatArray(output.remaining())
                output.get(vector)
                return unit(vector)
            }
        }
    }

    private fun unit(vector: FloatArray): FloatArray {
        var sum = 0f
        vector.forEach { sum += it * it }
        val length = sqrt(sum).coerceAtLeast(1e-6f)
        return FloatArray(vector.size) { vector[it] / length }
    }

    private fun samples(context: Context): List<FloatArray> = runCatching {
        val all = JSONArray(Brain.prefs(context).getString("voiceprints", "[]"))
        List(all.length()) { i ->
            val one = all.getJSONArray(i)
            FloatArray(one.length()) { one.getDouble(it).toFloat() }
        }
    }.getOrDefault(emptyList())

    fun save(context: Context, prints: List<FloatArray>) {
        val all = JSONArray()
        prints.forEach { print ->
            val one = JSONArray()
            print.forEach { one.put(it.toDouble()) }
            all.put(one)
        }
        Brain.prefs(context).edit().putString("voiceprints", all.toString())
            .putBoolean("voice_lock", prints.isNotEmpty()).apply()
    }

    /** Similarity to the enrolled voice, from -1 to 1. */
    fun score(context: Context, audio: FloatArray): Float {
        val print = embed(context, audio) ?: return -1f
        val saved = samples(context)
        if (saved.isEmpty()) return -1f
        val mean = FloatArray(print.size)
        saved.forEach { one -> for (i in mean.indices) mean[i] += one[i] }
        val centre = unit(mean)
        var dot = 0f
        for (i in print.indices) dot += print[i] * centre[i]
        return dot
    }
}
