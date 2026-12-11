package app.iris

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 诊断 (实验功能): the log ([Diag]) as it grows, newest at the bottom; filtered by kind (错误 /
 * Iris / 引擎 / 脚本) and by words (a tab T3 / E12, a script's name, an address…); exported as a
 * text file, or cleared. Its two switches: 记录 (on: the log is kept) and 远程调试 (desktop
 * Firefox's about:debugging over USB).
 */
class DiagActivity : Activity() {
    private val shown = mutableListOf<Diag.E>()
    private var kind = 0
    private var words = ""
    private lateinit var list: ListView
    private lateinit var count: TextView
    private val kinds = listOf("全部", "错误", "Iris", "引擎", "脚本", "网络")
    private val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)

    private fun fits(e: Diag.E): Boolean {
        val k = when (kind) { 1 -> e.lv == "error" || e.lv == "warn"; 2 -> e.src == "Iris"; 3 -> e.src == "引擎"; 4 -> e.src == "脚本"; 5 -> e.src == "网络"; else -> true }
        if (!k) return false
        if (words.isBlank()) return true
        return words.split(' ').filter { it.isNotBlank() }.all { w -> e.text.contains(w, true) || e.url.contains(w, true) || e.tab.equals(w, true) }
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val v = (old as? TextView) ?: TextView(this@DiagActivity).apply {
                textSize = 12f
                typeface = Typeface.MONOSPACE
                setPadding(Ui.dp(context, 12), Ui.dp(context, 6), Ui.dp(context, 12), Ui.dp(context, 6))
                setTextIsSelectable(false)
            }
            val e = shown[i]
            val color = when (e.lv) { "error" -> Ui.DANGER; "warn" -> 0xFFB45309.toInt(); else -> Ui.FG }
            val tag = e.src + if (e.tab.isNotEmpty()) "·" + e.tab else ""
            val sb = SpannableStringBuilder()
            fun put(t: String, c: Int) { val a = sb.length; sb.append(t); sb.setSpan(ForegroundColorSpan(c), a, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            put(time.format(Date(e.t)) + " ", Ui.MUTED)
            put("[$tag] ", when (e.src) { "Iris" -> Ui.ACCENT; "脚本" -> 0xFF7E3FC4.toInt(); "网络" -> 0xFF0E7490.toInt(); else -> 0xFF2E7D3A.toInt() })
            put(e.text, color)
            if (e.url.isNotEmpty()) put("\n" + e.url, Ui.MUTED)
            v.text = sb
            v.setBackgroundColor(if (i % 2 == 0) Ui.CARD else 0xFFF7F9FB.toInt())
            return v
        }
    }

    private fun refill() {
        shown.clear()
        shown.addAll(Diag.all().filter(::fits))
        adapter.notifyDataSetChanged()
        count.text = "${shown.size} 条"
        list.setSelection(shown.size - 1)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.BG) }
        val head = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        root.addView(head)

        // Back · 诊断 · count · 导出 · 清空
        val bar = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 8), Ui.dp(c, 4)) }
        fun icon(res: Int, go: () -> Unit) = Ico.view(c, res, Ui.FG, 24).apply { background = Ui.ripple(c); setOnClickListener { go() } }
            .also { bar.addView(it, LinearLayout.LayoutParams(Ui.dp(c, 48), Ui.dp(c, 48))) }
        icon(R.drawable.ic_back) { finish() }
        bar.addView(Ui.text(c, "诊断", 18f, Ui.FG, bold = true), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = Ui.dp(c, 4) })
        count = Ui.text(c, "", 12f, Ui.MUTED)
        bar.addView(count, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = Ui.dp(c, 8) })
        // The engine's own errors of the last minute (not pages' console output), into the list.
        icon(R.drawable.ic_bug) { GeckoLog.recent(60) { refill() } }
        icon(R.drawable.ic_export) { export() }
        icon(R.drawable.ic_delete) {
            Sheet(c, "清空诊断记录？").apply {
                buttons("取消" to { true }, "清空" to { Diag.clear(); refill(); true })
            }.show()
        }
        head.addView(bar)

        // 记录 · 远程调试
        val switches = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(c, Ui.CARD, 14)
            setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 8), 0)
        }
        fun switch(label: String, on: Boolean, flip: (Boolean) -> Unit) {
            val sw = Sheet.Toggle(c, on)
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setOnClickListener { sw.set(!sw.on); flip(sw.on) }
            }
            row.addView(Ui.text(c, label, 14f, Ui.FG), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(sw, LinearLayout.LayoutParams(Ui.dp(c, 52), Ui.dp(c, 32)))
            sw.setOnClickListener { sw.set(!sw.on); flip(sw.on) }
            switches.addView(row, LinearLayout.LayoutParams(-1, Ui.dp(c, 56)))
        }
        switch("记录", Diag.on(c)) { Diag.setRec(c, it) }
        switch("远程调试（电脑 Firefox 的 about:debugging，USB 连接）", Diag.remote(c)) { Diag.setRemote(c, it) }
        head.addView(switches, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = Ui.dp(c, 12); rightMargin = Ui.dp(c, 12); bottomMargin = Ui.dp(c, 8) })

        // 全部 / 错误 / Iris / 引擎 / 脚本, then words.
        val chips = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0) }
        fun paintChips() {
            for (i in 0 until chips.childCount) {
                val t = chips.getChildAt(i) as TextView
                t.background = Ui.round(c, if (i == kind) Ui.ACCENT else Ui.CARD, 16)
                t.setTextColor(if (i == kind) Ui.CARD else Ui.FG)
            }
        }
        kinds.forEachIndexed { i, k ->
            chips.addView(Ui.text(c, k, 13f).apply {
                gravity = Gravity.CENTER
                setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0)
                setOnClickListener { kind = i; paintChips(); refill() }
            }, LinearLayout.LayoutParams(-2, Ui.dp(c, 32)).apply { rightMargin = Ui.dp(c, 6) })
        }
        paintChips()
        head.addView(android.widget.HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        val find = EditText(c).apply {
            hint = "筛选：标签 T3 / E12、脚本名、网址、字…"
            setSingleLine()
            textSize = 14f
            background = Ui.round(c, Ui.CARD, 10)
            setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { words = s?.toString().orEmpty(); refill() }
            })
        }
        head.addView(find, LinearLayout.LayoutParams(-1, Ui.dp(c, 56)).apply { leftMargin = Ui.dp(c, 12); rightMargin = Ui.dp(c, 12); topMargin = Ui.dp(c, 8); bottomMargin = Ui.dp(c, 8) })

        list = ListView(c).apply {
            adapter = this@DiagActivity.adapter
            divider = null
            transcriptMode = ListView.TRANSCRIPT_MODE_NORMAL
            isFastScrollEnabled = true
            // A long press: the line, copied.
            setOnItemLongClickListener { _, _, i, _ ->
                val e = shown[i]
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("诊断", e.line()))
                android.widget.Toast.makeText(c, "已复制这一条", android.widget.Toast.LENGTH_SHORT).show()
                true
            }
        }
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        Ui.fitBars(root, head, 0)
        setContentView(root)
        Ui.darkBarIcons(this)
        if (!Lab.on(c)) count.text = "实验功能没开"
        refill()
    }

    override fun onResume() {
        super.onResume()
        Diag.onAdd = { e -> if (fits(e)) { shown.add(e); adapter.notifyDataSetChanged(); count.text = "${shown.size} 条" } }
        refill()
    }

    override fun onPause() {
        super.onPause()
        Diag.onAdd = null
    }

    private fun export() {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date())
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/plain").putExtra(Intent.EXTRA_TITLE, "iris-诊断-$stamp.txt"), EXPORT)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK || requestCode != EXPORT) return
        runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Diag.text(this).toByteArray()) } }
            .onSuccess { android.widget.Toast.makeText(this, "已导出", android.widget.Toast.LENGTH_SHORT).show() }
            .onFailure { android.widget.Toast.makeText(this, "导出失败：${it.message}", android.widget.Toast.LENGTH_LONG).show() }
    }

    companion object { const val EXPORT = 31 }
}
