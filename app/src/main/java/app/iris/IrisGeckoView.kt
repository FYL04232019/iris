package app.iris

import android.content.Context
import android.graphics.Insets
import android.util.SparseArray
import android.view.WindowInsets
import android.view.autofill.AutofillValue
import org.mozilla.geckoview.Autofill
import org.mozilla.geckoview.GeckoView

/**
 * GeckoView, with one fix for logins: GeckoView also reports a form's buttons (登录, 重置…) as
 * fillable fields, and the password manager may put the password in them — on show as the
 * button's text, and not in the password field (Mozilla bug 1724006). A value meant for a field
 * that is not a text field goes to the form's password field that got nothing instead, or nowhere.
 */
class IrisGeckoView(c: Context) : GeckoView(c) {

    /**
     * No top safe area for pages: Iris itself leaves the status bar's room (app mode) or keeps the
     * page below it (web mode). GeckoView otherwise passes the status bar on as
     * env(safe-area-inset-top) — not at first (the insets are not known yet), but in tabs opened
     * later — and a page padding its header by it got the room twice (a blank band above it).
     */
    private fun noTop(insets: WindowInsets): WindowInsets {
        if (android.os.Build.VERSION.SDK_INT < 30) return insets
        return runCatching { zeroTop(insets) }.getOrDefault(insets)
    }

    @android.annotation.TargetApi(30)
    private fun zeroTop(insets: WindowInsets): WindowInsets {
        val b = WindowInsets.Builder(insets)
        for (t in listOf(WindowInsets.Type.statusBars(), WindowInsets.Type.systemBars(), WindowInsets.Type.displayCutout(),
            WindowInsets.Type.tappableElement(), WindowInsets.Type.systemGestures(), WindowInsets.Type.mandatorySystemGestures())) {
            val i = insets.getInsets(t)
            b.setInsets(t, Insets.of(i.left, 0, i.right, i.bottom))
            if (t != WindowInsets.Type.systemGestures() && t != WindowInsets.Type.mandatorySystemGestures() && t != WindowInsets.Type.tappableElement()) {
                val v = insets.getInsetsIgnoringVisibility(t)
                b.setInsetsIgnoringVisibility(t, Insets.of(v.left, 0, v.right, v.bottom))
            }
        }
        b.setDisplayCutout(null)
        return b.build()
    }

    override fun dispatchApplyWindowInsets(insets: WindowInsets): WindowInsets = super.dispatchApplyWindowInsets(noTop(insets))

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets = super.onApplyWindowInsets(noTop(insets))

    override fun getRootWindowInsets(): WindowInsets? = super.getRootWindowInsets()?.let { noTop(it) }

    private fun type(n: Autofill.Node) = (n.getAttribute("type") ?: "").lowercase()

    private fun fillable(n: Autofill.Node): Boolean {
        val tag = (n.tag ?: "").lowercase()
        if (tag == "textarea") return true
        if (tag != "input") return false
        return type(n) in setOf("", "text", "email", "password", "tel", "number", "search", "url")
    }

    override fun autofill(values: SparseArray<AutofillValue>) {
        val af = session?.autofillSession ?: return super.autofill(values)
        val nodes = HashMap<Int, Autofill.Node>()
        fun walk(n: Autofill.Node) {
            runCatching { af.dataFor(n)?.let { nodes[it.id] = n } }
            n.children.forEach { walk(it) }
        }
        runCatching { walk(af.root) }
        if (nodes.isEmpty()) return super.autofill(values)

        val out = SparseArray<AutofillValue>()
        val wanted = (0 until values.size()).map { values.keyAt(it) }.toSet()
        val spare = nodes.filter { type(it.value) == "password" && it.key !in wanted }.keys.toMutableList()
        for (i in 0 until values.size()) {
            val id = values.keyAt(i)
            val n = nodes[id]
            if (n == null || fillable(n)) { out.put(id, values.valueAt(i)); continue }
            spare.removeFirstOrNull()?.let { out.put(it, values.valueAt(i)) }
        }
        super.autofill(out)
    }
}
