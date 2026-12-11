package app.iris

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL

/**
 * Scripts' new versions, looked for once a day (the first time Iris is opened that day) at the
 * address in each script's own header (@updateURL / @downloadURL; none: not looked for). Only told
 * (a dot on its icon, 新版 in its sheet), never installed by itself. Only the script file is fetched.
 */
object ScriptUpdates {
    private fun prefs(c: Context) = c.getSharedPreferences("scriptUpdates", Context.MODE_PRIVATE)
    private fun today() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

    /** Where its header says to look: the full script (@downloadURL, else an @updateURL that is one). */
    fun address(s: Script): String? = s.meta.downloadURL ?: s.meta.updateURL?.takeIf { it.endsWith(".user.js") || it.endsWith(".meta.js") }

    /** The newer version there is, if one was found and it is still newer than the one installed. */
    fun newer(c: Context, s: Script): String? =
        prefs(c).getString(s.id, null)?.takeIf { Update.newer(it, s.meta.version) }

    fun daily(c: Context, done: () -> Unit) {
        val p = prefs(c)
        if (p.getString("day", "") == today()) return
        p.edit().putString("day", today()).apply()
        val todo = Scripts.list.mapNotNull { s -> address(s)?.let { s to it } }
        if (todo.isEmpty()) return
        Thread {
            var any = false
            todo.forEach { (s, u) ->
                runCatching { Meta.parse(fetch(u))?.version }.onSuccess { v ->
                    if (v != null && Update.newer(v, s.meta.version)) { p.edit().putString(s.id, v).apply(); any = true; Diag.add("Iris", "info", "", "", "脚本有新版：${s.meta.name} $v") }
                    else p.edit().remove(s.id).apply()
                }.onFailure { Diag.add("Iris", "warn", "", "", "脚本查更新失败：${s.meta.name}：$it") }
            }
            if (any) Handler(Looper.getMainLooper()).post(done)
        }.start()
    }

    private fun fetch(url: String): String {
        val c = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 15000; readTimeout = 30000; instanceFollowRedirects = true }
        try {
            if (c.responseCode / 100 != 2) error("服务器返回 ${c.responseCode}")
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally { c.disconnect() }
    }
}
