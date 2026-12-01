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
    enum class Kind { BACK, FORWARD, PLUS, MENU, TABS, STAR, STAR_ON, MORE, CLOSE, EYE }

    companion object {
        /** A button showing one icon, drawn [sizeDp] square in its middle (centred by geometry, not by a font). */
        fun button(c: android.content.Context, kind: Kind, color: Int, sizeDp: Int = 20): View = View(c).apply {
            foreground = Centered(Glyph(kind, color), Ui.dp(c, sizeDp))
        }
    }

    /** For [Kind.TABS]: the number in the square. */
    var count = 0
        set(v) { field = v; invalidateSelf() }

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }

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
            Kind.CLOSE -> { p.moveTo(X(6.5f), Y(6.5f)); p.lineTo(X(17.5f), Y(17.5f)); p.moveTo(X(17.5f), Y(6.5f)); p.lineTo(X(6.5f), Y(17.5f)) }
            Kind.MORE -> { for (x in listOf(5.5f, 12f, 18.5f)) c.drawCircle(X(x), Y(12f), 1.6f * k, solid); return }
            Kind.STAR, Kind.STAR_ON -> {
                // Five points round the middle of the 24 grid (its outer radius 9.5, inner 4).
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) 9.5f else 4f
                    val t = Math.toRadians(-90.0 + i * 36.0)
                    val x = X(12f + r * Math.cos(t).toFloat()); val y = Y(12.6f + r * Math.sin(t).toFloat())
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
                if (kind == Kind.STAR_ON) { c.drawPath(p, solid) }
            }
            Kind.EYE -> {
                p.moveTo(X(2.5f), Y(12f)); p.quadTo(X(12f), Y(3f), X(21.5f), Y(12f)); p.quadTo(X(12f), Y(21f), X(2.5f), Y(12f)); p.close()
                c.drawCircle(X(12f), Y(12f), 3f * k, line)
            }
            Kind.TABS -> {
                c.drawRoundRect(RectF(X(4f), Y(4f), X(20f), Y(20f)), 3 * k, 3 * k, line)
                val n = if (count > 99) "99+" else count.toString()
                text.textSize = when (n.length) { 1 -> 10f; 2 -> 8.5f; else -> 6.5f } * k
                c.drawText(n, X(12f), Y(12f) - (text.descent() + text.ascent()) / 2, text)
                return
            }
        }
        c.drawPath(p, line)
    }

    override fun setAlpha(alpha: Int) { line.alpha = alpha; text.alpha = alpha; solid.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(cf: ColorFilter?) { line.colorFilter = cf; text.colorFilter = cf; solid.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * The bottom toolbar: ← → ＋ [tabs] ≡ in a floating capsule (44dp, as the home page's search box:
 * the same fill, 12 from the sides, 8 above the gesture bar), on the home page and on tabs alike.
 * It comes up with a swipe up from the bottom and goes only with a swipe down on it (or just above
 * it); up or down, it is so on every screen. While it is up, the screen makes room for it.
 */
class BottomBar(private val a: Activity, onBack: () -> Unit, onForward: () -> Unit, onNew: () -> Unit, onTabs: () -> Unit, onMenu: () -> Unit) {
    private val back = Glyph(Glyph.Kind.BACK, Ui.FG)
    private val forward = Glyph(Glyph.Kind.FORWARD, Ui.FG)
    private val tabs = Glyph(Glyph.Kind.TABS, Ui.FG)
    private val backBtn: View
    private val forwardBtn: View
    private val h = Ui.dp(a, 44)
    private val gap = Ui.dp(a, 8)

    /** Room round the capsule for its shadow. */
    private val pad = Ui.dp(a, 8)

    /** The capsule itself. */
    private val pill: LinearLayout = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isBaselineAligned = false
        elevation = Ui.dp(a, 3).toFloat()
        clipToOutline = true
        isClickable = true
    }

    /**
     * What sits in the screen (and moves): the capsule with room for its shadow. It has no height of
     * its own over the screen (no elevation), so a sheet or the tab list opened after it covers it,
     * as everything opened later does; its shadow is the capsule's, inside it.
     */
    val view: FrameLayout = FrameLayout(a).apply {
        clipChildren = false
        clipToPadding = false
        setPadding(pad, pad, pad, pad)
        addView(pill, FrameLayout.LayoutParams(-1, h))
    }

    /** Its fill follows the home page's look (外观), so it is read again each time it comes up. */
    private fun paint() { pill.background = Ui.round(a, Look.field(a), 22) }

    init {
        fun button(d: Drawable, go: () -> Unit): View = View(a).apply {
            background = Ui.ripple(a)
            foreground = Centered(d, Ui.dp(a, 24))
            setOnClickListener { go() }
        }.also { v -> pill.addView(v, LinearLayout.LayoutParams(0, h, 1f)) }
        backBtn = button(back, onBack)
        forwardBtn = button(forward, onForward)
        button(Glyph(Glyph.Kind.PLUS, Ui.FG), onNew)
        button(tabs, onTabs)
        button(Glyph(Glyph.Kind.MENU, Ui.FG), onMenu)
        paint()
        val root = a.window.decorView as ViewGroup
        val side = Ui.dp(a, 12)
        root.addView(view, FrameLayout.LayoutParams(-1, h + 2 * pad, Gravity.BOTTOM).apply { leftMargin = side - pad; rightMargin = side - pad; bottomMargin = gap - pad })
        view.setOnApplyWindowInsetsListener { v, insets ->
            val nav = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
            (v.layoutParams as FrameLayout.LayoutParams).bottomMargin = nav + gap - pad
            v.requestLayout()
            if (!shown) v.translationY = full()
            val ime = insets.isVisible(android.view.WindowInsets.Type.ime())
            if (ime != imeUp) { imeUp = ime; tell() }
            insets
        }
        // Out of sight until laid out; then where it should be (it may have been brought up meanwhile, sync()).
        view.visibility = View.INVISIBLE
        view.translationY = full()
        view.post { if (!shown) view.translationY = full(); view.visibility = View.VISIBLE; view.requestApplyInsets() }
    }

    var shown = false
        private set

    /** From open to out of sight: its height and the room under it. */
    private fun full() = (h + 2 * pad + (view.layoutParams as? FrameLayout.LayoutParams)?.bottomMargin.let { it ?: 0 }).toFloat()

    fun set(canBack: Boolean, canForward: Boolean, count: Int) {
        backBtn.isEnabled = canBack; backBtn.alpha = if (canBack) 1f else 0.35f
        forwardBtn.isEnabled = canForward; forwardBtn.alpha = if (canForward) 1f else 0.35f
        tabs.count = count
    }

    /** Following the finger: [up] px up from hidden. */
    fun drag(up: Float) {
        if (!shown && view.translationY >= full()) paint()
        view.animate().cancel()
        view.translationY = (full() - up).coerceIn(0f, full())
    }

    fun openHeight() = full()

    /** How far it is up (px). */
    fun pulled() = full() - view.translationY

    /**
     * Told the room it takes over the bottom (above the gesture bar) while it is up, 0 while it is
     * down or the keyboard is up (the keyboard covers it then; the screen makes room for that only).
     */
    var onSpace: ((Int) -> Unit)? = null
    private var imeUp = false
    private var space = 0

    private fun tell() {
        val sp = if (shown && !imeUp) h + gap else 0
        if (sp != space) { space = sp; onSpace?.invoke(sp) }
    }

    fun show() {
        if (!shown && view.translationY >= full()) paint()
        shown = true; up = true
        view.animate().translationY(0f).setDuration(160).start()
        tell()
    }

    fun hide() {
        shown = false; up = false
        view.animate().translationY(full()).setDuration(160).start()
        tell()
    }

    /** Up or down as the app's toolbar is (one for every screen): on coming back to a screen. */
    fun sync() {
        if (up == shown) { tell(); return }
        view.animate().cancel()
        if (up) paint()
        shown = up
        view.translationY = if (up) 0f else full()
        tell()
    }

    companion object {
        /** The toolbar is up (on every screen, until swiped down). */
        var up = false
    }

    /** On the toolbar, or within the strip just above it (32dp, as high as the one it comes up from). */
    fun near(e: MotionEvent): Boolean {
        if (!shown) return false
        val r = android.graphics.Rect()
        if (!pill.getGlobalVisibleRect(r)) return false
        r.top -= Ui.dp(a, 32)
        return r.contains(e.rawX.toInt(), e.rawY.toInt())
    }

    fun contains(e: MotionEvent): Boolean {
        if (!shown) return false
        val r = android.graphics.Rect()
        return pill.getGlobalVisibleRect(r) && r.contains(e.rawX.toInt(), e.rawY.toInt())
    }

}

/** A drawable drawn [size] px square in the middle of the view. */
class Centered(private val d: Drawable, private val size: Int) : Drawable() {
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

/**
 * The bottom edge, watched before the page sees a touch (an Activity's dispatchTouchEvent):
 * - a swipe up from the middle third of the strip just above the gesture bar (32dp): the toolbar
 *   follows the finger; let go: the last movement decides (up: it stays, down: it goes); a finger
 *   that had stopped: up 24dp or more, it stays;
 * - a swipe left or right from anywhere along that strip, or along the toolbar: [onSlide] (switching
 *   tabs), the page following the finger;
 * - a swipe down on the toolbar: it goes (nothing else puts it away).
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
                onBar = bar.near(e)
                val bottom = stripBottom()
                val inStrip = !bar.shown && e.rawY <= bottom && e.rawY >= bottom - Ui.dp(a, 32)
                val w = a.window.decorView.width
                upAllowed = inStrip && e.rawX >= w / 3f && e.rawX <= w * 2f / 3f
                mode = if (inStrip || onBar) Mode.MAYBE else Mode.NONE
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
 * A tap outside the text box being typed in (not on another one): the keyboard goes and the box lets
 * go of its cursor (the screen itself takes the focus, so it does not jump to the first box).
 */
class TapAway(private val a: Activity) {
    private var box: View? = null
    private var x0 = 0f
    private var y0 = 0f

    fun watch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.rawX; y0 = e.rawY
                val f = a.currentFocus as? android.widget.EditText
                val r = android.graphics.Rect()
                box = if (f != null && f.getGlobalVisibleRect(r) && !r.contains(e.rawX.toInt(), e.rawY.toInt())) f else null
            }
            MotionEvent.ACTION_UP -> {
                val f = box ?: return
                box = null
                val slop = ViewConfiguration.get(a).scaledTouchSlop
                if (Math.hypot((e.rawX - x0).toDouble(), (e.rawY - y0).toDouble()) > slop) return
                // After the tap is handled: a tap on another box has moved the focus there.
                f.post {
                    if (a.currentFocus !== f) return@post
                    a.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(f.windowToken, 0)
                    f.clearFocus()
                }
            }
            MotionEvent.ACTION_CANCEL -> box = null
        }
    }

    companion object {
        /** The screen's own root takes the focus first, so no text box gets it (and the keyboard) unasked. */
        fun holdFocus(root: View) {
            root.isFocusable = true
            root.isFocusableInTouchMode = true
            root.requestFocus()
        }
    }
}

/**
 * Swiping the page left or right (from the bottom): the page floats up as a card (80%, rounded,
 * a shadow under it), its neighbour's picture a card beside it, a gap between; the cards follow the
 * finger. Let go past a third of the width (or flung): the neighbour comes to the middle and grows
 * back to the full screen; else the page goes back and grows back. With no neighbour on that side it
 * gives a little and comes back. [leftOf]/[rightOf]: the neighbours' pictures (null: none);
 * [toLeft]/[toRight]: going over (the picture stays over the screen a moment, hiding the change).
 *
 * The page itself is scaled as it is, live; the cards' rounding, the gap and the shadows are painted
 * over it (a frame with card-shaped holes): GeckoView's page would not be clipped round otherwise.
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
    private var frame: Frame? = null
    /** Where the middle card is (px from the middle), and how far floated up (0: full screen, 1: a card). */
    private var at = 0f
    private var lift = 0f
    private var anim: android.animation.ValueAnimator? = null
    private val decor get() = a.window.decorView as ViewGroup
    private fun w() = decor.width.toFloat().coerceAtLeast(1f)
    private fun h() = decor.height.toFloat().coerceAtLeast(1f)
    private val small = 0.8f
    private val gap = Ui.dp(a, 14).toFloat()
    private val radius = Ui.dp(a, 18).toFloat()

    private fun scale() = 1f - (1f - small) * lift
    /** From one card's middle to the next's. */
    private fun step() = w() * scale() + gap * lift

    private fun put(v: View?): View? {
        v ?: return null
        decor.addView(v, decor.indexOfChild(bar.view).coerceAtLeast(0), FrameLayout.LayoutParams(-1, -1))
        return v
    }

    override fun start() {
        before()
        clear()
        left = put(leftOf())
        right = put(rightOf())
        frame = Frame().also { decor.addView(it, decor.indexOfChild(bar.view).coerceAtLeast(0), FrameLayout.LayoutParams(-1, -1)) }
        at = 0f
        animate(lift, 1f, 150) { lift = it; place() }
    }

    private fun place() {
        val sc = scale()
        listOf(content to at, left to at - step(), right to at + step()).forEach { (v, x) ->
            v ?: return@forEach
            v.pivotX = w() / 2; v.pivotY = h() / 2
            v.scaleX = sc; v.scaleY = sc
            v.translationX = x
        }
        frame?.invalidate()
    }

    override fun move(dx: Float) {
        val free = (dx > 0 && left == null) || (dx < 0 && right == null)
        at = if (free) dx / 4 else dx
        place()
    }

    private fun animate(from: Float, to: Float, ms: Long, end: (() -> Unit)? = null, update: (Float) -> Unit) {
        anim?.cancel()
        anim = android.animation.ValueAnimator.ofFloat(from, to).apply {
            duration = ms
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { update(it.animatedValue as Float) }
            if (end != null) addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) { if (!cancelled) end() }
            })
            start()
        }
    }

    override fun end(dx: Float, vx: Float) {
        val fling = Ui.dp(a, 600)
        val dir = when {
            dx > 0 && left != null && (dx > w() / 3 || vx > fling) -> 1
            dx < 0 && right != null && (-dx > w() / 3 || vx < -fling) -> -1
            else -> 0
        }
        val target = dir * step()
        animate(at, target, 200, end = {
            // Then the card in the middle grows back to the full screen.
            animate(lift, 0f, 160, end = { finish(dir) }) { lift = it; at = dir * step(); place() }
        }) { at = it; place() }
    }

    private fun finish(dir: Int) {
        if (dir == 0) { clear(); return }
        val cover = if (dir > 0) left else right
        if (dir > 0) toLeft() else toRight()
        (if (dir > 0) right else left)?.let { decor.removeView(it) }
        frame?.let { decor.removeView(it) }
        frame = null; left = null; right = null
        reset(content)
        cover?.let { reset(it) }
        cover?.animate()?.alpha(0f)?.setStartDelay(260)?.setDuration(160)?.withEndAction { decor.removeView(cover) }?.start()
    }

    private fun reset(v: View) { v.scaleX = 1f; v.scaleY = 1f; v.translationX = 0f }

    /** Back to plain (leaving the screen mid-swipe, too). */
    fun clear() {
        anim?.cancel(); anim = null
        lift = 0f; at = 0f
        reset(content)
        listOfNotNull(left, right, frame).forEach { decor.removeView(it) }
        left = null; right = null; frame = null
    }

    /** Over the cards: the background everywhere but in their rounded shapes, and their shadows. */
    private inner class Frame : View(a) {
        private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC9D6E4.toInt() }
        private val path = Path()
        private val r = RectF()

        override fun onDraw(c: Canvas) {
            if (lift <= 0f) return
            val sc = scale()
            val cw = w() * sc; val ch = h() * sc
            val top = (h() - ch) / 2
            val rad = radius * lift
            path.reset()
            val xs = listOfNotNull(if (left != null) at - step() else null, at, if (right != null) at + step() else null)
            xs.forEach { x ->
                val l = (w() - cw) / 2 + x
                r.set(l, top, l + cw, top + ch)
                path.addRoundRect(r, rad, rad, Path.Direction.CW)
            }
            c.save()
            c.clipOutPath(path)
            // The shadows, under the cards' edges.
            shade.setShadowLayer(Ui.dp(a, 12).toFloat() * lift, 0f, Ui.dp(a, 4).toFloat() * lift, android.graphics.Color.argb((70 * lift).toInt(), 0, 0, 0))
            c.drawColor(android.graphics.Color.argb((255 * lift).toInt(), 0xC9, 0xD6, 0xE4))
            c.drawPath(path, shade)
            c.restore()
        }
    }
}
