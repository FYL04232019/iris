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

/**
 * The home page, Iris's navigation site: a search/address box, the apps, then the sites in blocks
 * by their tags. Tap opens; long press for its sheet, or drag it; + adds.
 */
class MainActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private lateinit var more: View
    /** Shown while 隐私遮挡 is on; tap: off. */
    private lateinit var eye: View
    private lateinit var fab: View
    /** The room the toolbar takes while it is up (0: down). */
    private var barSpace = 0
    private lateinit var outer: FrameLayout
    private lateinit var scroll: ScrollView
    private lateinit var backdrop: ImageView
    /** How many tabs are open (left of ⋯, while there are any); tap: the tab list. */
    private lateinit var tabsBtn: View
    private val tabsGlyph = Glyph(Ui.FG)
    private lateinit var toolbar: BottomBar
    private lateinit var edge: BottomEdge
    private lateinit var slide: PageSlide
    private lateinit var grid: TabGrid

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        Nav.load(c)
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 24))
        }
        search = EditText(c).apply {
            // A search box, not a form: no autofill offer when it is tapped.
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            hint = "搜索或输入网址"
            setSingleLine()
            textSize = 15f
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            background = Ui.round(c, Ui.CARD, 28)
            setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), 0)
            setOnEditorActionListener { _, _, _ ->
                val q = text.toString().trim()
                if (q.isNotEmpty()) { go(toUrl(q)); setText("") }
                true
            }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { suggest(s?.toString().orEmpty()) }
            })
        }
        // The search box, and ⋯ beside it for what is seldom used (export, import, the engine checks).
        val top = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false; gravity = Gravity.CENTER_VERTICAL }
        top.addView(search, LinearLayout.LayoutParams(0, Ui.dp(c, 56), 1f))
        more = Ico.view(c, R.drawable.ic_more, Ui.FG).apply {
            background = Ui.round(c, Ui.CARD, 28)
            setOnClickListener { moreMenu() }
        }
        eye = Ico.view(c, R.drawable.ic_eye, Color.WHITE).apply {
            background = Ui.round(c, Ui.ACCENT, 28)
            contentDescription = "关闭隐私遮挡"
            setOnClickListener { Look.setVeil(c, Look.VEIL_OFF); render() }
        }
        top.addView(eye, LinearLayout.LayoutParams(Ui.dp(c, 56), Ui.dp(c, 56)).apply { leftMargin = Ui.dp(c, 8) })
        tabsBtn = View(c).apply {
            foreground = android.graphics.drawable.LayerDrawable(arrayOf(tabsGlyph)).apply {
                val i = Ui.dp(c, 11); setLayerInset(0, i, i, i, i)
            }
            contentDescription = "标签"
            setOnClickListener { grid.show() }
            visibility = View.GONE
        }
        top.addView(tabsBtn, LinearLayout.LayoutParams(Ui.dp(c, 56), Ui.dp(c, 56)).apply { leftMargin = Ui.dp(c, 8) })
        top.addView(more, LinearLayout.LayoutParams(Ui.dp(c, 56), Ui.dp(c, 56)).apply { leftMargin = Ui.dp(c, 8) })
        col.addView(top, LinearLayout.LayoutParams(-1, Ui.dp(c, 56)))
        // What is typed, among the sites (收藏) and then the pages visited: under the box, as Edge's address bar.
        hints = Rows(c).apply { visibility = View.GONE }
        col.addView(hints, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(c, 8) })
        list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        col.clipChildren = false
        col.addView(list, LinearLayout.LayoutParams(-1, -2))

        scroll = ScrollView(c).apply { isFillViewport = true; addView(col) }
        // The background picture (外观 → 自选图片) sits behind everything.
        backdrop = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; visibility = View.GONE }
        outer = FrameLayout(c).apply { setBackgroundColor(Ui.BG); addView(backdrop, FrameLayout.LayoutParams(-1, -1)); addView(scroll) }
        // + (bottom right, Material 3's FAB, 56): add a site, install an app, a new group.
        fab = Ico.view(c, R.drawable.ic_add, Color.WHITE, 24).apply {
            background = Ui.round(c, Ui.ACCENT, 16)
            elevation = Ui.dp(c, 3).toFloat()
            setOnClickListener { addMenu() }
        }
        outer.addView(fab, FrameLayout.LayoutParams(Ui.dp(c, 56), Ui.dp(c, 56), Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = Ui.dp(c, 16); bottomMargin = Ui.dp(c, 16)
        })
        // Above the gesture bar; the list's end clears the button.
        fab.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
            (v.layoutParams as FrameLayout.LayoutParams).bottomMargin = Ui.dp(c, 16) + b + barSpace
            v.requestLayout()
            insets
        }
        col.setPadding(col.paddingLeft, col.paddingTop, col.paddingRight, Ui.dp(c, 88))
        Ui.fitBars(outer, col, col.paddingTop)
        setContentView(outer)
        Ui.darkBarIcons(this)
        TapAway.holdFocus(outer)

        // The bottom toolbar and swipe, as on a tab. This page is the one left of every tab, and
        // also what a new tab (＋) shows until a site is opened in it.
        grid = TabGrid(this, pick = { goTo(it) }, add = { newTab() })
        grid.after = { paintTabs() }
        toolbar = BottomBar(this,
            onBack = { },
            onForward = { toTabs() },
            onNew = { newTab() },
            onTabs = { grid.show() },
            onMenu = { moreMenu() },
            onAi = { AiPanel(this, talk, "AI", null, null) { go(it.url, it.app) }.show() },
        )
        // While the toolbar is up, + sits above it and the list can scroll clear of it.
        toolbar.onSpace = { space ->
            barSpace = space
            col.setPadding(col.paddingLeft, col.paddingTop, col.paddingRight, Ui.dp(c, 88) + space)
            fab.requestApplyInsets()
        }
        // The pages as cards (swipe along the bottom): this page (left of every tab), then every tab;
        // on a new tab, that tab is the card on screen.
        slide = PageSlide(this, outer, toolbar,
            pages = { listOf<org.mozilla.geckoview.GeckoSession?>(null) + Tabs.list },
            here = { if (homeTab() == null) 0 else Tabs.index + 1 },
            go = { s -> if (s == null) { Tabs.atHome = true; paintTabs() } else goTo(s) },
            before = { snapHome() },
            after = { paintTabs() },
            lead = PageSlide.Lead("首屏",
                on = { Look.dial(c) },
                here = { dialView() != null },
                picture = { DialView.picture(c, window.decorView.width, window.decorView.height) },
                open = { Tabs.atHome = true; paintTabs(); showDial(slideIn = false) },
            ),
        )
        edge = BottomEdge(this, toolbar, slide)
        applyLook()
        // 首屏表盘: over everything (the toolbar too) when Iris starts; a tap and the home page is there.
        if (savedInstanceState == null && Look.dial(c)) showDial(slideIn = false)

        IrisApp.instance.withTestExtension { }
    }

    /**
     * 首屏表盘 over everything (the toolbar too), the first card: a tap and the home page is there; a
     * swipe along the bottom, the cards, as on every page. [slideIn]: it comes in from the left.
     */
    private fun dialView(): DialView? {
        val decor = window.decorView as android.view.ViewGroup
        for (i in 0 until decor.childCount) (decor.getChildAt(i) as? DialView)?.let { return it }
        return null
    }

    private fun showDial(slideIn: Boolean) {
        val decor = window.decorView as android.view.ViewGroup
        if (dialView() != null) return
        val look = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(0, look)
        val dial = DialView(this) { window.insetsController?.setSystemBarsAppearance(if (busy) 0 else look, look); toolbar.flash() }
        dial.strip = slide
        dial.stripHeight = toolbar.stripHeight
        decor.addView(dial, FrameLayout.LayoutParams(-1, -1))
        if (slideIn) dial.slideIn()
    }

    override fun onResume() {
        super.onResume()
        // 表盘's card, tapped on a tab's cards: it shows now.
        if (DialView.pending) { DialView.pending = false; if (Look.dial(this)) showDial(slideIn = false) }
        Update.daily(this)
        Addons.daily(this)
        ScriptUpdates.daily(this) { render() }
        render()
        paintTabs()
        toolbar.sync()
        if (dialView() == null) toolbar.flash() // under 首屏: once it goes
        if (search.hasFocus()) outer.requestFocus()
    }

    /** The new tab (＋) this page is showing; null: this is the page left of every tab. */
    private fun homeTab() = if (Tabs.atHome) null else Tabs.current?.takeIf { Tabs.isHome(it) }

    /** The tab count, and the toolbar's arrows: → back to the tabs (from the page left of them). */
    private fun paintTabs() {
        val n = Tabs.list.size
        tabsGlyph.count = n
        tabsBtn.visibility = if (n > 0) View.VISIBLE else View.GONE
        toolbar.set(false, homeTab() == null && Tabs.current != null, n)
    }

    /** ＋: a new tab after the one on screen, showing this page. */
    private fun newTab() {
        snapHome()
        Tabs.newHome()
        scroll.scrollTo(0, 0)
        paintTabs()
    }

    /** To a tab: a new one stays on this page, any other is shown on the tabs' screen. */
    private fun goTo(s: org.mozilla.geckoview.GeckoSession) {
        Tabs.atHome = false
        Tabs.select(s)
        if (Tabs.isHome(s)) paintTabs() else toTabs()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onPause() {
        super.onPause()
        snapHome()
        slide.clear()
    }

    /** This page's picture: for swiping over to it, and for new tabs in the tab list. */
    private fun snapHome() {
        val v = outer
        if (v.width > 0 && v.height > 0) runCatching {
            val b = Bitmap.createBitmap(v.width / 2, v.height / 2, Bitmap.Config.ARGB_8888)
            val cv = android.graphics.Canvas(b)
            cv.drawColor(Ui.BG)
            cv.scale(0.5f, 0.5f)
            v.draw(cv)
            Tabs.home = b
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (grid.open) { grid.close(); return }
        if (slide.back()) return
        // Narrowing: a level up; from the top one, every site again.
        path?.let { narrow(if (it.isEmpty()) null else it.dropLast(1)); return }
        if (filter != null) { narrow(null); return }
        // On a new tab: back closes it (as on any tab at its start); its neighbour comes up.
        val t = homeTab()
        if (t != null) {
            Tabs.close(t)
            val n = Tabs.current
            when {
                n == null -> { Tabs.atHome = true; paintTabs() }
                Tabs.isHome(n) -> paintTabs()
                else -> toTabs()
            }
            return
        }
        @Suppress("DEPRECATION") super.onBackPressed()
    }

    /** To the tab on screen (no slide-in: the swipe already brought it). */
    private fun toTabs() {
        val s = Tabs.current ?: return
        Tabs.atHome = false
        if (Tabs.isHome(s)) { paintTabs(); return }
        startActivity(Intent(this, BrowserActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }


    private lateinit var hints: Rows
    private var asked: android.os.CancellationSignal? = null
    private var found = emptyList<History.Entry>()

    /**
     * Under the search box: the sites whose name or address has [q] in it (all of them), then up to 3
     * pages from history that are not among them. A site veiled by 隐私 is not offered. The history is
     * looked up in the background: until it answers, the pages found before that still match stay.
     */
    private fun suggest(q: String) {
        val c = this
        asked?.cancel()
        val k = q.trim().lowercase()
        if (k.isEmpty()) { found = emptyList(); hints.removeAllViews(); hints.visibility = View.GONE; return }
        val sites = Nav.sites.filter { (it.title.lowercase().contains(k) || it.url.lowercase().contains(k)) && !Look.hidesSite(c, it) }
        val known = sites.map { it.url }.toSet()
        if (Look.veil(c) == Look.VEIL_ALL) { found = emptyList(); offer(sites); return }
        found = found.filter { it.url !in known && (it.url.lowercase().contains(k) || it.title.lowercase().contains(k)) }
        offer(sites)
        val stop = android.os.CancellationSignal()
        asked = stop
        History.find(c, k, 3 + known.size, stop) { got ->
            val now = got.filter { it.url !in known }.take(3)
            if (now.map { it.url to it.title } != found.map { it.url to it.title }) { found = now; offer(sites) }
        }
    }

    /** The suggestions: [sites], then the pages [found]. */
    private fun offer(sites: List<Site>) {
        val c = this
        hints.removeAllViews()
        fun row(icon: Int, title: String, url: String, open: () -> Unit) =
            hints.item(title.ifBlank { url }, url.removePrefix("https://").removePrefix("http://").trimEnd('/'), Ico.view(c, icon, Ui.MUTED, 24)) {
                search.setText(""); search.clearFocus(); open()
            }
        sites.forEach { st -> row(R.drawable.ic_star_on, st.title, st.url) { go(st.url, st.app) } }
        found.forEach { p -> row(R.drawable.ic_history, p.title, p.url) { go(p.url) } }
        hints.visibility = if (hints.childCount == 0) View.GONE else View.VISIBLE
    }

    private fun toUrl(q: String): String = when {
        q.contains("://") -> q
        !q.contains(' ') && q.contains('.') -> "https://$q"
        else -> "https://www.bing.com/search?q=" + java.net.URLEncoder.encode(q, "UTF-8")
    }

    /** Opening a site: in the new tab this page is showing, else as a new tab. */
    private fun go(url: String, app: Boolean = false) {
        val t = homeTab()
        if (t != null) { Tabs.fill(t, url, app); toTabs(); return }
        startActivity(Intent(this, BrowserActivity::class.java).putExtra("url", url).putExtra("app", app))
    }

    /** AI: what was asked here, looking for a site. */
    private val talk = Talk(null)

    fun refresh() = render()

    /** What can be long-pressed and dragged on the page, as last laid out (for finding where a drag is). */
    private class Slot(val view: View, val section: String? = null, val site: Site? = null, val script: Script? = null)
    private val slots = mutableListOf<Slot>()

    /** Showing only the sites with this tag (tap a tag; ✕ to show all again). */
    private var filter: String? = null
    /** Narrowing tag by tag (tap a block's count): the tags picked so far, the top one first; null: not narrowing. */
    private var path: List<String>? = null

    /** Where the page was when the sites were narrowed or filtered: back there once they all show again. */
    private var before = 0

    /** To the level [to], or only the sites with [tag], from the page's top; neither: every site again, where the page was. */
    private fun narrow(to: List<String>?, tag: String? = null) {
        if (path == null && filter == null) before = scroll.scrollY
        path = to
        filter = tag
        render()
        if (to != null || tag != null) { scroll.scrollTo(0, 0); return }
        // Once the sites are laid out again (the page is too short until then).
        val y = before
        scroll.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                scroll.viewTreeObserver.removeOnPreDrawListener(this)
                scroll.scrollTo(0, y)
                return true
            }
        })
    }

    private fun render() {
        val c = this
        list.removeAllViews()
        slots.clear()
        Scripts.load(c)
        eye.visibility = if (Look.veil(c) == Look.VEIL_OFF) View.GONE else View.VISIBLE
        // The apps first, right under the search box, with no heading (as a phone's top row).
        if (Scripts.list.isNotEmpty()) {
            grid(Scripts.list.map { sc ->
                scriptTile(sc).also { v ->
                    // An app with a screen of its own opens it; long press (or any other): its sheet.
                    v.setOnClickListener { if (sc.meta.home && sc.enabled) openHome(sc) else ScriptInstall.manage(c, sc) { render() } }
                    hold(v, Slot(v, script = sc)) { ScriptInstall.manage(c, sc) { render() } }
                    if (Look.hidesApp(c, sc.id)) Look.blur(v)
                }
            }, Ui.dp(c, 16))
        }
        val all = Nav.sections()
        // Narrowing: a tag picked may be gone since (renamed, or off its last site): back to the level that is left.
        while (!path.isNullOrEmpty() && Nav.under(path!!, all).isEmpty()) path = path!!.dropLast(1)
        if (path != null && all.none { it.tags.isNotEmpty() }) path = null
        val at = path
        // The next level's tags, to pick from; at the last level: the tag picked, and ✕ to stop.
        if (at != null) {
            val next = Nav.below(at, all)
            val shown = next.ifEmpty { at.takeLast(1) }
            val parts = filterBar(shown, Nav.under(at, all).sumOf { it.sites.size })
            parts.forEachIndexed { i, p ->
                if (next.isEmpty()) p.text = "${shown[i]}  ✕"
                p.setOnClickListener { narrow(if (next.isEmpty()) null else at + shown[i]) }
            }
        }
        // When filtering: which tag, and ✕ to stop.
        val only = filter?.takeIf { it in Nav.tags }.also { filter = it }
        if (only != null) {
            val parts = filterBar(listOf(only), Nav.sites.count { only in it.tags })
            parts[0].text = "$only  ✕"
            parts[0].setOnClickListener { narrow(null) }
        }
        // Then the blocks: a row of tags as the heading (tap a tag: show only it; long press: the
        // block's sheet; drag: move the block), its sites under it. Untagged sites come first, bare.
        // 自适应: strips as three to a row has them, but each as wide as its name.
        val auto = Look.layout(c) == Look.AUTO
        val cols = if (auto) 3 else Look.columns(c)
        (if (at != null) Nav.under(at, all) else all.filter { only == null || only in it.tags }).forEach { sec ->
            if (sec.tags.isNotEmpty()) {
                val (pill, parts) = Tags.pill(c, sec.tags)
                parts.forEachIndexed { i, p ->
                    p.setOnClickListener { narrow(null, sec.tags[i]) }
                    if (Look.hidesTag(c, sec.tags[i])) Look.blur(p)
                }
                val head = FrameLayout(c).apply { addView(pill, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL)) }
                // How many sites the block has, at the row's end (its ring in the last tag's colour).
                val (c1, c2) = Tags.colorsOf(sec.tags.last())
                // Tap it: narrow the sites tag by tag, from the top level; again: all of them. Wider than it looks, for the finger.
                val count = View(c).apply {
                    background = android.graphics.drawable.InsetDrawable(Tags.Count(c, sec.sites.size, c1, c2, light = !busy), Ui.dp(c, 18), Ui.dp(c, 2), 0, Ui.dp(c, 2))
                    contentDescription = "筛选"
                    setOnClickListener { narrow(if (path == null) emptyList() else null) }
                }
                head.addView(count, FrameLayout.LayoutParams(Ui.dp(c, 48), Ui.dp(c, 34), Gravity.END or Gravity.CENTER_VERTICAL))
                hold(head, Slot(head, section = sec.key), parts + count) { sectionMenu(sec) }
                head.clipChildren = false
                list.addView(head, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(c, 27); bottomMargin = Ui.dp(c, 6) })
            } else if (Scripts.list.isNotEmpty()) list.addView(View(c), LinearLayout.LayoutParams(-1, Ui.dp(c, 12)))
            val views = sec.sites.map { st ->
                (if (cols == 0) tile(st.title, st.url, { go(st.url, st.app) }, null) else strip(st, cols)).also { v ->
                    if (cols != 0) v.setOnClickListener { go(st.url, st.app) }
                    hold(v, Slot(v, section = sec.key, site = st)) { siteMenu(st) }
                    if (cols == 0 && Look.hidesSite(c, st)) Look.blur(v)
                }
            }
            when {
                auto -> list.addView(Wrap(c).apply { views.forEach { addView(it) } }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(c, 6) })
                cols == 0 -> grid(views, 0)
                else -> stripRows(views, cols)
            }
        }
        if (Nav.sites.isEmpty()) list.addView(Ui.text(c, "还没有站点。点右下角 + 添加。", 13f, textMuted()).apply { gravity = Gravity.CENTER; shade(this) },
            LinearLayout.LayoutParams(-1, Ui.dp(c, 80)).apply { topMargin = Ui.dp(c, 24) })
        // While something is dragged, its place shows faintly where it now sits.
        drag?.let { d -> slots.firstOrNull { it.same(d.slot) }?.view?.alpha = 0.25f }
    }

    /**
     * The filter's row on the page: how many sites it leaves ([n]; tap: every site again), in the
     * colour of the tag beside it as on the blocks, then [tags]; returns their blocks.
     */
    private fun filterBar(tags: List<String>, n: Int): List<TextView> {
        val c = this
        val (pill, parts) = Tags.pill(c, tags)
        parts.forEachIndexed { i, p -> if (Look.hidesTag(c, tags[i])) Look.blur(p) }
        val bar = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false; clipChildren = false }
        val (c1, c2) = Tags.colorsOf(tags.first())
        // 30 to see and 8 to the tags, all of it for the finger.
        bar.addView(View(c).apply {
            background = android.graphics.drawable.InsetDrawable(Tags.Count(c, n, c1, c2, light = !busy), 0, Ui.dp(c, 2), Ui.dp(c, 8), Ui.dp(c, 2))
            contentDescription = "取消筛选"
            setOnClickListener { narrow(null) }
        }, LinearLayout.LayoutParams(Ui.dp(c, 38), Ui.dp(c, 34)))
        bar.addView(pill, LinearLayout.LayoutParams(0, -2, 1f))
        list.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(c, 20) })
        return parts
    }

    private fun Slot.same(o: Slot) =
        (site != null && site === o.site) || (script != null && script === o.script) || (site == null && script == null && section != null && section == o.section)

    /** Tiles four to a row. */
    private fun grid(tiles: List<View>, top: Int) {
        val c = this
        tiles.chunked(4).forEachIndexed { i, chunk ->
            val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
            chunk.forEach { row.addView(it, LinearLayout.LayoutParams(0, Ui.dp(c, 76), 1f)) }
            repeat(4 - chunk.size) { row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f)) }
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { if (i == 0) topMargin = top })
        }
    }

    /** Strips [cols] to a row. */
    private fun stripRows(strips: List<View>, cols: Int) {
        val c = this
        // Across: 8dp when three to a row (room for the names), 12dp otherwise; down: 12dp.
        val gap = Ui.dp(c, if (cols == 3) 8 else 12)
        val down = Ui.dp(c, 12)
        val h = Ui.dp(c, if (cols == 3) 40 else 48)
        strips.chunked(cols).forEachIndexed { i, chunk ->
            // Not clipped: the strips' shadows fall a little below them.
            val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false; clipChildren = false }
            chunk.forEachIndexed { k, v -> row.addView(v, LinearLayout.LayoutParams(0, h, 1f).apply { if (k > 0) leftMargin = gap }) }
            repeat(cols - chunk.size) { row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = gap }) }
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = if (i == 0) Ui.dp(c, 6) else down })
        }
    }

    /** 自适应: strips in their order, each as wide as its name (the whole row at most), the rows' ends left open. */
    private class Wrap(c: android.content.Context) : android.view.ViewGroup(c) {
        private val gap = Ui.dp(c, 8)
        private val down = Ui.dp(c, 12)
        private val h = Ui.dp(c, 40)

        // Not clipped: the strips' shadows fall a little below them.
        init { clipChildren = false }

        /** Tells where each strip goes in [max]; returns the height of them all. */
        private fun place(max: Int, put: (View, Int, Int) -> Unit): Int {
            var x = 0
            var y = 0
            for (i in 0 until childCount) {
                val v = getChildAt(i)
                if (x > 0 && x + v.measuredWidth > max) { x = 0; y += h + down }
                put(v, x, y)
                x += v.measuredWidth + gap
            }
            return if (childCount == 0) 0 else y + h
        }

        override fun onMeasure(w: Int, hs: Int) {
            val max = MeasureSpec.getSize(w)
            for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            setMeasuredDimension(max, place(max) { _, _, _ -> })
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            place(r - l) { v, x, y -> v.layout(x, y, x + v.measuredWidth, y + h) }
        }
    }

    /**
     * One site as a strip in its own colour (from its icon; a set colour by its address until then):
     * the icon on a light square at the left, the name after it, light or dark text to suit.
     */
    private fun strip(st: Site, cols: Int): View {
        val c = this
        val h = Ui.dp(c, if (cols == 3) 40 else 48)
        val icon = Ui.dp(c, if (cols == 3) 28 else 32)
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(c, if (cols == 3) 6 else 8), 0, Ui.dp(c, 12), 0)
            foreground = Ui.ripple(c)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        val face = FrameLayout(c).apply { background = Ui.round(c, 0x38FFFFFF, if (cols == 3) 9 else 10) }
        val letter = Ui.text(c, (st.title.trim().firstOrNull() ?: Icons.host(st.url).first()).uppercase(), 14f, Color.WHITE).apply { gravity = Gravity.CENTER; typeface = Tags.heavy() }
        face.addView(letter, FrameLayout.LayoutParams(-1, -1))
        row.addView(face, LinearLayout.LayoutParams(icon, icon))
        val name = Ui.text(c, st.title, if (cols == 3) 13f else 14f, Color.WHITE).apply {
            typeface = Tags.heavy()
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        row.addView(name, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = Ui.dp(c, if (cols == 3) 6 else 10) })
        // Its colour as a gradient from a lighter, slightly shifted hue to a deeper one, a faint
        // light over the upper half, a soft shadow under it (as the tags).
        fun paint(color: Int) {
            val fill = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(shift(color, -6f, 0.08f), shift(color, 10f, -0.09f)),
            ).apply { cornerRadius = h / 2f }
            val shine = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x40FFFFFF, 0x00FFFFFF, 0x00FFFFFF),
            ).apply { cornerRadius = h / 2f }
            row.background = android.graphics.drawable.LayerDrawable(arrayOf(fill, shine))
            val light = Color.luminance(color) > 0.6f
            name.setTextColor(if (light) Ui.FG else Color.WHITE)
            letter.setTextColor(if (light) Ui.FG else Color.WHITE)
            val sh = if (light) 0 else 0x40000000
            name.setShadowLayer(Ui.dp(c, 1).toFloat(), 0f, Ui.dp(c, 1) / 2f, sh)
        }
        row.elevation = Ui.dp(c, 2).toFloat()
        row.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, v.height / 2f)
        }
        paint(tint(Icons.host(st.url)))
        Icons.get(c, st.url) { bmp: Bitmap? ->
            if (bmp != null) {
                Icons.colorOf(st.url, bmp)?.let { paint(it) }
                face.removeAllViews()
                face.addView(ImageView(c).apply {
                    setImageBitmap(bmp)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    val p = Ui.dp(c, 3)
                    setPadding(p, p, p, p)
                }, FrameLayout.LayoutParams(-1, -1))
            }
        }
        // 隐私遮挡: its icon and name blurred, its colour and shape left.
        if (Look.hidesSite(c, st)) { Look.blur(face); Look.blur(name) }
        return row
    }

    // ---- Look: the background, and text that stays readable on it ----

    /** On a picture, the wallpaper or a dark colour: light text with a shadow. */
    private var busy = false

    private fun textMuted() = if (busy) Color.WHITE else Ui.MUTED
    private fun textMain() = if (busy) Color.WHITE else Ui.FG
    private fun shade(t: TextView) { if (busy) t.setShadowLayer(Ui.dp(this, 3).toFloat(), 0f, Ui.dp(this, 1).toFloat(), 0x99000000.toInt()) }

    private fun applyLook() {
        val bg = Look.bg(this)
        val wall = android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
        if (bg == Look.BG_WALLPAPER) window.addFlags(wall) else window.clearFlags(wall)
        backdrop.visibility = View.GONE
        if (bg != Look.BG_WALLPAPER) window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Ui.BG))
        when (bg) {
            Look.BG_WALLPAPER -> {
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                outer.setBackgroundColor(Color.TRANSPARENT)
            }
            Look.BG_IMAGE -> {
                val bmp = runCatching { android.graphics.BitmapFactory.decodeFile(Look.imageFile(this).path) }.getOrNull()
                outer.setBackgroundColor(Ui.BG)
                if (bmp != null) { backdrop.setImageBitmap(bmp); backdrop.visibility = View.VISIBLE }
            }
            Look.BG_COLOR -> outer.setBackgroundColor(Look.color(this))
            else -> outer.setBackgroundColor(Ui.BG)
        }
        busy = Look.busy(this)
        // The search box and ⋯ let the background show a little through them when it is a picture.
        val field = Look.field(this)
        search.background = Ui.round(this, field, 28)
        more.background = Ui.round(this, field, 28)
        tabsBtn.background = Ui.round(this, field, 28)
        val look = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (busy) 0 else look, look)
        render()
    }

    /** ⋯ → 外观: the background, and how the sites are laid out (each applies at once). */
    /** 隐私: veil everything, or only what is marked private (one or the other, or neither). Stays open. */
    private fun privacySheet() {
        val c = this
        val s = Sheet(c, "隐私")
        lateinit var all: Sheet.Toggle
        lateinit var marked: Sheet.Toggle
        all = s.toggle("全部", Look.veil(c) == Look.VEIL_ALL) { on ->
            Look.setVeil(c, if (on) Look.VEIL_ALL else Look.VEIL_OFF)
            if (on) marked.set(false)
            render()
        }
        marked = s.toggle("已选", Look.veil(c) == Look.VEIL_MARKED) { on ->
            Look.setVeil(c, if (on) Look.VEIL_MARKED else Look.VEIL_OFF)
            if (on) all.set(false)
            render()
        }
        s.show()
    }

    private fun lookSheet() {
        val c = this
        val s = Sheet(c, "外观")
        // 背景: four tiles, each showing what it gives; the swatches only while 纯色 is picked.
        s.label("背景")
        val kinds = listOf(Look.BG_DEFAULT, Look.BG_WALLPAPER, Look.BG_IMAGE, Look.BG_COLOR)
        val colorPreview = View(c).apply { setBackgroundColor(Look.color(c)) }
        val swatchBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        pickTiles(s, listOf(
            "默认" to View(c).apply { setBackgroundColor(Ui.BG) },
            "壁纸" to FrameLayout(c).apply {
                setBackgroundColor(0xFFE1E5EC.toInt())
                addView(Ico.view(c, R.drawable.ic_wallpaper, Ui.FG, 24), FrameLayout.LayoutParams(-1, -1))
            },
            "图片" to imagePreview(),
            "纯色" to colorPreview,
        ), kinds.indexOf(Look.bg(c)).coerceAtLeast(0)) { i ->
            when (kinds[i]) {
                Look.BG_IMAGE -> startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICTURE)
                Look.BG_COLOR -> { Look.setColor(c, Look.color(c)); applyLook() }
                else -> { Look.setBg(c, kinds[i]); applyLook() }
            }
            swatchBox.visibility = if (kinds[i] == Look.BG_COLOR) View.VISIBLE else View.GONE
        }
        s.box.addView(swatchBox, LinearLayout.LayoutParams(-1, -2))
        swatchBox.visibility = if (Look.bg(c) == Look.BG_COLOR) View.VISIBLE else View.GONE
        swatchBox.addView(Ui.text(c, "纯色", 12f, Ui.MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(c, 4) })
        val dots = Tags.Flow(c, Ui.dp(c, 10)).apply { setPadding(Ui.dp(c, 3), Ui.dp(c, 6), Ui.dp(c, 3), Ui.dp(c, 6)); clipToPadding = false; clipChildren = false }
        swatchBox.addView(dots, LinearLayout.LayoutParams(-1, -2))
        val hex = EditText(c).apply {
            hint = "#RRGGBB"
            setSingleLine()
            textSize = 15f
            background = Ui.round(c, Ui.CARD, 10)
            setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0)
            imeOptions = EditorInfo.IME_ACTION_DONE
            visibility = View.GONE
        }
        swatchBox.addView(hex, LinearLayout.LayoutParams(-1, Ui.dp(c, 56)).apply { bottomMargin = Ui.dp(c, 4) })
        fun paintDots() {
            dots.removeAllViews()
            val now = Look.color(c)
            Look.SWATCHES.forEach { col ->
                val on = Look.bg(c) == Look.BG_COLOR && col == now
                dots.addView(View(c).apply {
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(col)
                        if (on) setStroke(Ui.dp(c, 3), Ui.ACCENT) else setStroke(Ui.dp(c, 1), Ui.LINE)
                    }
                    if (on) foreground = Centered(Ico.of(c, R.drawable.ic_check, if (Color.luminance(col) > 0.5f) Ui.FG else Color.WHITE), Ui.dp(c, 18))
                    setOnClickListener { Look.setColor(c, col); applyLook(); colorPreview.setBackgroundColor(col); paintDots() }
                }, android.view.ViewGroup.LayoutParams(Ui.dp(c, 32), Ui.dp(c, 32)))
            }
            // ＋: a colour of one's own (its box comes up only now).
            dots.addView(Ico.view(c, R.drawable.ic_add, Ui.FG, 20).apply {
                background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Ui.CARD) }
                setOnClickListener {
                    hex.visibility = View.VISIBLE
                    hex.requestFocus()
                    getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.showSoftInput(hex, 0)
                }
            }, android.view.ViewGroup.LayoutParams(Ui.dp(c, 32), Ui.dp(c, 32)))
        }
        paintDots()
        hex.setOnEditorActionListener { _, _, _ ->
            val col = runCatching { Color.parseColor(hex.text.toString().trim().let { if (it.startsWith("#")) it else "#$it" }) }.getOrNull()
            if (col == null) toast("颜色写成 #RRGGBB，比如 #2B4C7E")
            else { val v = col or 0xFF000000.toInt(); Look.setColor(c, v); applyLook(); colorPreview.setBackgroundColor(v); paintDots() }
            true
        }
        // 站点排法: five tiles, each a small drawing of the layout.
        s.label("布局")
        val layouts = listOf(Look.GRID, Look.strips(1), Look.strips(2), Look.strips(3), Look.AUTO)
        pickTiles(s, listOf("网格", "一列", "两列", "三列", "自适应").mapIndexed { i, name ->
            name to View(c).apply { setBackgroundColor(Color.WHITE); background = LayoutSketch(c, i) }
        }, layouts.indexOf(Look.layout(c)).coerceAtLeast(0)) { i -> Look.setLayout(c, layouts[i]); render() }
        // 首屏: what comes before the home page when Iris starts, as cards too (each its picture).
        s.label("首屏")
        val faces = listOf(Look.FACE_NONE, Look.FACE_DIAL, Look.FACE_PET)
        val dw = window.decorView.width; val dh = window.decorView.height
        pickTiles(s, listOf(
            "无" to View(c).apply { setBackgroundColor(Ui.BG) },
            "表盘" to facePreview(Look.FACE_DIAL, dw, dh),
            "宠物" to facePreview(Look.FACE_PET, dw, dh),
        ), faces.indexOf(Look.face(c)).coerceAtLeast(0)) { i -> Look.setFace(c, faces[i]) }
        // 颜色 (app mode's status bar): where its colour is taken from, as cards too.
        s.label("颜色")
        s.box.addView(BarColor.row(c), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(c, 4); bottomMargin = Ui.dp(c, 8) })
        s.show()
    }

    /** A 首屏's preview: how it looks now, the whole screen made small, on black. */
    private fun facePreview(face: String, w: Int, h: Int): View = ImageView(this).apply {
        setBackgroundColor(Color.BLACK)
        scaleType = ImageView.ScaleType.FIT_CENTER
        DialView.picture(this@MainActivity, w, h, face)?.let { setImageBitmap(it) }
    }

    /** 图片's preview: the picked picture, or a picture icon before one is picked. */
    private fun imagePreview(): View {
        val c = this
        val bmp = Look.imageFile(c).takeIf { it.exists() }?.let { f ->
            runCatching { android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }) }.getOrNull()
        }
        return if (bmp != null) ImageView(c).apply { setImageBitmap(bmp); scaleType = ImageView.ScaleType.CENTER_CROP }
        else FrameLayout(c).apply { setBackgroundColor(0xFFE1E5EC.toInt()); addView(Ico.view(c, R.drawable.ic_image, Ui.FG, 24), FrameLayout.LayoutParams(-1, -1)) }
    }

    /**
     * Tiles to pick one of, all in one row: a preview over a short name; the picked one
     * outlined in the accent colour, a tick in its corner. Returns nothing: [onPick] is told.
     */
    private fun pickTiles(s: Sheet, items: List<Pair<String, View>>, chosen: Int, onPick: (Int) -> Unit) {
        val c = this
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        val tiles = mutableListOf<FrameLayout>()
        fun paint(at: Int) = tiles.forEachIndexed { i, t ->
            val on = i == at
            t.background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = Ui.dp(c, 14).toFloat()
                setColor(if (on) 0xFFE3F0F5.toInt() else Ui.CARD)
                if (on) setStroke(Ui.dp(c, 2), Ui.ACCENT)
            }
            t.getChildAt(1).visibility = if (on) View.VISIBLE else View.GONE
        }
        items.forEachIndexed { i, (name, preview) ->
            val col = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(Ui.dp(c, 7), Ui.dp(c, 7), Ui.dp(c, 7), Ui.dp(c, 6))
            }
            val frame = FrameLayout(c).apply {
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, Ui.dp(c, 9).toFloat())
                }
                clipToOutline = true
                addView(preview, FrameLayout.LayoutParams(-1, -1))
            }
            col.addView(frame, LinearLayout.LayoutParams(-1, Ui.dp(c, 46)).apply { bottomMargin = Ui.dp(c, 5) })
            col.addView(Ui.text(c, name, 12f, Ui.FG).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2))
            val tile = FrameLayout(c).apply {
                clipToOutline = true   // the press ripple stays inside the rounded tile
                foreground = Ui.ripple(c)
                addView(col, FrameLayout.LayoutParams(-1, -2))
                // The tick (child 1).
                addView(Ico.view(c, R.drawable.ic_check, Color.WHITE, 12).apply {
                    background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Ui.ACCENT) }
                }, FrameLayout.LayoutParams(Ui.dp(c, 16), Ui.dp(c, 16), Gravity.TOP or Gravity.END).apply { topMargin = Ui.dp(c, 4); rightMargin = Ui.dp(c, 4) })
                setOnClickListener { paint(i); onPick(i) }
            }
            tiles += tile
            row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = Ui.dp(c, 8) })
        }
        paint(chosen)
        s.box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(c, 4); bottomMargin = Ui.dp(c, 8) })
    }

    /** A small drawing of how the sites are laid out: icons in a grid, bars in 1–3 columns, or bars of uneven widths. */
    private class LayoutSketch(private val c: android.content.Context, private val kind: Int) : android.graphics.drawable.Drawable() {
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9DB4CC.toInt() }
        override fun draw(cv: android.graphics.Canvas) {
            cv.drawColor(Color.WHITE)
            val b = bounds
            val d = c.resources.displayMetrics.density
            val gap = 3 * d
            if (kind == 0) {
                val sz = 10 * d
                val w = 3 * sz + 2 * gap; val h = 2 * sz + gap
                val x0 = b.exactCenterX() - w / 2; val y0 = b.exactCenterY() - h / 2
                for (r in 0 until 2) for (k in 0 until 3) {
                    val x = x0 + k * (sz + gap); val y = y0 + r * (sz + gap)
                    cv.drawRoundRect(x, y, x + sz, y + sz, 3 * d, 3 * d, p)
                }
            } else if (kind == 4) {
                val bh = 7 * d
                val x0 = b.exactCenterX() - 20 * d; val y0 = b.exactCenterY() - (3 * bh + 2 * gap) / 2
                listOf(listOf(12, 25), listOf(20, 14), listOf(9, 12, 13)).forEachIndexed { r, widths ->
                    var x = x0; val y = y0 + r * (bh + gap)
                    widths.forEach { cv.drawRoundRect(x, y, x + it * d, y + bh, 3 * d, 3 * d, p); x += it * d + gap }
                }
            } else {
                val w = 40 * d; val bh = 7 * d
                val h = 3 * bh + 2 * gap
                val x0 = b.exactCenterX() - w / 2; val y0 = b.exactCenterY() - h / 2
                val cw = (w - (kind - 1) * gap) / kind
                for (r in 0 until 3) for (k in 0 until kind) {
                    val x = x0 + k * (cw + gap); val y = y0 + r * (bh + gap)
                    cv.drawRoundRect(x, y, x + cw, y + bh, 3 * d, 3 * d, p)
                }
            }
        }
        override fun setAlpha(alpha: Int) { p.alpha = alpha }
        override fun setColorFilter(cf: android.graphics.ColorFilter?) { p.colorFilter = cf }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
    }

    // ---- Long press and drag (as a phone's home screen) ----
    // Long press lifts it: let go without moving and its sheet opens; move and it is dragged. A site
    // goes where it is dropped, into another block too, taking its tags (on a heading: at its end); an app
    // among the apps; a block's heading among the blocks. The page scrolls when the finger nears
    // its top or bottom edge.

    private class Drag(val slot: Slot, val ghost: ImageView, val dx: Float, val dy: Float)
    private var drag: Drag? = null
    private var pressed: Pair<Slot, () -> Unit>? = null
    private var downX = 0f
    private var downY = 0f
    private val edgeScroll = android.os.Handler(android.os.Looper.getMainLooper())
    private var lastX = 0f
    private var lastY = 0f

    /** [also]: parts of it with taps of their own (a heading's tags), which lift it too. */
    private fun hold(v: View, slot: Slot, also: List<View> = emptyList(), menu: () -> Unit) {
        slots += slot
        (also + v).forEach { part ->
            part.setOnLongClickListener {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                v.animate().scaleX(1.04f).scaleY(1.04f).setDuration(120).start()
                pressed = slot to menu
                true
            }
        }
    }

    private val tapAway = TapAway(this)

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        tapAway.watch(e)
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; pressed = null }
        }
        if (drag == null) {
            val mine = edge.handle(e) { m ->
                val cancel = android.view.MotionEvent.obtain(m).apply { action = android.view.MotionEvent.ACTION_CANCEL }
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
            if (mine) {
                pressed?.let { it.first.view.animate().scaleX(1f).scaleY(1f).setDuration(120).start() }
                pressed = null
                return true
            }
        }
        drag?.let { d ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_MOVE -> moveDrag(d, e.rawX, e.rawY)
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> endDrag()
            }
            return true
        }
        val p = pressed
        if (p != null) {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_MOVE -> {
                    val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
                    if (Math.hypot((e.rawX - downX).toDouble(), (e.rawY - downY).toDouble()) > slop) {
                        pressed = null
                        val cancel = android.view.MotionEvent.obtain(e).apply { action = android.view.MotionEvent.ACTION_CANCEL }
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                        startDrag(p.first, e.rawX, e.rawY)
                        return true
                    }
                }
                android.view.MotionEvent.ACTION_UP -> {
                    pressed = null
                    p.first.view.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    val r = super.dispatchTouchEvent(e)
                    p.second()
                    return r
                }
                android.view.MotionEvent.ACTION_CANCEL -> {
                    pressed = null
                    p.first.view.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                }
            }
        }
        return super.dispatchTouchEvent(e)
    }

    private fun startDrag(slot: Slot, x: Float, y: Float) {
        val v = slot.view
        v.scaleX = 1f; v.scaleY = 1f
        val bmp = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(bmp))
        val at = IntArray(2); v.getLocationOnScreen(at)
        val home = IntArray(2); outer.getLocationOnScreen(home)
        val ghost = ImageView(this).apply {
            setImageBitmap(bmp)
            elevation = Ui.dp(this@MainActivity, 8).toFloat()
            scaleX = 1.06f; scaleY = 1.06f
            alpha = 0.95f
        }
        outer.addView(ghost, FrameLayout.LayoutParams(v.width, v.height))
        ghost.x = (at[0] - home[0]).toFloat()
        ghost.y = (at[1] - home[1]).toFloat()
        drag = Drag(slot, ghost, x - at[0], y - at[1])
        v.alpha = 0.25f
        lastX = x; lastY = y
        edgeScroll.post(object : Runnable {
            override fun run() {
                val d = drag ?: return
                val r = IntArray(2); scroll.getLocationOnScreen(r)
                val edge = Ui.dp(this@MainActivity, 72)
                val step = when {
                    lastY < r[1] + edge -> -Ui.dp(this@MainActivity, 10)
                    lastY > r[1] + scroll.height - edge -> Ui.dp(this@MainActivity, 10)
                    else -> 0
                }
                if (step != 0) { scroll.scrollBy(0, step); moveDrag(d, lastX, lastY) }
                edgeScroll.postDelayed(this, 16)
            }
        })
    }

    private fun hit(x: Float, y: Float, ok: (Slot) -> Boolean): Slot? {
        val r = android.graphics.Rect()
        return slots.firstOrNull { s -> ok(s) && s.view.isShown && s.view.getGlobalVisibleRect(r) && r.contains(x.toInt(), y.toInt()) }
    }

    private fun moveDrag(d: Drag, x: Float, y: Float) {
        lastX = x; lastY = y
        val home = IntArray(2); outer.getLocationOnScreen(home)
        d.ghost.x = x - d.dx - home[0]
        d.ghost.y = y - d.dy - home[1]
        val s = d.slot
        var changed = false
        when {
            s.site != null -> {
                // On another site: before it, with its block's tags. On a block's heading: at that block's end.
                val me: Site = s.site
                val t = hit(x, y) { it.site != null || (it.script == null && it.section != null) } ?: return
                val over: Site? = t.site
                if (over === me) return
                val sec = Nav.sections().firstOrNull { it.key == t.section } ?: return
                val tags = sec.tags.toMutableList()
                if (over != null) {
                    Nav.sites.remove(me)
                    Nav.sites.add(Nav.sites.indexOf(over).coerceAtLeast(0), me)
                } else {
                    if (Nav.keyOf(me.tags) == sec.key) return
                    Nav.sites.remove(me)
                    Nav.sites.add(Nav.sites.indexOf(sec.sites.last { it !== me }) + 1, me)
                }
                if (Nav.keyOf(me.tags) != sec.key) me.tags = tags
                changed = true
            }
            s.script != null -> {
                val me: Script = s.script
                val over: Script = hit(x, y) { it.script != null }?.script ?: return
                if (over === me) return
                val ti = Scripts.list.indexOf(over)
                Scripts.list.remove(me)
                Scripts.list.add(ti.coerceIn(0, Scripts.list.size), me)
                changed = true
            }
            s.section != null -> {
                // Blocks are moved by hand from now on (⋯ → 标签管理 sorts them by their tags again).
                val me = s.section
                val over = hit(x, y) { it.site == null && it.script == null && it.section != null }?.section ?: return
                if (over == me) return
                val keys = Nav.sections().map { it.key }.filter { it != "" }.toMutableList()
                val ti = keys.indexOf(over)
                keys.remove(me)
                keys.add(ti.coerceIn(0, keys.size), me)
                Nav.order = keys
                changed = true
            }
        }
        if (changed) render()
    }

    private fun endDrag() {
        val d = drag ?: return
        drag = null
        edgeScroll.removeCallbacksAndMessages(null)
        outer.removeView(d.ghost)
        if (d.slot.script != null) Scripts.save(this) else Nav.save(this)
        render()
    }

    private fun moreMenu() {
        val c = this
        Sheet(this, null).apply {
            // 隐私遮挡 first: picked, the sheet goes at once (ready for the screenshot).
            fun ic(res: Int) = c.getDrawable(res)
            tiles(listOf(
                Sheet.Tile("外观", ic(R.drawable.ic_palette)) { lookSheet() },
                Sheet.Tile("标签", ic(R.drawable.ic_label)) { Tags.manage(c) { render() } },
                Sheet.Tile("历史", ic(R.drawable.ic_history)) { History.sheet(c) { u -> go(u, Nav.find(u)?.app == true) } },
                // 隐私遮挡 (before a screenshot): filled while it is on.
                Sheet.Tile("隐私", ic(R.drawable.ic_privacy), on = Look.veil(c) != Look.VEIL_OFF, onIcon = ic(R.drawable.ic_privacy_on)) { privacySheet() },
            ) + (if (Lab.on(c)) listOf(Sheet.Tile("诊断", ic(R.drawable.ic_bug)) { startActivity(Intent(c, DiagActivity::class.java)) }) else emptyList())
              + Sheet.Tile("插件", ic(R.drawable.ic_puzzle)) { Addons.manage(c) { u -> go(u) } }
              + Sheet.Tile("设置", ic(R.drawable.ic_settings)) { startActivity(Intent(c, SettingsActivity::class.java)) }
              // 关于, always last: a dot on it when a new version is out.
              + Sheet.Tile("关于", ic(R.drawable.ic_info), dot = Update.hasNew(c)) { aboutSheet() })
        }.show()
    }

    /**
     * Iris, its version (tapped five times in a row: 实验功能 on, or off again, marked after it), and
     * updating: looked for on opening; a new one, 更新 (fetched with its progress, 取消 stops it; then
     * Android asks to install it).
     */
    private fun aboutSheet() {
        val c = this
        val sh = Sheet(this, null)
        val head = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), Ui.dp(c, 12)) }
        head.addView(android.widget.ImageView(c).apply { setImageDrawable(packageManager.getApplicationIcon(packageName)) }, LinearLayout.LayoutParams(Ui.dp(c, 48), Ui.dp(c, 48)).apply { rightMargin = Ui.dp(c, 12) })
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(c, "Iris", 18f, Ui.FG, bold = true))
        fun verText() = Update.current(c) + if (Lab.on(c)) " · 实验" else ""
        val ver = Ui.text(c, verText(), 13f, Ui.MUTED)
        var taps = 0
        var last = 0L
        ver.setOnClickListener {
            val now = android.os.SystemClock.uptimeMillis()
            taps = if (now - last < 600) taps + 1 else 1
            last = now
            if (taps >= 5) { taps = 0; Lab.set(c, !Lab.on(c)); ver.text = verText(); IrisApp.instance.tellDiag(); Diag.setRemote(c, Diag.remote(c)) }
        }
        col.addView(ver)
        head.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        sh.box.addView(head)
        sh.box.addView(View(c).apply { setBackgroundColor(Ui.LINE) }, LinearLayout.LayoutParams(-1, Ui.dp(c, 1)))
        // The update row (56): its words on the left; on the right what it can do.
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 6), 0, Ui.dp(c, 6), 0) }
        val words = Ui.text(c, "", 15f, Ui.FG)
        val bar = android.widget.ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Ui.LINE)
        }
        val side = Ui.text(c, "", 13f, Ui.MUTED).apply { gravity = Gravity.CENTER }
        val go = Ui.text(c, "更新", 14f, Ui.CARD, bold = true).apply { gravity = Gravity.CENTER; background = Ui.round(c, Ui.ACCENT, 20); setPadding(Ui.dp(c, 20), 0, Ui.dp(c, 20), 0) }
        val stop = Ui.text(c, "取消", 14f, Ui.ACCENT, bold = true).apply { gravity = Gravity.CENTER; background = Ui.ripple(c); setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), 0) }
        row.addView(words, LinearLayout.LayoutParams(-2, -2))
        row.addView(bar, LinearLayout.LayoutParams(0, Ui.dp(c, 4), 1f).apply { leftMargin = Ui.dp(c, 12); rightMargin = Ui.dp(c, 12) })
        row.addView(View(c), LinearLayout.LayoutParams(0, 0, 1f))
        row.addView(side, LinearLayout.LayoutParams(-2, -2))
        row.addView(go, LinearLayout.LayoutParams(-2, Ui.dp(c, 40)))
        row.addView(stop, LinearLayout.LayoutParams(-2, Ui.dp(c, 40)))
        sh.box.addView(row, LinearLayout.LayoutParams(-1, Ui.dp(c, 56)))
        val gap = row.getChildAt(2)
        var looking = false
        var lookFailed = false
        fun paint() {
            val p = Update.progress
            val r = Update.known(c)
            val fresh = Update.hasNew(c)
            bar.visibility = if (p >= 0) View.VISIBLE else View.GONE
            gap.visibility = if (p >= 0) View.GONE else View.VISIBLE
            stop.visibility = if (p >= 0) View.VISIBLE else View.GONE
            go.visibility = if (p < 0 && fresh) View.VISIBLE else View.GONE
            side.visibility = if (p < 0 && !fresh) View.VISIBLE else View.GONE
            bar.progress = p.coerceAtLeast(0)
            words.text = when {
                p >= 0 -> "$p%"
                fresh -> "新版 " + r!!.version
                else -> "检查更新"
            }
            side.text = when {
                looking -> "检查中"
                Update.failed != null -> Update.failed!!
                lookFailed -> "检查失败"
                r != null -> "已是最新"
                else -> ""
            }
            row.background = if (p < 0 && !fresh) Ui.ripple(c) else null
        }
        fun look() {
            if (looking || Update.progress >= 0) return
            looking = true; lookFailed = false; paint()
            Update.check(c) { got, _ -> looking = false; lookFailed = got == null; paint() }
        }
        row.setOnClickListener { if (Update.progress < 0 && !Update.hasNew(c)) look() }
        go.setOnClickListener { Update.known(c)?.let { Update.start(c, it) } }
        stop.setOnClickListener { Update.cancel() }
        Update.watch = { paint() }
        paint()
        look()
        sh.show()
    }

    /** One site: its icon (or a letter, or + to add) and its name under it. */
    private fun tile(name: String, url: String?, open: () -> Unit, menu: (() -> Unit)?): View {
        val c = this
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = Ui.ripple(c)
            setOnClickListener { open() }
        }
        val size = Ui.dp(c, 40)
        val face = FrameLayout(c)
        if (url == null) {
            face.addView(Ico.view(c, R.drawable.ic_add, Ui.ACCENT, 24).apply { background = Ui.round(c, Ui.FIELD, 12) }, FrameLayout.LayoutParams(-1, -1))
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
                        background = Ui.round(c, Ui.CARD, 12)
                        outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                        val p = if (bmp.width >= 96) 0 else Ui.dp(c, 6)
                        setPadding(p, p, p, p)
                    }, FrameLayout.LayoutParams(-1, -1))
                }
            }
        }
        box.addView(face, LinearLayout.LayoutParams(size, size))
        box.addView(Ui.text(c, name, 12f, textMain()).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(Ui.dp(c, 4), 0, Ui.dp(c, 4), 0)
            shade(this)
        }, LinearLayout.LayoutParams(-1, Ui.dp(c, 20)).apply { topMargin = Ui.dp(c, 4) })
        return box
    }

    /** Letter tiles of apps with no icon of their own: one colour each, in the order they are listed. */
    private val APP_COLORS = listOf(
        0xFF7DD3FF to 0xFF1F7AE0, 0xFFFF8FC8 to 0xFFD6338A, 0xFFFFB03A to 0xFFF0412E, 0xFF3FD9B0 to 0xFF0E9A86,
        0xFF8FA0FF to 0xFF5B4BE0, 0xFFB8E068 to 0xFF4E9A1E, 0xFFC99063 to 0xFF8A5532, 0xFF8AA0B8 to 0xFF4D6378,
    ).map { (a, b) -> a.toInt() to b.toInt() }

    private fun scriptTile(sc: Script): View {
        val c = this
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = Ui.ripple(c)
            alpha = if (sc.enabled) 1f else 0.45f
        }
        // Its own icon (@icon) when it has one; else its first letter, each app in a colour of its own.
        val face = FrameLayout(c).apply {
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, Ui.dp(c, 12).toFloat())
            }
        }
        val (top, bottom) = APP_COLORS[Scripts.list.indexOf(sc).coerceAtLeast(0) % APP_COLORS.size]
        face.background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom))
        face.addView(Ui.text(c, sc.meta.name.trim().take(1).uppercase(), 17f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
        AppIcons.get(c, sc, Ui.dp(c, 40)) { bmp ->
            face.removeAllViews()
            face.background = null
            face.addView(ImageView(c).apply { setImageBitmap(bmp); scaleType = ImageView.ScaleType.CENTER_CROP }, FrameLayout.LayoutParams(-1, -1))
        }
        // A new version found (ScriptUpdates): a small dot at the icon's top right, as 关于's (M3's small badge).
        val iconBox = FrameLayout(c).apply { clipChildren = false; addView(face, FrameLayout.LayoutParams(-1, -1)) }
        if (ScriptUpdates.newer(c, sc) != null) iconBox.addView(View(c).apply { background = Ui.round(c, Ui.DANGER, 3) },
            FrameLayout.LayoutParams(Ui.dp(c, 6), Ui.dp(c, 6), Gravity.TOP or Gravity.END).apply { topMargin = -Ui.dp(c, 1); rightMargin = -Ui.dp(c, 1) })
        box.clipChildren = false
        box.addView(iconBox, LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40)))
        box.addView(Ui.text(c, sc.meta.name, 12f, textMain()).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(Ui.dp(c, 4), 0, Ui.dp(c, 4), 0)
            shade(this)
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

    /** [color] with its hue turned by [dh] degrees and its brightness moved by [dv]. */
    private fun shift(color: Int, dh: Float, dv: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[0] = (hsv[0] + dh + 360f) % 360f
        hsv[2] = (hsv[2] + dv).coerceIn(0f, 1f)
        if (dv > 0) hsv[1] = (hsv[1] - 0.04f).coerceIn(0f, 1f)
        return Color.HSVToColor(hsv)
    }

    private fun tint(host: String): Int {
        val colors = intArrayOf(0xFF057394.toInt(), 0xFF3B6EA8.toInt(), 0xFF6750A4.toInt(), 0xFF8E4A6C.toInt(), 0xFF2E7D5B.toInt(), 0xFFA0522D.toInt())
        return colors[Math.floorMod(host.hashCode(), colors.size)]
    }

    private fun siteMenu(s: Site) {
        Sheet(this, s.title).apply {
            row("编辑") { SiteEdit.open(this@MainActivity, "", "", existing = s) { render() } }
            row("添加到桌面") { Shortcuts.pin(this@MainActivity, s.title, s.url, s.app) }
            row(if (s.secret) "取消隐私（已标为隐私）" else "标为隐私") { s.secret = !s.secret; saved() }
            row("删除", danger = true) { Nav.sites.remove(s); saved() }
        }.show()
    }

    /** A block's sheet: its tags (tap one: rename or recolour it), or change the whole block's tags. */
    private fun sectionMenu(sec: Section) {
        val a = this
        val s = Sheet(a, null)
        val (head, parts) = Tags.pill(a, sec.tags)
        parts.forEachIndexed { i, p -> p.setOnClickListener { s.close(); Tags.edit(a, sec.tags[i]) { render() } } }
        s.box.addView(head, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = Ui.dp(a, 8) })
        s.note("${sec.sites.size} 个站点。点上面的标签：改名、换色。")
        s.row("改这个版块的标签") { blockTags(sec) }
        s.show()
    }

    private fun blockTags(sec: Section) {
        val s = Sheet(this, "改这个版块的标签")
        s.note("这 ${sec.sites.size} 个站点一起换成下面的标签。")
        val pick = Tags.picker(s, sec.tags)
        s.buttons("取消" to { true }, "保存" to {
            val t = pick()
            sec.sites.forEach { it.tags = t.toMutableList() }
            saved(); true
        })
        s.show()
    }

    private fun addMenu() {
        Sheet(this, null).apply {
            row("添加站点") { SiteEdit.open(this@MainActivity, "", "", path ?: listOfNotNull(filter)) { render() } }
            row("安装应用") { ScriptInstall.open(this@MainActivity) { pickScript() } }
        }.show()
    }

    private fun saved() { Nav.save(this); render() }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            PICTURE -> if (Look.saveImage(this, uri)) applyLook() else toast("这张图读不了")
            SCRIPT -> runCatching {
                contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
            }.onSuccess { ScriptInstall.fromText(this, it, null) }.onFailure { toast("读不了这个文件：${it.message}") }
        }
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    companion object {
        const val SCRIPT = 3
        const val PICTURE = 4
    }
}
