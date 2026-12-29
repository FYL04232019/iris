package app.iris

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Iris's own AI: the services (服务商), a key for each, the model in use, and the requests.
 *
 * A key is kept encrypted with a key of Android's keystore (it never leaves the phone's keystore),
 * goes only to its own service's address, and is never logged, exported or shown again. 诊断 gets
 * the address and how a request ended; never a key, a question, a page's text or an answer.
 */
object Ai {
    /** [custom]: added by the user (its name and address are theirs to change). */
    class Provider(val id: String, val name: String, val base: String, val custom: Boolean = false)

    val PRESETS = listOf(
        Provider("deepseek", "DeepSeek", "https://api.deepseek.com"),
        Provider("openai", "OpenAI", "https://api.openai.com/v1"),
        Provider("openrouter", "OpenRouter", "https://openrouter.ai/api/v1"),
        Provider("siliconflow", "硅基流动", "https://api.siliconflow.cn/v1"),
        Provider("moonshot", "月之暗面", "https://api.moonshot.cn/v1"),
    )

    private fun prefs(c: Context) = c.getSharedPreferences("ai", Context.MODE_PRIVATE)

    // ---- the services ----

    private fun preset(id: String?) = PRESETS.firstOrNull { it.id == id }

    /** What the user wrote: services of their own, and presets given another name or address. */
    private fun written(c: Context): List<Provider> = runCatching {
        val a = JSONArray(prefs(c).getString("custom", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { Provider(it.getString("id"), it.getString("name"), it.getString("base"), preset(it.getString("id")) == null) }
    }.getOrDefault(emptyList())

    fun custom(c: Context): List<Provider> = written(c).filter { it.custom }

    fun all(c: Context): List<Provider> = written(c).let { w -> PRESETS.map { p -> w.firstOrNull { it.id == p.id } ?: p } + w.filter { it.custom } }
    /** Those with a key. */
    fun ready(c: Context) = all(c).filter { hasKey(c, it.id) }

    private fun keepWritten(c: Context, l: List<Provider>) = prefs(c).edit().putString("custom",
        JSONArray().apply { l.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("base", it.base)) } }.toString()).apply()

    fun newId() = "c" + java.util.UUID.randomUUID()

    /** A service's name and address: of a new one ([id] null), one of the user's, or a preset. */
    fun putCustom(c: Context, id: String?, name: String, base: String): Provider {
        val own = preset(id)
        val p = Provider(id ?: newId(), name, base, own == null)
        val l = written(c)
        keepWritten(c, when {
            // As it comes: nothing to keep.
            own != null && own.name == name && own.base == base -> l.filter { it.id != p.id }
            l.any { it.id == p.id } -> l.map { if (it.id == p.id) p else it }
            else -> l + p
        })
        return p
    }

    /** Its key goes, and the models ticked; a preset is as it came again, one of the user's own goes altogether. */
    fun drop(c: Context, p: Provider) {
        prefs(c).edit().remove("key_" + p.id).remove("hand_" + p.id).apply {
            if (prefs(c).getString("provider", null) == p.id) { remove("provider"); remove("model") }
        }.apply()
        keepWritten(c, written(c).filter { it.id != p.id })
    }

    /** An address as typed, tidied; null: not an https address. */
    fun address(typed: String): String? {
        val t = typed.trim().trimEnd('/')
        val u = runCatching { java.net.URI(t) }.getOrNull() ?: return null
        return t.takeIf { u.scheme.equals("https", true) && !u.host.isNullOrBlank() && u.rawUserInfo == null && u.rawQuery == null && u.rawFragment == null }
    }

    // ---- the keys ----

    private const val ALIAS = "iris-ai"

    private fun secret(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }

    fun hasKey(c: Context, id: String) = prefs(c).contains("key_$id")

    /** False: the phone would not encrypt it (nothing is kept then). */
    fun setKey(c: Context, id: String, key: String): Boolean = runCatching {
        val x = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secret()) }
        val out = x.doFinal(key.toByteArray())
        prefs(c).edit().putString("key_$id", Base64.encodeToString(x.iv, Base64.NO_WRAP) + "." + Base64.encodeToString(out, Base64.NO_WRAP)).apply()
    }.isSuccess

    /** Null: none, or no longer readable (another phone's backup): then it is to be typed again. */
    private fun key(c: Context, id: String): String? {
        val (iv, data) = prefs(c).getString("key_$id", null)?.split(".")?.takeIf { it.size == 2 } ?: return null
        return runCatching {
            val x = Cipher.getInstance("AES/GCM/NoPadding")
            x.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            String(x.doFinal(Base64.decode(data, Base64.NO_WRAP)))
        }.getOrNull()
    }

    // ---- the model in use, and those ticked ----

    /** The service and the model asked (null: none picked, or its key is gone). */
    fun using(c: Context): Pair<Provider, String>? {
        val p = ready(c).firstOrNull { it.id == prefs(c).getString("provider", null) } ?: return null
        return prefs(c).getString("model", null)?.takeIf { it.isNotBlank() }?.let { p to it }
    }

    fun use(c: Context, p: Provider, model: String) = prefs(c).edit().putString("provider", p.id).putString("model", model).apply()

    /** The models 选择模型 lists for a service (none: all it has). */
    fun ticked(c: Context, id: String): List<String> = prefs(c).getString("hand_$id", "").orEmpty().split("\n").filter { it.isNotBlank() }
    fun tick(c: Context, id: String, models: List<String>) =
        prefs(c).edit().putString("hand_$id", models.distinct().joinToString("\n")).apply()

    /** A key as pasted, without the blanks; null: it has letters no key has. */
    fun tidy(typed: CharSequence): String? = typed.filterNot { it.isWhitespace() }.toString().takeIf { k -> k.all { it.code in 33..126 } }

    // ---- the requests ----

    private val io = Executors.newCachedThreadPool { r -> Thread(r, "iris-ai").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    /** A request under way. */
    class Call {
        @Volatile var stopped = false
            private set
        @Volatile internal var conn: HttpURLConnection? = null
        internal val since = android.os.SystemClock.elapsedRealtime()
        /** The model has sent some of its thinking. */
        @Volatile internal var thought = false
        /** Nothing more is told once stopped. */
        fun stop() { stopped = true; val k = conn; if (k != null) io.execute { runCatching { k.disconnect() } } }
        internal fun tell(f: () -> Unit) { main.post { if (!stopped) f() } }
    }

    /** Why a request failed, in a few words for the screen. The service's own words are left out: they may quote the key. */
    private class Failed(val why: String, val code: Int = 0) : Exception(why)

    private fun open(c: Context, p: Provider, path: String, call: Call, typed: String? = null): HttpURLConnection {
        val key = typed ?: key(c, p.id) ?: throw Failed("需要重新填 API Key")
        return (URL(p.base + path).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000; readTimeout = 120000
            // The key goes to this address only, not to where it might send us.
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $key")
            call.conn = this
            if (call.stopped) throw Failed("停了")
        }
    }

    /** [pics]: pictures were sent along (what a model that takes none answers differs by service). */
    private fun check(k: HttpURLConnection, pics: Boolean = false) {
        val code = k.responseCode
        if (code in 200..299) return
        throw Failed(when {
            pics && code in listOf(400, 404, 415, 422) -> "这个模型可能不支持看图，换一个试试（$code）"
            else -> null
        } ?: when (code) {
            401, 403 -> "API Key 无效或没有权限（$code）"
            402 -> "余额不足（402）"
            404 -> "接口地址或模型不对（404）"
            413 -> "内容太长（413）"
            429 -> "请求太多或额度用完（429）"
            in 300..399 -> "接口地址不对（$code）"
            in 500..599 -> "服务商出错（$code）"
            else -> "请求失败（$code）"
        }, code)
    }

    /** Iris is on screen: in the background Android cuts its connections, and opens none. */
    fun front() = runCatching {
        val i = android.app.ActivityManager.RunningAppProcessInfo()
        android.app.ActivityManager.getMyMemoryState(i)
        i.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }.getOrDefault(true)

    // ---- thinking before answering ----

    /** 思考, as last set (off until then). */
    fun think(c: Context) = prefs(c).getBoolean("think", false)
    fun setThink(c: Context, on: Boolean) = prefs(c).edit().putBoolean("think", on).apply()

    /** The page's pictures go with every question, as last set (off until then). */
    fun look(c: Context) = prefs(c).getBoolean("look", false)
    fun setLook(c: Context, on: Boolean) = prefs(c).edit().putBoolean("look", on).apply()

    private const val OPENROUTER = "openrouter.ai"
    private fun host(p: Provider) = runCatching { java.net.URI(p.base).host.lowercase() }.getOrNull()

    /** What turns thinking on or off, for the services whose guide has such a switch. */
    private fun switch(p: Provider, on: Boolean): Pair<String, Any>? = when (host(p)) {
        "api.deepseek.com" -> "thinking" to JSONObject().put("type", if (on) "enabled" else "disabled")
        OPENROUTER -> "reasoning" to (if (on) JSONObject().put("enabled", true) else JSONObject().put("effort", "none"))
        "api.siliconflow.cn" -> "enable_thinking" to on
        else -> null
    }

    /** Whether [model]'s thinking can be turned on and off. Null: not known (OpenRouter's list says it, once fetched). */
    fun thinks(c: Context, p: Provider, model: String): Boolean? = when {
        switch(p, true) == null || "${p.id} $model" in stubborn(c) -> false
        host(p) == OPENROUTER -> prefs(c).getStringSet("think_models", null)?.contains(model)
        else -> true
    }

    /** The models that refused the switch. */
    private fun stubborn(c: Context): Set<String> = prefs(c).getStringSet("think_not", emptySet()) ?: emptySet()

    private fun run(p: Provider, what: String, call: Call, bad: (String) -> Unit, work: () -> Unit) {
        io.execute {
            val url = p.base
            try {
                work()
                if (!call.stopped) Diag.add("Iris", "info", "", url, "AI：$what，完成")
            } catch (e: Exception) {
                if (call.stopped) return@execute
                val why = when (e) {
                    is Failed -> e.why
                    is java.net.SocketTimeoutException -> "超时"
                    is java.net.UnknownHostException, is java.net.ConnectException -> "连不上服务商"
                    else -> "连接中断"
                }
                Diag.add("Iris", "error", "", url, "AI：$what，$why（${e.javaClass.simpleName}，${(android.os.SystemClock.elapsedRealtime() - call.since) / 1000} 秒${if (call.thought) "，收到过思考" else ""}）")
                call.tell { bad(why) }
            } finally {
                runCatching { call.conn?.disconnect() }
            }
        }
    }

    /** The models the service has. [typed]: a key not kept yet, asked with instead of the one kept. */
    fun models(c: Context, p: Provider, typed: String? = null, got: (List<String>) -> Unit, bad: (String) -> Unit): Call {
        val call = Call()
        run(p, "获取模型", call, bad) {
            val k = open(c, p, "/models", call, typed)
            check(k)
            val o = runCatching { JSONObject(k.inputStream.bufferedReader().use { it.readText() }) }.getOrNull()
            val a = o?.optJSONArray("data") ?: throw Failed("没给模型列表")
            val ids = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("id")?.takeIf { s -> s.isNotBlank() } }.distinct()
            if (ids.isEmpty()) throw Failed("没给模型列表")
            if (host(p) == OPENROUTER) prefs(c).edit().putStringSet("think_models", (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                .filter { m -> m.optJSONObject("reasoning")?.let { !it.optBoolean("mandatory") } == true }.map { it.optString("id") }.toSet()).apply()
            call.tell { got(ids) }
        }
        return call
    }

    /**
     * Asks [model]. [part]: the answer so far, as it comes. [done]: the whole of it; true: the
     * service cut it short at its longest. [messages]: (role, words); [images] (data: addresses) go
     * with the last. [think]: with or without thinking first, where that can be told (null: as
     * the model does by itself); [thinking]: it has begun to. A connection lost
     * before any of the answer came is made once more, when Iris is on screen.
     */
    fun ask(c: Context, p: Provider, model: String, messages: List<Pair<String, String>>, images: List<String> = emptyList(), think: Boolean? = null,
            thinking: () -> Unit = {}, part: (String) -> Unit, done: (String, Boolean) -> Unit, bad: (String) -> Unit): Call {
        val call = Call()
        var tell = if (think == null || thinks(c, p, model) == false) null else switch(p, think)
        var refused = false
        var again = true
        val all = StringBuilder()
        fun once() {
            val k = open(c, p, "/chat/completions", call)
            k.requestMethod = "POST"
            k.doOutput = true
            k.setRequestProperty("Content-Type", "application/json")
            k.setRequestProperty("Accept", "text/event-stream")
            val body = JSONObject().put("model", model).put("stream", true).put("messages", JSONArray().apply {
                messages.forEachIndexed { i, (role, words) ->
                    put(JSONObject().put("role", role).put("content", if (images.isEmpty() || i < messages.size - 1) words else JSONArray().apply {
                        put(JSONObject().put("type", "text").put("text", words))
                        images.forEach { put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", it))) }
                    }))
                }
            }).apply { tell?.let { (n, v) -> put(n, v) } }.toString().toByteArray()
            k.setFixedLengthStreamingMode(body.size)
            k.outputStream.use { it.write(body) }
            check(k, images.isNotEmpty())
            // Taken now that it is asked without: it was the switch.
            if (refused) prefs(c).edit().putStringSet("think_not", stubborn(c) + "${p.id} $model").apply()
            val plain = StringBuilder()
            var end: String? = null
            var told = 0L
            k.inputStream.bufferedReader().use { r ->
                while (true) {
                    val line = r.readLine() ?: break
                    if (call.stopped) return
                    // Not a stream after all: the whole answer as one JSON.
                    if (!line.startsWith("data:")) { if (!line.startsWith(":") && !line.startsWith("event:")) plain.append(line); continue }
                    val d = line.substring(5).trim()
                    if (d == "[DONE]") { end = end ?: "stop"; break }
                    val o = runCatching { JSONObject(d) }.getOrNull() ?: continue
                    if (o.has("error") && !o.isNull("error")) throw Failed("服务商中途出错")
                    val ch = o.optJSONArray("choices")?.optJSONObject(0) ?: continue
                    val delta = ch.optJSONObject("delta")
                    if (!call.thought && delta != null && listOf("reasoning_content", "reasoning").any { !delta.isNull(it) && delta.optString(it).isNotEmpty() }) { call.thought = true; call.tell { thinking() } }
                    words(delta)?.let { all.append(it) }
                    if (!ch.isNull("finish_reason")) end = ch.optString("finish_reason")
                    // At most some 15 times a second: the screen lays the whole answer out each time.
                    val now = android.os.SystemClock.uptimeMillis()
                    if (all.isNotEmpty() && now - told > 66) { told = now; val s = all.toString(); call.tell { part(s) } }
                }
            }
            if (all.isEmpty()) runCatching { JSONObject(plain.toString()) }.getOrNull()?.optJSONArray("choices")?.optJSONObject(0)?.let { ch ->
                words(ch.optJSONObject("message"))?.let { all.append(it) }
                end = ch.optString("finish_reason", "stop")
            }
            // Ended with neither an answer nor a word that it is the end: cut.
            if (all.isEmpty() && plain.isEmpty() && end == null) throw java.io.EOFException()
            if (all.isBlank()) throw Failed("没有回答")
            // What came stays on screen, and is said to be incomplete.
            val s = all.toString()
            call.tell { done(s, end == null || end == "length") }
        }
        run(p, "提问", call, bad) {
            while (!call.stopped) try {
                once()
                break
            } catch (e: Failed) {
                if (tell == null || e.code !in listOf(400, 422)) throw e
                tell = null; refused = true
            } catch (e: java.io.IOException) {
                val none = e is java.net.UnknownHostException || e is java.net.ConnectException
                if (!again || all.isNotEmpty() || call.stopped || e is java.net.SocketTimeoutException || (none && front())) throw e
                again = false
                runCatching { call.conn?.disconnect() }
                do Thread.sleep(1000) while (!call.stopped && !front())
            }
        }
        return call
    }

    private fun words(o: JSONObject?): String? = o?.takeIf { !it.isNull("content") }?.optString("content")?.takeIf { it.isNotEmpty() }
}
