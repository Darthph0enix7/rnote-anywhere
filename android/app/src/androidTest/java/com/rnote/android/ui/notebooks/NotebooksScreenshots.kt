package com.rnote.android.ui.notebooks

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.ui.theme.RnoteTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Renders the sidebar pages in Compose with sample data and writes PNG pictures of them to
 * the app's external files directory, which `tools/android/test.sh` copies to
 * `engine/target/check/android-<test>/`. Inside the test phone-width boxes are used.
 */
@RunWith(AndroidJUnit4::class)
class NotebooksScreenshots {
    @get:Rule
    val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun save(name: String, bitmap: Bitmap) {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null) ?: return
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shot(tag: String, name: String) {
        rule.waitForIdle()
        val image = rule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        save(name, image)
    }

    private fun show(
        dark: Boolean,
        sidebarWidth: Int,
        height: Int,
        fake: FakeNotebooks,
        after: (NotebooksEngine) -> Unit = {},
    ): NotebooksEngine {
        lateinit var engine: NotebooksEngine
        rule.setContent {
            val scope = rememberCoroutineScope()
            val e = remember { NotebooksEngine(fake, scope, store = fake) }
            engine = e
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                val colors = com.rnote.android.ui.theme.LocalRnoteColors.current
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.appBg)
                        .testTag("shot-root"),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(sidebarWidth.dp),
                    ) {
                        WorkspaceBrowser(e)
                    }
                }
            }
        }
        rule.waitForIdle()
        after(engine)
        return engine
    }

    @Test
    fun sidebarLight() {
        val fake = sampleFake()
        val e = show(false, 360, 800, fake)
        Thread.sleep(250)
        rule.waitForIdle()
        shot("shot-root", "notebooks-light-sidebar")
        shot("workspace-browser", "notebooks-light-browser")
    }

    @Test
    fun editDialogLight() {
        val fake = FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder"),
                FakeNotebooks.ws("w2", "College", "#e01b24", "book"),
            ),
        )
        fake.folders["w1/"] = mutableListOf(FakeNotebooks.note("note.rnote"))
        show(false, 360, 800, fake) { e ->
            rule.onNodeWithTag("workspace-edit").performClick()
            rule.waitUntil(5000) { rule.onAllNodesWithTag("workspace-dialog").fetchSemanticsNodes().isNotEmpty() }
            rule.waitForIdle()
        }
        Thread.sleep(250)
        rule.waitForIdle()
        shot("shot-root", "notebooks-light-editws")
    }

    @Test
    fun removeDialogLight() {
        val fake = FakeNotebooks(
            mutableListOf(
                FakeNotebooks.ws("w1", "My Notes", "#3584e4", "folder"),
                FakeNotebooks.ws("w2", "College", "#e01b24", "book"),
            ),
        )
        show(false, 360, 800, fake) { e ->
            rule.onNodeWithTag("workspace-remove").performClick()
            rule.waitUntil(5000) { rule.onAllNodesWithTag("remove-workspace-dialog").fetchSemanticsNodes().isNotEmpty() }
            rule.waitForIdle()
        }
        Thread.sleep(250)
        rule.waitForIdle()
        shot("shot-root", "notebooks-light-removews")
    }

    @Test
    fun folderMenuLight() {
        val fake = sampleFake()
        show(false, 360, 800, fake) { e ->
            rule.onNodeWithTag("folder-menu-toggle").performClick()
            rule.waitUntil(5000) { rule.onAllNodesWithTag("workspace-folder-menu").fetchSemanticsNodes().isNotEmpty() }
            rule.waitForIdle()
        }
        Thread.sleep(250)
        rule.waitForIdle()
        shot("shot-root", "notebooks-light-foldermenu")
    }

    @Test
    fun rowMenuLight() {
        val fake = sampleFake()
        show(false, 360, 800, fake) { e ->
            rule.onNodeWithTag("entry-menu-note.rnote").performClick()
            rule.waitUntil(5000) { rule.onAllNodesWithTag("notebook-row-menu").fetchSemanticsNodes().isNotEmpty() }
            rule.waitForIdle()
        }
        Thread.sleep(250)
        rule.waitForIdle()
        shot("shot-root", "notebooks-light-rowmenu")
    }

    @Test
    fun iconPopoverLight() {
        val fake = sampleFake()
        show(false, 360, 800, fake) { e ->
            rule.onNodeWithTag("workspace-edit").performClick()
            rule.waitUntil(5000) { rule.onAllNodesWithTag("workspace-dialog").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("workspace-icon-button").performClick()
            rule.waitUntil(5000) { rule.onAllNodesWithTag("workspace-icon-popover").fetchSemanticsNodes().isNotEmpty() }
            rule.waitForIdle()
        }
        Thread.sleep(250)
        rule.waitForIdle()
        shot("shot-root", "notebooks-light-iconpop")
    }

    @Test
    fun sidebarDark() {
        val fake = sampleFake()
        show(true, 360, 800, fake)
        Thread.sleep(250)
        rule.waitForIdle()
        shot("shot-root", "notebooks-dark-sidebar")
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
        return fake
    }
}
