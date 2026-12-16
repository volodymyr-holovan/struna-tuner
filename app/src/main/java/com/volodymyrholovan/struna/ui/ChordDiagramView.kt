package com.volodymyrholovan.struna.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import com.volodymyrholovan.struna.music.Notes
import com.volodymyrholovan.struna.music.Voicing
import kotlin.math.max
import kotlin.math.min

/** Classic chord box: strings vertical (thickest on the left), frets horizontal, nut on top. */
class ChordDiagramView(context: Context) : View(context) {
    var voicing: Voicing? = null; set(v) { field = v; invalidate() }
    var tuning: List<Int> = emptyList()
    var rootPc: Int = 0
    var leftHanded = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * 1.25f).toInt())
    }

    override fun onDraw(c: Canvas) {
        val v = voicing ?: return
        val n = v.frets.size
        val w = width.toFloat(); val h = height.toFloat()
        val padL = w * 0.17f; val padR = w * 0.08f
        val top = h * 0.14f; val bottom = h * 0.86f
        val rows = 5
        val gridW = w - padL - padR
        val sx = if (n > 1) gridW / (n - 1) else 0f
        val fy = (bottom - top) / rows
        val startFret = if (v.maxFret <= rows) 1 else v.minFret
        fun xOf(s: Int): Float = padL + sx * (if (leftHanded) n - 1 - s else s)

        // Frets
        p.color = Theme.MUTED
        p.strokeWidth = 2f
        for (r in 0..rows) c.drawLine(padL, top + r * fy, padL + gridW, top + r * fy, p)
        if (startFret == 1) {
            p.strokeWidth = context.dp(4f); p.color = Theme.TEXT
            c.drawLine(padL, top, padL + gridW, top, p)
        } else {
            tp.color = Theme.MUTED; tp.textSize = fy * 0.42f; tp.typeface = Typeface.DEFAULT
            c.drawText("${startFret}", padL * 0.45f, top + fy * 0.62f, tp)
        }
        // Strings
        for (s in 0 until n) {
            p.color = 0xFFCFD6DC.toInt()
            p.strokeWidth = context.dp(1f) * (1.8f - 0.8f * s / max(1, n - 1))
            c.drawLine(xOf(s), top, xOf(s), bottom, p)
        }
        val dotR = min(sx * 0.38f, fy * 0.36f).coerceAtLeast(context.dp(5f))
        // Barre
        if (v.barreFret > 0 && v.barreFrom >= 0) {
            val y = top + (v.barreFret - startFret + 0.5f) * fy
            val x1 = min(xOf(v.barreFrom), xOf(v.barreTo)); val x2 = max(xOf(v.barreFrom), xOf(v.barreTo))
            rect.set(x1 - dotR, y - dotR, x2 + dotR, y + dotR)
            p.color = Theme.ACCENT; p.style = Paint.Style.FILL
            c.drawRoundRect(rect, dotR, dotR, p)
        }
        // Dots, open and muted markers
        tp.typeface = Typeface.DEFAULT_BOLD
        for (s in 0 until n) {
            val f = v.frets[s]
            val x = xOf(s)
            if (f < 0) {
                tp.color = Theme.BAD; tp.textSize = fy * 0.42f
                c.drawText("×", x, top - fy * 0.18f, tp)
            } else if (f == 0) {
                p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(1.6f); p.color = Theme.TEXT
                c.drawCircle(x, top - fy * 0.32f, dotR * 0.55f, p)
            } else {
                val y = top + (f - startFret + 0.5f) * fy
                val inBarre = v.barreFret == f && s in v.barreFrom..v.barreTo
                p.style = Paint.Style.FILL
                p.color = if ((tuning.getOrNull(s) ?: 0).plus(f) % 12 == rootPc) 0xFF1FA35C.toInt() else Theme.ACCENT
                if (!inBarre || v.fingers[s] != 1) c.drawCircle(x, y, dotR, p)
                if (v.fingers[s] > 0) {
                    tp.color = Color.BLACK; tp.textSize = dotR * 1.15f
                    c.drawText(v.fingers[s].toString(), x, y + tp.textSize * 0.36f, tp)
                }
            }
        }
        // Note names under each string
        tp.typeface = Typeface.DEFAULT
        tp.textSize = min(fy * 0.34f, sx * 0.7f).coerceAtLeast(context.dp(8f))
        for (s in 0 until n) {
            val f = v.frets[s]
            tp.color = if (f < 0) Theme.SURFACE2 else Theme.MUTED
            val txt = if (f < 0 || s >= tuning.size) "" else Notes.name(tuning[s] + f)
            c.drawText(txt, xOf(s), bottom + fy * 0.55f, tp)
        }
    }
}
