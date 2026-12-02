package app.iris

import android.app.Activity
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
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
    private var popup: PopupWindow? = null

    private fun prefs() = a.getSharedPreferences("reader", android.content.Context.MODE_PRIVATE)
    private fun speed() = prefs().getFloat("speed", 1f).takeIf { it in SPEEDS } ?: 1f
    private fun label(v: Float) = (if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString().trimEnd('0')) + "×"

    fun start(t: GeckoSession) {
        if (session != null && session !== t) stop()
        session = t
        state = "running"; pct = -1
        bar.readStart({ play() }, { speeds(it) }, { stop() })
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
        popup?.dismiss(); popup = null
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

    /** A touch outside the open reading bar closes it back to the small capsule. */
    fun touch(e: MotionEvent) {
        if (session == null || !bar.readOpen || e.actionMasked != MotionEvent.ACTION_DOWN) return
        if (popup?.isShowing == true || bar.contains(e)) return
        bar.readLayout(false)
    }

    private fun paint() = bar.readShow(state, pct, label(speed()))

    private fun keep(on: Boolean) {
        val f = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (on) a.window.addFlags(f) else a.window.clearFlags(f)
    }

    /** The speeds, in a row over the toolbar; one picked, it closes. */
    private fun speeds(anchor: View) {
        popup?.dismiss()
        val now = speed()
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            val p = Ui.dp(a, 4)
            setPadding(p, p, p, p)
        }
        val pop = PopupWindow(row, -2, -2, true)
        SPEEDS.forEach { v ->
            val on = v == now
            row.addView(Ui.text(a, label(v), 13f, if (on) Ui.CARD else Ui.FG, bold = on).apply {
                gravity = Gravity.CENTER
                setPadding(Ui.dp(a, 9), 0, Ui.dp(a, 9), 0)
                background = if (on) Ui.round(a, Ui.ACCENT, 14) else Ui.ripple(a)
                setOnClickListener {
                    prefs().edit().putFloat("speed", v).apply()
                    session?.let { t -> send(t, JSONObject().put("read", "speed").put("speed", v.toDouble())) }
                    paint()
                    pop.dismiss()
                }
            }, LinearLayout.LayoutParams(-2, Ui.dp(a, 30)))
        }
        pop.setBackgroundDrawable(Ui.round(a, Look.field(a), 18))
        pop.elevation = Ui.dp(a, 3).toFloat()
        pop.isOutsideTouchable = true
        pop.setOnDismissListener { if (popup === pop) popup = null }
        row.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val w = row.measuredWidth
        pop.showAsDropDown(anchor, anchor.width - w + Ui.dp(a, 48), -(anchor.height + row.measuredHeight + Ui.dp(a, 12)))
        popup = pop
    }

    companion object {
        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    }
}
