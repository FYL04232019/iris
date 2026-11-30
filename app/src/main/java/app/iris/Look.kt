package app.iris

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File

/**
 * The home page's look (⋯ → 外观): its background and how the sites are laid out. Kept on the
 * phone; the default is the page as it first was.
 */
object Look {
    const val BG_DEFAULT = "default"
    const val BG_WALLPAPER = "wallpaper"
    const val BG_IMAGE = "image"
    const val BG_COLOR = "color"

    const val GRID = "grid"
    /** Sites as coloured strips, n to a row. */
    fun strips(n: Int) = "strip$n"

    private fun prefs(c: Context) = c.getSharedPreferences("look", Context.MODE_PRIVATE)

    fun bg(c: Context) = prefs(c).getString("bg", BG_DEFAULT) ?: BG_DEFAULT
    fun color(c: Context) = prefs(c).getInt("color", Ui.BG)
    fun layout(c: Context) = prefs(c).getString("layout", GRID) ?: GRID

    fun setBg(c: Context, bg: String) = prefs(c).edit().putString("bg", bg).apply()
    fun setColor(c: Context, color: Int) = prefs(c).edit().putString("bg", BG_COLOR).putInt("color", color).apply()
    fun setLayout(c: Context, layout: String) = prefs(c).edit().putString("layout", layout).apply()

    /** How many strips to a row (0: the icon grid). */
    fun columns(c: Context): Int = layout(c).removePrefix("strip").toIntOrNull() ?: 0

    fun imageFile(c: Context) = File(c.filesDir, "background.jpg")

    /** A picture from the phone, scaled to at most 1600 px on its long side, kept as the background. */
    fun saveImage(c: Context, uri: Uri): Boolean = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
        val bmp = c.contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return@runCatching false
        imageFile(c).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        setBg(c, BG_IMAGE)
        true
    }.getOrDefault(false)

    /** Colours offered for a plain background. */
    val SWATCHES = intArrayOf(
        Ui.BG, 0xFFF4F1EA.toInt(), 0xFFE9F3EC.toInt(), 0xFFF3E9F2.toInt(),
        0xFF1E2230.toInt(), 0xFF203A43.toInt(), 0xFF3A2E4A.toInt(), 0xFF2B2B2B.toInt(),
    )
}
