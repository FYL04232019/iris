package app.iris

import android.app.Activity
import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/**
 * 插件: Firefox add-ons from addons.mozilla.org (signed by Mozilla: Gecko installs no other). Added
 * from the store (its 添加到 Firefox fetches the .xpi; Iris hands it to Gecko), asked first (what it
 * may do); listed in 插件 (on or off, 设置, 检查更新, 卸载); one with a toolbar button is first in a
 * page's menu, its panel in a sheet. Iris's own script engine is not one of them.
 */
object Addons {
    private const val OWN = "test@iris.app"
    const val STORE = "https://addons.mozilla.org/zh-CN/android/"

    private fun ctl() = IrisApp.instance.runtime.webExtensionController
    /** The add-ons installed (not Iris's own), by id, in the order Gecko lists them. */
    val list = LinkedHashMap<String, WebExtension>()
    /** Their toolbar buttons (the default one each, as the add-on set it). */
    val actions = LinkedHashMap<String, WebExtension.Action>()
    private val wired = HashSet<WebExtension>()

    fun init() {
        ctl().setPromptDelegate(prompt)
        refresh()
    }

    fun refresh(done: (() -> Unit)? = null) {
        ctl().list().accept({ all ->
            list.clear()
            all.orEmpty().filter { it.id != OWN }.forEach { e -> list[e.id] = e; wire(e) }
            actions.keys.retainAll(list.keys)
            done?.invoke()
        }, { done?.invoke() })
    }

    private fun wire(e: WebExtension) {
        if (!wired.add(e)) return
        e.setActionDelegate(object : WebExtension.ActionDelegate {
            override fun onBrowserAction(ext: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
                if (session == null) actions[ext.id] = action
            }
            override fun onTogglePopup(ext: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession>? = popup(ext, "toggle")
            override fun onOpenPopup(ext: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession>? = popup(ext, "open")
        })
        Tabs.attach(e, scripted = false)
    }

    /** A page's menu: the add-ons with a button, on (and their buttons). */
    fun buttons(): List<Pair<WebExtension, WebExtension.Action>> =
        actions.mapNotNull { (id, act) -> list[id]?.takeIf { it.metaData.enabled }?.let { it to act } }

    /** Its icon, at [px] (on the main thread once there). */
    fun icon(e: WebExtension, px: Int, set: (Bitmap) -> Unit) {
        runCatching { e.metaData.icon.getBitmap(px).accept({ b -> if (b != null) set(b) }, { }) }
    }

    fun actionIcon(a: WebExtension.Action, px: Int, set: (Bitmap) -> Unit) {
        runCatching { a.icon?.getBitmap(px)?.accept({ b -> if (b != null) set(b) }, { }) }
    }

    /** A page sent the store's .xpi (or a link to one): Gecko installs it, asking first. */
    fun install(a: Activity, url: String) {
        Diag.add("Iris", "info", "", url, "安装插件")
        ctl().install(url, WebExtensionController.INSTALLATION_METHOD_MANAGER).accept({ e ->
            refresh()
            if (e != null) a.runOnUiThread { Toast.makeText(a, "已添加 " + e.metaData.name, Toast.LENGTH_SHORT).show() }
        }, { err ->
            val why = (err as? WebExtension.InstallException)?.let { if (it.code == WebExtension.InstallException.ErrorCodes.ERROR_USER_CANCELED) null else "没装上（" + it.code + "）" }
                ?: if (err is WebExtension.InstallException) null else "没装上：" + err?.message
            if (why != null) a.runOnUiThread { Toast.makeText(a, why, Toast.LENGTH_LONG).show() }
            Diag.add("Iris", "warn", "", url, "插件没装上：" + err)
        })
    }

    fun isXpi(url: String?, mime: String?) =
        mime == "application/x-xpinstall" || (url != null && url.substringBefore('?').endsWith(".xpi", ignoreCase = true))

    // ---- what it may do, in words ----
    private val WORDS = mapOf(
        "tabs" to "访问浏览器标签", "history" to "访问浏览历史", "topSites" to "访问浏览历史",
        "bookmarks" to "读取和修改书签", "downloads" to "下载文件，读取和修改下载记录", "downloads.open" to "打开下载到本机的文件",
        "clipboardRead" to "读取剪贴板", "clipboardWrite" to "写入剪贴板", "notifications" to "向你显示通知",
        "geolocation" to "访问你的位置", "privacy" to "读取和修改隐私设置", "proxy" to "控制浏览器的代理设置",
        "nativeMessaging" to "和 Iris 以外的程序交换消息", "browsingData" to "清除浏览历史、Cookie 和相关数据",
        "management" to "查看和管理其他插件", "webNavigation" to "在打开网页时访问浏览器活动", "unlimitedStorage" to "存储不限量的数据",
        "declarativeNetRequest" to "拦截任何网页上的内容", "declarativeNetRequestFeedback" to "读取你的浏览历史",
        "sessions" to "访问最近关闭的标签", "tabHide" to "隐藏和显示标签", "find" to "读取所有打开的标签里的文字",
        "dns" to "查询域名和 IP 地址", "pkcs11" to "提供加密认证服务", "userScripts" to "运行未经审核的第三方脚本",
    )

    private fun words(perms: Array<String>, origins: Array<String>, data: Array<String>): List<String> {
        val out = mutableListOf<String>()
        val all = origins.any { it == "<all_urls>" || it.startsWith("*://*/") || it == "http://*/*" || it == "https://*/*" }
        if (all) out += "读取和更改所有网站上的数据"
        else if (origins.isNotEmpty()) {
            val hosts = origins.map { it.substringAfter("://").substringBefore('/').removePrefix("*.") }.distinct()
            out += "读取和更改 " + hosts.take(3).joinToString("、") + (if (hosts.size > 3) " 等 " + hosts.size + " 个网站" else "") + " 上的数据"
        }
        perms.forEach { p -> WORDS[p]?.let { if (it !in out) out += it } }
        if (data.isNotEmpty() && !(data.size == 1 && data[0] == "none")) out += "收集数据：" + data.joinToString("、")
        return out
    }

    /** What it may do, asked in a sheet over what is on screen: [yes] or no (closing it is no). */
    private fun ask(e: WebExtension, title: String, list: List<String>, verb: String, answer: (Boolean) -> Unit) {
        val a = IrisApp.instance.top
        if (a == null) { answer(false); return }
        a.runOnUiThread {
            var said = false
            val sh = Sheet(a, null)
            val head = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(a, 6), Ui.dp(a, 4), Ui.dp(a, 6), Ui.dp(a, 12)) }
            val img = ImageView(a).apply { setImageDrawable(a.getDrawable(R.drawable.ic_puzzle)?.mutate()?.apply { setTint(Ui.MUTED) }) }
            icon(e, Ui.dp(a, 40)) { img.setImageBitmap(it) }
            head.addView(img, LinearLayout.LayoutParams(Ui.dp(a, 40), Ui.dp(a, 40)).apply { rightMargin = Ui.dp(a, 12) })
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            col.addView(Ui.text(a, e.metaData.name ?: e.id, 16f, Ui.FG, bold = true))
            col.addView(Ui.text(a, title, 13f, Ui.MUTED))
            head.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            sh.box.addView(head)
            if (list.isNotEmpty()) {
                sh.label("它需要：")
                list.forEach { sh.box.addView(Ui.text(a, it, 14f, Ui.FG), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 6) }) }
            }
            sh.onClose { if (!said) { said = true; answer(false) } }
            sh.buttons("取消" to { said = true; answer(false); true }, verb to { said = true; answer(true); true })
            sh.show()
        }
    }

    private val prompt = object : WebExtensionController.PromptDelegate {
        override fun onInstallPromptRequest(extension: WebExtension, permissions: Array<String>, origins: Array<String>, dataCollectionPermissions: Array<String>): GeckoResult<WebExtension.PermissionPromptResponse>? {
            val r = GeckoResult<WebExtension.PermissionPromptResponse>()
            ask(extension, "要添加吗", words(permissions, origins, dataCollectionPermissions), "添加") { yes ->
                r.complete(WebExtension.PermissionPromptResponse(yes, false, false))
            }
            return r
        }
        override fun onUpdatePrompt(extension: WebExtension, newPermissions: Array<String>, newOrigins: Array<String>, newDataCollectionPermissions: Array<String>): GeckoResult<AllowOrDeny>? {
            val r = GeckoResult<AllowOrDeny>()
            ask(extension, "新版本要更多权限", words(newPermissions, newOrigins, newDataCollectionPermissions), "更新") { yes ->
                r.complete(if (yes) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
            }
            return r
        }
        override fun onOptionalPrompt(extension: WebExtension, permissions: Array<String>, origins: Array<String>, dataCollectionPermissions: Array<String>): GeckoResult<AllowOrDeny>? {
            val r = GeckoResult<AllowOrDeny>()
            ask(extension, "要更多权限", words(permissions, origins, dataCollectionPermissions), "允许") { yes ->
                r.complete(if (yes) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
            }
            return r
        }
    }

    /** Its panel: its own page, in a sheet over what is on screen; the sheet gone, the page goes. */
    private fun popup(e: WebExtension, how: String): GeckoResult<GeckoSession>? {
        val name = e.metaData.name ?: e.id
        Diag.add("Iris", "info", "", "", "插件面板请求（$how）：$name")
        val a = IrisApp.instance.top
        if (a == null) { Diag.add("Iris", "warn", "", "", "插件面板没显示：没有前台页面"); return null }
        // Opened before it is handed over, as Firefox does: GeckoView loads the panel's page into it.
        val s = GeckoSession()
        runCatching { s.open(IrisApp.instance.runtime) }.onFailure { Diag.add("Iris", "warn", "", "", "插件面板会话打不开：$it"); return null }
        s.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) { Diag.add("Iris", "info", "", url, "插件面板开始加载") }
            override fun onPageStop(session: GeckoSession, success: Boolean) {
                Diag.add("Iris", if (success) "info" else "warn", "", "", if (success) "插件面板加载完成" else "插件面板加载失败")
            }
        }
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onCrash(session: GeckoSession) { Diag.add("Iris", "warn", "", "", "插件面板崩溃") }
            override fun onKill(session: GeckoSession) { Diag.add("Iris", "warn", "", "", "插件面板被系统结束") }
        }
        a.runOnUiThread {
            runCatching {
                val sh = Sheet(a, name)
                val v = GeckoView(a)
                sh.box.addView(v, LinearLayout.LayoutParams(-1, (a.resources.displayMetrics.heightPixels * 0.55f).toInt()))
                v.setSession(s)
                sh.onClose { runCatching { v.releaseSession() }; runCatching { s.close() } }
                sh.show()
                Diag.add("Iris", "info", "", "", "插件面板已显示")
            }.onFailure { Diag.add("Iris", "warn", "", "", "插件面板没显示：$it"); runCatching { s.close() } }
        }
        return GeckoResult.fromValue(s)
    }

    /**
     * Once a day (the first time Iris is opened that day), as Firefox does: each add-on updated if
     * there is a newer version; one that wants more than it was granted asks first (its sheet).
     */
    fun daily(c: android.content.Context) {
        val p = c.getSharedPreferences("addons", android.content.Context.MODE_PRIVATE)
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        if (p.getString("day", "") == today) return
        p.edit().putString("day", today).apply()
        refresh {
            list.values.toList().forEach { e ->
                val name = e.metaData.name ?: e.id
                ctl().update(e).accept({ n ->
                    if (n != null) { Diag.add("Iris", "info", "", "", "插件自动更新：$name → " + n.metaData.version); refresh() }
                }, { err -> Diag.add("Iris", "warn", "", "", "插件自动更新失败：$name：$err") })
            }
        }
    }

    // ---- 插件 ----
    /** The list: each on or off; tapped, its sheet. [open]: a page in a tab (the store, its 设置). */
    fun manage(a: Activity, open: (String) -> Unit) {
        val sh = Sheet(a, "插件")
        val rows = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        sh.box.addView(rows)
        fun fill() {
            rows.removeAllViews()
            if (list.isEmpty()) rows.addView(Ui.text(a, "还没有插件", 13f, Ui.MUTED).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, Ui.dp(a, 56)))
            list.values.forEach { e -> rows.addView(row(a, e, { sh.close(); detail(a, e, open) }) { on ->
                (if (on) ctl().enable(e, WebExtensionController.EnableSource.USER) else ctl().disable(e, WebExtensionController.EnableSource.USER)).accept({ refresh() }, { refresh() })
            }, LinearLayout.LayoutParams(-1, Ui.dp(a, 56))) }
        }
        fill()
        refresh { a.runOnUiThread { fill() } }
        sh.divider()
        sh.row("从商店添加") { open(STORE) }
        sh.show()
    }

    private fun row(a: Activity, e: WebExtension, tap: () -> Unit, flip: (Boolean) -> Unit): View {
        val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = Ui.ripple(a); setPadding(Ui.dp(a, 6), 0, Ui.dp(a, 6), 0); setOnClickListener { tap() } }
        val img = ImageView(a).apply { setImageDrawable(a.getDrawable(R.drawable.ic_puzzle)?.mutate()?.apply { setTint(Ui.MUTED) }) }
        icon(e, Ui.dp(a, 40)) { img.setImageBitmap(it) }
        r.addView(img, LinearLayout.LayoutParams(Ui.dp(a, 40), Ui.dp(a, 40)).apply { rightMargin = Ui.dp(a, 12) })
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(a, e.metaData.name ?: e.id, 15f, Ui.FG).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        col.addView(Ui.text(a, e.metaData.version, 12f, Ui.MUTED))
        r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = Sheet.Toggle(a, e.metaData.enabled)
        sw.setOnClickListener { sw.set(!sw.on); flip(sw.on) }
        r.addView(sw, LinearLayout.LayoutParams(Ui.dp(a, 52), Ui.dp(a, 32)))
        return r
    }

    private fun detail(a: Activity, e: WebExtension, open: (String) -> Unit) {
        Sheet(a, e.metaData.name ?: e.id).apply {
            e.metaData.optionsPageUrl?.let { u -> row("设置") { open(u) } }
            row("检查更新") {
                ctl().update(e).accept({ n ->
                    refresh()
                    a.runOnUiThread { Toast.makeText(a, if (n == null) "已是最新" else "已更新到 " + n.metaData.version, Toast.LENGTH_SHORT).show() }
                }, { err -> a.runOnUiThread { Toast.makeText(a, "检查失败", Toast.LENGTH_SHORT).show() }; Diag.add("Iris", "warn", "", "", "插件更新失败：" + err) })
            }
            row("卸载", danger = true) {
                Sheet.ask(a, "卸载 " + (e.metaData.name ?: e.id) + "？", null, "卸载") {
                    ctl().uninstall(e).accept({ list.remove(e.id); actions.remove(e.id); refresh() }, { refresh() })
                }
            }
        }.show()
    }
}
