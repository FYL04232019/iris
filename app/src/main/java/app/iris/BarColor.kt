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
 * The status bar's colour in app mode (外观 → 颜色): where it is taken from, the ways in
 * the user's order, each on or off (默认; the first that gives one wins), and exceptions by site
 * (例外: a domain, * for anything, and one way). The page's script (iris.js) works it out; the app
 * tells it the plan for the page's address and paints the strip it says.
 */
object BarColor {
    // 颜色
    const val THEME = "theme"    // the site's <meta name="theme-color">
    const val HEADER = "header"  // the site's own bar pinned to the top of the page
    const val BODY = "body"      // <body>'s background, else <html>'s
    const val SHOT = "shot"      // the top row of the page on screen, once it has loaded
    const val FIXED = "fixed"    // a colour of the user's
    /** One part's settings, kept under [p] (the colour part's names are its first ones, kept as they were). */
    class Part(val p: String, val title: String, val ways: List<String>, val names: Map<String, String>, private val onAtFirst: Set<String>, val firstWay: String) {
        fun on(k: String) = onAtFirst.contains(k)
    }
    val COLOUR = Part("", "颜色", listOf(THEME, HEADER, BODY, SHOT, FIXED),
        mapOf(THEME to "主题色", HEADER to "顶栏", BODY to "网页背景", SHOT to "取色", FIXED to "固定色"), setOf(THEME, HEADER, BODY), HEADER)

    /** An exception: a domain → one way; [n]: the colour (固定色). */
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

    private fun firstN(c: Context, part: Part) = fixed(c)

    // 形状 is gone (the page no longer runs under the status bar): what was kept for it, cleared once.
    private var cleared = false
    private fun clearShape(c: Context) {
        if (cleared) return
        cleared = true
        val p = prefs(c)
        val old = p.all.keys.filter { it.startsWith("s.") || it == "part.形状" }
        if (old.isNotEmpty()) p.edit().apply { old.forEach { remove(it) } }.apply()
    }

    fun rules(c: Context, part: Part): MutableList<Rule> = runCatching {
        val a = JSONArray(prefs(c).getString(part.p + "rules", "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Rule(it.getString("p"), it.getString("s"), it.optInt("c", firstN(c, part))) } }
            .filter { it.source in part.ways }.toMutableList()
    }.getOrDefault(mutableListOf())
    fun setRules(c: Context, part: Part, r: List<Rule>) = prefs(c).edit().putString(part.p + "rules",
        JSONArray().apply { r.forEach { put(JSONObject().put("p", it.pattern).put("s", it.source).put("c", it.n)) } }.toString()).apply()


    /** A domain pattern (* for anything) against a host, with or without its "www.". */
    fun matches(pattern: String, host: String): Boolean {
        val p = pattern.trim().lowercase().removePrefix("http://").removePrefix("https://").trimEnd('/')
        if (p.isEmpty()) return false
        val re = Regex("^" + p.split('*').joinToString(".*") { Regex.escape(it) } + "$")
        val h = host.lowercase()
        return re.matches(h) || re.matches(h.removePrefix("www."))
    }

    fun css(v: Int) = String.format("#%06X", v and 0xFFFFFF)

    /** For the page at [url]: the colour's ways in order and the fixed colour. */
    fun plan(c: Context, url: String?): JSONObject {
        clearShape(c)
        val host = runCatching { android.net.Uri.parse(url ?: "").host }.getOrNull().orEmpty()
        fun rule(part: Part) = if (host.isEmpty()) null else rules(c, part).firstOrNull { matches(it.pattern, host) }
        val o = JSONObject()
        val cr = rule(COLOUR)
        if (cr != null) o.put("sources", JSONArray().put(cr.source)).put("color", css(cr.n))
        else o.put("sources", JSONArray().apply { order(c, COLOUR).filter { isOn(c, COLOUR, it) }.forEach { put(it) } }).put("color", css(fixed(c)))
        return o
    }

    // ---- In 外观: 颜色, a row of cards (as 背景 and 布局), sliding sideways when they do not fit ----

    /**
     * The ways as cards, each a small picture of where the colour is taken from. A tap turns one on
     * or off (固定色, on: its colour); the ones on are numbered in the order they are tried; a long
     * press, then a drag along the row, moves one. Last, 例外 (＋, its count): its own sheet.
     */
    fun row(a: Activity): View {
        val gap = Ui.dp(a, 8)
        val w = (a.resources.displayMetrics.widthPixels - Ui.dp(a, 32) - 3 * gap) / 4
        val scroll = android.widget.HorizontalScrollView(a).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipChildren = false
        }
        val line = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
        scroll.addView(line)
        class Card(val key: String, val view: FrameLayout, val badge: TextView, val pic: FrameLayout)
        val cards = mutableListOf<Card>()

        fun picture(k: String): View = when (k) {
            THEME -> sketch(a, 0xFF7C3AED.toInt(), Ui.dp(a, 10), Color.WHITE)
            HEADER -> sketch(a, 0xFF1E88E5.toInt(), Ui.dp(a, 14), Color.WHITE)
            BODY -> sketch(a, 0xFFF5EEDC.toInt(), 0, 0xFFF5EEDC.toInt())
            SHOT -> FrameLayout(a).apply {
                setBackgroundColor(0xFFFDF1E6.toInt())
                addView(Ico.view(a, R.drawable.ic_colorize, 0xFFC2410C.toInt(), 24), FrameLayout.LayoutParams(-1, -1))
            }
            else -> View(a).apply { setBackgroundColor(fixed(a)) }
        }
        fun card(name: String, pic: View): Triple<FrameLayout, TextView, FrameLayout> {
            val col = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(Ui.dp(a, 7), Ui.dp(a, 7), Ui.dp(a, 7), Ui.dp(a, 6))
            }
            val frame = FrameLayout(a).apply {
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, Ui.dp(a, 9).toFloat())
                }
                clipToOutline = true
                addView(pic, FrameLayout.LayoutParams(-1, -1))
            }
            col.addView(frame, LinearLayout.LayoutParams(-1, Ui.dp(a, 46)).apply { bottomMargin = Ui.dp(a, 5) })
            col.addView(Ui.text(a, name, 12f, Ui.FG).apply { gravity = Gravity.CENTER; maxLines = 1 }, LinearLayout.LayoutParams(-1, -2))
            val badge = Ui.text(a, "", 10f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER; includeFontPadding = false }
            val v = FrameLayout(a).apply {
                clipToOutline = true
                foreground = Ui.ripple(a)
                addView(col, FrameLayout.LayoutParams(-1, -2))
                addView(badge, FrameLayout.LayoutParams(Ui.dp(a, 16), Ui.dp(a, 16), Gravity.TOP or Gravity.END).apply { topMargin = Ui.dp(a, 4); rightMargin = Ui.dp(a, 4) })
            }
            return Triple(v, badge, frame)
        }
        fun paint() {
            val on = cards.map { it.key }.filter { isOn(a, COLOUR, it) }
            cards.forEach { c ->
                val n = on.indexOf(c.key)
                c.view.background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = Ui.dp(a, 14).toFloat()
                    setColor(if (n >= 0) 0xFFE3F0F5.toInt() else Ui.CARD)
                    if (n >= 0) setStroke(Ui.dp(a, 2), Ui.ACCENT)
                }
                c.badge.text = if (n >= 0) (n + 1).toString() else ""
                c.badge.background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Ui.ACCENT) }
                c.badge.visibility = if (n >= 0) View.VISIBLE else View.GONE
            }
        }

        // Moving a card: it follows the finger; passing a neighbour's middle, the neighbour moves over.
        var dragging: Card? = null
        var x0 = 0f
        var downX = 0f
        fun save() = setOrder(a, COLOUR, (0 until line.childCount).mapNotNull { i -> cards.firstOrNull { it.view === line.getChildAt(i) }?.key })
        fun touch(c: Card, e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) downX = e.rawX
            if (dragging !== c) return false
            val step = (w + gap).toFloat()
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    var dx = e.rawX - x0
                    val at = line.indexOfChild(c.view)
                    val last = cards.size - 1
                    if (dx > step / 2 && at < last) {
                        val next = line.getChildAt(at + 1); line.removeView(next); line.addView(next, at)
                        x0 += step; dx -= step
                    } else if (dx < -step / 2 && at > 0) {
                        val prev = line.getChildAt(at - 1); line.removeView(prev); line.addView(prev, at)
                        x0 -= step; dx += step
                    }
                    c.view.translationX = dx
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = null
                    c.view.isPressed = false
                    c.view.animate().translationX(0f).scaleX(1f).scaleY(1f).setDuration(150).start()
                    c.view.elevation = 0f
                    save(); paint()
                }
            }
            return true
        }

        order(a, COLOUR).forEach { k ->
            val pic = picture(k)
            val (v, badge, frame) = card(COLOUR.names[k]!!, pic)
            val c = Card(k, v, badge, frame)
            cards += c
            v.setOnClickListener {
                // 固定色, on: its colour (or turned off there).
                if (k == FIXED && isOn(a, COLOUR, k)) pickColor(a, fixed(a), off = { setOn(a, COLOUR, k, false); paint() }) { col ->
                    setFixed(a, col); frame.getChildAt(0).setBackgroundColor(col)
                }
                else { setOn(a, COLOUR, k, !isOn(a, COLOUR, k)); paint() }
            }
            v.setOnLongClickListener {
                dragging = c; x0 = downX
                v.parent?.requestDisallowInterceptTouchEvent(true)
                v.animate().scaleX(1.06f).scaleY(1.06f).setDuration(120).start()
                v.elevation = Ui.dp(a, 6).toFloat()
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                true
            }
            v.setOnTouchListener { _, e -> touch(c, e) }
            line.addView(v, LinearLayout.LayoutParams(w, -2).apply { rightMargin = gap })
        }
        // 例外: ＋ in a dashed box; its count (grey) while there are any.
        val plus = FrameLayout(a).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = Ui.dp(a, 9).toFloat()
                setStroke(Ui.dp(a, 1), Ui.MUTED, Ui.dp(a, 5).toFloat(), Ui.dp(a, 4).toFloat())
            }
            addView(Ico.view(a, R.drawable.ic_add, Ui.ACCENT, 24), FrameLayout.LayoutParams(-1, -1))
        }
        val (ex, exBadge, _) = card("例外", plus)
        ex.background = Ui.round(a, Ui.CARD, 14)
        exBadge.background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Ui.MUTED) }
        fun count() { val n = rules(a, COLOUR).size; exBadge.text = n.toString(); exBadge.visibility = if (n > 0) View.VISIBLE else View.GONE }
        count()
        ex.setOnClickListener { exceptions(a) { count() } }
        line.addView(ex, LinearLayout.LayoutParams(w, -2))
        paint()
        return scroll
    }

    /** A page in small: a bar of [bar]'s colour [barH] high over a [body] with two lines of text. */
    private fun sketch(a: Activity, bar: Int, barH: Int, body: Int): View = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(body)
        if (barH > 0) addView(View(a).apply { setBackgroundColor(bar) }, LinearLayout.LayoutParams(-1, barH))
        val pad = Ui.dp(a, 8)
        listOf(0.8f, 0.55f).forEachIndexed { i, f ->
            val ln = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; weightSum = 1f }
            ln.addView(View(a).apply { background = Ui.round(a, 0x22000000, 2) }, LinearLayout.LayoutParams(0, -1, f))
            addView(ln, LinearLayout.LayoutParams(-1, Ui.dp(a, 4)).apply { leftMargin = pad; rightMargin = pad; topMargin = Ui.dp(a, if (i == 0) 7 else 4) })
        }
    }

    /** 例外: by site, one way (a domain, * for anything). Tap: edit; swipe left: delete; the handle: drag; ＋: a new one. */
    fun exceptions(a: Activity, closed: () -> Unit) {
        val part = COLOUR
        val s = Sheet(a, "例外")
        val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val scroll = object : ScrollView(a) {
            override fun onMeasure(w: Int, h: Int) {
                val max = (a.resources.displayMetrics.heightPixels * 0.72f).toInt()
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.AT_MOST))
            }
        }
        scroll.addView(body)
        s.box.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        lateinit var paint: () -> Unit
        paint = {
            body.removeAllViews()
            val rules = rules(a, part)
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
            val add = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = Ui.dp(a, 12).toFloat()
                    setStroke(Ui.dp(a, 1), Ui.MUTED, Ui.dp(a, 5).toFloat(), Ui.dp(a, 4).toFloat())
                }
                foreground = Ui.ripple(a)
                addView(Ico.view(a, R.drawable.ic_add, Ui.ACCENT, 24), LinearLayout.LayoutParams(Ui.dp(a, 26), Ui.dp(a, 26)))
                setOnClickListener { edit(a, part, null) { r -> val now = rules(a, part); now += r; setRules(a, part, now); paint() } }
            }
            body.addView(add, LinearLayout.LayoutParams(-1, Ui.dp(a, 40)).apply { topMargin = Ui.dp(a, 6); bottomMargin = Ui.dp(a, 4) })
        }
        paint()
        s.onClose { closed() }
        s.show()
    }

    /** One exception: domain → way (a dot for 固定色). Tap: edit; swipe left: delete; the handle: drag. */
    private fun ruleRow(a: Activity, part: Part, r: Rule, edit: () -> Unit, delete: () -> Unit): Pair<View, View> {
        val frame = FrameLayout(a)
        val red = FrameLayout(a).apply {
            background = Ui.round(a, Ui.DANGER, 12)
            addView(Ico.view(a, R.drawable.ic_delete, Color.WHITE, 24), FrameLayout.LayoutParams(Ui.dp(a, 56), -1, Gravity.END))
            visibility = View.INVISIBLE
        }
        frame.addView(red, FrameLayout.LayoutParams(-1, -1).apply { topMargin = Ui.dp(a, 3); bottomMargin = Ui.dp(a, 3) })
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Ui.round(a, Ui.CARD, 12)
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
        val name = part.names[r.source]!!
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

    /** 新规则 / 规则: a domain (* for anything) and one way; 固定色 shows the swatches. */
    private fun edit(a: Activity, part: Part, old: Rule?, done: (Rule) -> Unit) {
        val s = Sheet(a, (if (old == null) "新规则" else "规则") + " · " + part.title)
        s.label("域名（* 代表任意）")
        val field = s.field("如 *.abc.com", old?.pattern.orEmpty(), uri = true)
        s.label("取色")
        var source = old?.source ?: part.firstWay
        var n = old?.n ?: firstN(a, part)
        val more = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val moreFor = FIXED
        s.choose(part.ways.map { part.names[it]!! }, part.ways.indexOf(source)) { i ->
            source = part.ways[i]; more.visibility = if (source == moreFor) View.VISIBLE else View.GONE
        }
        s.box.addView(more, LinearLayout.LayoutParams(-1, -2))
        more.addView(Ui.text(a, "颜色", 12f, Ui.MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 6) })
        run {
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
                    background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Ui.CARD) }
                    setOnClickListener { pickColor(a, n) { v -> n = v; paint() } }
                }, ViewGroup.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 32)))
            }
            paint()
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
    private fun pickColor(a: Activity, now: Int, off: (() -> Unit)? = null, done: (Int) -> Unit) {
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
        }, left = off?.let { f -> "关闭" to { f() } })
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
