package app.iris

import android.app.Activity
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.widget.Toast

/**
 * A site (later a script) on the phone's desktop, with its own icon: tapping it opens it
 * straight in Iris, as an app when [app].
 */
object Shortcuts {
    fun pin(a: Activity, title: String, url: String, app: Boolean) {
        val sm = a.getSystemService(ShortcutManager::class.java)
        if (sm == null || !sm.isRequestPinShortcutSupported) {
            Toast.makeText(a, "这个桌面不支持添加快捷方式", Toast.LENGTH_SHORT).show(); return
        }
        Icons.get(a, url) { bmp ->
            val intent = Intent(a, BrowserActivity::class.java).setAction(Intent.ACTION_VIEW)
                .putExtra("url", url).putExtra("app", app)
            val info = ShortcutInfo.Builder(a, "site:" + url.substringBefore('#').trimEnd('/'))
                .setShortLabel(title.take(12).ifBlank { Icons.host(url) })
                .setLongLabel(title.ifBlank { url })
                .setIcon(Icon.createWithAdaptiveBitmap(face(bmp, title.ifBlank { Icons.host(url) })))
                .setIntent(intent)
                .build()
            runCatching { sm.requestPinShortcut(info, null) }
                .onFailure { Toast.makeText(a, "添加失败：${it.message}", Toast.LENGTH_SHORT).show() }
        }
    }

    /** An adaptive icon (108 units, the middle 66 safe): the site's icon on white, or its first letter. */
    private fun face(icon: Bitmap?, name: String): Bitmap {
        val size = 432
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (icon != null) {
            cv.drawColor(Color.WHITE)
            val side = size * 40 / 108
            val l = (size - side) / 2
            cv.drawBitmap(icon, null, Rect(l, l, l + side, l + side), p)
        } else {
            cv.drawColor(Ui.ACCENT)
            p.color = Color.WHITE
            p.textSize = size * 0.3f
            p.textAlign = Paint.Align.CENTER
            p.isFakeBoldText = true
            val letter = name.trim().take(1).uppercase()
            val fm = p.fontMetrics
            cv.drawText(letter, size / 2f, size / 2f - (fm.ascent + fm.descent) / 2, p)
        }
        return out
    }
}
