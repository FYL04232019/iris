package app.iris

import android.app.Activity
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Line icons on a 24 grid (Material's outlined style, 2 wide). */
class Glyph(private val kind: Kind, color: Int) : Drawable() {
    enum class Kind { BACK, FORWARD, PLUS, MENU, TABS }

    /** For [Kind.TABS]: the number in the square. */
    var count = 0
        set(v) { field = v; invalidateSelf() }

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textAlign = Paint.Align.CENTER; isFakeBoldText = true }

    override fun draw(c: Canvas) {
        val b = bounds
        val k = minOf(b.width(), b.height()) / 24f
        val x0 = b.exactCenterX() - 12 * k
        val y0 = b.exactCenterY() - 12 * k
        fun X(v: Float) = x0 + v * k
        fun Y(v: Float) = y0 + v * k
        line.strokeWidth = 2 * k * 0.9f
        val p = Path()
        when (kind) {
            Kind.BACK -> { p.moveTo(X(19f), Y(12f)); p.lineTo(X(5f), Y(12f)); p.moveTo(X(11f), Y(6f)); p.lineTo(X(5f), Y(12f)); p.lineTo(X(11f), Y(18f)) }
            Kind.FORWARD -> { p.moveTo(X(5f), Y(12f)); p.lineTo(X(19f), Y(12f)); p.moveTo(X(13f), Y(6f)); p.lineTo(X(19f), Y(12f)); p.lineTo(X(13f), Y(18f)) }
            Kind.PLUS -> { p.moveTo(X(12f), Y(5f)); p.lineTo(X(12f), Y(19f)); p.moveTo(X(5f), Y(12f)); p.lineTo(X(19f), Y(12f)) }
            Kind.MENU -> { for (y in listOf(7f, 12f, 17f)) { p.moveTo(X(4.5f), Y(y)); p.lineTo(X(19.5f), Y(y)) } }
            Kind.TABS -> {
                c.drawRoundRect(RectF(X(4f), Y(4f), X(20f), Y(20f)), 3 * k, 3 * k, line)
                val n = if (count > 99) "∞" else count.toString()
                text.textSize = (if (n.length > 1) 8.5f else 10f) * k
                c.drawText(n, X(12f), Y(12f) - (text.descent() + text.ascent()) / 2, text)
                return
            }
        }
        c.drawPath(p, line)
    }

    override fun setAlpha(alpha: Int) { line.alpha = alpha; text.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(cf: ColorFilter?) { line.colorFilter = cf; text.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * The bottom toolbar (as Edge's): ← → ＋ [tabs] ≡, 48dp, over the bottom of the screen, behind the
 * gesture bar too. It comes up with a swipe up from the bottom and goes with a tap or a scroll of the
 * page, or a swipe down on it.
 */
class BottomBar(private val a: Activity, onBack: () -> Unit, onForward: () -> Unit, onNew: () -> Unit, onTabs: () -> Unit, onMenu: () -> Unit) {
    private val back = Glyph(Glyph.Kind.BACK, Ui.FG)
    private val forward = Glyph(Glyph.Kind.FORWARD, Ui.FG)
    private val tabs = Glyph(Glyph.Kind.TABS, Ui.FG)
    private val backBtn: View
    private val forwardBtn: View
    private val h = Ui.dp(a, 48)

    val view: LinearLayout = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isBaselineAligned = false
        setBackgroundColor(Ui.CARD)
        elevation = Ui.dp(a, 8).toFloat()
        isClickable = true
    }

    init {
        fun button(d: Drawable, go: () -> Unit): View = View(a).apply {
            background = Ui.ripple(a)
            foreground = InsetDrawableCentered(d, Ui.dp(a, 24))
            setOnClickListener { go() }
        }.also { v -> view.addView(v, LinearLayout.LayoutParams(0, h, 1f)) }
        backBtn = button(back, onBack)
        forwardBtn = button(forward, onForward)
        button(Glyph(Glyph.Kind.PLUS, Ui.FG), onNew)
        button(tabs, onTabs)
        button(Glyph(Glyph.Kind.MENU, Ui.FG), onMenu)
        val root = a.window.decorView as ViewGroup
        root.addView(view, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        view.setOnApplyWindowInsetsListener { v, insets ->
            val nav = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
            v.setPadding(0, 0, 0, nav)
            if (!shown) v.translationY = full()
            insets
        }
        view.visibility = View.INVISIBLE
        view.post { view.translationY = full(); view.visibility = View.VISIBLE; view.requestApplyInsets() }
    }

    var shown = false
        private set

    private fun full() = (view.height.takeIf { it > 0 } ?: (h + view.paddingBottom)).toFloat() + Ui.dp(a, 8)

    fun set(canBack: Boolean, canForward: Boolean, count: Int) {
        backBtn.isEnabled = canBack; backBtn.alpha = if (canBack) 1f else 0.35f
        forwardBtn.isEnabled = canForward; forwardBtn.alpha = if (canForward) 1f else 0.35f
        tabs.count = count
    }

    /** Following the finger: [up] px up from hidden. */
    fun drag(up: Float) {
        view.animate().cancel()
        view.translationY = (full() - up).coerceIn(0f, full())
    }

    fun openHeight() = full()

    /** How far it is up (px). */
    fun pulled() = full() - view.translationY

    fun show() { shown = true; view.animate().translationY(0f).setDuration(160).start() }
    fun hide() { if (!shown && view.translationY >= full()) return; shown = false; view.animate().translationY(full()).setDuration(160).start() }

    fun contains(e: MotionEvent): Boolean {
        if (!shown) return false
        val r = android.graphics.Rect()
        return view.getGlobalVisibleRect(r) && r.contains(e.rawX.toInt(), e.rawY.toInt())
    }

    /** A drawable drawn [size] px square in the middle of the view. */
    private class InsetDrawableCentered(private val d: Drawable, private val size: Int) : Drawable() {
        override fun draw(c: Canvas) {
            val b = bounds
            d.setBounds(b.centerX() - size / 2, b.centerY() - size / 2, b.centerX() + size / 2, b.centerY() + size / 2)
            d.draw(c)
        }
        override fun setAlpha(alpha: Int) = d.setAlpha(alpha)
        override fun setColorFilter(cf: ColorFilter?) = d.setColorFilter(cf)
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}

/**
 * The bottom edge, watched before the page sees a touch (an Activity's dispatchTouchEvent):
 * - a swipe up from the middle third of the strip just above the gesture bar (32dp): the toolbar
 *   follows the finger; let go: the last movement decides (up: it stays, down: it goes); a finger
 *   that had stopped: up 24dp or more, it stays;
 * - a swipe left or right from anywhere along that strip, or along the toolbar: [onSlide] (switching
 *   tabs), the page following the finger;
 * - a swipe down on the toolbar: it goes; a touch anywhere else on the page while it is up: it goes
 *   (the touch still reaches the page).
 * Until the swipe is told apart from a tap, the page gets the touch too; once it is ours, the page
 * gets a cancel.
 */
class BottomEdge(private val a: Activity, private val bar: BottomBar, private val slide: Slide?) {
    interface Slide {
        fun start()
        fun move(dx: Float)
        /** [vx]: the finger's speed when let go, px/s. */
        fun end(dx: Float, vx: Float)
    }

    private enum class Mode { NONE, MAYBE, UP, DOWN, SIDE }
    private var mode = Mode.NONE
    private var upAllowed = false
    private var onBar = false
    private var x0 = 0f
    private var y0 = 0f
    private var tracker: VelocityTracker? = null
    private val slop = ViewConfiguration.get(a).scaledTouchSlop

    private fun stripBottom(): Int {
        val d = a.window.decorView
        val nav = d.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.navigationBars())?.bottom ?: 0
        val ime = d.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.ime())?.bottom ?: 0
        return d.height - maxOf(nav, ime)
    }

    /** Something over the toolbar (a sheet, the tab list): the system's bar backgrounds aside. */
    private fun covered(): Boolean {
        val decor = a.window.decorView as ViewGroup
        val i = decor.indexOfChild(bar.view)
        if (i < 0) return true
        for (k in i + 1 until decor.childCount) {
            val v = decor.getChildAt(k)
            if (v.id == android.R.id.statusBarBackground || v.id == android.R.id.navigationBarBackground) continue
            if (v.visibility == View.VISIBLE) return true
        }
        return false
    }

    /** True: the event is ours (the caller does not pass it on). [cancel]: sends the page a cancel. */
    fun handle(e: MotionEvent, cancel: (MotionEvent) -> Unit): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracker?.recycle(); tracker = VelocityTracker.obtain()
                tracker?.addMovement(e)
                x0 = e.rawX; y0 = e.rawY
                // Under a sheet or the tab list: not ours.
                if (covered()) { mode = Mode.NONE; return false }
                onBar = bar.contains(e)
                val bottom = stripBottom()
                val inStrip = !bar.shown && e.rawY <= bottom && e.rawY >= bottom - Ui.dp(a, 32)
                val w = a.window.decorView.width
                upAllowed = inStrip && e.rawX >= w / 3f && e.rawX <= w * 2f / 3f
                mode = if (inStrip || onBar) Mode.MAYBE else Mode.NONE
                if (bar.shown && !onBar) bar.hide()
                return false
            }
        }
        if (mode == Mode.NONE) return false
        tracker?.addMovement(e)
        val dx = e.rawX - x0
        val dy = e.rawY - y0
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.MAYBE) {
                    val ax = Math.abs(dx); val ay = Math.abs(dy)
                    mode = when {
                        ax > slop && ax > ay && slide != null -> Mode.SIDE
                        dy < -slop && ay > ax && upAllowed -> Mode.UP
                        dy > slop && ay > ax && onBar -> Mode.DOWN
                        ax > slop || ay > slop -> Mode.NONE
                        else -> Mode.MAYBE
                    }
                    if (mode == Mode.NONE) return false
                    if (mode == Mode.MAYBE) return false
                    cancel(e)
                    if (mode == Mode.SIDE) slide?.start()
                }
                when (mode) {
                    Mode.UP -> bar.drag(-dy)
                    Mode.DOWN -> bar.drag(bar.openHeight() - dy)
                    Mode.SIDE -> slide?.move(dx)
                    else -> {}
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val was = mode
                mode = Mode.NONE
                tracker?.computeCurrentVelocity(1000)
                val vx = tracker?.xVelocity ?: 0f
                val vy = tracker?.yVelocity ?: 0f
                tracker?.recycle(); tracker = null
                val still = Ui.dp(a, 50)
                when (was) {
                    Mode.UP, Mode.DOWN -> {
                        val open = when {
                            vy < -still -> true
                            vy > still -> false
                            else -> bar.pulled() >= Ui.dp(a, 24)
                        }
                        if (open) bar.show() else bar.hide()
                        return true
                    }
                    Mode.SIDE -> { slide?.end(dx, vx); return true }
                    else -> return false
                }
            }
        }
        return false
    }
}

/**
 * Swiping the page left or right (from the bottom): it follows the finger, its neighbour's picture
 * coming in beside it; let go past a third of the width (or flung): over to the neighbour, else back.
 * With no neighbour on that side it gives a little and comes back. [leftOf]/[rightOf]: the
 * neighbours' pictures (null: none); [toLeft]/[toRight]: going over (the picture stays over the
 * screen a moment, hiding the change).
 */
class PageSlide(
    private val a: Activity,
    private val content: View,
    private val bar: BottomBar,
    private val leftOf: () -> View?,
    private val rightOf: () -> View?,
    private val toLeft: () -> Unit,
    private val toRight: () -> Unit,
    private val before: () -> Unit = {},
) : BottomEdge.Slide {
    private var left: View? = null
    private var right: View? = null
    private var at = 0f
    private val decor get() = a.window.decorView as ViewGroup
    private fun w() = decor.width.toFloat().coerceAtLeast(1f)

    private fun put(v: View?): View? {
        v ?: return null
        v.elevation = Ui.dp(a, 4).toFloat()
        decor.addView(v, decor.indexOfChild(bar.view).coerceAtLeast(0), FrameLayout.LayoutParams(-1, -1))
        return v
    }

    override fun start() {
        before()
        clear()
        left = put(leftOf())
        right = put(rightOf())
        place(0f)
    }

    private fun place(d: Float) {
        at = d
        content.translationX = d
        left?.translationX = d - w()
        right?.translationX = d + w()
    }

    override fun move(dx: Float) {
        val free = (dx > 0 && left == null) || (dx < 0 && right == null)
        place(if (free) dx / 4 else dx)
    }

    override fun end(dx: Float, vx: Float) {
        val fling = Ui.dp(a, 600)
        val dir = when {
            dx > 0 && left != null && (dx > w() / 3 || vx > fling) -> 1
            dx < 0 && right != null && (-dx > w() / 3 || vx < -fling) -> -1
            else -> 0
        }
        android.animation.ValueAnimator.ofFloat(at, dir * w()).apply {
            duration = 200
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { place(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (dir == 0) { clear(); return }
                    val cover = if (dir > 0) left else right
                    if (dir > 0) toLeft() else toRight()
                    content.translationX = 0f
                    (if (dir > 0) right else left)?.let { decor.removeView(it) }
                    left = null; right = null
                    cover?.animate()?.alpha(0f)?.setStartDelay(260)?.setDuration(160)?.withEndAction { decor.removeView(cover) }?.start()
                }
            })
            start()
        }
    }

    /** Back to plain (leaving the screen mid-swipe, too). */
    fun clear() {
        content.translationX = 0f
        left?.let { decor.removeView(it) }
        right?.let { decor.removeView(it) }
        left = null; right = null
    }
}
