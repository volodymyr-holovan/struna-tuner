package com.volodymyrholovan.struna

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.volodymyrholovan.struna.ui.ChordDetectScreen
import com.volodymyrholovan.struna.ui.ChordLibraryScreen
import com.volodymyrholovan.struna.ui.MetronomeScreen
import com.volodymyrholovan.struna.ui.MicHub
import com.volodymyrholovan.struna.ui.NavIcon
import com.volodymyrholovan.struna.ui.Screen
import com.volodymyrholovan.struna.ui.SettingsScreen
import com.volodymyrholovan.struna.ui.Theme
import com.volodymyrholovan.struna.ui.TunerScreen
import com.volodymyrholovan.struna.ui.dpi
import com.volodymyrholovan.struna.ui.lp
import com.volodymyrholovan.struna.update.Updater

class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var mic: MicHub
    private lateinit var screens: List<Screen>
    private lateinit var library: ChordLibraryScreen
    private class Tab(val pill: View, val pillBg: View, val icon: NavIcon, val label: TextView)
    private val tabs = ArrayList<Tab>()
    private val container by lazy { FrameLayout(this) }
    private var current = 0
    private val micStatus by lazy {
        TextView(this).apply {
            text = "🎤 Потрібен доступ до мікрофона — натисни, щоб дозволити"
            setTextColor(Theme.WARN); textSize = 13f; gravity = Gravity.CENTER
            setPadding(dpi(8), dpi(8), dpi(8), dpi(8))
            visibility = View.GONE
            setOnClickListener { askMic() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        prefs.applyGlobals()
        window.statusBarColor = Theme.BG
        window.navigationBarColor = Theme.SURFACE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        mic = MicHub(
            hasPermission = { checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED },
            requestPermission = { askMic() },
        )
        mic.onStateChanged = { ok -> runOnUiThread { micStatus.visibility = if (ok) View.GONE else View.VISIBLE } }

        library = ChordLibraryScreen(this, prefs)
        screens = listOf(
            TunerScreen(this, prefs, mic),
            ChordDetectScreen(this, mic) { root, suffix -> select(2); library.show(root, suffix) },
            library,
            MetronomeScreen(this, prefs),
            SettingsScreen(this, prefs),
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Theme.BG)
            fitsSystemWindows = true
        }
        root.addView(micStatus, lp())
        root.addView(container, lp(-1, 0, 1f))
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Theme.SURFACE)
            setPadding(0, dpi(6), 0, dpi(6))
        }
        val items = listOf(
            NavIcon.Kind.TUNER to "Тюнер", NavIcon.Kind.LISTEN to "Акорди", NavIcon.Kind.CHORDS to "Аплікатури",
            NavIcon.Kind.METRONOME to "Метроном", NavIcon.Kind.SETTINGS to "Ще",
        )
        items.forEachIndexed { i, (kind, name) ->
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dpi(2), 0, dpi(2))
                isClickable = true
                setOnClickListener { select(i) }
            }
            // Pill behind the icon marks the active tab.
            val pill = android.widget.FrameLayout(this)
            val pillBg = View(this).apply {
                background = com.volodymyrholovan.struna.ui.roundRect(0x332ED47A, dpi(18).toFloat())
                alpha = 0f
            }
            pill.addView(pillBg, android.widget.FrameLayout.LayoutParams(-1, -1))
            val icon = NavIcon(this, kind)
            pill.addView(icon, android.widget.FrameLayout.LayoutParams(dpi(28), dpi(28), Gravity.CENTER))
            cell.addView(pill, LinearLayout.LayoutParams(dpi(64), dpi(36)))
            val label = TextView(this).apply {
                text = name
                gravity = Gravity.CENTER
                textSize = 12.5f
                maxLines = 1
                setPadding(0, dpi(3), 0, 0)
            }
            cell.addView(label, lp(-2, -2))
            tabs.add(Tab(pill, pillBg, icon, label))
            nav.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(nav, lp())
        setContentView(root)
        // Draw edge-to-edge safely on Android 15+.
        root.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            insets
        }

        select(savedInstanceState?.getInt("tab") ?: 0)

        if (prefs.autoUpdate) {
            Updater.schedule(this)
            startupUpdate()
        }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.getBooleanExtra("ask_install_permission", false) == true) askInstallPermission()
        i?.getStringExtra("instrument")?.let { id ->
            prefs.instrumentId = id
            if (current == 0) screens[0].onShow() else select(0)
        }
        i?.getIntExtra("tab", -1)?.takeIf { it >= 0 }?.let { select(it) }
        if (i?.hasExtra("demo_cents") == true) {
            select(0)
            (screens[0] as TunerScreen).demo(i.getIntExtra("demo_string", 0), i.getFloatExtra("demo_cents", 0f).toDouble())
        }
    }

    /** On launch: install an update downloaded earlier, otherwise check and download one. */
    private fun startupUpdate() {
        Thread {
            if (Updater.installPending(applicationContext)) return@Thread
            val r = Updater.run(applicationContext, allowInstallNow = true)
            if (r is Updater.Result.NeedsPermission) runOnUiThread { askInstallPermission() }
        }.start()
    }

    private fun askInstallPermission() {
        if (Updater.canInstall(this)) return
        AlertDialog.Builder(this)
            .setTitle("Автоматичні оновлення")
            .setMessage("Вийшла нова версія. Щоб «Струна» могла сама встановлювати оновлення, дозволь їй встановлювати застосунки (один раз).")
            .setPositiveButton("Дозволити") { _, _ -> startActivity(Updater.permissionIntent(this)) }
            .setNegativeButton("Пізніше", null)
            .show()
    }

    private fun select(i: Int) {
        if (::screens.isInitialized.not()) return
        val newView = screens[i].view
        if (container.childCount > 0 && i == current && newView.parent === container && newView.alpha == 1f) return
        if (container.childCount > 0 && i != current) screens[current].onHide()
        // Fade the old screen out while the new one slides up and fades in.
        val old = screens[current].view
        if (i != current && old.parent === container) {
            old.animate().cancel()
            old.animate().alpha(0f).translationY(-dpi(8).toFloat()).setDuration(140)
                .withEndAction { if (old !== screens[current].view) container.removeView(old) }.start()
        }
        current = i
        newView.animate().cancel()
        (newView.parent as? android.view.ViewGroup)?.removeView(newView)
        newView.alpha = 0f
        newView.translationY = dpi(18).toFloat()
        container.addView(newView, FrameLayout.LayoutParams(-1, -1))
        newView.animate().alpha(1f).translationY(0f).setDuration(260)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).start()

        tabs.forEachIndexed { k, t ->
            val on = k == i
            val from = t.icon.color
            val to = if (on) Theme.ACCENT else Theme.MUTED
            if (from != to) android.animation.ValueAnimator.ofArgb(from, to).apply {
                duration = 220
                addUpdateListener { t.icon.color = it.animatedValue as Int }
            }.start()
            t.label.setTextColor(if (on) Theme.TEXT else Theme.MUTED)
            t.label.typeface = if (on) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
            val pillTarget = if (on) 1f else 0f
            t.pillBg.animate().cancel()
            if (on) { t.pillBg.scaleX = 0.5f }
            t.pillBg.animate().alpha(pillTarget).scaleX(if (on) 1f else 0.7f).setDuration(260)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.2f)).start()
            t.icon.animate().scaleX(if (on) 1.1f else 1f).scaleY(if (on) 1.1f else 1f).setDuration(220).start()
        }
        screens[i].onShow()
    }

    private fun askMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2) {
            mic.ensure()
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        Updater.appInForeground = true
        mic.resume()
    }

    override fun onPause() {
        super.onPause()
        Updater.appInForeground = false
        mic.pause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", current)
    }
}
