package app.iris

import android.content.Context

/**
 * 实验功能: what is not settled yet stays behind this, off until the user turns it on (the version
 * at the foot of the home page's ⋯, tapped five times; again to turn it off). 阅读 is the first.
 */
object Lab {
    private fun prefs(c: Context) = c.getSharedPreferences("lab", Context.MODE_PRIVATE)
    fun on(c: Context) = prefs(c).getBoolean("on", false)
    fun set(c: Context, on: Boolean) = prefs(c).edit().putBoolean("on", on).apply()
}
