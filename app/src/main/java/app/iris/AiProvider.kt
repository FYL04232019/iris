package app.iris

import android.app.Activity
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast

/**
 * One service (设置 → AI → 服务商): its name, address and key, and its models: those ticked are the ones
 * 选择模型 lists. A key typed, the service is asked for its models at once; ⟳ asks again. Nothing is kept
 * before 保存.
 */
object AiProvider {
    /** [p] null: a new one of the user's own. [done]: kept or deleted, the list is to be drawn again. */
    fun show(a: Activity, p: Ai.Provider?, done: () -> Unit) {
        fun dp(v: Int) = Ui.dp(a, v)
        val had = p != null && Ai.hasKey(a, p.id)
        val s = Sheet(a, p?.name ?: "自定义").apply { tall = true }

        fun field(label: String, hint: String, value: String, uri: Boolean = false): EditText {
            val l = Ui.text(a, label, 12f, Ui.FG, bold = true)
            s.box.addView(l, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(4) })
            return s.field(hint, value, uri).apply {
                background = Ui.round(a, Ui.CARD, 16)
                setPadding(dp(16), 0, dp(16), 0)
                id = View.generateViewId()
                l.labelFor = id
            }
        }
        val name = field("名称", "", p?.name.orEmpty())
        val base = field("接口地址", "https://", p?.base.orEmpty(), uri = true)
        // Never shown again once kept; the keyboard is asked not to learn it.
        val key = field("API Key", if (had) "已设置（留空不改）" else "粘贴 API Key", "").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            typeface = android.graphics.Typeface.DEFAULT
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }

        // ---- the models ----
        val state = Ui.text(a, "", 12f, Ui.MUTED)
        val again = View(a).apply { contentDescription = "重新获取模型" }
        s.box.addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false
            addView(Ui.text(a, "模型", 12f, Ui.FG, bold = true), LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(16) })
            addView(state.apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(again, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = -dp(4) })
        })
        val rows = Rows(a)
        s.box.addView(rows, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        /** Shown in this order: those ticked before or written by hand, then what the service has. */
        val mine = LinkedHashSet(p?.let { Ai.ticked(a, it.id) }.orEmpty())
        val ticked = HashSet(mine)
        var got = emptyList<String>()
        fun all() = (mine + got).distinct()
        lateinit var hand: LinearLayout
        fun draw() {
            // The box to write in stays where it is: it may be being written in.
            while (rows.childCount > 1) rows.removeViewAt(0)
            all().forEach { m ->
                val mark = Rows.check(a, m in ticked)
                val r = rows.item(m, trail = mark, middle = true)
                r.isSelected = m in ticked
                r.setOnClickListener {
                    if (!ticked.add(m)) ticked.remove(m)
                    mark.foreground = Rows.Check(a, m in ticked)
                    r.isSelected = m in ticked
                }
                rows.removeView(r)
                rows.addView(r, rows.childCount - 1)
            }
        }
        fun write(m: String) { mine += m; ticked += m; draw() }
        hand = AiModels.writing(a) { write(it) }
        rows.addView(hand)
        draw()

        // ---- asking for them ----
        /** The address as written: the one kept, or a new one that will do (null: it will not). */
        fun address(): String? = base.text.toString().trim().let { t -> if (p != null && t == p.base) t else Ai.address(t) }
        fun typed(): String? = Ai.tidy(key.text)?.takeIf { it.isNotEmpty() }
        /** The key kept was given for the address kept: it does not go to another one. */
        fun usable() = typed() != null || had && key.text.isBlank() && address() == p!!.base
        fun say(t: String) {
            state.text = t
            again.foreground = Centered(Ico.of(a, R.drawable.ic_refresh, if (usable()) Ui.FG else Ui.LINE), dp(24))
            again.isEnabled = usable()
        }
        var call: Ai.Call? = null
        fun ask() {
            call?.stop(); call = null
            if (!usable()) { say("需要 API Key"); return }
            val u = address() ?: run { say("接口地址要以 https:// 开头"); return }
            say("获取中…")
            call = Ai.models(a, Ai.Provider(p?.id.orEmpty(), "", u), typed(), { got = it; say(""); draw() }, { why -> say(why) })
        }
        // Once the typing pauses: a key is pasted, mostly.
        val soon = Runnable { ask() }
        fun changed() {
            call?.stop(); call = null
            key.removeCallbacks(soon)
            say(if (usable()) "" else "需要 API Key")
            if (usable()) key.postDelayed(soon, 800)
        }
        val watch = object : android.text.TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, st: Int, b: Int, n: Int) {}
            override fun onTextChanged(t: CharSequence?, st: Int, b: Int, n: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) = changed()
        }
        key.addTextChangedListener(watch)
        base.addTextChangedListener(object : android.text.TextWatcher by watch {
            // What the old address had is not what this one has.
            override fun afterTextChanged(e: android.text.Editable?) { if (got.isNotEmpty()) { got = emptyList(); draw() }; changed() }
        })
        again.background = Ui.ripple(a)
        again.setOnClickListener { key.removeCallbacks(soon); ask() }
        s.onClose { key.removeCallbacks(soon); call?.stop() }
        ask()

        fun no(why: String): Boolean { Toast.makeText(a, why, Toast.LENGTH_SHORT).show(); return false }
        fun save(): Boolean {
            val n = name.text.toString().trim().ifEmpty { return no("请填名称") }
            val u = address() ?: return no("接口地址要以 https:// 开头")
            val k = Ai.tidy(key.text) ?: return no("API Key 里有不能用的字")
            if (k.isEmpty() && !usable()) return no(if (had) "换了地址，请重新填 API Key" else "请填 API Key")
            // A name written and not yet added is meant too.
            (hand.getChildAt(0) as EditText).text.toString().trim().takeIf { it.isNotEmpty() }?.let { mine += it; ticked += it }
            val id = p?.id ?: Ai.newId()
            // The key first: were it not kept, the old one must not go to the new address.
            if (k.isNotEmpty() && !Ai.setKey(a, id, k)) return no("没能加密保存")
            val now = Ai.putCustom(a, id, n, u)
            val keep = all().filter { it in ticked }
            Ai.tick(a, id, keep)
            // None picked so far: the first one, so that it can be asked at once.
            if (Ai.using(a) == null) keep.firstOrNull()?.let { Ai.use(a, now, it) }
            done()
            return true
        }
        s.buttons("取消" to { true }, "保存" to { save() },
            left = if (p != null && (had || p.custom)) "删除" to { Ai.drop(a, p); done() } else null)
        s.show()
    }
}
