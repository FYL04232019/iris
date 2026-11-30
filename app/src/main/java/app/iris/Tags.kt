package app.iris

import android.app.Activity
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView

/** Tags as small light chips, each in its own colour; and the sheets to pick, rename and recolour them. */
object Tags {
    /** Light background, dark text of the same hue (Material 3's container / on-container pairs). */
    val PALETTE = listOf(
        0xFFD6E3FF to 0xFF0D3B7A, 0xFFCDEFD6 to 0xFF145A2E, 0xFFFFDCC2 to 0xFF7A3A00, 0xFFE9DDFF to 0xFF4A2C8A,
        0xFFFFDAD6 to 0xFF8C1D18, 0xFFC9F0EE to 0xFF0E5752, 0xFFFFF0B3 to 0xFF6B5200, 0xFFFFD8EC to 0xFF7D1F55,
        0xFFDDE1FF to 0xFF2A3478, 0xFFE3F1C0 to 0xFF3F5410, 0xFFF0DFD2 to 0xFF5D4030, 0xFFDCE4EC to 0xFF33475B,
    ).map { (bg, fg) -> bg.toInt() to fg.toInt() }

    fun colorsOf(tag: String) = PALETTE[(Nav.colors[tag] ?: 0).coerceIn(0, PALETTE.size - 1)]

    /** One tag (24dp high). [off]: shown greyed (not picked). */
    fun chip(c: Context, tag: String, off: Boolean = false, palette: Int? = null): TextView {
        val (bg, fg) = palette?.let { PALETTE[it] } ?: colorsOf(tag)
        return Ui.text(c, tag, 12f, if (off) Ui.MUTED else fg, bold = !off).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(Ui.dp(c, 10), 0, Ui.dp(c, 10), 0)
            background = Ui.round(c, if (off) Ui.FIELD else bg, 12)
            minHeight = Ui.dp(c, 24)
            minimumHeight = Ui.dp(c, 24)
        }
    }

    /**
     * Several tags as one capsule: each tag a segment in its own colour, joined, rounded only at the
     * two ends. Returns the capsule and its segments (each can take its own tap).
     */
    fun pill(c: Context, tags: List<String>): Pair<View, List<TextView>> {
        val r = Ui.dp(c, 13).toFloat()
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        val parts = tags.mapIndexed { i, t ->
            val (bg, fg) = colorsOf(t)
            Ui.text(c, t, 12f, fg, bold = true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(Ui.dp(c, if (i == 0) 12 else 9), 0, Ui.dp(c, if (i == tags.size - 1) 12 else 9), 0)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(bg)
                    val l = if (i == 0) r else 0f
                    val e = if (i == tags.size - 1) r else 0f
                    cornerRadii = floatArrayOf(l, l, e, e, e, e, l, l)
                }
            }.also { row.addView(it, LinearLayout.LayoutParams(-2, Ui.dp(c, 26))) }
        }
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
}
