package app.iris

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** [app]: opened like an app (no address bar). */
class Site(var title: String, var url: String, var app: Boolean = false)
class Group(var name: String, val sites: MutableList<Site> = mutableListOf())

/**
 * The home page's sites, in groups, kept on the phone (files/nav.json). Nothing leaves the phone
 * except by the user's own export.
 */
object Nav {
    val groups = mutableListOf<Group>()
    private var loaded = false

    private fun file(c: Context) = File(c.filesDir, "nav.json")

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        val f = file(c)
        groups.clear()
        if (f.exists()) runCatching { groups += parse(f.readText()) }
        if (groups.isEmpty()) groups += Group("常用")
    }

    fun save(c: Context) {
        val f = file(c)
        val tmp = File(f.path + ".tmp")
        tmp.writeText(toJson())
        tmp.renameTo(f)
    }

    fun toJson(): String = JSONObject().put("iris", "nav").put("version", 1).put("groups", JSONArray().apply {
        groups.forEach { g ->
            put(JSONObject().put("name", g.name).put("sites", JSONArray().apply {
                g.sites.forEach { put(JSONObject().put("title", it.title).put("url", it.url).put("app", it.app)) }
            }))
        }
    }).toString(2)

    /** Throws when the text is not a navigation export. */
    fun parse(text: String): List<Group> {
        val o = JSONObject(text)
        val arr = o.getJSONArray("groups")
        return (0 until arr.length()).map { i ->
            val g = arr.getJSONObject(i)
            val s = g.optJSONArray("sites") ?: JSONArray()
            Group(g.optString("name", "未命名"), (0 until s.length()).mapNotNull { j ->
                val x = s.getJSONObject(j)
                val url = x.optString("url")
                if (url.isBlank()) null else Site(x.optString("title", url), url, x.optBoolean("app", false))
            }.toMutableList())
        }
    }

    /** Merge: groups by name; a site already in that group (same address) is not added again. */
    fun merge(incoming: List<Group>) {
        incoming.forEach { g ->
            val mine = groups.firstOrNull { it.name == g.name } ?: Group(g.name).also { groups += it }
            g.sites.forEach { s -> if (mine.sites.none { same(it.url, s.url) }) mine.sites += s }
        }
    }

    fun replace(incoming: List<Group>) {
        groups.clear()
        groups += incoming
        if (groups.isEmpty()) groups += Group("常用")
    }

    fun find(url: String?): Pair<Group, Site>? {
        if (url.isNullOrBlank()) return null
        groups.forEach { g -> g.sites.forEach { s -> if (same(s.url, url)) return g to s } }
        return null
    }

    /** The same address, give or take a trailing slash or #part. */
    fun same(a: String, b: String): Boolean {
        fun norm(u: String) = u.substringBefore('#').trimEnd('/')
        return norm(a) == norm(b)
    }
}
