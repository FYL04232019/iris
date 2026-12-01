package app.iris

import android.content.Context
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings

/**
 * 电脑版 (as Edge's "desktop site"): the sites the user switched to their desktop version, kept by
 * site (host, give or take "www."), so every tab opening them gets it, until switched back. A tab
 * showing a site so marked says it is desktop Firefox and lays the page out at a desktop width.
 */
object Desktop {
    private fun prefs(c: Context) = c.getSharedPreferences("desktop", Context.MODE_PRIVATE)

    private fun host(url: String?): String? =
        runCatching { android.net.Uri.parse(url ?: return null).host }.getOrNull()?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotEmpty() }

    /** Whether [url]'s site is to be shown as on a computer. */
    fun wants(c: Context, url: String?): Boolean {
        val h = host(url) ?: return false
        return prefs(c).getStringSet("hosts", emptySet())!!.contains(h)
    }

    fun set(c: Context, url: String?, on: Boolean) {
        val h = host(url) ?: return
        val now = prefs(c).getStringSet("hosts", emptySet())!!.toMutableSet()
        if (on) now += h else now -= h
        prefs(c).edit().putStringSet("hosts", now).apply()
    }

    /** What the tab says it is now. */
    fun on(s: GeckoSession) = s.settings.userAgentMode == GeckoSessionSettings.USER_AGENT_MODE_DESKTOP

    /** Says it is a computer (or a phone) from the next page it loads on. */
    fun apply(s: GeckoSession, on: Boolean) {
        s.settings.userAgentMode = if (on) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
        s.settings.viewportMode = if (on) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
    }

    /** Before [s] loads [url]: as that site wants. */
    fun prepare(s: GeckoSession, url: String?) = apply(s, wants(IrisApp.instance, url))
}
