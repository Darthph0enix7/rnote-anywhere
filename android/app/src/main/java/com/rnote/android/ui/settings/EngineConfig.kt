package com.rnote.android.ui.settings

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/*
 * The settings of the engine, named as in desktop Rnote and `web/src/editor/config.ts`
 * (serde names). They are read from and written back to a kotlinx.serialization
 * JsonObject by path: only the field that changes is replaced, so every field this
 * file does not know survives a round trip.
 */

/** The six pens of the tool bar, in the order of the desktop pen picker. */
val PenStyles: List<String> = listOf("brush", "shaper", "typewriter", "eraser", "selector", "tools")

// ---- JSON helpers -------------------------------------------------------------

internal fun JsonObject.obj(key: String): JsonObject = this[key] as? JsonObject ?: JsonObject(emptyMap())

internal fun JsonObject.withField(key: String, value: JsonElement): JsonObject =
    JsonObject(LinkedHashMap<String, JsonElement>(size + 1).apply {
        putAll(this@withField)
        put(key, value)
    })

internal fun JsonObject.withField(key: String, value: JsonObject): JsonObject = withField(key, value as JsonElement)
internal fun JsonObject.withField(key: String, value: String): JsonObject = withField(key, JsonPrimitive(value))
internal fun JsonObject.withField(key: String, value: Boolean): JsonObject = withField(key, JsonPrimitive(value))
internal fun JsonObject.withField(key: String, value: Double): JsonObject = withField(key, JsonPrimitive(value))
internal fun JsonObject.withField(key: String, value: Int): JsonObject = withField(key, JsonPrimitive(value))

internal fun JsonObject.num(key: String, default: Double): Double =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull ?: default

internal fun JsonObject.str(key: String, default: String): String =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: default

internal fun JsonObject.bool(key: String, default: Boolean): Boolean =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: default

internal fun JsonObject.colorOrNull(key: String): RnoteColor? {
    val c = this[key] as? JsonObject ?: return null
    return RnoteColor(c.num("r", 0.0).toFloat(), c.num("g", 0.0).toFloat(), c.num("b", 0.0).toFloat(), c.num("a", 1.0).toFloat())
}

internal fun RnoteColor.toJson(): JsonObject = buildJsonObject {
    put("r", r.toDouble())
    put("g", g.toDouble())
    put("b", b.toDouble())
    put("a", a.toDouble())
}

internal fun JsonObject.withColor(key: String, color: RnoteColor?): JsonObject =
    withField(key, color?.toJson() ?: JsonNull)

internal fun JsonObject.stringList(key: String): List<String> =
    (this[key] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content } ?: emptyList()

internal fun JsonObject.withStrings(key: String, values: List<String>): JsonObject =
    withField(key, buildJsonArray { values.forEach { add(JsonPrimitive(it)) } })

// ---- EngineConfig ---------------------------------------------------------------

/** The engine configuration: `EngineConfig` of config.ts. */
@Immutable
@JvmInline
value class EngineConfig(val json: JsonObject) {
    val pens: PensConfig get() = PensConfig(json.obj("pens_config"))
    val penSounds: Boolean get() = json.bool("pen_sounds", false)
    val optimizeEpd: Boolean get() = json.bool("optimize_epd", false)
    val snapPositions: Boolean get() = json.bool("snap_positions", false)

    fun withPens(block: (PensConfig) -> PensConfig): EngineConfig =
        EngineConfig(json.withField("pens_config", block(pens).json))

    fun withPenSounds(value: Boolean): EngineConfig = EngineConfig(json.withField("pen_sounds", value))
    fun withOptimizeEpd(value: Boolean): EngineConfig = EngineConfig(json.withField("optimize_epd", value))
    fun withSnapPositions(value: Boolean): EngineConfig = EngineConfig(json.withField("snap_positions", value))

    fun encode(): String = json.toString()

    companion object {
        fun parse(text: String): EngineConfig = EngineConfig(Json.parseToJsonElement(text).jsonObject)
        fun default(): EngineConfig = EngineConfig(defaultConfigJson())
    }
}

@Immutable
@JvmInline
value class PensConfig(val json: JsonObject) {
    val brush: BrushConfig get() = BrushConfig(json.obj("brush_config"))
    val shaper: ShaperConfig get() = ShaperConfig(json.obj("shaper_config"))
    val typewriter: TypewriterConfig get() = TypewriterConfig(json.obj("typewriter_config"))
    val eraser: EraserConfig get() = EraserConfig(json.obj("eraser_config"))
    val selector: SelectorConfig get() = SelectorConfig(json.obj("selector_config"))
    val tools: ToolsConfig get() = ToolsConfig(json.obj("tools_config"))
    val shortcuts: JsonObject get() = json.obj("shortcuts")

    fun withBrush(block: (BrushConfig) -> BrushConfig): PensConfig = PensConfig(json.withField("brush_config", block(brush).json))
    fun withShaper(block: (ShaperConfig) -> ShaperConfig): PensConfig = PensConfig(json.withField("shaper_config", block(shaper).json))
    fun withTypewriter(block: (TypewriterConfig) -> TypewriterConfig): PensConfig = PensConfig(json.withField("typewriter_config", block(typewriter).json))
    fun withEraser(block: (EraserConfig) -> EraserConfig): PensConfig = PensConfig(json.withField("eraser_config", block(eraser).json))
    fun withSelector(block: (SelectorConfig) -> SelectorConfig): PensConfig = PensConfig(json.withField("selector_config", block(selector).json))
    fun withTools(block: (ToolsConfig) -> ToolsConfig): PensConfig = PensConfig(json.withField("tools_config", block(tools).json))
}

@Immutable
@JvmInline
value class BrushConfig(val json: JsonObject) {
    val builderType: String get() = json.str("builder_type", "modeled")
    val style: String get() = json.str("style", "solid")
    val texture: String get() = json.str("texture", "dots")
    val markerOptions: BrushOptions get() = BrushOptions(json.obj("marker_options"))
    val solidOptions: BrushOptions get() = BrushOptions(json.obj("solid_options"))
    val texturedOptions: BrushOptions get() = BrushOptions(json.obj("textured_options"))

    /** The options of the style the brush draws with: marker, solid or textured. */
    val options: BrushOptions get() = BrushOptions(json.obj(optionKey(style)))

    fun withBuilderType(value: String): BrushConfig = BrushConfig(json.withField("builder_type", value))
    fun withStyle(value: String): BrushConfig = BrushConfig(json.withField("style", value))
    fun withTexture(value: String): BrushConfig = BrushConfig(json.withField("texture", value))

    /** Replaces the options of the style the brush draws with now. */
    fun withOptions(block: (BrushOptions) -> BrushOptions): BrushConfig =
        BrushConfig(json.withField(optionKey(style), block(options).json))
}

internal fun optionKey(style: String): String = when (style) {
    "marker" -> "marker_options"
    "solid" -> "solid_options"
    else -> "textured_options"
}

/** The stroke options of a brush style; the textured one adds density and distribution. */
@Immutable
@JvmInline
value class BrushOptions(val json: JsonObject) {
    val strokeWidth: Double get() = json.num("stroke_width", 2.0)
    val strokeColor: RnoteColor? get() = json.colorOrNull("stroke_color")
    val pressureCurve: String get() = json.str("pressure_curve", "const")
    val density: Double get() = json.num("density", 5.0)
    val distribution: String get() = json.str("distribution", "Normal")

    fun withStrokeWidth(value: Double): BrushOptions = BrushOptions(json.withField("stroke_width", value))
    fun withStrokeColor(value: RnoteColor?): BrushOptions = BrushOptions(json.withColor("stroke_color", value))
    fun withPressureCurve(value: String): BrushOptions = BrushOptions(json.withField("pressure_curve", value))
    fun withDensity(value: Double): BrushOptions = BrushOptions(json.withField("density", value))
    fun withDistribution(value: String): BrushOptions = BrushOptions(json.withField("distribution", value))
}

@Immutable
@JvmInline
value class ShaperConfig(val json: JsonObject) {
    val builderType: String get() = json.str("builder_type", "line")
    val style: String get() = json.str("style", "smooth")
    val smoothOptions: SmoothOptions get() = SmoothOptions(json.obj("smooth_options"))
    val roughOptions: RoughOptions get() = RoughOptions(json.obj("rough_options"))
    val highlightMode: Boolean get() = json.bool("highlight_mode", false)
    val highlightOpacity: Double get() = json.num("highlight_opacity", 0.45)
    val constraints: Constraints get() = Constraints(json.obj("constraints"))

    val strokeWidth: Double get() = if (style == "rough") roughOptions.strokeWidth else smoothOptions.strokeWidth

    fun withBuilderType(value: String): ShaperConfig = ShaperConfig(json.withField("builder_type", value))
    fun withStyle(value: String): ShaperConfig = ShaperConfig(json.withField("style", value))
    fun withSmoothOptions(block: (SmoothOptions) -> SmoothOptions): ShaperConfig = ShaperConfig(json.withField("smooth_options", block(smoothOptions).json))
    fun withRoughOptions(block: (RoughOptions) -> RoughOptions): ShaperConfig = ShaperConfig(json.withField("rough_options", block(roughOptions).json))
    fun withHighlightMode(value: Boolean): ShaperConfig = ShaperConfig(json.withField("highlight_mode", value))
    fun withHighlightOpacity(value: Double): ShaperConfig = ShaperConfig(json.withField("highlight_opacity", value))
    fun withConstraints(block: (Constraints) -> Constraints): ShaperConfig = ShaperConfig(json.withField("constraints", block(constraints).json))

    fun withStrokeWidth(value: Double): ShaperConfig =
        if (style == "rough") withRoughOptions { it.withStrokeWidth(value) } else withSmoothOptions { it.withStrokeWidth(value) }
}

@Immutable
@JvmInline
value class SmoothOptions(val json: JsonObject) {
    val strokeWidth: Double get() = json.num("stroke_width", 2.0)
    val strokeColor: RnoteColor? get() = json.colorOrNull("stroke_color")
    val fillColor: RnoteColor? get() = json.colorOrNull("fill_color")
    val pressureCurve: String get() = json.str("pressure_curve", "const")
    val lineCap: String get() = json.str("line_cap", "straight")
    val lineStyle: String get() = json.str("line_style", "solid")

    fun withStrokeWidth(value: Double): SmoothOptions = SmoothOptions(json.withField("stroke_width", value))
    fun withStrokeColor(value: RnoteColor?): SmoothOptions = SmoothOptions(json.withColor("stroke_color", value))
    fun withFillColor(value: RnoteColor?): SmoothOptions = SmoothOptions(json.withColor("fill_color", value))
    fun withPressureCurve(value: String): SmoothOptions = SmoothOptions(json.withField("pressure_curve", value))
    fun withLineCap(value: String): SmoothOptions = SmoothOptions(json.withField("line_cap", value))
    fun withLineStyle(value: String): SmoothOptions = SmoothOptions(json.withField("line_style", value))
}

@Immutable
@JvmInline
value class RoughOptions(val json: JsonObject) {
    val strokeWidth: Double get() = json.num("stroke_width", 2.4)
    val strokeColor: RnoteColor? get() = json.colorOrNull("stroke_color")
    val fillColor: RnoteColor? get() = json.colorOrNull("fill_color")
    val fillStyle: String get() = json.str("fill_style", "hachure")
    /** In radians, as the engine and the files have it. */
    val hachureAngle: Double get() = json.num("hachure_angle", -0.716)
    /** In degrees, as it is shown. */
    val hachureDegrees: Double get() = Math.toDegrees(hachureAngle)

    fun withStrokeWidth(value: Double): RoughOptions = RoughOptions(json.withField("stroke_width", value))
    fun withStrokeColor(value: RnoteColor?): RoughOptions = RoughOptions(json.withColor("stroke_color", value))
    fun withFillColor(value: RnoteColor?): RoughOptions = RoughOptions(json.withColor("fill_color", value))
    fun withFillStyle(value: String): RoughOptions = RoughOptions(json.withField("fill_style", value))
    fun withHachureAngle(value: Double): RoughOptions = RoughOptions(json.withField("hachure_angle", value))
    fun withHachureDegrees(value: Double): RoughOptions = withHachureAngle(Math.toRadians(value))
}

@Immutable
@JvmInline
value class Constraints(val json: JsonObject) {
    val enabled: Boolean get() = json.bool("enabled", false)
    val ratios: List<String> get() = json.stringList("ratios")

    fun withEnabled(value: Boolean): Constraints = Constraints(json.withField("enabled", value))
    fun withRatios(value: List<String>): Constraints = Constraints(json.withStrings("ratios", value))
    fun toggleRatio(id: String): Constraints = withRatios(if (id in ratios) ratios - id else ratios + id)
}

@Immutable
@JvmInline
value class TypewriterConfig(val json: JsonObject) {
    val textStyle: TextStyleConfig get() = TextStyleConfig(json.obj("text_style"))
    val textWidth: Double get() = json.num("text_width", 600.0)

    fun withTextStyle(block: (TextStyleConfig) -> TextStyleConfig): TypewriterConfig =
        TypewriterConfig(json.withField("text_style", block(textStyle).json))

    fun withTextWidth(value: Double): TypewriterConfig = TypewriterConfig(json.withField("text_width", value))
}

@Immutable
@JvmInline
value class TextStyleConfig(val json: JsonObject) {
    val fontFamily: String get() = json.str("font_family", "serif")
    val fontSize: Double get() = json.num("font_size", 32.0)
    val fontWeight: Int get() = json.num("font_weight", 500.0).toInt()
    val fontStyle: String get() = json.str("font_style", "regular")
    val color: RnoteColor get() = json.colorOrNull("color") ?: RnoteColor.Black
    val alignment: String get() = json.str("alignment", "start")

    fun withFontFamily(value: String): TextStyleConfig = TextStyleConfig(json.withField("font_family", value))
    fun withFontSize(value: Double): TextStyleConfig = TextStyleConfig(json.withField("font_size", value))
    fun withFontWeight(value: Int): TextStyleConfig = TextStyleConfig(json.withField("font_weight", value))
    fun withFontStyle(value: String): TextStyleConfig = TextStyleConfig(json.withField("font_style", value))
    fun withColor(value: RnoteColor): TextStyleConfig = TextStyleConfig(json.withColor("color", value))
    fun withAlignment(value: String): TextStyleConfig = TextStyleConfig(json.withField("alignment", value))
}

@Immutable
@JvmInline
value class EraserConfig(val json: JsonObject) {
    val width: Double get() = json.num("width", 12.0)
    val style: String get() = json.str("style", "trash_colliding_strokes")

    fun withWidth(value: Double): EraserConfig = EraserConfig(json.withField("width", value))
    fun withStyle(value: String): EraserConfig = EraserConfig(json.withField("style", value))
}

@Immutable
@JvmInline
value class SelectorConfig(val json: JsonObject) {
    val style: String get() = json.str("style", "rectangle")
    val resizeLockAspectRatio: Boolean get() = json.bool("resize_lock_aspectratio", false)

    fun withStyle(value: String): SelectorConfig = SelectorConfig(json.withField("style", value))
    fun withResizeLockAspectRatio(value: Boolean): SelectorConfig =
        SelectorConfig(json.withField("resize_lock_aspectratio", value))
}

@Immutable
@JvmInline
value class ToolsConfig(val json: JsonObject) {
    val style: String get() = json.str("style", "verticalspace")
    private val verticalSpace: JsonObject get() = json.obj("verticalspace_tool_config")
    val limitMovementHorizontalBorders: Boolean get() = verticalSpace.bool("limit_movement_horizontal_borders", false)
    val limitMovementVerticalBorders: Boolean get() = verticalSpace.bool("limit_movement_vertical_borders", false)

    fun withStyle(value: String): ToolsConfig = ToolsConfig(json.withField("style", value))
    fun withLimitMovementHorizontalBorders(value: Boolean): ToolsConfig =
        ToolsConfig(json.withField("verticalspace_tool_config", verticalSpace.withField("limit_movement_horizontal_borders", value)))

    fun withLimitMovementVerticalBorders(value: Boolean): ToolsConfig =
        ToolsConfig(json.withField("verticalspace_tool_config", verticalSpace.withField("limit_movement_vertical_borders", value)))
}

// ---- Defaults (web/src/ui/defaults.ts, engine defaults) ---------------------------

private fun options(width: Double, curve: String = "linear", extra: JsonObject.() -> JsonObject = { this }): JsonObject {
    val base = buildJsonObject {
        put("stroke_width", width)
        put("stroke_color", RnoteColor.Black.toJson())
        put("pressure_curve", curve)
    }
    return base.extra()
}

private fun shortcut(style: String, mode: String): JsonObject = buildJsonObject {
    putJsonObject("change_pen_style") {
        put("style", style)
        put("mode", mode)
    }
}

/** The pen configuration the desktop stores in its settings, with its defaults. */
fun defaultConfigJson(): JsonObject = buildJsonObject {
    putJsonObject("pens_config") {
        putJsonObject("brush_config") {
            // The engine's default pen path model is "modeled"
            put("builder_type", "modeled")
            put("style", "solid")
            put("marker_options", options(12.0, curve = "const"))
            put("solid_options", options(2.0))
            put("textured_options", options(6.0) {
                withField("density", 5.0).withField("distribution", "Normal")
            })
            put("texture", "dots")
        }
        putJsonObject("shaper_config") {
            put("builder_type", "line")
            put("style", "smooth")
            putJsonObject("smooth_options") {
                put("stroke_width", 2.0)
                put("stroke_color", RnoteColor.Black.toJson())
                put("fill_color", JsonNull)
                put("pressure_curve", "linear")
                put("line_cap", "straight")
                put("line_style", "solid")
            }
            putJsonObject("rough_options") {
                put("stroke_width", 2.4)
                put("stroke_color", RnoteColor.Black.toJson())
                put("fill_color", JsonNull)
                put("fill_style", "hachure")
                put("hachure_angle", -0.716)
            }
            put("highlight_mode", false)
            put("highlight_opacity", 0.45)
            putJsonObject("constraints") {
                put("enabled", false)
                putJsonArray("ratios") {
                    add(JsonPrimitive("one_to_one"))
                    add(JsonPrimitive("horizontal"))
                    add(JsonPrimitive("vertical"))
                }
            }
        }
        putJsonObject("typewriter_config") {
            putJsonObject("text_style") {
                put("font_family", "serif")
                put("font_size", 32.0)
                put("font_weight", 500)
                put("font_style", "regular")
                put("color", RnoteColor.Black.toJson())
                put("alignment", "start")
            }
            put("text_width", 600.0)
        }
        putJsonObject("eraser_config") {
            put("width", 12.0)
            put("style", "trash_colliding_strokes")
        }
        putJsonObject("selector_config") {
            put("style", "rectangle")
            put("resize_lock_aspectratio", false)
        }
        putJsonObject("tools_config") {
            put("style", "verticalspace")
            putJsonObject("verticalspace_tool_config") {
                put("limit_movement_horizontal_borders", false)
                put("limit_movement_vertical_borders", false)
            }
        }
        // The defaults of the nine button shortcuts (crates/rnote-engine/src/pens/shortcuts.rs)
        putJsonObject("shortcuts") {
            put("stylus_primary_button", shortcut("eraser", "temporary"))
            put("stylus_secondary_button", shortcut("selector", "temporary"))
            put("mouse_secondary_button", shortcut("shaper", "temporary"))
            put("touch_two_finger_long_press", shortcut("eraser", "toggle"))
            put("keyboard_ctrl_space", shortcut("tools", "toggle"))
            put("drawing_pad_button_0", shortcut("brush", "permanent"))
            put("drawing_pad_button_1", shortcut("shaper", "permanent"))
            put("drawing_pad_button_2", shortcut("typewriter", "permanent"))
            put("drawing_pad_button_3", shortcut("eraser", "permanent"))
        }
        put("pen_mode_pen_style", "brush")
        put("pen_mode_eraser_style", "eraser")
    }
    put("pen_sounds", false)
    put("optimize_epd", false)
    put("snap_positions", false)
}
