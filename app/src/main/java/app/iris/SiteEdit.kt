package app.iris

import android.app.Activity
import android.widget.Toast

/** The sheet to add or change a site: name, address, group. [done] after it is saved or removed. */
object SiteEdit {
    fun open(a: Activity, title: String, url: String, groupAt: Int = 0, existing: Pair<Group, Site>? = null, done: () -> Unit) {
        Nav.load(a)
        val s = Sheet(a, if (existing != null) "编辑站点" else "加到导航")
        s.label("名称")
        val name = s.field("名称", existing?.second?.title ?: title)
        s.label("网址")
        val addr = s.field("https://", existing?.second?.url ?: url, uri = true)
        s.label("分组")
        val start = existing?.let { Nav.groups.indexOf(it.first) } ?: groupAt
        val pick = s.choose(Nav.groups.map { it.name }, start)
        s.label("模式")
        // 原生模式 (no address bar, like an app) first, 网页模式 after.
        val how = s.choose(listOf("原生模式", "网页模式"), if (existing?.second?.app == true) 0 else 1)
        s.buttons(
            "取消" to { true },
            "保存" to save@{
                var u = addr.text.toString().trim()
                if (u.isEmpty()) { Toast.makeText(a, "网址不能空", Toast.LENGTH_SHORT).show(); return@save false }
                if (!u.contains("://")) u = "https://$u"
                val n = name.text.toString().trim().ifEmpty { Icons.host(u) }
                val g = Nav.groups[pick()]
                if (existing != null) {
                    val (og, site) = existing
                    if (!Nav.same(site.url, u)) Icons.forget(a, site.url)
                    site.title = n
                    site.url = u
                    site.app = how() == 0
                    if (og !== g) { og.sites.remove(site); g.sites += site }
                } else g.sites += Site(n, u, how() == 0)
                Nav.save(a)
                done()
                true
            },
            left = existing?.let { e ->
                "删除" to {
                    e.first.sites.remove(e.second)
                    Nav.save(a)
                    done()
                }
            },
        )
        s.show()
    }
}
