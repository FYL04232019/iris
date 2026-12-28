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
 * 选择模型: every service with a key, its models under its name, asked for as the sheet opens; one
 * tapped is the model from then on. A service that gives no list has a box to write a name in.
 */
object AiModels {
    /** [done]: the sheet has gone, whether one was picked or not. No key yet: to where it is typed. */
    fun pick(a: Activity, done: () -> Unit) {
        val ready = Ai.ready(a)
        if (ready.isEmpty()) {
            a.startActivity(Intent(a, SettingsActivity::class.java).putExtra(SettingsActivity.AI, true))
            done()
            return
        }
        val s = Sheet(a, "选择模型")
        val calls = ready.map { p -> group(a, s, p) }
        s.onClose { calls.forEach { it.stop() } }
        s.afterClose = done
        s.show()
    }

    private fun group(a: Activity, s: Sheet, p: Ai.Provider): Ai.Call {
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
        /** [got]: what the service has; what is in use or was written by hand is there in any case. */
        fun fill(got: List<String>, write: Boolean) {
            rows.removeAllViews()
            val now = Ai.using(a)?.takeIf { it.first.id == p.id }?.second
            (listOfNotNull(now?.takeIf { it !in got }) + Ai.byHand(a, p.id) + got).distinct().forEach { m ->
                rows.item(m, trail = Rows.radio(a, m == now), middle = true) { choose(m) }
            }
            if (write) rows.addView(writing(a) { m -> Ai.addByHand(a, p.id, m); choose(m) })
        }
        fill(emptyList(), false)
        return Ai.models(a, p, { state.visibility = View.GONE; fill(it, false) }, { why -> state.text = why; fill(emptyList(), true) })
    }

    /** A row to write a model's name in, ＋ at its end. */
    private fun writing(a: Activity, go: (String) -> Unit): View {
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
        fun take() { e.text.toString().trim().takeIf { it.isNotEmpty() }?.let(go) }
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
