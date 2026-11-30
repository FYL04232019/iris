package app.iris

import android.graphics.Path
import kotlin.math.hypot
import kotlin.math.min

/** Shapes drawn by hand. */
object Shapes {
    /** A polygon (clockwise points) with every corner rounded by [radius] (less where an edge is short). */
    fun rounded(path: Path, pts: List<Pair<Float, Float>>, radius: Float) {
        val n = pts.size
        val k = 0.55f
        for (i in 0 until n) {
            val (px, py) = pts[i]
            val (ax, ay) = pts[(i + n - 1) % n]
            val (bx, by) = pts[(i + 1) % n]
            val la = hypot(ax - px, ay - py); val lb = hypot(bx - px, by - py)
            val r = min(radius, min(la, lb) / 2)
            val uax = (ax - px) / la; val uay = (ay - py) / la
            val ubx = (bx - px) / lb; val uby = (by - py) / lb
            val sx = px + uax * r; val sy = py + uay * r
            val ex = px + ubx * r; val ey = py + uby * r
            if (i == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
            path.cubicTo(sx - uax * r * k, sy - uay * r * k, ex - ubx * r * k, ey - uby * r * k, ex, ey)
        }
        path.close()
    }
}
