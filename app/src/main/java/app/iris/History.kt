package app.iris

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.OperationCanceledException
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import org.json.JSONArray
import java.io.File
import java.util.Calendar
import java.util.concurrent.Executors

/**
 * History: each page opened (its title, address, when), kept on the phone only (databases/history.db).
 * One entry per address per day (the latest visit); past [CAP] the oldest go. Everything here is read
 * and written on one background thread, in the order asked; answers come back on the main thread.
 */
object History {
    class Entry(val id: Long, val url: String, val title: String, val at: Long)

    private const val CAP = 25L * 1024 * 1024
    private const val DAY = 86400_000L
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var opened: SQLiteDatabase? = null

    /**
     * h: the address's hash, to find an address by without a second copy of it in an index.
     * hidden: an address that only sent on to another one (a redirect): not listed, but its site is
     * among [hosts], since it can have set cookies.
     */
    private class Db(c: Context) : SQLiteOpenHelper(c, "history.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE visits(id INTEGER PRIMARY KEY, url TEXT NOT NULL, title TEXT NOT NULL, at INTEGER NOT NULL, h INTEGER NOT NULL, hidden INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX visits_at ON visits(at)")
            db.execSQL("CREATE INDEX visits_h ON visits(h)")
        }
        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {}
    }

    /** Up to v0.2.32 the history was this file. */
    private fun oldFile(c: Context) = File(c.filesDir, "history.json")

    /** On the background thread only. */
    private fun db(c: Context): SQLiteDatabase = opened ?: Db(c.applicationContext).writableDatabase.also { opened = it; bring(c, it) }

    /** The old file's entries, all or none; the file goes only once they are in. Not done: tried again at the next start. */
    private fun bring(c: Context, db: SQLiteDatabase) {
        val f = oldFile(c)
        if (!f.exists()) return
        try {
            val a = JSONArray(f.readText())
            within(db) {
                // The oldest first, as they came; one already in (the file could not be deleted) is passed over.
                for (i in a.length() - 1 downTo 0) a.getJSONObject(i).let {
                    val url = it.getString("u"); val at = it.getLong("at")
                    val there = DatabaseUtils.longForQuery(db, "SELECT count(*) FROM visits WHERE h=? AND url=? AND at=?", arrayOf(url.hashCode().toString(), url, at.toString()))
                    if (there == 0L) insert(db, url, it.optString("t"), at, false)
                }
            }
            f.delete()
        } catch (e: Exception) { failed("搬旧记录", e) }
    }

    private fun failed(what: String, e: Exception) = Diag.add("Iris", "error", "", "", "历史：${what}失败（${e.javaClass.simpleName}）")

    private inline fun within(db: SQLiteDatabase, f: () -> Unit) {
        db.beginTransaction()
        try { f(); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    private fun insert(db: SQLiteDatabase, url: String, title: String, at: Long, hidden: Boolean) {
        db.insertOrThrow("visits", null, ContentValues().apply {
            put("url", url); put("title", title); put("at", at); put("h", url.hashCode()); put("hidden", if (hidden) 1 else 0)
        })
    }

    private fun write(c: Context, what: String, f: (SQLiteDatabase) -> Unit) {
        pool.execute { try { f(db(c)) } catch (e: Exception) { failed(what, e) } }
    }

    /** [done] on the main thread, with null when it could not be read; not called once [stop] is cancelled. */
    private fun <T> read(c: Context, stop: CancellationSignal?, f: (SQLiteDatabase) -> T, done: (T?) -> Unit) {
        pool.execute {
            if (stop?.isCanceled == true) return@execute
            val r = try { f(db(c)) } catch (e: OperationCanceledException) { return@execute } catch (e: Exception) { failed("读取", e); null }
            main.post { if (stop?.isCanceled != true) done(r) }
        }
    }

    private fun day(t: Long): Long = Calendar.getInstance().apply {
        timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Worth keeping: web pages only (not Iris's own, not about:/data:/blob:). */
    private fun keeps(url: String) = url.startsWith("http://") || url.startsWith("https://")

    private val address = Regex("^(https?://)(?:[^/?#]*@)?([^/?#:]*)", RegexOption.IGNORE_CASE)

    /**
     * An address in the one form it is kept in: GeckoView tells the same page's in two (the site's name
     * in its own letters or as xn--…). A user name and password in it are left out.
     */
    fun plain(url: String): String {
        val m = address.find(url) ?: return url
        val host = m.groupValues[2].let { h -> if (h.all { it.code < 128 }) h else runCatching { java.net.IDN.toASCII(h) }.getOrDefault(h) }
        return m.groupValues[1] + host + url.substring(m.range.last + 1)
    }

    /**
     * What one tab opens, sorted into what is kept: each address GeckoView tells of, whatever the server
     * answered; and, once a page has loaded, that page if GeckoView had not told of it (it never does for
     * one a form's POST opened, nor on going back). Not: what did not open, and in the list, an address
     * that only sent on. [keep]: an address, and whether hidden (see [Db]). [log]: what was done, for 诊断.
     */
    class Watch(private val keep: (String, Boolean) -> Unit, private val log: (String, String) -> Unit) {
        private var loading: String? = null          // the load under way: the address it began with
        private var at: String? = null               // the page it came to
        private val told = HashSet<String>()         // kept since it began

        fun start(url: String) { loading = url; at = null; told.clear() }

        /** The tab is now at [url]. */
        fun location(url: String) { if (loading != null) at = plain(url) }

        /** GeckoView tells of a visit. [sentOn]: it only led to another address. [error]: the server answered with an error. */
        fun visited(url: String, sentOn: Boolean, error: Boolean) {
            if (!keeps(url)) return
            val u = plain(url)
            if (!sentOn) told += u
            log(if (sentOn) "历史：没记进列表（转到了别的网址）" else if (error) "历史：记了（服务器返回出错状态）" else "历史：记了", u)
            keep(u, sentOn)
        }

        fun stop(success: Boolean) {
            val began = loading ?: return
            loading = null
            val u = at
            if (!keeps(u ?: began) || u in told) return
            when {
                !success -> log("历史：没记（页面没打开或没加载完）", u ?: plain(began))
                u == null -> log("历史：没记（没有换到新页面）", plain(began))
                else -> { log("历史：补记（没收到访问通知）", u); keep(u, false) }
            }
        }
    }

    /** [title]: the page's, when already known (else the one it had earlier today). [hidden]: see [Db]. */
    fun visit(c: Context, url: String, title: String, hidden: Boolean) {
        if (!keeps(url)) return
        val now = System.currentTimeMillis()
        write(c, "记录") { db ->
            val from = day(now)
            val same = "h=? AND url=? AND hidden=? AND at>=? AND at<?"
            val args = arrayOf(url.hashCode().toString(), url, if (hidden) "1" else "0", from.toString(), (from + DAY).toString())
            within(db) {
                val name = title.ifBlank {
                    db.rawQuery("SELECT title FROM visits WHERE $same ORDER BY at DESC LIMIT 1", args).use { if (it.moveToFirst()) it.getString(0) else "" }
                }
                db.delete("visits", same, args)
                insert(db, url, name, now, hidden)
            }
            trim(db)
        }
    }

    /** Past [CAP]: the oldest go, until it is within it again. */
    private fun trim(db: SQLiteDatabase) {
        fun ask(what: String) = DatabaseUtils.longForQuery(db, "PRAGMA $what", null)
        while ((ask("page_count") - ask("freelist_count")) * ask("page_size") > CAP) {
            if (db.delete("visits", "id IN (SELECT id FROM visits ORDER BY at, id LIMIT 200)", null) == 0) return
        }
    }

    /** The page now at [at] is called [title]. */
    fun title(c: Context, at: String, title: String) {
        val url = plain(at)
        if (!keeps(url) || title.isBlank()) return
        write(c, "改标题") { db ->
            db.execSQL("UPDATE visits SET title=? WHERE id=(SELECT id FROM visits WHERE h=? AND url=? AND hidden=0 ORDER BY at DESC LIMIT 1) AND title<>?",
                arrayOf<Any>(title, url.hashCode(), url, title))
        }
    }

    private fun remove(c: Context, e: Entry) = write(c, "删除") { it.delete("visits", "id=?", arrayOf(e.id.toString())) }

    private fun clear(c: Context) = write(c, "清除") { db ->
        db.delete("visits", null, null)
        oldFile(c).delete()       // if it could not be brought over: not to come back later
        db.execSQL("VACUUM")      // nothing of it left in the file's free space
    }

    /** The latest [n] older than [after] (null: from the newest), with [q] in the title or address (case aside). */
    private fun rows(db: SQLiteDatabase, q: String, after: Entry?, n: Int, all: Boolean = false, stop: CancellationSignal? = null): List<Entry> {
        val args = mutableListOf<String>()
        var where = if (all) "1" else "hidden=0"
        if (after != null) { where += " AND at<=? AND (at<? OR id<?)"; args += listOf(after.at.toString(), after.at.toString(), after.id.toString()) }
        if (q.isNotEmpty()) {
            val like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            where += " AND (url LIKE ? ESCAPE '\\' OR title LIKE ? ESCAPE '\\')"; args += listOf(like, like)
        }
        return db.rawQuery("SELECT id, url, title, at FROM visits WHERE $where ORDER BY at DESC, id DESC LIMIT $n", args.toTypedArray(), stop).use { r ->
            val got = ArrayList<Entry>()
            while (r.moveToNext()) got += Entry(r.getLong(0), r.getString(1), r.getString(2), r.getLong(3))
            got
        }
    }

    /**
     * The latest pages whose title or address has [q] in it (case aside), each address once, at most [n].
     * Asked again before the answer: cancel [stop], and the earlier one is dropped.
     */
    fun find(c: Context, q: String, n: Int, stop: CancellationSignal, done: (List<Entry>) -> Unit) = read(c, stop, { db ->
        val got = LinkedHashMap<String, Entry>()
        var after: Entry? = null
        while (got.size < n) {
            val some = rows(db, q, after, 50, stop = stop)
            for (e in some) if (got.size < n) got.putIfAbsent(e.url, e)
            if (some.size < 50) break
            after = some.last()
        }
        got.values.toList()
    }) { done(it.orEmpty()) }

    /** The sites visited (each host once, the latest first); null: could not be read. */
    fun hosts(c: Context, done: (List<String>?) -> Unit) = read(c, null, { db ->
        val got = LinkedHashSet<String>()
        var after: Entry? = null
        while (true) {
            val some = rows(db, "", after, 1000, all = true)
            some.forEach { e -> runCatching { android.net.Uri.parse(e.url).host }.getOrNull()?.lowercase()?.let { if (it.isNotBlank()) got += it } }
            if (some.size < 1000) break
            after = some.last()
        }
        got.toList()
    }, done)

    /** The history panel: search, by day (今天 / 昨天 / date), swipe left to remove one, 清除: all. [open]: a page tapped. */
    fun sheet(a: Activity, open: (String) -> Unit) {
        // Shown with its first page in it, so that it comes up at its full height.
        read(a, null, { rows(it, "", null, PAGE) }) { first ->
            if (!a.isFinishing && !a.isDestroyed) Panel(a, first, open)
        }
    }

    private const val PAGE = 60

    /** The panel's list: a page at a time, the next one read before the end is reached. */
    private class Panel(val a: Activity, first: List<Entry>?, val open: (String) -> Unit) : BaseAdapter() {
        private val s = Sheet(a, "历史")
        // A search box, not a form's field: the same as the one in 设置 → 清除数据.
        private val search = s.field("搜索", "").apply {
            background = Ui.round(a, Ui.CARD, 28)
            setPadding(Ui.dp(a, 16), 0, Ui.dp(a, 16), 0)
            setCompoundDrawablesRelativeWithIntrinsicBounds(Ico.of(a, R.drawable.ic_search, Ui.MUTED), null, null, null)
            compoundDrawablePadding = Ui.dp(a, 12)
        }
        private val none = Ui.text(a, "", 13f, Ui.MUTED).apply { gravity = Gravity.CENTER }
        private val list = ListView(a).apply { isVerticalScrollBarEnabled = false; divider = android.graphics.drawable.ColorDrawable(0); dividerHeight = Ui.dp(a, 2); setSelector(android.R.color.transparent) }
        private val today = day(System.currentTimeMillis())
        private val fmt = java.text.SimpleDateFormat("M月d日", java.util.Locale.CHINA)
        private val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)

        /** What is listed: a day's name (String), then its pages ([Entry]). */
        private val items = ArrayList<Any>()
        private var q = ""
        private var last: Entry? = null      // the oldest one read: the next page starts after it
        private var ended = false
        private var stop: CancellationSignal? = null   // the reading under way

        init {
            none.minHeight = Ui.dp(a, 64)
            s.box.addView(none, LinearLayout.LayoutParams(-1, -2))
            list.setPadding(Ui.dp(a, 16), 0, Ui.dp(a, 16), 0)
            list.clipToPadding = false
            s.fill(list)
            list.adapter = this
            put(first)
            list.setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(v: AbsListView, state: Int) {}
                override fun onScroll(v: AbsListView, from: Int, seen: Int, total: Int) { if (from + seen >= total - 20) more() }
            })
            search.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, st: Int, c: Int, af: Int) {}
                override fun onTextChanged(t: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: Editable?) {
                    val now = search.text.toString().trim()
                    if (now != q) { q = now; load(true) }
                }
            })
            if (items.isNotEmpty()) s.action("清除") {
                Sheet.ask(a, "清除历史", "全部历史记录都会删掉。", "清除") { clear(a) }
            }
            s.onClose { stop?.cancel() }
            s.show()
        }

        private fun more() { if (!ended && stop == null) load(false) }

        /** The next page; [anew]: the first one of another search (what is listed stays until it comes). */
        private fun load(anew: Boolean) {
            stop?.cancel()
            val mine = CancellationSignal()
            stop = mine
            val words = q
            val after = if (anew) null else last
            read(a, mine, { rows(it, words, after, PAGE, stop = mine) }) { got ->
                stop = null
                if (anew) { items.clear(); last = null }
                put(got)
                if (anew) list.setSelection(0)
            }
        }

        private fun put(got: List<Entry>?) {
            ended = got == null || got.size < PAGE
            got?.forEach { e ->
                val l = label(e.at)
                if (last?.let { label(it.at) } != l || items.isEmpty()) items += l
                items += e
                last = e
            }
            if (ended && items.lastOrNull() is String) items.removeAt(items.size - 1)
            changed(if (got == null) "读取失败" else if (q.isEmpty()) "还没有记录" else "没有找到")
        }

        private fun changed(empty: String) {
            none.text = empty
            none.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            notifyDataSetChanged()
        }

        private fun gone(e: Entry) {
            remove(a, e)
            val i = items.indexOf(e)
            if (i < 0) return
            items.removeAt(i)
            // The day's last one: its name goes too.
            if (items.getOrNull(i - 1) is String && items.getOrNull(i) !is Entry && (i < items.size || ended)) items.removeAt(i - 1)
            changed(if (q.isEmpty()) "还没有记录" else "没有找到")
            if (items.size < 20) more()
        }

        private fun label(t: Long) = when (day(t)) { today -> "今天"; today - DAY -> "昨天"; else -> fmt.format(java.util.Date(t)) }

        override fun getCount() = items.size
        override fun getItem(i: Int): Any = items[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(i: Int) = if (items[i] is Entry) 0 else 1
        override fun areAllItemsEnabled() = false
        override fun isEnabled(i: Int) = items[i] is Entry

        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val it = items[i]
            if (it !is Entry) return ((old as? TextView) ?: Ui.text(a, "", 12f, Ui.MUTED, bold = true).apply {
                setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 4))
                layoutParams = AbsListView.LayoutParams(-1, -2)
            }).apply { text = it as String }
            val row = (old?.tag as? Row) ?: Row(a, { e -> s.close(); open(e.url) }, ::gone)
            row.show(it, time.format(java.util.Date(it.at)))
            row.ends(items.getOrNull(i - 1) !is Entry, items.getOrNull(i + 1) !is Entry)
            return row.view
        }
    }

    /** One page: its icon (kept ones only: a letter else), title, address and time; a tap: [tap]; swipe left: [remove]. */
    private class Row(val a: Activity, val tap: (Entry) -> Unit, val remove: (Entry) -> Unit) {
        private var e: Entry? = null
        private val letter = Ui.text(a, "", 13f, Ui.MUTED, bold = true).apply { gravity = Gravity.CENTER; background = Ui.round(a, Ui.FIELD, 8) }
        private val icon = ImageView(a).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        private val name = Ui.text(a, "", 14f, Ui.FG).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        private val where = Ui.text(a, "", 12f, Ui.MUTED).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val view = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            setPadding(Ui.dp(a, 16), 0, Ui.dp(a, 16), 0)
            layoutParams = AbsListView.LayoutParams(-1, Ui.dp(a, 72))
        }

        private var shape = -1
        /** Is it its day's first, its last? */
        fun ends(first: Boolean, last: Boolean) {
            val now = (if (first) 1 else 0) + (if (last) 2 else 0)
            if (now != shape) { shape = now; view.background = Rows.block(a, first, last) }
        }

        fun show(e: Entry, at: String) {
            this.e = e
            val host = Icons.host(e.url)
            val bmp = Icons.peek(a, e.url)
            icon.setImageBitmap(bmp)
            icon.visibility = if (bmp != null) View.VISIBLE else View.GONE
            letter.text = host.removePrefix("www.").take(1).uppercase()
            letter.visibility = if (bmp != null) View.GONE else View.VISIBLE
            name.text = e.title.ifBlank { host }
            where.text = at + "  " + e.url.substringAfter("://")
            view.translationX = 0f
            view.alpha = 1f
        }

        init {
            view.tag = this
            view.addView(icon, LinearLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24)))
            view.addView(letter, LinearLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24)))
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            col.addView(name)
            col.addView(where)
            view.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = Ui.dp(a, 16) })
            // Swipe left past a third of its width: it goes. A tap opens it. While it moves, the list
            // does not reuse it for another page (transient state).
            val slop = android.view.ViewConfiguration.get(a).scaledTouchSlop
            var x0 = 0f; var y0 = 0f; var sliding = false
            fun back(v: View) = v.animate().translationX(0f).alpha(1f).setDuration(150).withEndAction { v.setHasTransientState(false) }.start()
            view.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { x0 = ev.rawX; y0 = ev.rawY; sliding = false; v.isPressed = true }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = ev.rawX - x0; val dy = ev.rawY - y0
                        if (!sliding && dx < -slop && Math.abs(dx) > Math.abs(dy)) { sliding = true; v.isPressed = false; v.setHasTransientState(true); v.parent.requestDisallowInterceptTouchEvent(true) }
                        if (!sliding && Math.abs(dy) > slop) v.isPressed = false
                        if (sliding) { v.translationX = minOf(0f, dx); v.alpha = 1f + minOf(0f, dx) / v.width }
                    }
                    MotionEvent.ACTION_UP -> {
                        v.isPressed = false
                        val e = e
                        if (sliding) {
                            if (e != null && -v.translationX > v.width / 3f) {
                                v.animate().translationX(-v.width.toFloat()).alpha(0f).setDuration(150).withEndAction { v.setHasTransientState(false); remove(e) }.start()
                            } else back(v)
                        } else if (e != null && Math.abs(ev.rawX - x0) < slop && Math.abs(ev.rawY - y0) < slop) tap(e)
                    }
                    MotionEvent.ACTION_CANCEL -> { v.isPressed = false; if (sliding) back(v) }
                }
                true
            }
        }
    }
}
