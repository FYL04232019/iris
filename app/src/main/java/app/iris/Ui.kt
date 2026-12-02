package app.iris

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView

/** The few sizes and colours of the test build (Consora's: background, card, accent; 12 margins). */
object Ui {
    val BG = Color.parseColor("#E8F2FC")
    val CARD = Color.WHITE
    val FG = Color.parseColor("#2D3039")
    val MUTED = Color.parseColor("#676A74")
    val ACCENT = Color.parseColor("#057394")
    val DANGER = Color.parseColor("#B3261E")
    val LINE = Color.parseColor("#C9CDD8")
    val FIELD = Color.parseColor("#EEF2F8")
    /** A sheet's ground (as SiteFlow's light page): white cards on it, lifted a little. */
    val SHEET = Color.parseColor("#EEF1F5")

    /** A card lifted off a sheet: a low height, so a soft shadow under it. */
    fun lift(v: android.view.View) { v.elevation = dp(v.context, 2).toFloat() }

    fun dp(c: Context, v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), c.resources.displayMetrics).toInt()

    /**
     * Android 15 draws apps under the system bars. Like other apps, the backgrounds reach the screen
     * edges and only the controls move: [top] (whose background fills the status bar) gets the status
     * bar's height on top of its own [topPad]; at the bottom, [root] makes room only for the keyboard
     * or a three-button bar. With gesture navigation the page runs to the bottom edge, under the handle.
     */
    fun fitBars(root: android.view.View, top: android.view.View, topPad: Int) {
        root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            val bottom = maxOf(insets.getInsets(android.view.WindowInsets.Type.ime()).bottom, insets.getInsets(android.view.WindowInsets.Type.tappableElement()).bottom)
            view.setPadding(bars.left, 0, bars.right, bottom)
            top.setPadding(top.paddingLeft, bars.top + topPad, top.paddingRight, top.paddingBottom)
            insets
        }
    }

    /** Our backgrounds are light: dark status and navigation icons. */
    fun darkBarIcons(a: android.app.Activity) {
        val look = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        a.window.insetsController?.setSystemBarsAppearance(look, look)
    }

    /** The pressed ripple of a flat button or row. */
    fun ripple(c: Context): android.graphics.drawable.Drawable {
        val a = c.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        val d = a.getDrawable(0)!!
        a.recycle()
        return d
    }

    fun round(c: Context, color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(c, radiusDp).toFloat()
    }

    fun text(c: Context, s: String, sizeSp: Float = 14f, color: Int = FG, bold: Boolean = false) = TextView(c).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        if (bold) typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        gravity = Gravity.CENTER_VERTICAL
    }
}
