package com.volodymyrholovan.struna.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.volodymyrholovan.struna.music.Notes
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/** Plucked-string (Karplus–Strong) and click synthesis. */
object Synth {
    private const val SR = 44100
    private val rnd = Random()
    private var current: AudioTrack? = null

    /** Renders one plucked string into [out] starting at [offset]. */
    private fun pluck(out: FloatArray, offset: Int, freq: Double, gain: Float, decay: Double) {
        val period = max(2, (SR / freq).toInt())
        val buf = FloatArray(period) { (rnd.nextFloat() * 2 - 1) }
        // Soften the excitation a little for a warmer tone.
        for (k in 0 until 2) for (i in 1 until period) buf[i] = 0.5f * (buf[i] + buf[i - 1])
        var idx = 0
        val damp = decay.toFloat()
        for (i in offset until out.size) {
            val next = (idx + 1) % period
            val v = buf[idx]
            buf[idx] = damp * 0.5f * (buf[idx] + buf[next])
            out[i] += v * gain
            idx = next
        }
    }

    private fun play(samples: FloatArray) {
        var peak = 0f
        for (s in samples) peak = max(peak, kotlin.math.abs(s))
        if (peak > 0.95f) for (i in samples.indices) samples[i] *= 0.95f / peak
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(samples.size * 4)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
        synchronized(this) {
            current?.let { try { it.stop() } catch (_: Exception) {}; it.release() }
            current = track
        }
        track.play()
    }

    /** Plays a single string note (reference tone). */
    fun playNote(midi: Int, seconds: Double = 2.5) {
        Thread {
            val out = FloatArray((SR * seconds).toInt())
            pluck(out, 0, Notes.freq(midi), 0.8f, 0.996)
            fadeOut(out)
            play(out)
        }.start()
    }

    /** Strums notes from low to high (null/negative entries are skipped). */
    fun strum(midis: List<Int>, seconds: Double = 3.0) {
        Thread {
            val out = FloatArray((SR * seconds).toInt())
            var off = 0
            for (m in midis) {
                if (m < 0) continue
                pluck(out, off, Notes.freq(m), 0.45f, 0.997)
                off += (SR * 0.035).toInt()
            }
            fadeOut(out)
            play(out)
        }.start()
    }

    private fun fadeOut(out: FloatArray) {
        val n = (SR * 0.3).toInt().coerceAtMost(out.size)
        for (i in 0 until n) out[out.size - 1 - i] *= i.toFloat() / n
    }

    /** A short click: accent = higher pitch. */
    fun click(accent: Boolean): FloatArray {
        val len = (SR * 0.035).toInt()
        val f = if (accent) 1760.0 else 1175.0
        return FloatArray(len) { i ->
            val t = i.toDouble() / SR
            (sin(2 * PI * f * t) * exp(-t * 140) * 0.9).toFloat()
        }
    }
}

/** Sample-accurate metronome running on its own audio thread. */
class Metronome(private val onBeat: (Int) -> Unit) {
    private val sr = 44100
    @Volatile var bpm = 100
    @Volatile var beatsPerBar = 4
    @Volatile private var running = false
    private var thread: Thread? = null
    val isRunning get() = running

    fun start() {
        if (running) return
        running = true
        thread = Thread({
            val minBuf = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(max(minBuf, 4096 * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            val hi = Synth.click(true)
            val lo = Synth.click(false)
            val block = FloatArray(512)
            var samplesToBeat = 0L
            var beat = 0
            var clickPos = -1
            var clickBuf = hi
            track.play()
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            while (running) {
                for (i in block.indices) {
                    if (samplesToBeat <= 0) {
                        clickBuf = if (beat % beatsPerBar == 0) hi else lo
                        clickPos = 0
                        val b = beat % beatsPerBar
                        handler.post { onBeat(b) }
                        beat = (beat + 1) % (beatsPerBar * 1000)
                        samplesToBeat = (sr * 60.0 / bpm).toLong()
                    }
                    block[i] = if (clickPos in clickBuf.indices) clickBuf[clickPos++] else 0f
                    samplesToBeat--
                }
                track.write(block, 0, block.size, AudioTrack.WRITE_BLOCKING)
            }
            track.stop(); track.release()
        }, "struna-metronome").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    fun stop() {
        running = false
        thread?.join(300)
        thread = null
    }
}
