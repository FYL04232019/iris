package app.iris

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/**
 * The status bar's colour in app mode (外观 → 状态栏): where it is taken from, in the user's order
 * (默认), and exceptions by site (例外: a domain, * for anything, and one way). The page's script
 * (iris.js) takes the colour; the app tells it the plan for the page's address.
 */
object BarColor {
    const val THEME = "theme"    // the site's <meta name="theme-color">
    const val HEADER = "header"  // the site's own bar pinned right under the status bar
    const val BODY = "body"      // <body>'s background, else <html>'s
    const val SHOT = "shot"      // the screen just under the status bar, once the page has loaded
    const val FIXED = "fixed"    // a colour of the user's
    val ALL = listOf(THEME, HEADER, BODY, SHOT, FIXED)
    val NAMES = mapOf(THEME to "主题色", HEADER to "顶栏", BODY to "网页背景", SHOT to "截图", FIXED to "固定色")

    class Rule(var pattern: String, var source: String, var color: Int)

    private fun prefs(c: Context) = c.getSharedPreferences("statusbar", Context.MODE_PRIVATE)

    fun order(c: Context): MutableList<String> {
        val saved = prefs(c).getString("order", null)?.split(',')?.filter { it in ALL }.orEmpty()
        return (saved + ALL.filter { it !in saved }).toMutableList()
    }
    fun setOrder(c: Context, o: List<String>) = prefs(c).edit().putString("order", o.joinToString(",")).apply()

    private val ON_AT_FIRST = setOf(THEME, HEADER, BODY)
    fun isOn(c: Context, k: String) = prefs(c).getBoolean("on.$k", k in ON_AT_FIRST)
    fun setOn(c: Context, k: String, on: Boolean) = prefs(c).edit().putBoolean("on.$k", on).apply()

    fun fixed(c: Context) = prefs(c).getInt("fixed", 0xFF2B4C7E.toInt())
    fun setFixed(c: Context, v: Int) = prefs(c).edit().putInt("fixed", v).apply()

    fun rules(c: Context): MutableList<Rule> = runCatching {
        val a = JSONArray(prefs(c).getString("rules", "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Rule(it.getString("p"), it.getString("s"), it.optInt("c", fixed(c))) } }
            .filter { it.source in ALL }.toMutableList()
    }.getOrDefault(mutableListOf())
    fun setRules(c: Context, r: List<Rule>) = prefs(c).edit().putString("rules",
        JSONArray().apply { r.forEach { put(JSONObject().put("p", it.pattern).put("s", it.source).put("c", it.color)) } }.toString()).apply()

    fun open(c: Context) = prefs(c).getBoolean("open", false)
    fun setOpen(c: Context, v: Boolean) = prefs(c).edit().putBoolean("open", v).apply()

    /** A domain pattern (* for anything) against a host, with or without its "www.". */
    fun matches(pattern: String, host: String): Boolean {
        val p = pattern.trim().lowercase().removePrefix("http://").removePrefix("https://").trimEnd('/')
        if (p.isEmpty()) return false
        val re = Regex("^" + p.split('*').joinToString(".*") { Regex.escape(it) } + "$")
        val h = host.lowercase()
        return re.matches(h) || re.matches(h.removePrefix("www."))
    }

    fun css(v: Int) = String.format("#%06X", v and 0xFFFFFF)

    /** For the page at [url]: the ways to try, in order, and the fixed colour. */
    fun plan(c: Context, url: String?): JSONObject {
        val host = runCatching { android.net.Uri.parse(url ?: "").host }.getOrNull().orEmpty()
        val rule = if (host.isEmpty()) null else rules(c).firstOrNull { matches(it.pattern, host) }
        return if (rule != null) JSONObject().put("sources", JSONArray().put(rule.source)).put("color", css(rule.color))
        else JSONObject().put("sources", JSONArray().apply { order(c).filter { isOn(c, it) }.forEach { put(it) } }).put("color", css(fixed(c)))
    }

    // ---- The sheet ----

    fun sheet(a: Activity) {
        val s = Sheet(a, "状态栏")
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        // Tall with many exceptions: it scrolls (at most most of the screen).
        val scroll = object : ScrollView(a) {
            override fun onMeasure(w: Int, h: Int) {
                val max = (a.resources.displayMetrics.heightPixels * 0.72f).toInt()
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.AT_MOST))
            }
        }
        scroll.addView(col)
        s.box.addView(scroll, LinearLayout.LayoutParams(-1, -2))

        fun label(t: String) = col.addView(Ui.text(a, t, 12f, Ui.MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 8); bottomMargin = Ui.dp(a, 2) })

        // 默认: every way, dragged into order, each on or off; 固定色 with its colour.
        label("默认")
        val defaults = Reorder(a) { keys -> setOrder(a, keys) }
        order(a).forEach { k ->
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; tag = k }
            val handle = Ico.view(a, R.drawable.ic_drag, Ui.MUTED, 20)
            row.addView(handle, LinearLayout.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 44)))
            row.addView(Ui.text(a, NAMES[k]!!, 15f, Ui.FG), LinearLayout.LayoutParams(0, -2, 1f))
            if (k == FIXED) {
                val dot = View(a)
                fun paintDot() { dot.background = swatch(a, fixed(a), false) }
                paintDot()
                dot.setOnClickListener { pickColor(a, fixed(a)) { v -> setFixed(a, v); paintDot() } }
                row.addView(dot, LinearLayout.LayoutParams(Ui.dp(a, 22), Ui.dp(a, 22)).apply { rightMargin = Ui.dp(a, 12) })
            }
            val sw = Sheet.Toggle(a, isOn(a, k))
            sw.setOnClickListener { sw.set(!sw.on); setOn(a, k, sw.on) }
            row.addView(sw, LinearLayout.LayoutParams(Ui.dp(a, 44), Ui.dp(a, 26)))
            defaults.add(row, handle, Ui.dp(a, 44))
        }
        col.addView(defaults, LinearLayout.LayoutParams(-1, -2))

        // 例外: folded by default (remembered); its count and an arrow on the right.
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Ui.ripple(a)
        }
        head.addView(Ui.text(a, "例外", 15f, Ui.FG), LinearLayout.LayoutParams(0, -2, 1f))
        val count = Ui.text(a, "", 13f, Ui.MUTED)
        head.addView(count, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = Ui.dp(a, 4) })
        val arrow = Ico.view(a, R.drawable.ic_expand, Ui.MUTED, 22)
        head.addView(arrow, LinearLayout.LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28)))
        col.addView(head, LinearLayout.LayoutParams(-1, Ui.dp(a, 44)).apply { topMargin = Ui.dp(a, 8) })
        val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(body, LinearLayout.LayoutParams(-1, -2))

        lateinit var paint: () -> Unit
        paint = {
            val rules = rules(a)
            count.text = "${rules.size} 条"
            val on = open(a)
            body.visibility = if (on) View.VISIBLE else View.GONE
            arrow.rotation = if (on) 180f else 0f
            body.removeAllViews()
            val list = Reorder(a) { idx ->
                val now = rules(a); setRules(a, idx.map { now[it.toInt()] }); paint()
            }
            rules.forEachIndexed { i, r ->
                val (row, handle) = ruleRow(a, r,
                    edit = { edit(a, r) { saved -> val now = rules(a); now[i] = saved; setRules(a, now); paint() } },
                    delete = { val now = rules(a); now.removeAt(i); setRules(a, now); paint() })
                row.tag = i.toString()
                list.add(row, handle, Ui.dp(a, 48))
            }
            body.addView(list, LinearLayout.LayoutParams(-1, -2))
            // ＋ 规则: a dashed box.
            val add = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = Ui.dp(a, 12).toFloat()
                    setStroke(Ui.dp(a, 1), Ui.MUTED, Ui.dp(a, 5).toFloat(), Ui.dp(a, 4).toFloat())
                }
                foreground = Ui.ripple(a)
                addView(Ico.view(a, R.drawable.ic_add, Ui.ACCENT, 20), LinearLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24)))
                addView(Ui.text(a, "规则", 14f, Ui.ACCENT))
                setOnClickListener { edit(a, null) { r -> val now = rules(a); now += r; setRules(a, now); paint() } }
            }
            body.addView(add, LinearLayout.LayoutParams(-1, Ui.dp(a, 40)).apply { topMargin = Ui.dp(a, 6); bottomMargin = Ui.dp(a, 4) })
        }
        head.setOnClickListener { setOpen(a, !open(a)); paint() }
        paint()
        s.show()
    }

    /** One exception: domain → way (a dot for a fixed colour). Tap: edit; swipe left: delete; the handle: drag. */
    private fun ruleRow(a: Activity, r: Rule, edit: () -> Unit, delete: () -> Unit): Pair<View, View> {
        val frame = FrameLayout(a)
        val red = FrameLayout(a).apply {
            background = Ui.round(a, Ui.DANGER, 12)
            addView(Ico.view(a, R.drawable.ic_delete, Color.WHITE, 22), FrameLayout.LayoutParams(Ui.dp(a, 56), -1, Gravity.END))
            visibility = View.INVISIBLE
        }
        frame.addView(red, FrameLayout.LayoutParams(-1, -1).apply { topMargin = Ui.dp(a, 3); bottomMargin = Ui.dp(a, 3) })
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Ui.round(a, Ui.FIELD, 12)
            setPadding(0, 0, Ui.dp(a, 12), 0)
        }
        val handle = Ico.view(a, R.drawable.ic_drag, Ui.MUTED, 20)
        row.addView(handle, LinearLayout.LayoutParams(Ui.dp(a, 32), -1))
        row.addView(Ui.text(a, r.pattern, 14f, Ui.FG).apply {
            typeface = android.graphics.Typeface.MONOSPACE; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Ico.view(a, R.drawable.ic_forward, Ui.MUTED, 16), LinearLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24)))
        if (r.source == FIXED) row.addView(View(a).apply { background = swatch(a, r.color, false) },
            LinearLayout.LayoutParams(Ui.dp(a, 14), Ui.dp(a, 14)).apply { leftMargin = Ui.dp(a, 4); rightMargin = Ui.dp(a, 4) })
        row.addView(Ui.text(a, NAMES[r.source]!!, 14f, Ui.ACCENT, bold = true))
        frame.addView(row, FrameLayout.LayoutParams(-1, -1).apply { topMargin = Ui.dp(a, 3); bottomMargin = Ui.dp(a, 3) })
        // Swipe left to delete; a tap edits.
        val slop = ViewConfiguration.get(a).scaledTouchSlop
        var x0 = 0f; var y0 = 0f; var sliding = false
        row.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; sliding = false; v.isPressed = true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - x0
                    if (!sliding && dx < -slop && Math.abs(dx) > Math.abs(e.rawY - y0)) {
                        sliding = true; v.isPressed = false; v.parent?.requestDisallowInterceptTouchEvent(true); red.visibility = View.VISIBLE
                    }
                    if (sliding) v.translationX = Math.min(0f, dx)
                    else if (Math.abs(e.rawY - y0) > slop) v.isPressed = false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    if (sliding) {
                        if (e.actionMasked == MotionEvent.ACTION_UP && v.translationX < -v.width * 0.35f)
                            v.animate().translationX(-v.width.toFloat()).setDuration(140).withEndAction { delete() }.start()
                        else v.animate().translationX(0f).setDuration(140).withEndAction { red.visibility = View.INVISIBLE }.start()
                    } else if (e.actionMasked == MotionEvent.ACTION_UP && Math.abs(e.rawX - x0) < slop && Math.abs(e.rawY - y0) < slop) edit()
                }
            }
            true
        }
        return frame to handle
    }

    /** 新规则 / 规则: a domain (* for anything) and one way; 固定色 shows the swatches. */
    private fun edit(a: Activity, old: Rule?, done: (Rule) -> Unit) {
        val s = Sheet(a, if (old == null) "新规则" else "规则")
        s.label("域名（* 代表任意）")
        val field = s.field("如 *.abc.com", old?.pattern.orEmpty(), uri = true)
        s.label("取色")
        var source = old?.source ?: HEADER
        var color = old?.color ?: fixed(a)
        val colours = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        s.choose(ALL.map { NAMES[it]!! }, ALL.indexOf(source)) { i ->
            source = ALL[i]; colours.visibility = if (source == FIXED) View.VISIBLE else View.GONE
        }
        s.box.addView(colours, LinearLayout.LayoutParams(-1, -2))
        colours.addView(Ui.text(a, "颜色", 12f, Ui.MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 6) })
        lateinit var paint: () -> Unit
        val dots = Tags.Flow(a, Ui.dp(a, 10)).apply { setPadding(Ui.dp(a, 3), Ui.dp(a, 6), Ui.dp(a, 3), Ui.dp(a, 6)); clipToPadding = false }
        colours.addView(dots, LinearLayout.LayoutParams(-1, -2))
        paint = {
            dots.removeAllViews()
            (Look.SWATCHES.toList() + listOf(color).filter { it !in Look.SWATCHES }).forEach { v ->
                dots.addView(View(a).apply { background = swatch(a, v, v == color); setOnClickListener { color = v; paint() } },
                    ViewGroup.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 32)))
            }
            dots.addView(Ico.view(a, R.drawable.ic_add, Ui.FG, 20).apply {
                background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Ui.FIELD) }
                setOnClickListener { pickColor(a, color) { v -> color = v; paint() } }
            }, ViewGroup.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 32)))
        }
        paint()
        colours.visibility = if (source == FIXED) View.VISIBLE else View.GONE
        s.buttons("取消" to { true }, "保存" to {
            val p = field.text.toString().trim()
            if (p.isEmpty()) { android.widget.Toast.makeText(a, "填一个域名", android.widget.Toast.LENGTH_SHORT).show(); false }
            else { done(Rule(p, source, color)); true }
        })
        s.show()
    }

    /** A round colour swatch; [on]: ringed in the accent colour. */
    private fun swatch(a: Context, v: Int, on: Boolean) = android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.OVAL
        setColor(v)
        if (on) setStroke(Ui.dp(a, 3), Ui.ACCENT) else setStroke(Ui.dp(a, 1), Ui.LINE)
    }

    /** A colour of one's own: the swatches, or #RRGGBB. */
    private fun pickColor(a: Activity, now: Int, done: (Int) -> Unit) {
        val s = Sheet(a, "颜色")
        val dots = Tags.Flow(a, Ui.dp(a, 10)).apply { setPadding(Ui.dp(a, 3), Ui.dp(a, 6), Ui.dp(a, 3), Ui.dp(a, 6)); clipToPadding = false }
        Look.SWATCHES.forEach { v ->
            dots.addView(View(a).apply { background = swatch(a, v, v == now); setOnClickListener { done(v); s.close() } },
                ViewGroup.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 32)))
        }
        s.box.addView(dots, LinearLayout.LayoutParams(-1, -2))
        val hex = s.field("#RRGGBB", css(now))
        s.buttons("取消" to { true }, "确定" to {
            val v = runCatching { Color.parseColor(hex.text.toString().trim().let { if (it.startsWith("#")) it else "#$it" }) }.getOrNull()
            if (v == null) { android.widget.Toast.makeText(a, "颜色写成 #RRGGBB", android.widget.Toast.LENGTH_SHORT).show(); false }
            else { done(v or 0xFF000000.toInt()); true }
        })
        s.show()
    }

    /**
     * Rows of one height, each with a handle: dragging a handle moves its row (the others make way);
     * let go, [moved] is told the rows' tags in their new order.
     */
    class Reorder(c: Context, private val moved: (List<String>) -> Unit) : LinearLayout(c) {
        private var rowH = 0
        init { orientation = VERTICAL }

        fun add(row: View, handle: View, height: Int) {
            rowH = height
            addView(row, LayoutParams(-1, height))
            var y0 = 0f; var from = 0; var to = 0
            handle.setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        parent?.requestDisallowInterceptTouchEvent(true)
                        y0 = e.rawY; from = indexOfChild(row); to = from
                        row.elevation = Ui.dp(context, 6).toFloat(); row.alpha = 0.95f
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dy = e.rawY - y0
                        row.translationY = dy.coerceIn(-from * rowH.toFloat(), (childCount - 1 - from) * rowH.toFloat())
                        to = (from + Math.round(row.translationY / rowH)).coerceIn(0, childCount - 1)
                        for (i in 0 until childCount) {
                            val v = getChildAt(i)
                            if (v === row) continue
                            val shift = when {
                                i in (from + 1)..to -> -rowH
                                i in to until from -> rowH
                                else -> 0
                            }
                            v.animate().translationY(shift.toFloat()).setDuration(100).start()
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val tags = (0 until childCount).map { getChildAt(it) }.toMutableList()
                        tags.remove(row); tags.add(to, row)
                        for (i in 0 until childCount) { getChildAt(i).animate().cancel(); getChildAt(i).translationY = 0f }
                        row.elevation = 0f; row.alpha = 1f
                        if (to != from) {
                            removeAllViews()
                            tags.forEach { addView(it, LayoutParams(-1, rowH)) }
                            moved(tags.map { it.tag.toString() })
                        }
                    }
                }
                true
            }
        }
    }
}
