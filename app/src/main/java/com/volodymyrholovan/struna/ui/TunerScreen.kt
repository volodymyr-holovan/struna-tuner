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
    private val frame4k = FloatArray(4096)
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
        System.arraycopy(frame, frame.size - 4096, frame4k, 0, 4096)
        val lowest = tuning.notes.minOrNull()
        detector.minFreq = if (lowest != null) (Notes.freq(lowest) * 0.7).coerceAtLeast(25.0) else 25.0
        val r = detector.detect(frame4k)
        mic.post {
            if (r == null || r.rms < 0.004 || r.clarity < 0.75) {
                history.clear()
                tuner.setReading(null, 0.0, -1)
                return@post
            }
            history.addLast(r.freq)
            while (history.size > 5) history.removeFirst()
            val f = history.sorted()[history.size / 2]
            handlePitch(f)
        }
    }

    private fun handlePitch(f: Double) {
        if (inst.chromatic || tuning.notes.isEmpty()) {
            val m = Notes.nearestMidi(f)
            tuner.setReading(Notes.cents(f, m), f, m)
            return
        }
        if (auto) {
            val midi = Notes.midiOf(f)
            val best = tuning.notes.indices.minByOrNull { abs(tuning.notes[it] - midi) } ?: return
            val dist = abs(tuning.notes[best] - midi)
            if (dist > 2.5) { tuner.setReading(Notes.cents(f, Notes.nearestMidi(f)).coerceIn(-50.0, 50.0), f, Notes.nearestMidi(f)); return }
            // Hysteresis: change string only after a few consistent frames.
            if (best != tuner.selected) {
                if (best == candidate) candidateCount++ else { candidate = best; candidateCount = 1 }
                if (candidateCount >= 3 || tuner.selected !in tuning.notes.indices) { tuner.selected = best; candidateCount = 0 }
            }
        }
        val idx = tuner.selected.takeIf { it in tuning.notes.indices } ?: return
        val target = tuning.notes[idx]
        var cents = Notes.cents(f, target)
        // Octave errors: fold into range if the reading sits one octave off.
        if (cents > 600) cents -= 1200 else if (cents < -600) cents += 1200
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
