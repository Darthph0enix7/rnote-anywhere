package com.rnote.android.ui.dialogs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.ui.theme.RnoteTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuestionDialogsTest {
    @get:Rule
    val rule = createComposeRule()

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) { content() }
            }
        }
    }

    @Test
    fun saveChangesHasThreeChoices() {
        var keep = 0
        var discard = 0
        var save = 0
        show {
            ConfirmDialog(
                visible = true,
                question = Questions.saveChanges("First note"),
                onKeep = { keep++ },
                onDiscard = { discard++ },
                onThird = { save++ },
            )
        }
        rule.onNodeWithText("Save the changes?").assertIsDisplayed()
        rule.onNodeWithText("First note has changes that are not saved.").assertIsDisplayed()
        rule.onNodeWithTag("confirm-cancel").performClick()
        rule.onNodeWithTag("confirm-discard").performClick()
        rule.onNodeWithTag("confirm-save").performClick()
        assertEquals(1, keep)
        assertEquals(1, discard)
        assertEquals(1, save)
    }

    @Test
    fun clearAndDeleteHaveTwoChoices() {
        var keep = 0
        var discard = 0
        show {
            ConfirmDialog(
                visible = true,
                question = Questions.clearNote(),
                onKeep = { keep++ },
                onDiscard = { discard++ },
            )
        }
        rule.onNodeWithText("Clear the note?").assertIsDisplayed()
        rule.onNodeWithText("Clear").performClick()
        assertEquals(1, discard)
        rule.onNodeWithTag("confirm-cancel").performClick()
        assertEquals(1, keep)
    }

    @Test
    fun conflictUsesItsOwnTags() {
        var theirs = 0
        var mine = 0
        var copy = 0
        show {
            ConfirmDialog(
                visible = true,
                question = Questions.conflict("Second note"),
                onKeep = { theirs++ },
                onDiscard = { mine++ },
                onThird = { copy++ },
            )
        }
        rule.onNodeWithText("Second note was changed elsewhere").assertIsDisplayed()
        rule.onNodeWithTag("conflict-theirs").performClick()
        rule.onNodeWithTag("conflict-mine").performClick()
        rule.onNodeWithTag("conflict-copy").performClick()
        assertEquals(1, theirs)
        assertEquals(1, mine)
        assertEquals(1, copy)
    }

    @Test
    fun restoreUnsavedHasThreeButtons() {
        var deleted = 0
        var later = 0
        var open = 0
        show {
            RestoreUnsavedDialog(
                visible = true,
                title = "Draft note has unsaved changes",
                time = "today, 10:30",
                onDelete = { deleted++ },
                onLater = { later++ },
                onRestore = { open++ },
            )
        }
        rule.onNodeWithTag("confirm-text").assertIsDisplayed()
        rule.onNodeWithTag("recovery-delete").performClick()
        rule.onNodeWithTag("recovery-later").performClick()
        rule.onNodeWithTag("recovery-restore").performClick()
        assertEquals(1, deleted)
        assertEquals(1, later)
        assertEquals(1, open)
    }

    @Test
    fun aboutShowsVersionAndLinks() {
        val links = mutableListOf<String>()
        show { AboutDialog(visible = true, onClose = {}, onOpenLink = { links += it }) }
        rule.onNodeWithText("Version 0.14.2 (Android)").assertIsDisplayed()
        rule.onNodeWithText("Sketch and take handwritten notes").assertIsDisplayed()
        rule.onNodeWithText("rnote.flxzt.net").performClick()
        assertEquals(listOf("https://rnote.flxzt.net"), links)
    }

    @Test
    fun shortcutsListTheGroups() {
        var closed = 0
        show { ShortcutsDialog(visible = true, onClose = { closed++ }) }
        rule.onNodeWithText("General").assertIsDisplayed()
        rule.onNodeWithText("Show Keyboard Shortcuts").assertIsDisplayed()
        rule.onNodeWithTag("shortcuts-close").performClick()
        assertEquals(1, closed)
    }
}
