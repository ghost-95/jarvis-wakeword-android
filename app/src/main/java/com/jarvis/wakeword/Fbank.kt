package com.jarvis.wakeword

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin

/** 80 mel filter-bank features (Kaldi style), as the speaker model expects. */
object Fbank {
    const val BINS = 80
    private const val FRAME = 400
    private const val HOP = 160
    private const val FFT = 512

    private fun mel(hz: Double) = 1127.0 * ln(1.0 + hz / 700.0)

    private val window = DoubleArray(FRAME) { 0.54 - 0.46 * cos(2 * PI * it / (FRAME - 1)) }

    private val filters: Array<DoubleArray> = run {
        val low = mel(20.0)
        val step = (mel(8000.0) - low) / (BINS + 1)
        Array(BINS) { bin ->
            val left = low + bin * step
            val centre = left + step
            val right = centre + step
            DoubleArray(FFT / 2) { k ->
                val m = mel(k * 16000.0 / FFT)
                when {
                    m <= left || m >= right -> 0.0
                    m <= centre -> (m - left) / step
                    else -> (right - m) / step
                }
            }
        }
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        var j = 0
        for (i in 1 until re.size) {
            var bit = re.size shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                re[i] = re[j].also { re[j] = re[i] }
                im[i] = im[j].also { im[j] = im[i] }
            }
        }
        var size = 2
        while (size <= re.size) {
            val angle = -2 * PI / size
            val wr = cos(angle)
            val wi = sin(angle)
            var start = 0
            while (start < re.size) {
                var cr = 1.0
                var ci = 0.0
                for (k in 0 until size / 2) {
                    val a = start + k
                    val b = a + size / 2
                    val tr = re[b] * cr - im[b] * ci
                    val ti = re[b] * ci + im[b] * cr
                    re[b] = re[a] - tr
                    im[b] = im[a] - ti
                    re[a] += tr
                    im[a] += ti
                    val next = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = next
                }
                start += size
            }
            size *= 2
        }
    }

    /** [samples] are 16 kHz PCM on the 16-bit scale. Returns frames x 80, mean removed. */
    fun compute(samples: FloatArray): Array<FloatArray> {
        if (samples.size < FRAME) return emptyArray()
        val frames = 1 + (samples.size - FRAME) / HOP
        val result = Array(frames) { FloatArray(BINS) }
        val re = DoubleArray(FFT)
        val im = DoubleArray(FFT)
        val frame = DoubleArray(FRAME)
        for (f in 0 until frames) {
            var mean = 0.0
            for (i in 0 until FRAME) {
                frame[i] = samples[f * HOP + i].toDouble()
                mean += frame[i]
            }
            mean /= FRAME
            for (i in 0 until FRAME) frame[i] -= mean
            for (i in FRAME - 1 downTo 1) frame[i] -= 0.97 * frame[i - 1]
            frame[0] *= 0.03
            re.fill(0.0)
            im.fill(0.0)
            for (i in 0 until FRAME) re[i] = frame[i] * window[i]
            fft(re, im)
            for (bin in 0 until BINS) {
                var energy = 0.0
                val weights = filters[bin]
                for (k in 0 until FFT / 2) energy += weights[k] * (re[k] * re[k] + im[k] * im[k])
                result[f][bin] = ln(maxOf(energy, 1.1920929e-7)).toFloat()
            }
        }
        for (bin in 0 until BINS) {
            var mean = 0f
            for (f in 0 until frames) mean += result[f][bin]
            mean /= frames
            for (f in 0 until frames) result[f][bin] -= mean
        }
        return result
    }

    /** Cuts leading and trailing silence so only speech is compared. */
    fun trim(samples: FloatArray): FloatArray {
        val step = 320
        val levels = FloatArray(samples.size / step) { block ->
            var sum = 0.0
            for (i in block * step until (block + 1) * step) sum += samples[i].toDouble() * samples[i]
            kotlin.math.sqrt(sum / step).toFloat()
        }
        val gate = maxOf((levels.maxOrNull() ?: 0f) * 0.12f, 150f)
        val first = levels.indexOfFirst { it > gate }
        val last = levels.indexOfLast { it > gate }
        if (first < 0) return FloatArray(0)
        return samples.copyOfRange(first * step, (last + 1) * step)
    }
}
