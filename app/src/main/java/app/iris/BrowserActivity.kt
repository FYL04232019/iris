package app.iris

import android.app.Activity
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

/**
 * One screen for the tabs: the address on top (with how many tabs are open), the page under it.
 * The tab on screen is the last one (Tabs). ‹ goes back in it; at its start, closes it.
 */
class BrowserActivity : Activity() {
    private lateinit var view: GeckoView
    private lateinit var address: EditText
    private lateinit var count: TextView
    private lateinit var star: TextView
    private lateinit var head: LinearLayout
    private lateinit var bar: LinearLayout
    private lateinit var menuBtn: TextView
    private var shown: GeckoSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.BG) }
        head = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        bar = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            // Not lined up by their text baselines (that pushed the round buttons down and cut them off).
            isBaselineAligned = false
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 8))
        }
        address = EditText(c).apply {
            setOnFocusChangeListener { _, has -> if (has) showBar(true) }
            setSingleLine()
            textSize = 14f
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            background = Ui.round(c, Ui.CARD, 18)
            setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), 0)
            setOnEditorActionListener { _, _, _ ->
                var u = text.toString().trim()
                if (!u.contains("://")) u = "https://$u"
                Tabs.current?.loadUri(u)
                clearFocus()
                true
            }
        }
        bar.addView(address, LinearLayout.LayoutParams(0, Ui.dp(c, 36), 1f))
        // ☆: adds this page to the home page (★ when it is there already: change or remove it).
        star = Ui.text(c, "☆", 18f, Ui.FG).apply {
            gravity = android.view.Gravity.CENTER
            background = Ui.round(c, Ui.CARD, 18)
            setOnClickListener { addToHome() }
        }
        bar.addView(star, LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 36)).apply { leftMargin = Ui.dp(c, 8) })
        count = Ui.text(c, "1", 12f, Ui.FG, bold = true).apply {
            gravity = android.view.Gravity.CENTER
            background = Ui.round(c, Ui.CARD, 18)
        }
        bar.addView(count, LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 36)).apply { leftMargin = Ui.dp(c, 8) })
        // ✕: closes the tab on screen (the one under it comes back; the last one closed, back home).
        val close = Ui.text(c, "✕", 14f, Ui.FG).apply {
            gravity = android.view.Gravity.CENTER
            background = Ui.round(c, Ui.CARD, 18)
            setOnClickListener { Tabs.current?.let { Tabs.close(it) } }
        }
        bar.addView(close, LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 36)).apply { leftMargin = Ui.dp(c, 8) })
        // •••: the same menu as in app mode (and the scripts' menu commands).
        val more = Ui.text(c, "•••", 11f, Ui.FG, bold = true).apply {
            gravity = android.view.Gravity.CENTER
            background = Ui.round(c, Ui.CARD, 18)
            setOnClickListener { appMenu() }
        }
        bar.addView(more, LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 36)).apply { leftMargin = Ui.dp(c, 8) })
        head.addView(bar)
        root.addView(head)
        view = IrisGeckoView(c).apply { importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_YES }
        val stage = android.widget.FrameLayout(c)
        stage.addView(view, android.widget.FrameLayout.LayoutParams(-1, -1))
        // App mode: no address bar; this small button brings the menu.
        // It can be dragged anywhere (a site may have its own button where it sits); it stays there.
        menuBtn = Ui.text(c, "•••", 11f, android.graphics.Color.WHITE, bold = true).apply {
            gravity = android.view.Gravity.CENTER
            background = Ui.round(c, 0x66000000, 16)
            visibility = android.view.View.GONE
        }
        stage.addView(menuBtn, android.widget.FrameLayout.LayoutParams(Ui.dp(c, 32), Ui.dp(c, 32), android.view.Gravity.TOP or android.view.Gravity.START))
        draggable(menuBtn, stage)
        root.addView(stage, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        Ui.fitBars(root, head, 0)
        setContentView(root)
        Ui.darkBarIcons(this)

        Tabs.onChange = { runOnUiThread { show() } }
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
        val url = intent.getStringExtra("url") ?: return
        IrisApp.instance.withTestExtension { Tabs.open(url, intent.getBooleanExtra("app", false)) }
    }

    private fun show() {
        val s = Tabs.current
        if (s == null) { finish(); return }
        count.text = Tabs.list.size.toString()
        Tabs.list.forEach { watch(it) }
        if (s === shown || !s.isOpen) return  // a tab still being opened by GeckoView comes back here once open
        shown = s
        val app = Tabs.isApp(s)
        applyMode(s)
        // Each tab keeps its own address; switching shows it (switching never reloads the page).
        address.setText(urls[s] ?: "")
        paintStar()
        view.releaseSession()
        view.setSession(s)
        // GeckoView hands the page's form fields to Android's autofill itself; ours wraps it to
        // also ask for the fill when a login field gets focus.
        val inner = s.autofillDelegate
        if (inner != null && inner !is LoginFill) s.autofillDelegate = LoginFill(inner)
    }

    private val backable = java.util.WeakHashMap<GeckoSession, Boolean>()
    private val urls = java.util.WeakHashMap<GeckoSession, String>()
    private val titles = java.util.WeakHashMap<GeckoSession, String>()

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
        val step = Ui.dp(this, 48)
        if (moved > step && bar.visibility == android.view.View.VISIBLE) showBar(false)
        else if (moved < -step && bar.visibility != android.view.View.VISIBLE) showBar(true)
    }

    // App mode: the status bar takes the colour of the top of the page (as Chrome's app windows
    // do), with dark or light icons to suit; the page is read from what is on screen.
    private val tints = java.util.WeakHashMap<GeckoSession, Int>()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val tintNow = Runnable { sampleTop() }

    private fun tintSoon(delay: Long) {
        val s = shown ?: return
        if (!Tabs.isApp(s)) return
        main.removeCallbacks(tintNow)
        main.postDelayed(tintNow, delay)
    }

    private fun sampleTop() {
        val s = shown ?: return
        if (!Tabs.isApp(s) || view.width == 0) return
        view.capturePixels().accept({ bmp ->
            if (bmp == null || shown !== s) return@accept
            val rows = minOf(4, bmp.height)
            var r = 0L; var g = 0L; var b = 0L; var n = 0
            val step = maxOf(1, bmp.width / 64)
            for (y in 0 until rows) {
                var x = 0
                while (x < bmp.width) {
                    val px = bmp.getPixel(x, y)
                    r += android.graphics.Color.red(px); g += android.graphics.Color.green(px); b += android.graphics.Color.blue(px); n++
                    x += step
                }
            }
            if (n == 0) return@accept
            val color = android.graphics.Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
            tints[s] = color
            runOnUiThread { if (shown === s && Tabs.isApp(s)) paintTop(color) }
        }, { })
    }

    private fun isScriptPage(s: GeckoSession): Boolean {
        val base = IrisApp.instance.testExtension?.metaData?.baseUrl ?: return false
        return (urls[s] ?: "").startsWith(base)
    }

    private fun paintTop(color: Int) {
        val s = shown
        head.setBackgroundColor(if (s != null && Tabs.isApp(s) && isScriptPage(s)) color else Ui.BG)
        val light = android.graphics.Color.luminance(color) > 0.5f
        val look = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
        window.insetsController?.setSystemBarsAppearance(if (light) look else 0, look)
    }

    /** A small button that can be dragged; a tap opens the menu; where it was left is kept. */
    private fun draggable(btn: android.view.View, area: android.view.View) {
        val prefs = getSharedPreferences("iris", MODE_PRIVATE)
        area.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (area.width == 0) return@addOnLayoutChangeListener
            btn.x = prefs.getFloat("menuX", 1f) * (area.width - btn.width)
            btn.y = prefs.getFloat("menuY", 0.62f) * (area.height - btn.height)
            keepButtonIn()
        }
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startX = 0f; var startY = 0f; var dragging = false
        btn.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = v.x; startY = v.y; dragging = false
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!dragging && Math.hypot(dx.toDouble(), dy.toDouble()) > slop) dragging = true
                    if (dragging) {
                        v.x = (startX + dx).coerceIn(0f, (area.width - v.width).toFloat())
                        val minY = if (head.visibility == android.view.View.GONE) statusTop().toFloat() else 0f
                        v.y = (startY + dy).coerceIn(minY, (area.height - v.height).toFloat())
                    }
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (dragging) prefs.edit()
                        .putFloat("menuX", v.x / maxOf(1, area.width - v.width))
                        .putFloat("menuY", v.y / maxOf(1, area.height - v.height)).apply()
                    else appMenu()
                }
            }
            true
        }
    }

    /**
     * Browse mode: the address bar on top, under the status bar. App mode: the page runs up under
     * the status bar (its icons over the page, dark or light to suit); the page itself makes room
     * for them (app.js: the page pushed down by the status bar's height, a bar pinned to the top
     * moved down too), told so through the extension's native port.
     */
    private fun applyMode(s: GeckoSession) {
        val app = Tabs.isApp(s)
        // A script's own page: its screen starts under the status bar, which takes the colour of
        // the top of that screen (a script's screen is flat there, so it reads as one piece).
        val own = app && isScriptPage(s)
        head.visibility = if (app && !own) android.view.View.GONE else android.view.View.VISIBLE
        menuBtn.visibility = if (app) android.view.View.VISIBLE else android.view.View.GONE
        showBar(!app)
        if (app) paintTop(tints[s] ?: android.graphics.Color.WHITE) else paintTop(Ui.BG)
        tellPage(s)
        keepButtonIn()
    }

    private fun statusTop(): Int =
        window.decorView.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: 0

    private val ports = java.util.WeakHashMap<GeckoSession, org.mozilla.geckoview.WebExtension.Port>()

    private fun tellPage(s: GeckoSession) {
        val port = ports[s] ?: return
        runCatching {
            port.postMessage(org.json.JSONObject().put("app", Tabs.isApp(s)).put("top", statusTop()))
        }
    }

    /** The page's side of app mode (app.js) connects here, one port per tab. */
    private fun listen(t: GeckoSession) {
        val ext = IrisApp.instance.testExtension ?: return
        t.webExtensionController.setMessageDelegate(ext, object : org.mozilla.geckoview.WebExtension.MessageDelegate {
            override fun onConnect(port: org.mozilla.geckoview.WebExtension.Port) {
                ports[t] = port
                port.setDelegate(object : org.mozilla.geckoview.WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: org.mozilla.geckoview.WebExtension.Port) {
                        val m = message as? org.json.JSONObject ?: return
                        if (m.optString("kind") == "menu") {
                            val items = m.optJSONArray("items") ?: org.json.JSONArray()
                            menus[t] = (0 until items.length()).map { i ->
                                val o = items.getJSONObject(i)
                                o.optString("id") to o.optString("name")
                            }
                        }
                    }

                    override fun onDisconnect(port: org.mozilla.geckoview.WebExtension.Port) {
                        if (ports[t] === port) { ports.remove(t); menus.remove(t) }
                    }
                })
                runOnUiThread { tellPage(t) }
            }
        }, "iris")
    }

    /** The ••• button stays out of the status bar's strip. */
    private fun keepButtonIn() {
        val min = if (head.visibility == android.view.View.GONE) statusTop().toFloat() else 0f
        if (menuBtn.y < min) menuBtn.y = min
    }

    /** The page's menu (••• in either mode), with the menu commands the page's scripts registered. */
    private fun appMenu() {
        val t = Tabs.current ?: return
        val u = urls[t] ?: ""
        val app = Tabs.isApp(t)
        Sheet(this, titles[t]?.takeIf { it.isNotBlank() } ?: u).apply {
            note(u)
            menus[t].orEmpty().forEach { (id, name) ->
                row(name) { runCatching { ports[t]?.postMessage(org.json.JSONObject().put("kind", "menu-run").put("id", id)) } }
            }
            row("刷新") { t.reload() }
            row("复制网址") {
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("网址", u))
                android.widget.Toast.makeText(this@BrowserActivity, "已复制", android.widget.Toast.LENGTH_SHORT).show()
            }
            if (app) row("显示地址栏") { Tabs.setApp(t, false); applyMode(t) }
            else row("像 App 一样显示") { Tabs.setApp(t, true); applyMode(t) }
            row("添加到桌面") { Shortcuts.pin(this@BrowserActivity, titles[t] ?: Icons.host(u), u, app) }
            row("关闭标签", danger = true) { Tabs.close(t) }
        }.show()
    }

    /** Menu commands (GM_registerMenuCommand) the scripts on each tab's page registered: id → name. */
    private val menus = java.util.WeakHashMap<GeckoSession, List<Pair<String, String>>>()

    // (Not inside a TextView's apply: TextView has its own `urls`.)
    private fun addToHome() {
        val t = Tabs.current ?: return
        val u = urls[t] ?: ""
        if (u.isBlank() || u.startsWith("about:")) return
        SiteEdit.open(this, titles[t] ?: "", u.substringBefore("#iris"), existing = Nav.find(u)) { paintStar() }
    }

    private fun paintStar() {
        val u = Tabs.current?.let { urls[it] }
        star.text = if (Nav.find(u) != null) "★" else "☆"
        star.setTextColor(if (Nav.find(u) != null) Ui.ACCENT else Ui.FG)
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

    companion object { const val PICK = 7 }

    /**
     * Logins with the phone's password manager (Google's here): GeckoView reports the fields; on a
     * login field's focus we ask Android to show the fill (without that nothing showed).
     */
    private inner class LoginFill(private val inner: org.mozilla.geckoview.Autofill.Delegate) : org.mozilla.geckoview.Autofill.Delegate {
        private val manager get() = getSystemService(android.view.autofill.AutofillManager::class.java)

        /** A field of a page that has a password field somewhere (a login form). */
        private fun isLogin(session: GeckoSession, node: org.mozilla.geckoview.Autofill.Node): Boolean {
            fun pw(n: org.mozilla.geckoview.Autofill.Node): Boolean =
                n.getAttribute("type").equals("password", true) || n.children.any { pw(it) }
            return pw(node) || runCatching { pw(session.autofillSession.root) }.getOrDefault(false)
        }

        override fun onSessionStart(session: GeckoSession) = inner.onSessionStart(session)
        override fun onSessionCommit(session: GeckoSession, node: org.mozilla.geckoview.Autofill.Node, data: org.mozilla.geckoview.Autofill.NodeData) = inner.onSessionCommit(session, node, data)
        override fun onSessionCancel(session: GeckoSession) = inner.onSessionCancel(session)
        override fun onNodeRemove(session: GeckoSession, node: org.mozilla.geckoview.Autofill.Node, data: org.mozilla.geckoview.Autofill.NodeData) = inner.onNodeRemove(session, node, data)
        override fun onNodeUpdate(session: GeckoSession, node: org.mozilla.geckoview.Autofill.Node, data: org.mozilla.geckoview.Autofill.NodeData) = inner.onNodeUpdate(session, node, data)
        override fun onNodeBlur(session: GeckoSession, node: org.mozilla.geckoview.Autofill.Node, data: org.mozilla.geckoview.Autofill.NodeData) = inner.onNodeBlur(session, node, data)

        override fun onNodeAdd(session: GeckoSession, node: org.mozilla.geckoview.Autofill.Node, data: org.mozilla.geckoview.Autofill.NodeData) = inner.onNodeAdd(session, node, data)

        override fun onNodeFocus(session: GeckoSession, node: org.mozilla.geckoview.Autofill.Node, data: org.mozilla.geckoview.Autofill.NodeData) {
            inner.onNodeFocus(session, node, data)
            if (session !== shown || !isLogin(session, node)) return
            val r = node.screenRect
            runCatching { manager?.requestAutofill(view, data.id, android.graphics.Rect(r)) }
        }
    }

    /** Follows every tab, on screen or not: whether it can go back, and its address. */
    private fun watch(t: GeckoSession) {
        if (urls.containsKey(t)) return
        urls[t] = ""
        t.navigationDelegate = object : GeckoSession.NavigationDelegate {
            // A .user.js link: offered for installing instead of shown as text.
            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.AllowOrDeny>? {
                val uri = request.uri
                if (Regex("^https?://[^?#]+\\.user\\.js([?#].*)?$", RegexOption.IGNORE_CASE).matches(uri)) {
                    runOnUiThread { ScriptInstall.fromUrl(this@BrowserActivity, uri) }
                    return org.mozilla.geckoview.GeckoResult.fromValue(org.mozilla.geckoview.AllowOrDeny.DENY)
                }
                return null
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { backable[session] = canGoBack }
        }
        t.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStop(session: GeckoSession, success: Boolean) { if (session === shown) { tintSoon(300); main.postDelayed({ tintSoon(0) }, 2000) } }
            override fun onPageStart(session: GeckoSession, url: String) {
                urls[session] = url
                if (session === shown) runOnUiThread { if (!address.hasFocus()) address.setText(url); paintStar(); lastY = 0; moved = 0; if (!Tabs.isApp(session)) showBar(true) else applyMode(session) }
            }
        }
        t.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) { if (title != null) titles[session] = title }
            override fun onFirstContentfulPaint(session: GeckoSession) { if (session === shown) tintSoon(0) }
        }
        t.promptDelegate = Prompts(this)
        listen(t)
        t.scrollDelegate = object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                if (session === shown) { scrolled(scrollY); tintSoon(600) }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val s = Tabs.current ?: return super.onBackPressed()
        if (backable[s] == true) s.goBack() else Tabs.close(s)
    }

    override fun onDestroy() {
        if (isFinishing) { Tabs.onChange = null; view.releaseSession(); Tabs.closeAll() }
        super.onDestroy()
    }
}
