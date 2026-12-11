package app.iris

/**
 * The engine's own errors, for 诊断: what Gecko wrote to Iris's system log around a moment (an
 * add-on button tapped), only its own code and add-ons' (never a page's console output).
 */
object GeckoLog {
    private val stamp = java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.US)
    private val schemes = listOf("resource://", "chrome://", "moz-extension://")

    /** From now: the engine writes to the system log; [after] ms later, what it wrote goes to 诊断 under [what]. */
    fun around(what: String, after: Long = 2000) {
        if (!Diag.on()) return
        runCatching { IrisApp.instance.runtime.settings.setConsoleOutputEnabled(true) }
        val since = stamp.format(java.util.Date())
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            Thread { read(what, since) }.start()
        }, after)
    }

    private fun read(what: String, since: String) {
        val lines = runCatching {
            val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "brief", "--pid=" + android.os.Process.myPid(), "-T", since))
            p.inputStream.bufferedReader().readLines().also { p.destroy() }
        }.getOrElse { Diag.add("Iris", "warn", "", "", "$what：读不到内核日志（$it）"); return }
        // "E/Tag( pid): text"
        val kept = lines.mapNotNull { l ->
            val m = Regex("^([VDIWEF])/([^(]+)\\(\\s*\\d+\\):\\s?(.*)$").find(l) ?: return@mapNotNull null
            val (lv, tag, text) = m.destructured
            val t = tag.trim()
            val own = t.startsWith("Gecko") && t != "GeckoConsole"
            if (own || schemes.any { text.contains(it) }) Triple(lv, t, text.take(300)) else null
        }.takeLast(40)
        if (kept.isEmpty()) { Diag.add("Iris", "info", "", "", "$what：内核没写下相关日志"); return }
        kept.forEach { (lv, t, text) -> Diag.add("Iris", if (lv == "E" || lv == "F" || lv == "W") "warn" else "info", "", "", "内核日志 $lv/$t：$text") }
    }
}
