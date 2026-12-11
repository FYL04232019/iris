package app.iris

import android.app.Application
import android.util.Log
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension

/**
 * One Gecko engine for the whole app (GeckoView allows only one), and the test extension built in.
 * The extension is what the scripts will become: content scripts at the start of each page and a
 * background page, as Tampermonkey gives them today.
 */
class IrisApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Thread { runCatching { Uploads.clean(this) }; runCatching { Update.clean(this) } }.start()
        instance = this
        Diag.load(this)
        // The activity in front (an add-on's question or panel is shown over it).
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: android.app.Activity) { front = java.lang.ref.WeakReference(a) }
            override fun onActivityPaused(a: android.app.Activity) {}
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
            override fun onActivityStarted(a: android.app.Activity) {}
            override fun onActivityStopped(a: android.app.Activity) {}
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) { if (front?.get() === a) front = null }
        })
    }

    private var front: java.lang.ref.WeakReference<android.app.Activity>? = null
    val top: android.app.Activity? get() = front?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

    val runtime: GeckoRuntime by lazy {
        // extensionsWebAPIEnabled: addons.mozilla.org's 添加到 Firefox works (the store's own install API, as in Firefox).
        GeckoRuntime.create(this, org.mozilla.geckoview.GeckoRuntimeSettings.Builder().extensionsWebAPIEnabled(true).build())
            .also { r -> runCatching { r.settings.setRemoteDebuggingEnabled(Diag.remote(this)) }; runCatching { r.settings.setConsoleOutputEnabled(Diag.on(this)) } }
    }

    /** The built-in test extension, once it is installed (null until then). */
    var testExtension: WebExtension? = null
        private set

    private val waiting = mutableListOf<(WebExtension) -> Unit>()

    fun withTestExtension(use: (WebExtension) -> Unit) {
        testExtension?.let { use(it); return }
        waiting += use
        if (waiting.size > 1) return
        runtime.webExtensionController
            .ensureBuiltIn("resource://android/assets/iristest/", "test@iris.app")
            .accept({ ext ->
                if (ext == null) return@accept
                testExtension = ext
                Diag.add("Iris", "info", "", "", "扩展已装好（" + ext.metaData.version + "）")
                Tabs.attach(ext)
                talk(ext)
                Addons.init()
                waiting.toList().forEach { it(ext) }
                waiting.clear()
            }, { e -> Log.e("Iris", "test extension not installed", e); Diag.add("Iris", "error", "", "", "扩展没装上：" + e?.message) })
    }

    /** The extension's background page keeps a port open to Iris; Iris sends the scripts on it. */
    private var background: WebExtension.Port? = null

    private fun talk(ext: WebExtension) {
        Scripts.load(this)
        Scripts.onChange = { sendScripts() }
        ext.setMessageDelegate(object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                background = port
                Diag.add("Iris", "info", "", "", "扩展后台连上了")
                port.setDelegate(object : WebExtension.PortDelegate {
                    // 诊断: what the extension (its background and its pages) wrote in the log.
                    override fun onPortMessage(message: Any, port: WebExtension.Port) {
                        val m = message as? org.json.JSONObject ?: return
                        if (m.optString("kind") != "diag") return
                        val a = m.optJSONArray("items") ?: return
                        for (i in 0 until a.length()) {
                            val e = a.optJSONObject(i) ?: continue
                            Diag.add(e.optString("s", "引擎"), e.optString("l", "info"), e.optString("tab"), e.optString("u"), e.optString("x"))
                        }
                    }
                    override fun onDisconnect(port: WebExtension.Port) {
                        if (background === port) background = null
                        Diag.add("Iris", "warn", "", "", "扩展后台断开了")
                    }
                })
                sendScripts()
                tellDiag()
            }
        }, "iris")
    }

    /** 诊断 on or off, to the extension (it sends its part of the log only while on). */
    fun tellDiag() {
        val port = background ?: return
        runCatching { port.postMessage(org.json.JSONObject().put("kind", "diag").put("on", Diag.on(this))) }
    }

    /** The scripts, to the extension's background: when it connects and whenever they change. */
    private fun sendScripts() {
        val port = background ?: return
        runCatching { port.postMessage(Scripts.toJson().put("kind", "scripts")) }
            .onFailure { android.widget.Toast.makeText(this, "脚本没送到扩展：${it.message}", android.widget.Toast.LENGTH_LONG).show() }
    }

    companion object {
        lateinit var instance: IrisApp
            private set
    }
}
