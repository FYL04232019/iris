package app.iris

import android.app.Activity
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView

/** Tags as small slanted blocks, each in its own colour; and the sheets to pick, rename and recolour them. */
object Tags {
    /** Each colour as a gradient from a lighter hue (top left) to a deeper one (bottom right); white text on it. */
    val PALETTE = listOf(
        0xFF4F8DF7 to 0xFF2A4FD0, 0xFF2FC48B to 0xFF0E8A6A, 0xFFFFB13B to 0xFFF0581F, 0xFFB57BFF to 0xFF6A3FE0,
        0xFFFF6B6B to 0xFFD62F4B, 0xFF2CC6D4 to 0xFF137F9E, 0xFFFFC93B to 0xFFE58A00, 0xFFFF7EB6 to 0xFFD93A85,
        0xFF7C8CFF to 0xFF3F48C8, 0xFF9BD44A to 0xFF4E9A1E, 0xFFC99063 to 0xFF8A5532, 0xFF8AA0B8 to 0xFF4D6378,
    ).map { (a, b) -> a.toInt() to b.toInt() }

    fun colorsOf(tag: String) = PALETTE[(Nav.colors[tag] ?: 0).coerceIn(0, PALETTE.size - 1)]

    /** Extra bold where the phone has it (Android 9+), bold before. */
    fun heavy(): android.graphics.Typeface =
        if (android.os.Build.VERSION.SDK_INT >= 28) android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 800, false)
        else android.graphics.Typeface.DEFAULT_BOLD

    /**
     * A tag's shape: a block with both sides slanting (/), every corner rounded; filled with a
     * gradient, a faint light over its upper half. Also its outline, for the shadow under it.
     */
    class Badge(private val c1: Int, private val c2: Int, private val slant: Float, private val radius: Float, private val shine: Boolean = true) :
        android.graphics.drawable.Drawable() {
        private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val light = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val path = android.graphics.Path()

        override fun onBoundsChange(b: android.graphics.Rect) {
            val w = b.width().toFloat(); val h = b.height().toFloat()
            val x = b.left.toFloat(); val y = b.top.toFloat()
            path.reset()
            Shapes.rounded(path, listOf(x + slant to y, x + w to y, x + w - slant to y + h, x to y + h), radius)
            fill.shader = android.graphics.LinearGradient(x, y, x + w, y + h, c1, c2, android.graphics.Shader.TileMode.CLAMP)
            light.shader = android.graphics.LinearGradient(0f, y, 0f, y + h * 0.55f, 0x47FFFFFF, 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP)
        }

        override fun draw(canvas: android.graphics.Canvas) {
            canvas.drawPath(path, fill)
            if (shine) canvas.drawPath(path, light)
        }

        override fun getOutline(outline: android.graphics.Outline) {
            if (android.os.Build.VERSION.SDK_INT >= 30) outline.setPath(path)
            else @Suppress("DEPRECATION") outline.setConvexPath(path)
        }

        override fun setAlpha(alpha: Int) { fill.alpha = alpha }
        override fun setColorFilter(cf: android.graphics.ColorFilter?) { fill.colorFilter = cf }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** One tag (30dp high). [off]: shown grey (not picked). */
    fun chip(c: Context, tag: String, off: Boolean = false, palette: Int? = null): TextView {
        val (c1, c2) = palette?.let { PALETTE[it] } ?: colorsOf(tag)
        val slant = Ui.dp(c, 7).toFloat()
        return Ui.text(c, tag, 14f, if (off) Ui.MUTED else android.graphics.Color.WHITE).apply {
            typeface = heavy()
            gravity = Gravity.CENTER
            maxLines = 1
            includeFontPadding = false
            setPadding(Ui.dp(c, 12) + slant.toInt() / 2, 0, Ui.dp(c, 12) + slant.toInt() / 2, 0)
            height = Ui.dp(c, 30)
            background = if (off) Badge(0xFFE3E8EE.toInt(), 0xFFD5DCE4.toInt(), slant, Ui.dp(c, 9).toFloat(), shine = false)
            else Badge(c1, c2, slant, Ui.dp(c, 9).toFloat())
            if (!off) {
                setShadowLayer(Ui.dp(c, 1).toFloat(), 0f, Ui.dp(c, 1).toFloat() / 2, 0x40000000)
                elevation = Ui.dp(c, 2).toFloat()
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            }
        }
    }

    /**
     * Several tags in a row (wrapping when long), each its own block. Returns the row and the
     * blocks (each can take its own tap).
     */
    fun pill(c: Context, tags: List<String>): Pair<View, List<TextView>> {
        val row = Flow(c, Ui.dp(c, 5)).apply {
            // Room for the shadows.
            setPadding(Ui.dp(c, 1), Ui.dp(c, 1), Ui.dp(c, 2), Ui.dp(c, 3))
            clipToPadding = false
            clipChildren = false
        }
        val parts = tags.map { t -> chip(c, t).also { row.addView(it) } }
        return row to parts
    }

    /** Children left to right, on to the next line when full. */
    class Flow(c: Context, private val gap: Int = Ui.dp(c, 6)) : ViewGroup(c) {
        override fun onMeasure(w: Int, h: Int) {
            val max = MeasureSpec.getSize(w) - paddingLeft - paddingRight
            var x = 0; var y = 0; var line = 0
            for (i in 0 until childCount) {
                val v = getChildAt(i)
                if (v.visibility == View.GONE) continue
                v.measure(MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                if (x > 0 && x + v.measuredWidth > max) { x = 0; y += line + gap; line = 0 }
                x += v.measuredWidth + gap
                line = maxOf(line, v.measuredHeight)
            }
            setMeasuredDimension(MeasureSpec.getSize(w), y + line + paddingTop + paddingBottom)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val max = r - l - paddingLeft - paddingRight
            var x = 0; var y = 0; var line = 0
            for (i in 0 until childCount) {
                val v = getChildAt(i)
                if (v.visibility == View.GONE) continue
                if (x > 0 && x + v.measuredWidth > max) { x = 0; y += line + gap; line = 0 }
                v.layout(paddingLeft + x, paddingTop + y, paddingLeft + x + v.measuredWidth, paddingTop + y + v.measuredHeight)
                x += v.measuredWidth + gap
                line = maxOf(line, v.measuredHeight)
            }
        }
    }

    /**
     * Picking a site's tags in a sheet: the picked ones first, in the order picked (tap: take it off);
     * then the others (tap: add it); and a box for a new one. Returns a getter for the picked tags.
     */
    fun picker(s: Sheet, start: List<String>): () -> List<String> {
        val a = s.a
        val picked = start.toMutableList()
        val extra = mutableListOf<String>()
        val chosen = Flow(a)
        val others = Flow(a)
        val hint = Ui.text(a, "不选：放在最上面，没有标题", 12f, Ui.MUTED)
        fun paint() {
            chosen.removeAllViews(); others.removeAllViews()
            picked.forEach { t -> chosen.addView(chip(a, t, palette = Nav.colors[t] ?: nextFree(t)).apply { text = "$t ✕"; setOnClickListener { picked.remove(t); paint() } }) }
            hint.visibility = if (picked.isEmpty()) View.VISIBLE else View.GONE
            (Nav.tags + extra).distinct().filter { it !in picked }.forEach { t ->
                others.addView(chip(a, t, off = true).apply { setOnClickListener { picked += t; paint() } })
            }
            others.visibility = if (others.childCount == 0) View.GONE else View.VISIBLE
        }
        s.box.addView(hint, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 4) })
        s.box.addView(chosen, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 4) })
        s.box.addView(others, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 8) })
        val f = s.field("新标签，回车添加", "")
        f.imeOptions = EditorInfo.IME_ACTION_DONE
        f.setOnEditorActionListener { _, _, _ ->
            Nav.split(f.text.toString()).forEach { t -> if (t !in picked) picked += t; if (t !in Nav.tags && t !in extra) extra += t }
            f.setText("")
            paint()
            true
        }
        paint()
        return {
            // What is still in the box counts too.
            Nav.split(f.text.toString()).forEach { t -> if (t !in picked) picked += t }
            picked.toList()
        }
    }

    /** A new tag's colour before it is saved: as it will get it. */
    private fun nextFree(t: String): Int {
        val taken = Nav.colors.values.toSet()
        return (0 until PALETTE.size).firstOrNull { it !in taken } ?: 0
    }

    /** One tag's sheet: rename it, recolour it, take it off every site. [done]: after a change. */
    fun edit(a: Activity, tag: String, done: () -> Unit) {
        val n = Nav.sites.count { tag in it.tags }
        val s = Sheet(a, tag)
        s.note("$n 个站点用着它。改名、换色对所有站点一起生效。")
        s.label("名称")
        val name = s.field("名称", tag)
        s.label("颜色")
        val dots = Flow(a)
        PALETTE.indices.forEach { i ->
            dots.addView(chip(a, tag, palette = i).apply {
                if (i == Nav.colors[tag]) text = "✓ $tag"
                setOnClickListener { Nav.colors[tag] = i; Nav.save(a); s.close(); done() }
            })
        }
        s.box.addView(dots, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 4); bottomMargin = Ui.dp(a, 8) })
        s.label("截图遮挡（标了它：它和带它的站点都遮）")
        s.choose(listOf("不标记", "标为隐私"), if (tag in Nav.secret) 1 else 0) { i ->
            if (i == 1) Nav.secret += tag else Nav.secret -= tag
            Nav.save(a); done()
        }
        s.buttons(
            "取消" to { true },
            "保存" to {
                Nav.rename(tag, name.text.toString())
                Nav.save(a); done(); true
            },
            left = "删除" to {
                Sheet.ask(a, "删除标签「$tag」", "只从站点上去掉这个标签，站点还在。", "删除") { Nav.drop(tag); Nav.save(a); done() }
            },
        )
        s.show()
    }

    /** ⋯ → 标签管理: every tag; tap one for its sheet. */
    fun manage(a: Activity, done: () -> Unit) {
        val s = Sheet(a, "标签管理")
        if (Nav.tags.isEmpty()) s.note("还没有标签。添加或编辑站点时可以给它加标签。")
        else s.note("点一个标签：改名、换色、删除。")
        val all = Flow(a)
        Nav.tags.forEach { t -> all.addView(chip(a, t).apply { setOnClickListener { s.close(); edit(a, t, done) } }) }
        s.box.addView(all, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 4); bottomMargin = Ui.dp(a, 8) })
        if (Nav.order != null) s.row("版块按标签重新排序") { Nav.order = null; Nav.save(a); done() }
        s.show()
    }

    /**
     * A block's site count: a ring open at the upper right with the app icon's star in the opening,
     * its points rounded as the ring's ends, in the colour of the block's last tag, the number inside.
     * [light]: on a light background (dark number); else a white number, the ring and number with a soft shadow.
     */
    class Count(private val c: Context, private val n: Int, private val c1: Int, private val c2: Int, private val light: Boolean) :
        android.graphics.drawable.Drawable() {
        private val ring = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND
        }
        private val star = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL_AND_STROKE; strokeJoin = android.graphics.Paint.Join.ROUND
        }
        private val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER; typeface = heavy()
        }

        override fun draw(cv: android.graphics.Canvas) {
            val b = bounds
            // Drawn 52 units square (the app icon's 108 canvas from 28 to 80).
            val u = minOf(b.width(), b.height()) / 52f
            val ox = b.exactCenterX() - 26 * u; val oy = b.exactCenterY() - 26 * u
            fun X(v: Float) = ox + (v - 28) * u
            fun Y(v: Float) = oy + (v - 28) * u
            val shader = android.graphics.LinearGradient(0f, Y(30f), 0f, Y(78f), c1, c2, android.graphics.Shader.TileMode.CLAMP)
            val shadow = if (light) 0 else 0x73000000
            ring.shader = shader; star.shader = shader
            ring.strokeWidth = 7.5f * u
            if (shadow != 0) { ring.setShadowLayer(1.5f * u, 0f, 1f * u, shadow); star.setShadowLayer(1.5f * u, 0f, 1f * u, shadow) }
            cv.drawArc(X(33f), Y(33f), X(75f), Y(75f), -9f, 288f, false, ring)
            // A slim star, and a round line about it that rounds its points: 8.85 from the middle to each.
            val x = 70.7f; val y = 37.3f; val r = 7.75f; val k = 1.43f
            star.strokeWidth = 2.2f * u
            cv.drawPath(android.graphics.Path().apply {
                moveTo(X(x), Y(y - r))
                quadTo(X(x + k), Y(y - k), X(x + r), Y(y))
                quadTo(X(x + k), Y(y + k), X(x), Y(y + r))
                quadTo(X(x - k), Y(y + k), X(x - r), Y(y))
                quadTo(X(x - k), Y(y - k), X(x), Y(y - r))
                close()
            }, star)
            val s = if (n > 99) "99+" else n.toString()
            text.textSize = (when (s.length) { 1 -> 20f; 2 -> 17f; else -> 12f }) * u
            text.color = if (light) Ui.FG else android.graphics.Color.WHITE
            if (!light) text.setShadowLayer(1.2f * u, 0f, 0.8f * u, 0x99000000.toInt())
            cv.drawText(s, X(54f), Y(54f) - (text.descent() + text.ascent()) / 2, text)
        }

        override fun setAlpha(alpha: Int) { ring.alpha = alpha; star.alpha = alpha; text.alpha = alpha }
        override fun setColorFilter(cf: android.graphics.ColorFilter?) { ring.colorFilter = cf; star.colorFilter = cf; text.colorFilter = cf }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }
}
