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

/**
 * Icons: Google's Material Icons (Outlined), as vector drawables in res/drawable (ic_*.xml, Apache
 * License 2.0), tinted where they are used and drawn square in the middle of their button.
 */
object Ico {
    fun of(c: android.content.Context, res: Int, color: Int): Drawable =
        c.getDrawable(res)!!.mutate().apply { setTint(color) }

    /** A button showing one icon, [sizeDp] square in its middle (centred by geometry, not by a font). */
    fun view(c: android.content.Context, res: Int, color: Int, sizeDp: Int = 22): View = View(c).apply {
        foreground = Centered(of(c, res, color), Ui.dp(c, sizeDp))
    }
}

/**
 * The tab count: a rounded square with the number in it (Material has no such icon; drawn with its
 * outlined icons' line, 2 on a 24 grid, and their 3 corner).
 */
class Glyph(color: Int) : Drawable() {
    /** The number in the square. */
    var count = 0
        set(v) { field = v; invalidateSelf() }

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textAlign = Paint.Align.CENTER; isFakeBoldText = true }

    override fun draw(c: Canvas) {
        val b = bounds
        val k = minOf(b.width(), b.height()) / 24f
        val x0 = b.exactCenterX() - 12 * k
        val y0 = b.exactCenterY() - 12 * k
        line.strokeWidth = 2 * k
        c.drawRoundRect(RectF(x0 + 4 * k, y0 + 4 * k, x0 + 20 * k, y0 + 20 * k), 3 * k, 3 * k, line)
        val n = if (count > 99) "99+" else count.toString()
        text.textSize = when (n.length) { 1 -> 10f; 2 -> 8.5f; else -> 6.5f } * k
        c.drawText(n, x0 + 12 * k, y0 + 12 * k - (text.descent() + text.ascent()) / 2, text)
    }

    override fun setAlpha(alpha: Int) { line.alpha = alpha; text.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(cf: ColorFilter?) { line.colorFilter = cf; text.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * The bottom toolbar: ← → ＋ [tabs] ≡ in a floating capsule (44dp, as the home page's search box:
 * the same fill, 12 from the sides, 8 above the gesture bar), on the home page and on tabs alike;
 * left of it, a round button of its own: AI.
 * It comes up with a swipe up from the bottom and goes only with a swipe down on it (or just above
 * it); up or down, it is so on every screen. While it is up, the screen makes room for it.
 */
class BottomBar(private val a: Activity, onBack: () -> Unit, onForward: () -> Unit, onNew: () -> Unit, onTabs: () -> Unit, onMenu: () -> Unit, onAi: () -> Unit) {
    private val tabs = Glyph(Ui.FG)
    private val backBtn: View
    private val forwardBtn: View
    private val h = Ui.dp(a, 64)

    /** Between the toolbar and the gesture bar. */
    private val gap = Ui.dp(a, 16)

    // The gestures, in the toolbar's own measures (h: its height, gap: the room under it); from the
    // bottom edge (the gesture bar's top, or the keyboard's).
    /** Down: up to here it comes up from (swipe up), or the pages move (swipe sideways). */
    val stripHeight get() = h + gap
    /** Up: the toolbar, the room under it and as much again above it take a swipe down or sideways. */
    val openZone get() = gap + 2 * h
    /** How far a page scrolls one way before the toolbar goes, or comes back. */
    val scrollStep get() = h
    /** Let go past half of its way above the bottom edge: it opens (else it goes back down). */
    fun pastHalf(): Boolean = pulled() - (full() - (h + gap)) >= 0.5f * (h + gap)

    /** The toolbar's own buttons (put aside while reading). */
    private val tools = mutableListOf<View>()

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

    /** AI, in a circle as high as the capsule, 8 left of it. */
    private val ai: FrameLayout = FrameLayout(a).apply {
        elevation = Ui.dp(a, 3).toFloat()
        clipToOutline = true
        addView(View(a).apply {
            background = Ui.ripple(a)
            foreground = Centered(Ico.of(a, R.drawable.ic_ai, Ui.FG), Ui.dp(a, 24))
            contentDescription = "AI"
            setOnClickListener { onAi() }
        }, FrameLayout.LayoutParams(-1, -1))
    }

    /** The capsule's place beside [ai]. */
    private fun beside() = FrameLayout.LayoutParams(-1, h).apply { leftMargin = h + Ui.dp(a, 8) }

    /**
     * What sits in the screen (and moves): the capsule with room for its shadow. It has no height of
     * its own over the screen (no elevation), so a sheet or the tab list opened after it covers it,
     * as everything opened later does; its shadow is the capsule's, inside it.
     */
    val view: FrameLayout = FrameLayout(a).apply {
        clipChildren = false
        clipToPadding = false
        setPadding(pad, pad, pad, pad)
        addView(ai, FrameLayout.LayoutParams(h, h))
        addView(pill, beside())
    }

    /**
     * 手势条: where the toolbar is swiped up from, a short grey line (64 × 4) in the middle, 8 above the
     * gesture bar. Shown for a moment ([flash]), never with the toolbar or the keyboard up. It takes no touches.
     */
    private val grip = View(a).apply {
        background = Ui.round(a, 0x80808892.toInt(), 2)
        alpha = 0f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Its fill follows the home page's look (外观), so it is read again each time it comes up. */
    private fun paint() { pill.background = Ui.round(a, Look.field(a), 32); ai.background = Ui.round(a, Look.field(a), 32) }

    init {
        fun button(d: Drawable, go: () -> Unit): View = View(a).apply {
            background = Ui.ripple(a)
            foreground = Centered(d, Ui.dp(a, 24))
            setOnClickListener { go() }
        }.also { v -> tools += v; pill.addView(v, LinearLayout.LayoutParams(0, h, 1f)) }
        backBtn = button(Ico.of(a, R.drawable.ic_back, Ui.FG), onBack)
        forwardBtn = button(Ico.of(a, R.drawable.ic_forward, Ui.FG), onForward)
        button(Ico.of(a, R.drawable.ic_add, Ui.FG), onNew)
        button(tabs, onTabs)
        button(Ico.of(a, R.drawable.ic_menu, Ui.FG), onMenu)
        paint()
        val root = a.window.decorView as ViewGroup
        val side = Ui.dp(a, 16)
        // Under the toolbar, the cards and whatever opens later: they cover it.
        root.addView(grip, FrameLayout.LayoutParams(Ui.dp(a, 64), Ui.dp(a, 4), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = Ui.dp(a, 8) })
        root.addView(view, FrameLayout.LayoutParams(-1, h + 2 * pad, Gravity.BOTTOM).apply { leftMargin = side - pad; rightMargin = side - pad; bottomMargin = gap - pad })
        view.setOnApplyWindowInsetsListener { v, insets ->
            val nav = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
            (v.layoutParams as FrameLayout.LayoutParams).bottomMargin = nav + gap - pad
            v.requestLayout()
            (grip.layoutParams as FrameLayout.LayoutParams).bottomMargin = nav + Ui.dp(a, 8)
            grip.requestLayout()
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

    // ---- 阅读: while a page reads itself, the capsule is its control ----
    // A control (56 high, as the home page's +), small or open; the progress runs round its outline,
    // from the top's middle, clockwise.
    // Small (80 wide), the playing face: reading, the percentage (a tap opens it, and reading waits);
    // stopped, ▶ (a tap reads on).
    // Open (the toolbar's width), the settings face: percentage · speed slider · speed · ✕ (a tap
    // elsewhere closes it, and reading goes on; nothing else there does anything).
    private val ring = Ring(a)
    private val readBtn = View(a).apply { background = Ui.ripple(a); foreground = ring }
    private val readSlider = android.widget.SeekBar(a).apply {
        max = Reader.SPEEDS.size - 1
        progressTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT)
        thumbTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT)
        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Ui.LINE)
    }
    private val readPct = Ui.text(a, "", 13f, Ui.FG, bold = true).apply { gravity = Gravity.CENTER_VERTICAL }
    private val readSpeed = Ui.text(a, "", 14f, Ui.ACCENT, bold = true).apply { gravity = Gravity.CENTER }
    private val readClose = View(a).apply { background = Ui.ripple(a); foreground = Centered(Ico.of(a, R.drawable.ic_close, Ui.FG), Ui.dp(a, 24)) }
    private val reads = listOf(readBtn, readPct, readSlider, readSpeed, readClose)
    /** The reading capsule's height: a control's (the home page's + is 56). */
    private val ch = Ui.dp(a, 56)
    private val rim = Rim(a)
    private var readState = "none"
    private var onOpen: () -> Unit = {}

    /** Reading (the capsule is the reader's). */
    var reading = false
        private set

    /** Open (the whole reading bar), not the small capsule. */
    var readOpen = false
        private set

    fun readStart(onPlay: () -> Unit, onOpen: () -> Unit, onSpeed: (Float) -> Unit, onClose: () -> Unit) {
        readBtn.setOnClickListener { onPlay() }
        this.onOpen = onOpen
        readSlider.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar, p: Int, user: Boolean) { if (user) onSpeed(Reader.SPEEDS[p]) }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar) {}
        })
        readClose.setOnClickListener { onClose() }
        if (!reading) {
            reading = true
            tools.forEach { it.visibility = View.GONE }
            ai.visibility = View.GONE
            reads.forEach { if (it.parent == null) pill.addView(it) }
            val kept = a.getSharedPreferences("reader", android.content.Context.MODE_PRIVATE)
            end = kept.getBoolean("end", false)
            liftShare = kept.getFloat("lift", 0f)
            val drag = View.OnTouchListener { v, e -> dragTouch(v, e) }
            readBtn.setOnTouchListener(drag); pill.setOnTouchListener(drag)
            val press = View.OnLongClickListener { v -> if (readOpen) false else { dragStart(v); true } }
            readBtn.setOnLongClickListener(press); pill.setOnLongClickListener(press)
        }
        readLayout(false)
        // Where it was left (before it comes up: the rise must end there, not be moved after).
        lift = liftShare * maxLift()
        show()
    }

    // ---- moving the small capsule: a long press, then it follows the finger; let go: it goes to
    // the nearer side (left or right), at the height it was let go (both kept, as the speed is). ----
    private var end = false
    private var lift = 0f
    private var liftShare = 0f
    private var dragging = false
    private var grabX = 0f
    private var grabY = 0f
    private var startLift = 0f

    private fun openY() = -lift

    /** How far up it may go: to just under the status bar. */
    private fun maxLift(): Float {
        val root = a.window.decorView
        val top = root.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: 0
        val bottomMargin = (view.layoutParams as? FrameLayout.LayoutParams)?.bottomMargin ?: 0
        return (root.height - top - (h + 2 * pad) - bottomMargin - gap).coerceAtLeast(0).toFloat()
    }

    private var downX = 0f
    private var downY = 0f

    private fun dragStart(v: View) {
        dragging = true
        v.isPressed = false; pill.isPressed = false
        grabX = downX; grabY = downY
        startLift = lift
        pill.animate().scaleX(1.06f).scaleY(1.06f).setDuration(120).start()
        pill.elevation = Ui.dp(a, 8).toFloat()
        v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
    }

    private fun dragTouch(v: View, e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { downX = e.rawX; downY = e.rawY }
        if (!dragging) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                pill.translationX = e.rawX - grabX
                lift = (startLift - (e.rawY - grabY)).coerceIn(0f, maxLift())
                view.translationY = openY()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                v.isPressed = false
                val w = a.window.decorView.width
                val nowEnd = e.rawX > w / 2f
                // From where the finger left it to its side: the jump made up by the translation.
                val before = pill.left + pill.translationX
                end = nowEnd
                readLayout(false)
                pill.post {
                    pill.translationX = before - pill.left
                    pill.animate().translationX(0f).scaleX(1f).scaleY(1f).setDuration(180).start()
                }
                pill.elevation = Ui.dp(a, 3).toFloat()
                val m = maxLift()
                liftShare = if (m > 0f) lift / m else 0f
                a.getSharedPreferences("reader", android.content.Context.MODE_PRIVATE).edit()
                    .putBoolean("end", end).putFloat("lift", liftShare).apply()
            }
        }
        return true
    }

    fun readEnd() {
        if (!reading) return
        reading = false; readOpen = false; readState = "none"
        reads.forEach { pill.removeView(it) }
        pill.foreground = null
        tools.forEach { it.visibility = View.VISIBLE }
        ai.visibility = View.VISIBLE
        pill.setOnClickListener(null)
        pill.setOnLongClickListener(null); pill.setOnTouchListener(null)
        pill.isLongClickable = false
        dragging = false
        pill.translationX = 0f; pill.scaleX = 1f; pill.scaleY = 1f
        lift = 0f
        if (shown) view.animate().translationY(0f).setDuration(160).start()
        tell()
        pill.setPadding(0, 0, 0, 0)
        pill.layoutParams = beside()
        paint()
    }

    /** [state]: running, paused, done, none; [pct] -1: not known; [speed]: one of Reader.SPEEDS. */
    fun readShow(state: String, pct: Int, speed: Float) {
        ring.icon = Ico.of(a, when (state) { "running" -> R.drawable.ic_pause; "done" -> R.drawable.ic_check; else -> R.drawable.ic_play }, Ui.FG)
        ring.pct = pct
        rim.pct = pct
        readPct.text = if (pct < 0) "—" else "$pct%"
        readSpeed.text = label(speed)
        Reader.SPEEDS.indexOf(speed).takeIf { it >= 0 }?.let { if (readSlider.progress != it) readSlider.progress = it }
        if (readState != state) { readState = state; if (!readOpen) readLayout(false) }
    }

    private fun label(v: Float) = (if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString().trimEnd('0')) + "×"

    fun readLayout(open: Boolean) {
        if (!reading) return
        readOpen = open
        ring.ringed = false
        val running = readState == "running"
        val small = Ui.dp(a, 80)
        if (open) {
            readPct.layoutParams = LinearLayout.LayoutParams(Ui.dp(a, 48), ch).apply { leftMargin = Ui.dp(a, 8) }
            readPct.textSize = 14f
        } else {
            readBtn.layoutParams = LinearLayout.LayoutParams(small, ch)
            readPct.layoutParams = LinearLayout.LayoutParams(small, ch)
            readPct.textSize = 15f
        }
        readPct.gravity = Gravity.CENTER
        readSlider.layoutParams = LinearLayout.LayoutParams(0, Ui.dp(a, 48), 1f).apply { leftMargin = Ui.dp(a, 4); rightMargin = Ui.dp(a, 4) }
        readSpeed.layoutParams = LinearLayout.LayoutParams(Ui.dp(a, 44), ch)
        readClose.layoutParams = LinearLayout.LayoutParams(Ui.dp(a, 48), Ui.dp(a, 48)).apply { rightMargin = Ui.dp(a, 4) }
        readBtn.visibility = if (!open && !running) View.VISIBLE else View.GONE
        readPct.visibility = if (open || running) View.VISIBLE else View.GONE
        readSlider.visibility = if (open) View.VISIBLE else View.GONE
        readSpeed.visibility = if (open) View.VISIBLE else View.GONE
        readClose.visibility = if (open) View.VISIBLE else View.GONE
        pill.background = Ui.round(a, Look.field(a), 28)
        pill.foreground = rim
        pill.layoutParams = FrameLayout.LayoutParams(if (open) -1 else small, ch, (if (end) Gravity.END else Gravity.START) or Gravity.BOTTOM)
        pill.setOnClickListener(if (open) null else View.OnClickListener { onOpen() })
    }

    /** The small capsule's outline: a light track, and over it the progress in the accent colour. */
    private class Rim(c: android.content.Context) : Drawable() {
        var pct = -1
            set(v) { field = v; invalidateSelf() }
        private val k = c.resources.displayMetrics.density
        private val w = 2.5f * k
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = w; color = Ui.LINE }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = w; color = Ui.ACCENT; strokeCap = Paint.Cap.ROUND }
        private val path = Path()
        private val part = Path()
        private val measure = android.graphics.PathMeasure()
        override fun onBoundsChange(b: android.graphics.Rect) {
            // From the top's middle, clockwise, round the stadium (inset by half the stroke).
            val l = b.left + w / 2; val t = b.top + w / 2; val r = b.right - w / 2; val bt = b.bottom - w / 2
            val rad = (bt - t) / 2; val cx = (l + r) / 2
            path.reset()
            path.moveTo(cx, t)
            path.lineTo(r - rad, t)
            path.arcTo(RectF(r - 2 * rad, t, r, bt), -90f, 180f)
            path.lineTo(l + rad, bt)
            path.arcTo(RectF(l, t, l + 2 * rad, bt), 90f, 180f)
            path.close()
            measure.setPath(path, true)
        }
        override fun draw(cv: Canvas) {
            cv.drawPath(path, track)
            if (pct > 0) {
                part.reset()
                measure.getSegment(0f, measure.length * pct.coerceAtMost(100) / 100f, part, true)
                cv.drawPath(part, arc)
            }
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** The ring round ▶/‖ (small capsule): progress, in the accent colour, over a light track. */
    private class Ring(c: android.content.Context) : Drawable() {
        var icon: Drawable? = null
            set(v) { field = v; invalidateSelf() }
        var pct = -1
            set(v) { field = v; invalidateSelf() }
        var ringed = true
            set(v) { field = v; invalidateSelf() }
        private val k = c.resources.displayMetrics.density
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * k; color = Ui.LINE }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * k; color = Ui.ACCENT; strokeCap = Paint.Cap.ROUND }
        override fun draw(cv: Canvas) {
            val b = bounds
            val cx = b.exactCenterX(); val cy = b.exactCenterY()
            if (ringed) {
                val r = 15 * k
                val o = RectF(cx - r, cy - r, cx + r, cy + r)
                cv.drawOval(o, track)
                if (pct > 0) cv.drawArc(o, -90f, 360f * pct / 100f, false, arc)
            }
            val s = ((if (ringed) 18 else 24) * k).toInt()
            icon?.setBounds((cx - s / 2).toInt(), (cy - s / 2).toInt(), (cx + s / 2).toInt(), (cy + s / 2).toInt())
            icon?.draw(cv)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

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
        view.translationY = (full() - up).coerceIn(openY(), full())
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
        // Reading: the capsule floats over the page (no room made for it).
        val sp = if (shown && !imeUp && !reading) h + gap else 0
        if (sp != space) { space = sp; onSpace?.invoke(sp) }
        if (shown || imeUp) { grip.animate().cancel(); grip.alpha = 0f }
    }

    /**
     * 手势条 for a moment: in 0.2 s, there 2.5 s, out 0.6 s. On a tab's first showing, on coming to the
     * home page, and once the toolbar goes down; gone at once when the toolbar or the keyboard comes up.
     */
    fun flash() {
        grip.post {
            if (shown || imeUp) return@post
            grip.animate().cancel()
            grip.animate().alpha(1f).setStartDelay(0).setDuration(200).withEndAction {
                grip.animate().alpha(0f).setStartDelay(2500).setDuration(600).start()
            }.start()
        }
    }

    fun show() {
        if (!shown && view.translationY >= full()) paint()
        shown = true; up = true
        view.animate().translationY(openY()).setDuration(160).start()
        tell()
    }

    fun hide() {
        shown = false; up = false
        view.animate().translationY(full()).setDuration(160).start()
        tell()
        flash()
    }

    /** Up or down as the app's toolbar is (one for every screen): on coming back to a screen. */
    fun sync() {
        if (up == shown) { tell(); return }
        view.animate().cancel()
        if (up) paint()
        shown = up
        view.translationY = if (up) openY() else full()
        tell()
    }

    companion object {
        /** The toolbar is up (on every screen, until swiped down). */
        var up = false
    }

    /** Up: within its width, from the bottom edge to [openZone] above it. */
    fun near(e: MotionEvent, bottom: Int): Boolean {
        if (!shown) return false
        val r = android.graphics.Rect()
        if (!pill.getGlobalVisibleRect(r)) return false
        val left = android.graphics.Rect().let { if (ai.getGlobalVisibleRect(it)) it.left else r.left }
        return e.rawX >= left && e.rawX <= r.right && e.rawY <= bottom && e.rawY >= bottom - openZone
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
        /** Open (the cards are up and take every touch): the bottom edge is not watched. */
        fun busy(): Boolean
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
                if (slide?.busy() == true) { mode = Mode.NONE; return false }
                // Under a sheet or the tab list: not ours.
                if (covered()) { mode = Mode.NONE; return false }
                // Reading: the capsule's touches are its own (tap, long press to move it).
                if (bar.reading && bar.contains(e)) { mode = Mode.NONE; return false }
                val bottom = stripBottom()
                onBar = !bar.reading && bar.near(e, bottom)
                val inStrip = !bar.shown && e.rawY <= bottom && e.rawY >= bottom - bar.stripHeight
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
                            else -> bar.pastHalf()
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
 * The pages as cards, as Android's recent apps: a swipe left or right along the bottom floats the
 * page up as a card (60%, rounded, a shadow, 16dp between cards; the home page is the first card,
 * then the tabs in their order), the cards following the finger.
 * - Flung: straight over to the next or previous page (no stop at the cards).
 * - Let go slower: the cards stay up. Then: left or right moves through them (they settle with one
 *   in the middle); a tap on one opens it; one swiped up closes that tab (not the home page); a tap
 *   beside them, or back, goes back to the page the swipe began on.
 *
 * The page on screen is scaled as it is, live, while the finger first moves; once the cards stay
 * up it is shown by its last picture. The rounding, the gaps and the shadows are painted over the
 * cards (a frame with card-shaped holes): GeckoView's page would not be clipped round otherwise.
 */
class PageSlide(
    private val a: Activity,
    private val content: View,
    private val bar: BottomBar,
    /** The pages: null is the home page (left of every tab), then each tab. */
    private val pages: () -> List<org.mozilla.geckoview.GeckoSession?>,
    /** Which of [pages] is on screen. */
    private val here: () -> Int,
    /** Go to that page (one of [pages]). */
    private val go: (org.mozilla.geckoview.GeckoSession?) -> Unit,
    /** Before the page floats up (its picture is taken). */
    private val before: () -> Unit = {},
    /** After the cards are gone (whatever was held back while they were up is done now). */
    private val after: () -> Unit = {},
    /** A card before the home page (首屏表盘), when there is one. */
    private val lead: Lead? = null,
) : BottomEdge.Slide {
    /**
     * The card left of the home page: [on] while it is wanted; [here] while it is what is on screen;
     * [picture] how it looks; [open] shows it.
     */
    class Lead(
        val name: String,
        val on: () -> Boolean,
        val here: () -> Boolean,
        val picture: () -> android.graphics.Bitmap?,
        val open: () -> Unit,
    )

    private inner class Card(val session: org.mozilla.geckoview.GeckoSession?, var view: View?, val lead: Boolean = false) {
        var label: View? = null
        /** Up (negative) while being swiped away; extra left/right while the others close a gap. */
        var dy = 0f
        var shift = 0f
    }

    private var cards = mutableListOf<Card>()
    /** The card the swipe began on (-1: closed meanwhile). */
    private var origin = 0
    /** Which card is in the middle (fractional while moving). */
    private var pos = 0f
    /** 0: full screen, 1: cards. */
    private var lift = 0f
    /** The page itself is the origin card (while the finger first moves); else its picture is. */
    private var live = true
    private var open = false
    private var frame: Frame? = null
    private var touch: View? = null
    private var anim: android.animation.ValueAnimator? = null
    private val decor get() = a.window.decorView as ViewGroup
    private fun w() = decor.width.toFloat().coerceAtLeast(1f)
    private fun h() = decor.height.toFloat().coerceAtLeast(1f)
    private val small = 0.6f
    private val gap = Ui.dp(a, 16).toFloat()
    private val radius = Ui.dp(a, 18).toFloat()

    override fun busy() = open

    private fun scale() = 1f - (1f - small) * lift
    /** From one card's middle to the next's. */
    private fun step() = w() * scale() + gap * lift
    private fun xOf(k: Int) = (k - pos) * step() + cards[k].shift

    /** Under everything that is the app's own (the toolbar, sheets): just below the toolbar. */
    private fun add(v: View) = decor.addView(v, decor.indexOfChild(bar.view).coerceAtLeast(0), FrameLayout.LayoutParams(-1, -1))

    private fun picture(s: org.mozilla.geckoview.GeckoSession?): View = if (s == null) Thumbs.home(a) else Thumbs.view(a, s)

    override fun start() {
        clear()
        before()
        val list = pages()
        // The lead card (首屏表盘) first, when wanted; on it, it is shown by its picture.
        val withLead = lead?.on?.invoke() == true
        val atLead = withLead && lead?.here?.invoke() == true
        val base = here().coerceIn(0, list.size - 1)
        origin = if (atLead) 0 else base + (if (withLead) 1 else 0)
        pos = origin.toFloat()
        live = !atLead
        cards = mutableListOf()
        if (withLead) cards.add(Card(null, leadPicture().also { add(it) }, lead = true))
        list.forEach { s ->
            val k = cards.size
            cards.add(Card(s, if (k == origin && live) null else picture(s).also { add(it) }))
        }
        if (atLead) content.visibility = View.INVISIBLE
        frame = Frame().also { add(it) }
        cards.forEach { c -> c.label = label(c.session, c.lead).also { add(it) } }
        open = false
        animate(lift, 1f, 150) { lift = it; place() }
    }

    private fun leadPicture(): View = android.widget.ImageView(a).apply {
        scaleType = android.widget.ImageView.ScaleType.FIT_XY
        setBackgroundColor(android.graphics.Color.BLACK)
        lead?.picture?.invoke()?.let { setImageBitmap(it) }
    }

    private fun label(s: org.mozilla.geckoview.GeckoSession?, isLead: Boolean = false): View = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val u = s?.let { Tabs.urls[it] }.orEmpty()
        val sc = s?.let { Thumbs.script(it) }
        val icon = if (sc != null) Thumbs.icon(a, sc, 18) else if (u.startsWith("http")) Icons.peek(a, u)?.let { b -> android.widget.ImageView(a).apply { setImageBitmap(b) } } else null
        if (icon != null) addView(icon, LinearLayout.LayoutParams(Ui.dp(a, 18), Ui.dp(a, 18)).apply { rightMargin = Ui.dp(a, 8) })
        val name = when {
            isLead -> lead?.name.orEmpty()
            s == null -> "首页"
            Tabs.isHome(s) -> "新标签页"
            sc != null -> sc.meta.name
            else -> Tabs.titles[s]?.takeIf { it.isNotBlank() } ?: (if (u.startsWith("http")) Icons.host(u) else u.ifBlank { "新标签页" })
        }
        // M3's title small: 14sp, medium.
        addView(Ui.text(a, name, 14f, Ui.FG, bold = true).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            if (sc != null && Look.hidesApp(a, sc.id)) Look.blur(this)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        alpha = 0f
    }

    private fun place() {
        val sc = scale()
        val cw = w() * sc; val ch = h() * sc
        val top = (h() - ch) / 2
        cards.forEachIndexed { k, c ->
            val x = xOf(k)
            val near = Math.abs(x) < w() * 1.2f
            val v = if (k == origin && live) content else c.view
            v?.let {
                it.pivotX = w() / 2; it.pivotY = h() / 2
                it.scaleX = sc; it.scaleY = sc
                it.translationX = x
                it.translationY = c.dy
                if (it !== content) it.visibility = if (near) View.VISIBLE else View.INVISIBLE
            }
            c.label?.let { l ->
                val lp = l.layoutParams as FrameLayout.LayoutParams
                if (lp.width != cw.toInt() || lp.height != Ui.dp(a, 24)) { lp.width = cw.toInt(); lp.height = Ui.dp(a, 24); l.layoutParams = lp }
                l.translationX = (w() - cw) / 2 + x
                l.translationY = top - Ui.dp(a, 32) + c.dy
                l.alpha = lift * lift
                l.visibility = if (near) View.VISIBLE else View.INVISIBLE
            }
        }
        frame?.invalidate()
    }

    override fun move(dx: Float) {
        val n = cards.size
        val free = (dx > 0 && origin == 0) || (dx < 0 && origin == n - 1)
        pos = origin - (if (free) dx / 4 else dx) / step()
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
        val fling = Ui.dp(a, 1000)
        val target = when {
            vx > fling && dx > 0 && origin > 0 -> origin - 1
            vx < -fling && dx < 0 && origin < cards.size - 1 -> origin + 1
            else -> -1
        }
        if (target >= 0) { openCard(target); return }
        // Slower: the cards stay up.
        settle()
    }

    /** The cards stay up: the page gives way to its picture, and the cards take the touches. */
    private fun settle() {
        open = true
        bar.view.visibility = View.INVISIBLE
        if (live && origin in cards.indices) {
            val c = cards[origin]
            c.view = picture(c.session).also { decor.addView(it, decor.indexOfChild(frame).coerceAtLeast(0), FrameLayout.LayoutParams(-1, -1)) }
            live = false
            reset(content)
            content.visibility = View.INVISIBLE
        }
        touch = Touch().also { decor.addView(it, decor.indexOfChild(bar.view).coerceAtLeast(0), FrameLayout.LayoutParams(-1, -1)) }
        val to = Math.round(pos).coerceIn(0, cards.size - 1).toFloat()
        animate(pos, to, 220) { pos = it; place() }
        if (lift < 1f) { val from = lift; animate(from, 1f, 150) { lift = it; place() } }
    }

    /** Opens card [k]: to the middle, grows to the full screen, then that page is shown. */
    private fun openCard(k: Int) {
        val target = cards.getOrNull(k) ?: return
        val from = pos
        animate(from, k.toFloat(), 180, end = {
            animate(lift, 0f, 170, end = { finish(target) }) { lift = it; place() }
        }) { pos = it; place() }
    }

    private fun finish(target: Card) {
        val cover = if (live && cards.indexOf(target) == origin) null else target.view
        open = false
        // Off the screen: everything but the opened card's picture (it covers the change a moment).
        cards.forEach { c ->
            if (c !== target) c.view?.let { decor.removeView(it) }
            c.label?.let { decor.removeView(it) }
        }
        listOfNotNull(frame, touch).forEach { decor.removeView(it) }
        frame = null; touch = null
        reset(content)
        content.visibility = View.VISIBLE
        bar.view.visibility = View.VISIBLE
        val same = live && cards.indexOf(target) == origin
        cards.clear()
        if (!same) { if (target.lead) lead?.open?.invoke() else go(target.session) }
        after()
        cover?.let { v ->
            reset(v)
            v.animate().alpha(0f).setStartDelay(260).setDuration(160).withEndAction { decor.removeView(v) }.start()
        }
    }

    private fun reset(v: View) { v.scaleX = 1f; v.scaleY = 1f; v.translationX = 0f; v.translationY = 0f }

    /** Back (or a tap beside the cards): to the page the swipe began on. */
    fun back(): Boolean {
        if (!open) return false
        openCard(if (origin >= 0) origin else Math.round(pos).coerceIn(0, cards.size - 1))
        return true
    }

    /** Swiped up: the tab goes (the home page cannot); the cards after it close the gap. */
    private fun closeCard(k: Int) {
        val c = cards.getOrNull(k) ?: return
        val s = c.session ?: return
        animate(c.dy, -h(), 160, end = {
            c.view?.let { decor.removeView(it) }
            c.label?.let { decor.removeView(it) }
            cards.removeAt(k)
            if (origin == k) origin = -1 else if (origin > k) origin--
            // The ones after it were one card further right: they slide in.
            for (j in k until cards.size) cards[j].shift = step()
            if (k >= cards.size && pos > 0) pos -= 1f.coerceAtMost(pos)
            Tabs.close(s)
            // The last tab gone: only the home page is left, so it opens (as if tapped).
            if (cards.count { !it.lead } == 1) openCard(cards.indexOfFirst { !it.lead })
            else animate(step(), 0f, 200) { v -> for (j in k until cards.size) cards[j].shift = v; place() }
        }) { c.dy = it; place() }
    }

    /** Leaving the screen with the cards up: back to plain. */
    fun clear() {
        anim?.cancel(); anim = null
        cards.forEach { c -> c.view?.let { decor.removeView(it) }; c.label?.let { decor.removeView(it) } }
        cards.clear()
        listOfNotNull(frame, touch).forEach { decor.removeView(it) }
        frame = null; touch = null
        lift = 0f; live = true
        reset(content)
        content.visibility = View.VISIBLE
        if (open) { open = false; bar.view.visibility = View.VISIBLE; after() }
    }

    /** The cards' touches while they stay up. */
    private inner class Touch : View(a) {
        private var x0 = 0f
        private var y0 = 0f
        private var pos0 = 0f
        private var mode = 0   // 0: undecided, 1: left/right, 2: up (closing [card])
        private var card = -1
        private var tracker: VelocityTracker? = null
        private val slop = ViewConfiguration.get(a).scaledTouchSlop

        init { isClickable = true }

        /** The card under (x, y), or -1. */
        private fun hit(x: Float, y: Float): Int {
            val sc = scale(); val cw = w() * sc; val ch = h() * sc
            val top = (h() - ch) / 2
            if (y < top - Ui.dp(a, 32) || y > top + ch) return -1
            cards.indices.forEach { k ->
                val l = (w() - cw) / 2 + xOf(k)
                if (x >= l && x <= l + cw) return k
            }
            return -1
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            tracker?.addMovement(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    anim?.cancel()
                    tracker?.recycle(); tracker = VelocityTracker.obtain().also { it.addMovement(e) }
                    x0 = e.x; y0 = e.y; pos0 = pos; mode = 0
                    card = hit(e.x, e.y)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - x0; val dy = e.y - y0
                    if (mode == 0) {
                        if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) mode = 1
                        else if (dy < -slop && Math.abs(dy) > Math.abs(dx) && card >= 0 && cards[card].session != null) mode = 2
                    }
                    when (mode) {
                        1 -> {
                            val raw = pos0 - dx / step()
                            val max = (cards.size - 1).toFloat()
                            // Past either end it gives a little.
                            pos = when { raw < 0f -> raw / 4; raw > max -> max + (raw - max) / 4; else -> raw }
                            place()
                        }
                        2 -> { cards[card].dy = Math.min(0f, dy); place() }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    tracker?.computeCurrentVelocity(1000)
                    val vx = tracker?.xVelocity ?: 0f
                    val vy = tracker?.yVelocity ?: 0f
                    tracker?.recycle(); tracker = null
                    val up = e.actionMasked == MotionEvent.ACTION_UP
                    when (mode) {
                        1 -> {
                            // Thrown: it runs on a little before it settles. Dragged a fifth of the
                            // screen's width or more: at least on to the next card that way.
                            var to = Math.round(pos - vx * 0.25f / step())
                            val from = Math.round(pos0)
                            val dx = e.x - x0
                            if (to == from && Math.abs(dx) >= w() / 5) to = from - Math.signum(dx).toInt()
                            animate(pos, to.coerceIn(0, cards.size - 1).toFloat(), 260) { pos = it; place() }
                        }
                        2 -> {
                            val c = cards[card]
                            if (up && (c.dy < -h() * small * 0.25f || vy < -Ui.dp(a, 1000))) closeCard(card)
                            else animate(c.dy, 0f, 160) { c.dy = it; place() }
                        }
                        else -> if (up) { if (card >= 0) openCard(card) else back() }
                    }
                    mode = 0
                }
            }
            return true
        }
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
            cards.indices.forEach { k ->
                val x = xOf(k)
                if (Math.abs(x) > w() * 1.2f) return@forEach
                val l = (w() - cw) / 2 + x
                val t = top + cards[k].dy
                r.set(l, t, l + cw, t + ch)
                path.addRoundRect(r, rad, rad, Path.Direction.CW)
            }
            c.save()
            c.clipOutPath(path)
            shade.setShadowLayer(Ui.dp(a, 12).toFloat() * lift, 0f, Ui.dp(a, 4).toFloat() * lift, android.graphics.Color.argb((70 * lift).toInt(), 0, 0, 0))
            c.drawColor(android.graphics.Color.argb((255 * lift).toInt(), 0xC9, 0xD6, 0xE4))
            c.drawPath(path, shade)
            c.restore()
        }
    }
}
