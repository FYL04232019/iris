package app.iris

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The home page, Iris's navigation site: a search/address box, then the sites in groups, four to a
 * row. Tap opens; long press edits or moves; + adds. Long press a group's name for the group.
 * Later the scripts (Consora, SiteFlow…) get their entries here too.
 */
class MainActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var search: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        Nav.load(c)
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(c, 16), Ui.dp(c, 12), Ui.dp(c, 16), Ui.dp(c, 24))
        }
        search = EditText(c).apply {
            hint = "搜索或输入网址"
            setSingleLine()
            textSize = 15f
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            background = Ui.round(c, Ui.CARD, 22)
            setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), 0)
            setOnEditorActionListener { _, _, _ ->
                val q = text.toString().trim()
                if (q.isNotEmpty()) { go(toUrl(q)); setText("") }
                true
            }
        }
        col.addView(search, LinearLayout.LayoutParams(-1, Ui.dp(c, 44)))
        list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(list, LinearLayout.LayoutParams(-1, -2))

        val tools = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false; gravity = Gravity.CENTER }
        listOf("导出" to { exportNav() }, "导入" to { importNav() }, "测试" to { test() }).forEach { (l, f) ->
            tools.addView(Ui.text(c, l, 13f, Ui.ACCENT, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0)
                background = Ui.ripple(c)
                setOnClickListener { f() }
            }, LinearLayout.LayoutParams(-2, Ui.dp(c, 36)))
        }
        col.addView(tools, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(c, 24) })

        val scroll = ScrollView(c).apply { isFillViewport = true; addView(col) }
        val outer = FrameLayout(c).apply { setBackgroundColor(Ui.BG); addView(scroll) }
        // + (bottom right, Material 3's FAB one size down): add a site, install an app, a new group.
        val fab = Ui.text(c, "+", 26f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            background = Ui.round(c, Ui.ACCENT, 14)
            elevation = Ui.dp(c, 3).toFloat()
            setOnClickListener { addMenu() }
        }
        outer.addView(fab, FrameLayout.LayoutParams(Ui.dp(c, 48), Ui.dp(c, 48), Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = Ui.dp(c, 16); bottomMargin = Ui.dp(c, 16)
        })
        // Above the gesture bar; the list's end clears the button.
        fab.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
            (v.layoutParams as FrameLayout.LayoutParams).bottomMargin = Ui.dp(c, 16) + b
            v.requestLayout()
            insets
        }
        col.setPadding(col.paddingLeft, col.paddingTop, col.paddingRight, Ui.dp(c, 88))
        Ui.fitBars(outer, col, col.paddingTop)
        setContentView(outer)
        Ui.darkBarIcons(this)

        IrisApp.instance.withTestExtension { }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun toUrl(q: String): String = when {
        q.contains("://") -> q
        !q.contains(' ') && q.contains('.') -> "https://$q"
        else -> "https://www.bing.com/search?q=" + java.net.URLEncoder.encode(q, "UTF-8")
    }

    private fun go(url: String, app: Boolean = false) =
        startActivity(Intent(this, BrowserActivity::class.java).putExtra("url", url).putExtra("app", app))

    fun refresh() = render()

    private fun render() {
        val c = this
        list.removeAllViews()
        Scripts.load(c)
        // The scripts first: each one a tile (tap: its sheet).
        if (Scripts.list.isNotEmpty()) {
            list.addView(Ui.text(c, "应用", 13f, Ui.MUTED, bold = true).apply { setPadding(Ui.dp(c, 4), 0, Ui.dp(c, 4), 0) },
                LinearLayout.LayoutParams(-1, Ui.dp(c, 36)).apply { topMargin = Ui.dp(c, 12) })
            val card = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.round(c, Ui.CARD, 16)
                setPadding(Ui.dp(c, 4), Ui.dp(c, 8), Ui.dp(c, 4), Ui.dp(c, 8))
            }
            Scripts.list.map { sc ->
                scriptTile(sc).apply {
                    // A script with a screen of its own opens it; long press (or any other script): its sheet.
                    setOnClickListener { if (sc.meta.home && sc.enabled) openHome(sc) else ScriptInstall.manage(c, sc) { render() } }
                    setOnLongClickListener { ScriptInstall.manage(c, sc) { render() }; true }
                }
            }.chunked(4).forEach { chunk ->
                val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
                chunk.forEach { row.addView(it, LinearLayout.LayoutParams(0, Ui.dp(c, 76), 1f)) }
                repeat(4 - chunk.size) { row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f)) }
                card.addView(row)
            }
            list.addView(card, LinearLayout.LayoutParams(-1, -2))
        }
        Nav.groups.forEachIndexed { gi, g ->
            list.addView(Ui.text(c, g.name, 13f, Ui.MUTED, bold = true).apply {
                setPadding(Ui.dp(c, 4), 0, Ui.dp(c, 4), 0)
                setOnLongClickListener { groupMenu(g); true }
                setOnClickListener { }
            }, LinearLayout.LayoutParams(-1, Ui.dp(c, 36)).apply { topMargin = Ui.dp(c, 12) })
            val card = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.round(c, Ui.CARD, 16)
                setPadding(Ui.dp(c, 4), Ui.dp(c, 8), Ui.dp(c, 4), Ui.dp(c, 8))
            }
            val tiles = g.sites.map { s -> tile(s.title, s.url, { go(s.url, s.app) }, { siteMenu(g, s) }) }
            if (tiles.isEmpty()) card.addView(Ui.text(c, "还没有站点", 13f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(-1, Ui.dp(c, 56)))
            tiles.chunked(4).forEach { chunk ->
                val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
                chunk.forEach { row.addView(it, LinearLayout.LayoutParams(0, Ui.dp(c, 76), 1f)) }
                repeat(4 - chunk.size) { row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f)) }
                card.addView(row)
            }
            list.addView(card, LinearLayout.LayoutParams(-1, -2))
        }
    }

    /** One site: its icon (or a letter, or + to add) and its name under it. */
    private fun tile(name: String, url: String?, open: () -> Unit, menu: (() -> Unit)?): View {
        val c = this
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = Ui.ripple(c)
            setOnClickListener { open() }
            if (menu != null) setOnLongClickListener { menu(); true }
        }
        val size = Ui.dp(c, 40)
        val face = FrameLayout(c)
        if (url == null) {
            face.addView(Ui.text(c, "+", 22f, Ui.ACCENT).apply { gravity = Gravity.CENTER; background = Ui.round(c, Ui.FIELD, 12) }, FrameLayout.LayoutParams(-1, -1))
        } else {
            val letter = Ui.text(c, (name.trim().firstOrNull() ?: Icons.host(url).first()).uppercase(), 17f, Color.WHITE, bold = true).apply {
                gravity = Gravity.CENTER
                background = Ui.round(c, tint(Icons.host(url)), 12)
            }
            face.addView(letter, FrameLayout.LayoutParams(-1, -1))
            Icons.get(c, url) { bmp: Bitmap? ->
                if (bmp != null) {
                    face.removeAllViews()
                    face.addView(ImageView(c).apply {
                        setImageBitmap(bmp)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        clipToOutline = true
                        background = Ui.round(c, Ui.FIELD, 12)
                        outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                        val p = if (bmp.width >= 96) 0 else Ui.dp(c, 6)
                        setPadding(p, p, p, p)
                    }, FrameLayout.LayoutParams(-1, -1))
                }
            }
        }
        box.addView(face, LinearLayout.LayoutParams(size, size))
        box.addView(Ui.text(c, name, 12f, Ui.FG).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(Ui.dp(c, 4), 0, Ui.dp(c, 4), 0)
        }, LinearLayout.LayoutParams(-1, Ui.dp(c, 20)).apply { topMargin = Ui.dp(c, 4) })
        return box
    }

    private fun scriptTile(sc: Script): View {
        val c = this
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = Ui.ripple(c)
            alpha = if (sc.enabled) 1f else 0.45f
        }
        box.addView(Ui.text(c, sc.meta.name.trim().take(1).uppercase(), 17f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = Ui.round(c, Ui.ACCENT, 12)
        }, LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40)))
        box.addView(Ui.text(c, sc.meta.name, 12f, Ui.FG).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(Ui.dp(c, 4), 0, Ui.dp(c, 4), 0)
        }, LinearLayout.LayoutParams(-1, Ui.dp(c, 20)).apply { topMargin = Ui.dp(c, 4) })
        return box
    }

    /** A script's own screen: Iris's page for it (the extension's home.html), shown as an app. */
    private fun openHome(sc: Script) {
        val base = IrisApp.instance.testExtension?.metaData?.baseUrl ?: run { toast("还没准备好，稍后再点"); return }
        // An app's screen runs under the status bar and the gesture bar; it is told both heights (CSS px).
        val ins = window.decorView.rootWindowInsets
        val d = resources.displayMetrics.density
        val top = Math.round((ins?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: 0) / d)
        val bottom = Math.round((ins?.getInsets(android.view.WindowInsets.Type.navigationBars())?.bottom ?: 0) / d)
        go(base.trimEnd('/') + "/home.html#" + sc.id + "&top=" + top + "&bottom=" + bottom, true)
    }

    private fun pickScript() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), SCRIPT)
    }

    private fun tint(host: String): Int {
        val colors = intArrayOf(0xFF057394.toInt(), 0xFF3B6EA8.toInt(), 0xFF6750A4.toInt(), 0xFF8E4A6C.toInt(), 0xFF2E7D5B.toInt(), 0xFFA0522D.toInt())
        return colors[Math.floorMod(host.hashCode(), colors.size)]
    }

    private fun siteMenu(g: Group, s: Site) {
        val i = g.sites.indexOf(s)
        Sheet(this, s.title).apply {
            row("编辑") { SiteEdit.open(this@MainActivity, "", "", existing = g to s) { render() } }
            row("添加到桌面") { Shortcuts.pin(this@MainActivity, s.title, s.url, s.app) }
            if (i > 0) row("前移") { g.sites.removeAt(i); g.sites.add(i - 1, s); saved() }
            if (i < g.sites.size - 1) row("后移") { g.sites.removeAt(i); g.sites.add(i + 1, s); saved() }
            row("删除", danger = true) { g.sites.remove(s); saved() }
        }.show()
    }

    private fun groupMenu(g: Group) {
        val i = Nav.groups.indexOf(g)
        Sheet(this, g.name).apply {
            row("重命名") { nameGroup(g) }
            if (i > 0) row("上移") { Nav.groups.removeAt(i); Nav.groups.add(i - 1, g); saved() }
            if (i < Nav.groups.size - 1) row("下移") { Nav.groups.removeAt(i); Nav.groups.add(i + 1, g); saved() }
            if (Nav.groups.size > 1) row("删除分组", danger = true) {
                if (g.sites.isEmpty()) { Nav.groups.remove(g); saved() }
                else Sheet.ask(this@MainActivity, "删除分组「${g.name}」", "里面的 ${g.sites.size} 个站点也会一起删掉。", "删除") { Nav.groups.remove(g); saved() }
            }
        }.show()
    }

    private fun newGroup() = nameGroup(null)

    private fun addMenu() {
        Sheet(this, null).apply {
            row("添加站点") { SiteEdit.open(this@MainActivity, "", "", 0) { render() } }
            row("安装应用") { ScriptInstall.open(this@MainActivity) { pickScript() } }
            row("新建分组") { newGroup() }
        }.show()
    }

    private fun nameGroup(g: Group?) {
        val s = Sheet(this, if (g == null) "新建分组" else "重命名分组")
        val f = s.field("分组名称", g?.name ?: "")
        s.buttons("取消" to { true }, "保存" to save@{
            val n = f.text.toString().trim()
            if (n.isEmpty()) return@save false
            if (g == null) Nav.groups += Group(n) else g.name = n
            saved()
            true
        })
        s.show()
        f.requestFocus()
    }

    private fun saved() { Nav.save(this); render() }

    // Export / import: a JSON file the user picks (Android's own file picker).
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
            SCRIPT -> runCatching {
                contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
            }.onSuccess { ScriptInstall.fromText(this, it, null) }.onFailure { toast("读不了这个文件：${it.message}") }
            EXPORT -> runCatching {
                contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Nav.toJson().toByteArray()) }
            }.onSuccess { toast("已导出") }.onFailure { toast("导出失败：${it.message}") }
            IMPORT -> {
                val groups = runCatching {
                    Nav.parse(contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) })
                }.getOrElse { toast("这不是 Iris 导出的导航文件"); return }
                val n = groups.sumOf { it.sites.size }
                Sheet(this, "导入导航").apply {
                    note("文件里有 ${groups.size} 个分组、$n 个站点。合并：同名分组里加上没有的站点；覆盖：换成文件里的。")
                    buttons("取消" to { true }, "覆盖" to { Nav.replace(groups); saved(); true }, "合并" to { Nav.merge(groups); saved(); true })
                }.show()
            }
        }
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    /** The prototype's four checks, kept for later engine updates: the panel shows only on a page opened from here. */
    private fun test() {
        val prefs = getSharedPreferences("iris", MODE_PRIVATE)
        val s = Sheet(this, "运行测试")
        s.note("打开这个网址，页面顶上出四项检查：开头注入、带登录的后台请求、网页里执行代码、开关标签。")
        val f = s.field("https://", prefs.getString("lastUrl", "https://") ?: "https://", uri = true)
        s.buttons("取消" to { true }, "打开" to {
            var u = f.text.toString().trim()
            if (!u.contains("://")) u = "https://$u"
            prefs.edit().putString("lastUrl", u).apply()
            go(u.substringBefore('#') + "#iris-test")
            true
        })
        s.show()
    }

    companion object {
        const val EXPORT = 1
        const val IMPORT = 2
        const val SCRIPT = 3
    }
}
