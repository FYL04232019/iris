package app.iris

import android.app.Activity
import android.content.Context
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.concurrent.Executors

/**
 * History: each page opened (its title, address, when), kept on the phone only (files/history.json).
 * One entry per address per day (the latest visit); at most 2000.
 */
object History {
    class Entry(val url: String, var title: String, var at: Long)

    private const val KEEP = 2000
    private const val SHOWN = 200
    private val list = mutableListOf<Entry>()
    private var loaded = false
    private val pool = Executors.newSingleThreadExecutor()

    private fun file(c: Context) = File(c.filesDir, "history.json")

    private fun load(c: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val a = JSONArray(file(c).readText())
            for (i in 0 until a.length()) a.getJSONObject(i).let { list += Entry(it.getString("u"), it.optString("t"), it.getLong("at")) }
        }
    }

    private fun save(c: Context) {
        // Only the list is copied here; made into text and written off the main thread.
        val now = list.toList()
        val f = file(c)
        pool.execute { runCatching {
            val a = JSONArray()
            now.forEach { a.put(JSONObject().put("u", it.url).put("t", it.title).put("at", it.at)) }
            val text = a.toString()
            val tmp = File(f.path + ".tmp"); tmp.writeText(text); tmp.renameTo(f)
        } }
    }

    private fun day(t: Long): Long = Calendar.getInstance().apply {
        timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Worth keeping: web pages only (not Iris's own, not about:/data:/blob:). */
    private fun keeps(url: String) = url.startsWith("http://") || url.startsWith("https://")

    fun visit(c: Context, url: String) {
        if (!keeps(url)) return
        load(c)
        val now = System.currentTimeMillis()
        val today = day(now)
        val old = list.firstOrNull { it.url == url && day(it.at) == today }
        if (old != null) list.remove(old)
        list.add(0, Entry(url, old?.title.orEmpty(), now))
        while (list.size > KEEP) list.removeAt(list.size - 1)
        save(c)
    }

    /** The latest pages whose title or address has [q] in it (case aside), each address once, at most [n]. */
    fun find(c: Context, q: String, n: Int): List<Entry> {
        load(c)
        val k = q.lowercase()
        return list.asSequence().filter { it.url.lowercase().contains(k) || it.title.lowercase().contains(k) }
            .distinctBy { it.url }.take(n).toList()
    }

    /** The sites visited (each host once, the latest first). */
    fun hosts(c: Context): List<String> {
        load(c)
        return list.asSequence().mapNotNull { runCatching { android.net.Uri.parse(it.url).host }.getOrNull()?.lowercase() }
            .filter { it.isNotBlank() }.distinct().toList()
    }

    fun title(c: Context, url: String, title: String) {
        if (!keeps(url) || title.isBlank()) return
        load(c)
        val e = list.firstOrNull { it.url == url } ?: return
        if (e.title == title) return
        e.title = title
        save(c)
    }

    /** The history panel: search, by day (今天 / 昨天 / date), swipe left to remove one, 清除: all. [open]: a page tapped. */
    fun sheet(a: Activity, open: (String) -> Unit) {
        load(a)
        val s = Sheet(a, "历史")
        val search = s.field("搜索", "")
        val rows = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false; addView(rows) }
        val maxH = (a.resources.displayMetrics.heightPixels * 0.6f).toInt()
        s.box.addView(object : FrameLayout(a) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
        }.apply { addView(scroll) }, LinearLayout.LayoutParams(-1, -2))
        val today = day(System.currentTimeMillis())
        val fmt = java.text.SimpleDateFormat("M月d日", java.util.Locale.CHINA)
        val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
        fun label(t: Long) = when (day(t)) { today -> "今天"; today - 86400_000L -> "昨天"; else -> fmt.format(java.util.Date(t)) }

        fun paint() {
            rows.removeAllViews()
            val q = search.text.toString().trim().lowercase()
            val shown = list.asSequence().filter { q.isEmpty() || it.url.lowercase().contains(q) || it.title.lowercase().contains(q) }.take(SHOWN).toList()
            if (shown.isEmpty()) rows.addView(Ui.text(a, if (list.isEmpty()) "还没有记录" else "没有找到", 13f, Ui.MUTED).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(-1, Ui.dp(a, 64)))
            var last = ""
            shown.forEach { e ->
                val l = label(e.at)
                if (l != last) {
                    last = l
                    rows.addView(Ui.text(a, l, 12f, Ui.MUTED, bold = true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 8); bottomMargin = Ui.dp(a, 4) })
                }
                rows.addView(row(a, e, time.format(java.util.Date(e.at)), { s.close(); open(e.url) }) {
                    list.remove(e); save(a)
                }, LinearLayout.LayoutParams(-1, Ui.dp(a, 72)))
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(t: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) = paint()
        })
        paint()
        if (list.isNotEmpty()) s.buttons("清除" to {
            Sheet.ask(a, "清除历史", "全部历史记录都会删掉。", "清除") { list.clear(); save(a) }
            true
        })
        s.show()
    }

    /** One page: its icon (kept ones only: a letter else), title, address and time; swipe left: [remove]. */
    private fun row(a: Activity, e: Entry, at: String, tap: () -> Unit, remove: () -> Unit): View {
        val r = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            background = Ui.ripple(a)
            setPadding(Ui.dp(a, 4), 0, Ui.dp(a, 4), 0)
        }
        val host = Icons.host(e.url)
        val bmp = Icons.peek(a, e.url)
        r.addView(if (bmp != null) ImageView(a).apply { setImageBitmap(bmp); scaleType = ImageView.ScaleType.FIT_CENTER }
            else Ui.text(a, host.removePrefix("www.").take(1).uppercase(), 13f, Ui.MUTED, bold = true).apply { gravity = Gravity.CENTER; background = Ui.round(a, Ui.CARD, 8) },
            LinearLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24)))
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(a, e.title.ifBlank { host }, 14f, Ui.FG).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        col.addView(Ui.text(a, at + "  " + e.url.substringAfter("://"), 12f, Ui.MUTED).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        r.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = Ui.dp(a, 12) })
        // Swipe left past a third of its width: it goes. A tap opens it.
        val slop = android.view.ViewConfiguration.get(a).scaledTouchSlop
        var x0 = 0f; var y0 = 0f; var sliding = false
        r.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = ev.rawX; y0 = ev.rawY; sliding = false; v.isPressed = true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - x0; val dy = ev.rawY - y0
                    if (!sliding && dx < -slop && Math.abs(dx) > Math.abs(dy)) { sliding = true; v.isPressed = false; v.parent.requestDisallowInterceptTouchEvent(true) }
                    if (!sliding && Math.abs(dy) > slop) v.isPressed = false
                    if (sliding) { v.translationX = minOf(0f, dx); v.alpha = 1f + minOf(0f, dx) / v.width }
                }
                MotionEvent.ACTION_UP -> {
                    v.isPressed = false
                    if (sliding) {
                        if (-v.translationX > v.width / 3f) {
                            v.animate().translationX(-v.width.toFloat()).alpha(0f).setDuration(150).withEndAction { (v.parent as? LinearLayout)?.removeView(v); remove() }.start()
                        } else v.animate().translationX(0f).alpha(1f).setDuration(150).start()
                    } else if (Math.abs(ev.rawX - x0) < slop && Math.abs(ev.rawY - y0) < slop) tap()
                }
                MotionEvent.ACTION_CANCEL -> { v.isPressed = false; v.animate().translationX(0f).alpha(1f).setDuration(150).start() }
            }
            true
        }
        return r
    }
}
