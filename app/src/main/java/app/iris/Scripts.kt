package app.iris

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A userscript's header (// ==UserScript== … // ==/UserScript==), the parts Iris uses. */
class Meta(
    val name: String,
    val namespace: String,
    val version: String,
    val description: String,
    val match: List<String>,
    val include: List<String>,
    val exclude: List<String>,
    val excludeMatch: List<String>,
    val connect: List<String>,
    val grant: List<String>,
    val require: List<String>,
    val runAt: String,
    val noframes: Boolean,
    val downloadURL: String?,
    val updateURL: String?,
    /** @iris-home: the script has a screen of its own (its tile opens it). */
    val home: Boolean = false,
    /** @icon (or @iconURL / @defaulticon / @icon64): a data: URL or an address of a PNG/JPEG/WebP. */
    val icon: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name).put("namespace", namespace).put("version", version).put("description", description)
        .put("match", JSONArray(match)).put("include", JSONArray(include)).put("exclude", JSONArray(exclude))
        .put("excludeMatch", JSONArray(excludeMatch)).put("connect", JSONArray(connect)).put("grant", JSONArray(grant))
        .put("runAt", runAt).put("noframes", noframes)

    companion object {
        /** Null when the text has no userscript header or no @name. */
        fun parse(code: String): Meta? {
            val start = code.indexOf("==UserScript==")
            val end = code.indexOf("==/UserScript==")
            if (start < 0 || end < start) return null
            val one = HashMap<String, String>()
            val many = HashMap<String, MutableList<String>>()
            val line = Regex("^\\s*//\\s*@([\\w:.-]+)(?:\\s+(.*?))?\\s*$")
            code.substring(start, end).lines().forEach { l ->
                val m = line.find(l) ?: return@forEach
                val key = m.groupValues[1]
                val value = m.groupValues[2]
                many.getOrPut(key) { mutableListOf() } += value
                if (key !in one) one[key] = value
            }
            val name = one["name"]?.takeIf { it.isNotBlank() } ?: return null
            fun all(k: String) = many[k].orEmpty().filter { it.isNotBlank() }
            return Meta(
                name = name,
                namespace = one["namespace"].orEmpty(),
                version = one["version"].orEmpty(),
                description = one["description:zh-CN"] ?: one["description"].orEmpty(),
                match = all("match"),
                include = all("include"),
                exclude = all("exclude"),
                excludeMatch = all("exclude-match"),
                connect = all("connect"),
                grant = all("grant"),
                require = all("require"),
                runAt = one["run-at"]?.takeIf { it.isNotBlank() } ?: "document-idle",
                noframes = "noframes" in many,
                downloadURL = one["downloadURL"]?.takeIf { it.isNotBlank() },
                updateURL = one["updateURL"]?.takeIf { it.isNotBlank() },
                home = "iris-home" in many,
                icon = listOf("icon", "iconURL", "defaulticon", "icon64", "icon64URL").firstNotNullOfOrNull { k -> one[k]?.trim()?.takeIf { it.isNotEmpty() } },
            )
        }
    }
}

/** An installed script: its code as installed, whether it runs, and where it came from (for updates). */
class Script(val id: String, var code: String, var meta: Meta, var enabled: Boolean, var source: String?)

/**
 * The installed scripts, kept on the phone (files/scripts.json). Iris's built-in extension asks for
 * them (runtime.sendNativeMessage) and runs them; their stored values live in the extension, one
 * set per script, out of the pages' reach.
 */
object Scripts {
    val list = mutableListOf<Script>()
    private var loaded = false
    private fun file(c: Context) = File(c.filesDir, "scripts.json")

    /** Told when the list changes (the extension reloads it). */
    var onChange: (() -> Unit)? = null

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        val f = file(c)
        if (!f.exists()) return
        runCatching {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val code = o.getString("code")
                val meta = Meta.parse(code) ?: continue
                list += Script(o.getString("id"), code, meta, o.optBoolean("enabled", true), o.optString("source").ifBlank { null })
            }
        }
    }

    fun save(c: Context) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("code", it.code).put("enabled", it.enabled).put("source", it.source ?: "")) }
        val f = file(c)
        val tmp = File(f.path + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(f)
        onChange?.invoke()
    }

    /** The same script (same @namespace and @name) as one already installed: that one, to update. */
    fun same(meta: Meta) = list.firstOrNull { it.meta.name == meta.name && it.meta.namespace == meta.namespace }

    fun install(c: Context, code: String, meta: Meta, source: String?): Script {
        val old = same(meta)
        if (old != null) {
            old.code = code
            old.meta = meta
            if (source != null) old.source = source
            save(c)
            return old
        }
        val id = "s" + Integer.toHexString((meta.namespace + "\n" + meta.name).hashCode()) + java.lang.Long.toHexString(System.currentTimeMillis() % 0xFFFFF)
        val s = Script(id, code, meta, true, source)
        list += s
        save(c)
        return s
    }

    fun remove(c: Context, s: Script) { list.remove(s); save(c) }

    fun setEnabled(c: Context, s: Script, on: Boolean) { s.enabled = on; save(c) }

    /** Where to fetch an update from. */
    fun updateFrom(s: Script): String? = s.meta.downloadURL ?: s.meta.updateURL?.takeIf { it.endsWith(".user.js") } ?: s.source

    /** For the extension: every script, with its code. */
    fun toJson(): JSONObject = JSONObject().put("scripts", JSONArray().apply {
        list.forEach { put(JSONObject().put("id", it.id).put("enabled", it.enabled).put("meta", it.meta.toJson()).put("code", it.code)) }
    })
}
