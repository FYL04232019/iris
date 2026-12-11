package app.iris

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Installing a script: from a file (Android's picker), from an address, or a .user.js link opened
 * in the browser. Before it is installed the user sees what it asks for (where it runs, which
 * addresses it may reach, what it may use) and says yes.
 */
object ScriptInstall {
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** The address sheet (from 安装脚本 on the home page). [pickFile]: open the file picker. */
    fun open(a: Activity, pickFile: () -> Unit) {
        val s = Sheet(a, "安装应用")
        s.row("从文件选择 .user.js") { pickFile() }
        s.label("或者填脚本的网址")
        val f = s.field("https://…/xxx.user.js", uri = true)
        s.buttons("取消" to { true }, "下载" to go@{
            var u = f.text.toString().trim()
            if (u.isEmpty()) return@go false
            if (!u.contains("://")) u = "https://$u"
            fromUrl(a, u)
            true
        })
        s.show()
    }

    fun fromUrl(a: Activity, url: String) {
        Toast.makeText(a, "下载脚本中…", Toast.LENGTH_SHORT).show()
        pool.execute {
            val r = runCatching { fetch(url) }
            main.post {
                r.onSuccess { confirm(a, it, url) }
                    .onFailure { Toast.makeText(a, "下载失败：${it.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    fun fromText(a: Activity, code: String, source: String?) = confirm(a, code, source)

    private fun fetch(url: String): String {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
        }
        try {
            if (c.responseCode / 100 != 2) error("服务器返回 ${c.responseCode}")
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally { c.disconnect() }
    }

    private fun confirm(a: Activity, code: String, source: String?) {
        val meta = Meta.parse(code)
        if (meta == null) {
            Toast.makeText(a, "这不是油猴脚本（找不到 ==UserScript== 和 @name）", Toast.LENGTH_LONG).show()
            return
        }
        val old = Scripts.same(meta)
        val s = Sheet(a, (if (old != null) "更新 " else "安装 ") + meta.name)
        val where = (meta.match + meta.include).ifEmpty { listOf("（没写，哪里都不跑）") }
        s.note(buildString {
            if (old != null) append("已装 ${old.meta.version.ifBlank { "?" }} → 新的 ${meta.version.ifBlank { "?" }}\n")
            else if (meta.version.isNotBlank()) append("版本 ${meta.version}\n")
            if (meta.description.isNotBlank()) append(meta.description + "\n")
            append("\n在这些网页上运行：\n" + where.take(6).joinToString("\n") + (if (where.size > 6) "\n…等 ${where.size} 条" else ""))
            append("\n\n可以连接的网址：\n" + (meta.connect.ifEmpty { listOf("（无）") }).joinToString("、"))
            if (meta.connect.any { it.trim() == "*" }) append("（* = 任何网址）")
            append("\n\n用到的功能：\n" + (meta.grant.ifEmpty { listOf("（无）") }).joinToString("、"))
            if (meta.require.isNotEmpty()) append("\n\n注意：它用 @require 引入的外部代码 Iris 现在还不支持，可能跑不起来。")
        })
        s.buttons("取消" to { true }, (if (old != null) "更新" else "安装") to {
            Scripts.install(a, code, meta, source)
            Toast.makeText(a, (if (old != null) "已更新 " else "已安装 ") + meta.name, Toast.LENGTH_SHORT).show()
            (a as? MainActivity)?.refresh()
            true
        })
        s.show()
    }

    /** A script's own sheet: what it is; turn it on or off, update, remove. */
    fun manage(a: Activity, sc: Script, done: () -> Unit) {
        val s = Sheet(a, sc.meta.name)
        s.note(buildString {
            append("版本 ${sc.meta.version.ifBlank { "?" }}" + if (sc.enabled) "" else " · 已停用")
            if (sc.meta.description.isNotBlank()) append("\n" + sc.meta.description)
        })
        s.row(if (sc.enabled) "停用" else "启用") { Scripts.setEnabled(a, sc, !sc.enabled); done() }
        val secret = sc.id in Look.secretApps(a)
        s.row(if (secret) "取消隐私（已标为隐私）" else "标为隐私") { Look.setSecretApp(a, sc.id, !secret); done() }
        Scripts.updateFrom(sc)?.let { u -> s.row(ScriptUpdates.newer(a, sc)?.let { "新版 $it" } ?: "检查更新") { fromUrl(a, u) } }
        s.row("删除", danger = true) {
            Sheet.ask(a, "删除 ${sc.meta.name}", "它存下的数据也会一起删掉。", "删除") { Scripts.remove(a, sc); done() }
        }
        s.show()
    }
}
