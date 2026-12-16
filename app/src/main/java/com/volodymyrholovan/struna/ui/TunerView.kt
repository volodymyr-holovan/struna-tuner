package com.volodymyrholovan.struna.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import com.volodymyrholovan.struna.music.Notes
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Draws the cents gauge and a headstock with tuning pegs. The active peg gets an animated
 * arrow showing which way to turn it (end-on view of the peg button).
 */
class TunerView(context: Context) : View(context) {
    // ---- state set by the screen ----
    var notes: List<Int> = emptyList(); set(v) { field = v; tuned = BooleanArray(v.size); requestLayout(); invalidate() }
    var leftPegs = 3
    var chromatic = false
    var selected = -1; set(v) { field = v; invalidate() }
    var autoMode = true
    var tuned = BooleanArray(0)
    var tolerance = 3.0
    var invertPegs = false
    var leftHanded = false
    var onPegTap: ((Int) -> Unit)? = null
    var onPegLongPress: ((Int) -> Unit)? = null

    private var targetCents: Double? = null
    private var shownCents = 0.0
    private var freq = 0.0
    private var heardMidi = -1
    private var lastSignal = 0L
    private var arrowPhase = 0f

    fun setReading(cents: Double?, frequency: Double, midi: Int) {
        if (cents != null) {
            targetCents = cents.coerceIn(-50.0, 50.0)
            freq = frequency
            heardMidi = midi
            lastSignal = System.currentTimeMillis()
        }
        invalidate()
    }

    fun clearReading() { targetCents = null; invalidate() }

    // ---- paints ----
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = Theme.TEXT }
    private val path = Path()
    private val rect = RectF()

    private data class Peg(val i: Int, val x: Float, val y: Float, val r: Float, val left: Boolean, val postX: Float, val postY: Float)
    private var pegs: List<Peg> = emptyList()
    private var nutY = 0f
    private var nutL = 0f
    private var nutR = 0f

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            hit(e)?.let { onPegTap?.invoke(it) }; return true
        }
        override fun onLongPress(e: MotionEvent) { hit(e)?.let { onPegLongPress?.invoke(it) } }
    })

    private fun hit(e: MotionEvent): Int? =
        pegs.minByOrNull { hypot(it.x - e.x, it.y - e.y) }?.takeIf { hypot(it.x - e.x, it.y - e.y) < it.r * 1.6f }?.i

    override fun onTouchEvent(event: MotionEvent): Boolean = gestures.onTouchEvent(event)

    private fun signalLive() = targetCents != null && System.currentTimeMillis() - lastSignal < 1500

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val live = signalLive()
        val tc = targetCents
        if (live && tc != null) shownCents += (tc - shownCents) * 0.22 else shownCents *= 0.9
        val meterH = if (chromatic || notes.isEmpty()) h * 0.9f else h * 0.44f
        drawMeter(c, w, meterH, live)
        if (!chromatic && notes.isNotEmpty()) drawHeadstock(c, w, meterH, h, live)
        arrowPhase += 4f
        if (abs((tc ?: 0.0) - shownCents) > 0.05 || live) postInvalidateOnAnimation()
    }

    private fun colorFor(cents: Double): Int {
        val a = abs(cents)
        return when {
            a <= tolerance -> Theme.ACCENT
            a <= 15 -> Theme.WARN
            else -> Theme.BAD
        }
    }

    private fun drawMeter(c: Canvas, w: Float, mh: Float, live: Boolean) {
        val cx = w / 2
        val radius = min(w * 0.42f, mh * 0.78f)
        val cy = mh * 0.12f + radius
        rect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        // Arc background and the green zone.
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = context.dp(10f)
        p.color = Theme.SURFACE2
        c.drawArc(rect, 210f, 120f, false, p)
        val zone = (tolerance / 50.0 * 60.0).toFloat()
        p.color = 0x552ED47A
        c.drawArc(rect, 270f - zone, zone * 2, false, p)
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
        // Needle
        val col = if (live) colorFor(shownCents) else Theme.MUTED
        val ang = Math.toRadians(270.0 + shownCents * 1.2)
        p.color = col
        p.strokeWidth = context.dp(4f)
        p.strokeCap = Paint.Cap.ROUND
        val nr = radius - context.dp(6f)
        val nr0 = radius * 0.56f
        c.drawLine(cx + (nr0 * cos(ang)).toFloat(), cy + (nr0 * sin(ang)).toFloat(),
            cx + (nr * cos(ang)).toFloat(), cy + (nr * sin(ang)).toFloat(), p)
        p.style = Paint.Style.FILL
        c.drawCircle(cx + (nr * cos(ang)).toFloat(), cy + (nr * sin(ang)).toFloat(), context.dp(7f), p)

        // Note name and readouts inside the arc.
        val noteMidi = when {
            !live -> -1
            chromatic || notes.isEmpty() -> heardMidi
            selected in notes.indices -> notes[selected]
            else -> heardMidi
        }
        tp.color = if (live) col else Theme.MUTED
        tp.typeface = Typeface.DEFAULT_BOLD
        tp.textSize = min(radius * 0.42f, context.dp(72f))
        val noteText = if (noteMidi >= 0) Notes.name(noteMidi) else if (selected in notes.indices) Notes.name(notes[selected]) else "—"
        c.drawText(noteText, cx, cy - radius * 0.12f, tp)
        tp.typeface = Typeface.DEFAULT
        tp.textSize = context.dp(14f)
        tp.color = Theme.MUTED
        val sub = if (live) String.format("%+.0f центів · %.1f Гц", shownCents, freq) else "Зіграй струну"
        c.drawText(sub, cx, cy + context.dp(14f), tp)
        if (noteMidi >= 0 && live) {
            tp.textSize = context.dp(12f)
            c.drawText(Notes.nameWithOctave(noteMidi), cx, cy - radius * 0.12f - min(radius * 0.42f, context.dp(72f)) - context.dp(4f), tp)
        }
        // Instruction line below the gauge
        tp.textSize = context.dp(19f)
        tp.typeface = Typeface.DEFAULT_BOLD
        val instr: String
        if (!live) {
            instr = if (autoMode) "Авто: тюнер сам визначить струну" else "Ручний режим: обрана струна"
            tp.color = Theme.MUTED
            tp.typeface = Typeface.DEFAULT
            tp.textSize = context.dp(15f)
        } else if (abs(shownCents) <= tolerance) {
            instr = "✓ Ідеально налаштовано"
            tp.color = Theme.ACCENT
        } else if (chromatic || notes.isEmpty()) {
            instr = if (shownCents < 0) "↑ Звук занизький" else "↓ Звук зависокий"
            tp.color = col
        } else {
            val tighten = shownCents < 0
            instr = if (tighten) "↑ Підтягни струну (занизько)" else "↓ Послаб струну (зависоко)"
            tp.color = col
        }
        c.drawText(instr, cx, cy + context.dp(48f), tp)
        if (live && !chromatic && notes.isNotEmpty() && abs(shownCents) > tolerance && selected in notes.indices) {
            val peg = pegs.firstOrNull { it.i == selected }
            if (peg != null) {
                val ccw = turnCcw(peg, shownCents < 0)
                tp.textSize = context.dp(14f)
                tp.typeface = Typeface.DEFAULT
                tp.color = Theme.TEXT
                c.drawText(if (ccw) "Крути кілок ⟲ проти годинникової стрілки" else "Крути кілок ⟳ за годинниковою стрілкою",
                    cx, cy + context.dp(72f), tp)
            }
        }
    }

    /** End-on view of the peg button: left-side pegs tighten counter-clockwise, right side clockwise. */
    private fun turnCcw(peg: Peg, tighten: Boolean): Boolean {
        var ccw = if (peg.left) tighten else !tighten
        if (invertPegs) ccw = !ccw
        return ccw
    }

    private fun drawHeadstock(c: Canvas, w: Float, top0: Float, h: Float, live: Boolean) {
        val n = notes.size
        val left = leftPegs.coerceIn(0, n)
        val right = n - left
        val top = top0 + context.dp(96f)
        val bottom = h - context.dp(8f)
        val perSide = max(left, right).coerceAtLeast(1)
        val inline = right == 0
        val areaH = bottom - top
        val spacing = areaH / (perSide + 0.6f)
        val r = min(spacing * 0.40f, context.dp(27f))
        val headW = if (inline) min(w * 0.36f, context.dp(150f)) else min(w * 0.40f, context.dp(170f))
        val cx = if (inline) w * 0.58f else w / 2
        val hl = cx - headW / 2; val hr = cx + headW / 2
        val nutW = headW * 0.62f
        nutY = bottom; nutL = cx - nutW / 2; nutR = cx + nutW / 2

        // Headstock shape.
        path.reset()
        path.moveTo(nutL, bottom)
        path.cubicTo(hl, bottom - areaH * 0.12f, hl, bottom - areaH * 0.25f, hl, bottom - areaH * 0.35f)
        path.lineTo(hl, top + context.dp(18f))
        path.quadTo(hl, top - context.dp(6f), cx, top - context.dp(10f))
        path.quadTo(hr, top - context.dp(6f), hr, top + context.dp(18f))
        path.lineTo(hr, bottom - areaH * 0.35f)
        path.cubicTo(hr, bottom - areaH * 0.25f, hr, bottom - areaH * 0.12f, nutR, bottom)
        path.close()
        p.style = Paint.Style.FILL
        p.color = Theme.WOOD
        c.drawPath(path, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = context.dp(2f)
        p.color = Theme.WOOD_DARK
        c.drawPath(path, p)
        // Nut
        p.style = Paint.Style.FILL
        p.color = 0xFFE8E0CC.toInt()
        c.drawRect(nutL, bottom - context.dp(5f), nutR, bottom, p)

        // Peg positions.
        val list = ArrayList<Peg>(n)
        for (i in 0 until n) {
            val onLeft = i < left
            val slot = if (onLeft) i else (n - 1 - i) // 0 = nearest the nut
            val y = bottom - spacing * (slot + 0.9f)
            val postX = if (onLeft) hl + headW * 0.2f else hr - headW * 0.2f
            val pegX = if (onLeft) hl - r - context.dp(16f) else hr + r + context.dp(16f)
            var px = pegX; var ppx = postX; var side = onLeft
            if (leftHanded) { px = w - pegX; ppx = w - postX; side = !onLeft }
            list.add(Peg(i, px, y, r, side, ppx, y))
        }
        if (leftHanded) { val t = w - nutL; nutL = w - nutR; nutR = t }
        pegs = list

        // Strings from nut to posts.
        for (pg in list) {
            val nx = nutL + (nutR - nutL) * ((pg.i + 0.5f) / n).let { if (leftHanded) 1 - it else it }
            p.color = if (pg.i == selected) Theme.ACCENT else 0xFFCFD6DC.toInt()
            p.strokeWidth = context.dp(if (pg.i == selected) 2.6f else 1.4f) * (1.4f - 0.6f * pg.i / max(1, n - 1))
            c.drawLine(nx, bottom, pg.postX, pg.postY, p)
        }
        // Posts, shafts and peg buttons.
        tp.typeface = Typeface.DEFAULT_BOLD
        for (pg in list) {
            p.style = Paint.Style.FILL
            p.color = 0xFFB8BEC4.toInt()
            val shaftEnd = if (pg.left) pg.x + pg.r else pg.x - pg.r
            p.strokeWidth = context.dp(5f)
            c.drawLine(shaftEnd, pg.y, pg.postX, pg.postY, p)
            c.drawCircle(pg.postX, pg.postY, context.dp(5f), p)

            val isSel = pg.i == selected
            val done = pg.i < tuned.size && tuned[pg.i]
            p.color = when {
                isSel && live && abs(shownCents) <= tolerance -> Theme.ACCENT
                isSel -> Theme.TEXT
                else -> Theme.SURFACE2
            }
            c.drawCircle(pg.x, pg.y, pg.r, p)
            if (done) {
                p.style = Paint.Style.STROKE
                p.strokeWidth = context.dp(3f)
                p.color = Theme.ACCENT
                c.drawCircle(pg.x, pg.y, pg.r - context.dp(1.5f), p)
                p.style = Paint.Style.FILL
            }
            tp.textSize = pg.r * 0.78f
            tp.color = if (isSel) Color.BLACK else Theme.TEXT
            c.drawText(Notes.name(notes[pg.i]), pg.x, pg.y + tp.textSize * 0.36f, tp)
            if (done && !isSel) {
                tp.textSize = pg.r * 0.55f
                tp.color = Theme.ACCENT
                c.drawText("✓", pg.x + (if (pg.left) -1 else 1) * (pg.r + context.dp(10f)), pg.y + tp.textSize * 0.35f, tp)
            }
            // Turning arrow
            if (isSel && live && abs(shownCents) > tolerance) drawTurnArrow(c, pg, turnCcw(pg, shownCents < 0), colorFor(shownCents))
        }
    }

    private fun drawTurnArrow(c: Canvas, pg: Peg, ccw: Boolean, color: Int) {
        val rr = pg.r + context.dp(9f)
        rect.set(pg.x - rr, pg.y - rr, pg.x + rr, pg.y + rr)
        val sweep = 250f
        val phase = (arrowPhase % 360f) * (if (ccw) -1 else 1)
        val start = phase
        p.style = Paint.Style.STROKE
        p.strokeWidth = context.dp(4f)
        p.strokeCap = Paint.Cap.ROUND
        p.color = color
        val s = if (ccw) -sweep else sweep
        c.drawArc(rect, start, s, false, p)
        // Arrowhead at the end of the arc.
        val endA = Math.toRadians((start + s).toDouble())
        val ex = pg.x + (rr * cos(endA)).toFloat()
        val ey = pg.y + (rr * sin(endA)).toFloat()
        // Tangent direction of travel.
        val dir = if (ccw) -1 else 1
        val tx = (-sin(endA) * dir).toFloat()
        val ty = (cos(endA) * dir).toFloat()
        val nx = -ty; val ny = tx
        val L = context.dp(11f)
        path.reset()
        path.moveTo(ex + tx * L, ey + ty * L)
        path.lineTo(ex + nx * L * 0.7f, ey + ny * L * 0.7f)
        path.lineTo(ex - nx * L * 0.7f, ey - ny * L * 0.7f)
        path.close()
        p.style = Paint.Style.FILL
        c.drawPath(path, p)
    }
}
