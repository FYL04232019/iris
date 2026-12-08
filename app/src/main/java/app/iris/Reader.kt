package app.iris

import android.app.Activity
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession

/**
 * 阅读 (实验功能): the page on screen scrolls itself slowly to its end (reader.js does the
 * scrolling); the toolbar is its control (BottomBar's reading capsule). One tab at a time: another
 * tab on screen, the page becoming another one, or ✕ ends it. While it scrolls the screen stays on.
 * The speed is kept for next time (one for every site).
 */
class Reader(private val a: Activity, private val bar: BottomBar, private val send: (GeckoSession, JSONObject) -> Unit) {
    /** The tab being read (null: none). */
    var session: GeckoSession? = null
        private set
    private var state = "running"
    private var pct = -1

    private fun prefs() = a.getSharedPreferences("reader", android.content.Context.MODE_PRIVATE)
    private fun speed() = prefs().getFloat("speed", 1f).takeIf { it in SPEEDS } ?: 1f

    fun start(t: GeckoSession) {
        if (session != null && session !== t) stop()
        session = t
        state = "running"; pct = -1
        bar.readStart({ play() }, { open() }, { setSpeed(it) }, { stop() })
        paint()
        send(t, JSONObject().put("read", "start").put("speed", speed().toDouble()))
        keep(true)
    }

    private fun play() {
        val t = session ?: return
        val what = when (state) { "running" -> "pause"; "none" -> "start"; else -> "resume" }
        send(t, JSONObject().put("read", what).put("speed", speed().toDouble()))
    }

    /** ✕ (or another tab on screen): the page stops, the toolbar comes back. */
    fun stop() {
        session?.let { send(it, JSONObject().put("read", "stop")) }
        end()
    }

    private fun end() {
        goOn = false; eating = false
        session = null
        keep(false)
        bar.readEnd()
    }

    /** What the page says (reader.js): its state and how far it is. */
    fun onPage(t: GeckoSession, st: String, p: Int) {
        if (t !== session) return
        if (st == "off") { end(); return }
        state = st; pct = p
        paint()
        keep(st == "running")
    }

    /** The tab's page is gone (closed, or another page loaded). */
    fun gone(t: GeckoSession) { if (t === session) end() }

    /** Reading waited while the bar was open: it goes on when the bar closes. */
    private var goOn = false
    /** A touch begun outside the open bar: all of it (down to up) is ours, the page never sees it. */
    private var eating = false
    /** Where and when it began, and whether a second finger came: a tap or not, told at its end. */
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var many = false
    private val slop = android.view.ViewConfiguration.get(a).scaledTouchSlop
    private val longPress = android.view.ViewConfiguration.getLongPressTimeout()

    /** The small capsule tapped while reading: the bar opens (the settings), reading waits meanwhile. */
    private fun open() {
        val t = session ?: return
        goOn = state == "running"
        if (goOn) send(t, JSONObject().put("read", "pause").put("speed", speed().toDouble()))
        bar.readLayout(true)
    }

    /**
     * Touches outside the open bar are all ours (the page and the toolbar's gestures get none of
     * them): a tap (lifted within the touch slop, before a long press, one finger) closes it back to
     * the small capsule, and reading goes on if it waited for the bar; anything else does nothing.
     * True while the touch is ours.
     */
    fun touch(e: MotionEvent): Boolean {
        if (eating) {
            when (e.actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN -> many = true
                MotionEvent.ACTION_CANCEL -> eating = false
                MotionEvent.ACTION_UP -> {
                    eating = false
                    val still = Math.hypot((e.rawX - downX).toDouble(), (e.rawY - downY).toDouble()) <= slop
                    if (!many && still && e.eventTime - downAt < longPress && bar.readOpen) {
                        bar.readLayout(false)
                        if (goOn) { goOn = false; session?.let { send(it, JSONObject().put("read", "resume").put("speed", speed().toDouble())) } }
                    }
                }
            }
            return true
        }
        if (session == null || !bar.readOpen || e.actionMasked != MotionEvent.ACTION_DOWN) return false
        if (bar.contains(e)) return false
        eating = true; many = false
        downX = e.rawX; downY = e.rawY; downAt = e.eventTime
        return true
    }

    private fun paint() = bar.readShow(state, pct, speed())

    private fun keep(on: Boolean) {
        val f = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (on) a.window.addFlags(f) else a.window.clearFlags(f)
    }

    /** The slider moved: the speed from now on (and next time). */
    private fun setSpeed(v: Float) {
        prefs().edit().putFloat("speed", v).apply()
        session?.let { t -> send(t, JSONObject().put("read", "speed").put("speed", v.toDouble())) }
        paint()
    }

    companion object {
        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    }
}
