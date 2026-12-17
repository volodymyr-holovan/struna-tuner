package com.volodymyrholovan.struna.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import kotlin.math.max

/**
 * Reads the microphone on a background thread and hands the most recent [FRAME] samples
 * to the listener every [HOP] samples. The listener runs on the audio thread.
 */
class AudioEngine(private val onFrame: (FloatArray) -> Unit) {
    companion object {
        const val SAMPLE_RATE = 44100
        const val FRAME = 8192
        const val HOP = 1536
    }

    @Volatile private var running = false
    private var thread: Thread? = null
    val mainHandler = Handler(Looper.getMainLooper())

    val isRunning: Boolean get() = running

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running) return true
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        if (minBuf <= 0) return false
        // VOICE_RECOGNITION: no noise suppression and no aggressive AGC on most phones, with
        // normal microphone gain (UNPROCESSED is often very quiet). Fall back to MIC.
        val bufBytes = max(minBuf, HOP * 8 * 4)
        val rec = listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC).firstNotNullOfOrNull { src ->
            try {
                AudioRecord(src, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, bufBytes)
                    .let { r -> if (r.state == AudioRecord.STATE_INITIALIZED) r else { r.release(); null } }
            } catch (e: Exception) { null }
        } ?: return false
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return false }
        running = true
        thread = Thread({
            val ring = FloatArray(FRAME)
            val chunk = FloatArray(HOP)
            val frame = FloatArray(FRAME)
            try {
                rec.startRecording()
                while (running) {
                    var got = 0
                    while (got < HOP && running) {
                        val r = rec.read(chunk, got, HOP - got, AudioRecord.READ_BLOCKING)
                        if (r <= 0) break
                        got += r
                    }
                    if (got < HOP) continue
                    System.arraycopy(ring, HOP, ring, 0, FRAME - HOP)
                    System.arraycopy(chunk, 0, ring, FRAME - HOP, HOP)
                    System.arraycopy(ring, 0, frame, 0, FRAME)
                    onFrame(frame)
                }
            } catch (_: Exception) {
            } finally {
                try { rec.stop() } catch (_: Exception) {}
                rec.release()
            }
        }, "struna-audio").apply { priority = Thread.MAX_PRIORITY; start() }
        return true
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
    }
}
