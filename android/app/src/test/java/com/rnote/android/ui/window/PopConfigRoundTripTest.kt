package com.rnote.android.ui.window

import com.rnote.android.ui.settings.EngineConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fields the configuration popovers write, with unknown fields kept and a clean round trip. */
class PopConfigRoundTripTest {
    private val withUnknown = """
        {
          "unknown_top": {"a": 1},
          "pens_config": {
            "unknown_pens": "keep me",
            "brush_config": {
              "unknown_brush": 4.5,
              "style": "textured",
              "builder_type": "modeled",
              "texture": "dots",
              "marker_options": {"unknown_marker": "m", "stroke_width": 12.0, "pressure_curve": "const"},
              "solid_options": {"unknown_solid": 1, "stroke_width": 2.0, "pressure_curve": "const"},
              "textured_options": {"unknown_tex": [1, 2], "stroke_width": 6.0, "pressure_curve": "const", "density": 5.0, "distribution": "Normal"}
            },
            "shaper_config": {
              "unknown_shaper": {"deep": true},
              "builder_type": "line",
              "style": "smooth",
              "smooth_options": {"unknown_smooth": 7, "stroke_width": 2.0, "pressure_curve": "const", "line_cap": "straight", "line_style": "solid"},
              "rough_options": {"unknown_rough": 8, "stroke_width": 2.4, "fill_style": "hachure", "hachure_angle": -41.0},
              "highlight_mode": false,
              "highlight_opacity": 0.45,
              "constraints": {"enabled": false, "ratios": ["one_to_one"], "unknown_constraint": "c"}
            },
            "typewriter_config": {
              "unknown_typewriter": "t",
              "text_style": {"unknown_style": "s", "font_family": "serif", "font_size": 32.0, "font_weight": 500, "font_style": "regular", "alignment": "start"},
              "text_width": 600.0
            },
            "eraser_config": {"unknown_eraser": "e", "width": 12.0, "style": "trash_colliding_strokes"},
            "selector_config": {"unknown_selector": "sel", "style": "rectangle", "resize_lock_aspectratio": false},
            "tools_config": {
              "unknown_tools": "tools",
              "style": "verticalspace",
              "verticalspace_tool_config": {"unknown_vs": "v", "limit_movement_horizontal_borders": false, "limit_movement_vertical_borders": false}
            },
            "shortcuts": {}
          }
        }
    """.trimIndent()

    private fun encode(config: EngineConfig): JsonObject = Json.parseToJsonElement(config.encode()).jsonObject

    private fun JsonObject.obj(key: String): JsonObject = this[key]!!.jsonObject

    private fun JsonObject.str(key: String): String = this[key]!!.jsonPrimitive.content

    @Test
    fun everyPopoverSetterKeepsUnknownFields() {
        val config = EngineConfig.parse(withUnknown)
        // The same helper calls the paragraphs of the popovers send
        val changed = config.withPens { p ->
            p.withBrush { b ->
                b.withStyle("solid").withBuilderType("curved")
                    .withOptions { o -> o.withPressureCurve("sqrt") }
                    .withOptions { o -> o.withDensity(12.7).withDistribution("Exponential") }
            }.withShaper { s ->
                s.withStyle("rough").withHighlightMode(true).withHighlightOpacity(0.8)
                    .withSmoothOptions { o -> o.withLineCap("rounded").withLineStyle("dotted") }
                    .withRoughOptions { o -> o.withFillStyle("crosshatch").withHachureDegrees(-39.0) }
                    .withConstraints { k -> k.withEnabled(true).toggleRatio("golden") }
            }.withTools { t ->
                t.withLimitMovementVerticalBorders(true).withLimitMovementHorizontalBorders(true)
            }
        }
        val json = encode(changed)
        val pens = json.obj("pens_config")
        assertEquals("keep me", pens.str("unknown_pens"))
        assertEquals("4.5", pens.obj("brush_config").str("unknown_brush"))
        assertEquals("m", pens.obj("brush_config").obj("marker_options").str("unknown_marker"))
        assertEquals("1", pens.obj("brush_config").obj("solid_options").str("unknown_solid"))
        assertEquals("[1,2]", pens.obj("brush_config").obj("textured_options")["unknown_tex"].toString())
        assertEquals("7", pens.obj("shaper_config").obj("smooth_options").str("unknown_smooth"))
        assertEquals("8", pens.obj("shaper_config").obj("rough_options").str("unknown_rough"))
        assertEquals("c", pens.obj("shaper_config").obj("constraints").str("unknown_constraint"))
        assertEquals("t", pens.obj("typewriter_config").str("unknown_typewriter"))
        assertEquals("v", pens.obj("tools_config").obj("verticalspace_tool_config").str("unknown_vs"))

        // The changes were written
        assertEquals("solid", pens.obj("brush_config").str("style"))
        assertEquals("curved", pens.obj("brush_config").str("builder_type"))
        assertEquals("sqrt", pens.obj("brush_config").obj("solid_options").str("pressure_curve"))
        assertEquals("rough", pens.obj("shaper_config").str("style"))
        assertEquals("crosshatch", pens.obj("shaper_config").obj("rough_options").str("fill_style"))
        assertEquals(Math.toRadians(-39.0), pens.obj("shaper_config").obj("rough_options").str("hachure_angle").toDouble(), 0.0001)
        assertEquals(0.8, pens.obj("shaper_config").str("highlight_opacity").toDouble(), 0.001)
        assertTrue(pens.obj("shaper_config").obj("constraints")["ratios"].toString().contains("golden"))
        assertTrue(pens.obj("tools_config").obj("verticalspace_tool_config").str("limit_movement_vertical_borders").toBoolean())
        assertTrue(json.containsKey("unknown_top"))
    }

    @Test
    fun defaultsRoundTripUnchanged() {
        val first = EngineConfig.default()
        val again = EngineConfig.parse(first.encode())
        assertEquals(first.encode(), again.encode())
        // Textured the brush options and reading them back keeps every field
        val textured = first.withPens { p -> p.withBrush { b -> b.withStyle("textured").withOptions { o -> o.withDensity(12.3) } } }
        val reparsed = EngineConfig.parse(textured.encode())
        assertEquals(textured.encode(), reparsed.encode())
        assertEquals("textured", reparsed.pens.brush.style)
        assertEquals(12.3, reparsed.pens.brush.options.density, 0.0001)
        assertEquals(12.3, reparsed.pens.brush.texturedOptions.density, 0.0001)
    }
}
