package com.rnote.android.ui.dialogs

import com.rnote.android.ui.settings.RnoteColor
import com.rnote.android.ui.settings.sameColor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A column of the GNOME colour chooser: five shades from light to dark (`web/src/ui/palette.ts`). */
internal class GnomeColumn(val name: String, val shades: List<Long>)

/** The GNOME palette of the desktop colour chooser, in the order the dialog shows it. */
internal val GnomePalette: List<GnomeColumn> = listOf(
    GnomeColumn("Blue", listOf(0x99c1f1, 0x62a0ea, 0x3584e4, 0x1c71d8, 0x1a5fb4)),
    GnomeColumn("Green", listOf(0x8ff0a4, 0x57e389, 0x33d17a, 0x2ec27e, 0x26a269)),
    GnomeColumn("Yellow", listOf(0xf9f06b, 0xf8e45c, 0xf6d32d, 0xf5c211, 0xe5a50a)),
    GnomeColumn("Orange", listOf(0xffbe6f, 0xffa348, 0xff7800, 0xe66100, 0xc64600)),
    GnomeColumn("Red", listOf(0xf66151, 0xed333b, 0xe01b24, 0xc01c28, 0xa51d2d)),
    GnomeColumn("Purple", listOf(0xdc8add, 0xc061cb, 0x9141ac, 0x813d9c, 0x613583)),
    GnomeColumn("Brown", listOf(0xcdab8f, 0xb5835a, 0x986a44, 0x865e3c, 0x63452c)),
    GnomeColumn("Light", listOf(0xffffff, 0xf6f5f4, 0xdeddda, 0xc0bfbc, 0x9a9996)),
    GnomeColumn("Dark", listOf(0x77767b, 0x5e5c64, 0x3d3846, 0x241f31, 0x000000)),
)

internal fun gnomeColor(shade: Long, a: Float = 1f): RnoteColor = RnoteColor(
    r = ((shade shr 16) and 0xff) / 255f,
    g = ((shade shr 8) and 0xff) / 255f,
    b = (shade and 0xff) / 255f,
    a = a,
)

/** `#rrggbb`, or `#rrggbbaa` when the colour is not opaque. */
internal fun toHexAlpha(c: RnoteColor): String = c.toHtml()

/** Parses `#rgb`, `#rgba`, `#rrggbb` or `#rrggbbaa`; null when the text is not a colour. */
internal fun parseHexAlpha(text: String): RnoteColor? {
    val m = Regex("^#?([0-9a-f]{3,4}|[0-9a-f]{6}|[0-9a-f]{8})$", RegexOption.IGNORE_CASE).matchEntire(text.trim()) ?: return null
    var h = m.groupValues[1]
    if (h.length == 3 || h.length == 4) h = h.flatMap { listOf(it, it) }.joinToString("")
    fun byte(i: Int) = h.substring(i, i + 2).toInt(16) / 255f
    return if (h.length == 6) RnoteColor(byte(0), byte(2), byte(4), 1f) else RnoteColor(byte(0), byte(2), byte(4), byte(6))
}

/** Hue in degrees [0, 360), saturation and value [0, 1]. */
internal data class Hsv(val h: Float, val s: Float, val v: Float)

internal fun rgbToHsv(c: RnoteColor): Hsv {
    val r = c.r.coerceIn(0f, 1f)
    val g = c.g.coerceIn(0f, 1f)
    val b = c.b.coerceIn(0f, 1f)
    val max = max(r, max(g, b))
    val min = min(r, min(g, b))
    val d = max - min
    val h = if (d > 0f) {
        val sector = when (max) {
            r -> ((g - b) / d) % 6f
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        } * 60f
        if (sector < 0f) sector + 360f else sector
    } else {
        0f
    }
    return Hsv(h, if (max == 0f) 0f else d / max, max)
}

internal fun hsvToRgb(h: Float, s: Float, v: Float): Triple<Float, Float, Float> {
    val hue = ((h % 360f) + 360f) % 360f
    val c = v * s
    val x = c * (1f - abs(((hue / 60f) % 2f) - 1f))
    val m = v - c
    val (r, g, b) = when {
        hue < 60f -> Triple(c, x, 0f)
        hue < 120f -> Triple(x, c, 0f)
        hue < 180f -> Triple(0f, c, x)
        hue < 240f -> Triple(0f, x, c)
        hue < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Triple(r + m, g + m, b + m)
}

internal fun withAlpha(c: RnoteColor, a: Float): RnoteColor = c.copy(a = a.coerceIn(0f, 1f))

internal fun normalizeColor(c: RnoteColor, alpha: Boolean): RnoteColor = RnoteColor(
    c.r.coerceIn(0f, 1f),
    c.g.coerceIn(0f, 1f),
    c.b.coerceIn(0f, 1f),
    if (alpha) c.a.coerceIn(0f, 1f) else 1f,
)

/** Whole percent of the opacity, as the dialog shows it. */
internal fun alphaPercent(c: RnoteColor): Int = (c.a.coerceIn(0f, 1f) * 100f).roundToInt()

/** How many custom colours the chooser keeps, newest first, as GTK's colour dialog does. */
internal const val CUSTOM_COLORS_MAX = 8

/** Adds a colour to the custom colours, newest first, at most eight. */
internal fun addCustomColor(colors: List<RnoteColor>, color: RnoteColor): List<RnoteColor> {
    val next = listOf(color) + colors.filter { !sameColor(it, color) }
    return next.take(CUSTOM_COLORS_MAX)
}

/** Adds a colour that is not there yet at the end, oldest first, at most eight. */
internal fun addCustomColorExact(colors: List<RnoteColor>, color: RnoteColor): List<RnoteColor> {
    if (colors.any { sameColor(it, color) }) return colors
    return (colors + color).takeLast(CUSTOM_COLORS_MAX)
}

internal fun isGnomeColor(c: RnoteColor): Boolean =
    GnomePalette.any { col -> col.shades.any { sameColor(c, gnomeColor(it)) } }
