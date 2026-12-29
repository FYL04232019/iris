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
    /** Sites as coloured strips, each as wide as its name, as many to a row as fit. */
    const val AUTO = "auto"

    private fun prefs(c: Context) = c.getSharedPreferences("look", Context.MODE_PRIVATE)

    /** A picture, the wallpaper or a dark colour behind the home page: its boxes let it show a little through. */
    fun busy(c: Context) = when (bg(c)) {
        BG_WALLPAPER, BG_IMAGE -> true
        BG_COLOR -> android.graphics.Color.luminance(color(c)) < 0.5f
        else -> false
    }

    /** The fill of the home page's boxes and of the toolbar (everywhere): 90% white over a busy background, else white. */
    fun field(c: Context) = if (busy(c)) 0xE6FFFFFF.toInt() else Ui.CARD

    fun bg(c: Context) = prefs(c).getString("bg", BG_DEFAULT) ?: BG_DEFAULT
    fun color(c: Context) = prefs(c).getInt("color", Ui.BG)
    fun layout(c: Context) = prefs(c).getString("layout", GRID) ?: GRID

    fun setBg(c: Context, bg: String) = prefs(c).edit().putString("bg", bg).apply()
    fun setColor(c: Context, color: Int) = prefs(c).edit().putString("bg", BG_COLOR).putInt("color", color).apply()
    fun setLayout(c: Context, layout: String) = prefs(c).edit().putString("layout", layout).apply()

    /** 首屏: what is shown before the home page when Iris starts: nothing (the default), 表盘 or 宠物. */
    const val FACE_NONE = "none"
    const val FACE_DIAL = "dial"
    const val FACE_PET = "pet"

    fun face(c: Context): String = prefs(c).getString("face", null)
        ?: if (prefs(c).getBoolean("dial", false)) FACE_DIAL else FACE_NONE  // before 宠物: a 表盘 switch
    fun setFace(c: Context, face: String) = prefs(c).edit().putString("face", face).apply()

    /** A 首屏 is wanted (表盘 or 宠物). */
    fun dial(c: Context) = face(c) != FACE_NONE

    // ---- 隐私遮挡: for screenshots, the apps' and sites' icons and names (and the tags) are blurred ----

    const val VEIL_OFF = 0
    const val VEIL_ALL = 1
    const val VEIL_MARKED = 2

    fun veil(c: Context) = prefs(c).getInt("veil", VEIL_OFF)
    fun setVeil(c: Context, v: Int) = prefs(c).edit().putInt("veil", v).apply()

    /** Apps (by their id) marked private. */
    fun secretApps(c: Context): Set<String> = prefs(c).getStringSet("secretApps", emptySet()) ?: emptySet()
    fun setSecretApp(c: Context, id: String, on: Boolean) =
        prefs(c).edit().putStringSet("secretApps", secretApps(c).toMutableSet().apply { if (on) add(id) else remove(id) }).apply()

    fun hidesTag(c: Context, t: String) = when (veil(c)) { VEIL_ALL -> true; VEIL_MARKED -> t in Nav.secret; else -> false }
    fun hidesSite(c: Context, s: Site) = when (veil(c)) { VEIL_ALL -> true; VEIL_MARKED -> s.secret || s.tags.any { it in Nav.secret }; else -> false }
    fun hidesApp(c: Context, id: String) = when (veil(c)) { VEIL_ALL -> true; VEIL_MARKED -> id in secretApps(c); else -> false }

    /** Blurred (Android 12+); before that, not drawn (its place kept). */
    fun blur(v: android.view.View) {
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            val r = Ui.dp(v.context, 6).toFloat()
            v.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.DECAL))
        } else v.visibility = android.view.View.INVISIBLE
    }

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
