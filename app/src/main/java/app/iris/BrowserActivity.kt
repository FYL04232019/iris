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
    private var shown: GeckoSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.BG) }
        val bar = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 8))
        }
        address = EditText(c).apply {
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
        bar.addView(star, LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 36)).apply { leftMargin = Ui.dp(c, 12) })
        count = Ui.text(c, "1", 12f, Ui.FG, bold = true).apply {
            gravity = android.view.Gravity.CENTER
            background = Ui.round(c, Ui.CARD, 18)
        }
        bar.addView(count, LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 36)).apply { leftMargin = Ui.dp(c, 12) })
        // ✕: closes the tab on screen (the one under it comes back; the last one closed, back home).
        val close = Ui.text(c, "✕", 14f, Ui.FG).apply {
            gravity = android.view.Gravity.CENTER
            background = Ui.round(c, Ui.CARD, 18)
            setOnClickListener { Tabs.current?.let { Tabs.close(it) } }
        }
        bar.addView(close, LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 36)).apply { leftMargin = Ui.dp(c, 12) })
        root.addView(bar)
        view = GeckoView(c).apply { importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_YES }
        root.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        Ui.fitBars(root, bar, Ui.dp(c, 8))
        setContentView(root)
        Ui.darkBarIcons(this)

        Tabs.onChange = { runOnUiThread { show() } }
        Nav.load(c)
        val url = intent.getStringExtra("url")
        // The extension first, so its content script is there from the first page on.
        // A site opened from the home page is a new tab (the screen coming back after Android
        // recreated it shows the tabs it had).
        IrisApp.instance.withTestExtension {
            if (url != null && (savedInstanceState == null || Tabs.list.isEmpty())) Tabs.open(url) else show()
        }
    }

    private fun show() {
        val s = Tabs.current
        if (s == null) { finish(); return }
        count.text = Tabs.list.size.toString()
        Tabs.list.forEach { watch(it) }
        if (s === shown || !s.isOpen) return  // a tab still being opened by GeckoView comes back here once open
        shown = s
        // Each tab keeps its own address; switching shows it (switching never reloads the page).
        address.setText(urls[s] ?: "")
        paintStar()
        view.releaseSession()
        view.setSession(s)
        // GeckoView hands the page's form fields to Android's autofill itself; ours wraps it to
        // also ask for the fill when a login field gets focus, and to tell what it sees.
        val inner = s.autofillDelegate
        if (inner != null && inner !is LoginFill) s.autofillDelegate = LoginFill(inner)
    }

    private val backable = java.util.WeakHashMap<GeckoSession, Boolean>()
    private val urls = java.util.WeakHashMap<GeckoSession, String>()
    private val titles = java.util.WeakHashMap<GeckoSession, String>()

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
     * login field's focus we ask Android to show the fill. A short note on a page with a password
     * field says whether the phone's autofill is on for Iris (to find out why nothing shows).
     */
    private inner class LoginFill(private val inner: org.mozilla.geckoview.Autofill.Delegate) : org.mozilla.geckoview.Autofill.Delegate {
        private val told = java.util.WeakHashMap<GeckoSession, Boolean>()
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

        override fun onNodeAdd(session: GeckoSession, node: org.mozilla.geckoview.Autofill.Node, data: org.mozilla.geckoview.Autofill.NodeData) {
            inner.onNodeAdd(session, node, data)
            if (session !== shown || told[session] == true || !isLogin(session, node)) return
            told[session] = true
            val m = manager
            // (hasEnabledAutofillServices() only says whether Iris itself is the service: not used.)
            val service = runCatching { m?.autofillServiceComponentName?.packageName }.getOrNull() ?: "未知"
            val state = when {
                m == null || !m.isAutofillSupported -> "这台手机不支持自动填充"
                !m.isEnabled -> "自动填充对 Iris 是关的（服务：$service）"
                else -> "自动填充对 Iris 是开的（服务：$service）"
            }
            android.widget.Toast.makeText(this@BrowserActivity, "这页有登录框：$state", android.widget.Toast.LENGTH_SHORT).show()
        }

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
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { backable[session] = canGoBack }
        }
        t.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                urls[session] = url
                if (session === shown) runOnUiThread { if (!address.hasFocus()) address.setText(url); paintStar() }
            }
        }
        t.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) { if (title != null) titles[session] = title }
        }
        t.promptDelegate = Prompts(this)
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
