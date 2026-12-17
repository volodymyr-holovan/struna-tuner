package com.volodymyrholovan.struna.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import com.volodymyrholovan.struna.music.Notes
import com.volodymyrholovan.struna.ui.Headstock.Companion.blend
import com.volodymyrholovan.struna.ui.Headstock.Companion.withAlpha
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Cents gauge plus headstock. Every visual change is animated: the needle glides, colours
 * blend, texts cross-fade, the turning arrow and string highlight fade in and out, and a
 * tuned string gets a ripple and a check mark that pops in.
 */
class TunerView(context: Context) : View(context) {
    // ---- state set by the screen ----
    var notes: List<Int> = emptyList()
        set(v) {
            field = v
            tuned = BooleanArray(v.size)
            selAmt = FloatArray(v.size)
            tunedAmt = FloatArray(v.size)
            pulse = FloatArray(v.size) { -1f }
            requestLayout(); invalidate()
        }
    var leftPegs = 3
    var chromatic = false
    var selected = -1; set(v) { field = v; invalidate() }
    var autoMode = true; set(v) { field = v; invalidate() }
    var tuned = BooleanArray(0)
    var tolerance = 3.0
    var invertPegs = false
    var leftHanded = false
    var onPegTap: ((Int) -> Unit)? = null
    var onPegLongPress: ((Int) -> Unit)? = null

    // ---- reading ----
    private var targetCents = 0.0
    private var rawCents = 0.0
    private var freq = 0.0
    private var heardMidi = -1
    private var lastSignal = 0L

    // ---- animation state ----
    private var lastFrame = 0L
    private var needle = 0.0
    private var liveAmt = 0f
    private var inTuneAmt = 0f
    private var arrowAmt = 0f
    private var arrowPhase = 0f
    private var arrowCcw = true
    private var selAmt = FloatArray(0)
    private var tunedAmt = FloatArray(0)
    private var pulse = FloatArray(0)
    private val noteFade = TextFade()
    private val instrFade = TextFade()
    private val hintFade = TextFade()

    /** Keeps showing the last reading for this long after the sound stops. */
    private val holdMs = 900L

    fun setReading(cents: Double?, frequency: Double, midi: Int) {
        if (cents != null) {
            targetCents = cents.coerceIn(-50.0, 50.0)
            rawCents = cents
            freq = frequency
            heardMidi = midi
            lastSignal = System.currentTimeMillis()
        }
        invalidate()
    }

    fun clearReading() { lastSignal = 0; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = Theme.TEXT }
    private val path = Path()
    private val rect = RectF()
    private val headstock = Headstock(context)
    private val pegs: List<Headstock.Peg> get() = headstock.pegs

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean { hit(e)?.let { onPegTap?.invoke(it) }; return true }
        override fun onLongPress(e: MotionEvent) { hit(e)?.let { onPegLongPress?.invoke(it) } }
    })

    private fun hit(e: MotionEvent): Int? {
        val slop = context.dp(10f)
        return pegs.firstOrNull { pg ->
            hypot(pg.badgeX - e.x, pg.badgeY - e.y) < pg.r + slop ||
                (e.x in pg.button.left - slop..pg.button.right + slop && e.y in pg.button.top - slop..pg.button.bottom + slop)
        }?.i
    }

    override fun onTouchEvent(event: MotionEvent): Boolean = gestures.onTouchEvent(event)

    // ------------------------------------------------------------------ animation

    /** Frame-rate independent approach of [cur] towards [target] (rate = 1/seconds). */
    private fun approach(cur: Float, target: Float, rate: Float, dt: Float): Float =
        cur + (target - cur) * (1f - exp(-rate * dt))

    private fun stateColor(cents: Double): Int {
        val a = abs(cents)
        val tol = tolerance
        return when {
            a <= tol -> Theme.ACCENT
            a < tol + 6 -> blend(Theme.ACCENT, Theme.WARN, ((a - tol) / 6).toFloat())
            a < 15 -> Theme.WARN
            a < 26 -> blend(Theme.WARN, Theme.BAD, ((a - 15) / 11).toFloat())
            else -> Theme.BAD
        }
    }

    private fun isLive() = System.currentTimeMillis() - lastSignal < holdMs

    private fun step(): Boolean {
        val now = System.nanoTime()
        val dt = if (lastFrame == 0L) 0.016f else ((now - lastFrame) / 1e9f).coerceIn(0f, 0.05f)
        lastFrame = now
        val live = isLive()

        // Needle: follows the reading while live, drifts home once the sound is gone.
        val goal = if (live) targetCents else 0.0
        val rate = if (live) 14.0 else 3.0
        needle += (goal - needle) * (1 - exp(-rate * dt))

        liveAmt = approach(liveAmt, if (live) 1f else 0f, if (live) 10f else 4f, dt)
        val inTune = live && abs(needle) <= tolerance
        inTuneAmt = approach(inTuneAmt, if (inTune) 1f else 0f, 8f, dt)
        val wantArrow = live && !inTune && selected in notes.indices && !chromatic
        arrowAmt = approach(arrowAmt, if (wantArrow) 1f else 0f, 7f, dt)
        arrowPhase += dt * 200f

        var busy = false
        for (i in selAmt.indices) {
            val selTarget = if (i == selected) 1f else 0f
            selAmt[i] = approach(selAmt[i], selTarget, 10f, dt)
            if (abs(selAmt[i] - selTarget) > 0.004f) busy = true
            val t = i < tuned.size && tuned[i]
            if (t && tunedAmt[i] == 0f) pulse[i] = 0f
            tunedAmt[i] = if (t) (tunedAmt[i] + dt / 0.45f).coerceAtMost(1f)
            else approach(tunedAmt[i], 0f, 8f, dt).let { if (it < 0.004f) 0f else it }
            if (t && tunedAmt[i] < 1f || !t && tunedAmt[i] > 0f) busy = true
            if (pulse[i] >= 0f) { busy = true; pulse[i] += dt / 0.8f; if (pulse[i] > 1f) pulse[i] = -1f }
        }
        noteFade.step(dt); instrFade.step(dt); hintFade.step(dt)

        return busy || live ||
            abs(goal - needle) > 0.05 ||
            abs(liveAmt - (if (live) 1f else 0f)) > 0.004f ||
            abs(inTuneAmt - (if (inTune) 1f else 0f)) > 0.004f ||
            arrowAmt > 0.004f ||
            noteFade.busy || instrFade.busy || hintFade.busy
    }

    override fun onDraw(c: Canvas) {
        val animating = step()
        val w = width.toFloat(); val h = height.toFloat()
        val meterH = if (chromatic || notes.isEmpty()) h * 0.9f else h * 0.44f
        val textBottom = drawMeter(c, w, meterH)
        if (!chromatic && notes.isNotEmpty()) drawHeadstock(c, textBottom + context.dp(34f))
        if (animating) postInvalidateOnAnimation() else lastFrame = 0L
    }

    // ------------------------------------------------------------------ gauge

    private fun drawMeter(c: Canvas, w: Float, mh: Float): Float {
        val cx = w / 2
        val radius = min(w * 0.42f, mh * 0.78f)
        val cy = mh * 0.12f + radius
        rect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        val live = liveAmt
        val col = blend(Theme.MUTED, stateColor(needle), live)

        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = context.dp(10f)
        p.color = Theme.SURFACE2
        c.drawArc(rect, 210f, 120f, false, p)
        val zone = (tolerance / 50.0 * 60.0).toFloat()
        // The green zone brightens as the string comes into tune.
        p.color = withAlpha(Theme.ACCENT, 0.33f + 0.67f * inTuneAmt)
        c.drawArc(rect, 270f - zone, zone * 2, false, p)
        if (inTuneAmt > 0.01f) {
            p.strokeWidth = context.dp(22f)
            p.color = withAlpha(Theme.ACCENT, 0.18f * inTuneAmt)
            c.drawArc(rect, 270f - zone - 2f, zone * 2 + 4f, false, p)
        }
        // Ticks
        p.strokeCap = Paint.Cap.BUTT
        for (k in -50..50 step 5) {
            val ang = Math.toRadians(270.0 + k * 1.2)
            val long = k % 25 == 0
            val r1 = radius - context.dp(if (long) 26f else 18f)
            val r2 = radius - context.dp(12f)
            p.strokeWidth = context.dp(if (long) 2.5f else 1.2f)
            p.color = if (k == 0) Theme.ACCENT else Theme.MUTED
            c.drawLine(cx + (r1 * cos(ang)).toFloat(), cy + (r1 * sin(ang)).toFloat(),
                cx + (r2 * cos(ang)).toFloat(), cy + (r2 * sin(ang)).toFloat(), p)
        }
        tp.textSize = context.dp(12f); tp.color = Theme.MUTED; tp.typeface = Typeface.DEFAULT
        for ((k, s) in listOf(-50 to "-50", -25 to "-25", 25 to "+25", 50 to "+50")) {
            val ang = Math.toRadians(270.0 + k * 1.2)
            val r = radius - context.dp(40f)
            c.drawText(s, cx + (r * cos(ang)).toFloat(), cy + (r * sin(ang)).toFloat() + context.dp(4f), tp)
        }
        // Needle with a soft glow.
        val ang = Math.toRadians(270.0 + needle * 1.2)
        val nr = radius - context.dp(6f)
        val nr0 = radius * 0.56f
        val x0 = cx + (nr0 * cos(ang)).toFloat(); val y0 = cy + (nr0 * sin(ang)).toFloat()
        val x1 = cx + (nr * cos(ang)).toFloat(); val y1 = cy + (nr * sin(ang)).toFloat()
        p.strokeCap = Paint.Cap.ROUND
        p.color = withAlpha(col, 0.25f * live)
        p.strokeWidth = context.dp(12f)
        c.drawLine(x0, y0, x1, y1, p)
        p.color = col
        p.strokeWidth = context.dp(4f)
        c.drawLine(x0, y0, x1, y1, p)
        p.style = Paint.Style.FILL
        c.drawCircle(x1, y1, context.dp(7f), p)

        // Big note in the middle.
        val noteMidi = when {
            chromatic || notes.isEmpty() -> heardMidi
            selected in notes.indices -> notes[selected]
            else -> heardMidi
        }
        noteFade.set(if (noteMidi >= 0) Notes.name(noteMidi) else "—")
        val big = min(radius * 0.42f, context.dp(72f))
        val noteY = cy - radius * 0.12f
        tp.typeface = Typeface.DEFAULT_BOLD
        // In tune: the note glows softly instead of a hard highlight.
        if (inTuneAmt > 0.01f) tp.setShadowLayer(context.dp(18f) * inTuneAmt, 0f, 0f, withAlpha(Theme.ACCENT, 0.9f * inTuneAmt))
        noteFade.draw { text, a, enter ->
            tp.textSize = big * (0.85f + 0.15f * enter) * (1f + 0.06f * inTuneAmt)
            tp.color = withAlpha(col, a)
            c.drawText(text, cx, noteY, tp)
        }
        tp.clearShadowLayer()
        // Octave label and readout fade with the signal.
        tp.typeface = Typeface.DEFAULT
        if (noteMidi >= 0 && live > 0.01f) {
            tp.textSize = context.dp(12f)
            tp.color = withAlpha(Theme.MUTED, live)
            c.drawText(Notes.nameWithOctave(noteMidi), cx, noteY - big - context.dp(4f), tp)
        }
        tp.textSize = context.dp(14f)
        tp.color = withAlpha(Theme.MUTED, live)
        val shown = if (abs(rawCents) > 50) rawCents else needle
        c.drawText(String.format("%+.0f центів · %.1f Гц", shown, freq), cx, cy + context.dp(14f), tp)
        tp.color = withAlpha(Theme.MUTED, 1f - live)
        c.drawText("Зіграй струну — можна тихо", cx, cy + context.dp(14f), tp)

        // Instruction line.
        val liveNow = isLive()
        val inTuneNow = liveNow && abs(needle) <= tolerance
        val instr = when {
            !liveNow -> if (autoMode || chromatic || notes.isEmpty()) "Авто: тюнер сам визначить струну" else "Ручний режим: обрана струна"
            inTuneNow -> "✓ Ідеально налаштовано"
            chromatic || notes.isEmpty() -> if (needle < 0) "↑ Звук занизький" else "↓ Звук зависокий"
            needle < 0 -> "↑ Підтягни струну (занизько)"
            else -> "↓ Послаб струну (зависоко)"
        }
        instrFade.set(instr)
        instrFade.draw { text, a, _ ->
            val idle = text.startsWith("Авто") || text.startsWith("Ручний")
            val tc = when {
                idle -> Theme.MUTED
                text.startsWith("✓") -> Theme.ACCENT
                else -> stateColor(needle)
            }
            tp.typeface = if (idle) Typeface.DEFAULT else Typeface.DEFAULT_BOLD
            tp.textSize = context.dp(if (idle) 15f else 19f)
            tp.color = withAlpha(tc, a)
            c.drawText(text, cx, cy + context.dp(48f), tp)
        }
        // How to turn the peg.
        var hint = ""
        if (liveNow && !inTuneNow && !chromatic && notes.isNotEmpty()) {
            pegs.firstOrNull { it.i == selected }?.let { peg ->
                arrowCcw = turnCcw(peg, needle < 0)
                hint = if (arrowCcw) "Крути кілок ⟲ проти годинникової стрілки" else "Крути кілок ⟳ за годинниковою стрілкою"
            }
        }
        hintFade.set(hint)
        tp.typeface = Typeface.DEFAULT
        hintFade.draw { text, a, _ ->
            tp.textSize = context.dp(14f)
            tp.color = withAlpha(Theme.TEXT, a)
            c.drawText(text, cx, cy + context.dp(72f), tp)
        }
        return cy + context.dp(76f)
    }

    /** End-on view of the peg button: left-side pegs tighten counter-clockwise, right side clockwise. */
    private fun turnCcw(peg: Headstock.Peg, tighten: Boolean): Boolean {
        var ccw = if (peg.left) tighten else !tighten
        if (invertPegs) ccw = !ccw
        return ccw
    }

    // ------------------------------------------------------------------ headstock

    private fun drawHeadstock(c: Canvas, top: Float) {
        headstock.layout(width, height, top, notes, leftPegs, leftHanded)
        val selColor = blend(Theme.TEXT, stateColor(needle), liveAmt)
        headstock.draw(c, notes, selAmt, tunedAmt, pulse, selColor)
        if (arrowAmt > 0.01f) pegs.firstOrNull { it.i == selected }?.let {
            drawTurnArrow(c, it, arrowCcw, stateColor(needle), arrowAmt)
        }
    }

    /** Animated curved arrow around the tuner button (an oval, seen end-on). */
    private fun drawTurnArrow(c: Canvas, pg: Headstock.Peg, ccw: Boolean, color: Int, alpha: Float) {
        val pad = context.dp(8f) * (0.6f + 0.4f * alpha)
        rect.set(pg.button.left - pad, pg.button.top - pad, pg.button.right + pad, pg.button.bottom + pad)
        val a = rect.width() / 2; val b = rect.height() / 2
        val ox = rect.centerX(); val oy = rect.centerY()
        val sweep = 250f * (0.4f + 0.6f * alpha)
        val start = (arrowPhase % 360f) * (if (ccw) -1 else 1)
        val s = if (ccw) -sweep else sweep
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = context.dp(7f)
        p.color = withAlpha(0xFF000000.toInt(), 0.6f * alpha)
        c.drawArc(rect, start, s, false, p)
        p.strokeWidth = context.dp(4f)
        p.color = withAlpha(color, alpha)
        c.drawArc(rect, start, s, false, p)
        val endA = Math.toRadians((start + s).toDouble())
        val ex = ox + (a * cos(endA)).toFloat()
        val ey = oy + (b * sin(endA)).toFloat()
        val dir = if (ccw) -1f else 1f
        var tx = (-a * sin(endA)).toFloat() * dir
        var ty = (b * cos(endA)).toFloat() * dir
        val len = hypot(tx, ty).coerceAtLeast(0.001f)
        tx /= len; ty /= len
        val nx = -ty; val ny = tx
        val l = context.dp(12f)
        path.reset()
        path.moveTo(ex + tx * l, ey + ty * l)
        path.lineTo(ex + nx * l * 0.75f, ey + ny * l * 0.75f)
        path.lineTo(ex - nx * l * 0.75f, ey - ny * l * 0.75f)
        path.close()
        p.style = Paint.Style.FILL
        c.drawPath(path, p)
    }
}

/** Cross-fades between the previous and the current text. */
class TextFade(private val seconds: Float = 0.28f) {
    private var cur = ""
    private var prev = ""
    private var t = 1f
    val busy get() = t < 1f

    fun set(text: String) {
        if (text == cur) return
        prev = if (t < 0.5f) prev else cur
        cur = text
        t = 0f
    }

    fun step(dt: Float) { if (t < 1f) t = (t + dt / seconds).coerceAtMost(1f) }

    /** block(text, alpha, enterProgress) */
    fun draw(block: (String, Float, Float) -> Unit) {
        val e = Headstock.easeOut(t)
        if (t < 1f && prev.isNotEmpty()) block(prev, 1f - e, 1f)
        if (cur.isNotEmpty()) block(cur, e, e)
    }
}
