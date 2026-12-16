package com.volodymyrholovan.struna.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.volodymyrholovan.struna.BuildConfig
import com.volodymyrholovan.struna.MainActivity
import com.volodymyrholovan.struna.R
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Self-update from GitHub Releases. CI publishes every push to main as release "v1.0.<code>"
 * with the signed APK attached. The app checks in the background, downloads the APK and
 * installs it through PackageInstaller. From Android 12 on, once the app has installed itself
 * one time, later updates go through without any prompt.
 */
object Updater {
    private const val TAG = "StrunaUpdater"
    const val CHANNEL = "updates"
    private const val JOB_ID = 4711
    @Volatile var appInForeground = false
    @Volatile private var busy = false

    data class Release(val code: Int, val name: String, val apkUrl: String, val notes: String)

    sealed class Result {
        object UpToDate : Result()
        data class Installing(val release: Release) : Result()
        data class Downloaded(val release: Release) : Result()
        object NeedsPermission : Result()
        data class Failed(val message: String) : Result()
    }

    fun schedule(ctx: Context) {
        val js = ctx.getSystemService(JobScheduler::class.java)
        if (js.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(ctx, UpdateJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(3 * 60 * 60 * 1000L, 60 * 60 * 1000L)
            .setPersisted(true)
            .build()
        js.schedule(job)
    }

    fun cancel(ctx: Context) {
        ctx.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
    }

    fun fetchLatest(): Release? {
        val url = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000; readTimeout = 20000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Struna-Android-Updater")
        }
        try {
            if (conn.responseCode != 200) { Log.w(TAG, "latest: HTTP ${conn.responseCode}"); return null }
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val tag = json.getString("tag_name")
            val code = tag.substringAfterLast('.').filter { it.isDigit() }.toIntOrNull() ?: return null
            val assets = json.getJSONArray("assets")
            var apk: String? = null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.getString("name").endsWith(".apk")) { apk = a.getString("browser_download_url"); break }
            }
            return Release(code, tag, apk ?: return null, json.optString("body", ""))
        } finally { conn.disconnect() }
    }

    private fun apkFile(ctx: Context, code: Int) = File(File(ctx.filesDir, "updates").apply { mkdirs() }, "struna-$code.apk")

    private fun download(ctx: Context, r: Release): File? {
        val out = apkFile(ctx, r.code)
        if (out.exists() && isValidApk(ctx, out, r.code)) return out
        // Remove older leftovers.
        out.parentFile?.listFiles()?.forEach { it.delete() }
        val tmp = File(out.parentFile, out.name + ".part")
        var link = r.apkUrl
        repeat(5) {
            val conn = (URL(link).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15000; readTimeout = 60000
                setRequestProperty("User-Agent", "Struna-Android-Updater")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) { link = conn.getHeaderField("Location") ?: return null; return@repeat }
                if (code != 200) return null
                conn.inputStream.use { inp -> tmp.outputStream().use { inp.copyTo(it, 64 * 1024) } }
                if (!tmp.renameTo(out)) return null
                return if (isValidApk(ctx, out, r.code)) out else { out.delete(); null }
            } finally { conn.disconnect() }
        }
        return null
    }

    private fun isValidApk(ctx: Context, f: File, code: Int): Boolean {
        val info = ctx.packageManager.getPackageArchiveInfo(f.absolutePath, 0) ?: return false
        @Suppress("DEPRECATION")
        val vc = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else info.versionCode
        return info.packageName == ctx.packageName && vc >= code
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun permissionIntent(ctx: Context) =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))

    /**
     * Full cycle. [allowInstallNow] = false only downloads (used when the user is in the app
     * and a restart would interrupt them).
     */
    fun run(ctx: Context, allowInstallNow: Boolean): Result {
        if (busy) return Result.Failed("Перевірка вже триває")
        busy = true
        try {
            val r = fetchLatest() ?: return Result.Failed("Не вдалося отримати інформацію про оновлення")
            if (r.code <= BuildConfig.VERSION_CODE) {
                File(ctx.filesDir, "updates").listFiles()?.forEach { it.delete() }
                return Result.UpToDate
            }
            val apk = download(ctx, r) ?: return Result.Failed("Не вдалося завантажити оновлення")
            if (!canInstall(ctx)) {
                notifyPermission(ctx)
                return Result.NeedsPermission
            }
            if (!allowInstallNow) return Result.Downloaded(r)
            install(ctx, apk, r)
            return Result.Installing(r)
        } catch (e: Exception) {
            Log.w(TAG, "update failed", e)
            return Result.Failed(e.message ?: e.javaClass.simpleName)
        } finally { busy = false }
    }

    /** Installs an already downloaded update, if one is waiting. */
    fun installPending(ctx: Context): Boolean {
        val f = File(ctx.filesDir, "updates").listFiles()?.firstOrNull { it.name.endsWith(".apk") } ?: return false
        val code = f.name.removePrefix("struna-").removeSuffix(".apk").toIntOrNull() ?: return false
        if (code <= BuildConfig.VERSION_CODE || !isValidApk(ctx, f, code) || !canInstall(ctx)) return false
        install(ctx, f, Release(code, "v1.0.$code", "", ""))
        return true
    }

    private fun install(ctx: Context, apk: File, r: Release) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            if (Build.VERSION.SDK_INT >= 34) setRequestUpdateOwnership(true)
            setSize(apk.length())
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            s.openWrite("struna.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out, 64 * 1024) }
                s.fsync(out)
            }
            val intent = Intent(ctx, InstallReceiver::class.java).putExtra("code", r.code)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(ctx, id, intent, flags)
            s.commit(pi.intentSender)
        }
    }

    // ---- notifications ----
    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Оновлення", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun notify(ctx: Context, id: Int, title: String, text: String, intent: Intent?) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ensureChannel(ctx)
        val pi = intent?.let {
            PendingIntent.getActivity(ctx, id, it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .apply { if (pi != null) setContentIntent(pi) }
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(id, n)
    }

    private fun notifyPermission(ctx: Context) {
        if (appInForeground) return
        notify(ctx, 2, "Дозволь автооновлення", "Нова версія «Струни» вже завантажена. Дозволь встановлення з цього застосунку, щоб оновлення ставились самі.",
            Intent(ctx, MainActivity::class.java).putExtra("ask_install_permission", true))
    }
}
