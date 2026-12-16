package com.volodymyrholovan.struna.ui

import android.os.Handler
import android.os.Looper
import com.volodymyrholovan.struna.audio.AudioEngine
import java.util.concurrent.CopyOnWriteArrayList

/** Shares one microphone stream between screens. */
class MicHub(private val hasPermission: () -> Boolean, private val requestPermission: () -> Unit) {
    private val subs = CopyOnWriteArrayList<(FloatArray) -> Unit>()
    private val engine = AudioEngine { frame -> for (s in subs) s(frame) }
    private val main = Handler(Looper.getMainLooper())
    var onStateChanged: ((Boolean) -> Unit)? = null
    private var asked = false

    fun post(r: () -> Unit) { main.post(r) }

    fun subscribe(l: (FloatArray) -> Unit) {
        if (!subs.contains(l)) subs.add(l)
        ensure()
    }

    fun unsubscribe(l: (FloatArray) -> Unit) {
        subs.remove(l)
        if (subs.isEmpty()) engine.stop()
    }

    fun ensure() {
        if (subs.isEmpty()) return
        if (!hasPermission()) {
            if (!asked) { asked = true; requestPermission() }
            onStateChanged?.invoke(false); return
        }
        val ok = engine.start()
        onStateChanged?.invoke(ok)
    }

    fun pause() = engine.stop()
    fun resume() = ensure()
}
