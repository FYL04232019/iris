package com.caverock.androidsvg

/**
 * Where a dashed outline starts. SVG and the browsers start a circle and an ellipse at 3 o'clock,
 * and a rounded rect where its top edge starts; AndroidSVG 1.4 (its last version) starts them at
 * 12 o'clock and on the left edge, so the gaps fall elsewhere (a ring is turned by 90 degrees).
 * Here these shapes become the same outline as a path that starts where it should.
 * In the library's package: its tree of elements is open only there.
 */
object DashStart {
    private const val ARC = 0.5522847498f // the library's own (a quarter circle as a Bezier curve)

    /** [text]: the source of [svg]. One without dashes is left as it is (so is one with markers: they would show on a path). */
    fun fix(svg: SVG, text: String) {
        if (!text.contains("dasharray") || text.contains("<marker")) return
        walk(svg.rootElement, null, svg.renderDPI)
    }

    private fun walk(c: SVG.SvgContainer, outer: SVG.Box?, dpi: Float) {
        // What a percentage is of: the nearest viewBox around.
        val box = if (c is SVG.SvgViewBoxContainer) c.viewBox else outer
        val kids = c.children
        for (i in kids.indices) {
            val k = kids[i]
            val p = when (k) {
                is SVG.Circle -> circle(k, box, dpi)
                is SVG.Ellipse -> ellipse(k, box, dpi)
                is SVG.Rect -> rect(k, box, dpi)
                else -> null
            }
            if (p != null) kids[i] = p else if (k is SVG.SvgContainer) walk(k, box, dpi)
        }
    }

    /** In user units; null where only the drawing itself can tell (font sizes, no viewBox): the shape is then left alone. */
    private fun len(l: SVG.Length, of: Float?, dpi: Float): Float? = when (l.unit) {
        SVG.Unit.em, SVG.Unit.ex -> null
        SVG.Unit.percent -> of?.let { l.value * it / 100f }
        else -> l.floatValue(dpi)
    }
    private fun x(l: SVG.Length?, b: SVG.Box?, dpi: Float) = if (l == null) 0f else len(l, b?.width, dpi)
    private fun y(l: SVG.Length?, b: SVG.Box?, dpi: Float) = if (l == null) 0f else len(l, b?.height, dpi)

    private fun circle(o: SVG.Circle, b: SVG.Box?, dpi: Float): SVG.Path? {
        val diagonal = b?.let { Math.sqrt((it.width * it.width + it.height * it.height) / 2.0).toFloat() }
        val r = len(o.r ?: return null, diagonal, dpi) ?: return null
        return oval(o, x(o.cx, b, dpi) ?: return null, y(o.cy, b, dpi) ?: return null, r, r)
    }

    private fun ellipse(o: SVG.Ellipse, b: SVG.Box?, dpi: Float): SVG.Path? {
        if (o.rx == null || o.ry == null) return null
        return oval(o, x(o.cx, b, dpi) ?: return null, y(o.cy, b, dpi) ?: return null, x(o.rx, b, dpi) ?: return null, y(o.ry, b, dpi) ?: return null)
    }

    /** From 3 o'clock, clockwise. */
    private fun oval(o: SVG.GraphicsElement, cx: Float, cy: Float, rx: Float, ry: Float): SVG.Path? {
        if (rx <= 0f || ry <= 0f) return null
        val kx = rx * ARC
        val ky = ry * ARC
        return path(o, cx - rx, cy - ry, rx * 2, ry * 2) {
            moveTo(cx + rx, cy)
            cubicTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry)
            cubicTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy)
            cubicTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry)
            cubicTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy)
            close()
        }
    }

    /** From the top edge's left end, clockwise. Square corners start there in the library too. */
    private fun rect(o: SVG.Rect, b: SVG.Box?, dpi: Float): SVG.Path? {
        if (o.width == null || o.height == null || (o.rx == null && o.ry == null)) return null
        val l = x(o.x, b, dpi) ?: return null
        val t = y(o.y, b, dpi) ?: return null
        val w = x(o.width, b, dpi) ?: return null
        val h = y(o.height, b, dpi) ?: return null
        val rx = minOf((if (o.rx != null) x(o.rx, b, dpi) else y(o.ry, b, dpi)) ?: return null, w / 2)
        val ry = minOf((if (o.ry != null) y(o.ry, b, dpi) else x(o.rx, b, dpi)) ?: return null, h / 2)
        if (rx <= 0f || ry <= 0f) return null
        val r = l + w
        val m = t + h
        val kx = rx * (1 - ARC)
        val ky = ry * (1 - ARC)
        return path(o, l, t, w, h) {
            moveTo(l + rx, t)
            lineTo(r - rx, t)
            cubicTo(r - kx, t, r, t + ky, r, t + ry)
            lineTo(r, m - ry)
            cubicTo(r, m - ky, r - kx, m, r - rx, m)
            lineTo(l + rx, m)
            cubicTo(l + kx, m, l, m - ky, l, m - ry)
            lineTo(l, t + ry)
            cubicTo(l, t + ky, l + kx, t, l + rx, t)
            close()
        }
    }

    /** Keeps the name of the shape it stands for: a style sheet's rules go by it. */
    private class Outline(val name: String) : SVG.Path() {
        override fun getNodeName() = name
    }

    private fun path(o: SVG.GraphicsElement, l: Float, t: Float, w: Float, h: Float, draw: SVG.PathDefinition.() -> Unit): SVG.Path =
        Outline(o.nodeName).also {
            it.document = o.document
            it.parent = o.parent
            it.id = o.id
            it.spacePreserve = o.spacePreserve
            it.baseStyle = o.baseStyle
            it.style = o.style
            it.classNames = o.classNames
            it.transform = o.transform
            it.requiredFeatures = o.requiredFeatures
            it.requiredExtensions = o.requiredExtensions
            it.systemLanguage = o.systemLanguage
            it.requiredFormats = o.requiredFormats
            it.requiredFonts = o.requiredFonts
            it.boundingBox = SVG.Box(l, t, w, h)
            it.d = SVG.PathDefinition().apply(draw)
        }
}
