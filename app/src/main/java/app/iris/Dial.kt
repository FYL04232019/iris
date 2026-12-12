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
 * 首屏 (外观 → 首屏): a watch face (or 宠物: [Pet]) over the whole screen when Iris starts, the first card (left of
 * the home page). It moves as every page does: a swipe along the bottom, to the next card or the
 * cards. A tap on it is the one shortcut: straight to the home page. The face: black, minute ticks, 12/3/6/9, the
 * day and date in orange, white hands and a ticking orange second hand. Nothing else.
 */
class DialView(c: Context, face: String = Look.face(c), private val done: () -> Unit) : View(c) {
    /** 宠物 (the time and a cat) in place of the watch face. */
    private val pet = if (face == Look.FACE_PET) Pet().apply { h24 = android.text.format.DateFormat.is24HourFormat(c) } else null

    private val d = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val tick = Runnable { invalidate(); next() }

    private val WHITE = 0xFFF5F5F7.toInt()
    private val ORANGE = 0xFFFF9F0A.toInt()

    init {
        isClickable = true
        contentDescription = if (pet != null) "宠物" else "表盘"
        setOnClickListener { hide() } // for accessibility services; touches go through onTouchEvent
    }

    private fun next() {
        removeCallbacks(tick)
        if (isAttachedToWindow && visibility == VISIBLE) postDelayed(tick, 1000 - System.currentTimeMillis() % 1000)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); next() }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

    private fun hide() {
        isClickable = false
        animate().alpha(0f).setDuration(180).withEndAction { gone() }.start()
    }

    /** At once, no fade (the cards have taken its place). */
    private fun dismissNow() {
        isClickable = false
        gone()
    }

    private fun gone() {
        visibility = GONE
        removeCallbacks(tick)
        (parent as? android.view.ViewGroup)?.removeView(this)
        done()
    }

    /** In from the left (it is the page left of the home page). */
    fun slideIn() {
        post {
            translationX = -width.toFloat()
            animate().translationX(0f).setDuration(220).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
    }

    // ---- Touches: a tap goes to the home page; a swipe along the bottom brings the cards up, as on
    // every other page (the same strip, the same cards). Nothing else.
    private var x0 = 0f
    private var y0 = 0f
    /** The cards: set by the home page. */
    var strip: BottomEdge.Slide? = null
    /** The bottom strip's height (the toolbar's, as on the other pages). */
    var stripHeight = 0
    private var inStrip = false
    private var striping = false
    private var moved = false
    private var tracker: android.view.VelocityTracker? = null
    private val slop = android.view.ViewConfiguration.get(c).scaledTouchSlop

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        if (!isClickable) return true
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                x0 = e.rawX; y0 = e.rawY; striping = false; moved = false
                tracker?.recycle(); tracker = android.view.VelocityTracker.obtain().also { it.addMovement(e) }
                val nav = rootWindowInsets?.getInsets(android.view.WindowInsets.Type.navigationBars())?.bottom ?: 0
                val bottom = height - nav
                inStrip = strip != null && e.y <= bottom && e.y >= bottom - stripHeight
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(e)
                val dx = e.rawX - x0; val dy = e.rawY - y0
                if (Math.abs(dx) > slop || Math.abs(dy) > slop) moved = true
                if (inStrip && !striping && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) {
                    striping = true
                    strip?.start()
                    alpha = 0f
                }
                if (striping) strip?.move(dx)
            }
            android.view.MotionEvent.ACTION_UP -> {
                val t = tracker; tracker = null
                if (striping) {
                    t?.addMovement(e); t?.computeCurrentVelocity(1000)
                    val vx = t?.xVelocity ?: 0f
                    t?.recycle()
                    striping = false
                    strip?.end(e.rawX - x0, vx)
                    dismissNow()
                    return true
                }
                t?.recycle()
                if (!moved) {
                    // 宠物: the first tap is for the cat; the next one, the home page.
                    val pt = pet
                    if (pt != null && !pt.reacting) { pt.react(); invalidate() } else hide()
                }
            }
            android.view.MotionEvent.ACTION_CANCEL -> {
                tracker?.recycle(); tracker = null
                if (striping) { striping = false; strip?.end(0f, 0f); dismissNow() }
            }
        }
        return true
    }

    /** A point [r] from the centre at [deg] (0 = 12 o'clock, clockwise). */
    private fun x(cx: Float, r: Float, deg: Float) = cx + r * sin(Math.toRadians(deg.toDouble())).toFloat()
    private fun y(cy: Float, r: Float, deg: Float) = cy - r * cos(Math.toRadians(deg.toDouble())).toFloat()

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        pet?.let {
            it.draw(cv, w, h)
            if (isAttachedToWindow && visibility == VISIBLE) postInvalidateOnAnimation()
            return
        }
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
        /** Asked for from a tab's cards: the home page shows it when it comes up. */
        var pending = false

        /** How it looks now, at half the size of [w] × [h]: the picture on its card. */
        fun picture(c: Context, w: Int, h: Int, face: String = Look.face(c)): android.graphics.Bitmap? {
            if (w <= 0 || h <= 0) return null
            val v = DialView(c, face) {}
            v.pet?.still = true
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, h)
            val b = android.graphics.Bitmap.createBitmap(w / 2, h / 2, android.graphics.Bitmap.Config.ARGB_8888)
            val cv = Canvas(b)
            cv.scale(0.5f, 0.5f)
            v.draw(cv)
            return b
        }

        private val WEEK = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")
    }
}
