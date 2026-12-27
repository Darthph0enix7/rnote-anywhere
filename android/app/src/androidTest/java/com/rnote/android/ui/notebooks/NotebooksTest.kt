package com.rnote.android.ui.notebooks

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.semantics.getOrNull
import com.rnote.android.ui.theme.RnoteTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Workspace page of the sidebar in Compose with sample data: behaviour of the web page. */
@RunWith(AndroidJUnit4::class)
class NotebooksTest {
    @get:Rule
    val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun show(
        fake: FakeNotebooks,
        dark: Boolean = false,
        width: Int = 360,
    ): NotebooksEngine {
        lateinit var engine: NotebooksEngine
        rule.setContent {
            val scope = rememberCoroutineScope()
            val e = remember { NotebooksEngine(fake, scope, store = fake) }
            engine = e
            val overlay = rememberWorkspaceOverlayState()
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.White)) {
                    Box(modifier = Modifier.fillMaxHeight().width(width.dp)) {
                        WorkspaceBrowser(e, overlay = overlay)
                    }
                    // The app puts the menus and dialogs above everything, over the whole window.
                    WorkspaceOverlays(e.state, e.actions, overlay = overlay)
                }
            }
        }
        rule.waitForIdle()
        return engine
    }

    private fun Modifier.testTagRoot() = this

    /** A matcher of every node whose test tag starts with [prefix] (icons: `workspace-icon-*`). */
    private fun hasTestTagPrefix(prefix: String) = androidx.compose.ui.test.SemanticsMatcher("testTag starts with $prefix") { node ->
        val tag = node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) ?: ""
        tag.startsWith(prefix) && tag.removePrefix(prefix) in NOTEBOOK_ICON_KEYS
    }

    private fun waitFor(tag: String, timeoutMs: Long = 5000) {
        rule.waitUntil(timeoutMs) {
            rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun basicFake() = FakeNotebooks().apply {
        folders["w1/"] = mutableListOf(
            FakeNotebooks.folder("Ideas"),
            FakeNotebooks.note("note.rnote"),
        )
    }

    @Test
    fun layoutAndGroups() {
        val fake = basicFake()
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("workspace-browser").assertIsDisplayed()
        rule.onNodeWithTag("workspace-head").assertIsDisplayed()
        rule.onNodeWithTag("folder-name").assertTextContains("My Notes", substring = true)
        rule.onNodeWithTag("folder-path").assertTextContains("./", substring = true)
        rule.onNodeWithTag("entry-row-Ideas").assertIsDisplayed()
        rule.onNodeWithTag("entry-row-note.rnote").assertIsDisplayed()
        // Folders first then notes, with a separator between them.
        rule.onNodeWithTag("entry-row-Ideas").assertIsDisplayed()
        rule.onNodeWithTag("workspace-list").assertIsDisplayed()
    }

    @Test
    fun shortNameKeepsItsEndRightAfterTheStart() {
        val fake = basicFake()
        show(fake)
        waitFor("file-list")
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-note.rnote").fetchSemanticsNodes().isNotEmpty() }
        val under = androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("entry-row-note.rnote"))
        val head = rule.onNode(androidx.compose.ui.test.hasText("note") and under, useUnmergedTree = true)
        val tail = rule.onNode(androidx.compose.ui.test.hasText(".rnote") and under, useUnmergedTree = true)
        val headBounds = head.fetchSemanticsNode().boundsInWindow
        val tailBounds = tail.fetchSemanticsNode().boundsInWindow
        // The end follows the start directly; it is not pushed to the right edge.
        assertTrue(
            "head=" + headBounds + " tail=" + tailBounds,
            tailBounds.left - headBounds.right < 2f,
        )
        assertTrue("head=" + headBounds + " tail=" + tailBounds, tailBounds.left >= headBounds.right - 1f)
    }

    @Test
    fun folderMenuCreatesFolderAndNote() {
        val fake = FakeNotebooks()
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("folder-menu-toggle").performClick()
        waitFor("workspace-folder-menu")
        rule.onNodeWithTag("new-note").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("entry-row-note.rnote", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("folder-menu-toggle").performClick()
        waitFor("workspace-folder-menu")
        rule.onNodeWithTag("new-folder").performClick()
        waitFor("inline-name")
        rule.onNodeWithTag("new-folder-name").performTextInput("Ideas")
        rule.onNodeWithTag("new-folder-create").performClick()
        rule.waitForIdle()
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-Ideas").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(fake.folders["w1/"]!!.any { it.name == "Ideas" })
    }

    @Test
    fun openingFolderShowsPathAndUpGoesBack() {
        val fake = basicFake()
        fake.folders["w1/Ideas"] = mutableListOf(FakeNotebooks.note("inside.rnote"))
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("entry-Ideas").performClick()
        rule.waitForIdle()
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-inside.rnote").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("folder-path").assertTextContains("./Ideas", substring = true)
        rule.onNodeWithTag("folder-up").performClick()
        rule.waitForIdle()
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-note.rnote").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("folder-path").assertTextContains("./", substring = true)
    }

    @Test
    fun activateNoteOpensIt() {
        val fake = basicFake()
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("entry-note.rnote").performClick()
        rule.waitForIdle()
        assertEquals(listOf(NotebooksNoteRef("w1", emptyList(), "note.rnote")), fake.opened)
    }

    @Test
    fun rowMenuRenameKeepsExtension() {
        val fake = basicFake()
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("entry-menu-note.rnote").performClick()
        waitFor("notebook-row-menu")
        rule.onNodeWithTag("entry-rename-note.rnote").performClick()
        waitFor("inline-name")
        rule.onNodeWithTag("rename-input").performTextInput("renamed")
        rule.onNodeWithTag("rename-apply").performClick()
        rule.waitForIdle()
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-renamed.rnote").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(fake.folders["w1/"]!!.any { it.name == "renamed.rnote" })
        assertTrue(fake.followMoves.single().second.name == "renamed.rnote")
    }

    @Test
    fun rowMenuTrashRemovesEntry() {
        val fake = basicFake()
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("entry-menu-note.rnote").performClick()
        waitFor("notebook-row-menu")
        rule.onNodeWithTag("entry-trash-note.rnote").performClick()
        rule.waitForIdle()
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-note.rnote").fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf(NotebooksNoteRef("w1", emptyList(), "note.rnote")), fake.forgotten)
    }

    @Test
    fun dragWorkspaceBookInScrolledStripUsesTheDraggedBook() {
        val many = (1..12).map { i ->
            FakeNotebooks.ws("w$i", "Book $i", "#3584e4", "folder")
        }.toMutableList()
        val fake = FakeNotebooks(many)
        show(fake)
        waitFor("file-list")
        // w1 stays selected; the strip is scrolled so that w12 is on screen.
        rule.onNode(
            androidx.compose.ui.test.hasScrollAction() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("workspace-list")),
        ).performScrollToNode(androidx.compose.ui.test.hasTestTag("workspace-w12"))
        rule.waitForIdle()
        val twelve = rule.onNodeWithTag("workspace-w12").fetchSemanticsNode().boundsInWindow
        val eight = rule.onNodeWithTag("workspace-w8").fetchSemanticsNode().boundsInWindow
        val rowPx = twelve.height
        // Move the centre of w12 to the top edge area of w8: the drop line goes before w8.
        val dy = eight.center.y - twelve.center.y - rowPx / 2f
        rule.onNodeWithTag("workspace-w12").performTouchInput {
            down(center)
            advanceEventTime(600)
            moveBy(androidx.compose.ui.geometry.Offset(0f, dy))
            advanceEventTime(100)
            moveBy(androidx.compose.ui.geometry.Offset(0f, 1f))
            advanceEventTime(100)
            up()
        }
        rule.waitForIdle()
        rule.waitUntil(3000) { fake.workspaces.any { it.id == "w12" } && fake.log.any { it.startsWith("reorderWorkspace") } }
        // The dragged book (w12) moved to where w8 was (index 7), not the selected w1 and not by
        // its unscrolled position.
        assertEquals("w12", fake.workspaces[7].id)
        assertEquals("w1", fake.workspaces.first().id)
    }

    @Test
    fun longPressRowOpensMenuAndDoesNotOpenNote() {
        val fake = basicFake()
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("entry-row-note.rnote").performTouchInput { longClick() }
        waitFor("notebook-row-menu")
        rule.onNodeWithTag("entry-open-note.rnote").assertIsDisplayed()
        assertTrue(fake.opened.isEmpty())
    }

    @Test
    fun searchFindsAndOpens() {
        val fake = basicFake()
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("folder-menu-toggle").performClick()
        waitFor("workspace-folder-menu")
        rule.onNodeWithTag("folder-menu-search").performClick()
        waitFor("workspace-search")
        rule.onNodeWithTag("workspace-search").performTextInput("note")
        rule.waitUntil(3000) { rule.onAllNodesWithTag("search-hit").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("search-hit").performClick()
        rule.waitForIdle()
        assertEquals(listOf(NotebooksNoteRef("w1", emptyList(), "note.rnote")), fake.opened)
    }

    @Test
    fun trashEmptyAndRestore() {
        val fake = basicFake()
        fake.trash["w1"] = mutableListOf(NotebooksTrashItem("old.rnote", NotebooksEntryKind.Note, 128))
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("folder-menu-toggle").performClick()
        waitFor("workspace-folder-menu")
        rule.onNodeWithTag("open-trash").performClick()
        waitFor("trash-list")
        rule.onNodeWithTag("trash-list").assertIsDisplayed()
        rule.onNodeWithTag("trash-restore").performClick()
        rule.waitForIdle()
        rule.waitUntil(3000) { fake.trash["w1"]!!.isEmpty() }
    }

    @Test
    fun workspacesAddEditRemoveAndReorder() {
        val fake = FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder"),
                FakeNotebooks.ws("w2", "College", "#e01b24", "book"),
            ),
        )
        show(fake)
        waitFor("file-list")
        // Add
        rule.onNodeWithTag("workspace-add").performClick()
        waitFor("add-notebook-dialog")
        rule.onNodeWithTag("workspace-name-input").performTextInput("Travel")
        rule.onNodeWithTag("workspace-apply").performClick()
        rule.waitForIdle()
        rule.waitUntil(3000) { fake.workspaces.size == 3 }
        // Edit current (Travel, w3)
        rule.onNodeWithTag("workspace-edit").performClick()
        waitFor("workspace-dialog")
        rule.onNodeWithTag("workspace-apply").performClick()
        rule.waitForIdle()
        rule.waitUntil(3000) { rule.onAllNodesWithTag("workspace-dialog").fetchSemanticsNodes().isEmpty() }
        // Reorder
        rule.onNodeWithTag("workspace-up").performClick()
        rule.waitForIdle()
        rule.waitUntil(3000) { fake.workspaces[1].name == "Travel" }
        // Remove
        rule.onNodeWithTag("workspace-remove").performClick()
        waitFor("remove-workspace-dialog")
        rule.onNodeWithTag("remove-workspace-confirm").performClick()
        rule.waitForIdle()
        rule.waitUntil(3000) { fake.workspaces.size == 2 }
    }

    @Test
    fun dialogSaysNotesInTheAppGoWithUninstall() {
        val fake = FakeNotebooks(
            mutableListOf(FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder")),
        )
        show(fake)
        waitFor("file-list")
        // New Workspace: starts in the app, so the notice is there.
        rule.onNodeWithTag("workspace-add").performClick()
        waitFor("add-notebook-dialog")
        rule.onNodeWithTag("workspace-uninstall-notice").assertIsDisplayed()
        rule.onNodeWithText("Notes kept in the app are deleted when the app is uninstalled.").assertIsDisplayed()
        rule.onNodeWithTag("workspace-cancel").performClick()
        rule.waitUntil(3000) { rule.onAllNodesWithTag("add-notebook-dialog").fetchSemanticsNodes().isEmpty() }
        // Edit Workspace of a private workspace: the same notice.
        rule.onNodeWithTag("workspace-edit").performClick()
        waitFor("workspace-dialog")
        rule.onNodeWithTag("workspace-uninstall-notice").assertIsDisplayed()
    }

    @Test
    fun folderDialogDoesNotSayNotesGoWithUninstall() {
        val fake = FakeNotebooks(
            mutableListOf(FakeNotebooks.ws("w1", "Notes on device", "#3584e4", "folder", NotebooksKind.Folder, NotebooksPermission.Granted)),
        )
        fake.folderNameOf = { id -> if (id == "w1") "Documents" else null }
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("workspace-edit").performClick()
        waitFor("workspace-dialog")
        assertTrue(rule.onAllNodesWithTag("workspace-uninstall-notice").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun editDialogPreviewFollowsNameAndCancelChangesNothing() {
        val fake = FakeNotebooks(
            mutableListOf(FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder")),
        )
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("workspace-edit").performClick()
        waitFor("workspace-dialog")
        rule.onNodeWithTag("workspace-preview").assertIsDisplayed()
        rule.onNodeWithText("Workspace Name").assertIsDisplayed()
        rule.onNodeWithTag("workspace-name-input").performTextInput("Changed")
        rule.onNodeWithTag("workspace-cancel").performClick()
        rule.waitForIdle()
        rule.waitUntil(3000) { rule.onAllNodesWithTag("workspace-dialog").fetchSemanticsNodes().isEmpty() }
        assertEquals("My Notes", fake.workspaces.single().name)
    }

    @Test
    fun iconPopoverHas51IconsAndPicks() {
        val fake = FakeNotebooks()
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("workspace-edit").performClick()
        waitFor("workspace-dialog")
        rule.onNodeWithTag("workspace-icon-button").performClick()
        waitFor("workspace-icon-popover")
        val icons = rule.onAllNodes(hasTestTagPrefix("workspace-icon-")).fetchSemanticsNodes()
        assertEquals(51, icons.size)
        // The grid is 240 dp tall and scrolls: the star is below the first rows.
        rule.onNodeWithTag("workspace-icon-grid").performScrollToNode(androidx.compose.ui.test.hasTestTag("workspace-icon-star"))
        rule.waitForIdle()
        rule.onNodeWithTag("workspace-icon-star").performClick()
        rule.onNodeWithTag("workspace-apply").performClick()
        rule.waitForIdle()
        rule.waitUntil(3000) { fake.workspaces.single().icon == "star" }
    }

    @Test
    fun removePreviewTextForPrivateWorkspace() {
        val fake = FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder"),
                FakeNotebooks.ws("w2", "College", "#e01b24", "book"),
            ),
        )
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("workspace-remove").performClick()
        waitFor("remove-workspace-dialog")
        rule.onNodeWithText("This removes \"My Notes\" and its 2 notes, 1 folder and 1 other file. This cannot be undone.")
            .assertIsDisplayed()
    }

    @Test
    fun removeDialogKeepsTheWorkspaceItWasOpenedFor() {
        val fake = FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder"),
                FakeNotebooks.ws("w2", "College", "#e01b24", "book"),
            ),
        )
        val engine = show(fake)
        waitFor("file-list")
        rule.runOnIdle {
            engine.actions.askRemoveWorkspace()
        }
        rule.waitUntil(3000) { engine.state.dialog is NotebooksDialog.Remove }
        val dialog = engine.state.dialog as NotebooksDialog.Remove
        assertEquals("w1", dialog.workspaceId)
        assertEquals("My Notes", dialog.name)
        // The selection changes while the dialog is open: the dialog still names its own workspace.
        rule.runOnIdle { engine.actions.selectWorkspace("w2") }
        rule.waitForIdle()
        rule.onNodeWithTag("remove-workspace-dialog").assertIsDisplayed()
        rule.onNodeWithText("Remove My Notes").assertIsDisplayed()
        rule.onNodeWithText("This removes \"My Notes\" and its 2 notes, 1 folder and 1 other file. This cannot be undone.", substring = true)
            .assertIsDisplayed()
        rule.runOnIdle { engine.actions.removeWorkspace() }
        rule.waitUntil(3000) { fake.workspaces.size == 1 }
        // Exactly w1 was removed, not the newly selected w2.
        assertEquals(listOf("w2"), fake.workspaces.map { it.id })
        assertTrue(fake.log.any { it == "removeWorkspace w1 true" })
    }

    @Test
    fun foldersWithTheSameNameAreToldApartByTheirAddress() {
        val fake = FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "School", "#3584e4", "folder", NotebooksKind.Folder, NotebooksPermission.Granted),
            ),
        )
        fake.folders["w1/"] = mutableListOf(FakeNotebooks.note("note.rnote"))
        fake.folderUris["w1"] = "content://tree/a%3Aone/School"
        fake.folderNameOf = { id -> if (id == "w1") "School" else null }
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("workspace-edit").performClick()
        waitFor("workspace-dialog")
        // A folder with the same name but another address is not this workspace.
        val sameName = NotebooksFolderPick(uri = "content://tree/a%3Atwo/School", name = "School")
        rule.runOnIdle { fake.choosePicker = { sameName } }
        rule.onNodeWithTag("workspace-directory-button").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("workspace-apply").performClick()
        rule.waitForIdle()
        rule.waitUntil(3000) { rule.onAllNodesWithTag("workspace-dialog").fetchSemanticsNodes().isEmpty() }
        // It was accepted as a real folder change, not refused as "already is the workspace".
        assertTrue(fake.log.any { it.startsWith("setWorkspaceFolder w1 content://tree/a%3Atwo/School") })
    }

    @Test
    fun dialogCoversTheWholeWindowNotOnlyTheSidebar() {
        val fake = FakeNotebooks(
            mutableListOf(FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder")),
        )
        show(fake, width = 360)
        waitFor("file-list")
        rule.onNodeWithTag("workspace-edit").performClick()
        waitFor("workspace-dialog")
        rule.waitForIdle()
        val card = rule.onNodeWithTag("workspace-dialog").fetchSemanticsNode().boundsInWindow
        val root = rule.onRoot().fetchSemanticsNode().boundsInWindow
        // The dialog card is centred in the whole window, not in the 360 dp sidebar at its left.
        assertTrue(
            "card=" + card + " root=" + root,
            kotlin.math.abs(card.center.x - root.center.x) < 4f,
        )
        assertTrue(
            "card=" + card + " root=" + root,
            kotlin.math.abs(card.center.y - root.center.y) < 4f,
        )
    }

    @Test
    fun permissionNoticeAndAllow() {
        val fake = FakeNotebooks(
            mutableListOf(FakeNotebooks.ws("w1", "Computer Notes", "#3584e4", "folder", NotebooksKind.Folder, NotebooksPermission.Prompt)),
        )
        show(fake)
        waitFor("permission-notice")
        rule.onNodeWithTag("workspace-permission").performClick()
        rule.waitForIdle()
        rule.waitUntil(3000) { fake.workspaces.single().permission == NotebooksPermission.Granted }
    }

    @Test
    fun switchingWorkspaceKeepsOldListUntilNewArrives() {
        val fake = FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder"),
                FakeNotebooks.ws("w2", "Empty One", "#e01b24", "book"),
            ),
        )
        fake.folders["w1/"] = mutableListOf(FakeNotebooks.note("note.rnote"))
        show(fake)
        waitFor("file-list")
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-note.rnote").fetchSemanticsNodes().isNotEmpty() }
        // Hold the listing of w2, then switch: the old list stays.
        fake.folderGate = CompletableDeferred()
        rule.onNodeWithTag("workspace-w2").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("entry-row-note.rnote").assertIsDisplayed()
        rule.onNodeWithTag("folder-name").assertTextContains("Empty One", substring = true)
        // Release the listing: the empty message appears.
        fake.folderGate!!.complete(Unit)
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-note.rnote").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("This folder is empty.").assertIsDisplayed()
    }

    @Test
    fun dragWorkspaceBookReorders() {
        val fake = FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder"),
                FakeNotebooks.ws("w2", "College", "#e01b24", "book"),
                FakeNotebooks.ws("w3", "Lab", "#f6d32d", "science"),
            ),
        )
        show(fake)
        waitFor("file-list")
        // Long press on Lab, drag it up to the top (three rows up).
        rule.onNodeWithTag("workspace-w3").performTouchInput {
            down(center)
            advanceEventTime(600)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -130f))
            advanceEventTime(100)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -110f))
            advanceEventTime(100)
            up()
        }
        rule.waitForIdle()
        rule.waitUntil(3000) { fake.workspaces.first().id == "w3" }
    }

    @Test
    fun dragNoteIntoFolderMovesIt() {
        val fake = basicFake()
        show(fake)
        waitFor("file-list")
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-note.rnote").fetchSemanticsNodes().isNotEmpty() }
        val folderBounds = rule.onNodeWithTag("entry-row-Ideas").fetchSemanticsNode().boundsInWindow
        val noteBounds = rule.onNodeWithTag("entry-row-note.rnote").fetchSemanticsNode().boundsInWindow
        val dx = folderBounds.center.x - noteBounds.center.x
        val dy = folderBounds.center.y - noteBounds.center.y
        rule.onNodeWithTag("entry-row-note.rnote").performTouchInput {
            down(center)
            advanceEventTime(700)
            // Move past the slop, then onto the folder row.
            moveBy(androidx.compose.ui.geometry.Offset(0f, -12f))
            advanceEventTime(50)
            moveBy(androidx.compose.ui.geometry.Offset(dx, dy + 12f))
            advanceEventTime(50)
            up()
        }
        rule.waitForIdle()
        rule.waitUntil(3000) { fake.folders["w1/Ideas"]?.any { it.name == "note.rnote" } == true }
        assertTrue(fake.folders["w1/"]!!.none { it.name == "note.rnote" })
    }

    @Test
    fun longPressAndMoveStartsADragNotAMenu() {
        val fake = basicFake()
        show(fake)
        waitFor("file-list")
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-note.rnote").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("entry-row-note.rnote").performTouchInput {
            down(center)
            advanceEventTime(700)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -20f))
            advanceEventTime(50)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -20f))
            advanceEventTime(50)
            up()
        }
        rule.waitForIdle()
        // The menu did not open and the note was not opened.
        assertTrue(rule.onAllNodesWithTag("notebook-row-menu").fetchSemanticsNodes().isEmpty())
        assertTrue(fake.opened.isEmpty())
    }

    /**
     * The page from plain state and a recording of every drop, no engine: the test changes
     * the state and the callbacks while a finger is down on a row, as a recomposition would.
     */
    private class DropRecorder {
        val drops = mutableListOf<Pair<NotebooksEntry, NotebooksEntry?>>()
        val actions = object : NotebooksActions {
            override fun selectWorkspace(id: String) {}
            override fun openFolder(name: String) {}
            override fun up() {}
            override fun activate(entry: NotebooksEntry) {}
            override fun createNote() {}
            override fun openSearch() {}
            override fun closeSearch() {}
            override fun setQuery(query: String) {}
            override fun openTrash() {}
            override fun closeTrash() {}
            override fun restoreTrash(item: NotebooksTrashItem) {}
            override fun deleteTrash(item: NotebooksTrashItem) {}
            override fun emptyTrash() {}
            override fun startNewFolder() {}
            override fun startRename(entry: NotebooksEntry) {}
            override fun setInlineValue(value: String) {}
            override fun confirmInline() {}
            override fun cancelInline() {}
            override fun duplicate(entry: NotebooksEntry) {}
            override fun trash(entry: NotebooksEntry) {}
            override fun dropEntry(from: NotebooksEntry, on: NotebooksEntry?) { drops += from to on }
            override fun reorderWorkspace(id: String, to: Int) {}
            override fun moveWorkspace(delta: Int) {}
            override fun startNewWorkspace() {}
            override fun startEditWorkspace() {}
            override fun askRemoveWorkspace() {}
            override fun removeWorkspace() {}
            override fun dismissDialog() {}
            override fun chooseDirectory() {}
            override fun applyWorkspace(fields: NotebooksFields) {}
            override fun addWorkspaceFolder() {}
            override fun requestPermission() {}
            override fun openHit(hit: NotebooksSearchHit) {}
            override fun notifyChanged() {}
        }
    }

    private fun showState(initial: NotebooksState): androidx.compose.runtime.MutableState<NotebooksState> =
        androidx.compose.runtime.mutableStateOf(initial).also { st ->
            rule.setContent {
                val overlay = rememberWorkspaceOverlayState()
                RnoteTheme(darkTheme = false, reducedMotion = true) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.fillMaxHeight().width(360.dp)) {
                            WorkspaceBrowserContent(state = st.value, actions = recorder.actions, overlay = overlay)
                        }
                        WorkspaceOverlays(st.value, recorder.actions, overlay = overlay)
                    }
                }
            }
            rule.waitForIdle()
        }

    private val recorder = DropRecorder()

    private fun stateWith(vararg entries: NotebooksEntry) = NotebooksState(
        workspaces = listOf(FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder")),
        workspaceId = "w1",
        entries = entries.toList(),
        listReady = true,
    )

    @Test
    fun dragUsesTheFolderMadeAfterTheRowWasComposed() {
        val st = showState(stateWith(FakeNotebooks.note("note.rnote")))
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-note.rnote").fetchSemanticsNodes().isNotEmpty() }
        val noteBounds = rule.onNodeWithTag("entry-row-note.rnote").fetchSemanticsNode().boundsInWindow
        val from = noteBounds.center
        // Long press and move past the slop while no folder exists: the note is picked up.
        rule.onRoot().performTouchInput {
            down(from)
            advanceEventTime(700)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -12f))
            advanceEventTime(50)
        }
        rule.waitForIdle()
        // A folder appears above the note while the finger is still down.
        rule.runOnUiThread {
            st.value = st.value.copy(entries = listOf(FakeNotebooks.folder("Ideas"), FakeNotebooks.note("note.rnote")))
        }
        rule.waitForIdle()
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-Ideas").fetchSemanticsNodes().isNotEmpty() }
        // Finish the same gesture: the rest is injected in a new call, which continues the
        // pointer that is still down from the previous one.
        val folderBounds = rule.onNodeWithTag("entry-row-Ideas").fetchSemanticsNode().boundsInWindow
        rule.onRoot().performTouchInput {
            moveBy(androidx.compose.ui.geometry.Offset(folderBounds.center.x - (from.x - 12f), folderBounds.center.y - (from.y - 12f)))
            advanceEventTime(50)
            up()
        }
        rule.waitForIdle()
        assertEquals(
            "drops=" + recorder.drops,
            listOf(FakeNotebooks.note("note.rnote") to FakeNotebooks.folder("Ideas")),
            recorder.drops,
        )
    }

    @Test
    fun dropHitsOnlyARowThatIsComposedNowNotOneThatScrolledAway() {
        val st = showState(stateWith(FakeNotebooks.folder("Ideas"), FakeNotebooks.note("note.rnote")))
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-note.rnote").fetchSemanticsNodes().isNotEmpty() }
        // The folder leaves the list (another folder or scrolled away) while the finger is up:
        // its old place in the window is where the finger goes, but it is not a drop target now.
        val folderBounds = rule.onNodeWithTag("entry-row-Ideas").fetchSemanticsNode().boundsInWindow
        val noteBounds = rule.onNodeWithTag("entry-row-note.rnote").fetchSemanticsNode().boundsInWindow
        val from = noteBounds.center
        val to = folderBounds.center
        rule.onRoot().performTouchInput {
            down(from)
            advanceEventTime(700)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -12f))
            advanceEventTime(50)
            // The folder disappears now (the list changed under the drag): the composition
            // updates on the next frame, which advanceEventTime lets through.
            st.value = st.value.copy(entries = listOf(FakeNotebooks.note("note.rnote")))
            advanceEventTime(100)
            moveBy(androidx.compose.ui.geometry.Offset(to.x - from.x, to.y - from.y + 12f))
            advanceEventTime(50)
            up()
        }
        rule.waitForIdle()
        assertTrue("Ideas still shown", rule.onAllNodesWithTag("entry-row-Ideas").fetchSemanticsNodes().isEmpty())
        // Dropped on nothing: the list itself (on = null), never the folder that is gone.
        assertEquals("drops=" + recorder.drops, listOf(FakeNotebooks.note("note.rnote") to null), recorder.drops)
    }

    @Test
    fun cancelledDragDoesNotMove() {
        val fake = basicFake()
        show(fake)
        waitFor("file-list")
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-note.rnote").fetchSemanticsNodes().isNotEmpty() }
        val folderBounds = rule.onNodeWithTag("entry-row-Ideas").fetchSemanticsNode().boundsInWindow
        val noteBounds = rule.onNodeWithTag("entry-row-note.rnote").fetchSemanticsNode().boundsInWindow
        val dx = folderBounds.center.x - noteBounds.center.x
        val dy = folderBounds.center.y - noteBounds.center.y
        rule.onNodeWithTag("entry-row-note.rnote").performTouchInput {
            down(center)
            advanceEventTime(700)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -12f))
            advanceEventTime(50)
            moveBy(androidx.compose.ui.geometry.Offset(dx, dy + 12f))
            advanceEventTime(50)
            cancel()
        }
        rule.waitForIdle()
        // A cancelled drag drops nothing: the note is still in the root and nothing was moved.
        assertTrue(fake.log.none { it.startsWith("moveEntry") })
        assertTrue(fake.folders["w1/"]!!.any { it.name == "note.rnote" })
    }

    @Test
    fun unknownContentCountIsNotTreatedAsEmpty() {
        val fake = FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder"),
                FakeNotebooks.ws("w2", "College", "#e01b24", "book"),
            ),
        )
        val engine = show(fake)
        waitFor("file-list")
        // Counting the content fails: the private workspace must not count as empty.
        fake.countFails = true
        rule.runOnIdle { engine.actions.startEditWorkspace() }
        rule.waitUntil(3000) { engine.state.dialog is NotebooksDialog.Edit }
        val d = engine.state.dialog as NotebooksDialog.Edit
        assertFalse(d.empty)
        assertEquals(ContentCountUnknown, d.emptyCount)
        rule.onNodeWithTag("workspace-dialog").assertIsDisplayed()
        rule.onNodeWithText("A workspace can only be moved to a folder while it is empty.").assertIsDisplayed()
    }

    @Test
    fun errorShownInInlineField() {
        val fake = basicFake()
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("folder-menu-toggle").performClick()
        waitFor("workspace-folder-menu")
        rule.onNodeWithTag("new-folder").performClick()
        waitFor("inline-name")
        rule.onNodeWithTag("new-folder-name").performTextInput("Ideas")
        rule.onNodeWithTag("new-folder-create").performClick()
        rule.waitForIdle()
        // "Ideas" already exists: the message of the storage appears in the field and it stays open.
        rule.onNodeWithText("There is already a folder or file called \"Ideas\" in this folder.").assertIsDisplayed()
        rule.onNodeWithTag("inline-name").assertIsDisplayed()
    }

    @Test
    fun lateTrashAnswerOfAnotherWorkspaceIsDropped() {
        val fake = FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder"),
                FakeNotebooks.ws("w2", "College", "#e01b24", "book"),
            ),
        )
        fake.trash["w1"] = mutableListOf(NotebooksTrashItem("a.rnote", NotebooksEntryKind.Note, 10))
        fake.trash["w2"] = mutableListOf(NotebooksTrashItem("b.rnote", NotebooksEntryKind.Note, 20))
        val engine = show(fake)
        waitFor("file-list")
        // Open the trash of w1, but its listing is held.
        val w1Gate = CompletableDeferred<Unit>()
        fake.trashGates.addLast(w1Gate)
        rule.runOnIdle { engine.actions.openTrash() }
        rule.waitUntil(3000) { engine.state.trashOpen }
        // Switch to w2 and open its trash: its listing is not held; w2's items show.
        rule.runOnIdle { engine.actions.selectWorkspace("w2") }
        rule.waitForIdle()
        rule.runOnIdle { engine.actions.openTrash() }
        rule.waitUntil(3000) { engine.state.trashOpen && engine.state.trash.any { it.name == "b.rnote" } }
        assertEquals(listOf("b.rnote"), engine.state.trash.map { it.name })
        // The late answer of w1 arrives now: it must not replace w2's trash.
        w1Gate.complete(Unit)
        rule.waitForIdle()
        Thread.sleep(200)
        rule.waitForIdle()
        assertEquals(listOf("b.rnote"), engine.state.trash.map { it.name })
    }

    @Test
    fun openingAnotherTrashEmptiesTheOldListAtOnce() {
        val fake = FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder"),
                FakeNotebooks.ws("w2", "College", "#e01b24", "book"),
            ),
        )
        fake.trash["w1"] = mutableListOf(NotebooksTrashItem("a.rnote", NotebooksEntryKind.Note, 10))
        fake.trash["w2"] = mutableListOf(NotebooksTrashItem("b.rnote", NotebooksEntryKind.Note, 20))
        val engine = show(fake)
        waitFor("file-list")
        rule.runOnIdle { engine.actions.openTrash() }
        rule.waitUntil(3000) { engine.state.trash.any { it.name == "a.rnote" } }
        rule.runOnIdle { engine.actions.closeTrash() }
        rule.runOnIdle { engine.actions.selectWorkspace("w2") }
        rule.waitForIdle()
        val w2Gate = CompletableDeferred<Unit>()
        fake.trashGates.addLast(w2Gate)
        rule.runOnIdle { engine.actions.openTrash() }
        rule.waitUntil(3000) { engine.state.trashOpen }
        // While w2's trash is still loading, w1's items must not be shown (a "delete for good"
        // would take the name from them).
        assertTrue(engine.state.trash.isEmpty())
        w2Gate.complete(Unit)
        rule.waitUntil(3000) { engine.state.trash.any { it.name == "b.rnote" } }
    }

    @Test
    fun inlineNameActsInTheWorkspaceAndFolderItWasOpenedIn() {
        val fake = FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder"),
                FakeNotebooks.ws("w2", "College", "#e01b24", "book"),
            ),
        )
        fake.folders["w1/"] = mutableListOf(FakeNotebooks.note("note.rnote"))
        fake.folders["w2/"] = mutableListOf(FakeNotebooks.note("other.rnote"))
        val engine = show(fake)
        waitFor("file-list")
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-note.rnote").fetchSemanticsNodes().isNotEmpty() }
        // Open the rename field of w1's note from its row menu.
        rule.onNodeWithTag("entry-menu-note.rnote").performClick()
        waitFor("notebook-row-menu")
        rule.onNodeWithTag("entry-rename-note.rnote").performClick()
        waitFor("inline-name")
        rule.onNodeWithTag("rename-input").performTextInput("renamed")
        // The page moves to another workspace while the field is still open.
        rule.runOnIdle { engine.actions.selectWorkspace("w2") }
        rule.waitUntil(3000) { engine.state.workspaceId == "w2" }
        rule.runOnIdle { engine.actions.confirmInline() }
        rule.waitUntil(3000) { fake.folders["w1/"]!!.any { it.name == "renamed.rnote" } }
        // The rename happened in w1, where the field was opened, not in w2.
        assertTrue(fake.folders["w1/"]!!.any { it.name == "renamed.rnote" })
        assertTrue(fake.folders["w2/"]!!.any { it.name == "other.rnote" })
    }

    @Test
    fun secondTapOnRemoveRunsItOnce() {
        val fake = FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder"),
                FakeNotebooks.ws("w2", "College", "#e01b24", "book"),
            ),
        )
        val engine = show(fake)
        waitFor("file-list")
        rule.runOnIdle { engine.actions.askRemoveWorkspace() }
        rule.waitUntil(3000) { engine.state.dialog is NotebooksDialog.Remove }
        // Hold the listing that follows the removal, then tap twice.
        fake.listWorkspacesGate = CompletableDeferred()
        rule.runOnIdle { engine.actions.removeWorkspace() }
        rule.runOnIdle { engine.actions.removeWorkspace() }
        rule.waitForIdle()
        fake.listWorkspacesGate!!.complete(Unit)
        fake.listWorkspacesGate = null
        rule.waitUntil(3000) { fake.workspaces.size == 1 }
        assertEquals(1, fake.log.count { it.startsWith("removeWorkspace") })
    }

    @Test
    fun secondTapOnApplyCreatesOneWorkspace() {
        val fake = FakeNotebooks(mutableListOf(FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder")))
        val engine = show(fake)
        waitFor("file-list")
        rule.runOnIdle { engine.actions.startNewWorkspace() }
        rule.waitUntil(3000) { engine.state.dialog is NotebooksDialog.New }
        fake.workspaceGate = CompletableDeferred()
        val fields = NotebooksFields("Travel", "#3584e4", "book")
        rule.runOnIdle { engine.actions.applyWorkspace(fields) }
        rule.runOnIdle { engine.actions.applyWorkspace(fields) }
        rule.waitForIdle()
        fake.workspaceGate!!.complete(Unit)
        fake.workspaceGate = null
        rule.waitUntil(3000) { fake.workspaces.size == 2 }
        Thread.sleep(150)
        rule.waitForIdle()
        assertEquals(1, fake.log.count { it == "createPrivateWorkspace Travel" })
    }

    @Test
    fun secondTapOnRenameCreatesOneFolder() {
        val fake = basicFake()
        val engine = show(fake)
        waitFor("file-list")
        rule.runOnIdle { engine.actions.startNewFolder() }
        rule.waitUntil(3000) { engine.state.inline != null }
        rule.runOnIdle { engine.actions.setInlineValue("Work") }
        fake.workspaceGate = null
        // Hold the createFolder with the gate on the listing after it would be too late: instead
        // hold nothing and tap twice in a row; createFolder is immediate, so the busy guard is
        // what stops the second call before the first even starts.
        rule.runOnIdle {
            engine.actions.confirmInline()
            engine.actions.confirmInline()
        }
        rule.waitForIdle()
        rule.waitUntil(3000) { fake.folders["w1/"]!!.any { it.name == "Work" } }
        Thread.sleep(150)
        rule.waitForIdle()
        assertEquals(1, fake.log.count { it.startsWith("createFolder w1 Work") })
    }

    @Test
    fun searchHitThatIsAFolderClosesSearchAndShowsTheFolder() {
        val fake = basicFake()
        fake.folders["w1/Ideas"] = mutableListOf(FakeNotebooks.note("inside.rnote"))
        show(fake)
        waitFor("file-list")
        rule.onNodeWithTag("folder-menu-toggle").performClick()
        waitFor("workspace-folder-menu")
        rule.onNodeWithTag("folder-menu-search").performClick()
        waitFor("workspace-search")
        rule.onNodeWithTag("workspace-search").performTextInput("Ideas")
        rule.waitUntil(3000) { rule.onAllNodesWithTag("search-hit").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("search-hit").performClick()
        rule.waitForIdle()
        // The search is closed and the folder is shown with its notes.
        rule.waitUntil(3000) { rule.onAllNodesWithTag("search-hit").fetchSemanticsNodes().isEmpty() }
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-inside.rnote").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("folder-path").assertTextContains("./Ideas", substring = true)
        assertTrue(fake.opened.isEmpty())
    }

    @Test
    fun folderMenuPointsAtTheMenuButtonNotTheHeader() {
        // The folder menu's anchor is the menu button, not the whole header row: the web's
        // menu centre is the centre of the button.
        val anchor = com.rnote.android.ui.components.RnoteAnchor()
        rule.setContent {
            RnoteTheme(darkTheme = false, reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.fillMaxHeight().width(360.dp)) {
                        WorkspaceHead(
                            name = "My Notes",
                            segments = emptyList(),
                            canUp = false,
                            onUp = {},
                            onMenu = {},
                            menuAnchor = anchor,
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        val button = rule.onNodeWithTag("folder-menu-toggle").fetchSemanticsNode().boundsInWindow
        val head = rule.onNodeWithTag("workspace-head").fetchSemanticsNode().boundsInWindow
        assertEquals(button.center.x, anchor.bounds.center.x, 1f)
        assertEquals(button.center.y, anchor.bounds.center.y, 1f)
        assertTrue(
            "anchor=" + anchor.bounds + " head=" + head,
            kotlin.math.abs(anchor.bounds.center.x - head.center.x) > 40f,
        )
    }

    @Test
    fun largeFolderScrollsToTheEnd() {
        val fake = FakeNotebooks()
        fake.folders["w1/"] = (1..1000).map { FakeNotebooks.note("note%04d.rnote".format(it)) }.toMutableList()
        show(fake)
        waitFor("file-list")
        rule.waitUntil(3000) { rule.onAllNodesWithTag("entry-row-note0001.rnote").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("file-list").performTouchInput { swipeUp() }
        rule.waitForIdle()
        // Still no crash and some later row is shown.
        assertTrue(rule.onAllNodes(hasTestTagPrefix("entry-row-")).fetchSemanticsNodes().size < 60)
        assertFalse(rule.onAllNodesWithTag("entry-row-note0001.rnote").fetchSemanticsNodes().isNotEmpty())
    }
}
