package app.iris

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.KeyEvent
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Iris's own bottom sheet, for every question and menu (no system dialogs): a title, rows or
 * fields, and the buttons at the bottom right. Tapping outside closes it without doing anything.
 */
class Sheet(val a: Activity, title: String?) {
    // Drawn in the screen itself (not a system dialog window): the dim covers the whole screen and
    // the sheet runs to the bottom edge, under the navigation bar, its content kept above it.
    private val layer = object : FrameLayout(a) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && !imeShown) {
                if (event.action == KeyEvent.ACTION_UP) close()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }
    private val dim = android.graphics.drawable.ColorDrawable(Color.argb(82, 0, 0, 0))
    private var imeShown = false

    // The sheet, as Material 3's: it opens at half the screen at most; what does not fit makes it
    // pull up nearly to the top, and scrolls inside. Dragged down, it goes back to half, then away
    // (let go past a third of its height, or flung down).
    private val panel: LinearLayout = object : LinearLayout(a) {
        private var lastY = 0f
        private var from = 0   // its height when the drag began
        private var dragging = false
        private val slop = android.view.ViewConfiguration.get(a).scaledTouchSlop
        private var tracker: android.view.VelocityTracker? = null

        override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { lastY = e.rawY; dragging = false }
                android.view.MotionEvent.ACTION_MOVE -> if (!dragging) {
                    val d = e.rawY - lastY
                    if (d > slop && !scrolledInside(e) || d < -slop && canGrow() && !(web != null && over(web!!, e))) {
                        dragging = true
                        lastY = e.rawY
                        return true
                    }
                }
            }
            return false
        }

        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            if (tracker == null) tracker = android.view.VelocityTracker.obtain()
            // By where the finger is on the screen: the sheet moves under it.
            val seen = android.view.MotionEvent.obtain(e).apply { setLocation(e.rawX, e.rawY) }
            tracker?.addMovement(seen)
            seen.recycle()
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { lastY = e.rawY; return true }
                android.view.MotionEvent.ACTION_MOVE -> { drag(e.rawY - lastY); lastY = e.rawY }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    tracker?.computeCurrentVelocity(1000)
                    val vy = tracker?.yVelocity ?: 0f
                    tracker?.recycle(); tracker = null
                    dragging = false
                    when {
                        translationY > height / 3f || translationY > 0 && vy > 1500 -> close()
                        translationY > 0 -> { grown = false; pull(-1); settle(0f) }   // it was past half
                        pulled >= 0 -> grow(up(vy))
                    }
                }
            }
            return true
        }

        /**
         * Let go at [vy]: up (or back to half)? As Google's own sheet: 56dp from where the drag began is
         * enough, or 125dp a second; and what already shows all it has (less than the whole way up) stays up.
         */
        private fun up(vy: Float): Boolean {
            if (Math.abs(vy) > Ui.dp(a, 125)) return vy < 0
            val far = Ui.dp(a, 56)
            return if (grown) from - height < minOf(far, (from - half()) / 2) else !canGrow() || height - from >= far
        }

        /** The finger moved [d] (down: more than 0): up, the sheet comes up, then grows; down, it goes back to half, then down. */
        private fun drag(d: Float) {
            if (pulled < 0) from = height
            if (d < 0 && translationY > 0) { setDrag((translationY + d).coerceAtLeast(0f)); return }
            if (d < 0) { if (canGrow()) pull(minOf(full(), height - d.toInt())) }
            else if (height > half()) pull(maxOf(half(), height - d.toInt()))
            else setDrag(translationY + d)
        }

        /** No higher than half the screen, or than it was pulled up to. */
        override fun onMeasure(w: Int, h: Int) {
            if (tall) { super.onMeasure(w, MeasureSpec.makeMeasureSpec(full(), MeasureSpec.EXACTLY)); return }
            val most = MeasureSpec.makeMeasureSpec(if (pulled >= 0) pulled else if (grown) full() else half(), MeasureSpec.AT_MOST)
            super.onMeasure(w, most)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            if (changed) post { whole(height >= full()) }
        }

        /**
         * A list inside the sheet that can still scroll up takes the drag itself; a web page (an
         * add-on's panel) always does: GeckoView does not tell where its page is scrolled to.
         */
        private fun scrolledInside(e: android.view.MotionEvent): Boolean {
            fun find(v: View): Boolean {
                if ((v === web || v.canScrollVertically(-1)) && over(v, e)) return true
                if (v is ViewGroup) for (k in 0 until v.childCount) if (find(v.getChildAt(k))) return true
                return false
            }
            return find(this)
        }

        private fun over(v: View, e: android.view.MotionEvent): Boolean {
            val r = android.graphics.Rect(); v.getGlobalVisibleRect(r)
            return r.contains(e.rawX.toInt(), e.rawY.toInt())
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
        val r = Ui.dp(a, 28).toFloat()
        // As SiteFlow's light pages: a light grey-blue ground, white cards lifted on it.
        background = GradientDrawable().apply { setColor(Ui.SHEET); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
        isClickable = true  // taps on the sheet stay on it
    }
    private val screen: Int get() = a.window.decorView.height
    private var bar = 0   // the status bar
    private var ime = 0
    /** Up all the way from the start, whatever it holds, and no half height: pulled down, it goes (AI). */
    var tall = false
    private var grown = false   // pulled up all the way
    private var pulled = -1     // its height while a finger (or the way to one of the two) has it; -1: none
    /** Pulled up: Material 3's 72dp left over it (56dp in a window wider than 640dp), from the screen's top edge. */
    private fun full(): Int = screen - maxOf(bar, Ui.dp(a, if (a.window.decorView.width > Ui.dp(a, 640)) 56 else 72))
    private fun half(): Int = if (tall) full() else minOf(screen / 2 + ime, full())
    private fun canGrow(): Boolean = panel.height < full() && (web != null || scroller.canScrollVertically(1) || scroller.canScrollVertically(-1))
    private fun pull(h: Int) { pulled = h; panel.requestLayout() }

    /** All the way up ([up]) or back to half. */
    private fun grow(up: Boolean) {
        android.animation.ValueAnimator.ofInt(panel.height, if (up) full() else half()).apply {
            duration = 200
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { pull(it.animatedValue as Int) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { grown = up; pull(-1) }
            })
            start()
        }
    }

    /** The drag handle, 48dp high to the finger; a tap: between the two heights, without a drag. */
    private val handle: FrameLayout = FrameLayout(a).apply {
        addView(View(a).apply { background = Ui.round(a, Ui.LINE, 2) }, FrameLayout.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 4), Gravity.CENTER))
        contentDescription = "调整高度"
        setOnClickListener { if (grown) grow(false) else if (canGrow()) grow(true) }
    }

    /** All the way up, it has a ✕ before its title. */
    private var shut: View? = null
    private fun whole(on: Boolean) {
        if (!on && shut == null) return
        val x = shut ?: android.widget.ImageView(a).apply {
            setImageDrawable(Ico.of(a, R.drawable.ic_close, Ui.FG))
            scaleType = android.widget.ImageView.ScaleType.CENTER
            background = Ui.ripple(a)
            contentDescription = "关闭"
            setOnClickListener { close() }
        }.also { shut = it; titled.addView(it, 0, LinearLayout.LayoutParams(Ui.dp(a, 48), Ui.dp(a, 48)).apply { leftMargin = -Ui.dp(a, 12) }) }
        x.visibility = if (on) View.VISIBLE else View.GONE
        titled.visibility = if (on || titledAtHalf) View.VISIBLE else View.GONE
    }

    /** [text] small under the title, both on one line. */
    fun under(text: String) {
        val i = titled.childCount - 1
        val t = titled.getChildAt(i) as? TextView ?: return
        titled.removeViewAt(i)
        t.maxLines = 1
        val two = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        two.addView(t, LinearLayout.LayoutParams(-1, -2))
        two.addView(Ui.text(a, text, 12f, Ui.MUTED).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        titled.addView(two, i, LinearLayout.LayoutParams(0, -2, 1f))
    }

    /** What the sheet holds, under its title and over its buttons: scrolls when it does not fit. */
    val box = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(Ui.dp(a, 16), 0, Ui.dp(a, 16), 0)
        clipChildren = false
        clipToPadding = false
    }
    private val scroll = android.widget.ScrollView(a).apply { isVerticalScrollBarEnabled = false; addView(box) }
    /** Last of all, down to the sheet's bottom edge: its padding keeps its end above the navigation bar. */
    private var last: View = box
    private var scroller: View = scroll
    private var web: View? = null
    private val titledAtHalf = title != null
    private val titled = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false }
    private val base = Ui.dp(a, 12)
    private var closing: (() -> Unit)? = null
    private var open = false

    init {
        panel.addView(handle, LinearLayout.LayoutParams(-1, Ui.dp(a, 48)))
        titled.visibility = if (titledAtHalf) View.VISIBLE else View.GONE
        panel.addView(titled, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = Ui.dp(a, 16); rightMargin = Ui.dp(a, 16); bottomMargin = Ui.dp(a, 8) })
        if (title != null) {
            titled.addView(Ui.text(a, title, 16f, bold = true).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, -2, 1f))
    }

    /** A text button at the title's right, for what is not the sheet's main thing (清除). */
    fun action(label: String, go: () -> Unit) {
        titled.addView(Ui.text(a, label, 14f, Ui.ACCENT, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0)
            background = Ui.ripple(a)
            setOnClickListener { close(); go() }
        }, LinearLayout.LayoutParams(-2, Ui.dp(a, 40)))
        // Its words, not its touch area, end at the sheet's margin.
        (titled.layoutParams as LinearLayout.LayoutParams).apply { rightMargin = Ui.dp(a, 4); topMargin = -Ui.dp(a, 8); bottomMargin = 0 }
    }

    /** [list] scrolls by itself (a ListView): it takes the rest of the sheet, what is in [box] stays above it. */
    fun fill(list: View) {
        scroll.removeView(box)
        panel.removeView(scroll)
        panel.addView(box, LinearLayout.LayoutParams(-1, -2))
        panel.addView(list, LinearLayout.LayoutParams(-1, -2, 1f))
        last = list
        scroller = list
    }

    /** A web page (an add-on's panel) as the whole of the sheet: it scrolls by itself, so the sheet is pulled up by its handle or title. */
    fun page(v: View) {
        panel.removeView(scroll)
        panel.addView(v, LinearLayout.LayoutParams(-1, screen, 1f).apply { leftMargin = Ui.dp(a, 16); rightMargin = Ui.dp(a, 16) })
        web = v
        last = panel
    }

    /** [row] at the sheet's bottom, always in sight, whatever scrolls over it. */
    fun bottom(row: View) {
        row.setPadding(Ui.dp(a, 16), 0, Ui.dp(a, 16), 0)
        panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 12) })
        last = row
    }

    /** [box] is as high as the room there is, even with little in it (which can then be in its middle). */
    fun roomy() { scroll.isFillViewport = true }

    /** What [box] holds scrolls to its end. */
    fun toEnd() { scroll.post { scroll.scrollTo(0, box.height) } }
    /** [v], in [box], comes to its top (or as near as there is room under it). */
    fun toTop(v: View) { scroll.post { scroll.scrollTo(0, v.top) } }
    /** Its end is in sight (what comes at the end is to be followed). */
    fun atEnd() = scroll.scrollY + scroll.height >= box.height - Ui.dp(a, 48)

    /** Back's the sheet's again, after one opened over it has gone. */
    fun focus() { if (open) layer.requestFocus() }
    val showing get() = open

    /** Called once when the sheet goes, however it goes (a button, a tap outside, back, pulled down). */
    fun onClose(f: () -> Unit) { closing = f }

    private fun attach() {
        layer.background = dim
        layer.isFocusable = true
        layer.isFocusableInTouchMode = true
        // A tap outside the sheet: on the finger's lift, not as a click (a page inside, an add-on's
        // panel, takes the focus; the layer's first click would only take it back).
        layer.setOnTouchListener { _, e ->
            if (e.actionMasked == android.view.MotionEvent.ACTION_UP) close()
            true
        }
        layer.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        layer.setOnApplyWindowInsetsListener { _, insets ->
            ime = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom
            bar = insets.getInsets(android.view.WindowInsets.Type.statusBars()).top
            imeShown = ime > 0
            val b = maxOf(insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom, ime)
            last.setPadding(last.paddingLeft, last.paddingTop, last.paddingRight, base + b)
            panel.requestLayout()
            insets
        }
        (a.window.decorView as ViewGroup).addView(layer, ViewGroup.LayoutParams(-1, -1))
        layer.requestApplyInsets()
        layer.requestFocus()
        open = true
    }

    /** The sheet's height, before it is laid out too. */
    private fun fullHeight(): Float {
        if (panel.height > 0) return panel.height.toFloat()
        val w = a.window.decorView.width
        panel.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        return panel.measuredHeight.toFloat()
    }

    /** How far down from open the sheet is (0: open); the dim follows. */
    private fun setDrag(down: Float) {
        val h = fullHeight().coerceAtLeast(1f)
        panel.translationY = down.coerceIn(0f, h)
        dim.alpha = (255 * (1f - panel.translationY / h)).toInt().coerceIn(0, 255)
    }

    private fun settle(to: Float, then: (() -> Unit)? = null) {
        val from = panel.translationY
        android.animation.ValueAnimator.ofFloat(from, to).apply {
            duration = 180
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { setDrag(it.animatedValue as Float) }
            if (then != null) addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { then() }
            })
            start()
        }
    }

    fun show(): Sheet {
        attach()
        setDrag(fullHeight())
        settle(0f)
        return this
    }

    /**
     * Opened by a finger from below (the page menu's pull-up): the sheet follows the finger, up and
     * back down. Let go: the last movement decides (up: it opens, down: it goes back down and
     * closes); a finger that had stopped: how far it came ([POP] dp or more: open).
     */
    inner class Pull {
        fun move(up: Float) = setDrag(fullHeight() - up)
        /** [vy]: the finger's speed when let go, px/s (up: negative). */
        fun release(vy: Float) {
            val still = Ui.dp(a, 50)   // slower than this: the finger had stopped
            val open = when {
                vy < -still -> true
                vy > still -> false
                else -> fullHeight() - panel.translationY >= Ui.dp(a, POP)
            }
            if (open) settle(0f) else close()
        }
    }

    fun pull(): Pull {
        attach()
        setDrag(fullHeight())
        return Pull()
    }

    fun close() {
        if (!open) return
        open = false
        a.currentFocus?.let { f ->
            a.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(f.windowToken, 0)
        }
        closing?.invoke()
        closing = null
        settle(fullHeight()) { (layer.parent as? ViewGroup)?.removeView(layer) }
        afterClose?.invoke()
    }

    /** Told after the sheet goes (the page menu: to show where it comes from). */
    var afterClose: (() -> Unit)? = null

    /** Rows one after another are one list ([Rows]); anything between them starts another. */
    private var group: Rows? = null
    private fun rows(): Rows {
        val end = box.getChildAt(box.childCount - 1)
        group?.let { if (it === end) return it }
        val over = (end?.layoutParams as? LinearLayout.LayoutParams)?.bottomMargin ?: Ui.dp(a, 8)
        return Rows(a).also {
            group = it
            box.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = maxOf(0, Ui.dp(a, 8) - over); bottomMargin = Ui.dp(a, 8) })
        }
    }

    /** A tappable row (56dp). [danger]: in red. */
    fun row(label: String, danger: Boolean = false, onClick: () -> Unit) {
        rows().item(label, danger = danger, lines = 2) { close(); onClick() }
    }

    /**
     * One item of a grid (an icon over a short name): [icon] at once, or [load] sets it later (a
     * script's own icon); [danger]: red.
     */
    class Tile(val label: String, val icon: android.graphics.drawable.Drawable?, val danger: Boolean = false,
               val load: ((android.widget.ImageView) -> Unit)? = null, val on: Boolean = false,
               val onIcon: android.graphics.drawable.Drawable? = null, val dot: Boolean = false, val go: () -> Unit)

    /**
     * Items as a grid, [cols] to a row: white cards on the sheet (no shadow), the icon over the name (two
     * lines at most). [Tile.on]: a setting that is on: the card filled with the accent colour, its
     * filled icon ([Tile.onIcon], if it has one) and the name in white.
     */
    fun tiles(items: List<Tile>, cols: Int = 4) {
        val gap = Ui.dp(a, 8)
        items.chunked(cols).forEach { line ->
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false; clipChildren = false; clipToPadding = false }
            line.forEachIndexed { k, it ->
                val color = if (it.on) Ui.CARD else if (it.danger) Ui.DANGER else Ui.FG
                val tile = LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = Ui.round(a, if (it.on) Ui.ACCENT else Ui.CARD, 20)
                    clipToOutline = true
                    foreground = Ui.ripple(a)
                    minimumHeight = Ui.dp(a, 68)
                    setPadding(Ui.dp(a, 4), Ui.dp(a, 10), Ui.dp(a, 4), Ui.dp(a, 8))
                    setOnClickListener { _ -> close(); it.go() }
                }
                val img = android.widget.ImageView(a).apply {
                    val d = (if (it.on) it.onIcon ?: it.icon else it.icon)
                    if (d != null) setImageDrawable(d.mutate().apply { setTint(color) })
                    it.load?.invoke(this)
                }
                // Something new behind it (关于: a new version): a small dot at the icon's top right (M3's small badge).
                val icon = if (!it.dot) img else FrameLayout(a).apply {
                    clipChildren = false
                    addView(img, FrameLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24)))
                    addView(View(a).apply { background = Ui.round(a, Ui.DANGER, 3) },
                        FrameLayout.LayoutParams(Ui.dp(a, 6), Ui.dp(a, 6), Gravity.TOP or Gravity.END).apply { topMargin = -Ui.dp(a, 1); rightMargin = -Ui.dp(a, 1) })
                }
                tile.addView(icon, LinearLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24)).apply { bottomMargin = Ui.dp(a, 6) })
                tile.addView(Ui.text(a, it.label, 12f, color, bold = it.on).apply {
                    gravity = Gravity.CENTER; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(-1, -2))
                // As tall as its contents (not match_parent: in a row also holding the empty fillers of a short
                // last row, Android then gives the whole row no height, and the row vanished).
                row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { if (k > 0) leftMargin = gap })
            }
            repeat(cols - line.size) { row.addView(View(a), LinearLayout.LayoutParams(0, 0, 1f).apply { leftMargin = gap }) }
            box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = gap })
        }
    }

    /** A thin line between groups (the page's scripts, then the rest). */
    fun divider() {
        box.addView(View(a).apply { setBackgroundColor(Ui.LINE) },
            LinearLayout.LayoutParams(-1, Ui.dp(a, 1)).apply { leftMargin = Ui.dp(a, 6); rightMargin = Ui.dp(a, 6); topMargin = Ui.dp(a, 2); bottomMargin = Ui.dp(a, 10) })
    }

    /** A page's heading, on the sheet itself (no card): its icon (if any), its title on one line, and under it where it is. */
    fun head(icon: android.graphics.Bitmap?, title: String, sub: String) {
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(a, 6), Ui.dp(a, 4), Ui.dp(a, 6), Ui.dp(a, 4))
        }
        if (icon != null) row.addView(android.widget.ImageView(a).apply {
            setImageBitmap(icon); scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, Ui.dp(a, 8).toFloat())
            }
            clipToOutline = true
        }, LinearLayout.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 32)).apply { rightMargin = Ui.dp(a, 12) })
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(a, title, 15f, Ui.FG, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        if (sub.isNotBlank()) col.addView(Ui.text(a, sub, 12f, Ui.MUTED).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Ui.dp(a, 12) })
    }

    /** A row with a switch on its right (Material 3's, 52 × 32); the whole row toggles it. */
    fun toggle(label: String, on: Boolean, flip: (Boolean) -> Unit): Toggle {
        val sw = Toggle(a, on)
        sw.layoutParams = LinearLayout.LayoutParams(Ui.dp(a, 52), Ui.dp(a, 32))
        rows().item(label, trail = sw, lines = 2) { sw.set(!sw.on); flip(sw.on) }
        return sw
    }

    /** Material 3's switch: off, an outlined track with a small grey handle; on, a filled track with a big white one. */
    class Toggle(c: android.content.Context, var on: Boolean) : View(c) {
        private var at = if (on) 1f else 0f
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val d = c.resources.displayMetrics.density

        fun set(v: Boolean) {
            if (v == on) return
            on = v
            android.animation.ValueAnimator.ofFloat(at, if (v) 1f else 0f).apply {
                duration = 150
                addUpdateListener { at = it.animatedValue as Float; invalidate() }
                start()
            }
        }

        private fun mix(x: Int, y: Int, t: Float): Int {
            val e = android.animation.ArgbEvaluator()
            return e.evaluate(t, x, y) as Int
        }

        override fun onDraw(cv: android.graphics.Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val stroke = 2 * d
            val r = h / 2
            val outline = 0xFF79747E.toInt()
            // Track.
            p.style = android.graphics.Paint.Style.FILL
            p.color = mix(0xFFE6E0E9.toInt(), Ui.ACCENT, at)
            cv.drawRoundRect(0f, 0f, w, h, r, r, p)
            if (at < 1f) {
                p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = stroke
                p.color = mix(outline, Ui.ACCENT, at)
                cv.drawRoundRect(stroke / 2, stroke / 2, w - stroke / 2, h - stroke / 2, r - stroke / 2, r - stroke / 2, p)
            }
            // Handle: 14 off, 20 on; from left to right.
            p.style = android.graphics.Paint.Style.FILL
            p.color = mix(outline, Ui.CARD, at)
            val hr = (7 + 3 * at) * d
            val cx0 = r; val cx1 = w - r
            cv.drawCircle(cx0 + (cx1 - cx0) * at, h / 2, hr, p)
        }
    }

    /** A small line in the middle (the version). */
    fun foot(text: String): TextView =
        Ui.text(a, text, 11f, Ui.MUTED).apply { gravity = Gravity.CENTER }
            .also { box.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 4) }) }

    fun note(text: String) {
        box.addView(Ui.text(a, text, 13f, Ui.MUTED), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Ui.dp(a, 8) })
    }

    fun label(text: String) {
        box.addView(Ui.text(a, text, 12f, Ui.MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 4) })
    }

    fun field(hint: String, value: String = "", uri: Boolean = false): EditText {
        val e = EditText(a).apply {
            this.hint = hint
            setText(value)
            setSingleLine()
            textSize = 15f
            if (uri) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            background = Ui.round(a, Ui.CARD, 10)
            setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0)
        }
        box.addView(e, LinearLayout.LayoutParams(-1, Ui.dp(a, 56)).apply { topMargin = Ui.dp(a, 4); bottomMargin = Ui.dp(a, 4) })
        return e
    }

    /** One of several, as a row of chips; returns a getter for the chosen index. */
    /** [onPick]: told at once when another one is tapped. */
    /** [fill]: the choices share the row equally (else each as wide as its words, scrolling when many). */
    fun choose(options: List<String>, chosen: Int, fill: Boolean = false, onPick: ((Int) -> Unit)? = null): () -> Int {
        var at = chosen.coerceIn(0, maxOf(0, options.size - 1))
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        options.forEachIndexed { i, o ->
            Ui.text(a, o, 13f).apply {
                gravity = Gravity.CENTER
                setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0)
                setOnClickListener { at = i; paint(row, at); onPick?.invoke(i) }
            }.also {
                row.addView(it, if (fill) LinearLayout.LayoutParams(0, Ui.dp(a, 32), 1f).apply { if (i > 0) leftMargin = Ui.dp(a, 8) }
                    else LinearLayout.LayoutParams(-2, Ui.dp(a, 32)).apply { rightMargin = Ui.dp(a, 8) })
            }
        }
        paint(row, at)
        val lp = LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 4); bottomMargin = Ui.dp(a, 4) }
        if (fill) box.addView(row, lp)
        else box.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(row) }, lp)
        return { at }
    }

    private fun paint(row: LinearLayout, at: Int) {
        for (i in 0 until row.childCount) {
            val t = row.getChildAt(i) as TextView
            t.background = Ui.round(a, if (i == at) Ui.ACCENT else Ui.CARD, 16)
            t.setTextColor(if (i == at) Ui.CARD else Ui.FG)
        }
    }

    private var acts: LinearLayout? = null
    /** One more button at the left of [buttons] (called after them), which keeps the sheet. */
    fun aside(label: String, go: () -> Unit) {
        acts?.addView(Ui.text(a, label, 14f, Ui.ACCENT, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0)
            background = Ui.ripple(a)
            setOnClickListener { go() }
        }, 0, LinearLayout.LayoutParams(-2, Ui.dp(a, 40)))
    }

    /** The buttons, right-aligned; the last is the main one. A button returning false keeps the sheet. [left]: one more on the left. */
    fun buttons(vararg b: Pair<String, () -> Boolean>, left: Pair<String, () -> Unit>? = null, danger: Boolean = false) {
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false; gravity = Gravity.CENTER_VERTICAL }
        acts = row
        if (left != null) row.addView(Ui.text(a, left.first, 14f, Ui.DANGER, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0)
            background = Ui.ripple(a)
            setOnClickListener { close(); left.second() }
        }, LinearLayout.LayoutParams(-2, Ui.dp(a, 40)))
        row.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
        b.forEachIndexed { i, (label, act) ->
            val main = i == b.size - 1
            row.addView(Ui.text(a, label, 14f, if (main) Ui.CARD else Ui.ACCENT, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(Ui.dp(a, 16), 0, Ui.dp(a, 16), 0)
                background = if (main) Ui.round(a, if (danger) Ui.DANGER else Ui.ACCENT, 18) else Ui.ripple(a)
                setOnClickListener { if (act()) close() }
            }, LinearLayout.LayoutParams(-2, Ui.dp(a, 40)).apply { leftMargin = Ui.dp(a, 8) })
        }
        bottom(row)
    }

    companion object {
        /** How far (dp) a finger pulls the page menu up before it springs open. */
        const val POP = 112

        /** A question with two answers: 取消 / [verb]. */
        fun ask(a: Activity, title: String, text: String?, verb: String, go: () -> Unit) {
            Sheet(a, title).apply {
                if (text != null) note(text)
                buttons("取消" to { true }, verb to { go(); true })
            }.show()
        }
    }
}
