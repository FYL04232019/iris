package app.iris

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Iris updating itself from its Releases on GitHub: once a day it looks (looking only: nothing is
 * fetched until 更新 is tapped), 关于 shows what it found. The APK goes to Iris's own cache, is
 * written into a PackageInstaller session and deleted there; Android asks to install it.
 */
object Update {
    private const val LATEST = "https://api.github.com/repos/FYL04232019/iris/releases/latest"
    private const val ACTION = "app.iris.UPDATE_STATUS"

    class Release(val version: String, val url: String, val size: Long)

    private fun prefs(c: Context) = c.getSharedPreferences("update", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private fun today() = java.time.LocalDate.now().toString()

    fun current(c: Context): String = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull().orEmpty()

    /** a newer than b, part by part (0.2.10 after 0.2.9). */
    fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val p = x.getOrElse(i) { 0 }; val q = y.getOrElse(i) { 0 }
            if (p != q) return p > q
        }
        return false
    }

    /** The latest release last seen (null: none seen yet). */
    fun known(c: Context): Release? {
        val p = prefs(c)
        val v = p.getString("version", "").orEmpty()
        return if (v.isEmpty()) null else Release(v, p.getString("url", "").orEmpty(), p.getLong("size", 0))
    }

    fun hasNew(c: Context) = known(c)?.let { newer(it.version, current(c)) } == true

    /** Once a day (the first time Iris is opened that day): looking only, quietly (no answer, nothing said). */
    fun daily(c: Context) {
        if (prefs(c).getString("day", "") == today()) return
        check(c) { _, _ -> }
    }

    /** What the latest release is: [done] on the main thread (the release, or why it could not be told). */
    fun check(c: Context, done: (Release?, String?) -> Unit) {
        val app = c.applicationContext
        Thread {
            val got = runCatching { fetch() }
            main.post {
                got.onSuccess { r ->
                    prefs(app).edit().putString("version", r.version).putString("url", r.url).putLong("size", r.size).putString("day", today()).apply()
                    done(r, null)
                }.onFailure { done(null, it.message ?: it.toString()) }
            }
        }.start()
    }

    private fun fetch(): Release {
        val k = URL(LATEST).openConnection() as HttpURLConnection
        k.setRequestProperty("Accept", "application/vnd.github+json")
        k.setRequestProperty("User-Agent", "Iris")
        k.connectTimeout = 15000; k.readTimeout = 15000
        try {
            if (k.responseCode != 200) error("GitHub " + k.responseCode)
            val j = JSONObject(k.inputStream.bufferedReader().readText())
            val assets = j.getJSONArray("assets")
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) return Release(j.getString("tag_name").removePrefix("v"), a.getString("browser_download_url"), a.optLong("size"))
            }
            error("没有安装包")
        } finally { k.disconnect() }
    }

    // ---- 更新: fetched, then handed to Android ----
    /** -1: not fetching; else how far, in percent. */
    @Volatile var progress = -1
        private set
    /** Why the last try ended without an install (null: it did not). */
    @Volatile var failed: String? = null
        private set
    @Volatile private var stop = false
    /** 关于, while it is shown: told of each change (on the main thread). */
    var watch: (() -> Unit)? = null
    private fun tell() = main.post { watch?.invoke() }

    private fun dir(c: Context) = File(c.cacheDir, "update")

    /** What a try left behind (one cut short): gone. */
    fun clean(c: Context) { if (progress < 0) dir(c).deleteRecursively() }

    /**
     * Fetches [r] and hands it to Android. Iris not yet allowed to install apps: Android's page for
     * that opens (and 更新 is tapped again once it is allowed).
     */
    fun start(a: Activity, r: Release) {
        if (progress >= 0) return
        if (!a.packageManager.canRequestPackageInstalls()) {
            runCatching { a.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + a.packageName))) }
            return
        }
        val app = a.applicationContext
        progress = 0; failed = null; stop = false
        tell()
        Thread {
            val f = File(dir(app).apply { mkdirs() }, "iris.apk")
            val ok = runCatching {
                val k = URL(r.url).openConnection() as HttpURLConnection
                k.setRequestProperty("User-Agent", "Iris")
                k.connectTimeout = 15000; k.readTimeout = 30000
                k.instanceFollowRedirects = true
                try {
                    if (k.responseCode != 200) error("下载 " + k.responseCode)
                    val total = k.contentLengthLong.takeIf { it > 0 } ?: r.size
                    k.inputStream.use { i -> f.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        var got = 0L
                        while (true) {
                            if (stop) error("取消")
                            val n = i.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            got += n
                            val p = if (total > 0) (got * 100 / total).toInt().coerceIn(0, 99) else 0
                            if (p != progress) { progress = p; tell() }
                        }
                    } }
                } finally { k.disconnect() }
                install(app, f)
            }
            f.delete()
            ok.onFailure { if (!stop) failed = "下载失败" }
            progress = -1
            tell()
        }.start()
    }

    fun cancel() { stop = true }

    private var listening = false

    private fun install(c: Context, f: File) {
        val pi = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(c.packageName)
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("iris.apk", 0, f.length()).use { o -> f.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            if (!listening) {
                listening = true
                val filter = IntentFilter(ACTION)
                if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(status, filter, Context.RECEIVER_NOT_EXPORTED) else c.registerReceiver(status, filter)
            }
            val back = Intent(ACTION).setPackage(c.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(PendingIntent.getBroadcast(c, id, back, flags).intentSender)
        }
    }

    /** Android's answer: ask (its own page, 更新), or how it ended. */
    private val status = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    runCatching { c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                PackageInstaller.STATUS_SUCCESS -> {}
                PackageInstaller.STATUS_FAILURE_ABORTED -> { failed = null; tell() }
                else -> { failed = "安装失败"; tell() }
            }
        }
    }
}
