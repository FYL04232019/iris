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

    // The sheet: dragged down (from anywhere on it), it follows the finger; let go past a third
    // of its height (or flung down) and it closes, else it goes back up.
    val box = object : LinearLayout(a) {
        private var downY = 0f
        private var dragging = false
        private val slop = android.view.ViewConfiguration.get(a).scaledTouchSlop
        private var tracker: android.view.VelocityTracker? = null

        override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { downY = e.rawY; dragging = false }
                android.view.MotionEvent.ACTION_MOVE -> if (!dragging && e.rawY - downY > slop && !scrolledInside(e)) {
                    dragging = true
                    downY = e.rawY
                    return true
                }
            }
            return false
        }

        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            if (tracker == null) tracker = android.view.VelocityTracker.obtain()
            tracker?.addMovement(e)
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { downY = e.rawY; return true }
                android.view.MotionEvent.ACTION_MOVE -> setDrag((e.rawY - downY).coerceAtLeast(0f))
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    tracker?.computeCurrentVelocity(1000)
                    val vy = tracker?.yVelocity ?: 0f
                    tracker?.recycle(); tracker = null
                    dragging = false
                    if (translationY > height / 3f || vy > 1500) close() else settle(0f)
                }
            }
            return true
        }

        /** A list inside the sheet that can still scroll up takes the drag itself. */
        private fun scrolledInside(e: android.view.MotionEvent): Boolean {
            fun find(v: View): Boolean {
                if (v.canScrollVertically(-1)) {
                    val r = android.graphics.Rect(); v.getGlobalVisibleRect(r)
                    if (r.contains(e.rawX.toInt(), e.rawY.toInt())) return true
                }
                if (v is ViewGroup) for (k in 0 until v.childCount) if (find(v.getChildAt(k))) return true
                return false
            }
            return find(this)
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
        val r = Ui.dp(a, 16).toFloat()
        background = GradientDrawable().apply { setColor(Ui.CARD); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
        setPadding(Ui.dp(a, 16), Ui.dp(a, 8), Ui.dp(a, 16), Ui.dp(a, 12))
        isClickable = true  // taps on the sheet stay on it
    }
    private val base = Ui.dp(a, 12)
    private var closing: (() -> Unit)? = null
    private var open = false

    init {
        // Material 3's drag handle: the sheet can be pulled down.
        box.addView(View(a).apply { background = Ui.round(a, Ui.LINE, 2) },
            LinearLayout.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = Ui.dp(a, 8) })
        if (title != null) box.addView(Ui.text(a, title, 16f, bold = true).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Ui.dp(a, 8) })
    }

    /** Called once when the sheet goes, however it goes (a button, a tap outside, back, pulled down). */
    fun onClose(f: () -> Unit) { closing = f }

    private fun attach() {
        layer.background = dim
        layer.isFocusable = true
        layer.isFocusableInTouchMode = true
        layer.setOnClickListener { close() }  // a tap outside the sheet
        layer.addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        layer.setOnApplyWindowInsetsListener { _, insets ->
            val ime = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom
            imeShown = ime > 0
            val b = maxOf(insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom, ime)
            box.setPadding(box.paddingLeft, box.paddingTop, box.paddingRight, base + b)
            insets
        }
        (a.window.decorView as ViewGroup).addView(layer, ViewGroup.LayoutParams(-1, -1))
        layer.requestApplyInsets()
        layer.requestFocus()
        open = true
    }

    /** The sheet's height, before it is laid out too. */
    private fun fullHeight(): Float {
        if (box.height > 0) return box.height.toFloat()
        val w = a.window.decorView.width
        box.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        return box.measuredHeight.toFloat()
    }

    /** How far down from open the sheet is (0: open); the dim follows. */
    private fun setDrag(down: Float) {
        val h = fullHeight().coerceAtLeast(1f)
        box.translationY = down.coerceIn(0f, h)
        dim.alpha = (255 * (1f - box.translationY / h)).toInt().coerceIn(0, 255)
    }

    private fun settle(to: Float, then: (() -> Unit)? = null) {
        val from = box.translationY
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
                else -> fullHeight() - box.translationY >= Ui.dp(a, POP)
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

    /** A tappable row (44dp). [danger]: in red. */
    fun row(label: String, danger: Boolean = false, onClick: () -> Unit): TextView {
        val t = Ui.text(a, label, 15f, if (danger) Ui.DANGER else Ui.FG).apply {
            setPadding(Ui.dp(a, 4), 0, Ui.dp(a, 4), 0)
            background = Ui.ripple(a)
            setOnClickListener { close(); onClick() }
        }
        box.addView(t, LinearLayout.LayoutParams(-1, Ui.dp(a, 44)))
        return t
    }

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
            background = Ui.round(a, Ui.FIELD, 10)
            setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0)
        }
        box.addView(e, LinearLayout.LayoutParams(-1, Ui.dp(a, 44)).apply { topMargin = Ui.dp(a, 4); bottomMargin = Ui.dp(a, 4) })
        return e
    }

    /** One of several, as a row of chips; returns a getter for the chosen index. */
    /** [onPick]: told at once when another one is tapped. */
    fun choose(options: List<String>, chosen: Int, onPick: ((Int) -> Unit)? = null): () -> Int {
        var at = chosen.coerceIn(0, maxOf(0, options.size - 1))
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        val chips = options.mapIndexed { i, o ->
            Ui.text(a, o, 13f).apply {
                gravity = Gravity.CENTER
                setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0)
                setOnClickListener { at = i; paint(row, at); onPick?.invoke(i) }
            }.also { row.addView(it, LinearLayout.LayoutParams(-2, Ui.dp(a, 32)).apply { rightMargin = Ui.dp(a, 8) }) }
        }
        paint(row, at)
        box.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(row) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 4); bottomMargin = Ui.dp(a, 4) })
        return { at }
    }

    private fun paint(row: LinearLayout, at: Int) {
        for (i in 0 until row.childCount) {
            val t = row.getChildAt(i) as TextView
            t.background = Ui.round(a, if (i == at) Ui.ACCENT else Ui.FIELD, 16)
            t.setTextColor(if (i == at) Ui.CARD else Ui.FG)
        }
    }

    /** The buttons, right-aligned; the last is the main one. A button returning false keeps the sheet. [left]: one more on the left. */
    fun buttons(vararg b: Pair<String, () -> Boolean>, left: Pair<String, () -> Unit>? = null) {
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false; gravity = Gravity.CENTER_VERTICAL }
        if (left != null) row.addView(Ui.text(a, left.first, 14f, Ui.DANGER, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0)
            background = Ui.ripple(a)
            setOnClickListener { close(); left.second() }
        }, LinearLayout.LayoutParams(-2, Ui.dp(a, 36)))
        row.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
        b.forEachIndexed { i, (label, act) ->
            val main = i == b.size - 1
            row.addView(Ui.text(a, label, 14f, if (main) Ui.CARD else Ui.ACCENT, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(Ui.dp(a, 16), 0, Ui.dp(a, 16), 0)
                background = if (main) Ui.round(a, Ui.ACCENT, 18) else Ui.ripple(a)
                setOnClickListener { if (act()) close() }
            }, LinearLayout.LayoutParams(-2, Ui.dp(a, 36)).apply { leftMargin = Ui.dp(a, 8) })
        }
        box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 12) })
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
