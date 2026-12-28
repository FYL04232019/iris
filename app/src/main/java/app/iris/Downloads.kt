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
    class Item(val name: String, val uri: String, val mime: String, val at: Long, val size: Long = -1)

    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private const val KEEP = 30

    private fun prefs(c: Context) = c.getSharedPreferences("downloads", Context.MODE_PRIVATE)

    fun list(c: Context): List<Item> = runCatching {
        val a = JSONArray(prefs(c).getString("items", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { Item(it.getString("name"), it.getString("uri"), it.optString("mime"), it.optLong("at"), it.optLong("size", -1)) }
    }.getOrDefault(emptyList())

    private fun store(c: Context, all: List<Item>) {
        val a = JSONArray()
        all.forEach { a.put(JSONObject().put("name", it.name).put("uri", it.uri).put("mime", it.mime).put("at", it.at).put("size", it.size)) }
        prefs(c).edit().putString("items", a.toString()).apply()
    }

    private fun remember(c: Context, item: Item) = store(c, (listOf(item) + list(c)).take(KEEP))

    /** Only the record: the file stays where it is. */
    private fun forget(c: Context, items: Collection<Item>) {
        val gone = items.map { it.uri }.toSet()
        store(c, list(c).filter { it.uri !in gone })
    }

    /** Is the file still there (not deleted, not moved away)? */
    private fun exists(c: Context, item: Item): Boolean = runCatching {
        val u = Uri.parse(item.uri)
        if (u.scheme == "file") File(u.path ?: return false).exists()
        else c.contentResolver.query(u, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.moveToFirst() } ?: false
    }.getOrDefault(false)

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
        // Closing the panel (pulled down) leaves it running (its 已下载 panel comes up when done); 取消 stops it.
        panel.buttons("取消" to { stop = true; true }, "隐藏" to { true })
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
                    if (!a.isFinishing && !a.isDestroyed) itemSheet(a, item, fresh = true) else Toast.makeText(app, "已下载到「下载」：${item.name}", Toast.LENGTH_LONG).show()
                }.onFailure {
                    if (stop) Toast.makeText(app, "已取消下载", Toast.LENGTH_SHORT).show()
                    else Toast.makeText(app, "下载失败：${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun copy(body: java.io.InputStream, to: java.io.OutputStream, stopped: () -> Boolean, progress: (Long) -> Unit): Long {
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
        return n
    }

    private fun write(c: Context, name: String, mime: String, body: java.io.InputStream, stopped: () -> Boolean, progress: (Long) -> Unit): Item {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val r = c.contentResolver
            var n = -1L
            val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("无法创建文件")
            try {
                n = r.openOutputStream(uri)!!.use { copy(body, it, stopped, progress) }
            } catch (e: Exception) {
                r.delete(uri, null, null); throw e
            }
            r.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            // The name the system kept (it adds " (1)" when the name was taken).
            val kept = r.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            return Item(kept ?: name, uri.toString(), mime, System.currentTimeMillis(), n)
        }
        // Android 8–9: the app's own 下载 folder (Android/data/app.iris/files/Download).
        val dir = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: error("没有存储")
        var f = File(dir, name)
        var i = 1
        while (f.exists()) { f = File(dir, name.substringBeforeLast('.') + " ($i)" + (if ('.' in name) "." + name.substringAfterLast('.') else "")); i++ }
        val n = try { f.outputStream().use { copy(body, it, stopped, progress) } } catch (e: Exception) { f.delete(); throw e }
        return Item(f.name, Uri.fromFile(f).toString(), mime, System.currentTimeMillis(), n)
    }

    fun open(a: Activity, item: Item) {
        if (!exists(a, item)) { gone(a, item); return }
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(item.uri), item.mime.ifBlank { "*/*" })
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { a.startActivity(Intent.createChooser(i, item.name)) }
            .onFailure { Toast.makeText(a, "没有能打开它的应用", Toast.LENGTH_SHORT).show() }
    }

    /** The phone's 下载 folder (Android lets apps open the folder, not pick out one file in it). */
    private fun folder(a: Activity) {
        runCatching { a.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Toast.makeText(a, "打不开「下载」文件夹", Toast.LENGTH_SHORT).show() }
    }

    private fun gone(a: Activity, item: Item) {
        forget(a, listOf(item))
        Toast.makeText(a, "文件已不在，已清除这条记录", Toast.LENGTH_SHORT).show()
    }

    private val fmt get() = java.text.SimpleDateFormat("M月d日 HH:mm", java.util.Locale.CHINA)

    /** A file's card: its icon, its whole name, size · time; [gone]: greyed, 已不在. */
    private fun card(a: Activity, item: Item, missing: Boolean, line2: String): android.widget.LinearLayout {
        val row = android.widget.LinearLayout(a).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10))
            background = Ui.round(a, Ui.CARD, 14)
            if (missing) alpha = 0.5f
        }
        row.addView(android.widget.ImageView(a).apply {
            background = Ui.round(a, Ui.FIELD, 10)
            setImageDrawable(FileIcon(Ui.ACCENT, Ui.dp(a, 2).toFloat()))
            val p = Ui.dp(a, 10)
            setPadding(p, p, p, p)
        }, android.widget.LinearLayout.LayoutParams(Ui.dp(a, 40), Ui.dp(a, 40)))
        val col = android.widget.LinearLayout(a).apply { orientation = android.widget.LinearLayout.VERTICAL }
        col.addView(Ui.text(a, item.name, 14f, Ui.FG))
        col.addView(Ui.text(a, line2, 12f, Ui.MUTED), android.widget.LinearLayout.LayoutParams(-2, -2).apply { topMargin = Ui.dp(a, 2) })
        row.addView(col, android.widget.LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = Ui.dp(a, 12) })
        return row
    }

    private fun meta(item: Item) = listOfNotNull(item.size.takeIf { it >= 0 }?.let { size(it) }, fmt.format(java.util.Date(item.at))).joinToString(" · ")

    /** One file: 已下载 when just done, else from 下载记录. 位置 · 打开 · 完成; 清除: its record only. */
    fun itemSheet(a: Activity, item: Item, fresh: Boolean = false, back: (() -> Unit)? = null) {
        if (!fresh && !exists(a, item)) { gone(a, item); back?.invoke(); return }
        val s = Sheet(a, if (fresh) "已下载" else "下载的文件")
        s.box.addView(card(a, item, false, meta(item) + " · 已存到「下载」"), android.widget.LinearLayout.LayoutParams(-1, -2))
        s.buttons(
            "位置" to { folder(a); true },
            "打开" to { open(a, item); true },
            "完成" to { true },
            left = "清除" to { forget(a, listOf(item)); back?.invoke() },
        )
        s.show()
    }

    /** 下载记录: newest first; files no longer there greyed (tap: its record goes). 清除: all of those. */
    fun sheet(a: Activity) {
        val all = list(a)
        val missing = all.filter { !exists(a, it) }.map { it.uri }.toSet()
        val s = Sheet(a, "下载记录")
        if (all.isEmpty()) s.note("还没有下载过文件。")
        else s.note("点一条：位置、打开。清除只删记录，不动文件。")
        // A long list scrolls instead of running off the screen (as Translate's list of languages).
        val col = android.widget.LinearLayout(a).apply { orientation = android.widget.LinearLayout.VERTICAL }
        val scroll = object : android.widget.ScrollView(a) {
            override fun onMeasure(w: Int, h: Int) {
                super.onMeasure(w, MeasureSpec.makeMeasureSpec((a.resources.displayMetrics.heightPixels * 0.6f).toInt(), MeasureSpec.AT_MOST))
            }
        }
        scroll.addView(col)
        all.forEach { item ->
            val isGone = item.uri in missing
            val c = card(a, item, isGone, meta(item))
            c.setOnClickListener {
                s.close()
                if (isGone) { gone(a, item); sheet(a) } else itemSheet(a, item) { sheet(a) }
            }
            col.addView(c, android.widget.LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Ui.dp(a, 8) })
        }
        // The sheet lets its children draw past their edges; the list, scrolled, would cover the title and 清除.
        s.box.clipChildren = true
        if (all.isNotEmpty()) s.box.addView(scroll, android.widget.LinearLayout.LayoutParams(-1, -2))
        if (missing.isNotEmpty()) s.buttons("清除" to {
            forget(a, all.filter { it.uri in missing })
            Toast.makeText(a, "已清除 ${missing.size} 条已不在的记录", Toast.LENGTH_SHORT).show()
            true
        })
        s.show()
    }

    /** A page with its corner folded (outline). */
    private class FileIcon(color: Int, stroke: Float) : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = android.graphics.Paint.Style.STROKE; strokeWidth = stroke
            strokeJoin = android.graphics.Paint.Join.ROUND; strokeCap = android.graphics.Paint.Cap.ROUND
        }
        override fun draw(c: android.graphics.Canvas) {
            val b = bounds
            val k = minOf(b.width(), b.height()) / 24f
            val x0 = b.left + (b.width() - 24 * k) / 2; val y0 = b.top + (b.height() - 24 * k) / 2
            fun X(v: Float) = x0 + v * k
            fun Y(v: Float) = y0 + v * k
            val p = android.graphics.Path().apply {
                moveTo(X(6f), Y(2f)); lineTo(X(14f), Y(2f)); lineTo(X(19f), Y(7f)); lineTo(X(19f), Y(20f))
                quadTo(X(19f), Y(22f), X(17f), Y(22f)); lineTo(X(6f), Y(22f)); quadTo(X(4f), Y(22f), X(4f), Y(20f))
                lineTo(X(4f), Y(4f)); quadTo(X(4f), Y(2f), X(6f), Y(2f)); close()
                moveTo(X(14f), Y(2f)); lineTo(X(14f), Y(7f)); lineTo(X(19f), Y(7f))
            }
            c.drawPath(p, paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(cf: android.graphics.ColorFilter?) { paint.colorFilter = cf }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }
}
