package com.volodymyrholovan.struna.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/** Line icons for the bottom bar, drawn in code so they stay crisp at any size. */
class NavIcon(context: Context, private val kind: Kind) : View(context) {
    enum class Kind { TUNER, LISTEN, CHORDS, METRONOME, SETTINGS }

    var color: Int = Theme.MUTED; set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height).toFloat()
        val ox = (width - s) / 2f; val oy = (height - s) / 2f
        c.save()
        c.translate(ox, oy)
        c.scale(s / 24f, s / 24f) // draw on a 24×24 grid
        p.color = color
        p.strokeWidth = 2f
        p.style = Paint.Style.STROKE
        when (kind) {
            Kind.TUNER -> {
                r.set(3f, 5f, 21f, 23f)
                c.drawArc(r, 200f, 140f, false, p)
                c.drawLine(12f, 14f, 15.5f, 7.5f, p)
                p.style = Paint.Style.FILL
                c.drawCircle(12f, 14f, 2f, p)
                c.drawCircle(12f, 19.5f, 1.2f, p)
            }
            Kind.LISTEN -> {
                val hs = floatArrayOf(5f, 10f, 16f, 10f, 5f)
                for (i in hs.indices) {
                    val x = 4f + i * 4f
                    c.drawLine(x, 12f - hs[i] / 2, x, 12f + hs[i] / 2, p)
                }
            }
            Kind.CHORDS -> {
                r.set(5f, 3f, 19f, 21f)
                c.drawRoundRect(r, 2f, 2f, p)
                p.strokeWidth = 1.4f
                for (x in listOf(9.67f, 14.33f)) c.drawLine(x, 3f, x, 21f, p)
                for (y in listOf(9f, 15f)) c.drawLine(5f, y, 19f, y, p)
                p.style = Paint.Style.FILL
                c.drawCircle(9.67f, 12f, 2f, p)
                c.drawCircle(14.33f, 18f, 2f, p)
            }
            Kind.METRONOME -> {
                path.reset()
                path.moveTo(9.5f, 3f); path.lineTo(14.5f, 3f); path.lineTo(19f, 21f); path.lineTo(5f, 21f); path.close()
                c.drawPath(path, p)
                c.drawLine(7f, 17f, 19.5f, 17f, p)
                c.drawLine(12f, 17f, 17.5f, 7f, p)
                p.style = Paint.Style.FILL
                c.drawCircle(17.5f, 7f, 1.6f, p)
            }
            Kind.SETTINGS -> {
                // Gear: ring plus eight teeth.
                p.strokeWidth = 2f
                c.drawCircle(12f, 12f, 3f, p)
                path.reset()
                val teeth = 8
                for (k in 0 until teeth * 2) {
                    val a = Math.PI * 2 * k / (teeth * 2) - Math.PI / 2
                    val rad = if (k % 2 == 0) 9.5f else 7.2f
                    val a1 = a - Math.PI / (teeth * 4)
                    val a2 = a + Math.PI / (teeth * 4)
                    val x1 = 12f + (rad * cos(a1)).toFloat(); val y1 = 12f + (rad * sin(a1)).toFloat()
                    val x2 = 12f + (rad * cos(a2)).toFloat(); val y2 = 12f + (rad * sin(a2)).toFloat()
                    if (k == 0) path.moveTo(x1, y1) else path.lineTo(x1, y1)
                    path.lineTo(x2, y2)
                }
                path.close()
                c.drawPath(path, p)
            }
        }
        c.restore()
    }
}
