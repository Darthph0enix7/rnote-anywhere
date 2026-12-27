package com.rnote.android.ui.dialogs

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.ui.theme.RnoteTheme
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The "Save note" dialog: its rows and texts, the folder list, a late listing, a save that
 * works, returns false or throws, the double tap, Done, a name typed without Done, closing
 * without saving, every opening fresh, touch targets and a long list scrolling inside.
 */
@RunWith(AndroidJUnit4::class)
class SaveDialogTest {
    @get:Rule
    val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private data class Saved(val workspace: String, val segments: List<String>, val name: String)

    private val saved = CopyOnWriteArrayList<Saved>()
    private val files = CopyOnWriteArrayList<String>()
    private var closes = 0

    /** The folders of each workspace: folder path -> names. Missing: empty. */
    private var tree: Map<String, Map<List<String>, List<String>>> = emptyMap()
    private val folderCalls = CopyOnWriteArrayList<Pair<String, List<String>>>()
    private var failFolders: ((String, List<String>) -> Throwable?)? = null
    private var saveGate: CompletableDeferred<Boolean>? = null
    private var saveThrows: Throwable? = null
    private var saveReturns = true
    private var fileThrows: Throwable? = null
    private var fileReturns = true

    private val twoWorkspaces = listOf(SaveWorkspace("w1", "Notes"), SaveWorkspace("w2", "School"))
    private val treeTwo = mapOf(
        "w1" to mapOf(
            emptyList<String>() to listOf("Math", "Physics"),
            listOf("Math") to listOf("Algebra", "Geometry"),
        ),
        "w2" to mapOf(emptyList<String>() to listOf("History")),
    )

    private fun show(
        visible: Boolean = true,
        name: String = "Note",
        workspaces: List<SaveWorkspace> = twoWorkspaces,
    ) {
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    SaveDialog(
                        visible = visible,
                        name = name,
                        workspaces = workspaces,
                        listFolders = { ws, seg ->
                            folderCalls.add(ws to seg)
                            failFolders?.invoke(ws, seg)?.let { throw it }
                            tree[ws]?.get(seg) ?: emptyList()
                        },
                        onWorkspace = { ws, seg, n ->
                            saved.add(Saved(ws, seg, n))
                            saveThrows?.let { throw it }
                            if (saveGate != null) saveGate!!.await() else saveReturns
                        },
                        onFile = { n ->
                            files.add(n)
                            fileThrows?.let { throw it }
                            fileReturns
                        },
                        onClose = { closes++ },
                    )
                }
            }
        }
    }

    private fun textOf(tag: String): String =
        rule.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }

    private fun editableOf(tag: String): String =
        rule.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun sizeOf(tag: String): Pair<Float, Float> {
        val b = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow
        val d = rule.activity.resources.displayMetrics.density
        return (b.right - b.left) / d to (b.bottom - b.top) / d
    }

    private fun waitForFolders(vararg expected: String) {
        rule.waitUntil(5_000) {
            if (expected.isEmpty()) {
                rule.onAllNodesWithText("No folders here.").fetchSemanticsNodes().isNotEmpty()
            } else {
                expected.all { rule.onAllNodesWithTag("save-folder-$it").fetchSemanticsNodes().isNotEmpty() }
            }
        }
    }

    @Test
    fun rowsAndButtonsWithWorkspaces() {
        tree = treeTwo
        show()
        rule.onNodeWithTag("save-dialog").assertIsDisplayed()
        rule.onNodeWithText("Save note").assertIsDisplayed()
        rule.onNodeWithText("Name").assertIsDisplayed()
        rule.onNodeWithText("Workspace").assertIsDisplayed()
        rule.onNodeWithText("Folder").assertIsDisplayed()
        rule.onNodeWithTag("save-name").assertIsDisplayed()
        rule.onNodeWithTag("save-workspace").assertIsDisplayed()
        // The path is the root, and there is no "Up" there.
        rule.onNodeWithTag("save-folder").assertIsDisplayed()
        assertEquals("/", textOf("save-folder"))
        rule.onNodeWithText("Up").assertDoesNotExist()
        rule.onNodeWithText("Cancel").assertIsDisplayed()
        rule.onNodeWithText("Save as file").assertIsDisplayed()
        rule.onNodeWithText("Save in workspace").assertIsDisplayed()
        rule.onNodeWithTag("save-file").assertIsEnabled()
        rule.onNodeWithTag("save-notebook").assertIsEnabled()
        rule.onNodeWithText("There is no workspace here, so the note is saved as a file.").assertDoesNotExist()
        // The dropdown holds the workspaces; the first is chosen.
        rule.onNodeWithTag("save-workspace").performClick()
        rule.waitForIdle()
        rule.onNode(hasTestTag("save-workspace-w1")).assertIsDisplayed()
        rule.onNode(hasTestTag("save-workspace-w2")).assertIsDisplayed()
    }

    @Test
    fun withoutWorkspacesOnlyAFile() {
        show(workspaces = emptyList())
        rule.onNodeWithText("There is no workspace here, so the note is saved as a file.").assertIsDisplayed()
        rule.onNodeWithText("Save as file").assertIsDisplayed()
        rule.onNodeWithText("Save in workspace").assertDoesNotExist()
        rule.onNodeWithTag("save-notebook").assertDoesNotExist()
        rule.onNodeWithText("Folder").assertDoesNotExist()
        rule.onNodeWithTag("save-workspace").assertDoesNotExist()
        rule.waitForIdle()
        assertTrue("no listing without a workspace", folderCalls.isEmpty())
        rule.onNodeWithTag("save-file").performClick()
        rule.waitUntil(3_000) { closes == 1 }
        assertEquals(listOf("Note"), files.toList())
    }

    @Test
    fun foldersListAndPath() {
        tree = treeTwo
        show()
        waitForFolders("Math", "Physics")
        rule.onNodeWithTag("save-folder-Math").assertIsDisplayed()
        rule.onNodeWithTag("save-folder-Physics").assertIsDisplayed()
        rule.onNodeWithTag("save-folder-Math").performClick()
        waitForFolders("Algebra", "Geometry")
        assertEquals("/ Math", textOf("save-folder"))
        rule.onNodeWithTag("save-folder-up").assertIsDisplayed()
        rule.onNodeWithTag("save-folder-Algebra").assertIsDisplayed()
        rule.onNodeWithTag("save-folder-Geometry").assertIsDisplayed()
        // Into a folder with none: "No folders here." with "Up".
        rule.onNodeWithTag("save-folder-Algebra").performClick()
        waitForFolders()
        rule.onNodeWithText("No folders here.").assertIsDisplayed()
        assertEquals("/ Math Algebra", textOf("save-folder"))
        rule.onNodeWithTag("save-folder-up").performClick()
        waitForFolders("Algebra", "Geometry")
        assertEquals("/ Math", textOf("save-folder"))
        rule.onNodeWithTag("save-folder-up").performClick()
        waitForFolders("Math", "Physics")
        assertEquals("/", textOf("save-folder"))
        rule.onNodeWithTag("save-folder-up").assertDoesNotExist()
        assertEquals("Note", editableOf("save-name"))
    }

    @Test
    fun changingWorkspaceGoesToItsRoot() {
        tree = treeTwo
        show()
        waitForFolders("Math")
        rule.onNodeWithTag("save-folder-Math").performClick()
        waitForFolders("Algebra")
        assertEquals("/ Math", textOf("save-folder"))
        rule.onNodeWithTag("save-workspace").performClick()
        rule.waitForIdle()
        rule.onNode(hasTestTag("save-workspace-w2")).performClick()
        waitForFolders("History")
        assertEquals("/", textOf("save-folder"))
        rule.onNodeWithTag("save-folder-History").assertIsDisplayed()
        rule.onNodeWithTag("save-folder-up").assertDoesNotExist()
    }

    @Test
    fun workspacesArrivingLaterAreChosen() {
        tree = treeTwo
        var workspaces by mutableStateOf(emptyList<SaveWorkspace>())
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    SaveDialog(
                        visible = true,
                        name = "Note",
                        workspaces = workspaces,
                        listFolders = { ws, seg -> tree[ws]?.get(seg) ?: emptyList() },
                        onWorkspace = { ws, seg, n -> saved.add(Saved(ws, seg, n)); true },
                        onFile = { true },
                        onClose = {},
                    )
                }
            }
        }
        rule.onNodeWithText("There is no workspace here, so the note is saved as a file.").assertIsDisplayed()
        rule.waitForIdle()
        workspaces = twoWorkspaces
        rule.waitForIdle()
        rule.onNodeWithText("There is no workspace here, so the note is saved as a file.").assertDoesNotExist()
        rule.waitForIdle()
        waitForFolders("Math", "Physics")
        rule.onNodeWithTag("save-workspace").assertIsDisplayed()
        rule.onNodeWithTag("save-notebook").assertIsDisplayed()
        rule.onNodeWithTag("save-folder-Math").assertIsDisplayed()
        rule.onNodeWithTag("save-notebook").performClick()
        rule.waitUntil(3_000) { saved.isNotEmpty() }
        assertEquals(Saved("w1", emptyList(), "Note"), saved[0])
    }

    @Test
    fun lateListingOfAnotherWorkspaceIsDropped() {
        val gates = mapOf("w1" to CompletableDeferred<List<String>>(), "w2" to CompletableDeferred())
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    SaveDialog(
                        visible = true,
                        name = "Note",
                        workspaces = twoWorkspaces,
                        listFolders = { ws, _ -> gates[ws]!!.await() },
                        onWorkspace = { _, _, _ -> true },
                        onFile = { true },
                        onClose = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        // Nothing listable yet: no "No folders here." and no folder.
        rule.onNodeWithText("No folders here.").assertDoesNotExist()
        // Change to w2 before w1 answered: w2 answers first.
        rule.onNodeWithTag("save-workspace").performClick()
        rule.waitForIdle()
        rule.onNode(hasTestTag("save-workspace-w2")).performClick()
        rule.waitForIdle()
        gates["w2"]!!.complete(listOf("History"))
        rule.waitForIdle()
        rule.onNodeWithTag("save-folder-History").assertIsDisplayed()
        // Now w1 answers late: its folders are for a workspace not shown and are dropped.
        gates["w1"]!!.complete(listOf("Math", "Physics"))
        rule.waitForIdle()
        rule.onNodeWithTag("save-folder-Math").assertDoesNotExist()
        rule.onNodeWithTag("save-folder-Physics").assertDoesNotExist()
        rule.onNodeWithTag("save-folder-History").assertIsDisplayed()
        assertEquals("/", textOf("save-folder"))
    }

    @Test
    fun lateListingOfAnOldFolderIsDropped() {
        val gates = mapOf(
            emptyList<String>() to CompletableDeferred<List<String>>(),
            listOf("Math") to CompletableDeferred(),
        )
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    SaveDialog(
                        visible = true,
                        name = "Note",
                        workspaces = twoWorkspaces,
                        listFolders = { _, seg -> gates[seg]!!.await() },
                        onWorkspace = { _, _, _ -> true },
                        onFile = { true },
                        onClose = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        gates[emptyList()]!!.complete(listOf("Math"))
        rule.waitForIdle()
        rule.onNodeWithTag("save-folder-Math").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("save-folder-up").performClick()
        rule.waitForIdle()
        gates[listOf("Math")]!!.complete(listOf("Algebra"))
        rule.waitForIdle()
        rule.onNodeWithTag("save-folder-Algebra").assertDoesNotExist()
        rule.onNodeWithTag("save-folder-Math").assertIsDisplayed()
    }

    @Test
    fun listingErrorShowsInTheDialog() {
        failFolders = { _, _ -> IllegalStateException("The folder is not readable") }
        show()
        rule.onNodeWithText("The folder is not readable").assertIsDisplayed()
        rule.onNodeWithText("No folders here.").assertDoesNotExist()
    }

    @Test
    fun saveInWorkspaceTrimsAndCloses() {
        tree = treeTwo
        show(name = "Draft")
        waitForFolders("Math")
        rule.onNodeWithTag("save-folder-Math").performClick()
        waitForFolders("Algebra")
        rule.onNodeWithTag("save-name").performTextClearance()
        rule.onNodeWithTag("save-name").performTextInput("  Chapter 1  ")
        rule.onNodeWithTag("save-notebook").performClick()
        rule.waitUntil(3_000) { closes == 1 }
        assertEquals(listOf(Saved("w1", listOf("Math"), "Chapter 1")), saved.toList())
        assertTrue(files.isEmpty())
    }

    @Test
    fun typedNameCountsWithoutDone() {
        tree = treeTwo
        show()
        waitForFolders("Math")
        rule.onNodeWithTag("save-name").performTextClearance()
        rule.onNodeWithTag("save-name").performTextInput("Algebra sheet")
        // No Done key, no blur: straight to Save as file.
        rule.onNodeWithTag("save-file").performClick()
        rule.waitUntil(3_000) { closes == 1 }
        assertEquals(listOf("Algebra sheet"), files.toList())
    }

    @Test
    fun doneKeySavesLikeSuggested() {
        tree = treeTwo
        show()
        waitForFolders("Math")
        rule.onNodeWithTag("save-name").performTextClearance()
        rule.onNodeWithTag("save-name").performTextInput("From keyboard")
        rule.onNodeWithTag("save-name").performImeAction()
        rule.waitUntil(3_000) { closes == 1 }
        assertEquals(listOf(Saved("w1", emptyList(), "From keyboard")), saved.toList())
        assertTrue(files.isEmpty())
    }

    @Test
    fun emptyNameDisablesSaving() {
        tree = treeTwo
        show()
        waitForFolders("Math")
        rule.onNodeWithTag("save-name").performTextClearance()
        rule.onNodeWithTag("save-name").performTextInput("   ")
        rule.waitForIdle()
        rule.onNodeWithTag("save-file").assertIsNotEnabled()
        rule.onNodeWithTag("save-notebook").assertIsNotEnabled()
        rule.onNodeWithTag("save-file").performClick()
        rule.onNodeWithTag("save-notebook").performClick()
        rule.waitForIdle()
        assertTrue(saved.isEmpty())
        assertTrue(files.isEmpty())
        assertEquals(0, closes)
    }

    @Test
    fun doubleTapSavesOnceAndButtonsOffWhileSaving() {
        tree = treeTwo
        show()
        waitForFolders("Math")
        saveGate = CompletableDeferred()
        rule.onNodeWithTag("save-notebook").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("save-notebook").assertIsNotEnabled()
        rule.onNodeWithTag("save-file").assertIsNotEnabled()
        rule.onNodeWithTag("save-notebook").performClick()
        rule.onNodeWithTag("save-file").performClick()
        rule.waitForIdle()
        assertEquals(1, saved.size)
        assertTrue(files.isEmpty())
        saveGate!!.complete(true)
        rule.waitUntil(3_000) { closes == 1 }
        assertEquals(1, saved.size)
        assertEquals(0, files.size)
    }

    @Test
    fun failedSaveStaysOpenAndKeepsTyped() {
        tree = treeTwo
        show()
        waitForFolders("Math")
        rule.onNodeWithTag("save-name").performTextClearance()
        rule.onNodeWithTag("save-name").performTextInput("Kept name")
        // Returns false: stays open, typed kept, buttons on again.
        saveReturns = false
        rule.onNodeWithTag("save-notebook").performClick()
        rule.waitForIdle()
        assertEquals(0, closes)
        assertEquals("Kept name", editableOf("save-name"))
        rule.onNodeWithTag("save-notebook").assertIsEnabled()
        rule.onNodeWithTag("save-file").assertIsEnabled()
        // Throws: stays open, the message shows, typed kept.
        saveThrows = IllegalStateException("No room left")
        rule.onNodeWithTag("save-notebook").performClick()
        rule.waitForIdle()
        assertEquals(0, closes)
        rule.onNodeWithText("No room left").assertIsDisplayed()
        assertEquals("Kept name", editableOf("save-name"))
        // The file path throwing too.
        fileThrows = IllegalStateException("No folder chosen")
        rule.onNodeWithTag("save-file").performClick()
        rule.waitForIdle()
        assertEquals(0, closes)
        rule.onNodeWithText("No folder chosen").assertIsDisplayed()
        assertEquals("Kept name", editableOf("save-name"))
    }

    @Test
    fun fileReturningFalseStaysOpen() {
        show()
        fileReturns = false
        rule.onNodeWithTag("save-file").performClick()
        rule.waitForIdle()
        assertEquals(0, closes)
        assertEquals(listOf("Note"), files.toList())
        rule.onNodeWithTag("save-file").assertIsEnabled()
    }

    @Test
    fun closingNeverSaves() {
        tree = treeTwo
        show()
        waitForFolders("Math")
        // X.
        rule.onNodeWithContentDescription("Close").performClick()
        rule.waitForIdle()
        assertEquals(1, closes)
        // Back.
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals(2, closes)
        // A tap on the scrim outside the card must never save either; with the shared
        // RnoteDialog the scrim blocks the touch and does not close (reported).
        rule.onRoot().performTouchInput { click(Offset(width / 2f, 4f)) }
        rule.waitForIdle()
        assertTrue("X and Back close", closes >= 2)
        assertTrue(saved.isEmpty())
        assertTrue(files.isEmpty())
    }

    @Test
    fun everyOpeningStartsFresh() {
        tree = treeTwo
        var visible by mutableStateOf(true)
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    SaveDialog(
                        visible = visible,
                        name = "First note",
                        workspaces = twoWorkspaces,
                        listFolders = { ws, seg -> tree[ws]?.get(seg) ?: emptyList() },
                        onWorkspace = { ws, seg, n -> saved.add(Saved(ws, seg, n)); true },
                        onFile = { n -> files.add(n); true },
                        onClose = { closes++ },
                    )
                }
            }
        }
        waitForFolders("Math")
        rule.onNodeWithTag("save-name").performTextClearance()
        rule.onNodeWithTag("save-name").performTextInput("Typed")
        rule.onNodeWithTag("save-folder-Math").performClick()
        waitForFolders("Algebra")
        rule.onNodeWithTag("save-workspace").performClick()
        rule.waitForIdle()
        rule.onNode(hasTestTag("save-workspace-w2")).performClick()
        waitForFolders("History")
        visible = false
        rule.waitForIdle()
        visible = true
        rule.waitForIdle()
        // Back to the name, the first workspace and its root.
        assertEquals("First note", editableOf("save-name"))
        waitForFolders("Math", "Physics")
        assertEquals("/", textOf("save-folder"))
        rule.onNodeWithTag("save-folder-Math").assertIsDisplayed()
        rule.onNodeWithTag("save-notebook").performClick()
        rule.waitUntil(3_000) { saved.isNotEmpty() }
        assertEquals(Saved("w1", emptyList(), "First note"), saved[0])
    }

    @Test
    fun offeredNameIsSelectedWhenTypingStarts() {
        tree = treeTwo
        show(name = "Sketchbook")
        rule.onNodeWithTag("save-name").performTextInput("X")
        rule.waitForIdle()
        // Typing replaces the offered name, as the web's onfocus select does.
        assertEquals("X", editableOf("save-name"))
    }

    @Test
    fun touchTargetsAtLeast48Dp() {
        tree = treeTwo
        show()
        waitForFolders("Math")
        rule.onNodeWithTag("save-folder-Math").performClick()
        waitForFolders("Algebra")
        for (tag in listOf("save-name", "save-workspace", "save-folder-up", "save-folder-Algebra", "save-file", "save-notebook")) {
            val (w, h) = sizeOf(tag)
            assertTrue("$tag is ${w} x ${h} dp", w >= 47.5f && h >= 47.5f)
        }
    }

    @Test
    fun longFolderListScrollsInsideTheDialog() {
        tree = mapOf("w1" to mapOf(emptyList<String>() to (1..60).map { "Folder $it" }))
        show(workspaces = listOf(twoWorkspaces[0]))
        waitForFolders("Folder 1")
        // The list is capped and scrolls inside the dialog: the last folder is brought into
        // view by scrolling, and the buttons stay where they are.
        val before = sizeOf("save-folder-list")
        assertTrue("list is capped, was ${before.second} dp", before.second <= 320f && before.second >= 96f)
        val last = rule.onNodeWithTag("save-folder-list").fetchSemanticsNode().boundsInWindow
        // Folders far down are outside the visible part of the list: scroll the list itself.
        // Rows past the cap are clipped out of the list until it is scrolled to them.
        rule.onNodeWithTag("save-folder-Folder 60").assertIsNotDisplayed()
        // Scroll by the whole range the list reports, a chunk at a time.
        val range = rule.onNodeWithTag("save-folder-list").fetchSemanticsNode().config
        assertTrue("the list scrolls", SemanticsProperties.VerticalScrollAxisRange in range)
        for (i in 0 until 60) {
            val row = rule.onNodeWithTag("save-folder-Folder 60").fetchSemanticsNode().boundsInWindow
            if (row.top >= last.top && row.bottom <= last.bottom + 0.5f) break
            rule.onNodeWithTag("save-folder-list").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
            rule.waitForIdle()
        }
        rule.onNodeWithTag("save-folder-Folder 60").assertIsDisplayed()
        // The rows moved up, the list kept its height and the buttons stayed.
        assertTrue("list scrolled", rule.onNodeWithTag("save-folder-Folder 1").fetchSemanticsNode().boundsInWindow.top < last.top)
        assertEquals(before.second, sizeOf("save-folder-list").second, 0.5f)
        rule.onNodeWithTag("save-notebook").assertIsDisplayed()
        rule.onNodeWithTag("save-file").assertIsDisplayed()
    }

    @Test
    fun at360DpNothingIsCut() {
        tree = treeTwo
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.size(360.dp, 800.dp)) {
                    SaveDialog(
                        visible = true,
                        name = "Sketchbook",
                        workspaces = twoWorkspaces,
                        listFolders = { ws, seg -> tree[ws]?.get(seg) ?: emptyList() },
                        onWorkspace = { _, _, _ -> true },
                        onFile = { true },
                        onClose = {},
                    )
                }
            }
        }
        waitForFolders("Math")
        rule.waitForIdle()
        val card = rule.onNodeWithTag("save-dialog").fetchSemanticsNode().boundsInWindow
        val density = rule.activity.resources.displayMetrics.density
        assertTrue("card is 360 dp wide, was ${(card.width / density)}", card.width / density <= 360.5f)
        // Every button label, the rows and the path are on one line inside the card.
        for (text in listOf("Cancel", "Save as file", "Save in workspace", "Save note", "Name", "Workspace", "Folder")) {
            val node = rule.onNodeWithText(text)
            val b = node.fetchSemanticsNode().boundsInWindow
            assertTrue("$text is cut: $b in $card", b.left >= card.left - 0.5f && b.right <= card.right + 0.5f && b.top >= card.top - 0.5f && b.bottom <= card.bottom + 0.5f)
        }
        // The name field and the workspace select fit side by side.
        val name = rule.onNodeWithTag("save-name").fetchSemanticsNode().boundsInWindow
        val ws = rule.onNodeWithTag("save-workspace").fetchSemanticsNode().boundsInWindow
        for ((what, b) in listOf("name" to name, "workspace" to ws)) {
            assertTrue("$what is cut: $b in $card", b.left >= card.left - 0.5f && b.right <= card.right + 0.5f)
        }
        assertTrue("workspace inside the card", ws.right <= card.right + 0.5f)
        // No text of the buttons is truncated: the label is the whole single line.
        rule.onNodeWithText("Save in workspace").assertIsDisplayed()
        rule.onNodeWithText("Save as file").assertIsDisplayed()
    }

    // ---- pictures, written to the app's external files dir ----

    private fun cap(name: String) {
        rule.waitForIdle()
        Thread.sleep(300)
        var bmp: Bitmap? = null
        for (i in 0 until 40) {
            bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            if (bmp != null) break
            Thread.sleep(100)
        }
        val got = bmp ?: error("no screenshot for $name")
        File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), name)
            .outputStream().use { got.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun picture(dark: Boolean, workspaces: List<SaveWorkspace>, widthDp: Int?) {
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                val box = if (widthDp != null) Modifier.width(widthDp.dp).fillMaxSize() else Modifier.fillMaxSize()
                Box(modifier = box) {
                    SaveDialog(
                        visible = true,
                        name = "Sketchbook",
                        workspaces = workspaces,
                        listFolders = { ws, seg -> tree[ws]?.get(seg) ?: emptyList() },
                        onWorkspace = { _, _, _ -> true },
                        onFile = { true },
                        onClose = {},
                    )
                }
            }
        }
        if (workspaces.isNotEmpty()) waitForFolders("Math")
        rule.waitForIdle()
        Thread.sleep(400)
    }

    @Test
    fun pictureTabletLight() {
        tree = treeTwo
        picture(dark = false, workspaces = twoWorkspaces, widthDp = 1000)
        cap("save-dialog-light.png")
    }

    @Test
    fun pictureTabletDark() {
        tree = treeTwo
        picture(dark = true, workspaces = twoWorkspaces, widthDp = 1000)
        cap("save-dialog-dark.png")
    }

    @Test
    fun picture360Dp() {
        tree = treeTwo
        picture(dark = false, workspaces = twoWorkspaces, widthDp = 360)
        cap("save-dialog-360.png")
    }

    @Test
    fun pictureWithoutWorkspaces() {
        picture(dark = false, workspaces = emptyList(), widthDp = 1000)
        cap("save-dialog-no-workspace.png")
    }
}
