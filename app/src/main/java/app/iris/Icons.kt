package app.iris

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Site icons for the home page: the site's own (apple-touch-icon, then <link rel=icon>, then
 * /favicon.ico), fetched once without cookies and kept in files/icons. None found: a letter tile.
 */
object Icons {
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private val mem = HashMap<String, Bitmap?>()
    private val waiting = HashMap<String, MutableList<(Bitmap?) -> Unit>>()

    fun host(url: String): String = Uri.parse(url).host ?: url

    private fun file(c: Context, host: String) = File(File(c.filesDir, "icons").apply { mkdirs() }, "$host.png")
    private fun miss(c: Context, host: String) = File(File(c.filesDir, "icons").apply { mkdirs() }, "$host.none")

    /** An icon already kept on the phone, without fetching (lists of many sites, as the history). */
    fun peek(c: Context, url: String): Bitmap? {
        val host = host(url)
        mem[host]?.let { return it }
        val f = file(c, host)
        return if (f.exists()) runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull()?.also { mem[host] = it } else null
    }

    fun get(c: Context, url: String, done: (Bitmap?) -> Unit) {
        val host = host(url)
        if (mem.containsKey(host)) { done(mem[host]); return }
        waiting[host]?.let { it += done; return }
        waiting[host] = mutableListOf(done)
        val app = c.applicationContext
        pool.execute {
            val f = file(app, host)
            val none = miss(app, host)
            val bmp: Bitmap? = when {
                f.exists() -> BitmapFactory.decodeFile(f.path)
                none.exists() && System.currentTimeMillis() - none.lastModified() < 7L * 86400_000 -> null
                else -> {
                    val got = runCatching { fetch(url) }.getOrNull()
                    if (got != null) {
                        runCatching { f.outputStream().use { got.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                        none.delete()
                    } else runCatching { none.writeText("") }
                    got
                }
            }
            main.post {
                mem[host] = bmp
                waiting.remove(host)?.forEach { it(bmp) }
            }
        }
    }

    private val colors = HashMap<String, Int?>()

    /**
     * A site's colour, from its icon: the commonest clear colour in it (near-white and see-through
     * pixels left out), or null when the icon has none.
     */
    fun colorOf(url: String, bmp: Bitmap): Int? {
        val host = host(url)
        if (colors.containsKey(host)) return colors[host]
        val small = Bitmap.createScaledBitmap(bmp, 24, 24, true)
        val count = HashMap<Int, Int>()
        for (y in 0 until small.height) for (x in 0 until small.width) {
            val p = small.getPixel(x, y)
            if (android.graphics.Color.alpha(p) < 160) continue
            val r = android.graphics.Color.red(p); val g = android.graphics.Color.green(p); val b = android.graphics.Color.blue(p)
            if (r > 230 && g > 230 && b > 230) continue
            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            val sat = maxOf(r, g, b) - minOf(r, g, b)
            count[key] = (count[key] ?: 0) + 1 + sat / 48   // a little weight to colour over grey
        }
        val best = count.maxByOrNull { it.value }?.key
        val c = best?.let {
            android.graphics.Color.rgb(((it shr 8) and 15) * 17, ((it shr 4) and 15) * 17, (it and 15) * 17)
        }
        colors[host] = c
        return c
    }

    fun has(c: Context, url: String) = file(c, host(url)).exists()

    /** An icon the page itself sent (a data: URL of a PNG): kept, and used from now on. */
    fun save(c: Context, url: String, dataUrl: String) {
        val b64 = dataUrl.substringAfter("base64,", "")
        if (b64.isEmpty()) return
        val host = host(url)
        val app = c.applicationContext
        pool.execute {
            val bmp = runCatching {
                val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()?.takeIf { it.width >= 16 } ?: return@execute
            runCatching { file(app, host).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            miss(app, host).delete()
            main.post { mem[host] = bmp; colors.remove(host) }
        }
    }

    /** Forget a site's icon (to fetch it again). */
    fun forget(c: Context, url: String) {
        val host = host(url)
        mem.remove(host)
        file(c, host).delete()
        miss(c, host).delete()
    }

    private fun open(u: String): HttpURLConnection = (URL(u).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000
        readTimeout = 8000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile; rv:161.0) Gecko/161.0 Firefox/161.0")
    }

    private fun image(u: String): Bitmap? = runCatching {
        val c = open(u)
        try { if (c.responseCode / 100 != 2) null else c.inputStream.use { BitmapFactory.decodeStream(it) } } finally { c.disconnect() }
    }.getOrNull()?.takeIf { it.width >= 16 }

    private fun fetch(url: String): Bitmap? {
        val base = URL(url)
        val origin = "${base.protocol}://${base.authority}/"
        val html = runCatching {
            val c = open(origin)
            try {
                c.inputStream.use { s ->
                    val buf = ByteArray(96 * 1024)
                    var n = 0
                    while (n < buf.size) { val r = s.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                    String(buf, 0, n, Charsets.UTF_8)
                }
            } finally { c.disconnect() }
        }.getOrDefault("")
        val links = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html).map { it.value }.toList()
        fun hrefs(rel: Regex) = links.filter { rel.containsMatchIn(attr(it, "rel")) }.map { attr(it, "href") }.filter { it.isNotBlank() }
        val tries = hrefs(Regex("apple-touch-icon", RegexOption.IGNORE_CASE)) +
            hrefs(Regex("(^|\\s)icon(\\s|$)", RegexOption.IGNORE_CASE)) + listOf("/favicon.ico")
        for (h in tries) {
            if (h.endsWith(".svg", true) || h.startsWith("data:")) continue
            val u = runCatching { URL(URL(origin), h.replace("&amp;", "&")).toString() }.getOrNull() ?: continue
            image(u)?.let { return it }
        }
        return null
    }

    private fun attr(tag: String, name: String): String =
        Regex("\\b$name\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE).find(tag)
            ?.let { m -> m.groupValues[2].ifEmpty { m.groupValues[3] }.ifEmpty { m.groupValues[4] } } ?: ""
}
