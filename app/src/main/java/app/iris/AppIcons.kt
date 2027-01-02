package app.iris

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * The apps' own icons (@icon): a data: URL is read as it is; an address is fetched once and kept
 * (files/appicons). SVG is drawn at the size it is shown (sharp at any size); PNG, JPEG, WebP as
 * they are. Anything that will not decode leaves the letter.
 */
object AppIcons {
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val mem = HashMap<String, Bitmap>()

    private fun file(c: Context, src: String) = File(File(c.filesDir, "appicons").apply { mkdirs() }, Integer.toHexString(src.hashCode()) + ".img")

    private fun isSvg(b: ByteArray): Boolean {
        val head = String(b, 0, minOf(b.size, 512), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return head.startsWith("<svg") || (head.startsWith("<?xml") && head.contains("<svg"))
    }

    /** [px]: the size it is shown at (an SVG is drawn at exactly that). */
    private fun decode(bytes: ByteArray, px: Int): Bitmap? = runCatching {
        if (isSvg(bytes)) {
            val text = String(bytes, Charsets.UTF_8)
            val svg = com.caverock.androidsvg.SVG.getFromString(text)
            com.caverock.androidsvg.DashStart.fix(svg, text)
            svg.setDocumentWidth(px.toFloat())
            svg.setDocumentHeight(px.toFloat())
            val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            svg.renderToCanvas(android.graphics.Canvas(bmp))
            bmp
        } else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()?.takeIf { it.width >= 8 }

    /** A data: URL's bytes (base64, or percent-encoded text as SVG often is). */
    private fun dataBytes(src: String): ByteArray? = runCatching {
        val head = src.substringBefore(',')
        val body = src.substringAfter(',')
        if (head.contains(";base64")) android.util.Base64.decode(body, android.util.Base64.DEFAULT)
        else java.net.URLDecoder.decode(body.replace("+", "%2B"), "UTF-8").toByteArray(Charsets.UTF_8)
    }.getOrNull()

    /** [done] only when there is an icon (on the main thread). */
    fun get(c: Context, sc: Script, px: Int, done: (Bitmap) -> Unit) {
        val src = sc.meta.icon ?: return
        val key = "$px|$src"
        mem[key]?.let { done(it); return }
        if (src.startsWith("data:")) {
            val bmp = dataBytes(src)?.let { decode(it, px) } ?: return
            mem[key] = bmp
            done(bmp)
            return
        }
        if (!src.startsWith("https://") && !src.startsWith("http://")) return
        val app = c.applicationContext
        pool.execute {
            val f = file(app, src)
            val bmp = (if (f.exists()) decode(f.readBytes(), px) else null) ?: runCatching {
                val conn = (URL(src).openConnection() as HttpURLConnection).apply { connectTimeout = 10000; readTimeout = 15000 }
                try {
                    if (conn.responseCode / 100 != 2) null else conn.inputStream.use { it.readBytes() }.let { b -> decode(b, px)?.also { f.writeBytes(b) } }
                } finally { conn.disconnect() }
            }.getOrNull()
            if (bmp != null) main.post { mem[key] = bmp; done(bmp) }
        }
    }
}
