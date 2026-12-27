package com.rnote.android.ui.settingspage

/*
 * The document configuration as the engine keeps it (`DocumentConfig` of the engine JSON):
 * `format`, `background` and `layout`. Changes go through paths so that unknown fields survive.
 */

import androidx.compose.runtime.Immutable
import com.rnote.android.ui.settings.RnoteColor
import com.rnote.android.ui.settings.obj
import com.rnote.android.ui.settings.num
import com.rnote.android.ui.settings.str
import com.rnote.android.ui.settings.bool
import com.rnote.android.ui.settings.stringList
import com.rnote.android.ui.settings.withColor
import com.rnote.android.ui.settings.withField
import com.rnote.android.ui.settings.withStrings
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The default document configuration of the engine: A3 portrait at 96 dpi, dots, infinite. */
fun defaultDocumentConfig(): JsonObject = DefaultDocumentConfig

private val DefaultDocumentConfig: JsonObject = buildJsonObject {
    put("format", buildJsonObject {
        put("width", 1123.0)
        put("height", 1587.0)
        put("dpi", 96.0)
        put("orientation", "portrait")
        put("border_color", colorJson(BorderColorDefault))
        put("show_borders", true)
        put("show_origin_indicator", true)
    })
    put("background", buildJsonObject {
        put("color", colorJson(PageColorDefault))
        put("pattern", "dots")
        put("pattern_size", JsonArray(listOf(JsonPrimitive(32.0), JsonPrimitive(32.0))))
        put("pattern_color", colorJson(PatternColorDefault))
        put("pattern_width", 1.0)
    })
    put("layout", "infinite")
}

private fun colorJson(c: RnoteColor): JsonObject = buildJsonObject {
    put("r", c.r.toDouble())
    put("g", c.g.toDouble())
    put("b", c.b.toDouble())
    put("a", c.a.toDouble())
}

/** A document configuration with the getters and setters the settings page needs. */
@Immutable
@JvmInline
value class DocumentConfigEditor(val json: JsonObject) {
    private val format get() = json.obj("format")
    private val background get() = json.obj("background")

    // Format
    val width: Double get() = format.num("width", 1123.0)
    val height: Double get() = format.num("height", 1587.0)
    val dpi: Double get() = format.num("dpi", 96.0)
    val orientation: String get() = format.str("orientation", if (width <= height) "portrait" else "landscape")
    val borderColor: RnoteColor get() = borderColorOrNull() ?: BorderColorDefault
    val showBorders: Boolean get() = format.bool("show_borders", true)
    val showOriginIndicator: Boolean get() = format.bool("show_origin_indicator", true)

    private fun borderColorOrNull(): RnoteColor? = format.colorOrNull("border_color")

    fun withWidth(value: Double): DocumentConfigEditor = withFormat(format.withField("width", value))
    fun withHeight(value: Double): DocumentConfigEditor = withFormat(format.withField("height", value))
    fun withDpi(value: Double): DocumentConfigEditor = withFormat(format.withField("dpi", value))
    fun withOrientation(value: String): DocumentConfigEditor = withFormat(format.withField("orientation", value))
    fun withBorderColor(value: RnoteColor): DocumentConfigEditor = withFormat(format.withColor("border_color", value))
    fun withShowBorders(value: Boolean): DocumentConfigEditor = withFormat(format.withField("show_borders", value))
    fun withShowOriginIndicator(value: Boolean): DocumentConfigEditor = withFormat(format.withField("show_origin_indicator", value))

    /** Sets width, height and dpi, and the orientation that follows from the size. */
    fun withFormatSize(w: Double, h: Double, d: Double): DocumentConfigEditor =
        withWidth(w).withHeight(h).withDpi(d).withOrientation(if (w <= h) "portrait" else "landscape")

    private fun withFormat(value: JsonObject): DocumentConfigEditor = DocumentConfigEditor(json.withField("format", value))

    // Background
    val backgroundColor: RnoteColor get() = background.colorOrNull("color") ?: PageColorDefault
    val pattern: String get() = background.str("pattern", "dots")
    val patternSize: List<Double> get() = patternSizeValues().ifEmpty { listOf(32.0, 32.0) }.let { if (it.size == 2) it else listOf(it[0], 32.0) }
    val patternColor: RnoteColor get() = background.colorOrNull("pattern_color") ?: PatternColorDefault
    val patternWidth: Double get() = background.num("pattern_width", 1.0)

    private fun patternSizeValues(): List<Double> = (background["pattern_size"] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.content?.toDoubleOrNull() } ?: emptyList()

    fun withBackgroundColor(value: RnoteColor): DocumentConfigEditor = withBackground(background.withColor("color", value))
    fun withPattern(value: String): DocumentConfigEditor = withBackground(background.withField("pattern", value))
    fun withPatternSize(index: Int, px: Double): DocumentConfigEditor {
        val size = patternSize.toMutableList()
        size[index] = px
        return withBackground(background.withField("pattern_size", JsonArray(size.map { JsonPrimitive(it) })))
    }
    fun withPatternColor(value: RnoteColor): DocumentConfigEditor = withBackground(background.withColor("pattern_color", value))
    fun withPatternWidth(value: Double): DocumentConfigEditor = withBackground(background.withField("pattern_width", value))

    private fun withBackground(value: JsonObject): DocumentConfigEditor = DocumentConfigEditor(json.withField("background", value))

    // Layout
    val layout: String get() = json.str("layout", "infinite")
    fun withLayout(value: String): DocumentConfigEditor = DocumentConfigEditor(json.withField("layout", value))

    /** Invert the brightness of the page, pattern and border colours, as the web's Invert button does. */
    fun inverted(): DocumentConfigEditor {
        fun inv(c: RnoteColor) = RnoteColor(1f - c.r, 1f - c.g, 1f - c.b, c.a)
        var next = withBackgroundColor(inv(backgroundColor)).withPatternColor(inv(patternColor)).withBorderColor(inv(borderColor))
        if (next.backgroundColor.a == 0f && next.borderColor.a == 0f) next = next.withBackgroundColor(RnoteColor.White)
        return next
    }

    /** The look a new document takes from this one: what the Document preset keeps. */
    fun look(): com.rnote.android.app.DocumentLook = com.rnote.android.app.DocumentLook(
        layout = layout,
        backgroundColor = backgroundColor,
        pattern = pattern,
        patternSize = patternSize,
        patternColor = patternColor,
        patternWidth = patternWidth,
        borderColor = borderColor,
        showBorders = showBorders,
        showOriginIndicator = showOriginIndicator,
    )

    /** Applies a document look to this configuration; the page format stays. */
    fun withLook(look: com.rnote.android.app.DocumentLook): DocumentConfigEditor =
        withLayout(look.layout)
            .withBackgroundColor(look.backgroundColor)
            .withPattern(look.pattern)
            .withPatternSize(0, look.patternSize[0])
            .withPatternSize(1, look.patternSize[1])
            .withPatternColor(look.patternColor)
            .withPatternWidth(look.patternWidth)
            .withBorderColor(look.borderColor)
            .withShowBorders(look.showBorders)
            .withShowOriginIndicator(look.showOriginIndicator)

    /** The page format a new document takes from this one: what the Format preset keeps. */
    fun pageFormat(): com.rnote.android.app.PageFormat = com.rnote.android.app.PageFormat(width, height, dpi)

    fun withPageFormat(f: com.rnote.android.app.PageFormat): DocumentConfigEditor = withFormatSize(f.width, f.height, f.dpi)
}

private fun JsonObject.colorOrNull(key: String): RnoteColor? {
    val c = this[key] as? JsonObject ?: return null
    return RnoteColor(c.num("r", 0.0).toFloat(), c.num("g", 0.0).toFloat(), c.num("b", 0.0).toFloat(), c.num("a", 1.0).toFloat())
}
