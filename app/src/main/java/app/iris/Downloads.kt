package app.iris

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.URLUtil
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.util.concurrent.Executors

/**
 * Downloads: what a page hands over as a file (a link to one, a script's export) goes to the
 * phone's 下载 folder, as any browser's would, asked first as Edge does. The last ones are listed in
 * the page menu (tap: open).
 */
object Downloads {
    class Item(val name: String, val uri: String, val mime: String, val at: Long)

    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private const val KEEP = 30

    private fun prefs(c: Context) = c.getSharedPreferences("downloads", Context.MODE_PRIVATE)

    fun list(c: Context): List<Item> = runCatching {
        val a = JSONArray(prefs(c).getString("items", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { Item(it.getString("name"), it.getString("uri"), it.optString("mime"), it.optLong("at")) }
    }.getOrDefault(emptyList())

    private fun remember(c: Context, item: Item) {
        val all = (listOf(item) + list(c)).take(KEEP)
        val a = JSONArray()
        all.forEach { a.put(JSONObject().put("name", it.name).put("uri", it.uri).put("mime", it.mime).put("at", it.at)) }
        prefs(c).edit().putString("items", a.toString()).apply()
    }

    private fun header(r: WebResponse, name: String) = r.headers.entries.firstOrNull { it.key.equals(name, true) }?.value

    /** The file's name: Content-Disposition's filename* (UTF-8) or filename, else from the address. */
    private fun nameOf(r: WebResponse, mime: String?): String {
        val cd = header(r, "Content-Disposition")
        if (cd != null) {
            Regex("filename\\*\\s*=\\s*([^']*)'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.let { m ->
                val cs = m.groupValues[1].ifBlank { "UTF-8" }
                runCatching { return clean(java.net.URLDecoder.decode(m.groupValues[2].trim().replace("+", "%2B"), cs)) }
            }
        }
        val guessed = URLUtil.guessFileName(if (r.uri.startsWith("blob:") || r.uri.startsWith("data:")) "download" else r.uri, cd, mime)
        return clean(guessed)
    }

    private fun clean(n: String) = n.trim().trim('"').replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").ifBlank { "download" }.take(120)

    private fun size(n: Long): String = when {
        n < 0 -> "大小未知"
        n < 1024 -> "$n B"
        n < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", n / 1024.0)
        n < 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", n / 1048576.0)
        else -> String.format(java.util.Locale.US, "%.2f GB", n / 1073741824.0)
    }

    /**
     * A file the page hands over, as Edge does it: first a panel (its name, which can be changed,
     * its size, where from; 下载 / 取消), then its progress, then a bar at the bottom with 打开.
     */
    fun save(a: Activity, r: WebResponse) {
        val body = r.body
        val mime = header(r, "Content-Type")?.substringBefore(';')?.trim()?.lowercase()?.ifBlank { null }
        if (body == null) { Toast.makeText(a, "下载失败：没有内容", Toast.LENGTH_LONG).show(); return }
        val length = header(r, "Content-Length")?.trim()?.toLongOrNull() ?: -1L
        val from = runCatching { Uri.parse(r.uri).host }.getOrNull()?.takeIf { it.isNotBlank() }
        var started = false
        val ask = Sheet(a, "下载文件")
        ask.note(size(length) + (if (from != null) " · 来自 $from" else ""))
        val nameField = ask.field("文件名", nameOf(r, mime))
        ask.onClose { if (!started) runCatching { body.close() } }
        ask.buttons("取消" to { true }, "下载" to {
            started = true
            run(a, clean(nameField.text.toString()), mime ?: "application/octet-stream", length, body)
            true
        })
        ask.show()
    }

    private fun run(a: Activity, name: String, mime: String, length: Long, body: java.io.InputStream) {
        val app = a.applicationContext
        var stop = false
        val panel = Sheet(a, "下载中")
        val text = Ui.text(a, name, 14f, Ui.FG).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE }
        panel.box.addView(text, android.widget.LinearLayout.LayoutParams(-1, -2))
        val bar = android.widget.ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            isIndeterminate = length <= 0
        }
        panel.box.addView(bar, android.widget.LinearLayout.LayoutParams(-1, Ui.dp(a, 16)).apply { topMargin = Ui.dp(a, 8) })
        val got = Ui.text(a, "", 12f, Ui.MUTED)
        panel.box.addView(got, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 4) })
        // Closing the panel (pulled down) leaves it running; 取消下载 stops it.
        panel.buttons("取消下载" to { stop = true; true }, "隐藏" to { true })
        panel.show()
        var last = 0L
        pool.execute {
            val out = runCatching {
                write(app, name, mime, body, { stop }) { n ->
                    val now = System.currentTimeMillis()
                    if (now - last > 120) {
                        last = now
                        main.post {
                            got.text = size(n) + (if (length > 0) " / " + size(length) else "")
                            if (length > 0) bar.progress = (n * 1000 / length).toInt().coerceIn(0, 1000)
                        }
                    }
                }
            }
            runCatching { body.close() }
            main.post {
                panel.close()
                out.onSuccess { item ->
                    remember(app, item)
                    if (!a.isFinishing && !a.isDestroyed) doneBar(a, item) else Toast.makeText(app, "已下载到「下载」：${item.name}", Toast.LENGTH_LONG).show()
                }.onFailure {
                    if (stop) Toast.makeText(app, "已取消下载", Toast.LENGTH_SHORT).show()
                    else Toast.makeText(app, "下载失败：${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** At the bottom for a few seconds: 已下载 name · 打开. */
    private fun doneBar(a: Activity, item: Item) {
        val root = a.window.decorView as? android.view.ViewGroup ?: return
        val c = a
        val bar = android.widget.LinearLayout(c).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            background = Ui.round(c, 0xF0303038.toInt(), 14)
            elevation = Ui.dp(c, 6).toFloat()
            setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 8), 0)
        }
        bar.addView(Ui.text(c, "已下载：" + item.name, 14f, android.graphics.Color.WHITE).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        lateinit var gone: () -> Unit
        bar.addView(Ui.text(c, "打开", 14f, 0xFF8FD3FF.toInt(), bold = true).apply {
            gravity = android.view.Gravity.CENTER
            setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0)
            background = Ui.ripple(c)
            setOnClickListener { gone(); open(a, item) }
        }, android.widget.LinearLayout.LayoutParams(-2, Ui.dp(c, 40)))
        val navBottom = if (Build.VERSION.SDK_INT >= 30)
            root.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.systemBars())?.bottom ?: 0
        else @Suppress("DEPRECATION") (root.rootWindowInsets?.systemWindowInsetBottom ?: 0)
        val lp = android.widget.FrameLayout.LayoutParams(-1, Ui.dp(c, 52), android.view.Gravity.BOTTOM).apply {
            leftMargin = Ui.dp(c, 12); rightMargin = Ui.dp(c, 12); bottomMargin = navBottom + Ui.dp(c, 12)
        }
        bar.alpha = 0f
        bar.translationY = Ui.dp(c, 24).toFloat()
        root.addView(bar, lp)
        bar.animate().alpha(1f).translationY(0f).setDuration(180).start()
        var removed = false
        gone = {
            if (!removed) {
                removed = true
                bar.animate().alpha(0f).translationY(Ui.dp(c, 24).toFloat()).setDuration(160).withEndAction { root.removeView(bar) }.start()
            }
        }
        main.postDelayed({ gone() }, 6000)
    }

    private fun copy(body: java.io.InputStream, to: java.io.OutputStream, stopped: () -> Boolean, progress: (Long) -> Unit) {
        val buf = ByteArray(64 * 1024)
        var n = 0L
        while (true) {
            if (stopped()) throw java.io.IOException("已取消")
            val k = body.read(buf)
            if (k < 0) break
            to.write(buf, 0, k)
            n += k
            progress(n)
        }
        progress(n)
    }

    private fun write(c: Context, name: String, mime: String, body: java.io.InputStream, stopped: () -> Boolean, progress: (Long) -> Unit): Item {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val r = c.contentResolver
            val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("无法创建文件")
            try {
                r.openOutputStream(uri)!!.use { copy(body, it, stopped, progress) }
            } catch (e: Exception) {
                r.delete(uri, null, null); throw e
            }
            r.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            // The name the system kept (it adds " (1)" when the name was taken).
            val kept = r.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            return Item(kept ?: name, uri.toString(), mime, System.currentTimeMillis())
        }
        // Android 8–9: the app's own 下载 folder (Android/data/app.iris/files/Download).
        val dir = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: error("没有存储")
        var f = File(dir, name)
        var i = 1
        while (f.exists()) { f = File(dir, name.substringBeforeLast('.') + " ($i)" + (if ('.' in name) "." + name.substringAfterLast('.') else "")); i++ }
        try { f.outputStream().use { copy(body, it, stopped, progress) } } catch (e: Exception) { f.delete(); throw e }
        return Item(f.name, Uri.fromFile(f).toString(), mime, System.currentTimeMillis())
    }

    fun open(a: Activity, item: Item) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(item.uri), item.mime.ifBlank { "*/*" })
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { a.startActivity(Intent.createChooser(i, item.name)) }
            .onFailure { Toast.makeText(a, "没有能打开它的应用", Toast.LENGTH_SHORT).show() }
    }

    /** 下载记录: the last ones, newest first; tap one to open it. */
    fun sheet(a: Activity) {
        val all = list(a)
        val s = Sheet(a, "下载记录")
        if (all.isEmpty()) s.note("还没有下载过文件。")
        else s.note("文件在手机的「下载」文件夹里。点一个打开。")
        val fmt = java.text.SimpleDateFormat("M月d日 HH:mm", java.util.Locale.CHINA)
        all.forEach { item -> s.row(item.name + "　" + fmt.format(java.util.Date(item.at))) { open(a, item) }.apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE } }
        s.show()
    }
}
