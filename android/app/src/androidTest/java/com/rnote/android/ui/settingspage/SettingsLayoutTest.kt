package com.rnote.android.ui.settingspage

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.app.AppSettings
import com.rnote.android.ui.settings.EngineConfig
import com.rnote.android.ui.theme.RnoteTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Sizes of the controls at 320 dp: nothing sticks out of the page, and touch targets are at least 48 dp. */
@RunWith(AndroidJUnit4::class)
class SettingsLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private var settings by mutableStateOf(AppSettings())
    private var engine by mutableStateOf(EngineConfig.default())
    private var document by mutableStateOf<kotlinx.serialization.json.JsonObject?>(DocumentConfigEditor(defaultDocumentConfig()).json)

    private fun show(width: Int) {
        compose.setContent {
            RnoteTheme {
                Box(modifier = Modifier.size(width.dp, 800.dp)) {
                    SettingsPage(
                        settings = settings, onSettings = { change -> settings = change(settings) },
                        engine = engine, onEngine = { engine = it },
                        document = document, onDocument = { document = it },
                        windowSize = IntSize(width * 2, 1600), onCopy = {},
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private val clickableTags = listOf(
        "setting-autosave", "setting-epaper", "setting-inertial", "setting-snap", "setting-pen-sounds", "setting-left-handed",
        "setting-touch-drawing", "setting-block-pinch", "setting-respect-borders", "setting-show-drawing-cursor",
        "setting-eraser-end", "setting-low-latency", "setting-two-finger-tap", "setting-three-finger-tap",
        "setting-volume-keys", "setting-keep-screen-on", "setting-orientation", "setting-theme",
        "setting-autosave-interval-minus", "setting-autosave-interval-plus", "format-select", "format-apply", "format-revert",
        "format-save-preset", "format-restore-preset", "doc-save-preset", "doc-restore-preset", "layout-select", "pattern-select",
        "show-borders", "show-origin", "border-color", "bg-color", "pattern-color", "pattern-size-w", "pattern-height",
        "pattern-width", "invert-colors", "pen-test-copy",
    )

    /** The bounds of what receives the touch: the node with the tag, or the clickable node above it. */
    private fun touchTarget(node: androidx.compose.ui.semantics.SemanticsNode) =
        node.boundsInWindow

    private fun clickableBounds(tag: String): androidx.compose.ui.geometry.Rect {
        val node = compose.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().fetchSemanticsNode()
        var n: androidx.compose.ui.semantics.SemanticsNode? = node
        var best = node.boundsInWindow
        while (n != null) {
            if (n.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick)) best = n.boundsInWindow
            n = n.parent
        }
        return best
    }

    @Test
    fun controlsFitAt320AndAre48dp() {
        show(320)
        for (tag in clickableTags) {
            val bounds = clickableBounds(tag)
            val density = 2f
            val left = bounds.left / density
            val right = bounds.right / density
            val height = bounds.height / density
            assertTrue("$tag starts at $left dp, outside the page", left >= -0.5f)
            assertTrue("$tag ends at $right dp, past 320 dp", right <= 320.5f)
            assertTrue("$tag is only $height dp tall", height >= 47.5f)
        }
    }

    @Test
    fun controlsFitAt1280() {
        show(1280)
        for (tag in clickableTags) {
            val bounds = clickableBounds(tag)
            assertTrue("$tag ends past 1280 dp", bounds.right / 2f <= 1280.5f)
            assertTrue("$tag is only ${bounds.height / 2f} dp tall", bounds.height / 2f >= 47.5f)
        }
    }

    @Test
    fun narrowRowsWrapBelowTheText() {
        show(320)
        val control = compose.onNodeWithTag("setting-two-finger-tap", useUnmergedTree = true).performScrollTo().fetchSemanticsNode().boundsInWindow
        val texts = compose.onAllNodes(androidx.compose.ui.test.hasText("Two-Finger Tap"), useUnmergedTree = true).fetchSemanticsNodes()
            .map { it.boundsInWindow }.filter { it.top < control.bottom && it.width > 50f }.minByOrNull { it.top }
        assertTrue("text of Two-Finger Tap not found", texts != null)
        assertTrue("the control (top ${control.top}) is not below the text (bottom ${texts!!.bottom})", control.top >= texts.bottom - 1f)
    }

    @Test
    fun wideRowsPutControlsBesideTheText() {
        show(1280)
        val control = compose.onNodeWithTag("setting-two-finger-tap", useUnmergedTree = true).performScrollTo().fetchSemanticsNode().boundsInWindow
        val texts = compose.onAllNodes(androidx.compose.ui.test.hasText("Two-Finger Tap"), useUnmergedTree = true).fetchSemanticsNodes()
            .map { it.boundsInWindow }.filter { it.width > 50f }.minByOrNull { it.top }
        assertTrue(texts != null)
        assertTrue("the control is not beside the text", control.left >= texts!!.right)
    }

    private fun boundsOfText(text: String): androidx.compose.ui.geometry.Rect {
        val nodes = compose.onAllNodes(androidx.compose.ui.test.hasText(text), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("no text \"$text\"", nodes.isNotEmpty())
        return nodes.first { it.boundsInWindow.width > 20f }.boundsInWindow
    }

    /** A row with a switch has the same measures as the other rows: the same left edge and the same text gap. */
    @Test
    fun switchRowsUseTheSameMeasuresAsOtherRows() {
        show(1280)
        compose.onNodeWithTag("setting-autosave", useUnmergedTree = true).performScrollTo()
        val switchTitle = boundsOfText("Autosave")
        val switchSubtitle = boundsOfText("Enable or disable autosave")
        compose.onNodeWithTag("setting-autosave-interval", useUnmergedTree = true).performScrollTo()
        val rowTitle = boundsOfText("Autosave Interval (secs)")
        val rowSubtitle = boundsOfText("Set the autosave interval in seconds")
        assertEquals("the switch row starts at the same left edge", rowTitle.left, switchTitle.left, 1f)
        assertEquals("the title to subtitle gap is the same", rowSubtitle.top - rowTitle.bottom, switchSubtitle.top - switchTitle.bottom, 1.5f)
        // 14 dp at density 2 from the card edge
        val cardLeft = compose.onNodeWithTag("settings-general-panel", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow.left
        assertEquals(cardLeft + 28f, switchTitle.left, 1.5f)
    }

    /** An open list takes no place in its row: the button that opened it stays where it was. */
    @Test
    fun aButtonStaysInPlaceWhileItsListIsOpen() {
        show(1280)
        for (tag in listOf(
            "setting-regular-cursor", "setting-theme", "pattern-size-w-unit-dropdown",
            "shortcut-style-shortcut-stylus_primary_button-button", "shortcut-mode-shortcut-stylus_primary_button-button",
        )) {
            val node = compose.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo()
            compose.waitForIdle()
            val before = node.fetchSemanticsNode().boundsInWindow
            node.performClick()
            compose.waitForIdle()
            assertEquals("$tag moved when its list opened", before, node.fetchSemanticsNode().boundsInWindow)
        }
    }

    /** On a wide page the two dropdowns of a shortcut stand beside its text and are only as wide as needed. */
    @Test
    fun shortcutControlsStandBesideTheTextAt1280() {
        show(1280)
        val mode = clickableBounds("shortcut-mode-shortcut-stylus_primary_button-button")
        val title = boundsOfText("Stylus Primary Button Action")
        assertTrue("the mode is ${mode.width / 2f} dp wide", mode.width / 2f <= 160f)
        assertTrue("the mode is below the text", mode.top < title.bottom)
    }

    /** The shortcut rows' two dropdowns fit on a 320 dp row without being cut. */
    @Test
    fun shortcutControlsFitAt320() {
        show(320)
        for (key in listOf("stylus_primary_button", "stylus_secondary_button", "mouse_secondary_button", "keyboard_ctrl_space")) {
            for (part in listOf("style", "mode")) {
                val tag = "shortcut-$part-shortcut-$key-button"
                val bounds = clickableBounds(tag)
                assertTrue("$tag ends at ${bounds.right / 2f} dp", bounds.right / 2f <= 320.5f)
                assertTrue("$tag is only ${bounds.height / 2f} dp tall", bounds.height / 2f >= 47.5f)
            }
        }
    }
}
