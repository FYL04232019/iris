package app.iris

import android.app.Activity
import android.content.Intent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 选择模型: every service with a key, under its name the models ticked for it in 设置 (none ticked: all
 * it has, asked for as the sheet opens); one tapped is the model from then on. A service that gives no
 * list has a box to write a name in. 管理模型, last: to 设置, where they are ticked.
 */
object AiModels {
    /** [done]: the sheet has gone, whether one was picked or not. No key yet: to where it is typed. */
    fun pick(a: Activity, done: () -> Unit) {
        val ready = Ai.ready(a)
        if (ready.isEmpty()) {
            manage(a)
            done()
            return
        }
        val s = Sheet(a, "选择模型")
        val calls = ready.mapNotNull { p -> group(a, s, p) }
        s.box.addView(Rows(a).apply { item("管理模型", trail = Rows.arrow(a)) { s.close(); manage(a) } },
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Ui.dp(a, 16) })
        s.onClose { calls.forEach { it.stop() } }
        s.afterClose = done
        s.show()
    }

    private fun manage(a: Activity) = a.startActivity(Intent(a, SettingsActivity::class.java).putExtra(SettingsActivity.AI, true))

    private fun group(a: Activity, s: Sheet, p: Ai.Provider): Ai.Call? {
        fun dp(v: Int) = Ui.dp(a, v)
        val state = Ui.text(a, "获取中…", 12f, Ui.MUTED)
        s.box.addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(Ui.text(a, p.name, 12f, Ui.FG, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(state, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        val rows = Rows(a)
        s.box.addView(rows, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })

        fun choose(m: String) { Ai.use(a, p, m); s.close() }
        /** [got]: those ticked, or what the service has; the one in use is there in any case. */
        fun fill(got: List<String>, write: Boolean) {
            rows.removeAllViews()
            val now = Ai.using(a)?.takeIf { it.first.id == p.id }?.second
            (listOfNotNull(now?.takeIf { it !in got }) + got).forEach { m ->
                rows.item(m, trail = Rows.radio(a, m == now), middle = true) { choose(m) }
            }
            if (write) rows.addView(writing(a) { m -> Ai.tick(a, p.id, listOf(m)); choose(m) })
        }
        val ticked = Ai.ticked(a, p.id)
        fill(ticked, false)
        if (ticked.isNotEmpty()) { state.visibility = View.GONE; return null }
        return Ai.models(a, p, got = { state.visibility = View.GONE; fill(it, false) }, bad = { why -> state.text = why; fill(emptyList(), true) })
    }

    /** A row to write a model's name in (its first child), ＋ at its end. */
    fun writing(a: Activity, go: (String) -> Unit): LinearLayout {
        fun dp(v: Int) = Ui.dp(a, v)
        val e = EditText(a).apply {
            hint = "手填模型名"
            textSize = 15f
            background = null
            setSingleLine()
            setPadding(0, 0, 0, 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        fun take() { e.text.toString().trim().takeIf { it.isNotEmpty() }?.let { e.setText(""); go(it) } }
        e.setOnEditorActionListener { _: TextView, _, _ -> take(); true }
        return LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false
            setPadding(dp(16), 0, dp(12), 0)
            addView(e, LinearLayout.LayoutParams(0, dp(56), 1f))
            addView(Ico.view(a, R.drawable.ic_add, Ui.FG, 24).apply {
                background = Ui.ripple(a); contentDescription = "添加"; setOnClickListener { take() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
    }
}
