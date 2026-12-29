package app.iris

import android.app.Activity
import android.graphics.Typeface
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BulletSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * AI (the round button left of the toolbar): a sheet, up all the way at once. On a web page it sums
 * the page up and answers about it ([read] gives the page's words, and as
 * many of its pictures as asked for, only when something is asked); on
 * the home page ([read] null) it finds a site among those kept, which [open] opens.
 */
class AiPanel(private val a: Activity, private val talk: Talk, title: String, host: String?,
              private val read: ((Int, (Talk.Page) -> Unit, (String) -> Unit) -> Unit)?, private val open: (Site) -> Unit) {
    private val sheet = Sheet(a, title).apply { tall = true; roomy(); if (host != null) under(host) }
    /** In the sheet's middle until something is asked. */
    private val hello = if (read != null) "想了解什么？" else "想找哪个网站？"
    /** The last answer's words, while they grow. */
    private var growing: TextView? = null

    // ---- the box to write in: one line high; while it is written in, the model and 发送 under the words ----
    private val sumUp = Ui.text(a, "总结页面", 14f, Ui.FG, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(16), 0, dp(16), 0)
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x1F000000),
            Ui.round(a, 0, 16).apply { setStroke(dp(1), Ui.LINE) }, Ui.round(a, Ui.CARD, 16))
        setOnClickListener { ask("总结页面") }
    }
    private val input = EditText(a).apply {
        hint = "发送消息"
        textSize = 14f
        setTextColor(Ui.FG)
        background = null
        gravity = Gravity.TOP
        minHeight = dp(52)
        includeFontPadding = false
        maxLines = 6
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        setOnFocusChangeListener { _, _ -> post { spread() } }
        addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, st: Int, b: Int, n: Int) {}
            override fun onTextChanged(t: CharSequence?, st: Int, b: Int, n: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) = spread()
        })
    }
    private val model = Ui.text(a, "", 14f, Ui.FG).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        setPadding(dp(16), 0, dp(16), 0)
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x1F000000), Ui.round(a, TAG, 18), null)
        setOnClickListener { pick() }
    }
    private val send = View(a).apply {
        background = Ui.round(a, Ui.ACCENT, 18)
        clipToOutline = true
        setOnClickListener { if (talk.busy) talk.stop() else ask(input.text.toString().trim()) }
    }
    /** How many pictures would go with a question now, as the page last said (0: none, or not known yet). */
    private var pics = 0
    private val picture = LinearLayout(a).apply {
        gravity = Gravity.CENTER
        visibility = if (read != null) View.VISIBLE else View.GONE
        setOnClickListener {
            Ai.setLook(a, !Ai.look(a))
            light()
            if (Ai.look(a)) read?.invoke(0, { p -> count(p); if (p.pictures == 0) say("网页上没有图片") }, ::say)
        }
    }
    /** 思考, right of the model: lit, it thinks before it answers. Only where it can be turned on and off. */
    private val think = View(a).apply {
        visibility = View.GONE
        setOnClickListener { Ai.setThink(a, !Ai.think(a)); bulb() }
    }
    // Back from 设置, the model may be another one.
    private val field = object : FrameLayout(a) {
        override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has) name() }
    }.apply {
        background = Ui.round(a, Ui.CARD, 26)
        addView(input, FrameLayout.LayoutParams(-1, -2))
        addView(model, FrameLayout.LayoutParams(-2, dp(36), Gravity.BOTTOM or Gravity.START).apply { leftMargin = dp(12); bottomMargin = dp(8); rightMargin = dp(56) })
        addView(think, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.BOTTOM or Gravity.START).apply { bottomMargin = dp(8) })
        model.addOnLayoutChangeListener { _, _, _, right, _, _, _, _, _ -> think.translationX = (right + dp(8)).toFloat() }
        addView(picture, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.BOTTOM or Gravity.END).apply { rightMargin = dp(52); bottomMargin = dp(8) })
        addView(send, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.BOTTOM or Gravity.END).apply { rightMargin = dp(8); bottomMargin = dp(8) })
    }
    /** The model's sheet is up: the box stays as it is. */
    private var picking = false

    private fun dp(v: Int) = Ui.dp(a, v)

    private fun say(t: String) = android.widget.Toast.makeText(a, t, android.widget.Toast.LENGTH_SHORT).show()

    private fun count(p: Talk.Page) { pics = minOf(p.pictures, Talk.PICS); light() }

    /** The pictures' button: lit until tapped again, on every page; then how many go. */
    private fun light() {
        val on = Ai.look(a)
        val n = if (on) pics else 0
        val col = if (on) Ui.ACCENT else Ui.MUTED
        picture.removeAllViews()
        picture.addView(View(a).apply { foreground = Centered(Ico.of(a, R.drawable.ic_image, col), dp(22)) }, LinearLayout.LayoutParams(dp(24), dp(24)))
        if (n > 0) picture.addView(Ui.text(a, "$n", 14f, col, bold = true), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) })
        picture.background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x1F000000),
            Ui.round(a, if (on) LIT else TAG, 18), null)
        picture.contentDescription = if (n > 0) "带 $n 张图片" else if (on) "带图片" else "带上图片"
        picture.isSelected = on
        picture.layoutParams = picture.layoutParams.apply { width = dp(if (n > 0) 56 else 36) }
        spread()
    }

    private fun bulb() {
        val on = Ai.think(a)
        think.foreground = Centered(Ico.of(a, R.drawable.ic_think, if (on) Ui.ACCENT else Ui.MUTED), dp(22))
        think.background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x1F000000),
            Ui.round(a, if (on) LIT else TAG, 18), null)
        think.contentDescription = if (on) "关闭思考" else "开启思考"
        think.isSelected = on
    }

    private fun spread() {
        // What is at the right of the words, or of the model: 发送, and the pictures' button.
        val end = 52 + if (read == null) 0 else if (pics > 0 && Ai.look(a)) 60 else 40
        val on = input.hasFocus() || input.text.isNotEmpty() || picking
        model.visibility = if (on) View.VISIBLE else View.GONE
        val can = read != null && Ai.using(a)?.let { (p, m) -> Ai.thinks(a, p, m) } == true
        think.visibility = if (on && can) View.VISIBLE else View.GONE
        (model.layoutParams as FrameLayout.LayoutParams).rightMargin = dp(end + if (can) 48 else 4)
        input.setPadding(dp(16), dp(16), dp(if (on) 16 else end), dp(if (on) 4 else 16))
        (input.layoutParams as FrameLayout.LayoutParams).bottomMargin = if (on) dp(44) else 0
        input.requestLayout()
    }

    fun show() {
        val foot = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            addView(sumUp, LinearLayout.LayoutParams(-2, dp(32)).apply { bottomMargin = dp(12) })
            addView(field, LinearLayout.LayoutParams(-1, -2))
        }
        sheet.bottom(foot)
        talk.onChange = { more -> if (more) grow() else paint() }
        sheet.onClose { talk.onChange = null }
        paint()
        light()
        bulb()
        if (Ai.look(a)) read?.invoke(0, ::count, { })
        sheet.show()
        toLast()
    }

    private fun ask(words: String) {
        if (words.isEmpty() || talk.busy) return
        // On the home page, what is found on the phone needs no AI.
        if (read == null && talk.findSites(a.applicationContext, words)) { input.setText(""); return }
        val (p, m) = Ai.using(a) ?: run { pick(); return }
        // 总结页面 leaves what is being written.
        if (words == input.text.toString().trim()) input.setText("")
        val c = a.applicationContext
        if (read != null) {
            // As many as there are by then: more may have loaded.
            talk.askPage(c, p, m, words, if (Ai.look(a)) Talk.PICS else 0) { n, ok, bad -> read.invoke(n, { count(it); ok(it) }, bad) }
        } else talk.askSites(c, p, m, words)
        sheet.toEnd()
    }

    private fun pick() {
        picking = true
        AiModels.pick(a) { picking = false; if (sheet.showing) { sheet.focus(); paint(); spread() } }
    }

    // ---- what was said ----

    private fun grow() {
        val follow = sheet.atEnd()
        growing?.text = format(talk.items.lastOrNull()?.text.orEmpty())
        if (follow) sheet.toEnd()
    }

    private fun name() {
        val u = Ai.using(a)
        model.text = u?.second ?: "选择模型"
        // Not known yet whether its thinking can be turned off: the service's list tells.
        if (read != null && !asked && u != null && Ai.thinks(a, u.first, u.second) == null) { asked = true; Ai.models(a.applicationContext, u.first, null, { spread() }, { }) }
        spread()
    }
    private var asked = false

    /** Until some of the answer comes. */
    private fun waiting() = if (talk.thinking) "思考中…" else "…"

    private fun paint() {
        name()
        send.foreground = Centered(Ico.of(a, if (talk.busy) R.drawable.ic_stop else R.drawable.ic_send, Ui.CARD), dp(20))
        send.contentDescription = if (talk.busy) "停止" else "发送"
        sumUp.visibility = if (read != null) View.VISIBLE else View.GONE
        sumUp.isEnabled = !talk.busy
        sumUp.alpha = if (talk.busy) 0.38f else 1f
        val follow = sheet.atEnd()
        growing = null
        val box = sheet.box
        box.removeAllViews()
        if (talk.items.isEmpty()) box.addView(Ui.text(a, hello, 22f, Ui.FG).apply {
            gravity = Gravity.CENTER
            // Too little room over a high keyboard: not squeezed in.
            addOnLayoutChangeListener { v, _, t, _, b, _, _, _, _ -> v.alpha = if (b - t < dp(48)) 0f else 1f }
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        talk.items.forEach { i -> box.addView(view(i), place(i)) }
        if (talk.busy && talk.items.lastOrNull()?.kind == Talk.Kind.ME) box.addView(bubble(waiting()), place(null))
        if (follow || talk.busy || talk.items.lastOrNull()?.kind == Talk.Kind.SITES) toLast()
    }

    /** To the end; of the sites found, to the first: the best are first. */
    private fun toLast() {
        if (talk.items.lastOrNull()?.kind == Talk.Kind.SITES) sheet.toTop(sheet.box.getChildAt(talk.items.size - 2)) else sheet.toEnd()
    }

    private fun place(i: Talk.Item?) = LinearLayout.LayoutParams(if (i?.kind == Talk.Kind.SITES) -1 else -2, -2).apply {
        bottomMargin = dp(12)
        gravity = if (i?.kind == Talk.Kind.ME) Gravity.END else Gravity.START
        if (i?.kind == Talk.Kind.ME) leftMargin = dp(48)
    }

    private fun bubble(s: CharSequence) = Ui.text(a, "", 14f, Ui.FG).apply {
        text = s
        setLineSpacing(0f, 1.2f)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = Ui.round(a, Ui.CARD, 20)
    }

    private fun view(i: Talk.Item): View = when (i.kind) {
        Talk.Kind.ME -> bubble(i.text).apply { setTextColor(Ui.CARD); background = Ui.round(a, Ui.ACCENT, 20); setPadding(dp(16), dp(10), dp(16), dp(10)) }
        Talk.Kind.AI -> bubble(if (i.text.isEmpty()) waiting() else format(i.text)).apply {
            // Long press: part of it, to copy.
            setTextIsSelectable(true)
            if (i === talk.items.last()) growing = this
        }
        Talk.Kind.NOTE -> Ui.text(a, i.text, 12f, Ui.MUTED).apply { setPadding(dp(4), 0, dp(4), 0) }
        Talk.Kind.SITES -> Rows(a).apply {
            i.sites.forEach { s ->
                val icon = ImageView(a).apply {
                    val b = Icons.peek(a, s.url)
                    if (b != null) setImageBitmap(b) else setImageDrawable(Ico.of(a, R.drawable.ic_web, Ui.MUTED))
                    background = Ui.round(a, 0, 6); clipToOutline = true
                }
                item(s.title, s.tags.joinToString(" · ").ifEmpty { Icons.host(s.url) }, lead = icon) { sheet.close(); open(s) }
            }
        }
    }

    companion object {
        private val TAG = 0xFFE3E8F7.toInt()
        private val LIT = 0xFFAFDAE7.toInt()

        /** The little an answer is marked up with: headings, **bold**, `code` and lists. Links stay words. */
        fun format(s: String): CharSequence {
            val out = SpannableStringBuilder()
            s.lines().forEachIndexed { n, raw ->
                if (n > 0) out.append("\n")
                val from = out.length
                val head = Regex("^#{1,6}\\s+").find(raw)
                val dot = Regex("^\\s*[-*•]\\s+").find(raw)
                var rest = raw.substring((head ?: dot)?.value?.length ?: 0)
                while (true) {
                    val m = Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`").find(rest) ?: break
                    out.append(rest.substring(0, m.range.first))
                    val at = out.length
                    val bold = m.groupValues[1].isNotEmpty()
                    out.append(if (bold) m.groupValues[1] else m.groupValues[2])
                    out.setSpan(if (bold) StyleSpan(Typeface.BOLD) else TypefaceSpan("monospace"), at, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    rest = rest.substring(m.range.last + 1)
                }
                out.append(rest)
                if (head != null) out.setSpan(StyleSpan(Typeface.BOLD), from, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (dot != null && out.length > from) out.setSpan(BulletSpan(24), from, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            return out
        }
    }
}
