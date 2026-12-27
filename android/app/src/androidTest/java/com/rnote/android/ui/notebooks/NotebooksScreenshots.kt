package com.rnote.android.ui.notebooks

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteTheme
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pictures of the Workspace page and of everything it opens: the sidebar, the folder menu, the
 * row menu, renaming, the New, Edit and Remove dialogs, the icon popover, the trash, search,
 * an empty folder and a folder without permission; in the light and dark theme, as a 360 dp
 * sidebar (a phone) and as a 340 dp sidebar in a tablet window.
 *
 * The pictures are taken with `uiAutomation.takeScreenshot()` (not `captureToImage`, which
 * leaves out popups and menus) and written to the app's external files directory, which
 * `tools/android/test.sh` copies to `engine/target/check/android-<test>/`.
 */
@RunWith(AndroidJUnit4::class)
class NotebooksScreenshots {
    @get:Rule
    val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun save(name: String, bitmap: Bitmap) {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null) ?: return
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show(dark: Boolean, sidebarDp: Int, fake: FakeNotebooks) {
        rule.setContent {
            val scope = rememberCoroutineScope()
            val e = remember { NotebooksEngine(fake, scope, store = fake) }
            val overlay = rememberWorkspaceOverlayState()
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                val colors = LocalRnoteColors.current
                Box(modifier = Modifier.fillMaxSize().background(colors.appBg).testTag("shot-root")) {
                    Box(modifier = Modifier.fillMaxHeight().width(sidebarDp.dp)) {
                        WorkspaceBrowser(e, overlay = overlay)
                    }
                    // The app puts the menus and dialogs above everything, over the whole window.
                    WorkspaceOverlays(e.state, e.actions, overlay = overlay)
                }
            }
        }
        rule.waitForIdle()
    }

    private fun waitFor(tag: String) {
        rule.waitUntil(5000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun openFolderMenu() {
        rule.onNodeWithTag("folder-menu-toggle").performClick()
        waitFor("workspace-folder-menu")
    }

    private fun openRowMenu() {
        rule.onNodeWithTag("entry-menu-note.rnote").performClick()
        waitFor("notebook-row-menu")
    }

    private fun openEditDialog() {
        rule.onNodeWithTag("workspace-edit").performClick()
        waitFor("workspace-dialog")
    }

    private fun fakeFor(screen: String): FakeNotebooks = when (screen) {
        "emptyfolder" -> FakeNotebooks().also { it.folders["w1/"] = mutableListOf() }
        "nopermission" -> FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "Computer Notes", "#3584e4", "folder", NotebooksKind.Folder, NotebooksPermission.Prompt),
            ),
        )
        else -> sampleFake()
    }

    /** The list and its rows are loaded before a picture is taken: an empty page is a wrong picture. */
    private fun waitForList(screen: String) {
        waitFor("file-list")
        if (screen == "emptyfolder") {
            rule.waitUntil(5000) { rule.onAllNodesWithText("This folder is empty.").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(
                "the empty folder message is not shown",
                rule.onAllNodesWithText("This folder is empty.").fetchSemanticsNodes().isNotEmpty(),
            )
        } else if (screen != "nopermission") {
            rule.waitUntil(5000) { rule.onAllNodesWithTag("entry-row-Ideas").fetchSemanticsNodes().isNotEmpty() }
            rule.waitUntil(5000) { rule.onAllNodesWithTag("entry-row-note.rnote").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(
                "the list rows are not shown",
                rule.onAllNodesWithTag("entry-row-Ideas").fetchSemanticsNodes().isNotEmpty() &&
                    rule.onAllNodesWithTag("entry-row-note.rnote").fetchSemanticsNodes().isNotEmpty(),
            )
        }
    }

    private fun capture(screen: String, dark: Boolean, sidebarDp: Int) {
        val fake = fakeFor(screen)
        show(dark, sidebarDp, fake)
        waitForList(screen)
        when (screen) {
            "nopermission" -> waitFor("permission-notice")
            "foldermenu" -> openFolderMenu()
            "rowmenu" -> openRowMenu()
            "renaming" -> {
                openRowMenu()
                rule.onNodeWithTag("entry-rename-note.rnote").performClick()
                waitFor("inline-name")
            }
            "newdialog" -> {
                rule.onNodeWithTag("workspace-add").performClick()
                waitFor("add-notebook-dialog")
            }
            "editdialog" -> openEditDialog()
            "removedialog" -> {
                rule.onNodeWithTag("workspace-remove").performClick()
                waitFor("remove-workspace-dialog")
            }
            "iconpopover" -> {
                openEditDialog()
                rule.onNodeWithTag("workspace-icon-button").performClick()
                waitFor("workspace-icon-popover")
            }
            "trash" -> {
                openFolderMenu()
                rule.onNodeWithTag("open-trash").performClick()
                waitFor("trash-list")
            }
            "search" -> {
                openFolderMenu()
                rule.onNodeWithTag("folder-menu-search").performClick()
                waitFor("workspace-search")
                rule.onNodeWithTag("workspace-search").performTextInput("note")
                rule.waitUntil(5000) { rule.onAllNodesWithTag("search-hit").fetchSemanticsNodes().isNotEmpty() }
                rule.waitForIdle()
            }
        }
        rule.waitForIdle()
        Thread.sleep(150)
        rule.waitForIdle()
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        save("notebooks-" + (if (dark) "dark" else "light") + "-" + sidebarDp + "-" + screen, bitmap)
    }

    private fun sampleFake(): FakeNotebooks {
        val fake = FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder"),
                FakeNotebooks.ws("w2", "College", "#e01b24", "book"),
                FakeNotebooks.ws("w3", "Lab", "#f6d32d", "science"),
                FakeNotebooks.ws("w4", "Travel", "#1a5fb4", "travel"),
            ),
        )
        fake.folders["w1/"] = mutableListOf(
            FakeNotebooks.folder("Ideas"),
            FakeNotebooks.folder("A long folder name about mathematics"),
            FakeNotebooks.note("note.rnote"),
            FakeNotebooks.note("a very long lecture about mathematics 30_ST8_Di_1830.rnote"),
            FakeNotebooks.other("diagram.png"),
        )
        fake.trash["w1"] = mutableListOf(NotebooksTrashItem("old note.rnote", NotebooksEntryKind.Note, 128))
        return fake
    }

    @Test
    fun light_360_sidebar() = capture("sidebar", false, 360)

    @Test
    fun light_360_foldermenu() = capture("foldermenu", false, 360)

    @Test
    fun light_360_rowmenu() = capture("rowmenu", false, 360)

    @Test
    fun light_360_renaming() = capture("renaming", false, 360)

    @Test
    fun light_360_newdialog() = capture("newdialog", false, 360)

    @Test
    fun light_360_editdialog() = capture("editdialog", false, 360)

    @Test
    fun light_360_removedialog() = capture("removedialog", false, 360)

    @Test
    fun light_360_iconpopover() = capture("iconpopover", false, 360)

    @Test
    fun light_360_trash() = capture("trash", false, 360)

    @Test
    fun light_360_search() = capture("search", false, 360)

    @Test
    fun light_360_emptyfolder() = capture("emptyfolder", false, 360)

    @Test
    fun light_360_nopermission() = capture("nopermission", false, 360)

    @Test
    fun light_340_sidebar() = capture("sidebar", false, 340)

    @Test
    fun light_340_foldermenu() = capture("foldermenu", false, 340)

    @Test
    fun light_340_rowmenu() = capture("rowmenu", false, 340)

    @Test
    fun light_340_renaming() = capture("renaming", false, 340)

    @Test
    fun light_340_newdialog() = capture("newdialog", false, 340)

    @Test
    fun light_340_editdialog() = capture("editdialog", false, 340)

    @Test
    fun light_340_removedialog() = capture("removedialog", false, 340)

    @Test
    fun light_340_iconpopover() = capture("iconpopover", false, 340)

    @Test
    fun light_340_trash() = capture("trash", false, 340)

    @Test
    fun light_340_search() = capture("search", false, 340)

    @Test
    fun light_340_emptyfolder() = capture("emptyfolder", false, 340)

    @Test
    fun light_340_nopermission() = capture("nopermission", false, 340)

    @Test
    fun dark_360_sidebar() = capture("sidebar", true, 360)

    @Test
    fun dark_360_foldermenu() = capture("foldermenu", true, 360)

    @Test
    fun dark_360_rowmenu() = capture("rowmenu", true, 360)

    @Test
    fun dark_360_renaming() = capture("renaming", true, 360)

    @Test
    fun dark_360_newdialog() = capture("newdialog", true, 360)

    @Test
    fun dark_360_editdialog() = capture("editdialog", true, 360)

    @Test
    fun dark_360_removedialog() = capture("removedialog", true, 360)

    @Test
    fun dark_360_iconpopover() = capture("iconpopover", true, 360)

    @Test
    fun dark_360_trash() = capture("trash", true, 360)

    @Test
    fun dark_360_search() = capture("search", true, 360)

    @Test
    fun dark_360_emptyfolder() = capture("emptyfolder", true, 360)

    @Test
    fun dark_360_nopermission() = capture("nopermission", true, 360)

    @Test
    fun dark_340_sidebar() = capture("sidebar", true, 340)

    @Test
    fun dark_340_foldermenu() = capture("foldermenu", true, 340)

    @Test
    fun dark_340_rowmenu() = capture("rowmenu", true, 340)

    @Test
    fun dark_340_renaming() = capture("renaming", true, 340)

    @Test
    fun dark_340_newdialog() = capture("newdialog", true, 340)

    @Test
    fun dark_340_editdialog() = capture("editdialog", true, 340)

    @Test
    fun dark_340_removedialog() = capture("removedialog", true, 340)

    @Test
    fun dark_340_iconpopover() = capture("iconpopover", true, 340)

    @Test
    fun dark_340_trash() = capture("trash", true, 340)

    @Test
    fun dark_340_search() = capture("search", true, 340)

    @Test
    fun dark_340_emptyfolder() = capture("emptyfolder", true, 340)

    @Test
    fun dark_340_nopermission() = capture("nopermission", true, 340)
}
