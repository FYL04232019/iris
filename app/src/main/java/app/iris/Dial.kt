package app.iris

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 首屏表盘 (外观 → 首屏): a watch face over the whole screen when Iris starts. One tap anywhere and
 * it goes, leaving the home page as it always is. The face: black, minute ticks, 12/3/6/9, the
 * day and date in orange, white hands and a ticking orange second hand. Nothing else.
 */
class DialView(c: Context, private val done: () -> Unit) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val tick = Runnable { invalidate(); next() }

    private val WHITE = 0xFFF5F5F7.toInt()
    private val ORANGE = 0xFFFF9F0A.toInt()

    init {
        isClickable = true
        contentDescription = "表盘"
        setOnClickListener { hide() }
    }

    private fun next() {
        removeCallbacks(tick)
        if (isAttachedToWindow && visibility == VISIBLE) postDelayed(tick, 1000 - System.currentTimeMillis() % 1000)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); next() }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

    private fun hide() {
        isClickable = false
        animate().alpha(0f).setDuration(180).withEndAction {
            visibility = GONE
            removeCallbacks(tick)
            (parent as? android.view.ViewGroup)?.removeView(this)
            done()
        }.start()
    }

    /** A point [r] from the centre at [deg] (0 = 12 o'clock, clockwise). */
    private fun x(cx: Float, r: Float, deg: Float) = cx + r * sin(Math.toRadians(deg.toDouble())).toFloat()
    private fun y(cy: Float, r: Float, deg: Float) = cy - r * cos(Math.toRadians(deg.toDouble())).toFloat()

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2; val cy = h * 0.47f
        val k = min(w / 2 - 24 * d, 150 * d) / 126f // laid out for a 126-unit face; everything scales with it
        cv.drawColor(Color.BLACK)

        // Minute ticks; the hours longer and white.
        p.strokeCap = Paint.Cap.ROUND
        p.style = Paint.Style.STROKE
        for (t in 0 until 60) {
            val major = t % 5 == 0
            val r0 = (if (major) 110 else 119) * k; val r1 = 126 * k
            p.color = if (major) WHITE else 0xFF5A5A5E.toInt()
            p.strokeWidth = (if (major) 3f else 1.2f) * k
            val deg = t * 6f
            cv.drawLine(x(cx, r0, deg), y(cy, r0, deg), x(cx, r1, deg), y(cy, r1, deg), p)
        }
        // 12, 3, 6, 9.
        text.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        text.textSize = 26 * k; text.color = WHITE
        cv.drawText("12", cx, cy - 82 * k, text)
        cv.drawText("3", cx + 94 * k, cy + 9 * k, text)
        cv.drawText("6", cx, cy + 102 * k, text)
        cv.drawText("9", cx - 94 * k, cy + 9 * k, text)
        // The day and date, in orange, above the centre.
        val now = Calendar.getInstance()
        text.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        text.textSize = 12 * k; text.color = ORANGE
        cv.drawText(WEEK[now.get(Calendar.DAY_OF_WEEK) - 1] + " " + now.get(Calendar.DAY_OF_MONTH), cx, cy - 42 * k, text)

        // The hands: white hour and minute, a thin orange second.
        val hr = now.get(Calendar.HOUR) + now.get(Calendar.MINUTE) / 60f
        val mn = now.get(Calendar.MINUTE) + now.get(Calendar.SECOND) / 60f
        val sc = now.get(Calendar.SECOND).toFloat()
        hand(cv, cx, cy, hr * 30, 6 * k, 58 * k, 7 * k, WHITE)
        hand(cv, cx, cy, mn * 6, 6 * k, 104 * k, 5 * k, WHITE)
        hand(cv, cx, cy, sc * 6, 22 * k, 116 * k, 2 * k, ORANGE)
        p.style = Paint.Style.FILL
        p.color = ORANGE; cv.drawCircle(cx, cy, 6 * k, p)
        p.color = Color.BLACK; cv.drawCircle(cx, cy, 2.5f * k, p)
    }

    /** A hand from [back] behind the centre to [len] in front of it. */
    private fun hand(cv: Canvas, cx: Float, cy: Float, deg: Float, back: Float, len: Float, wd: Float, col: Int) {
        cv.save()
        cv.rotate(deg, cx, cy)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        p.color = col; p.strokeWidth = wd
        cv.drawLine(cx, cy + back, cx, cy - len, p)
        cv.restore()
    }

    companion object {
        private val WEEK = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")
    }
}
