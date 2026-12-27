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
        assertEquals(200.0, DocumentConfigEditor(state.document!!).dpi, 0.0)
        assertEquals(794.0, DocumentConfigEditor(state.document!!).width, 1.0)
        assertEquals(1123.0, DocumentConfigEditor(state.document!!).height, 1.0)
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
