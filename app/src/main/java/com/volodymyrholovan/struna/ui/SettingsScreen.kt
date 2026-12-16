package com.volodymyrholovan.struna.ui

import android.app.Activity
import android.app.AlertDialog
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.volodymyrholovan.struna.BuildConfig
import com.volodymyrholovan.struna.Prefs
import com.volodymyrholovan.struna.audio.Synth
import com.volodymyrholovan.struna.music.Notes
import com.volodymyrholovan.struna.update.Updater

class SettingsScreen(private val act: Activity, private val prefs: Prefs) : Screen {
    private val body = act.vbox().apply { setPadding(act.dpi(16), act.dpi(12), act.dpi(16), act.dpi(24)) }
    override val view: View = ScrollView(act).apply { addView(body) }
    private val updateStatus = act.label("", 13f, Theme.MUTED)

    override fun onShow() = build()

    private fun section(title: String) {
        body.addView(act.label(title, 13f, Theme.ACCENT, true), lp().margins(t = act.dpi(18), b = act.dpi(6)))
    }

    private fun card(): LinearLayout = act.vbox().apply {
        background = roundRect(Theme.SURFACE, act.dp(14f))
        setPadding(act.dpi(14), act.dpi(10), act.dpi(14), act.dpi(10))
        body.addView(this, lp())
    }

    private fun row(parent: LinearLayout, title: String, value: String, onClick: () -> Unit) {
        val r = act.hbox().apply {
            setPadding(0, act.dpi(10), 0, act.dpi(10))
            setOnClickListener { onClick() }
        }
        r.addView(act.label(title, 15f), lp(0, -2, 1f))
        r.addView(act.label(value, 15f, Theme.MUTED), lp(-2, -2))
        parent.addView(r, lp())
    }

    @Suppress("DEPRECATION")
    private fun switch(parent: LinearLayout, title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
        val r = act.hbox().apply { setPadding(0, act.dpi(8), 0, act.dpi(8)) }
        val texts = act.vbox()
        texts.addView(act.label(title, 15f))
        if (sub.isNotEmpty()) texts.addView(act.label(sub, 12f, Theme.MUTED))
        r.addView(texts, lp(0, -2, 1f))
        val sw = Switch(act).apply { isChecked = value; setOnCheckedChangeListener { _, c -> onChange(c) } }
        r.addView(sw, lp(-2, -2))
        parent.addView(r, lp())
    }

    private fun build() {
        body.removeAllViews()
        body.addView(act.label("Налаштування", 22f, Theme.TEXT, true))

        section("ТЮНЕР")
        val c1 = card()
        row(c1, "Еталонна частота A4", "${prefs.a4} Гц") { pickA4() }
        row(c1, "Точність «налаштовано»", "±${prefs.tolerance} центів") { pickTolerance() }
        row(c1, "Назви нот", listOf("C D E", "C Db D", "До Ре Мі")[prefs.noteStyle]) { pickNotation() }
        switch(c1, "Інвертувати напрямок кілків", "Якщо на твоїй гітарі кілки крутяться навпаки", prefs.invertPegs) { prefs.invertPegs = it }
        switch(c1, "Гітара для лівші", "Дзеркально показує гриф і схеми акордів", prefs.leftHanded) { prefs.leftHanded = it }
        switch(c1, "Вібрація, коли струна налаштована", "", prefs.vibrate) { prefs.vibrate = it }

        section("ЕТАЛОННІ ЗВУКИ — ${prefs.instrument.name.uppercase()}")
        val c2 = card()
        val tuning = prefs.currentTuning()
        if (tuning.notes.isEmpty()) c2.addView(act.label("Обери інструмент у тюнері, щоб почути його струни", 13f, Theme.MUTED))
        else {
            val notesRow = act.hbox().apply { gravity = Gravity.CENTER }
            tuning.notes.forEach { m ->
                notesRow.addView(act.pill(Notes.name(m)) { Synth.playNote(m) }, lp(0, -2, 1f).margins(l = act.dpi(2), r = act.dpi(2)))
            }
            c2.addView(android.widget.HorizontalScrollView(act).apply { addView(notesRow) })
            c2.addView(act.pill("▶ Зіграти всі струни") { Synth.strum(tuning.notes, 4.0) }, lp(-2, -2).margins(t = act.dpi(8)))
        }

        section("ОНОВЛЕННЯ")
        val c3 = card()
        switch(c3, "Автоматичні оновлення", "Нові версії завантажуються у фоні з GitHub і встановлюються самі", prefs.autoUpdate) {
            prefs.autoUpdate = it
            if (it) Updater.schedule(act) else Updater.cancel(act)
        }
        if (!Updater.canInstall(act)) {
            c3.addView(act.label("⚠ Щоб оновлення ставились без тебе, дозволь «Встановлення невідомих застосунків» для Струни.", 13f, Theme.WARN), lp().margins(t = act.dpi(6)))
            c3.addView(act.pill("Відкрити дозвіл") { act.startActivity(Updater.permissionIntent(act)) }, lp(-2, -2).margins(t = act.dpi(6)))
        }
        row(c3, "Версія", BuildConfig.VERSION_NAME) {}
        c3.addView(act.primaryButton("Перевірити оновлення зараз") { checkNow() }, lp(-2, -2).margins(t = act.dpi(6)))
        c3.addView(updateStatus, lp().margins(t = act.dpi(6)))

        section("ЯК НАЛАШТОВУВАТИ")
        val c4 = card()
        c4.addView(act.label(
            "1. Обери інструмент і стрій зверху на екрані тюнера.\n" +
            "2. Смикни одну струну — в авто-режимі тюнер сам визначить яку.\n" +
            "3. Стрілка на кілку показує, куди крутити: ↑ «Підтягни» — звук занизький, ↓ «Послаб» — зависокий.\n" +
            "4. Коли стрілка в зеленій зоні і кілок підсвічено зеленим — струна налаштована ✓.\n" +
            "5. Утримуй кілок, щоб почути, як має звучати струна.\n\n" +
            "Порада: налаштовуй знизу вгору — від нижчого звуку до потрібного. Якщо струна звучить вище, спочатку послаб її нижче ноти і підтягни назад: так струна краще тримає стрій.",
            14f, Theme.TEXT))
    }

    private fun checkNow() {
        updateStatus.text = "Перевіряю…"
        Thread {
            val r = Updater.run(act.applicationContext, allowInstallNow = true)
            act.runOnUiThread {
                updateStatus.text = when (r) {
                    is Updater.Result.UpToDate -> "У тебе найновіша версія ✓"
                    is Updater.Result.Installing -> "Встановлюю ${r.release.name}… Застосунок перезапуститься."
                    is Updater.Result.Downloaded -> "Завантажено ${r.release.name}"
                    is Updater.Result.NeedsPermission -> "Оновлення завантажено. Дозволь встановлення невідомих застосунків для Струни."
                    is Updater.Result.Failed -> "Помилка: ${r.message}"
                }
                if (r is Updater.Result.NeedsPermission) act.startActivity(Updater.permissionIntent(act))
            }
        }.start()
    }

    private fun pickA4() {
        val values = (415..466).toList()
        AlertDialog.Builder(act).setTitle("Частота ноти Ля (A4)")
            .setSingleChoiceItems(values.map { "$it Гц" + if (it == 440) " (стандарт)" else "" }.toTypedArray(), values.indexOf(prefs.a4)) { d, i ->
                prefs.a4 = values[i]; d.dismiss(); build()
            }.show()
    }

    private fun pickTolerance() {
        val values = listOf(1, 2, 3, 5, 7, 10)
        AlertDialog.Builder(act).setTitle("Допуск налаштування")
            .setSingleChoiceItems(values.map { "±$it центів" }.toTypedArray(), values.indexOf(prefs.tolerance)) { d, i ->
                prefs.tolerance = values[i]; d.dismiss(); build()
            }.show()
    }

    private fun pickNotation() {
        AlertDialog.Builder(act).setTitle("Назви нот")
            .setSingleChoiceItems(arrayOf("C, C#, D… (дієзи)", "C, Db, D… (бемолі)", "До, Ре, Мі…"), prefs.noteStyle) { d, i ->
                prefs.noteStyle = i; d.dismiss(); build()
            }.show()
    }
}
