package app.iris

import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

/**
 * Tabs, as the app keeps them: GeckoView has none of its own. A tab is a GeckoSession. They stay in
 * the order they were opened (a new one right after the one on screen), so swiping left and right
 * goes through them in that order; closing one shows its neighbour. One screen shows them
 * (BrowserActivity); the home page lists them too.
 */
object Tabs {
    val list = mutableListOf<GeckoSession>()
    var onChange: (() -> Unit)? = null

    /** The address a new tab is being opened on, to show until its page begins: a web page's; else none. */
    fun webOnly(url: String?): String = url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()

    /** Which one is on screen. */
    var index = -1
        private set

    val current: GeckoSession? get() = list.getOrNull(index)

    /** Each tab's address and title (for the tab list, from any screen), and its last picture. */
    val urls = java.util.WeakHashMap<GeckoSession, String>()
    val titles = java.util.WeakHashMap<GeckoSession, String>()
    val thumbs = java.util.WeakHashMap<GeckoSession, android.graphics.Bitmap>()
    /** The home page's last picture (the page left of every tab, and what a new tab shows). */
    var home: android.graphics.Bitmap? = null

    /** On the home page left of every tab (not on any tab). */
    var atHome = true

    // New tabs (＋): they show the home page until a site is opened in them.
    private val homes = java.util.Collections.newSetFromMap(java.util.WeakHashMap<GeckoSession, Boolean>())
    fun isHome(s: GeckoSession) = s in homes

    /** ＋: a new tab (the home page), right after the one on screen, shown. */
    fun newHome(): GeckoSession {
        val session = GeckoSession()
        app[session] = false
        homes += session
        session.open(IrisApp.instance.runtime)
        Diag.iris(session, "新标签（＋，首页）")
        IrisApp.instance.testExtension?.let { watchClose(session, it) }
        place(session)
        atHome = false
        onChange?.invoke()
        return session
    }

    /** A site opened from a new tab: in that tab. */
    fun fill(s: GeckoSession, url: String, asApp: Boolean) {
        homes -= s
        app[s] = asApp
        urls[s] = url
        Desktop.prepare(s, url)
        s.loadUri(url)
    }

    /** A new tab goes right after the one on screen, and is shown. */
    private fun place(session: GeckoSession) {
        val at = if (index < 0) list.size else index + 1
        list.add(at.coerceIn(0, list.size), session)
        index = list.indexOf(session)
    }

    // Tabs shown as an app: no address bar.
    private val app = java.util.WeakHashMap<GeckoSession, Boolean>()
    fun isApp(s: GeckoSession) = app[s] == true
    fun setApp(s: GeckoSession, on: Boolean) { app[s] = on }

    fun open(url: String?, asApp: Boolean = false): GeckoSession {
        val session = GeckoSession()
        app[session] = asApp
        session.open(IrisApp.instance.runtime)
        Diag.iris(session, "新标签（Iris 打开）" + if (asApp) "，原生模式" else "", url.orEmpty())
        IrisApp.instance.testExtension?.let { watchClose(session, it) }
        place(session)
        if (url != null) { urls[session] = webOnly(url); Desktop.prepare(session, url); session.loadUri(url) }
        onChange?.invoke()
        return session
    }

    /**
     * A tab the page itself opens (a link with target=_blank, window.open): handed to GeckoView
     * unopened (it opens it, keeping the page that opened it as its opener, as a login window
     * needs), on top, in the same mode as the page that opened it, shown once open.
     */
    fun adopt(asApp: Boolean): GeckoSession {
        onCover?.invoke()
        val session = GeckoSession()
        app[session] = asApp
        Diag.iris(session, "新标签（网页自己打开：链接或 window.open）")
        IrisApp.instance.testExtension?.let { watchClose(session, it) }
        place(session)
        showWhenOpen(session)
        return session
    }

    /** Tabs a script opened (its task's): kept going while off screen, as long as Iris is in front. */
    val scripted = java.util.Collections.newSetFromMap(java.util.WeakHashMap<GeckoSession, Boolean>())

    /** Brings a tab to the screen (its place in the order stays). */
    fun select(session: GeckoSession) {
        val i = list.indexOf(session)
        if (i < 0 || i == index) return
        index = i
        Diag.iris(session, "切到这个标签")
        onChange?.invoke()
    }

    /** A page or a script is opening a tab over the one on screen: its picture is taken from now on, while the new one opens. */
    var onCover: (() -> Unit)? = null

    // Tabs a page or a script opened, not shown yet.
    private val arriving = java.util.Collections.newSetFromMap(java.util.WeakHashMap<GeckoSession, Boolean>())
    /** True once for each. */
    fun arrived(s: GeckoSession) = arriving.remove(s)

    private fun showWhenOpen(session: GeckoSession) {
        arriving += session
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        fun whenOpen(tries: Int) {
            if (session.isOpen || tries == 0) onChange?.invoke() else main.postDelayed({ whenOpen(tries - 1) }, 50)
        }
        main.post { whenOpen(100) }
    }

    /** Its neighbour comes up (the one after it, or before it when it was the last). */
    fun close(session: GeckoSession) {
        val i = list.indexOf(session)
        if (i < 0) return
        Diag.iris(session, "关掉标签")
        list.removeAt(i)
        if (i < index || (i == index && index >= list.size)) index--
        if (list.isEmpty()) index = -1
        thumbs.remove(session)
        homes.remove(session)
        scripted.remove(session)
        arriving.remove(session)
        session.close()
        onChange?.invoke()
    }

    fun closeAll() {
        list.toList().forEach { it.close() }
        list.clear()
        index = -1
    }

    /** What the extension may do with tabs: open one (tabs.create), close one (tabs.remove). */
    fun attach(ext: WebExtension, scripted: Boolean = true) {
        ext.setTabDelegate(object : WebExtension.TabDelegate {
            override fun onNewTab(source: WebExtension, createDetails: WebExtension.CreateTabDetails): GeckoResult<GeckoSession>? {
                onCover?.invoke()
                // Unopened: GeckoView opens the session and loads the extension's address itself
                // (an opened one it refuses, and tabs.create fails with "not supported").
                val session = GeckoSession()
                Diag.iris(session, "新标签（扩展打开：GM_openInTab）", createDetails.url.orEmpty())
                urls[session] = webOnly(createDetails.url)
                if (scripted) this@Tabs.scripted.add(session)
                watchClose(session, ext)
                place(session)
                // Shown once GeckoView has opened it: GeckoView.setSession would open it first.
                showWhenOpen(session)
                return GeckoResult.fromValue(session)
            }
        })
        list.forEach { watchClose(it, ext) }
    }

    private fun watchClose(session: GeckoSession, ext: WebExtension) {
        session.webExtensionController.setTabDelegate(ext, object : WebExtension.SessionTabDelegate {
            override fun onCloseTab(source: WebExtension?, session: GeckoSession): GeckoResult<AllowOrDeny> {
                close(session)
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }
        })
    }
}
