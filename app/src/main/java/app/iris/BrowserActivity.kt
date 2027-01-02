package app.iris

import android.app.Activity
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

/**
 * One screen for the tabs: the address on top, the page under it; the toolbar comes up from the
 * bottom (← → ＋ tabs ≡), and a swipe left or right along the bottom goes to the next or previous
 * tab (left of the first: the home page). Back goes back in the tab; at its start, closes it.
 */
class BrowserActivity : Activity() {
    private lateinit var view: GeckoView
    private lateinit var address: EditText
    private lateinit var go: View
    private lateinit var stage: android.widget.FrameLayout
    /** Over the page while the tab it opened waits for the last page's picture: an empty new page. */
    private lateinit var blank: View
    private lateinit var head: LinearLayout
    private lateinit var strip: View
    private lateinit var bar: LinearLayout
    private lateinit var root: LinearLayout
    private lateinit var toolbar: BottomBar
    private lateinit var edge: BottomEdge
    private lateinit var slide: PageSlide
    private lateinit var reader: Reader
    private lateinit var grid: TabGrid
    private var shown: GeckoSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.BG) }
        head = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        bar = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            // Not lined up by their text baselines (that pushed the round buttons down and cut them off).
            isBaselineAligned = false
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8))
        }
        address = EditText(c).apply {
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            // Shown: the site (its host; ⚠ before it when the page is not https). Editing: the whole address.
            setOnFocusChangeListener { _, has ->
                if (has) { showBar(true); setText(Tabs.current?.let { Tabs.urls[it] }?.takeIf { it != BLANK } ?: ""); selectAll() } else showAddress()
            }
            setSingleLine()
            textSize = 14f
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            background = Ui.round(c, Ui.CARD, 28)
            setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), 0)
            setOnEditorActionListener { _, _, _ ->
                var u = text.toString().trim()
                if (!u.contains("://")) u = "https://$u"
                Tabs.current?.loadUri(u)
                getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
                clearFocus()
                true
            }
        }
        bar.addView(address, LinearLayout.LayoutParams(0, Ui.dp(c, 56), 1f))
        // ⟳: the page again; while it is loading, ✕ stops it.
        go = Ico.view(c, R.drawable.ic_refresh, Ui.FG).apply {
            background = Ui.round(c, Ui.CARD, 28)
            setOnClickListener { Tabs.current?.let { t -> if (loading[t] == true) t.stop() else t.reload() } }
        }
        bar.addView(go, LinearLayout.LayoutParams(Ui.dp(c, 56), Ui.dp(c, 56)).apply { leftMargin = Ui.dp(c, 8) })
        head.addView(bar)
        // App mode's status bar (its colour the page's); browse mode: gone.
        strip = View(c).apply {
            visibility = View.GONE
            setOnApplyWindowInsetsListener { v, ins ->
                val h = ins.getInsets(android.view.WindowInsets.Type.statusBars()).top
                if (v.layoutParams.height != h) { v.layoutParams = v.layoutParams.apply { height = h } }
                ins
            }
        }
        root.addView(strip, LinearLayout.LayoutParams(-1, 0))
        root.addView(head)
        view = IrisGeckoView(c).apply { importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_YES }
        stage = android.widget.FrameLayout(c)
        stage.addView(view, android.widget.FrameLayout.LayoutParams(-1, -1))
        blank = View(c).apply { setBackgroundColor(android.graphics.Color.WHITE); visibility = View.GONE }
        stage.addView(blank, android.widget.FrameLayout.LayoutParams(-1, -1))
        root.addView(stage, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        Ui.fitBars(root, head, 0)
        setContentView(root)
        Ui.darkBarIcons(this)
        TapAway.holdFocus(root)

        grid = TabGrid(this, pick = { Tabs.select(it) }, add = { newTab() })
        toolbar = BottomBar(this,
            onBack = { Tabs.current?.goBack() },
            onForward = { Tabs.current?.goForward() },
            onNew = { newTab() },
            onTabs = { openGrid() },
            onMenu = { pageMenu()?.show() },
            onAi = { ai() },
        )
        reader = Reader(this, toolbar) { s, m -> runCatching { ports[s]?.postMessage(m) } }
        // While the toolbar is up, the page still runs under it, told how much of its bottom is
        // covered: its bottom bars and its end come up above the toolbar (as with Firefox's own).
        toolbar.onSpace = { space ->
            val nav = window.decorView.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.navigationBars())?.bottom ?: 0
            val covered = if (space == 0) 0 else (nav + space - root.paddingBottom).coerceAtLeast(0)
            view.setDynamicToolbarMaxHeight(covered)
            view.setVerticalClipping(-covered)
        }
        // The pages as cards (swipe along the bottom): the home page, then every tab.
        slide = PageSlide(this, root, toolbar,
            pages = { listOf<GeckoSession?>(null) + Tabs.list },
            here = { Tabs.index + 1 },
            go = { s -> if (s == null) { Tabs.atHome = true; if (Tabs.list.isEmpty()) show() else home() } else { Tabs.select(s); show() } },
            before = { snap() },
            lead = PageSlide.Lead("首屏",
                on = { Look.dial(c) },
                here = { false },
                picture = { DialView.picture(c, window.decorView.width, window.decorView.height) },
                open = { DialView.pending = true; Tabs.atHome = true; home() },
            ),
        )
        edge = BottomEdge(this, toolbar, slide)

        Tabs.onChange = { runOnUiThread { show() } }
        Tabs.onCover = { takeLeft() }
        Nav.load(c)
        val url = intent.getStringExtra("url")
        val app = intent.getBooleanExtra("app", false)
        // The extension first, so its content script is there from the first page on.
        // A site opened from the home page is a new tab (the screen coming back after Android
        // recreated it shows the tabs it had).
        IrisApp.instance.withTestExtension {
            if (url != null && (savedInstanceState == null || Tabs.list.isEmpty())) Tabs.open(url, app) else show()
        }
    }

    /** singleTask: a site opened from home or a desktop shortcut while tabs are open is one more tab. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        val url = intent.getStringExtra("url") ?: run { show(); return }
        IrisApp.instance.withTestExtension { Tabs.open(url, intent.getBooleanExtra("app", false)) }
    }

    private fun show() {
        val s = Tabs.current
        // The last tab closed (back from it too): back to the home page, not out of the app.
        if (s == null) {
            // With the cards up, the home card opens itself (it covers the change); then here again.
            if (slide.busy()) return
            Tabs.atHome = true
            startActivity(android.content.Intent(this, MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
            // No opening animation (the home page grew in from large, then settled).
            @Suppress("DEPRECATION") overridePendingTransition(0, 0)
            finish()
            @Suppress("DEPRECATION") overridePendingTransition(0, 0)
            return
        }
        Tabs.list.forEach { watch(it) }
        paintTools()
        // The cards are up: the page changes once they go (a tab closed there must not take us away).
        if (slide.busy()) return
        // A new tab (＋) is the home page: shown there (when this screen is the one in front).
        if (Tabs.isHome(s)) {
            if (resumed) { Tabs.atHome = false; home() }
            return
        }
        if (s === shown || !s.isOpen) return  // a tab still being opened by GeckoView comes back here once open
        // A tab the page (or a script) opened, and the picture of the one it covers is still being
        // taken (GeckoView drops it if the page lets go of the screen): the new tab is there at once,
        // empty, loading as one on screen does; its page comes in when the picture is done.
        if (Tabs.arrived(s) && taking) leaving = true
        if (leaving) {
            blank.visibility = View.VISIBLE
            s.setActive(true)
            return
        }
        // 阅读 is the tab's that was on screen: another tab ends it.
        reader.session?.let { if (it !== s) reader.stop() }
        // The add-ons' current tab (a button's panel, autofill), as Firefox tells it (markActiveForWebExtensions).
        val ext = IrisApp.instance.runtime.webExtensionController
        shown?.let { if (it.isOpen) ext.setTabActive(it, false) }
        shown = s
        ext.setTabActive(s, true)
        val app = Tabs.isApp(s)
        applyMode(s)
        // Each tab keeps its own address; switching shows it (switching never reloads the page).
        showAddress()
        paintGo()
        view.releaseSession()
        view.setSession(s)
        keepGoing()
        // Its first showing: 手势条 for a moment (once this screen is in front).
        if (hinted.add(s)) { if (resumed) toolbar.flash() else hintDue = true }
        // (GeckoView hands the page's form fields to Android's autofill itself.)
    }

    /** Tabs shown once already (手势条), and one waiting for this screen to be in front. */
    private val hinted = java.util.Collections.newSetFromMap(java.util.WeakHashMap<GeckoSession, Boolean>())
    private var hintDue = false

    private val backable = java.util.WeakHashMap<GeckoSession, Boolean>()
    private val forwardable = java.util.WeakHashMap<GeckoSession, Boolean>()
    private val urls get() = Tabs.urls
    private val titles get() = Tabs.titles
    /** The title the page now loaded has given itself (none yet: not here), for the addresses it then changes to. */
    private val named = java.util.WeakHashMap<GeckoSession, String>()
    private val watched = java.util.Collections.newSetFromMap(java.util.WeakHashMap<GeckoSession, Boolean>())

    private fun paintTools() {
        val s = Tabs.current
        toolbar.set(s != null && backable[s] == true, s != null && forwardable[s] == true, Tabs.list.size)
    }

    // The whole screen is watched for the bottom edge first (the page cannot keep it from us).
    private val tapAway = TapAway(this)

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        tapAway.watch(e)
        if (reader.touch(e)) return true
        val mine = edge.handle(e) { m ->
            val cancel = android.view.MotionEvent.obtain(m).apply { action = android.view.MotionEvent.ACTION_CANCEL }
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        return mine || super.dispatchTouchEvent(e)
    }

    /** The tab on screen's picture, for the tab list and swiping (taken as it is left). */
    private fun snap(then: (() -> Unit)? = null) {
        val s = shown
        if (s == null || s !== Tabs.current || view.width == 0) { then?.invoke(); return }
        capture(s, then)
    }

    /** The picture of the tab about to be covered is being taken; the new tab is waiting for it. */
    private var taking = false
    private var leaving = false

    /** A page or a script is opening a tab: the picture of the one on screen, while that one opens. */
    private fun takeLeft() {
        val s = shown ?: return
        if (taking || !resumed || s !== Tabs.current || view.width == 0) return
        taking = true
        capture(s) {
            taking = false
            if (!leaving) return@capture
            leaving = false
            show()
            // Until the new page's first frame (the screen still has the last page's), or a moment.
            if (shown === s) blank.visibility = View.GONE else main.postDelayed({ if (!leaving) blank.visibility = View.GONE }, 300)
        }
    }

    /** [s], the one the view shows, as it looks now. */
    private fun capture(s: GeckoSession, then: (() -> Unit)?) {
        var done = false
        fun finish() { if (!done) { done = true; then?.invoke() } }
        view.capturePixels().accept({ bmp -> runOnUiThread { if (bmp != null) Thumbs.keep(s, bmp); finish() } }, { runOnUiThread { finish() } })
        // A page that will not give its picture does not hold things up.
        if (then != null) main.postDelayed({ finish() }, 400)
    }

    private fun openGrid() = snap { grid.show() }

    /** ＋: a new tab, after this one; it shows the home page (show() takes it there). */
    private fun newTab() {
        snap()
        Tabs.newHome()
    }

    /** The home page: left of the first tab, or a new tab. (Once, until this screen is back.) */
    private var goingHome = false

    private fun home() {
        if (goingHome) return
        goingHome = true
        startActivity(android.content.Intent(this, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    private var resumed = false

    /**
     * A tab a script opened (its task's) runs as one on screen though it is not (a hidden page's timers
     * are held back, a task's waits with them), while Iris is in front; once it is closed, gone.
     */
    private fun keepGoing() {
        if (!resumed) return
        Tabs.scripted.forEach { if (it !== shown && it.isOpen) it.setActive(true) }
    }

    /** A tab whose page's process crashed or was taken by the system: when it last happened. */
    private val crashedAt = java.util.WeakHashMap<GeckoSession, Long>()

    /**
     * Its page again: the tab opened anew on its address (a script on it carries on from what it
     * saved, as after a reload). A second time within 10 seconds, it is not tried again: a page says
     * so, with the address to try by hand.
     */
    private fun recover(session: GeckoSession, what: String) = runOnUiThread {
        if (Tabs.list.indexOf(session) < 0) return@runOnUiThread
        val url = urls[session].orEmpty()
        val now = android.os.SystemClock.elapsedRealtime()
        val again = crashedAt[session]?.let { now - it < 10_000 } == true
        crashedAt[session] = now
        if (!session.isOpen) { begun -= session; session.open(IrisApp.instance.runtime) }
        if (again || !url.startsWith("http")) {
            Diag.iris(session, "网页进程又" + what + "，不再自动重开", url, "error")
            val esc = android.text.TextUtils.htmlEncode(url)
            session.loadUri("data:text/html;charset=utf-8," + android.net.Uri.encode(
                "<meta name=viewport content='width=device-width'><body style='font:16px sans-serif;padding:24px'><p>这个页面反复" + what + "。</p>" +
                (if (url.startsWith("http")) "<p><a href='" + esc + "'>重新加载</a></p>" else "") + "</body>"))
        } else {
            Diag.iris(session, "网页进程" + what + "，已重新打开", url)
            session.loadUri(url)
        }
        if (session === shown) { view.releaseSession(); view.setSession(session); IrisApp.instance.runtime.webExtensionController.setTabActive(session, true) }
        keepGoing()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        keepGoing()
        goingHome = false
        toolbar.sync()
        if (hintDue) { hintDue = false; toolbar.flash() }
        Tabs.current?.let { if (!Tabs.isHome(it)) Tabs.atHome = false }
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        // Iris behind: its tabs, a script's too, are as any app's hidden pages.
        Tabs.scripted.forEach { if (it !== shown && it.isOpen) it.setActive(false) }
        snap()
        slide.clear()
    }

    /**
     * The address bar in or out (browse mode: out while reading down the page, back on the way up).
     * Showing or hiding it resizes the page, which moves the page's scroll position by itself: the
     * scrolling that follows is not the user's, so it is not counted for a moment after.
     */
    private fun showBar(on: Boolean) {
        val v = if (on) android.view.View.VISIBLE else android.view.View.GONE
        if (bar.visibility == v) return
        bar.visibility = v
        quietUntil = android.os.SystemClock.uptimeMillis() + 500
        moved = 0
    }

    private var lastY = 0
    private var moved = 0
    private var quietUntil = 0L

    private fun scrolled(y: Int) {
        val s = shown ?: return
        val dy = y - lastY
        lastY = y
        if (Tabs.isApp(s) || address.hasFocus()) return
        if (android.os.SystemClock.uptimeMillis() < quietUntil) return
        if (y <= 0) { showBar(true); return }
        moved = if (moved == 0 || (dy > 0) == (moved > 0)) moved + dy else dy
        val step = toolbar.scrollStep
        if (moved > step && bar.visibility == android.view.View.VISIBLE) showBar(false)
        else if (moved < -step && bar.visibility != android.view.View.VISIBLE) showBar(true)
    }

    // App mode: the status bar is a strip of colour of the app's (as an installed web app's): the
    // page starts under it. Its colour is the page's word (iris.js: 外观 → 状态栏 → 颜色), with
    // dark or light icons to suit; until a page says, the tab's last one (white at first).
    private val tints = java.util.WeakHashMap<GeckoSession, Int>()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun isScriptPage(s: GeckoSession): Boolean {
        val base = IrisApp.instance.testExtension?.metaData?.baseUrl ?: return false
        return (urls[s] ?: "").startsWith(base)
    }

    private fun paintTop(color: Int) {
        head.setBackgroundColor(Ui.BG)
        strip.setBackgroundColor(color)
        val light = android.graphics.Color.luminance(color) > 0.5f
        val look = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
        window.insetsController?.setSystemBarsAppearance(if (light) look else 0, look)
    }

    /**
     * Browse mode: the address bar on top, under the status bar. App mode: no address bar; the
     * status bar a strip of colour (the page's, see [tints]), the page under it.
     */
    private fun applyMode(s: GeckoSession) {
        val app = Tabs.isApp(s)
        // A script's own screen (home.html) runs under the status bar, as it always has: it is told
        // the bar's height (GM_info.iris.top) and keeps its content below it, in its own colour.
        val under = app && isScriptPage(s)
        head.visibility = if (app) android.view.View.GONE else android.view.View.VISIBLE
        strip.visibility = if (app && !under) android.view.View.VISIBLE else android.view.View.GONE
        strip.layoutParams = strip.layoutParams.apply { height = statusTop() }
        showBar(!app)
        if (app && !under) paintTop(tints[s] ?: android.graphics.Color.WHITE) else paintTop(Ui.BG)
        tellPage(s)
    }

    private fun statusTop(): Int =
        window.decorView.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: 0

    private val ports = java.util.WeakHashMap<GeckoSession, org.mozilla.geckoview.WebExtension.Port>()

    private fun shotUnderBar(s: GeckoSession, port: org.mozilla.geckoview.WebExtension.Port) {
        if (s !== shown || view.width == 0) return
        view.capturePixels().accept({ bmp ->
            if (bmp == null) return@accept
            // 64 points along the row; the colour most of them share (near ones counted together,
            // then averaged), so a logo or a button on the row does not tint it.
            val y = Ui.dp(this, 3).coerceIn(0, bmp.height - 1)
            val step = maxOf(1, bmp.width / 64)
            val groups = HashMap<Int, IntArray>()  // key → [count, r, g, b]
            var x = 0
            while (x < bmp.width) {
                val px = bmp.getPixel(x, y)
                val r = android.graphics.Color.red(px); val g = android.graphics.Color.green(px); val b = android.graphics.Color.blue(px)
                val k = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
                val e = groups.getOrPut(k) { IntArray(4) }
                e[0]++; e[1] += r; e[2] += g; e[3] += b
                x += step
            }
            val best = groups.values.maxByOrNull { it[0] } ?: return@accept
            val n = best[0]
            runOnUiThread { runCatching { port.postMessage(org.json.JSONObject().put("shot", "rgb(${best[1] / n}, ${best[2] / n}, ${best[3] / n})")) } }
        }, { null })
    }

    private fun tellPage(s: GeckoSession) {
        val port = ports[s] ?: return
        runCatching {
            port.postMessage(org.json.JSONObject().put("app", Tabs.isApp(s)).put("needIcon", needsIcon(s))
                .put("bar", BarColor.plan(this, urls[s])))
        }
    }

    /** A site on the home page with no icon yet: the page is asked for it (see iris.js). */
    private fun needsIcon(s: GeckoSession): Boolean {
        val u = urls[s].orEmpty()
        if (!u.startsWith("http")) return false
        val host = Icons.host(u)
        return Nav.sites.any { Icons.host(it.url) == host } && !Icons.has(this, u)
    }

    /** The page's side of app mode (app.js) connects here, one port per tab. */
    private fun listen(t: GeckoSession) {
        val ext = IrisApp.instance.testExtension ?: return
        t.webExtensionController.setMessageDelegate(ext, object : org.mozilla.geckoview.WebExtension.MessageDelegate {
            override fun onConnect(port: org.mozilla.geckoview.WebExtension.Port) {
                Diag.iris(t, "页面连上 Iris", urls[t].orEmpty())
                ports[t] = port
                port.setDelegate(object : org.mozilla.geckoview.WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: org.mozilla.geckoview.WebExtension.Port) {
                        val m = message as? org.json.JSONObject ?: return
                        if (m.optString("kind") == "icon") {
                            val u = m.optString("url")
                            if (Nav.sites.any { Icons.host(it.url) == Icons.host(u) }) Icons.save(this@BrowserActivity, u, m.optString("png"))
                            return
                        }
                        // 状态栏 → 截图: the screen just under the status bar, averaged, once the page has loaded.
                        if (m.optString("kind") == "shot") { runOnUiThread { shotUnderBar(t, port) }; return }
                        // 诊断: which tab the extension calls this one (said once per page).
                        if (m.optString("kind") == "diag-tab") { Diag.iris(t, "＝ 扩展里的 E" + m.optInt("ext"), urls[t].orEmpty()); return }
                        // 状态栏: the colour the page worked out (#rrggbb).
                        if (m.optString("kind") == "bar") {
                            val col = runCatching { android.graphics.Color.parseColor(m.optString("color")) }.getOrNull() ?: return
                            runOnUiThread { tints[t] = col; if (t === shown && Tabs.isApp(t)) paintTop(col) }
                            return
                        }
                        // 阅读: how the page's reading goes (reader.js).
                        if (m.optString("kind") == "read") {
                            val st = m.optString("state"); val p = m.optInt("pct", -1)
                            runOnUiThread { reader.onPage(t, st, p) }
                            return
                        }
                        // AI: the page's words, asked for by [readPage].
                        if (m.optString("kind") == "text") {
                            runOnUiThread { reads.remove(m.optInt("id"))?.invoke(m) }
                            return
                        }
                        if (m.optString("kind") == "menu") {
                            val items = m.optJSONArray("items") ?: org.json.JSONArray()
                            menus[t] = (0 until items.length()).map { i ->
                                val o = items.getJSONObject(i)
                                Command(o.optString("id"), o.optString("name"), o.optString("script"))
                            }
                        }
                    }

                    override fun onDisconnect(port: org.mozilla.geckoview.WebExtension.Port) {
                        Diag.iris(t, "页面和 Iris 断开", urls[t].orEmpty())
                        if (ports[t] === port) { ports.remove(t); menus.remove(t); runOnUiThread { reader.gone(t) } }
                    }
                })
                runOnUiThread { tellPage(t) }
            }
        }, "iris")
    }

    // ---- AI ----

    /** What was said about each tab's page; another page, another talk. */
    private val talks = java.util.WeakHashMap<GeckoSession, Talk>()
    private val reads = HashMap<Int, (org.json.JSONObject) -> Unit>()
    private var lastRead = 0

    private fun ai() {
        val t = Tabs.current ?: return
        val u = urls[t].orEmpty()
        val old = talks[t]
        val talk = if (old != null && Nav.same(old.url.orEmpty(), u)) old else { old?.stop(); Talk(u).also { talks[t] = it } }
        val host = if (u.startsWith("http")) Icons.host(u) else null
        val name = titles[t]?.takeIf { it.isNotBlank() } ?: host ?: "AI"
        AiPanel(this, talk, name, host.takeIf { it != name }, { pics, ok, bad -> readPage(t, u, pics, ok, bad) }, { }).show()
    }

    /** The page's words now, and [pics] of its pictures ([u]: the page they are asked of; it may have become another one). */
    private fun readPage(t: GeckoSession, u: String, pics: Int, ok: (Talk.Page) -> Unit, bad: (String) -> Unit) {
        val port = ports[t]
        if (port == null) { bad("这个页面读不到文字"); return }
        val id = ++lastRead
        reads[id] = { m ->
            val text = m.optString("text")
            when {
                !Nav.same(m.optString("url"), u) -> bad("网页已经换了，请关掉再打开")
                text.isBlank() && m.optInt("pictures") == 0 -> bad("这个页面没有文字")
                else -> ok(Talk.Page(m.optString("title"), text, m.optBoolean("cut"), m.optInt("pictures"),
                    m.optJSONArray("pics")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()))
            }
        }
        if (runCatching { port.postMessage(org.json.JSONObject().put("text", id).put("max", Talk.MAX).put("pics", pics)) }.isFailure) { reads.remove(id); bad("这个页面读不到文字"); return }
        // A page that does not answer (busy, or gone meanwhile).
        main.postDelayed({ if (reads.remove(id) != null) bad("网页没有回应") }, if (pics > 0) 20000 else 8000)
    }

    /** The page's menu (≡ on the toolbar), with the menu commands the page's scripts registered. */
    private fun pageMenu(): Sheet? {
        val t = Tabs.current ?: return null
        val u = urls[t] ?: ""
        val app = Tabs.isApp(t)
        val c = this
        val host = if (u.startsWith("http")) Icons.host(u) else u
        return Sheet(this, null).apply {
            head(if (u.startsWith("http")) Icons.peek(c, u) else null, titles[t]?.takeIf { it.isNotBlank() } ?: host, if (titles[t].isNullOrBlank()) "" else host)
            fun ic(res: Int) = c.getDrawable(res)
            // What the page's scripts registered, each with its script's own icon: a row of their own, a line under it.
            val scripts = mutableListOf<Sheet.Tile>()
            menus[t].orEmpty().forEach { m ->
                val sc = Scripts.list.firstOrNull { it.id == m.script }
                scripts += Sheet.Tile(m.name, if (sc?.meta?.icon == null) ic(R.drawable.ic_script) else null,
                    load = sc?.takeIf { it.meta.icon != null }?.let { s -> { img: android.widget.ImageView -> AppIcons.get(c, s, Ui.dp(c, 22)) { b -> img.setImageBitmap(b) } } }) {
                    runCatching { ports[t]?.postMessage(org.json.JSONObject().put("kind", "menu-run").put("id", m.id)) }
                }
            }
            if (scripts.isNotEmpty()) { tiles(scripts); divider() }
            val items = mutableListOf<Sheet.Tile>()
            // 插件 with a toolbar button first: tapped, its panel (or what it does on a tap).
            Addons.buttons().forEach { (e, act) ->
                items += Sheet.Tile(act.title ?: e.metaData.name ?: e.id, ic(R.drawable.ic_puzzle), load = { iv -> Addons.actionIcon(act, Ui.dp(c, 24)) { iv.setImageBitmap(it) } }) { Diag.add("Iris", "info", "", "", "点插件按钮：" + (e.metaData.name ?: e.id)); act.click() }
            }
            // 翻译 / 原文 (translated now: in the accent colour, a tap brings the page back).
            items += if (Translate.isOn(t)) Sheet.Tile("原文", ic(R.drawable.ic_translate), on = true) { Translate.sheet(c, t) }
            else Sheet.Tile("翻译", ic(R.drawable.ic_translate)) { Translate.sheet(c, t) }
            // 阅读 (实验功能): the page scrolls itself; filled while it is being read (a tap ends it).
            if (Lab.on(c)) items += Sheet.Tile("阅读", ic(R.drawable.ic_read), on = reader.session === t, onIcon = ic(R.drawable.ic_read_on)) {
                if (reader.session === t) reader.stop() else reader.start(t)
            }
            // 收藏: this page on Iris's home page (filled once it is there: a tap changes or removes it).
            val saved = Nav.find(u) != null
            items += Sheet.Tile("收藏", ic(R.drawable.ic_star), on = saved, onIcon = ic(R.drawable.ic_star_on)) { addToHome() }
            items += Sheet.Tile("历史", ic(R.drawable.ic_history)) { History.sheet(c) { u -> Tabs.open(u, Nav.find(u)?.app == true) } }
            items += if (app) Sheet.Tile("网页", ic(R.drawable.ic_web)) { Tabs.setApp(t, false); applyMode(t) }
            else Sheet.Tile("原生", ic(R.drawable.ic_app)) { Tabs.setApp(t, true); applyMode(t) }
            // 电脑版 / 手机版: shows the one a tap switches to; kept for the site.
            items += if (Desktop.on(t)) Sheet.Tile("手机", ic(R.drawable.ic_phone)) { Desktop.set(c, u, false); Desktop.apply(t, false); t.reload() }
            else Sheet.Tile("电脑", ic(R.drawable.ic_desktop)) { Desktop.set(c, u, true); Desktop.apply(t, true); t.reload() }
            items += Sheet.Tile("桌面", ic(R.drawable.ic_home_screen)) { Shortcuts.pin(c, titles[t] ?: Icons.host(u), u, app) }
            items += Sheet.Tile("复制", ic(R.drawable.ic_copy)) {
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("网址", u))
                android.widget.Toast.makeText(c, "已复制", android.widget.Toast.LENGTH_SHORT).show()
            }
            items += Sheet.Tile("下载", ic(R.drawable.ic_download)) { Downloads.sheet(c) }
            items += Sheet.Tile("关闭", ic(R.drawable.ic_close), danger = true) { Tabs.close(t) }
            tiles(items)
        }
    }

    /** A menu command (GM_registerMenuCommand) a script on the page registered. */
    private class Command(val id: String, val name: String, val script: String)

    /** Each tab's page's menu commands. */
    private val menus = java.util.WeakHashMap<GeckoSession, List<Command>>()

    // (Not inside a TextView's apply: TextView has its own `urls`.)
    private fun addToHome() {
        val t = Tabs.current ?: return
        val u = urls[t] ?: ""
        if (u.isBlank() || u.startsWith("about:")) return
        SiteEdit.open(this, titles[t] ?: "", u.substringBefore("#iris"), existing = Nav.find(u)) { }
    }

    /** Each tab: loading now (⟳ is ✕ then). */
    private val loading = java.util.WeakHashMap<GeckoSession, Boolean>()

    private fun paintGo() {
        val on = Tabs.current?.let { loading[it] } == true
        go.foreground = Centered(Ico.of(this, if (on) R.drawable.ic_close else R.drawable.ic_refresh, Ui.FG), Ui.dp(this, 24))
    }

    /** The address box, not being edited: the site's host (⚠ before it on a page that is not https); other addresses whole. */
    private fun showAddress() {
        if (address.hasFocus()) return
        val u = Tabs.current?.let { urls[it] } ?: ""
        val uri = runCatching { android.net.Uri.parse(u) }.getOrNull()
        val web = uri?.scheme == "http" || uri?.scheme == "https"
        // A window with no address of its own (about:blank): empty.
        address.setText(if (web && !uri?.host.isNullOrEmpty()) uri!!.host else if (u == BLANK) "" else u)
        val warn = web && uri?.scheme == "http"
        address.setCompoundDrawablesRelative(if (warn) Ico.of(this, R.drawable.ic_warning, Ui.FG).apply { setBounds(0, 0, Ui.dp(this@BrowserActivity, 20), Ui.dp(this@BrowserActivity, 20)) } else null, null, null, null)
        address.compoundDrawablePadding = Ui.dp(this, 8)
    }

    // A page's file upload: Android's own picker; [done] gets what was picked (nothing: cancelled).
    private var picking: ((List<android.net.Uri>) -> Unit)? = null

    fun pickFiles(i: android.content.Intent, done: (List<android.net.Uri>) -> Unit) {
        picking?.invoke(emptyList())
        picking = done
        runCatching { startActivityForResult(i, PICK) }.onFailure { picking = null; done(emptyList()) }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK) return
        val done = picking ?: return
        picking = null
        val out = mutableListOf<android.net.Uri>()
        if (resultCode == RESULT_OK && data != null) {
            val clip = data.clipData
            if (clip != null) for (k in 0 until clip.itemCount) out += clip.getItemAt(k).uri
            else data.data?.let { out += it }
        }
        done(out)
    }

    companion object { const val PICK = 7; const val BLANK = "about:blank" }

    /** Tabs whose first page has begun. Until then GeckoView reports the empty page every new tab starts on. */
    private val begun = java.util.Collections.newSetFromMap(java.util.WeakHashMap<GeckoSession, Boolean>())

    /** That empty page, not one gone to: the tab keeps the address it is being opened on (as in Firefox). */
    private fun isStart(s: GeckoSession, url: String): Boolean {
        if (url == BLANK && s !in begun) return true
        begun += s
        return false
    }

    /** Follows every tab, on screen or not: whether it can go back, and its address. */
    private fun watch(t: GeckoSession) {
        if (!watched.add(t)) return
        if (!urls.containsKey(t)) urls[t] = ""
        Translate.watch(t)
        val visits = History.Watch({ url, sentOn -> History.visit(this, url, if (sentOn) "" else named[t].orEmpty(), sentOn) }, { text, url -> Diag.iris(t, text, url) })
        t.navigationDelegate = object : GeckoSession.NavigationDelegate {
            // A .user.js link: offered for installing instead of shown as text.
            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.AllowOrDeny>? {
                val uri = request.uri
                val how = (if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) "新窗口" else "本标签") +
                    (if (request.isRedirect) "，重定向" else "") + (if (request.hasUserGesture) "，手点的" else "") + (if (request.isDirectNavigation) "，直接打开" else "")
                if (Regex("^https?://[^?#]+\\.user\\.js([?#].*)?$", RegexOption.IGNORE_CASE).matches(uri)) {
                    Diag.iris(session, "跳转请求（$how）→ 拦下：是脚本，转去安装", uri)
                    runOnUiThread { ScriptInstall.fromUrl(this@BrowserActivity, uri) }
                    return org.mozilla.geckoview.GeckoResult.fromValue(org.mozilla.geckoview.AllowOrDeny.DENY)
                }
                // Onto a site wanting the other version (电脑 / 手机): the tab switches, then loads it
                // anew (so the site is asked as the right kind of browser from its first request).
                if (uri.startsWith("http") && Desktop.wants(this@BrowserActivity, uri) != Desktop.on(session)) {
                    Diag.iris(session, "跳转请求（$how）→ 拦下：换成" + (if (Desktop.wants(this@BrowserActivity, uri)) "电脑版" else "手机版") + "再重新打开", uri)
                    runOnUiThread { Desktop.prepare(session, uri); session.loadUri(uri) }
                    return org.mozilla.geckoview.GeckoResult.fromValue(org.mozilla.geckoview.AllowOrDeny.DENY)
                }
                Diag.iris(session, "跳转请求（$how）→ 放行", uri)
                return null
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { backable[session] = canGoBack; if (session === Tabs.current) runOnUiThread { paintTools() } }
            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { forwardable[session] = canGoForward; if (session === Tabs.current) runOnUiThread { paintTools() } }

            // A link with target=_blank, window.open: a new tab on top, in this tab's mode.
            // Followed from the start (before GeckoView opens it), so none of its first page is missed.
            override fun onNewSession(session: GeckoSession, uri: String): org.mozilla.geckoview.GeckoResult<GeckoSession> {
                val t = Tabs.adopt(Tabs.isApp(session))
                Diag.iris(session, "网页要开新标签 → " + Diag.tab(t), uri)
                urls[t] = Tabs.webOnly(uri)
                watch(t)
                return org.mozilla.geckoview.GeckoResult.fromValue(t)
            }

            // The address the tab is at, whenever it changes (a page load, or the page changing it itself).
            override fun onLocationChange(session: GeckoSession, url: String?, perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
                if (url.isNullOrEmpty()) return
                if (!isStart(session, url)) {
                    if (urls[session] != url) Diag.iris(session, "地址变了", url)
                    urls[session] = url
                }
                visits.location(url)
                if (session === shown) runOnUiThread { showAddress() }
            }
        }
        t.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStop(session: GeckoSession, success: Boolean) {
                loading[session] = false
                if (session === shown) runOnUiThread { paintGo() }
                Diag.iris(session, if (success) "页面加载完成" else "页面加载失败", urls[session].orEmpty(), if (success) "info" else "warn")
                visits.stop(success)
            }
            override fun onPageStart(session: GeckoSession, url: String) {
                Diag.iris(session, "页面开始加载", url)
                if (!isStart(session, url)) urls[session] = url
                named.remove(session)
                visits.start(url)
                loading[session] = true
                if (session === shown) runOnUiThread { showAddress(); paintGo(); lastY = 0; moved = 0; if (!Tabs.isApp(session)) showBar(true) else applyMode(session) }
            }
        }
        // Each page gone to, the page changing its own address (pushState, #) included; not frames.
        t.historyDelegate = object : GeckoSession.HistoryDelegate {
            override fun onVisited(session: GeckoSession, url: String, lastVisitedURL: String?, flags: Int): org.mozilla.geckoview.GeckoResult<Boolean>? {
                val sentOn = flags and (GeckoSession.HistoryDelegate.VISIT_REDIRECT_SOURCE or GeckoSession.HistoryDelegate.VISIT_REDIRECT_SOURCE_PERMANENT) != 0
                val error = flags and GeckoSession.HistoryDelegate.VISIT_UNRECOVERABLE_ERROR != 0
                if (flags and GeckoSession.HistoryDelegate.VISIT_TOP_LEVEL != 0) visits.visited(url, sentOn, error)
                return org.mozilla.geckoview.GeckoResult.fromValue(false)
            }
        }
        t.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                if (title != null) { titles[session] = title; named[session] = title; History.title(this@BrowserActivity, urls[session].orEmpty(), title) }
            }
            // window.close() (a login window done): the tab goes, the one that opened it comes back.
            override fun onFirstComposite(session: GeckoSession) { if (session === shown && !leaving) blank.visibility = View.GONE }
            // First painted: 取色 looks (only when this page's plan uses it).
            override fun onFirstContentfulPaint(session: GeckoSession) {
                if (session !== shown || !Tabs.isApp(session)) return
                val port = ports[session] ?: return
                val uses = BarColor.plan(this@BrowserActivity, urls[session]).optJSONArray("sources")?.let { a -> (0 until a.length()).any { a.optString(it) == BarColor.SHOT } } == true
                if (uses) runOnUiThread { shotUnderBar(session, port) }
            }
            override fun onCloseRequest(session: GeckoSession) { Diag.iris(session, "网页要关掉自己（window.close）"); runOnUiThread { Tabs.close(session) } }
            override fun onCrash(session: GeckoSession) { Diag.iris(session, "网页进程崩溃了", urls[session].orEmpty(), "error"); recover(session, "崩溃") }
            override fun onKill(session: GeckoSession) { Diag.iris(session, "网页进程被系统杀掉了", urls[session].orEmpty(), "error"); recover(session, "被系统回收") }
            // What the page hands over as a file: to the phone's 下载 folder.
            override fun onExternalResponse(session: GeckoSession, response: org.mozilla.geckoview.WebResponse) {
                // An add-on from the store (its .xpi): installed (asked first), not saved.
                val mime = response.headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value?.substringBefore(';')?.trim()?.lowercase()
                if (Addons.isXpi(response.uri, mime)) { runCatching { response.body?.close() }; runOnUiThread { Addons.install(this@BrowserActivity, response.uri) }; return }
                runOnUiThread { Downloads.save(this@BrowserActivity, response) }
            }
        }
        t.promptDelegate = Prompts(this)
        listen(t)
        t.scrollDelegate = object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                if (session === shown) scrolled(scrollY)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (grid.open) { grid.close(); return }
        if (slide.back()) return
        val s = Tabs.current ?: return super.onBackPressed()
        if (backable[s] == true) s.goBack() else Tabs.close(s)
    }

    override fun onDestroy() {
        if (isFinishing) { Tabs.onChange = null; Tabs.onCover = null; view.releaseSession(); Tabs.closeAll() }
        super.onDestroy()
    }
}
