package app.iris

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A list as white blocks, one a row, a 2dp slit between them and no lines (as Consora's lists): the
 * first and last have the list's big corners (24) outside, small ones (4) between. Anything can be a
 * row (addView); [item] makes the usual one, Material 3's: 56dp high, 72 with a second line.
 */
class Rows(c: Context) : LinearLayout(c) {
    init {
        orientation = VERTICAL
        isBaselineAligned = false
    }

    /**
     * [lead]: before the words, 24dp square unless its own layoutParams say otherwise. [trail]: at the
     * end. [middle]: a long name is cut in its middle (a model's end tells it apart), not at its end.
     * [lines]: how many the name may take.
     */
    fun item(name: String, sub: String? = null, lead: View? = null, trail: View? = null, danger: Boolean = false, middle: Boolean = false, lines: Int = 1, go: (() -> Unit)? = null): View {
        val c = context
        val r = LinearLayout(c).apply {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false
            // Material 3's: 16 before the words, 24 after what is at the end.
            setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, if (trail != null) 24 else 16), Ui.dp(c, 8))
            if (go != null) setOnClickListener { go() }
        }
        val s = Ui.dp(c, 24)
        if (lead != null) r.addView(lead, LayoutParams(lead.layoutParams?.width ?: s, lead.layoutParams?.height ?: s).apply { rightMargin = Ui.dp(c, 16) })
        val words = LinearLayout(c).apply { orientation = VERTICAL }
        fun line(t: String, size: Float, col: Int): TextView = Ui.text(c, t, size, col).apply {
            setSingleLine(); ellipsize = if (middle) TextUtils.TruncateAt.MIDDLE else TextUtils.TruncateAt.END
        }
        words.addView(line(name, 15f, if (danger) Ui.DANGER else Ui.FG).apply { if (lines > 1) { isSingleLine = false; maxLines = lines } })
        if (sub != null) words.addView(line(sub, 12f, Ui.MUTED))
        r.addView(words, LayoutParams(0, -2, 1f))
        // As wide as it says itself (its own layoutParams), else as its contents.
        if (trail != null) r.addView(trail, LayoutParams(trail.layoutParams?.width ?: -2, trail.layoutParams?.height ?: -2).apply { leftMargin = Ui.dp(c, 16) })
        r.minimumHeight = Ui.dp(c, if (sub != null) 72 else 56)
        addView(r, LayoutParams(-1, -2))
        return r
    }

    /** Rows came, went, or were hidden: the corners are worked out again, once, as it is next laid out. */
    private var stale = true

    /** Call it after hiding or showing a row, or giving one its click later. */
    fun shape() { stale = true; requestLayout() }

    override fun onViewAdded(child: View?) { super.onViewAdded(child); stale = true }
    override fun onViewRemoved(child: View?) { super.onViewRemoved(child); stale = true }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (stale) { stale = false; paint() }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun paint() {
        val seen = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != View.GONE }
        seen.forEachIndexed { i, v ->
            v.background = block(context, i == 0, i == seen.size - 1, v.hasOnClickListeners())
            (v.layoutParams as LayoutParams).topMargin = if (i == 0) 0 else Ui.dp(context, 2)
        }
    }

    /** Material 3's radio button: a 20dp ring, 2dp thick, in 24dp; picked, a 10dp dot in it, in the accent colour. */
    class Radio(c: Context, private val on: Boolean) : Drawable() {
        private val k = c.resources.displayMetrics.density
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (on) Ui.ACCENT else Ui.MUTED }
        override fun getIntrinsicWidth() = (24 * k).toInt()
        override fun getIntrinsicHeight() = (24 * k).toInt()
        override fun draw(cv: Canvas) {
            val x = bounds.exactCenterX(); val y = bounds.exactCenterY()
            p.style = Paint.Style.STROKE; p.strokeWidth = 2 * k
            cv.drawCircle(x, y, 9 * k, p)
            if (on) { p.style = Paint.Style.FILL; cv.drawCircle(x, y, 5 * k, p) }
        }
        override fun setAlpha(alpha: Int) { p.alpha = alpha }
        override fun setColorFilter(cf: ColorFilter?) { p.colorFilter = cf }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Material 3's checkbox: 18dp, corners 2, in 24dp; ticked, filled with the accent colour, the tick white. */
    class Check(c: Context, private val on: Boolean) : Drawable() {
        private val k = c.resources.displayMetrics.density
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2 * k }
        override fun getIntrinsicWidth() = (24 * k).toInt()
        override fun getIntrinsicHeight() = (24 * k).toInt()
        override fun draw(cv: Canvas) {
            val x = bounds.exactCenterX(); val y = bounds.exactCenterY()
            p.color = if (on) Ui.ACCENT else Ui.MUTED
            p.style = if (on) Paint.Style.FILL else Paint.Style.STROKE
            val r = (if (on) 9 else 8) * k
            cv.drawRoundRect(x - r, y - r, x + r, y + r, 2 * k, 2 * k, p)
            if (!on) return
            p.color = Ui.CARD; p.style = Paint.Style.STROKE
            cv.drawPath(android.graphics.Path().apply { moveTo(x - 5 * k, y); lineTo(x - 1.5f * k, y + 3.5f * k); lineTo(x + 5 * k, y - 3.5f * k) }, p)
        }
        override fun setAlpha(alpha: Int) { p.alpha = alpha }
        override fun setColorFilter(cf: ColorFilter?) { p.colorFilter = cf }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    companion object {
        /** One row's ground: a list that is not a [Rows] (a ListView) gives it to its rows itself. */
        fun block(c: Context, first: Boolean, last: Boolean, taps: Boolean = true, color: Int = Ui.CARD): Drawable {
            val t = Ui.dp(c, if (first) 24 else 4).toFloat(); val b = Ui.dp(c, if (last) 24 else 4).toFloat()
            val fill = GradientDrawable().apply { setColor(color); cornerRadii = floatArrayOf(t, t, t, t, b, b, b, b) }
            return if (taps) RippleDrawable(ColorStateList.valueOf(0x1F000000), fill, null) else fill
        }
        fun radio(c: Context, on: Boolean): View = View(c).apply {
            foreground = Radio(c, on)
            layoutParams = LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24))
        }
        fun check(c: Context, on: Boolean): View = View(c).apply {
            foreground = Check(c, on)
            layoutParams = LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24))
        }
        fun arrow(c: Context): View = Ico.view(c, R.drawable.ic_chevron_right, Ui.MUTED, 24).apply { layoutParams = LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24)) }
    }
}
