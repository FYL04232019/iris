package app.iris

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import org.mozilla.geckoview.GeckoSession

/** A picture shown from its top, as wide as the view (a page's picture: its top is what matters). */
class TopCrop(c: Context) : ImageView(c) {
    init { scaleType = ScaleType.MATRIX }

    private fun fit() {
        val d = drawable ?: return
        if (width == 0 || d.intrinsicWidth <= 0) return
        val s = width.toFloat() / d.intrinsicWidth
        imageMatrix = Matrix().apply { setScale(s, s) }
    }

    override fun setImageBitmap(bm: Bitmap?) { super.setImageBitmap(bm); fit() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); fit() }
}

/** Pictures of tabs: the last one taken, else the site's icon and address. */
object Thumbs {
    /** Kept small: half the screen's size. */
    fun keep(s: GeckoSession, bmp: Bitmap) {
        val w = maxOf(1, bmp.width / 2); val h = maxOf(1, bmp.height / 2)
        Tabs.thumbs[s] = Bitmap.createScaledBitmap(bmp, w, h, true)
    }

    /** The script whose own screen (home.html#<its id>) this tab is on; else none. */
    fun script(s: GeckoSession): Script? {
        val base = IrisApp.instance.testExtension?.metaData?.baseUrl ?: return null
        val page = base.trimEnd('/') + "/home.html#"
        val u = Tabs.urls[s]?.takeIf { it.startsWith(page) } ?: return null
        val id = u.removePrefix(page).substringBefore('&')
        return Scripts.list.find { it.id == id }
    }

    /** A script's icon, [dp] wide, its corners as on the home page (12 of 40); none: nothing. */
    fun icon(c: Context, sc: Script, dp: Int): View? {
        var v: View? = null
        AppIcons.get(c, sc, Ui.dp(c, dp)) { bmp ->
            // One fetched from an address comes later, or is kept from before: there by the next time.
            v = ImageView(c).apply {
                setImageBitmap(bmp)
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, v.width * 0.3f)
                }
                if (Look.hidesApp(c, sc.id)) Look.blur(this)
            }
        }
        return v
    }

    fun view(c: Context, s: GeckoSession): View {
        if (Tabs.isHome(s)) return home(c)
        Tabs.thumbs[s]?.let { b -> return TopCrop(c).apply { setImageBitmap(b); setBackgroundColor(Color.WHITE) } }
        val u = Tabs.urls[s].orEmpty()
        return LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Ui.FIELD)
            setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0)
            // A script's own screen: its icon (its name is over the card); never Iris's inner address.
            val sc = script(s)
            if (sc != null) {
                val face = icon(c, sc, 40)
                if (face != null) { addView(face, LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40))); return@apply }
            }
            val icon = if (u.startsWith("http")) Icons.peek(c, u) else null
            if (icon != null) addView(ImageView(c).apply { setImageBitmap(icon) }, LinearLayout.LayoutParams(Ui.dp(c, 32), Ui.dp(c, 32)).apply { bottomMargin = Ui.dp(c, 8) })
            addView(Ui.text(c, sc?.meta?.name ?: if (u.startsWith("http")) Icons.host(u) else u, 12f, Ui.MUTED).apply {
                if (sc != null && Look.hidesApp(c, sc.id)) Look.blur(this)
                gravity = Gravity.CENTER; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }
    }

    /** The home page's last picture (the page left of every tab). */
    fun home(c: Context): View = Tabs.home?.let { b -> TopCrop(c).apply { setImageBitmap(b); setBackgroundColor(Ui.BG) } }
        ?: View(c).apply { setBackgroundColor(Ui.BG) }
}

/**
 * Every tab, full screen (as Edge's): a search box on top; the tabs two to a row, each with its
 * icon, title, ✕ and last picture (the one on screen outlined); tap: to it; ✕ or a swipe left or
 * right: closed; ＋ (bottom middle): a new tab.
 */
class TabGrid(private val a: Activity, private val pick: (GeckoSession) -> Unit, private val add: () -> Unit) {
    private var imeShown = false
    var open = false
        private set

    private val layer = object : FrameLayout(a) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && !imeShown) {
                if (event.action == KeyEvent.ACTION_UP) close()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }
    private val search = EditText(a)
    private val grid = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private val head = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(a)
    private val fab = Ico.view(a, R.drawable.ic_add, Color.WHITE, 24).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Ui.ACCENT) }
        elevation = Ui.dp(a, 4).toFloat()
        setOnClickListener { close(); add() }
    }

    init {
        layer.setBackgroundColor(Ui.BG)
        layer.isClickable = true
        layer.isFocusable = true
        layer.isFocusableInTouchMode = true
        search.apply {
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            hint = "搜索标签"
            setSingleLine()
            textSize = 15f
            background = Ui.round(a, Ui.CARD, 22)
            setPadding(Ui.dp(a, 16), 0, Ui.dp(a, 16), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { fill() }
            })
        }
        head.addView(search, LinearLayout.LayoutParams(-1, Ui.dp(a, 56)))
        head.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 8))
        scroll.addView(grid)
        scroll.clipToPadding = false
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(head)
        col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        layer.addView(col, FrameLayout.LayoutParams(-1, -1))
        layer.addView(fab, FrameLayout.LayoutParams(Ui.dp(a, 56), Ui.dp(a, 56), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        layer.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            val ime = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom
            imeShown = ime > 0
            head.setPadding(Ui.dp(a, 16) + bars.left, Ui.dp(a, 12) + bars.top, Ui.dp(a, 16) + bars.right, Ui.dp(a, 8))
            (fab.layoutParams as FrameLayout.LayoutParams).bottomMargin = maxOf(bars.bottom, ime) + Ui.dp(a, 16)
            fab.requestLayout()
            grid.setPadding(Ui.dp(a, 16) + bars.left, Ui.dp(a, 4), Ui.dp(a, 16) + bars.right, bars.bottom + Ui.dp(a, 88))
            insets
        }
    }

    fun show() {
        if (open) return
        open = true
        search.setText("")
        fill()
        layer.animate().cancel()
        (layer.parent as? ViewGroup)?.removeView(layer)
        (a.window.decorView as ViewGroup).addView(layer, ViewGroup.LayoutParams(-1, -1))
        layer.requestApplyInsets()
        layer.requestFocus()
        layer.alpha = 0f
        layer.animate().alpha(1f).setDuration(150).start()
        // The one on screen in view.
        scroll.post {
            val i = Tabs.index
            if (i >= 0) grid.getChildAt(i / 2)?.let { scroll.scrollTo(0, (it.top - Ui.dp(a, 8)).coerceAtLeast(0)) }
        }
    }

    /** Told after it goes (the tabs may have changed). */
    var after: (() -> Unit)? = null

    fun close() {
        if (!open) return
        open = false
        after?.invoke()
        a.currentFocus?.let { f -> a.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(f.windowToken, 0) }
        layer.animate().alpha(0f).setDuration(120).withEndAction { (layer.parent as? ViewGroup)?.removeView(layer) }.start()
    }

    private fun fill() {
        grid.removeAllViews()
        val q = search.text.toString().trim().lowercase()
        val shown = Tabs.list.filter { s ->
            q.isEmpty() || (Thumbs.script(s)?.meta?.name ?: Tabs.titles[s].orEmpty()).lowercase().contains(q) || Tabs.urls[s].orEmpty().lowercase().contains(q)
        }
        val gap = Ui.dp(a, 12)
        val w = a.window.decorView.width.takeIf { it > 0 } ?: a.resources.displayMetrics.widthPixels
        val cardW = (w - Ui.dp(a, 32) - gap) / 2
        val thumbH = (cardW * 1.25f).toInt()
        shown.chunked(2).forEach { pair ->
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { k, s ->
                row.addView(card(s, thumbH), LinearLayout.LayoutParams(0, -2, 1f).apply { if (k == 1) leftMargin = gap })
            }
            if (pair.size == 1) row.addView(View(a), LinearLayout.LayoutParams(0, 0, 1f).apply { leftMargin = gap })
            grid.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = gap })
        }
    }

    private fun closeTab(s: GeckoSession) {
        Tabs.close(s)
        if (Tabs.list.isEmpty()) close() else fill()
    }

    private fun card(s: GeckoSession, thumbH: Int): View {
        val c = a
        val r = Ui.dp(c, 14).toFloat()
        val current = s === Tabs.current
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Ui.CARD); cornerRadius = r
                if (current) setStroke(Ui.dp(c, 2), Ui.ACCENT)
            }
            clipToOutline = true
            elevation = Ui.dp(c, 1).toFloat()
            isClickable = true
            foreground = Ui.ripple(c)
            setOnClickListener { close(); pick(s) }
        }
        val u = Tabs.urls[s].orEmpty()
        val top = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(c, 10), 0, 0, 0)
        }
        val sc = Thumbs.script(s)
        val icon = if (sc != null) Thumbs.icon(c, sc, 16) else if (u.startsWith("http")) Icons.peek(c, u)?.let { b -> ImageView(c).apply { setImageBitmap(b) } } else null
        if (icon != null) top.addView(icon, LinearLayout.LayoutParams(Ui.dp(c, 16), Ui.dp(c, 16)).apply { rightMargin = Ui.dp(c, 6) })
        val name = if (Tabs.isHome(s)) "新标签页" else sc?.meta?.name ?: Tabs.titles[s]?.takeIf { it.isNotBlank() } ?: u.ifBlank { "新标签页" }
        top.addView(Ui.text(c, name, 12f, Ui.FG).apply {
            if (sc != null && Look.hidesApp(c, sc.id)) Look.blur(this)
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(Ico.view(c, R.drawable.ic_close, Ui.MUTED, 18).apply {
            background = Ui.ripple(c)
            setOnClickListener { closeTab(s) }
        }, LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 36)))
        card.addView(top, LinearLayout.LayoutParams(-1, Ui.dp(c, 36)))
        // Inset by the outline's width, so the current one's outline shows all round.
        val pad = if (current) Ui.dp(c, 2) else 0
        card.setPadding(pad, 0, pad, pad)
        card.addView(Thumbs.view(c, s), LinearLayout.LayoutParams(-1, thumbH))
        return Swipe(s).apply { addView(card) }
    }

    /** A card swiped left or right far enough (or flung) is closed; else it goes back. */
    private inner class Swipe(private val s: GeckoSession) : FrameLayout(a) {
        private var x0 = 0f
        private var y0 = 0f
        private var dragging = false
        private var tracker: VelocityTracker? = null
        private val slop = ViewConfiguration.get(a).scaledTouchSlop

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x0 = e.rawX; y0 = e.rawY; dragging = false
                    tracker?.recycle(); tracker = VelocityTracker.obtain()
                    tracker?.addMovement(e)
                }
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(e)
                    val dx = e.rawX - x0; val dy = e.rawY - y0
                    if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }
            }
            return false
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (!dragging) return super.onTouchEvent(e)
            tracker?.addMovement(e)
            val dx = e.rawX - x0
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    translationX = dx
                    alpha = (1f - Math.abs(dx) / width.coerceAtLeast(1)).coerceIn(0.2f, 1f)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    tracker?.computeCurrentVelocity(1000)
                    val vx = tracker?.xVelocity ?: 0f
                    tracker?.recycle(); tracker = null
                    val fling = Math.abs(vx) > Ui.dp(a, 800) && (vx > 0) == (dx > 0)
                    if (e.actionMasked == MotionEvent.ACTION_UP && (Math.abs(dx) > width * 0.35f || fling)) {
                        val to = if (dx > 0) width.toFloat() * 1.2f else -width.toFloat() * 1.2f
                        animate().translationX(to).alpha(0f).setDuration(140).withEndAction { closeTab(s) }.start()
                    } else animate().translationX(0f).alpha(1f).setDuration(140).start()
                }
            }
            return true
        }
    }
}
