package com.rnote.android.ui.settings

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The settings are JSON with the names of desktop Rnote; every field this code does not know stays. */
class EngineConfigTest {
    private val withUnknown = """
        {
          "unknown_top": {"a": 1, "b": [1, 2, 3]},
          "pen_sounds": true,
          "snap_positions": true,
          "pens_config": {
            "unknown_pens": "keep me",
            "brush_config": {
              "unknown_brush": 4.5,
              "style": "textured",
              "builder_type": "modeled",
              "texture": "dots",
              "marker_options": {"unknown_marker": "m", "stroke_width": 12.0, "stroke_color": {"r": 0, "g": 0, "b": 0, "a": 1}},
              "solid_options": {"stroke_width": 2.0, "stroke_color": {"r": 0, "g": 0, "b": 0, "a": 1}, "pressure_curve": "const"},
              "textured_options": {"unknown_tex": [1, 2], "stroke_width": 6.0, "stroke_color": {"r": 0, "g": 0, "b": 0, "a": 1}, "pressure_curve": "const", "density": 5.0, "distribution": "Normal"}
            },
            "shaper_config": {
              "unknown_shaper": {"deep": true},
              "builder_type": "line",
              "style": "smooth",
              "smooth_options": {"unknown_smooth": 7, "stroke_width": 2.0, "stroke_color": {"r": 0, "g": 0, "b": 0, "a": 1}, "fill_color": null, "pressure_curve": "const", "line_cap": "straight", "line_style": "smooth"},
              "rough_options": {"unknown_rough": 8, "stroke_width": 2.4, "stroke_color": {"r": 0, "g": 0, "b": 0, "a": 1}, "fill_color": null, "fill_style": "hachure", "hachure_angle": -41.0},
              "highlight_mode": false,
              "highlight_opacity": 0.45,
              "constraints": {"enabled": false, "ratios": ["one_to_one", "horizontal", "vertical"], "unknown_constraint": "c"}
            },
            "typewriter_config": {
              "unknown_typewriter": "t",
              "text_style": {"unknown_style": "s", "font_family": "serif", "font_size": 32.0, "font_weight": 500, "font_style": "regular", "color": {"r": 0, "g": 0, "b": 0, "a": 1}, "alignment": "start"},
              "text_width": 600.0
            },
            "eraser_config": {"unknown_eraser": "e", "width": 12.0, "style": "trash_colliding_strokes"},
            "selector_config": {"unknown_selector": "sel", "style": "rectangle", "resize_lock_aspectratio": false},
            "tools_config": {
              "unknown_tools": "tools",
              "style": "verticalspace",
              "verticalspace_tool_config": {"unknown_vs": "v", "limit_movement_horizontal_borders": false, "limit_movement_vertical_borders": false}
            },
            "shortcuts": {"stylus_primary_button": {"change_pen_style": {"style": "eraser", "mode": "temporary"}}, "unknown_shortcut": {"x": 1}}
          }
        }
    """.trimIndent()

    private fun encode(config: EngineConfig): JsonObject = Json.parseToJsonElement(config.encode()).jsonObject

    private fun JsonObject.str(key: String): String = this[key]!!.jsonPrimitive.content

    private fun JsonObject.obj(key: String): JsonObject = this[key]!!.jsonObject

    @Test
    fun unknownFieldsSurviveEverySetter() {
        val config = EngineConfig.parse(withUnknown)
        assertTrue(config.penSounds)
        assertTrue(config.snapPositions)

        // Change something at every level the settings have.
        val changed = config
            .withPenSounds(false)
            .withSnapPositions(false)
            .withOptimizeEpd(true)
            .withPens { p ->
                p.withBrush { b -> b.withStyle("marker").withTexture("bristles").withOptions { o -> o.withStrokeWidth(9.0) } }
                    .withShaper { s -> s.withStyle("rough").withHighlightMode(true).withSmoothOptions { o -> o.withStrokeWidth(3.0) }.withRoughOptions { r -> r.withFillStyle("dots") }.withConstraints { c -> c.withEnabled(true) } }
                    .withTypewriter { t -> t.withTextStyle { s -> s.withFontSize(40.0).withFontWeight(700) }.withTextWidth(500.0) }
                    .withEraser { e -> e.withWidth(20.0) }
                    .withSelector { s -> s.withStyle("polygon").withResizeLockAspectRatio(true) }
                    .withTools { t -> t.withStyle("laser").withLimitMovementVerticalBorders(true) }
            }

        val json = encode(changed)
        assertTrue(json.containsKey("unknown_top"))
        assertEquals("1, [1,2,3]", "1, " + json.obj("unknown_top")["b"].toString())
        assertEquals("keep me", json.obj("pens_config").str("unknown_pens"))
        val pens = json.obj("pens_config")
        assertEquals(4.5, pens.obj("brush_config")["unknown_brush"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertEquals("m", pens.obj("brush_config").obj("marker_options").str("unknown_marker"))
        assertEquals("[1,2]", pens.obj("brush_config").obj("textured_options")["unknown_tex"].toString())
        assertFalse(pens.obj("shaper_config").obj("unknown_shaper").isEmpty())
        assertEquals("7", pens.obj("shaper_config").obj("smooth_options").str("unknown_smooth"))
        assertEquals("8", pens.obj("shaper_config").obj("rough_options").str("unknown_rough"))
        assertEquals("c", pens.obj("shaper_config").obj("constraints").str("unknown_constraint"))
        assertEquals("t", pens.obj("typewriter_config").str("unknown_typewriter"))
        assertEquals("s", pens.obj("typewriter_config").obj("text_style").str("unknown_style"))
        assertEquals("e", pens.obj("eraser_config").str("unknown_eraser"))
        assertEquals("sel", pens.obj("selector_config").str("unknown_selector"))
        assertEquals("tools", pens.obj("tools_config").str("unknown_tools"))
        assertEquals("v", pens.obj("tools_config").obj("verticalspace_tool_config").str("unknown_vs"))
        assertTrue(pens.obj("shortcuts").containsKey("unknown_shortcut"))

        // And the changes themselves were written.
        assertEquals("marker", pens.obj("brush_config").str("style"))
        assertEquals("bristles", pens.obj("brush_config").str("texture"))
        assertEquals(9.0, pens.obj("brush_config").obj("marker_options").str("stroke_width").toDouble(), 0.0)
        assertEquals("rough", pens.obj("shaper_config").str("style"))
        assertEquals(40.0, pens.obj("typewriter_config").obj("text_style").str("font_size").toDouble(), 0.0)
        assertEquals(20.0, pens.obj("eraser_config").str("width").toDouble(), 0.0)
        assertEquals("polygon", pens.obj("selector_config").str("style"))
        assertEquals("laser", pens.obj("tools_config").str("style"))
        assertFalse(json["pen_sounds"]!!.jsonPrimitive.content.toBoolean())
    }

    @Test
    fun defaultsRoundTrip() {
        val first = EngineConfig.default()
        val again = EngineConfig.parse(first.encode())
        assertEquals(first.encode(), again.encode())
        // The defaults are the ones of the web app.
        assertEquals("solid", again.pens.brush.style)
        assertEquals("modeled", again.pens.brush.builderType)
        assertEquals(2.0, again.pens.brush.solidOptions.strokeWidth, 0.0)
        assertEquals("smooth", again.pens.shaper.style)
        assertEquals(12.0, again.pens.eraser.width, 0.0)
        assertEquals(600.0, again.pens.typewriter.textWidth, 0.0)
        assertEquals("rectangle", again.pens.selector.style)
        assertEquals("verticalspace", again.pens.tools.style)
        assertEquals(false, again.snapPositions)
        assertEquals(setOf("one_to_one", "horizontal", "vertical"), again.pens.shaper.constraints.ratios.toSet())
    }

    @Test
    fun missingFieldsUseTheDefaults() {
        val empty = EngineConfig.parse("{}")
        assertEquals("solid", empty.pens.brush.style)
        assertEquals(12.0, empty.pens.eraser.width, 0.0)
        assertFalse(empty.penSounds)
    }
}
