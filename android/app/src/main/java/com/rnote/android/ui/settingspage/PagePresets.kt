package com.rnote.android.ui.settingspage

/*
 * Page format presets, the document look preset and the unit conversion of the settings page,
 * after `web/src/ui/pages.ts`, `web/src/ui/settings/presets.ts` and `settings/measure.ts`.
 */

import androidx.compose.runtime.Immutable
import com.rnote.android.app.DocumentLook
import com.rnote.android.app.PageFormat

@Immutable
data class PageFormatPreset(val id: String, val label: String, val mm: List<Double>? = null)

/** The format presets of desktop Rnote, in the order of the format picker. */
val FormatPresets: List<PageFormatPreset> = listOf(
    PageFormatPreset("a6", "A6", listOf(105.0, 148.0)),
    PageFormatPreset("a5", "A5", listOf(148.0, 210.0)),
    PageFormatPreset("a4", "A4", listOf(210.0, 297.0)),
    PageFormatPreset("a3", "A3", listOf(297.0, 420.0)),
    PageFormatPreset("a2", "A2", listOf(420.0, 594.0)),
    PageFormatPreset("us_letter", "US Letter", listOf(215.9, 279.4)),
    PageFormatPreset("us_legal", "US Legal", listOf(215.9, 355.6)),
    PageFormatPreset("custom", "Custom size", null),
)

const val MIN_FORMAT_SIZE = 1.0
const val MAX_FORMAT_SIZE = 30000.0
const val MIN_DPI = 1.0
const val MAX_DPI = 5000.0
const val DEFAULT_WIDTH = 1123.0
const val DEFAULT_HEIGHT = 1587.0
const val DEFAULT_DPI = 96.0

/** The size of a preset in pixels at [dpi], in whole pixels. */
fun presetPx(id: String, portrait: Boolean, dpi: Double): Pair<Double, Double> {
    val preset = FormatPresets.firstOrNull { it.id == id } ?: return DEFAULT_WIDTH to DEFAULT_HEIGHT
    val mm = preset.mm ?: return DEFAULT_WIDTH to DEFAULT_HEIGHT
    val w = Math.round(mm[0] / 25.4 * dpi).toDouble()
    val h = Math.round(mm[1] / 25.4 * dpi).toDouble()
    return if (portrait) w to h else h to w
}

/** The preset a size belongs to, allowing a pixel of rounding either way; `custom` if none. */
fun detectFormatPreset(width: Double, height: Double, dpi: Double): String {
    if (!width.isFinite() || !height.isFinite() || !dpi.isFinite() || dpi <= 0) return "custom"
    val short = minOf(width, height)
    val long = maxOf(width, height)
    for (p in FormatPresets) {
        val mm = p.mm ?: continue
        val a = mm[0] / 25.4 * dpi
        val b = mm[1] / 25.4 * dpi
        if (Math.abs(short - a) <= 1.5 && Math.abs(long - b) <= 1.5) return p.id
    }
    return "custom"
}

fun isPortrait(width: Double, height: Double): Boolean = width <= height

/** Whether a stored value can be used as a page format preset. */
fun isPageFormat(f: PageFormat?): Boolean =
    f != null && f.width.isFinite() && f.height.isFinite() && f.dpi.isFinite() && f.width > 0 && f.height > 0 && f.dpi > 0

/** Whether a stored value can be used as a document look preset. */
fun isDocumentLook(look: DocumentLook?): Boolean =
    look != null && look.patternSize.size == 2 && look.patternSize.all { it.isFinite() }

/** The document layouts of the Document group, in the order of the picker. */
val LayoutOptions = listOf(
    "fixed_size" to "Fixed Size",
    "continuous_vertical" to "Continuous Vertical",
    "semi_infinite" to "Semi Infinite",
    "infinite" to "Infinite",
)

/** The background patterns of the Document group. */
val PatternOptions = listOf(
    "none" to "None",
    "lines" to "Lines",
    "grid" to "Grid",
    "dots" to "Dots",
    "isometric_grid" to "Isometric Grid",
    "isometric_dots" to "Isometric Dots",
)

/** Like desktop: grid and dots have a width; every pattern but none has a height and a thickness. */
fun patternHasWidth(pattern: String): Boolean = pattern == "grid" || pattern == "dots"
fun patternHasHeight(pattern: String): Boolean = pattern != "none"
fun patternHasThickness(pattern: String): Boolean = pattern != "none"

/** The threshold of the pattern size, clamped by the engine. */
fun clampPatternSize(px: Double): Double = px.coerceIn(1.0, 128.0)
fun clampPatternWidth(value: Double): Double = value.coerceIn(0.25, 4.0)

/** The colour of the page borders of desktop Rnote: GNOME_BRIGHTS[2]. */
val BorderColorDefault = com.rnote.android.ui.settings.RnoteColor(0xDE / 255f, 0xDD / 255f, 0xDA / 255f)
val PageColorDefault = com.rnote.android.ui.settings.RnoteColor(1f, 1f, 1f)
val PatternColorDefault = com.rnote.android.ui.settings.RnoteColor(0.8f, 0.9f, 1.0f)

/** The look of a new document, as the settings group shows it when the note has none. */
val DefaultDocumentLook = DocumentLook(
    layout = "infinite",
    backgroundColor = PageColorDefault,
    pattern = "dots",
    patternSize = listOf(32.0, 32.0),
    patternColor = PatternColorDefault,
    patternWidth = 1.0,
    borderColor = BorderColorDefault,
    showBorders = true,
    showOriginIndicator = true,
)


/** Which colour of the document the colour dialog changes. */
enum class ColorTarget { BORDER, PAGE, PATTERN }

/** The title of the colour dialog for each target (EditDocument.svelte PICK_TITLE). */
val ColorTarget.title: String
    get() = when (this) {
        ColorTarget.BORDER -> "Format Border Color"
        ColorTarget.PAGE -> "Background Color"
        ColorTarget.PATTERN -> "Pattern Color"
    }

/** The colour of the document the target names. */
fun DocumentConfigEditor.colorOf(target: ColorTarget): com.rnote.android.ui.settings.RnoteColor = when (target) {
    ColorTarget.BORDER -> borderColor
    ColorTarget.PAGE -> backgroundColor
    ColorTarget.PATTERN -> patternColor
}

/** Changes the colour of the document the target names. The page colour has no transparency. */
fun DocumentConfigEditor.withColor(target: ColorTarget, color: com.rnote.android.ui.settings.RnoteColor): DocumentConfigEditor = when (target) {
    ColorTarget.BORDER -> withBorderColor(color)
    ColorTarget.PAGE -> withBackgroundColor(color.copy(a = 1f))
    ColorTarget.PATTERN -> withPatternColor(color)
}
