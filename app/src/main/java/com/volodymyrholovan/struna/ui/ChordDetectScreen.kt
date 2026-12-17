package com.volodymyrholovan.struna.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import com.volodymyrholovan.struna.audio.AudioEngine
import com.volodymyrholovan.struna.audio.ChromaExtractor
import com.volodymyrholovan.struna.music.ChordMatcher
import com.volodymyrholovan.struna.music.Notes

/** Listens to any source (guitar, piano, voice, recording) and names the chord. */
class ChordDetectScreen(
    private val ctx: Context,
    private val mic: MicHub,
    private val openInLibrary: (Int, String) -> Unit,
) : Screen {
    private val chordName = ctx.label("—", 64f, Theme.TEXT, true).apply { gravity = Gravity.CENTER }
    private val chordTitle = ctx.label("Зіграй акорд на будь-якому інструменті", 15f, Theme.MUTED).apply { gravity = Gravity.CENTER }
    private val notesLbl = ctx.label("", 15f, Theme.TEXT).apply { gravity = Gravity.CENTER }
    private val alts = ctx.label("", 13f, Theme.MUTED).apply { gravity = Gravity.CENTER }
    private val chromaView = ChromaView(ctx)
    private val historyRow = ctx.hbox()
    private val showBtn = ctx.primaryButton("Як затиснути цей акорд") { current?.let { openInLibrary(it.root, it.quality.suffix) } }

    private val extractor = ChromaExtractor(AudioEngine.SAMPLE_RATE, AudioEngine.FRAME)
    private val smooth = DoubleArray(12)
    private var current: ChordMatcher.Match? = null
    private var pending: String? = null
    private var pendingCount = 0
    private var silentFrames = 0
    private val history = ArrayList<String>()
    private val listener: (FloatArray) -> Unit = { onFrame(it) }

    override val view: View = ctx.vbox().apply {
        setPadding(dpi(16), dpi(16), dpi(16), dpi(8))
        gravity = Gravity.CENTER_HORIZONTAL
        addView(ctx.label("Розпізнавання акордів", 18f, Theme.TEXT, true), lp(-2, -2))
        addView(View(ctx), lp(-1, 0, 0.6f))
        addView(chordName, lp())
        addView(chordTitle, lp())
        addView(notesLbl, lp().margins(t = dpi(10)))
        addView(alts, lp().margins(t = dpi(4)))
        addView(chromaView, lp(-1, dpi(120)).margins(t = dpi(16)))
        addView(showBtn, lp(-2, -2).margins(t = dpi(16)))
        addView(View(ctx), lp(-1, 0, 1f))
        addView(ctx.label("Останні акорди:", 12f, Theme.MUTED), lp())
        addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(historyRow) }, lp().margins(t = dpi(4)))
        addView(ctx.label("Працює з гітарою, піаніно, укулеле, голосом чи записом. Для кращого результату грай акорд чисто і без шумів.", 11f, Theme.MUTED).apply { gravity = Gravity.CENTER }, lp().margins(t = dpi(8)))
    }

    init { showBtn.visibility = View.INVISIBLE }

    override fun onShow() { mic.subscribe(listener) }
    override fun onHide() { mic.unsubscribe(listener) }

    private fun onFrame(frame: FloatArray) {
        val chroma = extractor.extract(frame)
        val bass = extractor.bassPc
        mic.post { handle(chroma, bass) }
    }

    private fun handle(chroma: DoubleArray?, bass: Int) {
        if (chroma == null) {
            silentFrames++
            for (i in 0 until 12) smooth[i] *= 0.8
            chromaView.values = smooth
            if (silentFrames == 25) chordTitle.animate().alpha(0.5f).setDuration(400).start()
            return
        }
        if (silentFrames >= 25) chordTitle.animate().alpha(1f).setDuration(200).start()
        silentFrames = 0
        val mx = chroma.maxOrNull() ?: 1.0
        for (i in 0 until 12) smooth[i] = smooth[i] * 0.55 + (chroma[i] / mx) * 0.45
        chromaView.values = smooth
        val matches = ChordMatcher.match(smooth, bass)
        val best = matches.firstOrNull() ?: return
        val active = ChordMatcher.activeNotes(smooth)
        notesLbl.text = "Чую ноти: " + active.joinToString("  ") { Notes.pcName(it) }
        if (best.score < 0.55 || active.size < 2) return
        val name = best.name
        if (name == pending) pendingCount++ else { pending = name; pendingCount = 1 }
        if (pendingCount >= 3 && current?.name != name) {
            current = best
            swapChord(name, best.quality.title)
            if (showBtn.visibility != View.VISIBLE) {
                showBtn.alpha = 0f; showBtn.translationY = dpOf(12f)
                showBtn.visibility = View.VISIBLE
                showBtn.animate().alpha(1f).translationY(0f).setDuration(300).start()
            }
            val others = matches.drop(1).map { it.name }.distinct().take(3)
            alts.text = "Можливо також: " + others.joinToString(", ")
            if (history.lastOrNull() != name) {
                history.add(name)
                if (history.size > 24) history.removeAt(0)
                historyRow.removeAllViews()
                history.asReversed().forEachIndexed { hi, h ->
                    historyRow.addView(ctx.pill(h) { _ ->
                        val m = ChordMatcher.match(smooth).firstOrNull()
                        val parts = parse(h)
                        if (parts != null) openInLibrary(parts.first, parts.second) else if (m != null) openInLibrary(m.root, m.quality.suffix)
                    }.apply {
                        if (hi == 0) { alpha = 0f; scaleX = 0.6f; scaleY = 0.6f; animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260)
                            .setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start() }
                    }, lp(-2, -2).margins(r = ctx.dpi(6)))
                }
            }
        }
    }

    private fun dpOf(v: Float) = ctx.dp(v)

    /** The old chord name slides out, the new one pops in. */
    private fun swapChord(name: String, title: String) {
        chordName.animate().cancel()
        chordName.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(110).withEndAction {
            chordName.text = name
            chordTitle.text = title
            chordName.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.4f)).start()
        }.start()
    }

    /** "F#m7/A" -> (6, "m7") */
    private fun parse(name: String): Pair<Int, String>? {
        val base = name.substringBefore('/')
        for (len in 2 downTo 1) {
            if (base.length < len) continue
            val r = base.substring(0, len)
            val pc = (0 until 12).firstOrNull { Notes.pcName(it) == r } ?: continue
            return pc to base.substring(len)
        }
        return null
    }
}

/** 12 bars showing how loud each pitch class is. */
class ChromaView(ctx: Context) : View(ctx) {
    var values: DoubleArray = DoubleArray(12); set(v) { field = v.clone(); invalidate() }
    private val shown = FloatArray(12)
    private var last = 0L
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = Theme.MUTED }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val bw = w / 12
        tp.textSize = context.dp(11f)
        val labelH = context.dp(16f)
        val mx = (values.maxOrNull() ?: 1.0).coerceAtLeast(0.2)
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0f, 0.05f)
        last = now
        var moving = false
        for (i in 0 until 12) {
            val target = (values[i] / mx).toFloat().coerceIn(0f, 1f)
            shown[i] += (target - shown[i]) * (1f - kotlin.math.exp(-12f * dt))
            if (kotlin.math.abs(target - shown[i]) > 0.003f) moving = true
        }
        if (moving) postInvalidateOnAnimation() else last = 0L
        for (i in 0 until 12) {
            val v = shown[i]
            val bh = (h - labelH) * v
            p.color = when {
                v > 0.5f -> Headstock.blend(Theme.WARN, Theme.ACCENT, ((v - 0.5f) / 0.15f).coerceIn(0f, 1f))
                else -> Headstock.blend(Theme.SURFACE2, Theme.WARN, ((v - 0.25f) / 0.2f).coerceIn(0f, 1f))
            }
            c.drawRoundRect(i * bw + bw * 0.15f, h - labelH - bh, (i + 1) * bw - bw * 0.15f, h - labelH,
                context.dp(4f), context.dp(4f), p)
            c.drawText(Notes.pcName(i), i * bw + bw / 2, h - context.dp(3f), tp)
        }
    }
}
