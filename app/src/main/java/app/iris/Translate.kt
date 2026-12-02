package app.iris

import android.app.Activity
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.TranslationsController

/**
 * 翻译 (Firefox's own, done on the phone: nothing of the page leaves it). From the page's language
 * (found by itself, can be changed) to the user's choice (remembered); the language models are
 * downloaded the first time a pair needs them, after the user is told how much.
 */
object Translate {
    /** What each tab's translation is (from Gecko). */
    val state = java.util.WeakHashMap<GeckoSession, TranslationsController.SessionTranslation.TranslationState>()

    /** Translated now (a pair asked for, the page changed). */
    fun isOn(s: GeckoSession) = state[s]?.let { it.requestedTranslationPair != null && it.hasVisibleChange } == true

    fun watch(s: GeckoSession) {
        s.translationsSessionDelegate = object : TranslationsController.SessionTranslation.Delegate {
            override fun onTranslationStateChange(session: GeckoSession, translationState: TranslationsController.SessionTranslation.TranslationState?) {
                if (translationState == null) state.remove(session) else state[session] = translationState
            }
        }
    }

    fun restore(s: GeckoSession) { s.sessionTranslation?.restoreOriginalPage() }

    private fun prefs(c: Context) = c.getSharedPreferences("translate", Context.MODE_PRIVATE)

    private fun toast(a: Activity, t: String) = a.runOnUiThread { android.widget.Toast.makeText(a, t, android.widget.Toast.LENGTH_SHORT).show() }

    private fun name(l: TranslationsController.Language) = l.localizedDisplayName?.takeIf { it.isNotBlank() } ?: l.code

    fun sheet(a: Activity, s: GeckoSession) {
        TranslationsController.RuntimeTranslation.isTranslationsEngineSupported().accept({ ok ->
            if (ok != true) { toast(a, "这台手机用不了翻译"); return@accept }
            TranslationsController.RuntimeTranslation.listSupportedLanguages().accept({ sup ->
                val from = sup?.fromLanguages.orEmpty()
                val to = sup?.toLanguages.orEmpty()
                if (from.isEmpty() || to.isEmpty()) { toast(a, "没有可用的翻译语言"); return@accept }
                a.runOnUiThread { open(a, s, from, to) }
            }, { toast(a, "取不到翻译语言"); null })
        }, { toast(a, "这台手机用不了翻译"); null })
    }

    private fun open(a: Activity, s: GeckoSession, from: List<TranslationsController.Language>, to: List<TranslationsController.Language>) {
        val found = state[s]?.detectedLanguages?.docLangTag
        fun match(list: List<TranslationsController.Language>, tag: String?): TranslationsController.Language? {
            if (tag.isNullOrBlank()) return null
            return list.firstOrNull { it.code.equals(tag, true) } ?: list.firstOrNull { it.code.substringBefore('-').equals(tag.substringBefore('-'), true) }
        }
        var src = match(from, found) ?: from.first()
        val saved = prefs(a).getString("to", null)
        val sys = java.util.Locale.getDefault().toLanguageTag()
        var dst = match(to, saved) ?: match(to, sys) ?: to.first()

        val sh = Sheet(a, "翻译")
        fun select(label: String): Pair<TextView, TextView> {
            sh.label(label)
            val row = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = Ui.round(a, Ui.FIELD, 12); foreground = Ui.ripple(a); clipToOutline = true
                setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 6), 0)
            }
            val v = Ui.text(a, "", 15f, Ui.FG)
            row.addView(v, LinearLayout.LayoutParams(0, -2, 1f))
            val note = Ui.text(a, "", 11f, Ui.MUTED)
            row.addView(note, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = Ui.dp(a, 6) })
            row.addView(Ico.view(a, R.drawable.ic_expand, Ui.MUTED, 22), LinearLayout.LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28)))
            sh.box.addView(row, LinearLayout.LayoutParams(-1, Ui.dp(a, 44)))
            return v to note
        }
        val (srcView, srcNote) = select("原文")
        val (dstView, _) = select("译成")
        val size = Ui.text(a, "", 12f, Ui.MUTED)
        sh.box.addView(size, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 12) })
        val go = Ui.text(a, "翻译", 15f, Ui.ACCENT, bold = true).apply { setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 4), 0); gravity = Gravity.CENTER }
        val cancel = Ui.text(a, "取消", 15f, Ui.MUTED).apply { setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0); gravity = Gravity.CENTER }
        val buttons = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        buttons.addView(cancel, LinearLayout.LayoutParams(-2, Ui.dp(a, 44)))
        buttons.addView(go, LinearLayout.LayoutParams(-2, Ui.dp(a, 44)))
        sh.box.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 8) })

        fun paint() {
            srcView.text = name(src)
            srcNote.text = if (match(from, found)?.code == src.code) "自动识别" else ""
            dstView.text = name(dst)
            size.visibility = View.GONE
            go.text = "翻译"
            val pair = src to dst
            TranslationsController.RuntimeTranslation.checkPairDownloadSize(src.code, dst.code).accept({ bytes ->
                a.runOnUiThread {
                    if (pair != (src to dst)) return@runOnUiThread
                    val b = bytes ?: 0L
                    if (b > 0) {
                        size.text = "首次需下载 ${name(src)} → ${name(dst)} 模型，约 ${Math.max(1L, Math.round(b / 1048576.0))} MB"
                        size.visibility = View.VISIBLE
                        go.text = "下载并翻译"
                    }
                }
            }, { null })
        }
        (srcView.parent as View).setOnClickListener { choose(a, "原文", from, src.code) { src = it; paint() } }
        (dstView.parent as View).setOnClickListener { choose(a, "译成", to, dst.code) { dst = it; prefs(a).edit().putString("to", it.code).apply(); paint() } }
        cancel.setOnClickListener { sh.close() }
        go.setOnClickListener {
            prefs(a).edit().putString("to", dst.code).apply()
            sh.close()
            if (src.code.substringBefore('-').equals(dst.code.substringBefore('-'), true)) { toast(a, "原文和译成是同一种语言"); return@setOnClickListener }
            val t = s.sessionTranslation ?: run { toast(a, "这个页面翻译不了"); return@setOnClickListener }
            toast(a, if (go.text == "下载并翻译") "正在下载模型并翻译…" else "正在翻译…")
            t.translate(src.code, dst.code, null).accept({ }, { e -> toast(a, "翻译失败：" + (e?.message ?: "")); null })
        }
        paint()
        sh.show()
    }

    /** A list of languages; the chosen one ticked. */
    private fun choose(a: Activity, title: String, list: List<TranslationsController.Language>, now: String, done: (TranslationsController.Language) -> Unit) {
        val sh = Sheet(a, title)
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        list.sortedBy { if (it.code == now) 0 else 1 }.forEach { l ->
            val on = l.code == now
            val row = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(Ui.dp(a, 10), 0, Ui.dp(a, 10), 0)
                background = if (on) Ui.round(a, 0xFFE3F0F5.toInt(), 10) else Ui.ripple(a)
                setOnClickListener { sh.close(); done(l) }
            }
            row.addView(Ui.text(a, name(l), 15f, if (on) Ui.ACCENT else Ui.FG), LinearLayout.LayoutParams(0, -2, 1f))
            if (on) row.addView(Ico.view(a, R.drawable.ic_check, Ui.ACCENT, 20), LinearLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24)))
            col.addView(row, LinearLayout.LayoutParams(-1, Ui.dp(a, 44)))
        }
        val scroll = object : android.widget.ScrollView(a) {
            override fun onMeasure(w: Int, h: Int) {
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec((a.resources.displayMetrics.heightPixels * 0.6f).toInt(), View.MeasureSpec.AT_MOST))
            }
        }
        scroll.addView(col)
        sh.box.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        sh.show()
    }
}
