package app.iris

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 首屏宠物 (外观 → 首屏 → 宠物): the time, big, hours over minutes in white, and under it a line cat
 * on black. The cat blinks, sways its tail, now and then walks a few steps or lies down; a tap and
 * it hops, its ears twitch and its pupils go round (the second tap is the home page: [DialView]).
 * Laid out on a 390 × 844 screen and scaled to the real one.
 */
class Pet {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val digits = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
        typeface = if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.SANS_SERIF, 600, false)
        else Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = -0.034f
        fontFeatureSettings = "tnum"
    }
    private val oval = RectF()

    /** Drawn once, for a card's picture: no blink, no sway. */
    var still = false

    // ---- What the cat is doing (times are SystemClock.uptimeMillis()) ----
    private var nextAct = 0L
    private var loafFrom = 0f; private var loafTo = 0f; private var loafAt = 0L
    private var xFrom = 0f; private var xTo = 0f; private var walkAt = -1L
    private var reactAt = -1L
    private var pupilFrom = 1f; private var pupilTo = 1f; private var pupilAt = 0L

    val reacting get() = reactAt >= 0 && SystemClock.uptimeMillis() - reactAt < REACT

    /** A tap: the cat hops and looks (it sits up first if it was lying down). */
    fun react() {
        val t = SystemClock.uptimeMillis()
        reactAt = t
        setLoaf(t, 0f)
        setPupil(t, 2.6f)
        nextAct = t + REACT + ACT
    }

    private fun loaf(t: Long) = ease(loafFrom, loafTo, t - loafAt, 600)
    private fun setLoaf(t: Long, to: Float) { loafFrom = loaf(t); loafTo = to; loafAt = t }
    private fun pupil(t: Long) = ease(pupilFrom, pupilTo, t - pupilAt, 600)
    private fun setPupil(t: Long, to: Float) { pupilFrom = pupil(t); pupilTo = to; pupilAt = t }
    private fun walking(t: Long) = walkAt >= 0 && t - walkAt < WALK
    private fun x(t: Long) = if (walkAt < 0) xTo else xFrom + (xTo - xFrom) * ((t - walkAt) / WALK.toFloat()).coerceIn(0f, 1f)

    /** Every few seconds: walk somewhere, lie down, get up, or just sit. */
    private fun act(t: Long) {
        if (nextAct == 0L) { nextAct = t + ACT; return }
        if (t < nextAct) return
        nextAct = t + ACT
        if (reactAt >= 0 && t - reactAt < REACT) return
        if (walking(t)) return
        if (reactAt >= 0 && pupilTo != 1f) setPupil(t, 1f)
        if (loafTo > 0.5f) { setLoaf(t, 0f); return }
        val r = Math.random()
        if (r < 0.55) {
            val now = x(t)
            var nx = (Math.random() * 140 - 70).toFloat()
            if (abs(nx - now) < 40) nx = if (now > 0) -60f else 60f
            xFrom = now; xTo = nx; walkAt = t
        } else if (r < 0.8) setLoaf(t, 1f)
    }

    fun draw(cv: Canvas, w: Float, h: Float) {
        cur = cv
        val t = SystemClock.uptimeMillis()
        if (!still) act(t)
        if (reactAt >= 0 && t - reactAt >= REACT && pupilTo != 1f) setPupil(t, 1f)
        cv.drawColor(Color.BLACK)
        val u = min(w / 390f, h / 844f)

        // The time: hours over minutes.
        val now = Calendar.getInstance()
        var hr = now.get(Calendar.HOUR_OF_DAY)
        if (!h24) { hr %= 12; if (hr == 0) hr = 12 }
        digits.textSize = 176 * u
        val fm = digits.fontMetrics
        val lh = 176 * u * 0.88f
        val top = h * 96 / 844
        fun digitLine(s: String, y0: Float) = cv.drawText(s, w / 2, y0 + (lh - (fm.descent - fm.ascent)) / 2 - fm.ascent, digits)
        digitLine("%02d".format(hr), top)
        digitLine("%02d".format(now.get(Calendar.MINUTE)), top + lh)

        // The cat: drawn in its own 200 × 220 box, 220 wide on the 390 screen.
        val loaf = loaf(t)
        val walk = walking(t)
        var dy = 0f
        if (walk) dy -= 4 * sin(PI.toFloat() * ((t - walkAt) % 450) / 450f).let { it * it }
        val sinceReact = if (reactAt >= 0) t - reactAt else Long.MAX_VALUE
        if (sinceReact < 500) { val q = sinceReact / 500f; dy -= 26 * (if (q < 0.4f) q / 0.4f else (1 - q) / 0.6f) }
        val s = 1.1f * u
        cv.save()
        cv.translate((w - 220 * u) / 2 + x(t) * u, h * 470 / 844 + dy * u)
        cv.scale(s, s)

        // Tail (gone while lying down: wrapped in front instead).
        val tail = when {
            still -> 0f
            sinceReact < 1500 -> -14 * (1 - cos(2 * PI.toFloat() * (sinceReact % 500) / 500f)) / 2
            else -> -14 * (1 - cos(2 * PI.toFloat() * (t % 3200) / 3200f)) / 2
        }
        cv.save(); cv.rotate(tail, 138f, 196f); line(TAIL, 1 - loaf); cv.restore()
        shape(SIT, 1 - loaf)
        shape(LOAF, loaf)
        line(LOAF_TAIL, loaf)
        // Feet, stepping while it walks.
        if (loaf < 1f) {
            val fl = if (walk) step(t - walkAt) else 0f
            val fr = if (walk) step(t - walkAt - 220) else 0f
            ellipse(84f, 202f + fl, 13f, 6f, 1 - loaf)
            ellipse(116f, 202f + fr, 13f, 6f, 1 - loaf)
        }
        // Head (lower while lying down).
        cv.save()
        cv.translate(0f, 20 * loaf)
        val ear = if (sinceReact < 800) 12 * sin(PI.toFloat() * (sinceReact % 400) / 400f) else 0f
        cv.save(); cv.rotate(-ear, 70f, 60f); shape(EAR_L, 1f); cv.restore()
        cv.save(); cv.rotate(ear, 130f, 60f); shape(EAR_R, 1f); cv.restore()
        ellipse(100f, 80f, 46f, 38f, 1f)
        // Eyes: orange, slit pupils; half shut while lying down; a blink now and then.
        cv.save()
        cv.scale(1f, (1 - 0.55f * loaf) * (if (still) 1f else blink(t)), 100f, 78f)
        p.style = Paint.Style.FILL
        p.color = ORANGE
        oval.set(69f, 68f, 93f, 88f); cv.drawOval(oval, p)
        oval.set(107f, 68f, 131f, 88f); cv.drawOval(oval, p)
        p.color = Color.BLACK
        val pw = 2.4f * pupil(t)
        oval.set(81 - pw, 69.5f, 81 + pw, 86.5f); cv.drawOval(oval, p)
        oval.set(119 - pw, 69.5f, 119 + pw, 86.5f); cv.drawOval(oval, p)
        cv.restore()
        shape(NOSE, 1f, 3f)
        line(MOUTH, 1f, 3f)
        line(WHISKERS, 1f, 2f, GREY)
        cv.restore()
        cv.restore()
    }

    /** Hours in 12 or 24, as the phone is set. */
    var h24 = true

    private fun Canvas.fillThenStroke(path: Path, a: Float, sw: Float) {
        if (a <= 0f) return
        p.style = Paint.Style.FILL; p.color = Color.BLACK; p.alpha = (255 * a).toInt(); drawPath(path, p)
        p.style = Paint.Style.STROKE; p.color = WHITE; p.alpha = (255 * a).toInt(); p.strokeWidth = sw; drawPath(path, p)
    }

    private fun shape(path: Path, a: Float, sw: Float = 4f) = cur.fillThenStroke(path, a, sw)
    private fun line(path: Path, a: Float, sw: Float = 4f, col: Int = WHITE) {
        if (a <= 0f) return
        p.style = Paint.Style.STROKE; p.color = col; p.alpha = (255 * a).toInt(); p.strokeWidth = sw
        cur.drawPath(path, p)
    }
    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float, a: Float) {
        if (a <= 0f) return
        tmp.reset(); tmp.addOval(cx - rx, cy - ry, cx + rx, cy + ry, Path.Direction.CW)
        cur.fillThenStroke(tmp, a, 4f)
    }
    /** The canvas being drawn on (set by [draw]). */
    private lateinit var cur: Canvas
    private val tmp = Path()

    companion object {
        private const val WHITE = 0xFFF5F5F5.toInt()
        private const val GREY = 0xFF9A9A9A.toInt()
        private const val ORANGE = 0xFFFF9F0A.toInt()
        private const val ACT = 4200L
        private const val WALK = 1800L
        private const val REACT = 2600L

        private fun ease(a: Float, b: Float, dt: Long, dur: Long): Float {
            val q = (dt / dur.toFloat()).coerceIn(0f, 1f)
            return a + (b - a) * (q * q * (3 - 2 * q))
        }

        /** A foot's lift, every 450 ms. */
        private fun step(dt: Long): Float = if (dt < 0) 0f else -6 * sin(PI.toFloat() * (dt % 450) / 450f)

        /** Shut twice, quickly, at the end of every 5.5 s. */
        private fun blink(t: Long): Float {
            val q = (t % 5500) / 5500f
            val k = floatArrayOf(0.90f, 1f, 0.92f, 0.08f, 0.94f, 1f, 0.96f, 0.08f, 1f, 1f)
            if (q < 0.90f) return 1f
            var i = 0
            while (i + 3 < k.size && q > k[i + 2]) i += 2
            val f = (q - k[i]) / (k[i + 2] - k[i])
            return k[i + 1] + (k[i + 3] - k[i + 1]) * f
        }

        private val TAIL = Path().apply { moveTo(136f, 196f); cubicTo(176f, 196f, 188f, 152f, 172f, 124f); cubicTo(164f, 110f, 150f, 114f, 154f, 128f) }
        private val SIT = Path().apply { moveTo(70f, 116f); cubicTo(50f, 148f, 50f, 190f, 62f, 202f); lineTo(138f, 202f); cubicTo(150f, 190f, 150f, 148f, 130f, 116f) }
        private val LOAF = Path().apply { moveTo(58f, 120f); cubicTo(28f, 140f, 30f, 204f, 62f, 204f); lineTo(138f, 204f); cubicTo(170f, 204f, 172f, 140f, 142f, 120f) }
        private val LOAF_TAIL = Path().apply { moveTo(150f, 196f); cubicTo(130f, 212f, 84f, 212f, 64f, 200f) }
        private val EAR_L = Path().apply { moveTo(64f, 70f); lineTo(62f, 22f); lineTo(96f, 46f); close() }
        private val EAR_R = Path().apply { moveTo(136f, 70f); lineTo(138f, 22f); lineTo(104f, 46f); close() }
        private val NOSE = Path().apply { moveTo(95f, 94f); lineTo(105f, 94f); lineTo(100f, 99f); close() }
        private val MOUTH = Path().apply { moveTo(100f, 99f); quadTo(96f, 106f, 90f, 103f); moveTo(100f, 99f); quadTo(104f, 106f, 110f, 103f) }
        private val WHISKERS = Path().apply {
            moveTo(70f, 92f); lineTo(38f, 84f); moveTo(70f, 97f); lineTo(37f, 97f); moveTo(70f, 102f); lineTo(40f, 110f)
            moveTo(130f, 92f); lineTo(162f, 84f); moveTo(130f, 97f); lineTo(163f, 97f); moveTo(130f, 102f); lineTo(160f, 110f)
        }
    }
}
