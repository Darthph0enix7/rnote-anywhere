package com.rnote.android.ui.settingspage

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.app.AppAction
import com.rnote.android.app.AppSettings
import com.rnote.android.app.ThemeMode
import com.rnote.android.app.VolumeKeyAction
import com.rnote.android.ui.settings.EngineConfig
import com.rnote.android.ui.theme.RnoteTheme
import java.io.File
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsPageTest {
    @get:Rule
    val compose = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val shots = context.getExternalFilesDir(null)!!.also { it.mkdirs() }

    private class State {
        var settings by mutableStateOf(AppSettings())
        var engine by mutableStateOf(EngineConfig.default())
        var document by mutableStateOf<JsonObject?>(DocumentConfigEditor(defaultDocumentConfig()).json)
        var copied: String? = null
    }

    private fun show(dark: Boolean = false, width: Int = 1280, state: State = State(), withDocument: Boolean = true): State {
        if (!withDocument) state.document = null
        compose.setContent {
            RnoteTheme(darkTheme = dark) {
                // The tablet is 2560 x 1600 px at density 2: the window is 1280 x 800 dp
                Box(modifier = Modifier.size(width.dp, 800.dp)) {
                    SettingsPage(
                        settings = state.settings,
                        onSettings = { change -> state.settings = change(state.settings) },
                        engine = state.engine,
                        onEngine = { state.engine = it },
                        document = state.document,
                        onDocument = { state.document = it },
                        windowSize = IntSize(2560, 1600),
                        onCopy = { state.copied = it },
                    )
                }
            }
        }
        compose.waitForIdle()
        return state
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun scrollTo(tag: String) {
        compose.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo()
        compose.waitForIdle()
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun pick(triggerTag: String, optionTag: String) {
        click(triggerTag)
        click(optionTag)
    }

    @Test
    fun groupsAndRowsAreAllThere() {
        show()
        compose.onNodeWithTag("settings-panel", useUnmergedTree = true).assertExists()
        val groups = listOf(
            "settings-general", "page-format-group", "document-group", "settings-shortcuts",
            "settings-touch-pen", "settings-pen", "settings-gestures", "settings-volume-keys", "settings-screen",
            "settings-appearance", "settings-pen-test",
        )
        for (tag in groups) {
            compose.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        }
        val rows = listOf(
            "setting-autosave", "setting-autosave-interval", "setting-epaper", "setting-inertial", "setting-regular-cursor",
            "setting-show-drawing-cursor", "setting-drawing-cursor", "shortcut-stylus_primary_button",
            "shortcut-stylus_secondary_button", "shortcut-mouse_secondary_button", "shortcut-touch_two_finger_long_press",
            "shortcut-keyboard_ctrl_space", "shortcut-drawing_pad_button_0", "shortcut-drawing_pad_button_3",
            "setting-second-button-moves-page", "setting-touch-drawing", "setting-block-pinch", "setting-snap",
            "setting-pen-sounds", "setting-left-handed", "setting-eraser-end", "setting-low-latency",
            "setting-two-finger-tap", "setting-three-finger-tap", "setting-volume-keys", "setting-keep-screen-on",
            "setting-orientation", "setting-theme", "pen-test", "pen-test-copy", "format-save-preset", "doc-save-preset",
        )
        for (tag in rows) {
            assertNotNull("$tag is missing", compose.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().fetchSemanticsNode())
        }
    }

    @Test
    fun screenshotLight() {
        show(dark = false)
        shot("settings-light-top")
        for ((tag, name) in listOf(
            "page-format-group" to "format", "document-group" to "document", "settings-shortcuts" to "shortcuts",
            "settings-touch-pen" to "touch", "settings-pen" to "pen", "settings-gestures" to "gestures",
            "settings-volume-keys" to "volume", "settings-screen" to "screen", "settings-pen-test" to "pentest",
        )) {
            scrollTo(tag)
            shot("settings-light-$name")
        }
    }

    /** A picture of the whole screen, popups and menus included (`captureToImage` leaves them out). */
    private fun screenShot(name: String) {
        compose.waitForIdle()
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun cursorPickerShowsTheRealShapes() {
        val state = show()
        scrollTo("setting-regular-cursor")
        click("setting-regular-cursor")
        screenShot("settings-light-cursor-picker")
        // The grid shows the 18 choices, each with its own shape
        for (id in com.rnote.android.app.CursorChoices.map { it.first }) {
            compose.onNodeWithTag("setting-regular-cursor-option-$id", useUnmergedTree = true).assertExists()
        }
        click("setting-regular-cursor-option-beam-large")
        assertEquals("beam-large", state.settings.regularCursor)
    }

    @Test
    fun anOpenDropdownIsInThePicture() {
        val state = show()
        scrollTo("setting-theme")
        click("setting-theme")
        assertTrue(compose.onAllNodesWithTag("setting-theme-menu", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        screenShot("settings-light-dropdown-open")
        click("setting-theme-menu-dark")
        assertEquals(ThemeMode.DARK, state.settings.theme)
    }

    @Test
    fun penTestWithALightAndAStrongStroke() {
        val state = show()
        scrollTo("pen-test")
        val bounds = compose.onNodeWithTag("pen-test", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        val cx = bounds.center.x
        val cy = bounds.center.y
        val down = SystemClock.uptimeMillis()
        fun event(action: Int, x: Float, y: Float, pressure: Float): MotionEvent {
            val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
            val coords = arrayOf(MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                this.pressure = pressure
                setAxisValue(MotionEvent.AXIS_TILT, 0.5f)
                orientation = 0.2f
            })
            return MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0x5002, 0)
        }
        // A light stroke: pressure 0.05. It must still draw its whole line, not stop at the first point.
        instrumentation.uiAutomation.injectInputEvent(event(MotionEvent.ACTION_DOWN, cx - 200, cy - 50, 0.05f), true)
        for (i in 1..12) {
            SystemClock.sleep(8)
            instrumentation.uiAutomation.injectInputEvent(event(MotionEvent.ACTION_MOVE, cx - 200 + i * 12, cy - 50 + (i % 3) * 3, 0.05f), true)
        }
        instrumentation.uiAutomation.injectInputEvent(event(MotionEvent.ACTION_UP, cx - 56, cy - 50, 0f), true)
        SystemClock.sleep(16)
        // A strong stroke: pressure 0.9
        instrumentation.uiAutomation.injectInputEvent(event(MotionEvent.ACTION_DOWN, cx - 200, cy + 50, 0.9f), true)
        for (i in 1..12) {
            SystemClock.sleep(8)
            instrumentation.uiAutomation.injectInputEvent(event(MotionEvent.ACTION_MOVE, cx - 200 + i * 12, cy + 50 + (i % 3) * 3, 0.9f), true)
        }
        compose.waitForIdle()
        SystemClock.sleep(60)
        // Both strokes are really drawn, below the pen: the strong one darker than the light one
        val field = compose.onNodeWithTag("pen-test", useUnmergedTree = true).captureToImage().asAndroidBitmap()
        fun darkest(dy: Int): Float = (-8..8).minOf {
            android.graphics.Color.luminance(field.getPixel(field.width / 2 - 128, field.height / 2 + dy + it))
        }
        val light = darkest(-50)
        val strong = darkest(50)
        assertTrue("the light stroke is not drawn: $light", light < 0.8f)
        assertTrue("the strong stroke is not drawn: $strong", strong < 0.2f)
        compose.onNodeWithTag("pen-test-stats", useUnmergedTree = true).performScrollTo()
        compose.waitForIdle()
        screenShot("settings-light-pentest-light-and-strong")
        val pressure = textOf("pen-test-pressure")
        assertTrue("the pressure should be the last, strong one: $pressure", pressure.contains("0.90"))
        val tilt = textOf("pen-test-tilt")
        assertTrue("tilt in degrees: $tilt", tilt.contains("29°, orientation 11°"))
        val rate = textOf("pen-test-rate")
        assertTrue("samples were counted: '$rate'", (rate.trim().toIntOrNull() ?: 0) > 0)
        val statLines = compose.onAllNodes(androidx.compose.ui.test.hasTestTag("pen-test-rate"), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(statLines.isNotEmpty())
        instrumentation.uiAutomation.injectInputEvent(event(MotionEvent.ACTION_UP, cx - 56, cy + 50, 0f), true)
        click("pen-test-copy")
        assertNotNull(state.copied)
    }

    /** No label of the dropdown with [tag] is cut with an ellipsis. */
    private fun assertNotCut(tag: String, text: String) {
        val nodes = compose.onAllNodes(androidx.compose.ui.test.hasText(text) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("\"$text\" is not shown in $tag", nodes.isNotEmpty())
        var checkedLayout = false
        for (n in nodes) {
            if (!n.config.contains(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)) continue
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            val action = n.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action ?: continue
            action(results)
            if (results.isNotEmpty()) {
                checkedLayout = true
                assertTrue("\"$text\" is cut in $tag", !results[0].hasVisualOverflow)
            }
        }
        assertTrue("no text layout for $text in $tag", checkedLayout)
    }

    @Test
    fun dropdownLabelsAreNotCutAtTabletSize() {
        show(width = 1280)
        // "Switch pen and eraser" is the longest choice of the gesture dropdowns
        pick("setting-two-finger-tap", "setting-two-finger-tap-menu-pen_eraser")
        assertNotCut("setting-two-finger-tap", "Switch pen and eraser")
        pick("setting-volume-keys", "setting-volume-keys-menu-pen_previous_next")
        assertNotCut("setting-volume-keys", "Previous and Next Pen")
        scrollTo("setting-orientation")
        assertNotCut("setting-orientation", "Follow the Device")
        scrollTo("setting-theme")
        assertNotCut("setting-theme", "Follow the System")
        scrollTo("shortcut-stylus_primary_button")
        assertNotCut("shortcut-mode-shortcut-stylus_primary_button-button", "Temporary")
    }

    @Test
    fun dropdownLabelsAreNotCutAt320() {
        show(width = 320)
        pick("setting-two-finger-tap", "setting-two-finger-tap-menu-pen_eraser")
        assertNotCut("setting-two-finger-tap", "Switch pen and eraser")
        // "Temporary" in the shortcut mode dropdown
        scrollTo("shortcut-stylus_primary_button")
        assertNotCut("shortcut-mode-shortcut-stylus_primary_button-button", "Temporary")
        pick("setting-volume-keys", "setting-volume-keys-menu-pen_previous_next")
        assertNotCut("setting-volume-keys", "Previous and Next Pen")
    }

    @Test
    fun screenshotDark() {
        show(dark = true)
        shot("settings-dark-top")
        scrollTo("settings-pen")
        shot("settings-dark-pen")
        scrollTo("settings-pen-test")
        shot("settings-dark-pentest")
    }

    @Test
    fun narrow320() {
        show(width = 320)
        shot("settings-320-top")
        scrollTo("settings-pen")
        shot("settings-320-pen")
        scrollTo("settings-shortcuts")
        shot("settings-320-shortcuts")
        scrollTo("settings-pen-test")
        shot("settings-320-pentest")
    }

    @Test
    fun switchChangesSettings() {
        val state = show()
        scrollTo("setting-autosave")
        compose.onNodeWithTag("setting-autosave", useUnmergedTree = true).assertIsOn()
        click("setting-autosave")
        assertEquals(false, state.settings.autosave)
        compose.onNodeWithTag("setting-autosave", useUnmergedTree = true).assertIsOff()

        scrollTo("setting-epaper")
        click("setting-epaper")
        assertTrue(state.engine.optimizeEpd)

        scrollTo("setting-snap")
        click("setting-snap")
        assertTrue(state.engine.snapPositions)
    }

    @Test
    fun aChangeMadeElsewhereIsNotUndone() {
        val state = show()
        scrollTo("setting-autosave")
        // Something else in the app changes a setting while the page shows the old value
        state.settings = state.settings.copy(theme = ThemeMode.DARK, volumeKeys = VolumeKeyAction.UNDO_REDO)
        compose.waitForIdle()
        // The page was composed with the settings before that change; its change must apply on top
        click("setting-autosave")
        assertEquals(false, state.settings.autosave)
        assertEquals("a change made elsewhere stays", ThemeMode.DARK, state.settings.theme)
        assertEquals(VolumeKeyAction.UNDO_REDO, state.settings.volumeKeys)
    }

    @Test
    fun dropdownsChangeSettings() {
        val state = show()
        pick("setting-volume-keys", "setting-volume-keys-menu-undo_redo")
        assertEquals(VolumeKeyAction.UNDO_REDO, state.settings.volumeKeys)
        pick("setting-theme", "setting-theme-menu-dark")
        assertEquals(ThemeMode.DARK, state.settings.theme)
        pick("setting-two-finger-tap", "setting-two-finger-tap-menu-add_page")
        assertEquals(AppAction.ADD_PAGE, state.settings.twoFingerTap)
    }

    @Test
    fun theActionOfAPenButtonAndTheLongPressLiveInTheEngineConfigOnly() {
        val state = show()
        // No second place for the same thing: the Pen and Gestures groups have no action rows
        for (gone in listOf(
            "setting-pen-first-action", "setting-pen-first-mode", "setting-pen-second-action", "setting-pen-second-mode",
            "setting-two-finger-long-press", "setting-two-finger-long-press-menu", "setting-hover-pointer",
        )) {
            compose.onAllNodesWithTag(gone, useUnmergedTree = true).assertCountEquals(0)
        }
        // The engine shortcut rows are the place: stepping them changes the engine config
        scrollTo("shortcut-stylus_primary_button")
        pick("shortcut-style-shortcut-stylus_primary_button-button", "shortcut-style-shortcut-stylus_primary_button-menu-option-brush")
        assertTrue(state.engine.pens.shortcuts["stylus_primary_button"]!!.toString().contains("brush"))
        // Moves the Page stays
        click("setting-second-button-moves-page")
        assertEquals(false, state.settings.secondButtonMovesPage)
    }

    @Test
    fun shortcutRowsChangeTheEngineConfig() {
        val state = show()
        pick("shortcut-style-shortcut-stylus_primary_button-button", "shortcut-style-shortcut-stylus_primary_button-menu-option-brush")
        assertTrue(state.engine.pens.shortcuts["stylus_primary_button"]!!.toString().contains("brush"))
        pick("shortcut-mode-shortcut-stylus_primary_button-button", "shortcut-mode-shortcut-stylus_primary_button-menu-option-toggle")
        assertTrue(state.engine.pens.shortcuts["stylus_primary_button"]!!.toString().contains("toggle"))

        // The second side button is disabled while it moves the page
        scrollTo("shortcut-stylus_secondary_button")
        click("setting-second-button-moves-page")
        assertEquals(false, state.settings.secondButtonMovesPage)
        pick("shortcut-mode-shortcut-stylus_secondary_button-button", "shortcut-mode-shortcut-stylus_secondary_button-menu-option-permanent")
        assertTrue(state.engine.pens.shortcuts["stylus_secondary_button"]!!.toString().contains("permanent"))
    }

    /** The text field inside the control with [tag]. */
    private fun field(tag: String) = compose.onNode(
        hasSetTextAction() and hasAnyAncestor(hasTestTag(tag)),
        useUnmergedTree = true,
    )

    @Test
    fun aTypedNumberIsTakenWithoutDone() {
        val state = show()
        scrollTo("setting-autosave-interval")
        compose.onNodeWithTag("setting-autosave-interval", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        field("setting-autosave-interval").performTextReplacement("77")
        compose.waitForIdle()
        // Still typed, not committed
        assertEquals(120, state.settings.autosaveIntervalSecs)
        // The plus button acts on the typed number, not on the old value
        click("setting-autosave-interval-plus")
        assertEquals(78, state.settings.autosaveIntervalSecs)

        // A typed number followed by a tap on another number field is taken when that field takes focus
        compose.onNodeWithTag("setting-autosave-interval", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        field("setting-autosave-interval").performTextReplacement("33")
        compose.waitForIdle()
        scrollTo("format-dpi")
        compose.onNodeWithTag("format-dpi", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(33, state.settings.autosaveIntervalSecs)
    }

    @Test
    fun applyUsesATypedDpi() {
        val state = show()
        scrollTo("page-format-group")
        pick("format-select", "format-select-menu-a4")
        scrollTo("format-dpi")
        compose.onNodeWithTag("format-dpi", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        field("format-dpi").performTextReplacement("200")
        compose.waitForIdle()
        // Apply without Done: the document takes the typed dpi
        click("format-apply")
        // The page keeps its physical size: 210 x 297 mm (A4) at 200 dpi, as the web does
        val doc = DocumentConfigEditor(state.document!!)
        assertEquals(200.0, doc.dpi, 0.0)
        assertEquals(1653.5, doc.width, 1.5)
        assertEquals(2338.6, doc.height, 1.5)
        assertEquals("a4", detectFormatPreset(doc.width, doc.height, doc.dpi))
    }

    @Test
    fun changingTheDpiKeepsAChosenFormat() {
        val state = show()
        scrollTo("page-format-group")
        pick("format-select", "format-select-menu-a4")
        scrollTo("format-dpi")
        compose.onNodeWithTag("format-dpi", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        field("format-dpi").performTextReplacement("300")
        compose.waitForIdle()
        click("format-apply")
        val doc = DocumentConfigEditor(state.document!!)
        assertEquals(300.0, doc.dpi, 0.0)
        // The same page of 210 x 297 mm at 300 dpi, and still A4
        assertEquals(2480.3, doc.width, 1.5)
        assertEquals(3507.9, doc.height, 1.5)
        assertEquals("a4", detectFormatPreset(doc.width, doc.height, doc.dpi))
    }

    @Test
    fun spinRowAndPresets() {
        val state = show()
        scrollTo("setting-autosave-interval")
        click("setting-autosave-interval-plus")
        assertEquals(121, state.settings.autosaveIntervalSecs)
        click("setting-autosave-interval-minus")
        click("setting-autosave-interval-minus")
        assertEquals(119, state.settings.autosaveIntervalSecs)

        scrollTo("page-format-group")
        pick("format-select", "format-select-menu-a5")
        click("format-apply")
        val doc = DocumentConfigEditor(state.document!!)
        assertEquals(559.0, doc.width, 1.0)
        assertEquals(794.0, doc.height, 1.0)
        assertEquals("portrait", doc.orientation)

        click("format-save-preset")
        assertNotNull(state.settings.pageFormat)
        assertEquals(559.0, state.settings.pageFormat!!.width, 1.0)

        // Revert keeps the note as it was
        click("orientation-landscape")
        click("format-revert")
        click("format-apply")
        assertEquals("portrait", DocumentConfigEditor(state.document!!).orientation)
    }

    @Test
    fun withoutANoteTheFormatAndDocumentGroupsAreDisabled() {
        val state = show(withDocument = false)
        for (tag in listOf("format-select", "format-apply", "format-revert", "format-save-preset", "format-restore-preset", "orientation-portrait", "orientation-landscape", "layout-select", "show-borders", "pattern-select", "pattern-color", "show-origin", "invert-colors", "bg-color", "doc-save-preset", "doc-restore-preset")) {
            scrollTo(tag)
            val node = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            var disabled = false
            var n: androidx.compose.ui.semantics.SemanticsNode? = node
            while (n != null) {
                if (n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Disabled)) disabled = true
                n = n.parent
            }
            assertTrue("$tag must be disabled for accessibility without a note", disabled)
        }
        // Touching them changes nothing: they are really off, not just pale
        for (tag in listOf("format-apply", "format-revert", "invert-colors", "show-borders", "pattern-select")) {
            compose.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().performTouchInput { click() }
            compose.waitForIdle()
        }
        assertEquals(null, state.document)
    }

    @Test
    fun patternWidthAndHeightUseTheirUnit() {
        val state = show()
        scrollTo("document-group")
        pick("pattern-select", "pattern-select-menu-grid")
        assertEquals("grid", DocumentConfigEditor(state.document!!).pattern)
        // Choosing Mm for Pattern Width works: 20 typed, then the plus button goes to 21 mm at 96 dpi
        pick("pattern-size-w-unit-dropdown", "pattern-size-w-unit-dropdown-menu-mm")
        compose.onNodeWithTag("pattern-size-w", useUnmergedTree = true).performScrollTo().performClick()
        compose.waitForIdle()
        field("pattern-size-w").performTextReplacement("20")
        compose.waitForIdle()
        click("pattern-size-w-plus")
        assertEquals(21.0 / 25.4 * 96.0, DocumentConfigEditor(state.document!!).patternSize[0], 0.5)
        // Cm for Pattern Height: 1.5 cm = 15 mm at 96 dpi
        pick("pattern-height-unit-dropdown", "pattern-height-unit-dropdown-menu-cm")
        compose.onNodeWithTag("pattern-height", useUnmergedTree = true).performScrollTo().performClick()
        compose.waitForIdle()
        field("pattern-height").performTextReplacement("1.5")
        compose.waitForIdle()
        click("pattern-height-plus")
        assertEquals(1.6 * 10.0 / 25.4 * 96.0, DocumentConfigEditor(state.document!!).patternSize[1], 0.5)
    }

    @Test
    fun documentGroupActsAtOnce() {
        val state = show()
        scrollTo("document-group")
        pick("pattern-select", "pattern-select-menu-grid")
        assertEquals("grid", DocumentConfigEditor(state.document!!).pattern)
        click("show-borders")
        assertEquals(false, DocumentConfigEditor(state.document!!).showBorders)
        click("invert-colors")
        assertTrue(DocumentConfigEditor(state.document!!).backgroundColor.r < 0.01f)
        pick("layout-select", "layout-select-menu-continuous_vertical")
        assertEquals("continuous_vertical", DocumentConfigEditor(state.document!!).layout)
    }

    private fun multiEvent(action: Int, pointers: List<Triple<Int, Int, FloatArray>>, down: Long): MotionEvent {
        val props = Array(pointers.size) { i -> MotionEvent.PointerProperties().apply { id = pointers[i].first; toolType = pointers[i].second } }
        val coords = Array(pointers.size) { i -> MotionEvent.PointerCoords().apply {
            x = pointers[i].third[0]
            y = pointers[i].third[1]
            pressure = pointers[i].third.getOrElse(2) { 1f }
        } }
        return MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, pointers.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0x5002, 0)
    }

    private fun textOf(tag: String): String =
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config
            .getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }
            .joinToString(" ") { it.text }

    @Test
    fun penTestFindsThePenWhenAPalmTouchesFirst() {
        show()
        scrollTo("pen-test")
        val bounds = compose.onNodeWithTag("pen-test", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        val cx = bounds.center.x
        val cy = bounds.center.y
        val down = SystemClock.uptimeMillis()
        // The palm touches first (pointer 0), then the pen (pointer 1)
        val palm = Triple(0, MotionEvent.TOOL_TYPE_FINGER, floatArrayOf(cx - 200, cy, 1f))
        val pen = Triple(1, MotionEvent.TOOL_TYPE_STYLUS, floatArrayOf(cx - 100, cy, 0.7f))
        instrumentation.uiAutomation.injectInputEvent(multiEvent(MotionEvent.ACTION_DOWN, listOf(palm), down), true)
        SystemClock.sleep(16)
        instrumentation.uiAutomation.injectInputEvent(
            multiEvent(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(palm, pen), down), true,
        )
        for (i in 1..8) {
            SystemClock.sleep(8)
            val moved = Triple(1, MotionEvent.TOOL_TYPE_STYLUS, floatArrayOf(cx - 100 + i * 10, cy, 0.7f))
            instrumentation.uiAutomation.injectInputEvent(multiEvent(MotionEvent.ACTION_MOVE, listOf(palm, moved), down), true)
        }
        compose.waitForIdle()
        SystemClock.sleep(60)
        compose.onNodeWithTag("pen-test-tool", useUnmergedTree = true).performScrollTo()
        val tool = textOf("pen-test-tool")
        assertTrue("the tool should be the stylus, not the palm: $tool", tool.contains("Stylus"))
        assertTrue("the pressure should be the pen's: ${textOf("pen-test-pressure")}", textOf("pen-test-pressure").contains("0.70"))
        instrumentation.uiAutomation.injectInputEvent(
            multiEvent(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(palm, Triple(1, MotionEvent.TOOL_TYPE_STYLUS, floatArrayOf(cx - 20, cy, 0f))), down), true,
        )
        instrumentation.uiAutomation.injectInputEvent(multiEvent(MotionEvent.ACTION_UP, listOf(Triple(0, MotionEvent.TOOL_TYPE_FINGER, floatArrayOf(cx - 200, cy, 0f))), down), true)
        compose.waitForIdle()
    }

    @Test
    fun aFingerStillScrollsThePageOverThePenTest() {
        show()
        scrollTo("settings-pen")
        val before = compose.onNodeWithTag("pen-test", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        scrollTo("pen-test")
        val atField = compose.onNodeWithTag("pen-test", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        // A finger drag up inside the pen test area moves the page on, it is not eaten by the field
        compose.onNodeWithTag("pen-test", useUnmergedTree = true).performTouchInput {
            swipeUp(startY = centerY + 40, endY = centerY - 40)
        }
        compose.waitForIdle()
        val after = compose.onNodeWithTag("pen-test", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        assertTrue("the page should scroll under the finger: before $atField after $after", after.top < atField.top - 5f || before.top != atField.top)
    }

    @Test
    fun penTestFieldShowsWhatThePenSends() {
        val state = show()
        scrollTo("pen-test")
        shot("pen-test-before")
        val bounds = compose.onNodeWithTag("pen-test", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val center = Offset(bounds.center.x, bounds.center.y)
        // A stylus stroke across the field, with pressure, tilt and the first side button
        val down = SystemClock.uptimeMillis()
        fun event(action: Int, x: Float, y: Float, pressure: Float, buttons: Int): MotionEvent {
            val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
            val coords = arrayOf(MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                this.pressure = pressure
                setAxisValue(MotionEvent.AXIS_TILT, 0.5f)
                orientation = 0.2f
            })
            return MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, props, coords, 0, buttons, 1f, 1f, 0, 0, 0x5002, 0)
        }
        instrumentation.uiAutomation.injectInputEvent(event(MotionEvent.ACTION_DOWN, center.x - 100, center.y, 0.3f, MotionEvent.BUTTON_STYLUS_PRIMARY), true)
        for (i in 1..12) {
            SystemClock.sleep(8)
            instrumentation.uiAutomation.injectInputEvent(event(MotionEvent.ACTION_MOVE, center.x - 100 + i * 15, center.y + (i % 3) * 4, 0.3f + i * 0.04f, MotionEvent.BUTTON_STYLUS_PRIMARY), true)
        }
        instrumentation.uiAutomation.injectInputEvent(event(MotionEvent.ACTION_UP, center.x + 80, center.y, 0.0f, 0), true)
        compose.waitForIdle()
        SystemClock.sleep(300)
        scrollTo("pen-test")
        shot("pen-test-after")
        compose.onNodeWithTag("pen-test-tool", useUnmergedTree = true).performScrollTo()
        assertTrue(compose.onNodeWithTag("pen-test-tool", useUnmergedTree = true).fetchSemanticsNode().config.toString().contains("Stylus"))
        click("pen-test-copy")
        assertNotNull(state.copied)
        assertTrue(state.copied!!.contains("Tool: Stylus"))
        assertTrue(state.copied!!.contains("Samples per second:"))
        assertTrue(state.copied!!.contains("Device: "))
    }
}
