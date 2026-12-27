package com.rnote.android.ui.settings

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A colour as the engine stores it: channels 0..1, from `web/src/ui/palette.ts`. */
@Immutable
data class RnoteColor(val r: Float, val g: Float, val b: Float, val a: Float = 1f) {
    fun toCompose(): Color = Color(red = r, green = g, blue = b, alpha = a)

    fun toHtml(): String {
        fun h(v: Float) = (v.coerceIn(0f, 1f) * 255).roundToInt().toString(16).padStart(2, '0')
        return if (a >= 1f) "#${h(r)}${h(g)}${h(b)}" else "#${h(r)}${h(g)}${h(b)}${h(a)}"
    }

    companion object {
        val Black = RnoteColor(0f, 0f, 0f)
        val White = RnoteColor(1f, 1f, 1f)
        val Transparent = RnoteColor(0f, 0f, 0f, 0f)
    }
}

/** A colour with its name, as the palette shows it. */
@Immutable
data class NamedColor(val name: String, val color: RnoteColor)

/** The nine default colours of the palette (crates/rnote-ui/src/colorpicker/mod.rs default_color). */
val PaletteDefaults: List<NamedColor> = listOf(
    NamedColor("Black", RnoteColor(0f, 0f, 0f)),
    NamedColor("White", RnoteColor(1f, 1f, 1f)),
    NamedColor("Transparent", RnoteColor(0f, 0f, 0f, 0f)),
    NamedColor("Blue", RnoteColor(0.597f, 0.753f, 0.941f)),
    NamedColor("Dark blue", RnoteColor(0.101f, 0.371f, 0.703f)),
    NamedColor("Green", RnoteColor(0.148f, 0.632f, 0.41f)),
    NamedColor("Yellow", RnoteColor(0.957f, 0.757f, 0.066f)),
    NamedColor("Orange", RnoteColor(0.898f, 0.378f, 0f)),
    NamedColor("Red", RnoteColor(0.644f, 0.113f, 0.175f)),
)

/** Stroke and fill colour defaults of the desktop colour picker: GNOME_DARKS[4] and GNOME_BLUES[1]. */
val StrokeColorDefault: RnoteColor = RnoteColor(0f, 0f, 0f)
val FillColorDefault: RnoteColor = RnoteColor(0x62 / 255f, 0xA0 / 255f, 0xEA / 255f)

/** The palette of the colour bar: the nine colours and the active pad. */
@Immutable
data class PaletteState(
    val colors: List<NamedColor> = PaletteDefaults,
    val stroke: RnoteColor = StrokeColorDefault,
    val fill: RnoteColor = FillColorDefault,
    /** Which pad a chosen colour goes to: `"stroke"` or `"fill"`. */
    val active: String = "stroke",
) {
    val activeColor: RnoteColor get() = if (active == "stroke") stroke else fill
}

/** The quick widths of the width picker for the brush, shaper and eraser. */
@Immutable
data class PenSlots(
    val brush: List<Double> = listOf(2.0, 6.0, 12.0),
    val shaper: List<Double> = listOf(2.0, 6.0, 12.0),
    val eraser: List<Double> = listOf(4.0, 9.0, 24.0),
) {
    fun of(kind: String): List<Double> = when (kind) {
        "eraser" -> eraser
        "shaper" -> shaper
        else -> brush
    }

    fun with(kind: String, index: Int, width: Double): PenSlots {
        val next = of(kind).toMutableList().also { it[index] = width }
        return when (kind) {
            "eraser" -> copy(eraser = next)
            "shaper" -> copy(shaper = next)
            else -> copy(brush = next)
        }
    }
}

private fun to255(v: Float): Int = (v.coerceIn(0f, 1f) * 255).roundToInt()

/** Same colour by the 0..255 channels; alpha may differ by one step. */
fun sameColor(a: RnoteColor?, b: RnoteColor?): Boolean {
    if (a == null || b == null) return a === b
    return to255(a.r) == to255(b.r) && to255(a.g) == to255(b.g) && to255(a.b) == to255(b.b) &&
        kotlin.math.abs(to255(a.a) - to255(b.a)) <= 1
}

fun cssRgba(c: RnoteColor): String {
    val a = (c.a * 100).roundToInt() / 100f
    return "rgba(${to255(c.r)}, ${to255(c.g)}, ${to255(c.b)}, $a)"
}

/** A readable name for a colour, with its transparency, as the colour bar announces it. */
fun colorName(c: RnoteColor): String {
    val alpha = (min(1f, max(0f, c.a)) * 100).roundToInt()
    if (alpha == 0) return "Transparent"
    val r = to255(c.r)
    val g = to255(c.g)
    val b = to255(c.b)
    val mx = max(r, max(g, b))
    val mn = min(r, min(g, b))
    var hue = 0f
    var sat = 0f
    val value = mx / 255f
    val chroma = mx - mn
    if (chroma > 0) {
        sat = chroma / mx.toFloat()
        hue = when (mx) {
            r -> ((g - b).toFloat() / chroma) % 6f
            g -> (b - r).toFloat() / chroma + 2f
            else -> (r - g).toFloat() / chroma + 4f
        } * 60f
        if (hue < 0) hue += 360f
    }
    val base = if (sat < 0.12f) {
        when {
            value > 0.92f -> "White"
            value < 0.08f -> "Black"
            value < 0.3f -> "Dark grey"
            value < 0.7f -> "Grey"
            else -> "Light grey"
        }
    } else if (value < 0.3f) {
        "Dark ${hueName(hue)}"
    } else if (value > 0.8f && sat < 0.5f) {
        "Light ${hueName(hue)}"
    } else {
        hueName(hue)
    }
    val name = base.replaceFirstChar { it.uppercaseChar() }
    return if (alpha < 100) "$name, $alpha% opaque" else name
}

private fun hueName(hue: Float): String = when {
    hue < 15f || hue >= 345f -> "red"
    hue < 45f -> "orange"
    hue < 70f -> "yellow"
    hue < 160f -> "green"
    hue < 195f -> "teal"
    hue < 255f -> "blue"
    hue < 290f -> "purple"
    else -> "pink"
}

/** Black or white, whichever is readable on the colour. */
fun onColor(c: RnoteColor): Color =
    if (c.a < 0.5f) Color.Unspecified else if (0.299f * c.r + 0.587f * c.g + 0.114f * c.b > 0.5f) Color(0xFF000000) else Color(0xFFFFFFFF)
