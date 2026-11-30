package app.iris

import android.app.Activity
import android.widget.Toast

/** The sheet to add or change a site: name, address, tags, mode. [done] after it is saved or removed. */
object SiteEdit {
    fun open(a: Activity, title: String, url: String, tags: List<String> = emptyList(), existing: Site? = null, done: () -> Unit) {
        Nav.load(a)
        val s = Sheet(a, if (existing != null) "编辑站点" else "加到导航")
        s.label("名称")
        val name = s.field("名称", existing?.title ?: title)
        s.label("网址")
        val addr = s.field("https://", existing?.url ?: url, uri = true)
        s.label("标签")
        val pick = Tags.picker(s, existing?.tags ?: tags)
        s.label("模式")
        // 原生模式 (no address bar, like an app) first, 网页模式 after.
        val how = s.choose(listOf("原生模式", "网页模式"), if (existing?.app == true) 0 else 1)
        s.label("截图遮挡")
        val veil = s.choose(listOf("不标记", "标为隐私"), if (existing?.secret == true) 1 else 0)
        s.buttons(
            "取消" to { true },
            "保存" to save@{
                var u = addr.text.toString().trim()
                if (u.isEmpty()) { Toast.makeText(a, "网址不能空", Toast.LENGTH_SHORT).show(); return@save false }
                if (!u.contains("://")) u = "https://$u"
                val n = name.text.toString().trim().ifEmpty { Icons.host(u) }
                val t = pick()
                if (existing != null) {
                    val site = existing
                    if (!Nav.same(site.url, u)) Icons.forget(a, site.url)
                    site.title = n
                    site.url = u
                    site.app = how() == 0
                    site.secret = veil() == 1
                    // Same tags in another order: it stays where it is.
                    if (Nav.keyOf(site.tags) != Nav.keyOf(t)) site.tags = t.toMutableList()
                } else Nav.sites += Site(n, u, how() == 0, t.toMutableList(), veil() == 1)
                Nav.save(a)
                done()
                true
            },
            left = existing?.let { e ->
                "删除" to {
                    Nav.sites.remove(e)
                    Nav.save(a)
                    done()
                }
            },
        )
        s.show()
    }
}
