package com.rnote.android.app

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.ui.dialogs.ExportKind
import com.rnote.android.ui.settings.RnoteColor
import com.rnote.android.ui.settingspage.DocumentConfigEditor
import com.rnote.android.workspace.WorkspaceFields
import com.rnote.android.workspace.WorkspaceStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The app without its window. The workspaces are the ones of the test app; what is made here is removed again. */
@RunWith(AndroidJUnit4::class)
class AppModelTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(context.cacheDir, "model-test")
    private val scope = CoroutineScope(Job() + Dispatchers.Main)
    private val models = ArrayList<AppModel>()
    private lateinit var before: Set<String>
    private var picked: Uri? = null

    @Before
    fun setUp() = runBlocking {
        folder.deleteRecursively()
        before = WorkspaceStore.open(context).listWorkspaces().map { it.id }.toSet()
    }

    @After
    fun tearDown() = runBlocking<Unit> {
        withContext(Dispatchers.Main) { models.forEach { it.close() } }
        scope.cancel()
        val store = WorkspaceStore.open(context)
        for (w in store.listWorkspaces()) if (w.id !in before) store.removeWorkspace(w.id, deleteNotes = true)
        folder.deleteRecursively()
    }

    private fun onMain(work: suspend () -> Unit) = runBlocking { withContext(Dispatchers.Main) { withTimeout(60_000) { work() } } }

    private suspend fun model(): AppModel {
        val model = AppModel(context, scope, object : Pickers {
            override suspend fun folder(): Uri? = null
            override suspend fun open(types: List<String>): Uri? = picked
            override suspend fun create(name: String, type: String): Uri? = picked
        }, folder)
        models += model
        model.start()
        return model
    }

    /** Its own one, because other tests leave some behind. Removed in the end. */
    private suspend fun workspace(model: AppModel) =
        model.store!!.createPrivateWorkspace(WorkspaceFields(name = "Model test ${System.nanoTime()}")).id

    private suspend fun until(what: String, check: () -> Boolean) {
        repeat(200) {
            if (check()) return
            delay(25)
        }
        throw AssertionError("Never happened: $what")
    }

    @Test
    fun theNotesOfTheLastTimeAreOpenAgain() = onMain {
        val first = model()
        val workspace = workspace(first)
        first.notes.createIn(workspace, emptyList())
        first.notes.add()
        val second = first.notes.createIn(workspace, emptyList())
        val refs = first.notes.list.map { it.ref }
        first.setTool("shaper")
        first.hidden()
        first.close()

        val again = model()
        assertEquals(refs, again.notes.list.map { it.ref })
        assertEquals(second, again.notes.active!!.ref)
        assertEquals("shaper", again.notes.active!!.editor.tool)
        again.notes.list.toList().forEach { it.ref?.let { r -> again.store!!.deleteEntry(r.workspace, r.segments, r.name) } }
    }

    @Test
    fun aNewNoteStartsWithThePresetsAndIsUnchanged() = onMain {
        val model = model()
        val look = DocumentConfigEditor(model.documentConfig!!).withPattern("lines").withLayout("fixed_size").look()
        model.settings.update { it.copy(documentLook = look, pageFormat = PageFormat(500.0, 400.0, 72.0)) }
        val note = model.notes.add()
        val document = DocumentConfigEditor(model.documentConfig!!)
        assertEquals("lines", document.pattern)
        assertEquals("fixed_size", document.layout)
        assertEquals(500.0, document.width, 0.0)
        assertEquals("landscape", document.orientation)
        assertTrue(note.untouched)
    }

    @Test
    fun settingsReachAllOpenNotes() = onMain {
        val model = model()
        val (a, b) = model.notes.active!! to model.notes.add()
        model.settings.update { it.copy(touchDrawing = true, eraserEnd = false, inertialScrolling = false) }
        until("the settings are used") { listOf(a, b).all { it.editor.input.touchDrawing && !it.editor.input.eraserEndErases && !it.editor.input.inertia } }
        assertTrue(model.notes.add().editor.input.touchDrawing)
    }

    @Test
    fun aColourIsUsedByAllPensAndKept() = onMain {
        val model = model()
        val red = RnoteColor(1f, 0f, 0f)
        model.setColor(fill = false, red)
        val pens = model.config.pens
        assertEquals(red, pens.brush.options.strokeColor)
        assertEquals(red, pens.shaper.smoothOptions.strokeColor)
        assertEquals(red, pens.shaper.roughOptions.strokeColor)
        assertEquals(red, pens.typewriter.textStyle.color)
        model.setColor(fill = true, RnoteColor(0f, 1f, 0f, 0.5f))
        assertEquals(RnoteColor(0f, 1f, 0f, 0.5f), model.config.pens.shaper.smoothOptions.fillColor)
        assertEquals(red, model.config.pens.shaper.smoothOptions.strokeColor)
        assertEquals(red, paletteOf(model.settings.state.value, model.config, "brush").stroke)
        model.settings.flush()
        assertEquals(red, AppSettingsStore(File(folder, "settings")).load().engineConfig.pens.brush.options.strokeColor)
        assertEquals(emptyList<String>(), model.toasts.map { it.message })
    }

    @Test
    fun gesturesAndVolumeKeysDoWhatIsChosen() = onMain {
        val model = model()
        assertFalse(model.volumeKey(up = true))
        model.setTool("brush")
        model.settings.update { it.copy(volumeKeys = VolumeKeyAction.PEN_PREVIOUS_NEXT, twoFingerTap = AppAction.FOCUS_MODE) }
        // Two quick presses are two steps
        assertTrue(model.volumeKey(up = true))
        assertTrue(model.volumeKey(up = true))
        assertEquals("typewriter", model.notes.active!!.editor.tool)
        model.notes.active!!.editor.onTap(2)
        assertTrue(model.settings.state.value.focusMode)
    }

    @Test
    fun closingADraftAsksAndSavingAsksForAPlace() = onMain {
        val model = model()
        val note = model.notes.active!!
        note.editor.insertText("Draft")
        model.closeNote(note.id)
        until("the question is shown") { model.dialog is AppDialog.Confirm }
        val question = model.dialog as AppDialog.Confirm
        model.dialog = null
        question.onThird!!()
        until("the place is asked for") { model.dialog is AppDialog.Save }
        val save = model.dialog as AppDialog.Save
        assertEquals(note, save.note)
        val workspace = workspace(model)
        assertTrue(model.notes.saveToWorkspace(note, workspace, emptyList(), "Model test"))
        model.dialog = null
        save.then()
        until("the note is closed") { note !in model.notes.list }
        model.store!!.deleteEntry(workspace, emptyList(), "Model test.rnote")
    }

    @Test
    fun filesOpenOrAskWhatToDo() = onMain {
        val model = model()
        folder.mkdirs()
        suspend fun use(name: String, content: String) = model.use(Uri.fromFile(File(folder, name).also { it.writeText(content) }))
        use("words.txt", "Some words")
        assertTrue(model.notes.active!!.unsaved)
        use("paper.pdf", "%PDF")
        assertEquals("paper.pdf", (model.dialog as AppDialog.ImportPdf).name)
        use("old.xopp", "x")
        val xopp = model.dialog as AppDialog.ImportXopp
        assertTrue("a note with content is not replaced", xopp.note.untouched)
        model.dialog = null
        use("music.mp3", "x")
        assertNull(model.dialog)
        assertTrue(model.toasts.last().message.startsWith("music.mp3 can not be used here."))
        use("bad.rnote", "x")
        assertTrue(model.toasts.last().message.startsWith("The file could not be opened."))
        model.dialog = AppDialog.Export(model.notes.active!!, ExportKind.Document)
    }
}
