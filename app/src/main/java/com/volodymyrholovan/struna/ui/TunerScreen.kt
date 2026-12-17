package com.volodymyrholovan.struna.ui

import android.app.AlertDialog
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.TextView
import com.volodymyrholovan.struna.Prefs
import com.volodymyrholovan.struna.audio.PitchDetector
import com.volodymyrholovan.struna.audio.Synth
import com.volodymyrholovan.struna.music.Instrument
import com.volodymyrholovan.struna.music.Instruments
import com.volodymyrholovan.struna.music.Notes
import com.volodymyrholovan.struna.music.Tuning
import kotlin.math.abs
import kotlin.math.roundToInt

class TunerScreen(private val ctx: Context, private val prefs: Prefs, private val mic: MicHub) : Screen {
    private val tuner = TunerView(ctx)
    private val instBtn = ctx.pill("") { pickInstrument() }
    private val tuningBtn = ctx.pill("") { pickTuning() }
    private val autoBtn = ctx.pill("АВТО", true) { toggleAuto() }
    private val hint = ctx.label("", 12f, Theme.MUTED).apply { gravity = Gravity.CENTER }
    private var inst: Instrument = prefs.instrument
    private var tuning: Tuning = prefs.currentTuning(inst)
    private var auto = true

    private val detector = PitchDetector(com.volodymyrholovan.struna.audio.AudioEngine.SAMPLE_RATE, 4096)
    /** Longer window for very low strings (5/6-string bass). */
    private val detectorLow = PitchDetector(com.volodymyrholovan.struna.audio.AudioEngine.SAMPLE_RATE, 8192)
    /** Running estimate of the background noise level (RMS), so quiet playing still registers. */
    private var noiseRms = 0.0003
    private var misses = 0
    private val history = ArrayDeque<Double>()
    private var inTuneSince = 0L
    private var candidate = -1
    private var candidateCount = 0
    private val listener: (FloatArray) -> Unit = { onFrame(it) }

    override val view: View = ctx.vbox().apply {
        setPadding(dpi(12), dpi(10), dpi(12), dpi(4))
        val row = ctx.hbox()
        row.addView(instBtn, lp(0, -2, 1f).margins(r = dpi(6)))
        row.addView(autoBtn, lp(-2, -2))
        addView(row, lp())
        addView(tuningBtn, lp().margins(t = dpi(8)))
        addView(tuner, lp(-1, 0, 1f).margins(t = dpi(4)))
        addView(hint, lp().margins(b = dpi(4)))
    }

    init {
        tuner.onPegTap = { i ->
            auto = false
            tuner.selected = i
            refreshAuto()
        }
        tuner.onPegLongPress = { i -> Synth.playNote(tuning.notes[i]) }
        applyInstrument()
    }

    private fun applyInstrument() {
        tuning = prefs.currentTuning(inst)
        instBtn.text = "🎸 " + inst.name
        tuningBtn.text = if (inst.chromatic) "Визначає будь-яку ноту" else "${tuning.name}:  ${tuning.label}  ▾"
        tuningBtn.isEnabled = !inst.chromatic
        tuner.chromatic = inst.chromatic
        tuner.leftPegs = inst.leftPegs
        tuner.notes = tuning.notes
        tuner.selected = if (tuning.notes.isEmpty()) -1 else 0
        tuner.tolerance = prefs.tolerance.toDouble()
        tuner.invertPegs = prefs.invertPegs
        tuner.leftHanded = prefs.leftHanded
        autoBtn.visibility = if (inst.chromatic) View.GONE else View.VISIBLE
        refreshAuto()
    }

    private fun refreshAuto() {
        tuner.autoMode = auto
        autoBtn.text = if (auto) "АВТО" else "РУЧНИЙ"
        styleChip(autoBtn, auto)
        hint.text = if (inst.chromatic) "Тюнер показує найближчу ноту — підходить для будь-якого інструмента"
        else "Торкнись кілка — обрати струну · Утримуй — почути еталонний звук\nНапрям обертання показано, дивлячись на торець кілка"
    }

    private fun toggleAuto() { auto = !auto; refreshAuto() }

    override fun onShow() {
        inst = prefs.instrument
        applyInstrument()
        mic.subscribe(listener)
    }

    /** Shows a fake reading (used for screenshots and the in-app demo). */
    fun demo(stringIndex: Int, cents: Double) {
        if (stringIndex !in tuning.notes.indices) return
        auto = false; refreshAuto()
        tuner.selected = stringIndex
        val f = Notes.freq(tuning.notes[stringIndex]) * Math.pow(2.0, cents / 1200)
        val r = object : Runnable {
            var n = 0
            override fun run() { tuner.setReading(cents, f, tuning.notes[stringIndex]); if (++n < 400) view.postDelayed(this, 50) }
        }
        view.post(r)
    }

    override fun onHide() { mic.unsubscribe(listener) }

    /** Called on the audio thread. */
    private fun onFrame(frame: FloatArray) {
        val lowest = tuning.notes.minOrNull()
        val lowF = if (lowest != null) Notes.freq(lowest) else 27.0
        // Longer window for low strings: more periods per frame = steadier, more exact reading.
        val det = if (lowF < 110) detectorLow else detector
        det.minFreq = (lowF * 0.6).coerceAtLeast(20.0)
        det.maxFreq = if (tuning.notes.isEmpty()) 2000.0 else (Notes.freq(tuning.notes.max()) * 1.6).coerceAtMost(2000.0)
        val r = det.detect(frame)
        mic.post { onResult(r) }
    }

    private fun onResult(r: PitchDetector.Result?) {
        val gate = maxOf(noiseRms * 1.8, 0.00012)
        val pitched = r != null && r.rms > gate &&
            (r.clarity >= 0.80 || (r.clarity >= 0.62 && r.rms > noiseRms * 4))
        if (!pitched) {
            // Learn the background level from frames without a clear pitch.
            if (r != null) noiseRms = (noiseRms * 0.92 + r.rms * 0.08).coerceIn(0.00005, 0.02)
            else noiseRms *= 0.98
            if (++misses > 2) history.clear()
            return
        }
        misses = 0
        val fr = r!!.freq
        // A new note (or another string): start a fresh median so the needle reacts at once.
        if (history.isNotEmpty()) {
            val med = history.sorted()[history.size / 2]
            if (abs(1200 * Math.log(fr / med) / Math.log(2.0)) > 80) history.clear()
        }
        history.addLast(fr)
        while (history.size > 5) history.removeFirst()
        handlePitch(history.sorted()[history.size / 2])
    }

    private fun handlePitch(f: Double) {
        if (inst.chromatic || tuning.notes.isEmpty()) {
            val m = Notes.nearestMidi(f)
            tuner.setReading(Notes.cents(f, m), f, m)
            return
        }
        val midi = Notes.midiOf(f)
        if (auto) {
            // Nearest string, also trying one octave up/down (phone mics often miss the
            // fundamental of low strings), with a small penalty for the octave jump.
            var best = -1; var bestCost = Double.MAX_VALUE
            for (i in tuning.notes.indices) for (shift in intArrayOf(0, -12, 12)) {
                val cost = abs(tuning.notes[i] - (midi + shift)) + if (shift == 0) 0.0 else 0.8
                if (cost < bestCost) { bestCost = cost; best = i }
            }
            if (best < 0 || bestCost > 3.5) return
            // Hysteresis: change string only after a few consistent frames.
            if (best != tuner.selected) {
                if (best == candidate) candidateCount++ else { candidate = best; candidateCount = 1 }
                if (candidateCount >= 3 || tuner.selected !in tuning.notes.indices) { tuner.selected = best; candidateCount = 0 }
            }
        }
        val idx = tuner.selected.takeIf { it in tuning.notes.indices } ?: return
        val target = tuning.notes[idx]
        var cents = Notes.cents(f, target)
        // Octave errors: fold into range if the reading sits an octave off.
        while (cents > 600) cents -= 1200
        while (cents < -600) cents += 1200
        tuner.setReading(cents, f, target)
        val now = System.currentTimeMillis()
        if (abs(cents) <= prefs.tolerance) {
            if (inTuneSince == 0L) inTuneSince = now
            if (now - inTuneSince > 450 && idx < tuner.tuned.size && !tuner.tuned[idx]) {
                tuner.tuned[idx] = true
                buzz()
            }
        } else inTuneSince = 0L
    }

    private fun buzz() {
        if (!prefs.vibrate) return
        val vib = if (Build.VERSION.SDK_INT >= 31)
            (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        else @Suppress("DEPRECATION") ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        vib.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun pickInstrument() {
        val names = Instruments.ALL.map { it.name }.toTypedArray()
        AlertDialog.Builder(ctx)
            .setTitle("Інструмент")
            .setSingleChoiceItems(names, Instruments.ALL.indexOf(inst)) { d, which ->
                inst = Instruments.ALL[which]
                prefs.instrumentId = inst.id
                applyInstrument()
                d.dismiss()
            }.show()
    }

    private fun pickTuning() {
        if (inst.chromatic) return
        val customs = prefs.customTunings(inst)
        val items = inst.tunings.map { "${it.name}  —  ${it.label}" } +
            customs.map { "★ ${it.name}  —  ${it.label}" } + listOf("＋ Створити власний стрій…")
        val curKey = prefs.tuningKey(inst)
        val checked = if (curKey.startsWith("c:")) inst.tunings.size + (curKey.substring(2).toIntOrNull() ?: 0)
        else curKey.substring(2).toIntOrNull() ?: 0
        AlertDialog.Builder(ctx)
            .setTitle("Стрій — ${inst.name}")
            .setSingleChoiceItems(items.toTypedArray(), checked) { d, which ->
                d.dismiss()
                when {
                    which < inst.tunings.size -> prefs.setTuningKey(inst, "p:$which")
                    which < inst.tunings.size + customs.size -> {
                        val ci = which - inst.tunings.size
                        prefs.setTuningKey(inst, "c:$ci")
                    }
                    else -> { editCustom(null, -1); return@setSingleChoiceItems }
                }
                applyInstrument()
            }
            .apply {
                if (customs.isNotEmpty()) setNeutralButton("Редагувати власні") { _, _ -> manageCustom() }
            }
            .show()
    }

    private fun manageCustom() {
        val customs = prefs.customTunings(inst)
        AlertDialog.Builder(ctx).setTitle("Власні строї")
            .setItems(customs.map { "${it.name} — ${it.label}" }.toTypedArray()) { _, i -> editCustom(customs[i], i) }
            .show()
    }

    /** Custom tuning editor: one note picker per string. */
    private fun editCustom(existing: Tuning?, index: Int) {
        val base = existing?.notes ?: tuning.notes
        val root = ctx.vbox().apply { setPadding(dpi(20), dpi(8), dpi(20), dpi(8)) }
        val nameEt = EditText(ctx).apply {
            hint = "Назва строю"
            setText(existing?.name ?: "Мій стрій")
            inputType = InputType.TYPE_CLASS_TEXT
        }
        root.addView(nameEt)
        root.addView(ctx.label("Від найтовщої струни до найтоншої:", 13f, Theme.MUTED))
        val pickers = base.map { midi ->
            NumberPicker(ctx).apply {
                minValue = 12; maxValue = 96
                displayedValues = (12..96).map { Notes.nameWithOctave(it) }.toTypedArray()
                value = midi
                wrapSelectorWheel = false
            }
        }
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        pickers.forEach { row.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        val hs = android.widget.HorizontalScrollView(ctx).apply { addView(row) }
        root.addView(hs)
        root.addView(ctx.pill("▶ Прослухати") { Synth.strum(pickers.map { it.value }) }, lp(-2, -2).margins(t = ctx.dpi(8)))
        val dlg = AlertDialog.Builder(ctx)
            .setTitle(if (existing == null) "Новий стрій" else "Редагувати стрій")
            .setView(ScrollView(ctx).apply { addView(root) })
            .setPositiveButton("Зберегти") { _, _ ->
                val list = prefs.customTunings(inst).toMutableList()
                val t = Tuning(nameEt.text.toString().ifBlank { "Мій стрій" }, pickers.map { it.value }, custom = true)
                if (index in list.indices) list[index] = t else list.add(t)
                prefs.saveCustomTunings(inst, list)
                prefs.setTuningKey(inst, "c:${if (index in list.indices && existing != null) index else list.size - 1}")
                applyInstrument()
            }
            .setNegativeButton("Скасувати", null)
        if (existing != null) dlg.setNeutralButton("Видалити") { _, _ ->
            val list = prefs.customTunings(inst).toMutableList()
            if (index in list.indices) list.removeAt(index)
            prefs.saveCustomTunings(inst, list)
            prefs.setTuningKey(inst, "p:0")
            applyInstrument()
        }
        dlg.show()
    }
}
