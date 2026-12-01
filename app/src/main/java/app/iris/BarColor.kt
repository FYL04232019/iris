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
 * The status bar in app mode (外观 → 状态栏), in two parts set apart, each folding: 颜色 (where its
 * colour is taken from) and 形状 (solid, or fading at its lower edge). Each: the ways in the
 * user's order, each on or off (默认; the first that applies wins), and exceptions by site (例外: a
 * domain, * for anything, and one way). The page's script (iris.js) does it; the app tells it the
 * plan for the page's address.
 */
object BarColor {
    // 颜色
    const val THEME = "theme"    // the site's <meta name="theme-color">
    const val HEADER = "header"  // the site's own bar pinned right under the status bar
    const val BODY = "body"      // <body>'s background, else <html>'s
    const val SHOT = "shot"      // the screen just under the status bar, once the page has loaded
    const val FIXED = "fixed"    // a colour of the user's
    // 形状
    const val FOLLOW = "header"  // solid when the site's bar is pinned under it (else: not this way)
    const val FADE = "fade"      // its lower edge fades (4, 8 or 16px)
    const val SOLID = "solid"    // solid to its edge

    val FADES = listOf(4, 8, 16)

    /** One part's settings, kept under [p] (the colour part's names are its first ones, kept as they were). */
    class Part(val p: String, val title: String, val ways: List<String>, val names: Map<String, String>, private val onAtFirst: Set<String>, val firstWay: String) {
        fun on(k: String) = onAtFirst.contains(k)
    }
    val COLOUR = Part("", "颜色", listOf(THEME, HEADER, BODY, SHOT, FIXED),
        mapOf(THEME to "主题色", HEADER to "顶栏", BODY to "网页背景", SHOT to "截图", FIXED to "固定色"), setOf(THEME, HEADER, BODY), HEADER)
    val SHAPE = Part("s.", "形状", listOf(FOLLOW, FADE, SOLID),
        mapOf(FOLLOW to "跟顶栏", FADE to "渐隐", SOLID to "实色"), setOf(FOLLOW, FADE), SOLID)

    /** An exception: a domain → one way; [n]: the colour (颜色 → 固定色) or the fade's length (形状 → 渐隐). */
    class Rule(var pattern: String, var source: String, var n: Int)

    private fun prefs(c: Context) = c.getSharedPreferences("statusbar", Context.MODE_PRIVATE)

    fun order(c: Context, part: Part): MutableList<String> {
        val saved = prefs(c).getString(part.p + "order", null)?.split(',')?.filter { it in part.ways }.orEmpty()
        return (saved + part.ways.filter { it !in saved }).toMutableList()
    }
    fun setOrder(c: Context, part: Part, o: List<String>) = prefs(c).edit().putString(part.p + "order", o.joinToString(",")).apply()

    fun isOn(c: Context, part: Part, k: String) = prefs(c).getBoolean(part.p + "on.$k", part.on(k))
    fun setOn(c: Context, part: Part, k: String, on: Boolean) = prefs(c).edit().putBoolean(part.p + "on.$k", on).apply()

    fun fixed(c: Context) = prefs(c).getInt("fixed", 0xFF2B4C7E.toInt())
    fun setFixed(c: Context, v: Int) = prefs(c).edit().putInt("fixed", v).apply()

    fun fade(c: Context) = prefs(c).getInt("s.fade", 8)
    fun setFade(c: Context, v: Int) = prefs(c).edit().putInt("s.fade", v).apply()

    private fun firstN(c: Context, part: Part) = if (part === COLOUR) fixed(c) else fade(c)

    fun rules(c: Context, part: Part): MutableList<Rule> = runCatching {
        val a = JSONArray(prefs(c).getString(part.p + "rules", "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Rule(it.getString("p"), it.getString("s"), it.optInt("c", firstN(c, part))) } }
            .filter { it.source in part.ways }.toMutableList()
    }.getOrDefault(mutableListOf())
    fun setRules(c: Context, part: Part, r: List<Rule>) = prefs(c).edit().putString(part.p + "rules",
        JSONArray().apply { r.forEach { put(JSONObject().put("p", it.pattern).put("s", it.source).put("c", it.n)) } }.toString()).apply()

    /** 例外 unfolded (each part's own), and each part unfolded. */
    fun open(c: Context, part: Part) = prefs(c).getBoolean(part.p + "open", false)
    fun setOpen(c: Context, part: Part, v: Boolean) = prefs(c).edit().putBoolean(part.p + "open", v).apply()
    fun shown(c: Context, part: Part) = prefs(c).getBoolean("part." + part.title, true)
    fun setShown(c: Context, part: Part, v: Boolean) = prefs(c).edit().putBoolean("part." + part.title, v).apply()

    /** A domain pattern (* for anything) against a host, with or without its "www.". */
    fun matches(pattern: String, host: String): Boolean {
        val p = pattern.trim().lowercase().removePrefix("http://").removePrefix("https://").trimEnd('/')
        if (p.isEmpty()) return false
        val re = Regex("^" + p.split('*').joinToString(".*") { Regex.escape(it) } + "$")
        val h = host.lowercase()
        return re.matches(h) || re.matches(h.removePrefix("www."))
    }

    fun css(v: Int) = String.format("#%06X", v and 0xFFFFFF)

    /** For the page at [url]: the colour's ways in order and the fixed colour; the shape's ways and the fade. */
    fun plan(c: Context, url: String?): JSONObject {
        val host = runCatching { android.net.Uri.parse(url ?: "").host }.getOrNull().orEmpty()
        fun rule(part: Part) = if (host.isEmpty()) null else rules(c, part).firstOrNull { matches(it.pattern, host) }
        val o = JSONObject()
        val cr = rule(COLOUR)
        if (cr != null) o.put("sources", JSONArray().put(cr.source)).put("color", css(cr.n))
        else o.put("sources", JSONArray().apply { order(c, COLOUR).filter { isOn(c, COLOUR, it) }.forEach { put(it) } }).put("color", css(fixed(c)))
        val sr = rule(SHAPE)
        if (sr != null) o.put("shapes", JSONArray().put(sr.source)).put("fade", sr.n)
        else o.put("shapes", JSONArray().apply { order(c, SHAPE).filter { isOn(c, SHAPE, it) }.forEach { put(it) } }).put("fade", fade(c))
        return o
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
        part(a, col, COLOUR)
        col.addView(View(a).apply { setBackgroundColor(Ui.LINE) }, LinearLayout.LayoutParams(-1, Ui.dp(a, 1)).apply { topMargin = Ui.dp(a, 6); bottomMargin = Ui.dp(a, 2) })
        part(a, col, SHAPE)
        s.show()
    }

    /** A folding heading: its name (and, for 例外, a count), an arrow on the right. */
    private fun fold(a: Activity, title: String, accent: Boolean): Triple<LinearLayout, TextView, View> {
        val head = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = Ui.ripple(a) }
        head.addView(Ui.text(a, title, if (accent) 14f else 15f, if (accent) Ui.ACCENT else Ui.FG, bold = accent), LinearLayout.LayoutParams(0, -2, 1f))
        val count = Ui.text(a, "", 13f, Ui.MUTED)
        head.addView(count, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = Ui.dp(a, 4) })
        val arrow = Ico.view(a, R.drawable.ic_expand, if (accent) Ui.ACCENT else Ui.MUTED, 22)
        head.addView(arrow, LinearLayout.LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28)))
        return Triple(head, count, arrow)
    }

    /** One part: its heading (folds the part), 默认 (dragged into order, each on or off), 例外 (folds). */
    private fun part(a: Activity, col: LinearLayout, part: Part) {
        val (top, _, topArrow) = fold(a, part.title, accent = true)
        col.addView(top, LinearLayout.LayoutParams(-1, Ui.dp(a, 40)))
        val inner = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(inner, LinearLayout.LayoutParams(-1, -2))
        fun showPart() {
            val on = shown(a, part)
            inner.visibility = if (on) View.VISIBLE else View.GONE
            topArrow.rotation = if (on) 180f else 0f
        }
        top.setOnClickListener { setShown(a, part, !shown(a, part)); showPart() }
        showPart()

        val defaults = Reorder(a) { keys -> setOrder(a, part, keys) }
        order(a, part).forEach { k ->
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; tag = k }
            val handle = Ico.view(a, R.drawable.ic_drag, Ui.MUTED, 20)
            row.addView(handle, LinearLayout.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 44)))
            row.addView(Ui.text(a, part.names[k]!!, 15f, Ui.FG), LinearLayout.LayoutParams(0, -2, 1f))
            if (part === COLOUR && k == FIXED) {
                val dot = View(a)
                fun paintDot() { dot.background = swatch(a, fixed(a), false) }
                paintDot()
                dot.setOnClickListener { pickColor(a, fixed(a)) { v -> setFixed(a, v); paintDot() } }
                row.addView(dot, LinearLayout.LayoutParams(Ui.dp(a, 22), Ui.dp(a, 22)).apply { rightMargin = Ui.dp(a, 12) })
            }
            if (part === SHAPE && k == FADE) {
                // Its length: a tap goes 4 → 8 → 16 → 4.
                val len = Ui.text(a, "${fade(a)}px", 12f, Ui.ACCENT).apply {
                    gravity = Gravity.CENTER
                    background = Ui.round(a, 0xFFE3F0F5.toInt(), 10)
                    setPadding(Ui.dp(a, 8), 0, Ui.dp(a, 8), 0)
                }
                len.setOnClickListener {
                    val next = FADES[(FADES.indexOf(fade(a)) + 1) % FADES.size]
                    setFade(a, next); len.text = "${next}px"
                }
                row.addView(len, LinearLayout.LayoutParams(-2, Ui.dp(a, 22)).apply { rightMargin = Ui.dp(a, 12) })
            }
            val sw = Sheet.Toggle(a, isOn(a, part, k))
            sw.setOnClickListener { sw.set(!sw.on); setOn(a, part, k, sw.on) }
            row.addView(sw, LinearLayout.LayoutParams(Ui.dp(a, 44), Ui.dp(a, 26)))
            defaults.add(row, handle, Ui.dp(a, 44))
        }
        inner.addView(defaults, LinearLayout.LayoutParams(-1, -2))

        // 例外: folded by default (remembered); its count and an arrow on the right.
        val (head, count, arrow) = fold(a, "例外", accent = false)
        inner.addView(head, LinearLayout.LayoutParams(-1, Ui.dp(a, 44)).apply { topMargin = Ui.dp(a, 4) })
        val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        inner.addView(body, LinearLayout.LayoutParams(-1, -2))

        lateinit var paint: () -> Unit
        paint = {
            val rules = rules(a, part)
            count.text = "${rules.size} 条"
            val on = open(a, part)
            body.visibility = if (on) View.VISIBLE else View.GONE
            arrow.rotation = if (on) 180f else 0f
            body.removeAllViews()
            val list = Reorder(a) { idx ->
                val now = rules(a, part); setRules(a, part, idx.map { now[it.toInt()] }); paint()
            }
            rules.forEachIndexed { i, r ->
                val (row, handle) = ruleRow(a, part, r,
                    edit = { edit(a, part, r) { saved -> val now = rules(a, part); now[i] = saved; setRules(a, part, now); paint() } },
                    delete = { val now = rules(a, part); now.removeAt(i); setRules(a, part, now); paint() })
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
                setOnClickListener { edit(a, part, null) { r -> val now = rules(a, part); now += r; setRules(a, part, now); paint() } }
            }
            body.addView(add, LinearLayout.LayoutParams(-1, Ui.dp(a, 40)).apply { topMargin = Ui.dp(a, 6); bottomMargin = Ui.dp(a, 4) })
        }
        head.setOnClickListener { setOpen(a, part, !open(a, part)); paint() }
        paint()
    }

    /** One exception: domain → way (颜色: a dot for 固定色; 形状: 渐隐's length). Tap: edit; swipe left: delete; the handle: drag. */
    private fun ruleRow(a: Activity, part: Part, r: Rule, edit: () -> Unit, delete: () -> Unit): Pair<View, View> {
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
        if (part === COLOUR && r.source == FIXED) row.addView(View(a).apply { background = swatch(a, r.n, false) },
            LinearLayout.LayoutParams(Ui.dp(a, 14), Ui.dp(a, 14)).apply { leftMargin = Ui.dp(a, 4); rightMargin = Ui.dp(a, 4) })
        val name = part.names[r.source]!! + if (part === SHAPE && r.source == FADE) " ${r.n}px" else ""
        row.addView(Ui.text(a, name, 14f, Ui.ACCENT, bold = true))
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

    /** 新规则 / 规则: a domain (* for anything) and one way; 颜色 → 固定色 shows the swatches, 形状 → 渐隐 its lengths. */
    private fun edit(a: Activity, part: Part, old: Rule?, done: (Rule) -> Unit) {
        val s = Sheet(a, (if (old == null) "新规则" else "规则") + " · " + part.title)
        s.label("域名（* 代表任意）")
        val field = s.field("如 *.abc.com", old?.pattern.orEmpty(), uri = true)
        s.label(if (part === COLOUR) "取色" else "形状")
        var source = old?.source ?: part.firstWay
        var n = old?.n ?: firstN(a, part)
        val more = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val moreFor = if (part === COLOUR) FIXED else FADE
        s.choose(part.ways.map { part.names[it]!! }, part.ways.indexOf(source)) { i ->
            source = part.ways[i]; more.visibility = if (source == moreFor) View.VISIBLE else View.GONE
        }
        s.box.addView(more, LinearLayout.LayoutParams(-1, -2))
        more.addView(Ui.text(a, if (part === COLOUR) "颜色" else "渐隐长度", 12f, Ui.MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 6) })
        if (part === COLOUR) {
            lateinit var paint: () -> Unit
            val dots = Tags.Flow(a, Ui.dp(a, 10)).apply { setPadding(Ui.dp(a, 3), Ui.dp(a, 6), Ui.dp(a, 3), Ui.dp(a, 6)); clipToPadding = false }
            more.addView(dots, LinearLayout.LayoutParams(-1, -2))
            paint = {
                dots.removeAllViews()
                (Look.SWATCHES.toList() + listOf(n).filter { it !in Look.SWATCHES }).forEach { v ->
                    dots.addView(View(a).apply { background = swatch(a, v, v == n); setOnClickListener { n = v; paint() } },
                        ViewGroup.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 32)))
                }
                dots.addView(Ico.view(a, R.drawable.ic_add, Ui.FG, 20).apply {
                    background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Ui.FIELD) }
                    setOnClickListener { pickColor(a, n) { v -> n = v; paint() } }
                }, ViewGroup.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 32)))
            }
            paint()
        } else {
            // The lengths as choices, in the box `more` (choose adds to the sheet's box: moved in).
            val before = s.box.childCount
            if (n !in FADES) n = 8
            s.choose(FADES.map { "${it}px" }, FADES.indexOf(n)) { i -> n = FADES[i] }
            val added = s.box.getChildAt(before)
            s.box.removeView(added)
            more.addView(added)
        }
        more.visibility = if (source == moreFor) View.VISIBLE else View.GONE
        s.buttons("取消" to { true }, "保存" to {
            val p = field.text.toString().trim()
            if (p.isEmpty()) { android.widget.Toast.makeText(a, "填一个域名", android.widget.Toast.LENGTH_SHORT).show(); false }
            else { done(Rule(p, source, n)); true }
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
