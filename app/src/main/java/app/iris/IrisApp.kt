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
        Thread { runCatching { Uploads.clean(this) } }.start()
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

    /** The extension's background page keeps a port open to Iris; Iris sends the scripts on it. */
    private var background: WebExtension.Port? = null

    private fun talk(ext: WebExtension) {
        Scripts.load(this)
        Scripts.onChange = { sendScripts() }
        ext.setMessageDelegate(object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                background = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onDisconnect(port: WebExtension.Port) { if (background === port) background = null }
                })
                sendScripts()
            }
        }, "iris")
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
