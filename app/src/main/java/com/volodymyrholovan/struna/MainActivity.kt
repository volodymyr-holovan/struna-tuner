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
    private val tabs = ArrayList<TextView>()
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
            setPadding(0, dpi(4), 0, dpi(4))
        }
        val items = listOf("🎯" to "Тюнер", "👂" to "Акорди", "📖" to "Аплікатури", "⏱" to "Метроном", "⚙" to "Ще")
        items.forEachIndexed { i, (icon, name) ->
            val t = TextView(this).apply {
                text = "$icon\n$name"
                gravity = Gravity.CENTER
                textSize = 11f
                setPadding(0, dpi(6), 0, dpi(6))
                setOnClickListener { select(i) }
            }
            tabs.add(t)
            nav.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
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
        if (container.childCount > 0) screens[current].onHide()
        current = i
        container.removeAllViews()
        container.addView(screens[i].view, FrameLayout.LayoutParams(-1, -1))
        tabs.forEachIndexed { k, t -> t.setTextColor(if (k == i) Theme.ACCENT else Theme.MUTED) }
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
