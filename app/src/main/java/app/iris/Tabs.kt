package app.iris

import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

/**
 * Tabs, as the app keeps them: GeckoView has none of its own. A tab is a GeckoSession; the one on
 * screen is the last one. An extension's tabs.create opens one on top (shown at once), tabs.remove
 * closes it and the one under it comes back. One screen shows them (BrowserActivity).
 */
object Tabs {
    val list = mutableListOf<GeckoSession>()
    var onChange: (() -> Unit)? = null

    val current: GeckoSession? get() = list.lastOrNull()

    // Tabs shown as an app: no address bar.
    private val app = java.util.WeakHashMap<GeckoSession, Boolean>()
    fun isApp(s: GeckoSession) = app[s] == true
    fun setApp(s: GeckoSession, on: Boolean) { app[s] = on }

    fun open(url: String?, asApp: Boolean = false): GeckoSession {
        val session = GeckoSession()
        app[session] = asApp
        session.open(IrisApp.instance.runtime)
        IrisApp.instance.testExtension?.let { watchClose(session, it) }
        list += session
        if (url != null) session.loadUri(url)
        onChange?.invoke()
        return session
    }

    /**
     * A tab the page itself opens (a link with target=_blank, window.open): handed to GeckoView
     * unopened (it opens it, keeping the page that opened it as its opener, as a login window
     * needs), on top, in the same mode as the page that opened it, shown once open.
     */
    fun adopt(asApp: Boolean): GeckoSession {
        val session = GeckoSession()
        app[session] = asApp
        IrisApp.instance.testExtension?.let { watchClose(session, it) }
        list += session
        showWhenOpen(session)
        return session
    }

    /** Brings a tab to the screen (it goes on top). */
    fun select(session: GeckoSession) {
        if (!list.remove(session)) return
        list += session
        onChange?.invoke()
    }

    private fun showWhenOpen(session: GeckoSession) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        fun whenOpen(tries: Int) {
            if (session.isOpen || tries == 0) onChange?.invoke() else main.postDelayed({ whenOpen(tries - 1) }, 50)
        }
        main.post { whenOpen(100) }
    }

    fun close(session: GeckoSession) {
        if (!list.remove(session)) return
        session.close()
        onChange?.invoke()
    }

    fun closeAll() {
        list.toList().forEach { it.close() }
        list.clear()
    }

    /** What the extension may do with tabs: open one (tabs.create), close one (tabs.remove). */
    fun attach(ext: WebExtension) {
        ext.setTabDelegate(object : WebExtension.TabDelegate {
            override fun onNewTab(source: WebExtension, createDetails: WebExtension.CreateTabDetails): GeckoResult<GeckoSession>? {
                // Unopened: GeckoView opens the session and loads the extension's address itself
                // (an opened one it refuses, and tabs.create fails with "not supported").
                val session = GeckoSession()
                watchClose(session, ext)
                list += session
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
