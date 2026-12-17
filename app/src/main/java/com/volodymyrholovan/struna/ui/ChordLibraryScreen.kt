package com.volodymyrholovan.struna.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.volodymyrholovan.struna.Prefs
import com.volodymyrholovan.struna.audio.Synth
import com.volodymyrholovan.struna.music.ChordVoicer
import com.volodymyrholovan.struna.music.Chords
import com.volodymyrholovan.struna.music.Instrument
import com.volodymyrholovan.struna.music.Instruments
import com.volodymyrholovan.struna.music.Notes
import java.util.concurrent.Executors

class ChordLibraryScreen(private val ctx: Context, private val prefs: Prefs) : Screen {
    private var root = 0
    private var qIdx = 0
    private val rootChips = ArrayList<TextView>()
    private val qualityChips = ArrayList<TextView>()
    private val title = ctx.label("", 22f, Theme.TEXT, true)
    private val subtitle = ctx.label("", 13f, Theme.MUTED)
    private val grid = GridLayout(ctx).apply { columnCount = 2 }
    private val pool = Executors.newSingleThreadExecutor()
    private var generation = 0
    private val rootRow = ctx.hbox()
    private val qualityRow = ctx.hbox()

    override val view: View = ctx.vbox().apply {
        setPadding(dpi(12), dpi(10), dpi(12), 0)
        addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(rootRow) })
        addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(qualityRow) }, lp().margins(t = dpi(8)))
        addView(title, lp().margins(t = dpi(10)))
        addView(subtitle, lp())
        addView(ScrollView(ctx).apply { addView(grid, lp()) }, lp(-1, 0, 1f).margins(t = dpi(6)))
    }

    init { buildChips() }

    private fun buildChips() {
        rootRow.removeAllViews(); rootChips.clear()
        for (i in 0 until 12) {
            val chip = ctx.pill(Notes.pcName(i), i == root) { root = i; refresh() }
            rootChips.add(chip)
            rootRow.addView(chip, lp(-2, -2).margins(r = ctx.dpi(6)))
        }
        qualityRow.removeAllViews(); qualityChips.clear()
        Chords.QUALITIES.forEachIndexed { i, q ->
            val chip = ctx.pill(if (q.suffix.isEmpty()) "maj" else q.suffix, i == qIdx) { qIdx = i; refresh() }
            qualityChips.add(chip)
            qualityRow.addView(chip, lp(-2, -2).margins(r = ctx.dpi(6)))
        }
    }

    /** Opens a chord by root and suffix (used by the recogniser). */
    fun show(rootPc: Int, suffix: String) {
        root = rootPc
        qIdx = Chords.QUALITIES.indexOfFirst { it.suffix == suffix }.coerceAtLeast(0)
        refresh()
    }

    override fun onShow() {
        buildChips()
        refresh()
    }

    /** The instrument and tuning used for diagrams. */
    private fun chordSetup(): Pair<Instrument, List<Int>> {
        val inst = prefs.instrument
        val t = prefs.currentTuning(inst).notes
        return when {
            inst.chromatic || t.isEmpty() -> Instruments.GUITAR6 to Instruments.GUITAR6.defaultTuning.notes
            inst.id == Instruments.GUITAR12.id -> inst to t.chunked(2).map { it.min() }
            else -> inst to t
        }
    }

    private fun refresh() {
        rootChips.forEachIndexed { i, c -> styleChip(c, i == root) }
        qualityChips.forEachIndexed { i, c -> styleChip(c, i == qIdx) }
        val q = Chords.QUALITIES[qIdx]
        val (inst, tuning) = chordSetup()
        title.text = "${Chords.name(root, q)}  ·  ${q.title}"
        title.alpha = 0.3f; title.animate().alpha(1f).setDuration(220).start()
        val tones = q.intervals.joinToString(" – ") { Notes.pcName(root + it) }
        subtitle.text = "Ноти: $tones   ·   ${if (inst.id == Instruments.GUITAR12.id) "12-стр. (як 6-стр.)" else inst.name}: ${tuning.joinToString(" ") { Notes.name(it) }}\nТоркнись схеми, щоб почути акорд"
        grid.removeAllViews()
        val gen = ++generation
        val frets = if (inst.frets > 0) inst.frets else 15
        pool.execute {
            val vs = ChordVoicer.voicings(tuning, root, q, frets, limit = 12)
            view.post {
                if (gen != generation) return@post
                if (vs.isEmpty()) {
                    grid.addView(ctx.label("Для цього строю зручних аплікатур не знайдено", 14f, Theme.MUTED))
                    return@post
                }
                val cellW = (view.width - view.dpi(24)) / 2 - view.dpi(8)
                vs.forEachIndexed { i, v ->
                    val card = ctx.vbox().apply {
                        background = roundRect(Theme.SURFACE, dp(14f))
                        setPadding(dpi(8), dpi(6), dpi(8), dpi(8))
                        gravity = Gravity.CENTER_HORIZONTAL
                    }
                    val pos = if (v.minFret <= 1 && v.frets.any { it == 0 }) "відкритий" else "${v.minFret}-й лад"
                    card.addView(ctx.label("Варіант ${i + 1} · $pos", 12f, Theme.MUTED).apply { gravity = Gravity.CENTER }, lp())
                    val d = ChordDiagramView(ctx).apply {
                        this.tuning = tuning
                        rootPc = this@ChordLibraryScreen.root
                        leftHanded = prefs.leftHanded
                        voicing = v
                    }
                    card.addView(d, lp())
                    card.addView(ctx.label(v.label(), 12f, Theme.MUTED).apply { gravity = Gravity.CENTER }, lp())
                    card.setOnClickListener {
                        Synth.strum(v.frets.mapIndexed { s, f -> if (f < 0) -1 else tuning[s] + f })
                    }
                    val glp = GridLayout.LayoutParams().apply {
                        width = cellW.coerceAtLeast(view.dpi(140))
                        setMargins(view.dpi(4), view.dpi(4), view.dpi(4), view.dpi(4))
                    }
                    card.alpha = 0f
                    card.translationY = view.dpi(16).toFloat()
                    grid.addView(card, glp)
                    card.animate().alpha(1f).translationY(0f).setStartDelay(35L * i).setDuration(260)
                        .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                }
            }
        }
    }
}
