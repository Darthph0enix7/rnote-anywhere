package com.rnote.android.ui.dialogs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.ui.theme.RnoteTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** No text of a choice in a dialog is cut with an ellipsis: not in an open dropdown and not in
 *  the conflict question, on the tablet (2560 px) and at 360 dp. */
@RunWith(AndroidJUnit4::class)
class DialogTextFitTest {
    @get:Rule
    val rule = createComposeRule()

    private fun textLayout(node: androidx.compose.ui.semantics.SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = node.config[SemanticsActions.GetTextLayoutResult].action
        assertTrue("node has a text layout", action != null)
        action!!.invoke(results)
        assertTrue("one text layout result", results.isNotEmpty())
        return results.first()
    }

    /** The text node with [label] inside the node of [tag]. */
    private fun assertNotEllipsized(tag: String, label: String) {
        val node = rule.onNode(
            androidx.compose.ui.test.hasText(label) and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag(tag)),
            useUnmergedTree = true,
        ).fetchSemanticsNode()
        val result = textLayout(node)
        assertFalse("'$label' ($tag) is cut: ${result.layoutInput.text}", result.isLineEllipsized(0))
    }

    @Test
    fun openPageOrderDropdownShowsItsEntriesWhole() {
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ExportDialog(
                        visible = true,
                        kind = ExportKind.Pages,
                        title = "Sketchbook",
                        hasSelection = false,
                        preview = ExportPreview(1, 3, null),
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
        rule.onNodeWithTag("export-order").performClick()
        rule.waitForIdle()
        assertNotEllipsized("export-order-row_major", "Horizontal First")
        assertNotEllipsized("export-order-column_major", "Vertical First")
    }

    private fun conflict(dark: Boolean, narrow: Boolean) {
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(modifier = if (narrow) Modifier.width(360.dp).fillMaxSize() else Modifier.fillMaxSize()) {
                    ConfirmDialog(
                        visible = true,
                        question = Questions.conflict("Second note"),
                        onKeep = {},
                        onDiscard = {},
                        onThird = {},
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        assertNotEllipsized("conflict-theirs", "The other version")
        assertNotEllipsized("conflict-mine", "This version")
        assertNotEllipsized("conflict-copy", "Keep both")
    }

    @Test
    fun conflictQuestionOnTheTablet() = conflict(dark = false, narrow = false)

    @Test
    fun conflictQuestionOnTheTabletDark() = conflict(dark = true, narrow = false)

    @Test
    fun conflictQuestionAt360Dp() = conflict(dark = false, narrow = true)

    @Test
    fun conflictQuestionAt360DpDark() = conflict(dark = true, narrow = true)
}
