package com.volodymyrholovan.struna.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.util.Random
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Draws a guitar headstock: a lacquered wood face with grain, cream binding, a truss-rod
 * cover, bone nut, chrome posts and tuner buttons. Everything that never changes is
 * rendered once into a bitmap; strings, note badges and the turning arrow are drawn live.
 */
class Headstock(ctx: Context) {
    class Peg(
        val i: Int,
        val left: Boolean,
        val postX: Float, val postY: Float,
        val button: RectF,
        val badgeX: Float, val badgeY: Float, val r: Float,
        val nutX: Float,
    )

    var pegs: List<Peg> = emptyList(); private set
    private val dp = ctx.resources.displayMetrics.density
    private var key = ""
    private var bitmap: Bitmap? = null
    private var bmpTop = 0f
    private var nutY = 0f
    private var nutH = 0f
    private var viewH = 0f
    private var postShaders: List<Shader> = emptyList()
    private var bushingShaders: List<Shader> = emptyList()

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val woundDash = DashPathEffect(floatArrayOf(1.2f * ctx.resources.displayMetrics.density, 1.0f * ctx.resources.displayMetrics.density), 0f)
    private val tmpPath = Path()
    private val tmpRect = RectF()

    // ---------------------------------------------------------------- layout

    /** Recomputes geometry and the static bitmap only when something relevant changed. */
    fun layout(w: Int, h: Int, top: Float, notes: List<Int>, leftCount: Int, leftHanded: Boolean) {
        val k = "$w|$h|${top.toInt()}|${notes.size}|$leftCount|$leftHanded"
        if (k == key && bitmap != null) return
        key = k
        build(w.toFloat(), h.toFloat(), top, notes.size, leftCount.coerceIn(0, notes.size), leftHanded)
    }

    private fun ease(t: Float): Float {
        val e = (t / 0.42f).coerceIn(0f, 1f)
        return 1f - (1f - e) * (1f - e)
    }

    private fun build(w: Float, h: Float, top: Float, n: Int, left: Int, leftHanded: Boolean) {
        viewH = h
        val right = n - left
        val inline = right == 0
        val perSide = max(left, right).coerceAtLeast(1)
        val fbH = 26 * dp
        nutH = 7 * dp
        nutY = h - fbH

        val topHalf = min(w * 0.215f, 94 * dp)
        val nutHalf = topHalf * (if (n >= 7) 0.6f else 0.5f)
        val wide = topHalf * 1.12f
        val avail = nutY - top
        val areaH = min(avail, topHalf * 2f * 2.2f).coerceAtLeast(120 * dp)
        val bodyTop = nutY - areaH
        val cx = if (inline) w * 0.6f else w / 2f

        fun y(t: Float) = nutY - t * areaH
        fun leftX(t: Float): Float =
            if (inline) cx - (nutHalf + (wide - nutHalf) * ease(t))
            else cx - (nutHalf + (topHalf - nutHalf) * ease(t) + topHalf * 0.03f * t)
        fun rightX(t: Float): Float =
            if (inline) cx + nutHalf + nutHalf * 0.18f * ease(t)
            else cx + (nutHalf + (topHalf - nutHalf) * ease(t) + topHalf * 0.03f * t)

        // ---- body outline
        val body = Path()
        val tcL = 0.92f
        val tcR = if (inline) 0.80f else 0.92f
        body.moveTo(leftX(0f), nutY)
        val steps = 28
        for (s in 1..steps) { val t = tcL * s / steps; body.lineTo(leftX(t), y(t)) }
        val yP = bodyTop
        if (!inline) {
            val xl = leftX(tcL); val xr = rightX(tcR); val yC = y(tcL)
            val yD = bodyTop + areaH * 0.05f
            body.cubicTo(xl - 2 * dp, yC - (yC - yP) * 0.7f, xl + topHalf * 0.18f, yP, cx - topHalf * 0.42f, yP)
            body.cubicTo(cx - topHalf * 0.2f, yP, cx - topHalf * 0.08f, yD, cx, yD)
            body.cubicTo(cx + topHalf * 0.08f, yD, cx + topHalf * 0.2f, yP, cx + topHalf * 0.42f, yP)
            body.cubicTo(xr - topHalf * 0.18f, yP, xr + 2 * dp, yC - (yC - yP) * 0.7f, xr, yC)
        } else {
            val xl = leftX(tcL); val xr = rightX(tcR)
            body.cubicTo(xl - 2 * dp, yP - areaH * 0.03f, xr + nutHalf * 0.9f, yP - areaH * 0.02f, xr, y(tcR))
        }
        for (s in steps downTo 0) { val t = tcR * s / steps; body.lineTo(rightX(t), y(t)) }
        body.close()

        // ---- pegs
        val list = ArrayList<Peg>(n)
        val spacingT = if (perSide > 1) (0.86f - 0.30f) / (perSide - 1) else 0.3f
        val spacing = spacingT * areaH
        val r = min(spacing * 0.40f, 22 * dp).coerceAtLeast(12 * dp)
        val bw = r * 1.0f
        val bh = min(r * 1.6f, spacing * 0.84f)
        val stem = 8 * dp
        val nutSpan = nutHalf * 0.80f
        for (i in 0 until n) {
            val onLeft = i < left
            val m = if (onLeft) left else right
            val slot = if (onLeft) i else n - 1 - i
            val t = if (m == 1) 0.58f else 0.30f + (0.86f - 0.30f) * slot / (m - 1)
            val py = y(t)
            val nutX = cx - nutSpan + 2 * nutSpan * (if (n > 1) i.toFloat() / (n - 1) else 0.5f)
            val px: Float; val btn: RectF; val bx: Float
            if (onLeft) {
                val ex = leftX(t)
                px = if (inline) ex + 0.34f * (cx + nutHalf * 0.3f - ex) else ex + 0.30f * (cx - ex)
                val right0 = ex - stem
                btn = RectF(right0 - bw, py - bh / 2, right0, py + bh / 2)
                bx = btn.left - 7 * dp - r
            } else {
                val ex = rightX(t)
                px = ex - 0.30f * (ex - cx)
                val left0 = ex + stem
                btn = RectF(left0, py - bh / 2, left0 + bw, py + bh / 2)
                bx = btn.right + 7 * dp + r
            }
            list.add(Peg(i, onLeft, px, py, btn, bx, py, r, nutX))
        }

        // ---- left-handed: mirror everything horizontally
        val mirror = Matrix().apply { setScale(-1f, 1f, w / 2f, 0f) }
        val finalPegs = if (!leftHanded) list else list.map { pg ->
            val b = RectF(w - pg.button.right, pg.button.top, w - pg.button.left, pg.button.bottom)
            Peg(pg.i, !pg.left, w - pg.postX, pg.postY, b, w - pg.badgeX, pg.badgeY, pg.r, w - pg.nutX)
        }
        pegs = finalPegs
        postShaders = finalPegs.map {
            RadialGradient(it.postX - 1.5f * dp, it.postY - 1.5f * dp, 5.5f * dp,
                intArrayOf(0xFFFFFFFF.toInt(), 0xFFC9D0D6.toInt(), 0xFF6C757D.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        }
        bushingShaders = finalPegs.map {
            RadialGradient(it.postX, it.postY, 8 * dp,
                intArrayOf(0xFF9AA3AB.toInt(), 0xFF4A5259.toInt(), 0xFF22272C.toInt()), floatArrayOf(0.5f, 0.85f, 1f), Shader.TileMode.CLAMP)
        }

        // ---- static bitmap
        bmpTop = max(0f, bodyTop - 40 * dp)
        val bmp = Bitmap.createBitmap(w.toInt().coerceAtLeast(1), (h - bmpTop).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(0f, -bmpTop)
        if (leftHanded) c.concat(mirror)
        drawStatic(c, body, w, h, cx, bodyTop, areaH, topHalf, nutHalf, inline, list)
        if (leftHanded) c.concat(Matrix().apply { mirror.invert(this) })
        drawLogo(c, if (leftHanded) w - cx else cx, bodyTop, areaH, topHalf, nutHalf, inline, leftHanded, w)
        bitmap?.recycle()
        bitmap = bmp
    }

    // ---------------------------------------------------------------- static parts

    private fun drawStatic(
        c: Canvas, body: Path, w: Float, h: Float, cx: Float, bodyTop: Float, areaH: Float,
        topHalf: Float, nutHalf: Float, inline: Boolean, pegs: List<Peg>,
    ) {
        val bounds = RectF().also { body.computeBounds(it, true) }

        // Warm spotlight behind the headstock.
        p.reset(); p.isAntiAlias = true
        p.shader = RadialGradient(bounds.centerX(), bounds.centerY(), max(min(w / 2f, areaH / 2f + 36 * dp), 1f),
            intArrayOf(0x30FFD29A, 0x10FFD29A, 0x00FFD29A), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, bodyTop - 40 * dp, w, h, p)
        p.shader = null

        // Neck / fretboard below the nut.
        val fbL0 = cx - nutHalf * 1.02f; val fbR0 = cx + nutHalf * 1.02f
        val neck = Path().apply {
            moveTo(fbL0, nutY); lineTo(fbR0, nutY)
            lineTo(fbR0 + 2 * dp, h); lineTo(fbL0 - 2 * dp, h); close()
        }
        // Drop shadow of body and neck.
        p.color = 0xB0000000.toInt()
        p.maskFilter = BlurMaskFilter(16 * dp, BlurMaskFilter.Blur.NORMAL)
        c.save(); c.translate(3 * dp, 9 * dp); c.drawPath(body, p); c.drawPath(neck, p); c.restore()
        p.maskFilter = null

        p.shader = LinearGradient(fbL0, 0f, fbR0, 0f,
            intArrayOf(0xFF0E0907.toInt(), 0xFF2A1D15.toInt(), 0xFF1A120D.toInt(), 0xFF0E0907.toInt()),
            floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(neck, p)
        p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * dp; p.color = 0xFFE9DCBC.toInt()
        c.drawLine(fbL0, nutY, fbL0 - 2 * dp, h, p)
        c.drawLine(fbR0, nutY, fbR0 + 2 * dp, h, p)
        p.style = Paint.Style.FILL

        // Wood face.
        p.shader = LinearGradient(bounds.left, 0f, bounds.right, 0f,
            intArrayOf(0xFF2A160C.toInt(), 0xFF4F2C19.toInt(), 0xFF6E4227.toInt(), 0xFF5A341E.toInt(), 0xFF2A160C.toInt()),
            floatArrayOf(0f, 0.22f, 0.48f, 0.76f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(body, p)
        p.shader = null

        // Grain, flowing with the shape.
        c.save()
        c.clipPath(body)
        val rnd = Random(7)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        val grain = Path()
        for (g in 0 until 90) {
            val rel = rnd.nextFloat() * 2.2f - 1.1f
            val amp = (1.5f + rnd.nextFloat() * 5f) * dp
            val freq = 0.004f + rnd.nextFloat() * 0.012f
            val ph = rnd.nextFloat() * 6.28f
            grain.reset()
            val segs = 40
            for (s in 0..segs) {
                val t = s.toFloat() / segs
                val yy = nutY + 4 * dp - t * (areaH + 12 * dp)
                val half = nutHalf + ((if (inline) topHalf * 1.12f else topHalf) - nutHalf) * ease(t)
                val xx = cx + rel * half + amp * sin(yy * freq / dp * 2.6f + ph)
                if (s == 0) grain.moveTo(xx, yy) else grain.lineTo(xx, yy)
            }
            val dark = rnd.nextFloat() < 0.65f
            p.color = if (dark) Color.argb(40 + rnd.nextInt(60), 20, 8, 3) else Color.argb(14 + rnd.nextInt(26), 255, 214, 170)
            p.strokeWidth = (0.5f + rnd.nextFloat() * (if (rnd.nextFloat() < 0.12f) 5f else 1.6f)) * dp
            c.drawPath(grain, p)
        }
        // Inner vignette for depth.
        p.color = 0x8C000000.toInt()
        p.strokeWidth = 16 * dp
        p.maskFilter = BlurMaskFilter(9 * dp, BlurMaskFilter.Blur.NORMAL)
        c.drawPath(body, p)
        p.maskFilter = null
        // Lacquer gloss.
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(bounds.left, bounds.top, bounds.right, bounds.bottom,
            intArrayOf(0x30FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x1AFFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.32f, 0.58f, 0.66f, 0.78f), Shader.TileMode.CLAMP)
        c.drawPath(body, p)
        p.shader = null
        // Cream binding (inner half of a wide stroke).
        p.style = Paint.Style.STROKE
        p.strokeWidth = 5 * dp
        p.color = 0xFFEADBB8.toInt()
        c.drawPath(body, p)
        c.restore() // end of clip
        p.strokeWidth = 1.4f * dp
        p.color = 0xFF0C0604.toInt()
        c.drawPath(body, p)
        p.style = Paint.Style.FILL

        // Truss-rod cover (bell).
        if (!inline) {
            val yb = nutY - areaH * 0.045f
            val yt = nutY - areaH * 0.19f
            val wB = nutHalf * 0.40f
            val wT = nutHalf * 0.16f
            val bell = Path().apply {
                moveTo(cx - wT, yt + wT * 0.6f)
                quadTo(cx - wT, yt, cx, yt)
                quadTo(cx + wT, yt, cx + wT, yt + wT * 0.6f)
                cubicTo(cx + wT * 1.1f, yb - (yb - yt) * 0.45f, cx + wB, yb - (yb - yt) * 0.18f, cx + wB, yb - 3 * dp)
                quadTo(cx + wB, yb, cx + wB - 3 * dp, yb)
                lineTo(cx - wB + 3 * dp, yb)
                quadTo(cx - wB, yb, cx - wB, yb - 3 * dp)
                cubicTo(cx - wB, yb - (yb - yt) * 0.18f, cx - wT * 1.1f, yb - (yb - yt) * 0.45f, cx - wT, yt + wT * 0.6f)
                close()
            }
            p.color = 0x99000000.toInt()
            p.maskFilter = BlurMaskFilter(3 * dp, BlurMaskFilter.Blur.NORMAL)
            c.save(); c.translate(1 * dp, 2 * dp); c.drawPath(bell, p); c.restore()
            p.maskFilter = null
            p.shader = LinearGradient(cx - wB, 0f, cx + wB, 0f,
                intArrayOf(0xFF050505.toInt(), 0xFF1E1E1E.toInt(), 0xFF070707.toInt()), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
            c.drawPath(bell, p)
            p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * dp; p.color = 0xFFE6D6B0.toInt()
            c.drawPath(bell, p)
            p.style = Paint.Style.FILL
            for (sy in listOf(yt + (yb - yt) * 0.22f, yb - (yb - yt) * 0.16f)) {
                p.shader = RadialGradient(cx - 0.5f * dp, sy - 0.5f * dp, 2.2f * dp,
                    intArrayOf(0xFFFFFFFF.toInt(), 0xFF8A939B.toInt()), null, Shader.TileMode.CLAMP)
                c.drawCircle(cx, sy, 2 * dp, p)
                p.shader = null
            }
        }

        // Bone nut.
        val nl = cx - nutHalf * 1.04f; val nr = cx + nutHalf * 1.04f
        p.color = 0x80000000.toInt()
        c.drawRect(nl, nutY - nutH + 2 * dp, nr, nutY + 2.5f * dp, p)
        p.shader = LinearGradient(0f, nutY - nutH, 0f, nutY,
            intArrayOf(0xFFFBF6EA.toInt(), 0xFFE9DFC8.toInt(), 0xFFC9BC9E.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        tmpRect.set(nl, nutY - nutH, nr, nutY)
        c.drawRoundRect(tmpRect, 1.5f * dp, 1.5f * dp, p)
        p.shader = null

        // Tuner stems and buttons.
        for (pg in pegs) drawTuner(c, pg)
    }

    private fun drawTuner(c: Canvas, pg: Peg) {
        val b = pg.button
        val stemH = min(7 * dp, b.height() * 0.32f)
        // The shaft runs from the button to the edge of the headstock (8dp gap + 1dp overlap).
        val stemRect = if (pg.left) RectF(b.right - 2 * dp, pg.postY - stemH / 2, b.right + 9 * dp, pg.postY + stemH / 2)
        else RectF(b.left - 9 * dp, pg.postY - stemH / 2, b.left + 2 * dp, pg.postY + stemH / 2)
        // shadow
        p.color = 0x99000000.toInt()
        p.maskFilter = BlurMaskFilter(4 * dp, BlurMaskFilter.Blur.NORMAL)
        c.save(); c.translate(2 * dp, 4 * dp)
        c.drawRoundRect(stemRect, stemH / 2, stemH / 2, p)
        c.drawOval(b, p)
        c.restore()
        p.maskFilter = null
        // stem (chrome cylinder)
        p.shader = LinearGradient(0f, stemRect.top, 0f, stemRect.bottom,
            intArrayOf(0xFF7D868E.toInt(), 0xFFF4F6F8.toInt(), 0xFFA9B1B8.toInt(), 0xFF4E565D.toInt()),
            floatArrayOf(0f, 0.3f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(stemRect, stemH / 2, stemH / 2, p)
        // ferrule ring next to the button
        val fx = if (pg.left) b.right else b.left
        tmpRect.set(fx - 2.5f * dp, pg.postY - stemH * 0.85f, fx + 2.5f * dp, pg.postY + stemH * 0.85f)
        c.drawRoundRect(tmpRect, 1.5f * dp, 1.5f * dp, p)
        // button
        p.shader = LinearGradient(b.left, b.top, b.right, b.bottom,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFD5DADF.toInt(), 0xFF8B949C.toInt(), 0xFFDDE2E6.toInt(), 0xFF717A82.toInt()),
            floatArrayOf(0f, 0.28f, 0.55f, 0.78f, 1f), Shader.TileMode.CLAMP)
        c.drawOval(b, p)
        p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 1f * dp; p.color = 0xFF5B636A.toInt()
        c.drawOval(b, p)
        p.style = Paint.Style.FILL
        // specular highlight
        p.color = 0xAAFFFFFF.toInt()
        tmpRect.set(b.left + b.width() * 0.22f, b.top + b.height() * 0.12f, b.left + b.width() * 0.5f, b.top + b.height() * 0.42f)
        c.drawOval(tmpRect, p)
    }

    private fun drawLogo(c: Canvas, cx: Float, bodyTop: Float, areaH: Float, topHalf: Float, nutHalf: Float, inline: Boolean, leftHanded: Boolean, w: Float) {
        tp.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
        tp.textSize = topHalf * (if (inline) 0.30f else 0.22f)
        tp.setShadowLayer(1.5f * dp, 0f, 1f * dp, 0xCC000000.toInt())
        val text = "Струна"
        if (!inline) {
            val y = bodyTop + areaH * 0.05f + tp.textSize * 1.25f
            tp.shader = LinearGradient(0f, y - tp.textSize, 0f, y,
                intArrayOf(0xFFF6E3A6.toInt(), 0xFFD4AE5A.toInt(), 0xFF9C7429.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawText(text, cx, y, tp)
        } else {
            val x = if (leftHanded) cx - nutHalf * 0.55f else cx + nutHalf * 0.55f
            val y = nutY - areaH * 0.52f
            c.save()
            c.rotate(-90f, x, y)
            tp.shader = LinearGradient(0f, y - tp.textSize, 0f, y,
                intArrayOf(0xFFF6E3A6.toInt(), 0xFFD4AE5A.toInt(), 0xFF9C7429.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawText(text, x, y + tp.textSize * 0.35f, tp)
            c.restore()
        }
        tp.shader = null
        tp.clearShadowLayer()
    }

    // ---------------------------------------------------------------- live drawing

    /**
     * @param sel per string 0..1: how "selected" it is (animated).
     * @param tunedAmt per string 0..1: tuned mark animation progress.
     * @param pulse per string 0..1 progress of the "just tuned" ripple, or -1.
     * @param selColor fill of the selected note badge and the string glow.
     */
    fun draw(c: Canvas, notes: List<Int>, sel: FloatArray, tunedAmt: FloatArray, pulse: FloatArray, selColor: Int) {
        bitmap?.let { c.drawBitmap(it, 0f, bmpTop, null) }
        val stringTop = nutY - nutH * 0.6f

        p.reset(); p.isAntiAlias = true
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        for (pg in pegs) {
            val midi = notes.getOrElse(pg.i) { 52 }
            val sw = (3.6f - (midi - 28) * 0.06f).coerceIn(0.9f, 3.8f) * dp
            val s = sel.getOrElse(pg.i) { 0f }
            tmpPath.reset()
            tmpPath.moveTo(pg.nutX, viewH)
            tmpPath.lineTo(pg.nutX, stringTop)
            tmpPath.lineTo(pg.postX, pg.postY)
            p.color = 0x70000000
            p.strokeWidth = sw
            c.save(); c.translate(1.2f * dp, 2f * dp); c.drawPath(tmpPath, p); c.restore()
            if (s > 0.01f) {
                p.color = withAlpha(selColor, 0.33f * s)
                p.strokeWidth = sw + 10 * dp * s
                c.drawPath(tmpPath, p)
                p.color = withAlpha(selColor, 0.55f * s)
                p.strokeWidth = sw + 4 * dp * s
                c.drawPath(tmpPath, p)
            }
            val wound = midi <= 50
            p.strokeWidth = sw
            p.color = if (wound) 0xFFCDB07A.toInt() else 0xFFE9EDF0.toInt()
            c.drawPath(tmpPath, p)
            if (wound && sw > 1.6f * dp) {
                p.pathEffect = woundDash
                p.color = 0x66503A1A
                p.strokeWidth = sw * 0.9f
                p.strokeCap = Paint.Cap.BUTT
                c.drawPath(tmpPath, p)
                p.pathEffect = null
                p.strokeCap = Paint.Cap.ROUND
            }
            p.color = 0x55FFFFFF
            p.strokeWidth = sw * 0.3f
            c.drawPath(tmpPath, p)
        }

        // Posts with bushings.
        p.style = Paint.Style.FILL
        pegs.forEachIndexed { k, pg ->
            p.shader = bushingShaders.getOrNull(k)
            c.drawCircle(pg.postX, pg.postY, 8 * dp, p)
            p.shader = postShaders.getOrNull(k)
            c.drawCircle(pg.postX, pg.postY, 5 * dp, p)
            p.shader = null
            p.color = 0xFF2B3035.toInt()
            p.strokeWidth = 1.3f * dp
            p.style = Paint.Style.STROKE
            c.drawLine(pg.postX - 2.6f * dp, pg.postY - 1.2f * dp, pg.postX + 2.6f * dp, pg.postY + 1.2f * dp, p)
            p.style = Paint.Style.FILL
        }

        // Note badges.
        for (pg in pegs) {
            val s = sel.getOrElse(pg.i) { 0f }
            val ta = tunedAmt.getOrElse(pg.i) { 0f }
            val scale = 1f + 0.08f * s
            val r = pg.r * scale
            // ripple when the string has just been tuned
            val pp = pulse.getOrElse(pg.i) { -1f }
            if (pp in 0f..1f) {
                p.style = Paint.Style.STROKE
                p.strokeWidth = 3 * dp * (1 - pp)
                p.color = withAlpha(Theme.ACCENT, 0.8f * (1 - pp))
                c.drawCircle(pg.badgeX, pg.badgeY, r * (1f + 0.9f * easeOut(pp)), p)
                p.style = Paint.Style.FILL
            }
            p.color = 0x66000000
            c.drawCircle(pg.badgeX + 1 * dp, pg.badgeY + 2 * dp, r, p)
            p.shader = LinearGradient(0f, pg.badgeY - r, 0f, pg.badgeY + r, 0xFF2C3640.toInt(), 0xFF1A2027.toInt(), Shader.TileMode.CLAMP)
            c.drawCircle(pg.badgeX, pg.badgeY, r, p)
            p.shader = null
            if (s > 0.01f) {
                p.color = withAlpha(selColor, s)
                c.drawCircle(pg.badgeX, pg.badgeY, r, p)
            }
            p.style = Paint.Style.STROKE
            p.strokeWidth = (1.2f + 1.3f * ta) * dp
            p.color = blend(0xFF3D4955.toInt(), Theme.ACCENT, ta)
            c.drawCircle(pg.badgeX, pg.badgeY, r - p.strokeWidth / 2, p)
            p.style = Paint.Style.FILL
            tp.typeface = Typeface.DEFAULT_BOLD
            tp.textSize = r * 0.82f
            tp.color = blend(Theme.TEXT, Color.BLACK, s)
            c.drawText(com.volodymyrholovan.struna.music.Notes.name(notes[pg.i]), pg.badgeX, pg.badgeY + tp.textSize * 0.36f, tp)
            if (ta > 0.01f) {
                val ox = pg.badgeX + r * 0.72f * (if (pg.left) -1 else 1)
                val oy = pg.badgeY - r * 0.72f
                val cr = max(r * 0.36f, 6 * dp) * easeOutBack(ta)
                p.color = Theme.ACCENT
                c.drawCircle(ox, oy, cr, p)
                tp.color = Color.BLACK
                tp.textSize = cr * 1.3f
                c.drawText("✓", ox, oy + tp.textSize * 0.36f, tp)
            }
        }
    }

    companion object {
        fun withAlpha(color: Int, a: Float): Int = (((a.coerceIn(0f, 1f) * ((color ushr 24) and 0xFF)).toInt()) shl 24) or (color and 0x00FFFFFF)
        fun blend(a: Int, b: Int, t: Float): Int {
            val k = t.coerceIn(0f, 1f)
            fun ch(sh: Int) = (((a shr sh) and 0xFF) + (((b shr sh) and 0xFF) - ((a shr sh) and 0xFF)) * k).toInt()
            return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
        fun easeOut(t: Float): Float { val k = 1 - t.coerceIn(0f, 1f); return 1 - k * k * k }
        fun easeOutBack(t: Float): Float {
            val x = t.coerceIn(0f, 1f) - 1f
            return 1f + 2.70158f * x * x * x + 1.70158f * x * x
        }
    }
}
