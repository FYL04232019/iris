package app.iris

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 首屏表盘 (外观 → 首屏): a watch face over the whole screen when Iris starts. One tap anywhere and
 * it goes, leaving the home page as it always is. The face: minutes 05–60 round the bezel, the
 * date in the upper dial, the battery in the lower one (a thin green ring), and a ticking hand.
 */
class DialView(c: Context, private val done: () -> Unit) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val tick = Runnable { invalidate(); next() }

    private val WHITE = 0xFFF5F5F7.toInt()
    private val ORANGE = 0xFFFF9F0A.toInt()
    private val PINK = 0xFFFF375F.toInt()
    private val GREEN = 0xFF32D74B.toInt()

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

    private fun battery(): Int =
        (context.getSystemService(Context.BATTERY_SERVICE) as? android.os.BatteryManager)
            ?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 } ?: -1

    /** A point [r] from the centre at [deg] (0 = 12 o'clock, clockwise). */
    private fun x(cx: Float, r: Float, deg: Float) = cx + r * sin(Math.toRadians(deg.toDouble())).toFloat()
    private fun y(cy: Float, r: Float, deg: Float) = cy - r * cos(Math.toRadians(deg.toDouble())).toFloat()

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2; val cy = h * 0.47f
        val R = min(w / 2 - 9 * d, 172 * d)
        val k = R / 172f // the drawing is laid out for a 172 dp face; everything scales with it

        // The screen: black, a faint lift behind the face.
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, maxOf(w, h) * 0.6f, 0xFF101012.toInt(), Color.BLACK, Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, w, h, p)
        // The face: a soft grey glow just above the centre, darkening to the rim, fine rings over it.
        p.shader = RadialGradient(cx, cy - R * 0.16f, R * 1.2f, intArrayOf(0xFF26262B.toInt(), 0xFF121215.toInt(), 0xFF050506.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, R, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 0.6f * k
        var r = 8 * k
        var i = 0
        while (r < R - 46 * k) {
            p.color = Color.argb(if (i % 2 == 0) 9 else 5, 255, 255, 255)
            cv.drawCircle(cx, cy, r, p)
            r += 3 * k; i++
        }
        // The bezel and its minutes.
        p.color = 0xFF1C1C1E.toInt(); p.strokeWidth = 26 * k
        cv.drawCircle(cx, cy, R - 2 * k, p)
        text.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        text.textSize = 11 * k; text.color = WHITE
        for (m in 0 until 60 step 5) {
            val deg = m * 6f
            val tx = x(cx, R - 15 * k, deg); val ty = y(cy, R - 15 * k, deg)
            cv.save()
            cv.rotate(if (deg <= 90 || deg >= 270) deg else deg + 180, tx, ty)
            cv.drawText(if (m == 0) "60" else "%02d".format(m), tx, ty + 4 * k, text)
            cv.restore()
        }
        // Fine ticks every 1.5°, the hours bold.
        for (t in 0 until 240) {
            if (t % 10 == 0) continue
            val deg = t * 1.5f
            val r0 = R - (if (t % 2 == 1) 34 else 35) * k; val r1 = R - (if (t % 2 == 1) 28 else 29) * k
            p.color = if (t % 4 == 0) 0xFF5A5A5E.toInt() else 0xFF2E2E31.toInt()
            p.strokeWidth = (if (t % 4 == 0) 1f else 0.7f) * k
            cv.drawLine(x(cx, r0, deg), y(cy, r0, deg), x(cx, r1, deg), y(cy, r1, deg), p)
        }
        p.color = WHITE; p.strokeWidth = 3.2f * k; p.strokeCap = Paint.Cap.ROUND
        for (hr in 0 until 12) {
            val deg = hr * 30f
            cv.drawLine(x(cx, R - 44 * k, deg), y(cy, R - 44 * k, deg), x(cx, R - 29 * k, deg), y(cy, R - 29 * k, deg), p)
        }
        p.strokeCap = Paint.Cap.BUTT

        val now = Calendar.getInstance()
        val dd = 74 * k
        // Upper dial: the day of the week and the date.
        well(cv, cx, cy - dd, k)
        text.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        text.textSize = 12 * k; text.color = PINK
        cv.drawText(WEEK[now.get(Calendar.DAY_OF_WEEK) - 1], cx, cy - dd - 6 * k, text)
        text.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        text.textSize = 26 * k; text.color = WHITE
        cv.drawText(now.get(Calendar.DAY_OF_MONTH).toString(), cx, cy - dd + 20 * k, text)
        // Lower dial: the battery, a thin green ring.
        val b = battery()
        well(cv, cx, cy + dd, k)
        val rr = 39 * k
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f * k
        p.color = Color.argb(46, Color.red(GREEN), Color.green(GREEN), Color.blue(GREEN))
        cv.drawCircle(cx, cy + dd, rr, p)
        if (b > 0) {
            p.shader = LinearGradient(cx - rr, cy + dd + rr, cx + rr, cy + dd - rr, 0xFF30D158.toInt(), 0xFFB8F75A.toInt(), Shader.TileMode.CLAMP)
            p.strokeCap = Paint.Cap.ROUND
            cv.drawArc(cx - rr, cy + dd - rr, cx + rr, cy + dd + rr, -90f, 360f * b / 100, false, p)
            p.shader = null; p.strokeCap = Paint.Cap.BUTT
        }
        text.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        text.textSize = 19 * k; text.color = WHITE
        cv.drawText(if (b >= 0) "$b" else "–", cx, cy + dd + 7 * k, text)
        text.textSize = 10 * k; text.color = GREEN
        cv.drawText("电量", cx, cy + dd + 30 * k, text)

        // The hands.
        val hr = now.get(Calendar.HOUR) + now.get(Calendar.MINUTE) / 60f
        val mn = now.get(Calendar.MINUTE) + now.get(Calendar.SECOND) / 60f
        val sc = now.get(Calendar.SECOND).toFloat()
        hand(cv, cx, cy, hr * 30, 96 * k, 9 * k, k)
        hand(cv, cx, cy, mn * 6, 140 * k, 8 * k, k)
        cv.save()
        cv.rotate(sc * 6, cx, cy)
        p.style = Paint.Style.STROKE; p.color = ORANGE; p.strokeWidth = 1.6f * k; p.strokeCap = Paint.Cap.ROUND
        cv.drawLine(cx, cy + 30 * k, cx, cy - 150 * k, p)
        p.style = Paint.Style.FILL
        cv.drawRoundRect(cx - 2.2f * k, cy + 10 * k, cx + 2.2f * k, cy + 32 * k, 2.2f * k, 2.2f * k, p)
        cv.restore()
        p.strokeCap = Paint.Cap.BUTT
        p.style = Paint.Style.FILL
        p.color = WHITE; cv.drawCircle(cx, cy, 6 * k, p)
        p.color = ORANGE; cv.drawCircle(cx, cy, 3.4f * k, p)
        p.color = Color.BLACK; cv.drawCircle(cx, cy, 1.2f * k, p)
    }

    /** A small dial sunk into the face: dark at its top edge, lit at the bottom, fine rings inside. */
    private fun well(cv: Canvas, cx: Float, cy: Float, k: Float) {
        val r = 44 * k
        p.style = Paint.Style.STROKE; p.strokeWidth = 3 * k
        p.shader = LinearGradient(cx, cy - r, cx, cy + r, 0xE6000000.toInt(), 0xCC4A4A50.toInt(), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r + 1.5f * k, p)
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy - r * 0.24f, r * 1.24f, intArrayOf(0xFF050506.toInt(), 0xFF0B0B0D.toInt(), 0xFF18181B.toInt()), floatArrayOf(0f, 0.8f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r, p)
        p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 0.8f * k; p.color = Color.argb(6, 255, 255, 255)
        var rr = 6 * k
        while (rr < r) { cv.drawCircle(cx, cy, rr, p); rr += 5 * k }
    }

    /** A hand: a thin neck from the centre, then a white outline round a dark core. */
    private fun hand(cv: Canvas, cx: Float, cy: Float, deg: Float, len: Float, wd: Float, k: Float) {
        val neck = 18 * k
        cv.save()
        cv.rotate(deg, cx, cy)
        p.style = Paint.Style.STROKE; p.color = WHITE; p.strokeWidth = 3 * k; p.strokeCap = Paint.Cap.ROUND
        cv.drawLine(cx, cy, cx, cy - neck, p)
        p.strokeCap = Paint.Cap.BUTT
        p.style = Paint.Style.FILL
        p.color = Color.BLACK
        cv.drawRoundRect(cx - wd / 2 - k, cy - len - k, cx + wd / 2 + k, cy - neck + 3 * k, wd / 2 + k, wd / 2 + k, p)
        p.color = WHITE
        cv.drawRoundRect(cx - wd / 2, cy - len, cx + wd / 2, cy - neck + 2 * k, wd / 2, wd / 2, p)
        p.color = 0xFF3A3A3C.toInt()
        val iw = wd - 4.4f * k
        cv.drawRoundRect(cx - iw / 2, cy - len + 4 * k, cx + iw / 2, cy - neck - 4 * k, iw / 2, iw / 2, p)
        cv.restore()
    }

    companion object {
        private val WEEK = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")
    }
}
