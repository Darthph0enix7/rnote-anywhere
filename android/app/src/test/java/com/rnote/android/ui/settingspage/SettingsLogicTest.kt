package com.rnote.android.ui.settingspage

import com.rnote.android.app.PenTestStats
import com.rnote.android.ui.settings.RnoteColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
class SettingsLogicTest {
    @Test
    fun unitConversionFollowsTheWeb() {
        assertEquals(210.0, MeasureUnit.convert(210.0, MeasureUnit.MM, 96.0, MeasureUnit.MM, 96.0), 1e-9)
        assertEquals(793.7007874, MeasureUnit.convert(210.0, MeasureUnit.MM, 96.0, MeasureUnit.PX, 96.0), 1e-4)
        assertEquals(25.4, MeasureUnit.convert(96.0, MeasureUnit.PX, 96.0, MeasureUnit.MM, 96.0), 1e-9)
        assertEquals(2.54, MeasureUnit.convert(96.0, MeasureUnit.PX, 96.0, MeasureUnit.CM, 96.0), 1e-9)
        assertEquals(10.0, MeasureUnit.convert(1.0, MeasureUnit.CM, 96.0, MeasureUnit.MM, 96.0), 1e-9)
    }

    @Test
    fun formatPresetsAndDetection() {
        assertEquals(794.0 to 1123.0, presetPx("a4", true, 96.0))
        assertEquals(1123.0 to 794.0, presetPx("a4", false, 96.0))
        assertEquals("a4", detectFormatPreset(794.0, 1123.0, 96.0))
        assertEquals("a4", detectFormatPreset(793.0, 1124.0, 96.0))
        assertEquals("a4", detectFormatPreset(1123.0, 794.0, 96.0))
        assertEquals("custom", detectFormatPreset(1000.0, 1000.0, 96.0))
        assertTrue(isPageFormat(com.rnote.android.app.PageFormat(1.0, 2.0, 3.0)))
        assertFalse(isPageFormat(null))
        assertEquals("custom", detectFormatPreset(0.0, 1.0, 0.0))
    }

    @Test
    fun documentConfigDefaultsAndUnknownFields() {
        val editor = DocumentConfigEditor(defaultDocumentConfig())
        assertEquals(1123.0, editor.width, 0.0)
        assertEquals(1587.0, editor.height, 0.0)
        assertEquals(96.0, editor.dpi, 0.0)
        assertEquals("portrait", editor.orientation)
        assertEquals("infinite", editor.layout)
        assertEquals("dots", editor.pattern)
        assertEquals(listOf(32.0, 32.0), editor.patternSize)
        assertEquals(1.0, editor.patternWidth, 0.0)
        assertEquals("de".let { 0xDE / 255f }, editor.borderColor.r, 0f)
        assertTrue(editor.showBorders && editor.showOriginIndicator)

        val withUnknown = kotlinx.serialization.json.buildJsonObject {
            put("format", kotlinx.serialization.json.buildJsonObject { put("width", kotlinx.serialization.json.JsonPrimitive(5.0)) })
            put("unknown_field", kotlinx.serialization.json.JsonPrimitive("keep"))
        }
        val changed = DocumentConfigEditor(withUnknown).withWidth(10.0).withShowBorders(false).withPattern("grid").withPatternSize(1, 64.0)
        assertEquals("keep", (changed.json["unknown_field"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertEquals("grid", changed.pattern)
        assertEquals(listOf(32.0, 64.0), changed.patternSize)
        assertFalse(changed.showBorders)
        assertEquals("portrait", changed.orientation)
    }

    @Test
    fun invertAndLook() {
        val editor = DocumentConfigEditor(defaultDocumentConfig()).withBackgroundColor(RnoteColor(0.2f, 0.3f, 0.4f)).withPatternColor(RnoteColor(0.8f, 0.9f, 1f))
        val inv = editor.inverted()
        assertEquals(RnoteColor(0.8f, 0.7f, 0.6f, 1f).r, inv.backgroundColor.r, 1e-6f)
        assertEquals(RnoteColor(0.2f, 0.1f, 0f, 1f).b, inv.patternColor.b, 1e-6f)
        val look = editor.withLayout("fixed_size").look()
        val applied = DocumentConfigEditor(defaultDocumentConfig()).withLook(look)
        assertEquals("fixed_size", applied.layout)
        assertEquals(editor.backgroundColor, applied.backgroundColor)
        assertEquals(editor.patternColor, applied.patternColor)
        assertEquals(editor.patternSize, applied.patternSize)
        val format = editor.pageFormat()
        assertEquals(1123.0, format.width, 0.0)
        assertEquals(format, applied.withPageFormat(format).pageFormat())
    }

    @Test
    fun actionNamesAndLabelsAreStable() {
        assertEquals(listOf("none", "undo", "redo", "pen_eraser", "pen_brush", "pen_shaper", "pen_typewriter", "pen_eraser_pen", "pen_selector", "pen_tools", "focus_mode", "overview", "zoom_fit_width", "add_page"),
            com.rnote.android.app.AppAction.entries.map { kotlinx.serialization.json.Json.encodeToString(com.rnote.android.app.AppAction.serializer(), it).trim('"') })
        assertTrue(actionLabel(com.rnote.android.app.AppAction.NONE) == "Nothing")
        assertTrue(actionLabel(com.rnote.android.app.AppAction.FOCUS_MODE) == "Focus mode")
        assertTrue(actionLabel(com.rnote.android.app.AppAction.ZOOM_FIT_WIDTH) == "Zoom to page width")
        assertEquals(7, penActions().size)
        assertEquals(14, tapActions().size)
    }

    @Test
    fun toolsAndButtonsInWords() {
        assertEquals("Stylus", toolName(android.view.MotionEvent.TOOL_TYPE_STYLUS))
        assertEquals("Stylus eraser end", toolName(android.view.MotionEvent.TOOL_TYPE_ERASER))
        assertEquals("Finger", toolName(android.view.MotionEvent.TOOL_TYPE_FINGER))
        assertTrue(isPenTool(android.view.MotionEvent.TOOL_TYPE_STYLUS) && isPenTool(android.view.MotionEvent.TOOL_TYPE_ERASER) && isPenTool(android.view.MotionEvent.TOOL_TYPE_MOUSE))
        assertFalse(isPenTool(android.view.MotionEvent.TOOL_TYPE_FINGER))
        assertFalse(isPenTool(android.view.MotionEvent.TOOL_TYPE_UNKNOWN))
        assertEquals("None", buttonsText(0))
        assertEquals("Stylus first (0x20)", buttonsText(android.view.MotionEvent.BUTTON_STYLUS_PRIMARY))
        assertEquals("Stylus second (0x40)", buttonsText(android.view.MotionEvent.BUTTON_STYLUS_SECONDARY))
        assertEquals("Stylus first + Stylus second (0x60)", buttonsText(android.view.MotionEvent.BUTTON_STYLUS_PRIMARY or android.view.MotionEvent.BUTTON_STYLUS_SECONDARY))
        assertEquals("Left (0x1)", buttonsText(android.view.MotionEvent.BUTTON_PRIMARY))
    }
}
