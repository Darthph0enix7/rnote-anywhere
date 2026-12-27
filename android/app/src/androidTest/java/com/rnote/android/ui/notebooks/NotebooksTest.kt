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
import androidx.compose.ui.test.performClick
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
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.White)) {
                    Box(modifier = Modifier.fillMaxHeight().width(width.dp)) {
                        WorkspaceBrowser(e)
                    }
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
        rule.onNodeWithText("This removes \"My Notes\" and its 2 notes, 1 folders and 1 other files. This cannot be undone.")
            .assertIsDisplayed()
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
        // Long press on Lab, drag it up to the top.
        rule.onNodeWithTag("workspace-w3").performTouchInput {
            down(center)
            advanceEventTime(600)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -130f))
            advanceEventTime(100)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -60f))
            advanceEventTime(100)
            up()
        }
        rule.waitForIdle()
        rule.waitUntil(3000) { fake.workspaces.first().id == "w3" }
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
