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
 * (files/appicons). PNG, JPEG, WebP; an SVG, or anything that will not decode, leaves the letter.
 */
object AppIcons {
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val mem = HashMap<String, Bitmap>()

    private fun file(c: Context, src: String) = File(File(c.filesDir, "appicons").apply { mkdirs() }, Integer.toHexString(src.hashCode()) + ".png")

    private fun decode(bytes: ByteArray): Bitmap? = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()?.takeIf { it.width >= 8 }

    /** [done] only when there is an icon (on the main thread). */
    fun get(c: Context, sc: Script, done: (Bitmap) -> Unit) {
        val src = sc.meta.icon ?: return
        mem[src]?.let { done(it); return }
        if (src.startsWith("data:")) {
            if (!src.substringBefore(',').contains("base64")) return
            val bmp = runCatching { decode(android.util.Base64.decode(src.substringAfter(','), android.util.Base64.DEFAULT)) }.getOrNull() ?: return
            mem[src] = bmp
            done(bmp)
            return
        }
        if (!src.startsWith("https://") && !src.startsWith("http://")) return
        val app = c.applicationContext
        pool.execute {
            val f = file(app, src)
            val bmp = (if (f.exists()) decode(f.readBytes()) else null) ?: runCatching {
                val conn = (URL(src).openConnection() as HttpURLConnection).apply { connectTimeout = 10000; readTimeout = 15000 }
                try {
                    if (conn.responseCode / 100 != 2) null else conn.inputStream.use { it.readBytes() }.let { b -> decode(b)?.also { f.writeBytes(b) } }
                } finally { conn.disconnect() }
            }.getOrNull()
            if (bmp != null) main.post { mem[src] = bmp; done(bmp) }
        }
    }
}
