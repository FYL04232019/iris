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
 * phone's 下载 folder, as any browser's would. The last ones are listed in the page menu (tap: open).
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

    fun save(a: Activity, r: WebResponse) {
        val body = r.body
        val mime = header(r, "Content-Type")?.substringBefore(';')?.trim()?.lowercase()?.ifBlank { null }
        val name = nameOf(r, mime)
        if (body == null) { Toast.makeText(a, "下载失败：没有内容", Toast.LENGTH_LONG).show(); return }
        Toast.makeText(a, "下载中：$name", Toast.LENGTH_SHORT).show()
        val app = a.applicationContext
        pool.execute {
            val out = runCatching { write(app, name, mime ?: "application/octet-stream", body) }
            runCatching { body.close() }
            main.post {
                out.onSuccess { item ->
                    remember(app, item)
                    Toast.makeText(app, "已下载到「下载」：${item.name}", Toast.LENGTH_LONG).show()
                }.onFailure { Toast.makeText(app, "下载失败：${it.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun write(c: Context, name: String, mime: String, body: java.io.InputStream): Item {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val r = c.contentResolver
            val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("无法创建文件")
            try {
                r.openOutputStream(uri)!!.use { body.copyTo(it) }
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
        f.outputStream().use { body.copyTo(it) }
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
