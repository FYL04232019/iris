package app.iris

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import org.mozilla.geckoview.StorageController.ClearFlags
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 设置: a page of its own (as 诊断). 网站数据: 清除缓存 (every site's cached images and files; no one is
 * signed out) and 清除数据 (a site's cookies and storage, or every site's), as Chrome and Firefox
 * do it. Scripts' values live in Iris's own extension and are never touched.
 * 备份与恢复: the home page's sites and tags, to a file and back.
 */
class SettingsActivity : Activity() {
    private lateinit var body: LinearLayout
    private lateinit var title: android.widget.TextView
    private var inData = false
    private var inAi = false
    private var dataAsk = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        Nav.load(c)
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.BG) }
        val bar = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 8), Ui.dp(c, 4)) }
        bar.addView(Ico.view(c, R.drawable.ic_back, Ui.FG, 24).apply { background = Ui.ripple(c); setOnClickListener { back() } },
            LinearLayout.LayoutParams(Ui.dp(c, 48), Ui.dp(c, 48)))
        title = Ui.text(c, "设置", 18f, Ui.FG, bold = true)
        bar.addView(title, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = Ui.dp(c, 4) })
        root.addView(bar)
        body = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(c, 12), Ui.dp(c, 4), Ui.dp(c, 12), Ui.dp(c, 16)) }
        root.addView(ScrollView(c).apply { isVerticalScrollBarEnabled = false; addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        Ui.fitBars(root, bar, Ui.dp(c, 4))
        setContentView(root)
        Ui.darkBarIcons(this)
        if (intent.getBooleanExtra(AI, false)) providers() else main()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = back()

    private fun back() { if (inData || inAi && !intent.getBooleanExtra(AI, false)) main() else finish() }

    private fun label(text: String, top: Int = 8) {
        body.addView(Ui.text(this, text, 12f, Ui.ACCENT, bold = true),
            LinearLayout.LayoutParams(-1, -2).apply { leftMargin = Ui.dp(this@SettingsActivity, 6); topMargin = Ui.dp(this@SettingsActivity, top); bottomMargin = Ui.dp(this@SettingsActivity, 6) })
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.round(this@SettingsActivity, Ui.CARD, 14)
        clipToOutline = true
    }.also { body.addView(it, LinearLayout.LayoutParams(-1, -2)) }

    /** A list item: [icon] (or a site's own), its name, a line under it (if any), › when it leads on. */
    private fun item(box: LinearLayout, name: String, sub: String? = null, icon: Int? = null, site: String? = null,
                     danger: Boolean = false, more: Boolean = false, go: () -> Unit) {
        val c = this
        if (box.childCount > 0) box.addView(View(c).apply { setBackgroundColor(0xFFEEF0F4.toInt()) }, LinearLayout.LayoutParams(-1, 1))
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 8))
            background = Ui.ripple(c)
            setOnClickListener { go() }
        }
        if (icon != null) row.addView(Ico.view(c, icon, Ui.MUTED, 24), LinearLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24)).apply { rightMargin = Ui.dp(c, 16) })
        if (site != null) row.addView(android.widget.ImageView(c).apply {
            val b = Icons.peek(c, "https://$site/")
            if (b != null) setImageBitmap(b) else setImageDrawable(Ico.of(c, R.drawable.ic_web, Ui.MUTED))
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, Ui.dp(c, 6).toFloat())
            }
            clipToOutline = true
        }, LinearLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24)).apply { rightMargin = Ui.dp(c, 16) })
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(c, name, 15f, if (danger) Ui.DANGER else Ui.FG).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        if (sub != null) col.addView(Ui.text(c, sub, 12f, Ui.MUTED))
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        if (more) row.addView(Ico.view(c, R.drawable.ic_chevron_right, Ui.MUTED, 24), LinearLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24)))
        box.addView(row, LinearLayout.LayoutParams(-1, Ui.dp(c, if (sub != null) 72 else 56)))
    }

    private fun main() {
        inData = false; inAi = false
        title.text = "设置"
        body.removeAllViews()
        label("网站数据", 4)
        val box = card()
        item(box, "清除缓存", "图片和文件，不会退出登录", icon = R.drawable.ic_image) {
            Sheet(this, "清除缓存？").apply {
                note("不会退出登录。")
                buttons("取消" to { true }, "清除" to { clear(null, ClearFlags.ALL_CACHES); true })
            }.show()
        }
        item(box, "清除数据", "Cookie 和网站存储", icon = R.drawable.ic_cookie, more = true) { data() }
        label("备份与恢复", 14)
        val nav = card()
        item(nav, "导入导航", "从文件恢复站点和标签", icon = R.drawable.ic_import) { importNav() }
        item(nav, "导出导航", "把站点和标签存成文件", icon = R.drawable.ic_export) { exportNav() }
        label("AI", 14)
        item(card(), "服务商", Ai.ready(this).joinToString("、") { it.name }.ifEmpty { "未设置" }, icon = R.drawable.ic_ai, more = true) { providers() }
    }

    // ---- AI: the services, a key for each ----

    private fun providers() {
        inAi = true
        title.text = "服务商"
        body.removeAllViews()
        val rows = Rows(this)
        Ai.all(this).forEach { p -> rows.item(p.name, if (Ai.hasKey(this, p.id)) "已设置" else "未设置", trail = Rows.arrow(this)) { provider(p) } }
        rows.item("自定义", trail = Rows.arrow(this)) { provider(null) }
        body.addView(rows, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(this@SettingsActivity, 4) })
    }

    /** One service's key (of the user's own, its name and address too); null: a new one of their own. */
    private fun provider(p: Ai.Provider?) {
        val c = this
        val own = p == null || p.custom
        val had = p != null && Ai.hasKey(c, p.id)
        Sheet(c, p?.name ?: "自定义").apply {
            val name = if (own) field("名称", p?.name.orEmpty()) else null
            val base = if (own) field("接口地址", p?.base.orEmpty(), uri = true) else null
            // Never shown again once kept; the keyboard is asked not to learn it.
            val key = field(if (had) "API Key（已设置）" else "API Key").apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                typeface = android.graphics.Typeface.DEFAULT
                imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
            fun no(why: String): Boolean { Toast.makeText(c, why, Toast.LENGTH_SHORT).show(); return false }
            fun save(): Boolean {
                val k = key.text.filterNot { it.isWhitespace() }.toString()
                if (k.any { it.code !in 33..126 }) return no("API Key 里有不能用的字")
                var id = p?.id
                if (own) {
                    val n = name!!.text.toString().trim().ifEmpty { return no("请填名称") }
                    val u = Ai.address(base!!.text.toString()) ?: return no("接口地址要以 https:// 开头")
                    // The key kept was given for the old address: it does not go to another one.
                    if (k.isEmpty() && (!had || u != p!!.base)) return no(if (had) "换了地址，请重新填 API Key" else "请填 API Key")
                    // The key first: were it not kept, the old one must not go to the new address.
                    if (k.isNotEmpty()) { id = id ?: Ai.newId(); if (!Ai.setKey(c, id, k)) return no("没能加密保存") }
                    Ai.putCustom(c, id, n, u)
                } else {
                    if (k.isEmpty()) return had || no("请填 API Key")
                    if (!Ai.setKey(c, id!!, k)) return no("没能加密保存")
                }
                providers()
                return true
            }
            buttons("取消" to { true }, "保存" to { save() },
                left = if (had || p?.custom == true) "删除" to { Ai.drop(c, p!!); providers() } else null)
        }.show()
    }

    // Export / import: a JSON file the user picks (Android's own file picker). The home page draws itself again on coming back to it.
    private fun exportNav() {
        val day = SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Date())
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE, "iris-导航-$day.json"), EXPORT)
    }

    private fun importNav() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), IMPORT)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            EXPORT -> runCatching {
                contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Nav.toJson().toByteArray()) }
            }.onSuccess { toast("已导出") }.onFailure { toast("导出失败：${it.message}") }
            IMPORT -> {
                val d = runCatching {
                    Nav.parse(contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) })
                }.getOrElse { toast("这不是 Iris 导出的导航文件"); return }
                val tags = d.sites.flatMap { it.tags }.distinct().size
                Sheet(this, "导入导航").apply {
                    note("文件里有 ${d.sites.size} 个站点、$tags 个标签。合并：加上这里没有的站点；覆盖：换成文件里的。")
                    buttons("取消" to { true }, "覆盖" to { Nav.replace(d); imported(); true }, "合并" to { Nav.merge(d); imported(); true })
                }.show()
            }
        }
    }

    private fun imported() { Nav.save(this); toast("已导入") }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    /** 清除数据: 全部网站, then each site visited (from the history), with a search. */
    private fun data() {
        val c = this
        inData = true
        title.text = "清除数据"
        body.removeAllViews()
        // Filled once the sites are known: 全部网站 needs all of them.
        val mine = ++dataAsk
        History.hosts(c) { hosts ->
            if (!inData || mine != dataAsk) return@hosts
            if (hosts == null) body.addView(Ui.text(c, "读取失败", 13f, Ui.MUTED)) else data(hosts.map(::baseDomain).distinct())
        }
    }

    private fun data(sites: List<String>) {
        val c = this
        val search = EditText(c).apply {
            hint = "搜索网站"
            setSingleLine()
            textSize = 15f
            background = Ui.round(c, Ui.CARD, 28)
            setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), 0)
            setCompoundDrawablesRelativeWithIntrinsicBounds(Ico.of(c, R.drawable.ic_search, Ui.MUTED), null, null, null)
            compoundDrawablePadding = Ui.dp(c, 12)
        }
        body.addView(search, LinearLayout.LayoutParams(-1, Ui.dp(c, 56)).apply { bottomMargin = Ui.dp(c, 12) })
        item(card(), "全部网站", danger = true) {
            Sheet(c, "清除全部网站的数据？").apply {
                note("所有网站都会退出登录。脚本的存值不受影响。")
                buttons("取消" to { true }, "清除" to { clearAll(sites); true }, danger = true)
            }.show()
        }
        val head = Ui.text(c, "网站", 12f, Ui.ACCENT, bold = true)
        body.addView(head, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = Ui.dp(c, 6); topMargin = Ui.dp(c, 14); bottomMargin = Ui.dp(c, 6) })
        val list = card()
        fun paint() {
            list.removeAllViews()
            val q = search.text.toString().trim().lowercase()
            val shown = sites.filter { q.isEmpty() || it.contains(q) }
            head.visibility = if (shown.isEmpty()) View.GONE else View.VISIBLE
            list.visibility = head.visibility
            shown.forEach { s ->
                item(list, s, site = s) {
                    Sheet(c, "清除 $s 的数据？").apply {
                        note("会退出登录。")
                        buttons("取消" to { true }, "清除" to { clear(s, SITE); true })
                    }.show()
                }
            }
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, st: Int, b: Int, n: Int) {}
            override fun onTextChanged(t: CharSequence?, st: Int, b: Int, n: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) = paint()
        })
        paint()
    }

    /** [site] null: every site. */
    private fun clear(site: String?, flags: Long) {
        val sc = IrisApp.instance.runtime.storageController
        val r = if (site == null) sc.clearData(flags) else sc.clearDataFromBaseDomain(site, flags)
        Diag.add("Iris", "info", "", "", if (flags == ClearFlags.ALL_CACHES) "清除缓存" else "清除数据：$site")
        r.accept({ done() }, { e -> failed(e) })
    }

    /**
     * Every site's: cookies of all sites at once (the extension keeps none); storage site by site, never
     * all at once, since Iris's own extension (the scripts' values) keeps its storage too.
     */
    private fun clearAll(sites: List<String>) {
        val sc = IrisApp.instance.runtime.storageController
        Diag.add("Iris", "info", "", "", "清除数据：全部网站（${sites.size} 个）")
        var r = sc.clearData(ClearFlags.COOKIES or ClearFlags.AUTH_SESSIONS)
        sites.forEach { s -> r = r.then<Void> { sc.clearDataFromBaseDomain(s, SITE) } }
        r.accept({ done() }, { e -> failed(e) })
    }

    private fun done() = runOnUiThread { Toast.makeText(this, "已清除", Toast.LENGTH_SHORT).show() }

    private fun failed(e: Throwable?) = runOnUiThread {
        Diag.add("Iris", "error", "", "", "清除失败：" + (e?.message ?: e))
        Toast.makeText(this, "清除失败", Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val EXPORT = 1
        const val IMPORT = 2
        /** Opened at 服务商 (extra). */
        const val AI = "ai"

        /** A site's data: cookies, storage (localStorage, IndexedDB…), signed-in sessions. */
        val SITE: Long = ClearFlags.COOKIES or ClearFlags.DOM_STORAGES or ClearFlags.AUTH_SESSIONS

        /** Two-part endings under which a site is three labels (www.example.com.cn → example.com.cn). */
        private val TWO = setOf(
            "com.cn", "net.cn", "org.cn", "gov.cn", "edu.cn", "ac.cn",
            "com.hk", "org.hk", "net.hk", "com.tw", "org.tw", "net.tw", "com.mo",
            "co.uk", "org.uk", "ac.uk", "co.jp", "ne.jp", "or.jp", "ac.jp",
            "co.kr", "or.kr", "com.au", "net.au", "org.au", "com.sg", "com.my",
            "com.br", "co.in", "co.nz", "com.ru", "co.id", "com.vn", "com.ph",
        )

        /** The site a host belongs to (m.example.com → example.com); an address or a bare name as it is. */
        fun baseDomain(host: String): String {
            val h = host.trimEnd('.').lowercase()
            if (h.isEmpty() || !h.contains('.') || h.contains(':') || h.all { it.isDigit() || it == '.' }) return h
            val p = h.split('.')
            if (p.size <= 2) return h
            val n = if (p.takeLast(2).joinToString(".") in TWO) 3 else 2
            return p.takeLast(n).joinToString(".")
        }
    }
}
