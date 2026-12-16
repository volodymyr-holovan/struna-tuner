package com.volodymyrholovan.struna.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

object Theme {
    const val BG = 0xFF101418.toInt()
    const val SURFACE = 0xFF1B2128.toInt()
    const val SURFACE2 = 0xFF252D36.toInt()
    const val TEXT = 0xFFF2F5F7.toInt()
    const val MUTED = 0xFF8C99A6.toInt()
    const val ACCENT = 0xFF2ED47A.toInt()
    const val WARN = 0xFFFFB020.toInt()
    const val BAD = 0xFFFF5A5F.toInt()
    const val WOOD = 0xFF6B4A2F.toInt()
    const val WOOD_DARK = 0xFF4A3220.toInt()
}

fun Context.dp(v: Float): Float = v * resources.displayMetrics.density
fun Context.dpi(v: Int): Int = (v * resources.displayMetrics.density).toInt()
fun View.dpi(v: Int): Int = context.dpi(v)
fun View.dp(v: Float): Float = context.dp(v)

fun roundRect(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

fun Context.label(text: String, size: Float = 15f, color: Int = Theme.TEXT, bold: Boolean = false): TextView =
    TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

/** A rounded, tappable pill button. */
fun Context.pill(text: String, selected: Boolean = false, onClick: (View) -> Unit): TextView =
    TextView(this).apply {
        this.text = text
        textSize = 14f
        gravity = Gravity.CENTER
        setPadding(dpi(14), dpi(9), dpi(14), dpi(9))
        styleChip(this, selected)
        isClickable = true
        setOnClickListener(onClick)
    }

fun styleChip(v: TextView, selected: Boolean) {
    val ctx = v.context
    val bg = roundRect(if (selected) Theme.ACCENT else Theme.SURFACE2, ctx.dp(20f))
    v.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, null)
    v.setTextColor(if (selected) Color.BLACK else Theme.TEXT)
    v.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
}

fun Context.primaryButton(text: String, onClick: (View) -> Unit): TextView =
    TextView(this).apply {
        this.text = text
        textSize = 16f
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.BLACK)
        setPadding(dpi(20), dpi(12), dpi(20), dpi(12))
        background = RippleDrawable(ColorStateList.valueOf(0x33000000), roundRect(Theme.ACCENT, dp(24f)), null)
        setOnClickListener(onClick)
    }

fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, weight: Float = 0f) =
    LinearLayout.LayoutParams(w, h, weight)

fun LinearLayout.LayoutParams.margins(l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) = apply { setMargins(l, t, r, b) }

fun Context.vbox(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.hbox(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

/** A screen shown in the main container. */
interface Screen {
    val view: View
    fun onShow() {}
    fun onHide() {}
}
