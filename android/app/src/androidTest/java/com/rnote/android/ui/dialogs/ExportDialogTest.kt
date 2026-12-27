package com.rnote.android.ui.dialogs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.ui.theme.RnoteTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExportDialogTest {
    @get:Rule
    val rule = createComposeRule()

    private data class Sent(val options: ExportOptions, val stem: String, val target: ExportTarget)

    private var sent = mutableListOf<Sent>()
    private val previewCalls = mutableListOf<Pair<ExportOptions, Int>>()

    private fun show(
        visible: Boolean = true,
        kind: ExportKind = ExportKind.Document,
        title: String = "Sketchbook",
        hasSelection: Boolean = true,
        status: ExportStatus = ExportStatus.Idle,
        initial: ExportOptions = defaultExportOptions(kind),
    ) {
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ExportDialog(
                        visible = visible,
                        kind = kind,
                        title = title,
                        hasSelection = hasSelection,
                        preview = ExportPreview(1, 2, null),
                        status = status,
                        onPreview = { o, p -> previewCalls += o to p },
                        onPage = {},
                        onExport = { o, s, t -> sent += Sent(o, s, t) },
                        onCancelExport = {},
                        onClose = {},
                        initialOptions = initial,
                    )
                }
            }
        }
    }

    @Test
    fun typedStemIsPassedToExport() {
        show(kind = ExportKind.Pages)
        rule.onNodeWithTag("export-stem").performTextClearance()
        rule.onNodeWithTag("export-stem").performTextInput("Lecture")
        rule.onNodeWithTag("export-go").performClick()
        assertEquals(1, sent.size)
        assertEquals("Lecture", sent[0].stem)
        assertEquals(ExportTarget.Save, sent[0].target)
    }

    @Test
    fun numberTypedRightBeforeExportIsUsed() {
        show(kind = ExportKind.Selection)
        val format = defaultExportOptions(ExportKind.Selection).format
        // Choose a bitmap format so the scale field is enabled.
        rule.onNodeWithTag("export-format").performClick()
        rule.onNodeWithTag("export-format-png").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("export-scale").performTextClearance()
        rule.onNodeWithTag("export-scale").performTextInput("2.5")
        // No Done key, no blur: straight to Export.
        rule.onNodeWithTag("export-go").performClick()
        rule.waitForIdle()
        assertEquals(1, sent.size)
        assertEquals(2.5, sent[0].options.bitmapScale, 0.0001)
        assertTrue("format png sent, was $format / ${sent[0].options.format}", sent[0].options.format == "png")
    }

    @Test
    fun qualityAndMarginTypedRightBeforeExportAreUsed() {
        show(kind = ExportKind.Selection)
        rule.onNodeWithTag("export-format").performClick()
        rule.onNodeWithTag("export-format-jpeg").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("export-quality").performTextClearance()
        rule.onNodeWithTag("export-quality").performTextInput("42")
        rule.onNodeWithTag("export-margin").performTextClearance()
        rule.onNodeWithTag("export-margin").performTextInput("33")
        rule.onNodeWithTag("export-go").performClick()
        rule.waitForIdle()
        assertEquals(1, sent.size)
        assertEquals(42, sent[0].options.jpegQuality)
        assertEquals(33.0, sent[0].options.margin, 0.001)
    }

    @Test
    fun anotherOpeningStartsFresh() {
        var title by mutableStateOf("First note")
        var visible by mutableStateOf(true)
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ExportDialog(
                        visible = visible,
                        kind = ExportKind.Pages,
                        title = title,
                        hasSelection = true,
                        preview = ExportPreview(1, 1, null),
                        status = ExportStatus.Idle,
                        onPreview = { _, _ -> },
                        onPage = {},
                        onExport = { _, _, _ -> },
                        onCancelExport = {},
                        onClose = {},
                    )
                }
            }
        }
        rule.onNodeWithTag("export-stem").performTextClearance()
        rule.onNodeWithTag("export-stem").performTextInput("Changed")
        rule.onNodeWithTag("export-stem").assertTextContains("Changed")
        // Close, than open for another note: the old name must not come back.
        visible = false
        rule.waitForIdle()
        title = "Second note"
        visible = true
        rule.waitForIdle()
        rule.onNodeWithTag("export-stem").assertTextContains("Second note")
    }

    @Test
    fun hiddenDialogNeverAsksForAPreview() {
        show(visible = false)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        assertTrue("preview calls while hidden: $previewCalls", previewCalls.isEmpty())
    }

    @Test
    fun doneMessageFitsSaveAndShare() {
        var status by mutableStateOf<ExportStatus>(ExportStatus.Idle)
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ExportDialog(
                        visible = true,
                        kind = ExportKind.Document,
                        title = "Sketchbook",
                        hasSelection = false,
                        preview = ExportPreview(1, 2, null),
                        status = status,
                        onPreview = { _, _ -> },
                        onPage = {},
                        onExport = { _, _, _ -> },
                        onCancelExport = {},
                        onClose = {},
                    )
                }
            }
        }
        rule.onNodeWithTag("export-go").performClick()
        status = ExportStatus.Done
        rule.waitForIdle()
        rule.onNodeWithTag("export-done").assertIsDisplayed()
        rule.onNodeWithTag("export-done").assertTextContains("Saved.")
    }
    @Test
    fun dropdownOpensAtTheFieldAndIsWideAsItsOptions() {
        show(kind = ExportKind.Pages)
        val field = rule.onNodeWithTag("export-order").fetchSemanticsNode().boundsInWindow
        val density = rule.density.density
        // "Horizontal First" needs about 100 dp plus the chevron: not the old fixed 200 dp.
        assertTrue("width of Page Order: ${field.width / density} dp", field.width / density < 190f)
        assertTrue("width of Page Order: ${field.width / density} dp", field.width / density > 96f)
        rule.onNodeWithTag("export-order").performClick()
        rule.waitForIdle()
        val menuNode = rule.onNodeWithTag("export-order-menu").assertIsDisplayed().fetchSemanticsNode()
        // A popover in a window of its own, not a dialog over the screen: the menu is not in
        // the root the field is in.
        val menuRoot = menuNode.root ?: error("menu has no root")
        val fieldRoot = rule.onNodeWithTag("export-order").fetchSemanticsNode().root
        assertTrue("menu is its own window (roots ${menuRoot} / ${fieldRoot})", menuNode.root !== fieldRoot)
        assertTrue("two windows open", rule.onAllNodes(isRoot()).fetchSemanticsNodes().size >= 2)
        // Placed under the field and as wide as its longest entry plus the check mark (not cut):
        // a little wider than the field, which carries the chevron instead.
        val menu = menuNode.boundsInWindow
        assertTrue("menu as wide as its longest entry: ${menu.width / density} dp vs field ${field.width / density} dp", menu.width >= field.width - 1f)
        assertTrue("menu not much wider than the field: ${menu.width / density} dp", menu.width / density < field.width / density + 20f)
        // The list opens right at the field: below it, or above it when there is little room below.
        val fieldNode = rule.onNodeWithTag("export-order").fetchSemanticsNode()
        val below = (menuNode.positionOnScreen.y - fieldNode.positionOnScreen.y - fieldNode.size.height) / density
        val above = (fieldNode.positionOnScreen.y - menuNode.positionOnScreen.y - menuNode.size.height) / density
        assertTrue("the list is $below dp below and $above dp above the field", below in 0f..20f || above in 0f..20f)
        rule.onNodeWithTag("export-order-column_major").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("export-order-menu").assertDoesNotExist()
    }

    @Test
    fun formatDropdownFitsItsOptions() {
        show(kind = ExportKind.Document)
        val row = rule.onNodeWithTag("export-format").fetchSemanticsNode().boundsInWindow
        // The field is content sized ("Xopp" is short), the text of the row got the room beside it.
        val density = rule.density.density
        assertTrue("format field width ${row.width / density} dp", row.width / density < 140f)
    }

}