package app.iris

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** [app]: opened like an app (no address bar). [tags]: in the order they were picked. [secret]: veiled for screenshots (隐私遮挡). */
class Site(var title: String, var url: String, var app: Boolean = false, var tags: MutableList<String> = mutableListOf(), var secret: Boolean = false)

/**
 * A block on the home page: the sites with exactly the same tags (in any order). Its heading shows
 * the tags in the order its first site has them.
 */
class Section(val key: String, val tags: List<String>, val sites: List<Site>)

/**
 * The home page's sites and their tags, kept on the phone (files/nav.json). Nothing leaves the
 * phone except by the user's own export.
 *
 * Blocks are sorted by their first tag, then the second, and so on (a tag ranks by when it first
 * appeared; a shorter block before a longer one it begins). Once the user moves a block by hand,
 * [order] keeps their order; a new block goes in where the sorting would put it.
 */
object Nav {
    val sites = mutableListOf<Site>()
    /** Every tag, in the order it first appeared (its rank, and how colours are handed out). */
    val tags = mutableListOf<String>()
    /** A tag's colour: an index into [Tags.PALETTE]. */
    val colors = HashMap<String, Int>()
    /** Tags marked private: veiled, and every site that has one (隐私遮挡 → 只遮标记的). */
    val secret = HashSet<String>()
    /** The blocks' order once the user has moved one; null: sorted by their tags. */
    var order: MutableList<String>? = null
    private var loaded = false

    private fun file(c: Context) = File(c.filesDir, "nav.json")

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        val f = file(c)
        if (f.exists()) runCatching { set(parse(f.readText())) }
    }

    fun save(c: Context) {
        tidy()
        val f = file(c)
        val tmp = File(f.path + ".tmp")
        tmp.writeText(toJson())
        tmp.renameTo(f)
    }

    /** Everything as one file (also the export). */
    class Data(val sites: List<Site>, val tags: List<String>, val colors: Map<String, Int>, val order: List<String>?, val secret: Set<String> = emptySet())

    private fun set(d: Data) {
        sites.clear(); sites += d.sites
        tags.clear(); tags += d.tags
        colors.clear(); colors += d.colors
        secret.clear(); secret += d.secret
        order = d.order?.toMutableList()
        tidy()
    }

    fun toJson(): String = JSONObject().put("iris", "nav").put("version", 2)
        .put("sites", JSONArray().apply {
            sites.forEach { put(JSONObject().put("title", it.title).put("url", it.url).put("app", it.app).put("tags", JSONArray(it.tags)).apply { if (it.secret) put("secret", true) }) }
        })
        .put("tags", JSONArray().apply { tags.forEach { put(JSONObject().put("name", it).put("color", colors[it] ?: 0).apply { if (it in secret) put("secret", true) }) } })
        .apply { order?.let { put("order", JSONArray(it)) } }
        .toString(2)

    /** Throws when the text is not a navigation export. Reads the old kind (groups) too: a group's name split at "·" becomes its sites' tags. */
    fun parse(text: String): Data {
        val o = JSONObject(text)
        val out = mutableListOf<Site>()
        fun site(x: JSONObject, tags: List<String>): Site? {
            val url = x.optString("url")
            return if (url.isBlank()) null else Site(x.optString("title", url), url, x.optBoolean("app", false), tags.toMutableList(), x.optBoolean("secret", false))
        }
        val names = mutableListOf<String>()
        val colors = HashMap<String, Int>()
        val hidden = HashSet<String>()
        if (o.has("groups")) {
            val arr = o.getJSONArray("groups")
            for (i in 0 until arr.length()) {
                val g = arr.getJSONObject(i)
                val t = split(g.optString("name"))
                val s = g.optJSONArray("sites") ?: JSONArray()
                for (j in 0 until s.length()) site(s.getJSONObject(j), t)?.let { out += it }
            }
        } else {
            val s = o.getJSONArray("sites")
            for (j in 0 until s.length()) {
                val x = s.getJSONObject(j)
                val t = x.optJSONArray("tags") ?: JSONArray()
                site(x, (0 until t.length()).map { t.getString(it).trim() }.filter { it.isNotEmpty() }.distinct())?.let { out += it }
            }
            o.optJSONArray("tags")?.let { t ->
                for (i in 0 until t.length()) {
                    val x = t.getJSONObject(i)
                    val n = x.optString("name").trim()
                    if (n.isNotEmpty() && n !in names) { names += n; colors[n] = x.optInt("color", 0); if (x.optBoolean("secret")) hidden += n }
                }
            }
        }
        val order = o.optJSONArray("order")?.let { a -> (0 until a.length()).map { a.getString(it) } }
        return Data(out, names, colors, order, hidden)
    }

    /** "PT · 国内 · 通用" → PT, 国内, 通用. */
    fun split(name: String) = name.split('·').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** Merge: sites not already here (same address) are added, with their tags. */
    fun merge(d: Data) {
        d.tags.forEach { t -> if (t !in tags) { tags += t; d.colors[t]?.let { colors[t] = it }; if (t in d.secret) secret += t } }
        d.sites.forEach { s -> if (sites.none { same(it.url, s.url) }) sites += s }
        tidy()
    }

    fun replace(d: Data) = set(d)

    fun find(url: String?): Site? {
        if (url.isNullOrBlank()) return null
        return sites.firstOrNull { same(it.url, url) }
    }

    /** The same address, give or take a trailing slash or #part. */
    fun same(a: String, b: String): Boolean {
        fun norm(u: String) = u.substringBefore('#').trimEnd('/')
        return norm(a) == norm(b)
    }

    // ---- Tags ----

    fun keyOf(t: List<String>) = t.toSortedSet().joinToString("\u0001")

    /** Every tag in use gets a rank and a colour; tags no site uses any more are dropped. */
    fun tidy() {
        sites.forEach { s -> s.tags.forEach { t -> if (t !in tags) tags += t } }
        val used = sites.flatMap { it.tags }.toSet()
        tags.retainAll(used)
        colors.keys.retainAll(used)
        secret.retainAll(used)
        tags.forEach { t -> if (t !in colors) colors[t] = freeColor() }
        order?.retainAll(sections().map { it.key }.toSet() + "")
    }

    /** The first colour no tag has yet; when all are taken, round again. */
    private fun freeColor(): Int {
        val taken = colors.values.toSet()
        return (0 until Tags.PALETTE.size).firstOrNull { it !in taken } ?: (colors.size % Tags.PALETTE.size)
    }

    fun rename(from: String, to: String) {
        val n = to.trim()
        if (n.isEmpty() || n == from) return
        sites.forEach { s ->
            val i = s.tags.indexOf(from)
            if (i >= 0) { if (n in s.tags) s.tags.removeAt(i) else s.tags[i] = n }
        }
        if (n !in tags) {
            val i = tags.indexOf(from)
            if (i >= 0) tags[i] = n
            colors[from]?.let { colors[n] = it }
        }
        if (from in secret) { secret.remove(from); secret += n }
        tags.remove(from)
        colors.remove(from)
        order = order?.map { k -> keyOf(k.split("\u0001").map { if (it == from) n else it }.filter { it.isNotEmpty() }) }?.distinct()?.toMutableList()
    }

    /** Off every site (they then join whichever block their other tags make). */
    fun drop(tag: String) {
        sites.forEach { it.tags.remove(tag) }
        tags.remove(tag)
        colors.remove(tag)
        secret.remove(tag)
    }

    private fun rank(t: String) = tags.indexOf(t).let { if (it < 0) Int.MAX_VALUE else it }

    private val sorting = Comparator<Section> { a, b ->
        for (i in 0 until minOf(a.tags.size, b.tags.size)) {
            val d = rank(a.tags[i]).compareTo(rank(b.tags[i]))
            if (d != 0) return@Comparator d
        }
        a.tags.size.compareTo(b.tags.size)
    }

    /** The blocks, in their order; the untagged sites (if any) first, with no heading. */
    fun sections(): List<Section> {
        val byKey = LinkedHashMap<String, MutableList<Site>>()
        sites.forEach { byKey.getOrPut(keyOf(it.tags)) { mutableListOf() } += it }
        val all = byKey.map { (k, l) -> Section(k, l.first().tags.toList(), l) }
        val untagged = all.filter { it.key == "" }
        val auto = all.filter { it.key != "" }.sortedWith(sorting)
        val o = order ?: return untagged + auto
        // By hand: their order; a new block after the one the sorting puts before it.
        val keys = o.filter { k -> auto.any { it.key == k } }.toMutableList()
        auto.forEachIndexed { i, s ->
            if (s.key in keys) return@forEachIndexed
            val before = (i - 1 downTo 0).map { auto[it].key }.firstOrNull { it in keys }
            keys.add(if (before == null) 0 else keys.indexOf(before) + 1, s.key)
        }
        o.clear(); o += keys
        return untagged + keys.mapNotNull { k -> auto.firstOrNull { it.key == k } }
    }

    // ---- Narrowing, tag by tag: a block's tags in their order are its levels (PT, then 国内, then 通用) ----

    /** The blocks whose tags begin with [path] (none picked yet: all of them). */
    fun under(path: List<String>, from: List<Section> = sections()) = from.filter { it.tags.take(path.size) == path }

    /** The tags one level below [path], in the blocks' order; empty: [path] is as far as it goes. */
    fun below(path: List<String>, from: List<Section> = sections()) = under(path, from).mapNotNull { it.tags.getOrNull(path.size) }.distinct()
}
