package com.rnote.android.app

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.canvas.Editor
import com.rnote.android.workspace.EntryRef
import com.rnote.android.workspace.NoteRef
import com.rnote.android.workspace.WorkspaceFields
import com.rnote.android.workspace.WorkspaceStore
import java.io.File
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The open notes with the real engine, the real workspace storage and real recovery copies. */
@RunWith(AndroidJUnit4::class)
class NotesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "notes-test")
    private val scope = CoroutineScope(Job() + Dispatchers.Main)
    private val messages = ArrayList<String>()
    private lateinit var store: WorkspaceStore
    private lateinit var workspace: String
    private var autosaveOn = true
    private val all = ArrayList<Notes>()

    private fun notes(): Notes = Notes(
        context, scope, Recovery(File(root, "recovery")), OutsideFiles(context),
        object : Notes.Options {
            override val store get() = this@NotesTest.store
            override val autosave get() = autosaveOn
            override val autosaveIntervalMs = 120_000L
            override fun prepare(editor: Editor) = Unit
            override fun message(text: String, error: Boolean) { messages += text }
            override fun changed() = Unit
        },
    ).also { all += it }

    @Before
    fun setUp() = runBlocking {
        root.deleteRecursively()
        store = WorkspaceStore.open(context)
        workspace = store.createPrivateWorkspace(WorkspaceFields(name = "Notes test ${System.nanoTime()}")).id
    }

    @After
    fun tearDown() = runBlocking<Unit> {
        withContext(Dispatchers.Main) { all.forEach { it.closeAll() } }
        scope.cancel()
        store.removeWorkspace(workspace, deleteNotes = true)
        root.deleteRecursively()
    }

    private fun onMain(work: suspend () -> Unit) = runBlocking { withContext(Dispatchers.Main) { withTimeout(60_000) { work() } } }

    private fun ref(name: String, vararg segments: String) = NoteRef(workspace, segments.toList(), name)
    private suspend fun bytes(ref: NoteRef) = store.readNote(ref).bytes
    private fun content(note: Note) = note.editor.snapshot().use { it.write() }
    /** Every value of JSON with its path. The order of settings like the ratios means nothing. */
    private fun flat(e: JsonElement, path: String = ""): Map<String, String> = when (e) {
        is JsonObject -> e.flatMap { (k, v) -> flat(v, "$path/$k").toList() }.toMap()
        is JsonArray -> (if (path.endsWith("/ratios")) e.sortedBy { it.toString() } else e).flatMapIndexed { i, v -> flat(v, "$path/$i").toList() }.toMap()
        is JsonPrimitive -> mapOf(path to e.content)
    }

    /**
     * What is in a note file. Without the area of the document: with a layout that grows, the engine
     * calculates it again from the content and the view when a note is opened or its fonts arrive.
     */
    private fun document(file: ByteArray) =
        flat(Json.parseToJsonElement(GZIPInputStream(file.inputStream()).readBytes().decodeToString())) - AREA

    private fun assertSame(what: String, a: Map<String, String>, b: Map<String, String>) {
        val different = (a.keys + b.keys).filter { a[it] != b[it] }
        assertEquals(what, "", different.take(20).joinToString("\n") { "$it: ${a[it]?.take(60)} | ${b[it]?.take(60)}" })
    }

    private suspend fun until(what: String, check: suspend () -> Boolean) {
        repeat(200) {
            if (check()) return
            delay(50)
        }
        throw AssertionError("Never happened: $what")
    }

    @Test
    fun aNewNoteIsStoredAndOpenedAgain() = onMain {
        val notes = notes()
        val note = notes.add()
        assertTrue(note.untouched)
        note.editor.insertText("Hello")
        assertTrue(note.unsaved)
        assertEquals(SaveResult.NEEDS_PLACE, notes.save(note))
        assertTrue(notes.saveToWorkspace(note, workspace, emptyList(), "Lecture"))
        assertFalse(note.unsaved)
        assertEquals("Lecture", note.title)
        assertSame("the file", document(content(note)), document(bytes(ref("Lecture.rnote"))))

        val again = notes().open(ref("Lecture.rnote"))!!
        assertFalse(again.unsaved)
        assertSame("opened again", document(content(note)), document(content(again)))
    }

    @Test
    fun aDoubleTapOpensOneTab() = onMain {
        val notes = notes()
        val ref = notes.createIn(workspace, emptyList())
        notes.close(notes.activeId)
        val before = notes.list.size
        val first = scope.async { notes.open(ref) }
        val second = scope.async { notes.open(ref) }
        assertSame(first.await(), second.await())
        assertEquals(before, notes.list.size)
        assertSame(first.await(), notes.open(ref))
    }

    @Test
    fun changesAreSavedByThemselves() = onMain {
        val notes = notes()
        val ref = notes.createIn(workspace, emptyList())
        val note = notes.active!!
        note.editor.insertText("Autosave")
        until("the note is saved") { !note.unsaved }
        assertSame("the note", document(content(note)), document(bytes(ref)))
        assertEquals(SaveState.Saved, note.saveState)
    }

    @Test
    fun aDamagedFileOpensNoTabAndIsNotTouched() = onMain {
        store.createNote(workspace, emptyList(), "bad", "not a note".toByteArray())
        val notes = notes()
        val tab = notes.add()
        assertNull(notes.open(ref("bad.rnote")))
        assertEquals(listOf(tab), notes.list)
        assertTrue(messages.single().startsWith("bad could not be opened."))
        assertEquals("not a note", bytes(ref("bad.rnote")).decodeToString())
    }

    @Test
    fun aChangeFromElsewhereIsAConflictAndNothingIsLost() = onMain {
        for (choice in ConflictChoice.entries) {
            val notes = notes()
            val ref = notes.createIn(workspace, emptyList())
            val note = notes.active!!
            val other = notes().open(ref)!!
            other.editor.insertText("Theirs $choice")
            assertEquals(SaveResult.SAVED, all.last().save(other))
            val theirs = bytes(ref)

            note.editor.insertText("Mine $choice")
            val mine = content(note)
            assertEquals(SaveResult.FAILED, notes.save(note))
            assertTrue(note.conflict)
            assertArrayEquals("their version is still there", theirs, bytes(ref))

            assertTrue(notes.solveConflict(note, choice))
            assertFalse(note.conflict)
            assertFalse(note.unsaved)
            when (choice) {
                ConflictChoice.MINE -> assertSame("the note", document(mine), document(bytes(ref)))
                ConflictChoice.THEIRS -> {
                    assertArrayEquals(theirs, bytes(ref))
                    assertSame("the note", document(theirs), document(content(note)))
                }
                ConflictChoice.COPY -> {
                    assertArrayEquals(theirs, bytes(ref))
                    assertSame("the note", document(mine), document(bytes(note.ref!!)))
                }
            }
        }
    }

    @Test
    fun aMovedNoteIsSavedAtItsNewPlace() = onMain {
        val notes = notes()
        store.createFolder(workspace, emptyList(), "a")
        store.createFolder(workspace, emptyList(), "b")
        val ref = notes.createIn(workspace, listOf("a"))
        val note = notes.active!!
        // The folder around it moves, while there are changes
        note.editor.insertText("Moved")
        store.moveEntry(EntryRef(workspace, emptyList(), "a"), EntryRef(workspace, listOf("b"), ""))
        notes.followMove(ref("a"), ref("a", "b"))
        assertEquals(ref(ref.name, "b", "a"), note.ref)
        assertEquals(SaveResult.SAVED, notes.save(note))
        assertSame("the note", document(content(note)), document(bytes(note.ref!!)))
        assertEquals(listOf("b"), store.listFolder(workspace).map { it.name })
        notes.checkFiles()
        assertFalse(note.conflict)
    }

    @Test
    fun aDeletedNoteStaysOpenAndUnsaved() = onMain {
        val notes = notes()
        val ref = notes.createIn(workspace, emptyList())
        val note = notes.active!!
        store.trashEntry(workspace, emptyList(), ref.name)
        notes.checkFiles()
        assertNull(note.ref)
        assertTrue(note.unsaved)
        assertFalse("the user is asked", notes.close(note.id))
        assertEquals(emptyList<String>(), store.listFolder(workspace).map { it.name })
    }

    @Test
    fun closingSavesOrAsks() = onMain {
        val notes = notes()
        val ref = notes.createIn(workspace, emptyList())
        val stored = notes.active!!
        stored.editor.insertText("Closing")
        val expected = content(stored)
        assertTrue(notes.close(stored.id))
        assertSame("the note", document(expected), document(bytes(ref)))
        assertEquals("one empty tab is left", 1, notes.list.size)

        val draft = notes.active!!
        draft.editor.insertText("Draft")
        assertFalse(notes.close(draft.id))
        assertSame(draft, notes.active)
        notes.discard(draft.id)
        assertTrue(notes.active!!.untouched)
        until("the copy of the discarded note is gone") { Recovery(File(root, "recovery")).find().isEmpty() }
    }

    @Test
    fun withoutAutosaveNothingIsWrittenUnasked() = onMain {
        autosaveOn = false
        val notes = notes()
        val ref = notes.createIn(workspace, emptyList())
        val note = notes.active!!
        val before = bytes(ref)
        note.editor.insertText("Not yet")
        notes.flushAll()
        assertArrayEquals(before, bytes(ref))
        assertFalse(notes.close(note.id))
        assertEquals(SaveResult.SAVED, notes.save(note))
        assertSame("the note", document(content(note)), document(bytes(ref)))
    }

    @Test
    fun unsavedWorkComesBackAfterACrash() = onMain {
        autosaveOn = false
        val before = notes()
        val ref = before.createIn(workspace, emptyList())
        val note = before.active!!
        note.editor.insertText("In its file")
        val stored = content(note)
        before.add().editor.insertText("Never saved")
        val draft = content(before.active!!)
        before.flushAll()
        before.closeAll()

        val after = notes()
        after.add()
        val found = after.findUnsaved()
        assertEquals(setOf("note", "New note"), found.map { it.title }.toSet())
        for (unsaved in found) assertTrue(after.restore(unsaved.id))
        val back = after.findOpen(ref)
        assertNotNull(back)
        assertTrue(back!!.unsaved)
        assertFalse(back.conflict)
        assertSame("the changed note", document(stored), document(content(back)))
        assertSame("the draft", document(draft), document(content(after.list.single { it.ref == null })))
        assertEquals(emptyList<UnsavedNote>(), after.findUnsaved())
        // The new copies protect it as well
        after.closeAll()
        assertEquals(2, notes().findUnsaved().size)
    }

    @Test
    fun aRestoredNoteWhoseFileChangedIsAConflict() = onMain {
        autosaveOn = false
        val before = notes()
        val ref = before.createIn(workspace, emptyList())
        before.active!!.editor.insertText("Mine")
        before.flushAll()
        before.closeAll()
        val other = notes()
        val theirs = other.open(ref)!!
        theirs.editor.insertText("Theirs")
        assertEquals(SaveResult.SAVED, other.save(theirs))
        val file = bytes(ref)

        val after = notes()
        assertTrue(after.restore(after.findUnsaved().single().id))
        assertTrue(after.active!!.conflict)
        assertArrayEquals(file, bytes(ref))
    }

    @Test
    fun aFileOutsideIsReplacedOnlyIfNobodyChangedIt() = onMain {
        val file = File(root, "outside.rnote").also { root.mkdirs() }
        val notes = notes()
        val note = notes.add()
        note.editor.insertText("Outside")
        val uri = Uri.fromFile(file)
        assertTrue(notes.saveToFile(note, uri))
        assertFalse(note.unsaved)
        assertEquals("outside", note.title)
        assertSame("the note", document(content(note)), document(file.readBytes()))

        note.editor.insertText(" more")
        assertEquals(SaveResult.SAVED, notes.save(note))
        assertSame("the note", document(content(note)), document(file.readBytes()))

        note.editor.insertText(" and more")
        file.writeText("changed by another app")
        assertEquals(SaveResult.FAILED, notes.save(note))
        assertTrue(note.conflict)
        assertEquals("changed by another app", file.readText())
        assertTrue(notes.solveConflict(note, ConflictChoice.MINE))
        assertSame("the note", document(content(note)), document(file.readBytes()))
    }

    @Test
    fun pensAreTheSameInAllTabs() = onMain {
        val notes = notes()
        val first = notes.add()
        val second = notes.add()
        notes.activate(first.id)
        first.editor.setTool("eraser")
        first.editor.config = first.editor.config.replace("\"pen_sounds\":false", "\"pen_sounds\":true")
        assertTrue(first.editor.config.contains("\"pen_sounds\":true"))
        notes.activate(second.id)
        assertSame("settings", flat(Json.parseToJsonElement(first.editor.config)), flat(Json.parseToJsonElement(second.editor.config)))
    }

    private companion object {
        val AREA = listOf("x", "y", "width", "height").map { "/data/engine_snapshot/document/$it" }.toSet()
    }
}
