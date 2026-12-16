package com.volodymyrholovan.struna.audio

import com.volodymyrholovan.struna.music.Notes
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** In-place iterative radix-2 complex FFT. */
class FFT(val n: Int) {
    private val levels = log2(n.toDouble()).roundToInt()
    private val cosT = DoubleArray(n / 2) { cos(2 * PI * it / n) }
    private val sinT = DoubleArray(n / 2) { sin(2 * PI * it / n) }
    private val rev = IntArray(n) { i -> Integer.reverse(i) ushr (32 - levels) }

    init { require(1 shl levels == n) { "FFT size must be a power of two" } }

    fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean = false) {
        for (i in 0 until n) {
            val j = rev[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var i = 0
            while (i < n) {
                var k = 0
                for (j in i until i + half) {
                    val c = cosT[k]
                    val s = if (inverse) sinT[k] else -sinT[k]
                    val l = j + half
                    val tre = re[l] * c - im[l] * s
                    val tim = re[l] * s + im[l] * c
                    re[l] = re[j] - tre; im[l] = im[j] - tim
                    re[j] += tre; im[j] += tim
                    k += step
                }
                i += size
            }
            size *= 2
        }
        if (inverse) for (i in 0 until n) { re[i] /= n; im[i] /= n }
    }
}

/**
 * YIN pitch detector with an FFT-computed difference function.
 * @param size analysis frame length (power of two); the integration window is size/2.
 */
class PitchDetector(private val sampleRate: Int, private val size: Int = 4096) {
    data class Result(val freq: Double, val clarity: Double, val rms: Double)

    private val w = size / 2
    private val fft = FFT(size * 2)
    private val re = DoubleArray(size * 2)
    private val im = DoubleArray(size * 2)
    private val re2 = DoubleArray(size * 2)
    private val im2 = DoubleArray(size * 2)
    private val d = DoubleArray(w)
    private val cmnd = DoubleArray(w)

    var minFreq = 25.0
    var maxFreq = 1400.0
    var threshold = 0.15

    fun detect(x: FloatArray): Result? {
        require(x.size >= size)
        var sum = 0.0
        for (i in 0 until size) sum += x[i] * x[i].toDouble()
        val rms = sqrt(sum / size)
        if (rms < 1e-4) return null

        // r(tau) = sum_{j<w} x[j] * x[j+tau]  via FFT cross-correlation.
        for (i in 0 until size * 2) { re[i] = 0.0; im[i] = 0.0; re2[i] = 0.0; im2[i] = 0.0 }
        for (i in 0 until size) re[i] = x[i].toDouble()
        for (i in 0 until w) re2[i] = x[i].toDouble()
        fft.transform(re, im)
        fft.transform(re2, im2)
        for (i in 0 until size * 2) {
            // conj(B) * A
            val ar = re[i]; val ai = im[i]; val br = re2[i]; val bi = -im2[i]
            re[i] = ar * br - ai * bi
            im[i] = ar * bi + ai * br
        }
        fft.transform(re, im, inverse = true)

        // Energies of windows.
        var e0 = 0.0
        for (j in 0 until w) e0 += x[j] * x[j].toDouble()
        var et = e0
        d[0] = 0.0
        for (tau in 1 until w) {
            et += x[tau + w - 1] * x[tau + w - 1].toDouble() - x[tau - 1] * x[tau - 1].toDouble()
            d[tau] = e0 + et - 2 * re[tau]
        }
        cmnd[0] = 1.0
        var running = 0.0
        for (tau in 1 until w) {
            running += d[tau]
            cmnd[tau] = if (running > 0) d[tau] * tau / running else 1.0
        }
        val tauMin = max(2, (sampleRate / maxFreq).toInt())
        val tauMax = min(w - 2, (sampleRate / minFreq).toInt())
        var tau = -1
        var t = tauMin
        while (t < tauMax) {
            if (cmnd[t] < threshold) {
                while (t + 1 < tauMax && cmnd[t + 1] < cmnd[t]) t++
                tau = t
                break
            }
            t++
        }
        if (tau < 0) {
            // Fall back to the global minimum if it is reasonably clear.
            var best = tauMin
            for (k in tauMin until tauMax) if (cmnd[k] < cmnd[best]) best = k
            if (cmnd[best] > 0.35) return null
            tau = best
        }
        // Parabolic interpolation.
        val a = cmnd[tau - 1]; val b = cmnd[tau]; val c = cmnd[tau + 1]
        val denom = a - 2 * b + c
        val shift = if (denom != 0.0) 0.5 * (a - c) / denom else 0.0
        val period = tau + shift.coerceIn(-1.0, 1.0)
        return Result(sampleRate / period, 1.0 - b, rms)
    }
}

/** Builds a 12-bin chroma (pitch-class energy) vector from an audio frame. */
class ChromaExtractor(private val sampleRate: Int, private val size: Int = 8192) {
    private val fft = FFT(size)
    private val re = DoubleArray(size)
    private val im = DoubleArray(size)
    private val window = DoubleArray(size) { 0.5 - 0.5 * cos(2 * PI * it / (size - 1)) }
    private val mag = DoubleArray(size / 2)

    var minFreq = 55.0
    var maxFreq = 2100.0

    /** Pitch class of the lowest prominent peak from the last call, or -1. */
    var bassPc = -1
        private set

    /** Returns chroma or null when the frame is too quiet. */
    fun extract(x: FloatArray): DoubleArray? {
        var sum = 0.0
        for (i in 0 until size) sum += x[i] * x[i].toDouble()
        if (sqrt(sum / size) < 0.003) return null
        for (i in 0 until size) { re[i] = x[i] * window[i]; im[i] = 0.0 }
        fft.transform(re, im)
        for (i in 0 until size / 2) mag[i] = sqrt(re[i] * re[i] + im[i] * im[i])

        val binHz = sampleRate.toDouble() / size
        val lo = max(2, (minFreq / binHz).toInt())
        val hi = min(size / 2 - 2, (maxFreq / binHz).toInt())
        var mx = 0.0
        for (i in lo..hi) if (mag[i] > mx) mx = mag[i]
        if (mx <= 0) return null

        // 1) Collect spectral peaks.
        val pf = ArrayList<Double>()
        val pm = ArrayList<Double>()
        for (i in lo..hi) {
            val m = mag[i]
            if (m < mx * 0.06 || m < mag[i - 1] || m < mag[i + 1]) continue
            var local = 0.0
            var cnt = 0
            for (k in max(lo, i - 12)..min(hi, i + 12)) { local += mag[k]; cnt++ }
            local /= cnt
            if (m < local * 2.0) continue
            val a = mag[i - 1]; val c = mag[i + 1]
            val den = a - 2 * m + c
            val p = if (den != 0.0) 0.5 * (a - c) / den else 0.0
            pf.add((i + p) * binHz); pm.add(m)
        }
        // 2) Peaks that are odd harmonics (3rd, 5th, 7th...) of a lower, strong peak are
        //    mostly overtones, not played notes: they add fake fifths/thirds/sevenths.
        val weightOf = DoubleArray(pf.size) { 1.0 }
        for (j in pf.indices) for (k in 0 until j) {
            val ratio = pf[j] / pf[k]
            for (h in intArrayOf(3, 5, 6, 7, 9, 10)) {
                if (kotlin.math.abs(ratio - h) < 0.03 * h && pm[k] * 1.2 > pm[j] / h) {
                    weightOf[j] = min(weightOf[j], 0.25)
                }
            }
        }
        val chroma = DoubleArray(12)
        bassPc = -1
        var bassFound = false
        for (j in pf.indices) {
            val f = pf[j]; val m = pm[j]
            val midi = Notes.midiOf(f)
            val nearest = midi.roundToInt()
            val dev = midi - nearest
            if (kotlin.math.abs(dev) > 0.4) continue
            val fWeight = if (f > 1000) 0.6 else 1.0
            val weight = ln(1.0 + 20.0 * m / mx) * (1.0 - kotlin.math.abs(dev)) * fWeight * weightOf[j]
            chroma[((nearest % 12) + 12) % 12] += weight
            if (!bassFound && f < 330 && m > mx * 0.25) {
                bassPc = ((nearest % 12) + 12) % 12
                bassFound = true
            }
        }
        if (chroma.sum() <= 0) return null
        return chroma
    }
}
