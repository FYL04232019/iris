package app.iris

import android.content.Context
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 诊断 (实验功能): one timeline of what happened, from every part of Iris — the app itself (tabs,
 * loads and what was let through or turned away), the script engine (pages asking for their
 * scripts, values written, tab data, tabs opened), and the scripts' own console. Kept in a file
 * (the last [MAX] entries), so it is still there after a restart; seen and exported on the 诊断
 * screen. Never kept: what a script stores, a page's text, what is typed into a page.
 *
 * Sources: Iris (the app), 引擎 (the extension: background and pages), 脚本 (a script's console).
 * Tabs: T<n> as the app knows them, E<n> as the extension does (both said when first met).
 */
object Diag {
    class E(val t: Long, val src: String, val lv: String, val tab: String, val url: String, val text: String) {
        fun line(): String {
            val tag = src + if (tab.isNotEmpty()) "·$tab" else ""
            return TIME.get()!!.format(Date(t)) + "  " + lv.padEnd(5) + " [" + tag + "] " + text + if (url.isNotEmpty()) "  ($url)" else ""
        }
        fun json() = JSONObject().put("t", t).put("s", src).put("l", lv).put("tab", tab).put("u", url).put("x", text).toString()
    }

    const val MAX = 4000
    private val TIME = ThreadLocal.withInitial { SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT) }
    private val list = ArrayDeque<E>()
    private val io = Executors.newSingleThreadExecutor()
    private var file: File? = null
    private var written = 0
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Told of each new entry (on the main thread): the 诊断 screen, while open. */
    var onAdd: ((E) -> Unit)? = null

    private fun prefs(c: Context) = c.getSharedPreferences("diag", Context.MODE_PRIVATE)

    /** Recording: only with 实验功能 on, and its own switch (on at first). */
    fun on(c: Context = IrisApp.instance) = Lab.on(c) && prefs(c).getBoolean("rec", true)
    fun setRec(c: Context, v: Boolean) { prefs(c).edit().putBoolean("rec", v).apply(); IrisApp.instance.tellDiag(); GeckoLog.follow(on(c)) }

    /** 远程调试: desktop Firefox's about:debugging, over USB, sees every page and script in Iris. */
    fun remote(c: Context) = Lab.on(c) && prefs(c).getBoolean("remote", false)
    fun setRemote(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("remote", v).apply()
        runCatching { IrisApp.instance.runtime.settings.setRemoteDebuggingEnabled(remote(c)) }
    }

    /** Read back what was kept (once, at the start). */
    fun load(c: Context) {
        val f = File(c.filesDir, "diag.log")
        file = f
        io.execute {
            val lines = runCatching { f.readLines() }.getOrDefault(emptyList()).takeLast(MAX)
            val read = lines.mapNotNull { l ->
                runCatching { JSONObject(l).let { E(it.getLong("t"), it.optString("s"), it.optString("l"), it.optString("tab"), it.optString("u"), it.optString("x")) } }.getOrNull()
            }
            synchronized(list) { list.addAll(0, read); while (list.size > MAX) list.removeFirst() }
            written = read.size
        }
    }

    fun add(src: String, lv: String, tab: String, url: String, text: String) {
        val c = IrisApp.instance
        if (!on(c)) return
        val e = E(System.currentTimeMillis(), src, lv, tab, url.take(300), text.take(1000))
        synchronized(list) { list.addLast(e); while (list.size > MAX) list.removeFirst() }
        io.execute { keep(e) }
        main.post { onAdd?.invoke(e) }
    }

    fun iris(s: GeckoSession?, text: String, url: String = "", lv: String = "info") = add("Iris", lv, s?.let { tab(it) }.orEmpty(), url, text)

    private fun keep(e: E) {
        val f = file ?: return
        runCatching {
            f.appendText(e.json() + "\n")
            written++
            // Too long: the last MAX kept, the file written anew.
            if (written > MAX * 2) {
                val keep = synchronized(list) { list.toList() }
                f.writeText(keep.joinToString("") { it.json() + "\n" })
                written = keep.size
            }
        }
    }

    fun all(): List<E> = synchronized(list) { list.toList() }

    fun clear() {
        synchronized(list) { list.clear() }
        io.execute { runCatching { file?.writeText("") }; written = 0 }
    }

    // T<n>: a tab as the app knows it, numbered as it is first met.
    private val tabs = java.util.WeakHashMap<GeckoSession, Int>()
    private var next = 1
    fun tab(s: GeckoSession): String = synchronized(tabs) { "T" + tabs.getOrPut(s) { next++ } }

    /** The whole log as text, with what it ran on. */
    fun text(c: Context): String {
        val ver = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull().orEmpty()
        val head = "Iris $ver · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · GeckoView ${org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION}\n" +
            "导出于 " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date()) + "，共 ${all().size} 条\n\n"
        return head + all().joinToString("\n") { it.line() } + "\n"
    }
}
