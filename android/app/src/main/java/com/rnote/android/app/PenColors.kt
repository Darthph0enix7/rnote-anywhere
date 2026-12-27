package com.rnote.android.app

import com.rnote.android.ui.settings.EngineConfig
import com.rnote.android.ui.settings.PaletteState
import com.rnote.android.ui.settings.RnoteColor
import com.rnote.android.ui.settings.obj
import com.rnote.android.ui.settings.toJson
import com.rnote.android.ui.settings.withField
import kotlinx.serialization.json.JsonObject

private fun JsonObject.changed(key: String, change: (JsonObject) -> JsonObject) = withField(key, change(obj(key)))

/** One colour for all pens, as in the web app. */
internal fun EngineConfig.withPenColor(fill: Boolean, color: RnoteColor): EngineConfig {
    val field = if (fill) "fill_color" else "stroke_color"
    fun JsonObject.colored(vararg options: String) = options.fold(this) { o, key -> o.changed(key) { it.withField(field, color.toJson()) } }
    return EngineConfig(json.changed("pens_config") { pens ->
        val shapes = pens
            .changed("brush_config") { if (fill) it.colored("marker_options", "solid_options") else it.colored("marker_options", "solid_options", "textured_options") }
            .changed("shaper_config") { it.colored("smooth_options", "rough_options") }
        if (fill) shapes
        else shapes.changed("typewriter_config") { t -> t.changed("text_style") { it.withField("color", color.toJson()) } }
    })
}

/** The colour bar. Its pads show the colours of the pen in use. */
internal fun paletteOf(settings: AppSettings, config: EngineConfig, tool: String): PaletteState {
    val pens = config.pens
    val rough = pens.shaper.style == "rough"
    val stroke = when (tool) {
        "brush" -> pens.brush.options.strokeColor
        "shaper" -> if (rough) pens.shaper.roughOptions.strokeColor else pens.shaper.smoothOptions.strokeColor
        "typewriter" -> pens.typewriter.textStyle.color
        else -> null
    }
    val fill = if (tool != "shaper") null else if (rough) pens.shaper.roughOptions.fillColor else pens.shaper.smoothOptions.fillColor
    return PaletteState(settings.paletteNamed, stroke ?: settings.strokeColor, fill ?: settings.fillColor, settings.paletteActive)
}
