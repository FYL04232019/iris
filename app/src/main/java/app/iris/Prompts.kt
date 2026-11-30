package app.iris

import android.content.Intent
import android.net.Uri
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse

/**
 * What a page asks of the user (alert, confirm, prompt, <select>, file upload, leaving a page),
 * shown in Iris's own sheet. Without this GeckoView shows nothing and a <select> does not open.
 */
class Prompts(private val a: BrowserActivity) : PromptDelegate {

    override fun onAlertPrompt(session: GeckoSession, prompt: PromptDelegate.AlertPrompt): GeckoResult<PromptResponse> {
        val r = GeckoResult<PromptResponse>()
        val s = Sheet(a, prompt.title?.takeIf { it.isNotBlank() } ?: "网页提示")
        s.note(prompt.message ?: "")
        s.buttons("知道了" to { true })
        s.onClose { if (!prompt.isComplete) r.complete(prompt.dismiss()) }
        s.show()
        return r
    }

    override fun onButtonPrompt(session: GeckoSession, prompt: PromptDelegate.ButtonPrompt): GeckoResult<PromptResponse> {
        val r = GeckoResult<PromptResponse>()
        val s = Sheet(a, prompt.title?.takeIf { it.isNotBlank() } ?: "网页询问")
        s.note(prompt.message ?: "")
        s.buttons(
            "取消" to { r.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.NEGATIVE)); true },
            "确定" to { r.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.POSITIVE)); true },
        )
        s.onClose { if (!prompt.isComplete) r.complete(prompt.dismiss()) }
        s.show()
        return r
    }

    override fun onTextPrompt(session: GeckoSession, prompt: PromptDelegate.TextPrompt): GeckoResult<PromptResponse> {
        val r = GeckoResult<PromptResponse>()
        val s = Sheet(a, prompt.title?.takeIf { it.isNotBlank() } ?: "网页询问")
        if (!prompt.message.isNullOrBlank()) s.note(prompt.message!!)
        val f = s.field("", prompt.defaultValue ?: "")
        s.buttons(
            "取消" to { r.complete(prompt.dismiss()); true },
            "确定" to { r.complete(prompt.confirm(f.text.toString())); true },
        )
        s.onClose { if (!prompt.isComplete) r.complete(prompt.dismiss()) }
        s.show()
        return r
    }

    override fun onChoicePrompt(session: GeckoSession, prompt: PromptDelegate.ChoicePrompt): GeckoResult<PromptResponse> {
        val r = GeckoResult<PromptResponse>()
        val multiple = prompt.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE
        val s = Sheet(a, prompt.title?.takeIf { it.isNotBlank() })
        val chosen = mutableSetOf<PromptDelegate.ChoicePrompt.Choice>()
        val list = android.widget.LinearLayout(a).apply { orientation = android.widget.LinearLayout.VERTICAL }
        fun add(items: Array<PromptDelegate.ChoicePrompt.Choice>, indent: Int) {
            items.forEach { ch ->
                if (ch.separator) return@forEach
                if (ch.items != null) {
                    list.addView(Ui.text(a, ch.label, 12f, Ui.MUTED, bold = true), android.widget.LinearLayout.LayoutParams(-1, Ui.dp(a, 32)))
                    add(ch.items!!, indent + 1)
                    return@forEach
                }
                if (ch.selected) chosen += ch
                val t = Ui.text(a, (if (multiple) (if (ch.selected) "☑ " else "☐ ") else if (ch.selected) "● " else "○ ") + ch.label, 15f,
                    if (ch.disabled) Ui.MUTED else Ui.FG).apply {
                    setPadding(Ui.dp(a, 4 + 12 * indent), 0, Ui.dp(a, 4), 0)
                    background = Ui.ripple(a)
                }
                if (!ch.disabled) t.setOnClickListener {
                    if (multiple) {
                        if (!chosen.remove(ch)) chosen += ch
                        t.text = (if (ch in chosen) "☑ " else "☐ ") + ch.label
                    } else {
                        r.complete(prompt.confirm(ch))
                        s.close()
                    }
                }
                list.addView(t, android.widget.LinearLayout.LayoutParams(-1, Ui.dp(a, 44)))
            }
        }
        add(prompt.choices, 0)
        s.box.addView(android.widget.ScrollView(a).apply { addView(list) },
            android.widget.LinearLayout.LayoutParams(-1, -2))
        // A long list scrolls instead of running off the screen.
        list.post {
            val max = (a.resources.displayMetrics.heightPixels * 0.6).toInt()
            val sv = list.parent as android.view.View
            if (sv.height > max) sv.layoutParams = sv.layoutParams.apply { height = max }
        }
        if (multiple) s.buttons("取消" to { r.complete(prompt.dismiss()); true }, "确定" to { r.complete(prompt.confirm(chosen.toTypedArray())); true })
        s.onClose { if (!prompt.isComplete) r.complete(prompt.dismiss()) }
        s.show()
        return r
    }

    override fun onFilePrompt(session: GeckoSession, prompt: PromptDelegate.FilePrompt): GeckoResult<PromptResponse> {
        val r = GeckoResult<PromptResponse>()
        val types = prompt.mimeTypes?.filter { it.contains('/') }?.toTypedArray() ?: emptyArray()
        val i = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(if (types.size == 1) types[0] else "*/*")
        if (types.size > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, types)
        if (prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        a.pickFiles(i) { picked: List<Uri> ->
            // GeckoView reads only files it can open by path: what the picker gives (content://) is
            // copied into Iris's cache first, under its own name, and that copy is handed over.
            val uris = picked.mapNotNull { copyIn(it) }
            r.complete(when {
                uris.isEmpty() -> prompt.dismiss()
                prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE -> prompt.confirm(a, uris.toTypedArray())
                else -> prompt.confirm(a, uris[0])
            })
        }
        return r
    }

    private fun copyIn(uri: Uri): Uri? = runCatching {
        if (uri.scheme == "file") return@runCatching uri
        Uploads.clean(a)
        var name = "file"
        a.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { name = it }
        }
        name = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val dir = java.io.File(Uploads.dir(a), System.currentTimeMillis().toString()).apply { mkdirs() }
        val out = java.io.File(dir, name)
        a.contentResolver.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
        Uri.fromFile(out)
    }.getOrNull()

    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: PromptDelegate.BeforeUnloadPrompt): GeckoResult<PromptResponse> {
        val r = GeckoResult<PromptResponse>()
        val s = Sheet(a, "离开这个页面？")
        s.note("页面上填的内容可能不会保存。")
        s.buttons(
            "留下" to { r.complete(prompt.confirm(AllowOrDeny.DENY)); true },
            "离开" to { r.complete(prompt.confirm(AllowOrDeny.ALLOW)); true },
        )
        s.onClose { if (!prompt.isComplete) r.complete(prompt.confirm(AllowOrDeny.DENY)) }
        s.show()
        return r
    }
}

/**
 * The copies of uploaded files (GeckoView takes only files by path). A page may read its file a
 * while after it was picked, so a copy is kept a day: older ones go when Iris starts and when
 * another file is picked.
 */
object Uploads {
    fun dir(c: android.content.Context) = java.io.File(c.cacheDir, "uploads")

    fun clean(c: android.content.Context) {
        val old = System.currentTimeMillis() - 24L * 3600_000
        dir(c).listFiles()?.forEach { if (it.lastModified() < old) it.deleteRecursively() }
    }
}
