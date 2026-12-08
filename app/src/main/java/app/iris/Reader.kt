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
        goOn = false; held?.recycle(); held = null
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
    /** A touch begun outside the open bar, held back until it shows itself a tap or not. */
    private var held: MotionEvent? = null
    private val slop = android.view.ViewConfiguration.get(a).scaledTouchSlop

    /** The small capsule tapped while reading: the bar opens (the settings), reading waits meanwhile. */
    private fun open() {
        val t = session ?: return
        goOn = state == "running"
        if (goOn) send(t, JSONObject().put("read", "pause").put("speed", speed().toDouble()))
        bar.readLayout(true)
    }

    /**
     * A tap outside the open bar closes it back to the small capsule, and reading goes on if it waited
     * for the bar; the page never sees that tap. Anything else (a swipe) is the page's, as ever.
     * [EAT]: the touch is ours; a MotionEvent: the held-back start, to hand to the page first; null:
     * the page's.
     */
    fun touch(e: MotionEvent): Any? {
        val h = held
        if (h != null) {
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    if (Math.hypot((e.rawX - h.rawX).toDouble(), (e.rawY - h.rawY).toDouble()) <= slop) return EAT
                    held = null
                    return h
                }
                MotionEvent.ACTION_UP -> {
                    held = null; h.recycle()
                    bar.readLayout(false)
                    if (goOn) { goOn = false; session?.let { send(it, JSONObject().put("read", "resume").put("speed", speed().toDouble())) } }
                    return EAT
                }
                MotionEvent.ACTION_CANCEL -> { held = null; h.recycle(); return EAT }
                else -> { held = null; return h }
            }
        }
        if (session == null || !bar.readOpen || e.actionMasked != MotionEvent.ACTION_DOWN || bar.contains(e)) return null
        held = MotionEvent.obtain(e)
        return EAT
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
        /** [touch]: the touch is ours. */
        val EAT = Any()
        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    }
}
