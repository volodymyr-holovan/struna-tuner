package com.volodymyrholovan.struna.update

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.volodymyrholovan.struna.BuildConfig
import com.volodymyrholovan.struna.MainActivity
import com.volodymyrholovan.struna.Prefs

/** Periodic background check: downloads and (when the app is not open) installs updates. */
class UpdateJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (!Prefs(this).autoUpdate) return false
        Thread {
            Updater.run(applicationContext, allowInstallNow = !Updater.appInForeground)
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}

/** Receives PackageInstaller status. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                if (confirm == null) return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (Updater.appInForeground) {
                    try { ctx.startActivity(confirm); return } catch (_: Exception) {}
                }
                Updater.notify(ctx, 1, "Оновлення «Струни» готове", "Натисни, щоб встановити нову версію. Наступні оновлення ставитимуться автоматично.", confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // the app restarts as the new version
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "невідома помилка"
                android.util.Log.w("StrunaUpdater", "install failed: $msg")
            }
        }
    }
}

/** Re-schedules the job after reboot and tells the user when the app was updated. */
class SystemReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val prefs = Prefs(ctx)
        if (prefs.autoUpdate) Updater.schedule(ctx)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Updater.notify(ctx, 3, "«Струну» оновлено", "Встановлено версію ${BuildConfig.VERSION_NAME}.",
                Intent(ctx, MainActivity::class.java))
        }
    }
}
