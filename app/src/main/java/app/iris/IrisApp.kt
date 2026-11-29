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
        instance = this
    }

    val runtime: GeckoRuntime by lazy { GeckoRuntime.create(this) }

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
                Tabs.attach(ext)
                talk(ext)
                waiting.toList().forEach { it(ext) }
                waiting.clear()
            }, { e -> Log.e("Iris", "test extension not installed", e) })
    }

    /**
     * The extension's background page and Iris: it asks for the scripts (sendNativeMessage
     * {kind:'scripts'}); it keeps a port open, on which Iris says when they changed.
     */
    private var background: WebExtension.Port? = null

    private fun talk(ext: WebExtension) {
        Scripts.load(this)
        Scripts.onChange = {
            runCatching { background?.postMessage(org.json.JSONObject().put("kind", "changed")) }
        }
        ext.setMessageDelegate(object : WebExtension.MessageDelegate {
            override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): org.mozilla.geckoview.GeckoResult<Any>? {
                val kind = (message as? org.json.JSONObject)?.optString("kind")
                // For now: say on screen that the extension's message arrived (to find why replies don't).
                android.widget.Toast.makeText(this@IrisApp, "Iris 收到扩展消息：$kind", android.widget.Toast.LENGTH_SHORT).show()
                return try {
                    when (kind) {
                        "ping" -> org.mozilla.geckoview.GeckoResult.fromValue(org.json.JSONObject().put("pong", true))
                        "scripts" -> org.mozilla.geckoview.GeckoResult.fromValue(Scripts.toJson())
                        else -> null
                    }
                } catch (e: Throwable) {
                    android.widget.Toast.makeText(this@IrisApp, "Iris 回复出错：${e.message}", android.widget.Toast.LENGTH_LONG).show()
                    org.mozilla.geckoview.GeckoResult.fromException(e)
                }
            }

            override fun onConnect(port: WebExtension.Port) {
                android.widget.Toast.makeText(this@IrisApp, "Iris 收到扩展连接", android.widget.Toast.LENGTH_SHORT).show()
                background = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onDisconnect(port: WebExtension.Port) { if (background === port) background = null }
                })
            }
        }, "iris")
    }

    companion object {
        lateinit var instance: IrisApp
            private set
    }
}
