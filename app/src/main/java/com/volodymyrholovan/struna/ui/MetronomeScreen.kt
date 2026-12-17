package com.volodymyrholovan.struna.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.SeekBar
import com.volodymyrholovan.struna.Prefs
import com.volodymyrholovan.struna.audio.Metronome

class MetronomeScreen(private val ctx: Context, private val prefs: Prefs) : Screen {
    private val beatsView = BeatsView(ctx)
    private val metro = Metronome { b -> beatsView.active = b }
    private val bpmLbl = ctx.label("", 72f, Theme.TEXT, true).apply { gravity = Gravity.CENTER }
    private val tempoName = ctx.label("", 15f, Theme.MUTED).apply { gravity = Gravity.CENTER }
    private val seek = SeekBar(ctx).apply { max = 270 }
    private val startBtn = ctx.primaryButton("▶  Старт") { toggle() }
    private val sigRow = ctx.hbox().apply { gravity = Gravity.CENTER }
    private val taps = ArrayList<Long>()

    override val view: View = ctx.vbox().apply {
        setPadding(dpi(20), dpi(16), dpi(20), dpi(16))
        gravity = Gravity.CENTER_HORIZONTAL
        addView(ctx.label("Метроном", 18f, Theme.TEXT, true), lp(-2, -2))
        addView(View(ctx), lp(-1, 0, 1f))
        addView(beatsView, lp(-1, dpi(44)))
        addView(bpmLbl, lp().margins(t = dpi(12)))
        addView(ctx.label("ударів за хвилину", 13f, Theme.MUTED).apply { gravity = Gravity.CENTER }, lp())
        addView(tempoName, lp().margins(t = dpi(4)))
        val adj = ctx.hbox().apply { gravity = Gravity.CENTER }
        for (d in listOf(-5, -1, +1, +5)) adj.addView(ctx.pill(if (d > 0) "+$d" else "$d") { setBpm(metro.bpm + d) }, lp(-2, -2).margins(l = dpi(4), r = dpi(4)))
        addView(adj, lp().margins(t = dpi(14)))
        addView(seek, lp().margins(t = dpi(14)))
        addView(sigRow, lp().margins(t = dpi(14)))
        val bottom = ctx.hbox().apply { gravity = Gravity.CENTER }
        bottom.addView(ctx.pill("👆 Тап-темп") { tap() }, lp(-2, -2).margins(r = dpi(12)))
        bottom.addView(startBtn, lp(-2, -2))
        addView(bottom, lp().margins(t = dpi(20)))
        addView(View(ctx), lp(-1, 0, 1f))
    }

    init {
        metro.beatsPerBar = prefs.metronomeBeats
        setBpm(prefs.metronomeBpm)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) { if (fromUser) setBpm(p + 30) }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        buildSig()
    }

    private fun buildSig() {
        sigRow.removeAllViews()
        for (b in listOf(2, 3, 4, 5, 6, 7)) {
            sigRow.addView(ctx.pill("$b/4", b == metro.beatsPerBar) {
                metro.beatsPerBar = b; prefs.metronomeBeats = b; beatsView.count = b; buildSig()
            }, lp(-2, -2).margins(l = ctx.dpi(3), r = ctx.dpi(3)))
        }
        beatsView.count = metro.beatsPerBar
    }

    private fun setBpm(v: Int) {
        val b = v.coerceIn(30, 300)
        metro.bpm = b
        prefs.metronomeBpm = b
        bpmLbl.text = b.toString()
        seek.progress = b - 30
        tempoName.text = when {
            b < 60 -> "Largo — дуже повільно"
            b < 76 -> "Adagio — повільно"
            b < 108 -> "Andante / Moderato — помірно"
            b < 120 -> "Allegretto — жваво"
            b < 168 -> "Allegro — швидко"
            else -> "Presto — дуже швидко"
        }
    }

    private fun tap() {
        val now = System.currentTimeMillis()
        if (taps.isNotEmpty() && now - taps.last() > 2000) taps.clear()
        taps.add(now)
        if (taps.size > 6) taps.removeAt(0)
        if (taps.size >= 2) {
            val avg = (taps.last() - taps.first()).toDouble() / (taps.size - 1)
            setBpm((60000 / avg).toInt())
        }
    }

    private fun toggle() {
        if (metro.isRunning) { metro.stop(); startBtn.text = "▶  Старт"; beatsView.active = -1 }
        else { metro.start(); startBtn.text = "■  Стоп" }
    }

    override fun onHide() {
        if (metro.isRunning) toggle()
    }
}

class BeatsView(ctx: Context) : View(ctx) {
    var count = 4; set(v) { field = v; level = FloatArray(v); invalidate() }
    /** Each beat lights up and then glows down smoothly. */
    var active = -1
        set(v) {
            field = v
            if (v in level.indices) level[v] = 1f
            invalidate()
        }
    private var level = FloatArray(4)
    private var last = 0L
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0f, 0.05f)
        last = now
        val w = width.toFloat(); val h = height.toFloat()
        val r = minOf(h / 2.6f, w / (count * 3f))
        val gap = w / count
        var moving = false
        for (i in 0 until count) {
            val lv = level.getOrElse(i) { 0f }
            val base = if (i == 0) Theme.WARN else Theme.ACCENT
            val rr = (if (i == 0) r * 1.15f else r) * (1f + 0.22f * lv)
            if (lv > 0.01f) {
                p.color = Headstock.withAlpha(base, 0.25f * lv)
                c.drawCircle(gap * (i + 0.5f), h / 2, rr * 1.5f, p)
            }
            p.color = Headstock.blend(Theme.SURFACE2, base, lv)
            c.drawCircle(gap * (i + 0.5f), h / 2, rr, p)
            if (i in level.indices) {
                level[i] = (level[i] - dt / 0.35f).coerceAtLeast(0f)
                if (level[i] > 0f) moving = true
            }
        }
        if (moving) postInvalidateOnAnimation() else last = 0L
    }
}
