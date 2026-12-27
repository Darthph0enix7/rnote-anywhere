package com.rnote.android.workspace

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WorkspaceStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val store get() = storeInstance

    private lateinit var storeInstance: WorkspaceStore

    private fun newStore(root: File) {
        // The base stands for the app's files directory: private folders go under its rnote-workspaces.
        storeInstance = WorkspaceStore.openWith(FakeStorage(), root.absoluteFile)
    }

    /** Content access is a throwaway so these tests need no Android runtime; disk space is fixed. */
    private class FakeStorage : AppStorage(null) {
        override fun filesDir(): File = File(System.getProperty("java.io.tmpdir"), "rnote-test")

        override fun stats(): DiskSpace = DiskSpace(totalBytes = 1000, availableBytes = 400)
    }

    /** The storage folder of a private workspace: `<base>/rnote-workspaces/<id>`. */
    private fun workspaceDir(root: File, id: String): File = File(root, "rnote-workspaces/$id")

    private fun runBlocking(work: suspend () -> Unit) {
        kotlinx.coroutines.runBlocking { withContext(Dispatchers.Default) { work() } }
    }

    private fun bytes(text: String) = text.toByteArray(Charsets.UTF_8)
    private fun text(bytes: ByteArray) = bytes.toString(Charsets.UTF_8)

    private suspend fun createPrivate(name: String = "School", icon: String? = "book", color: String? = "#ff00aa"): Workspace =
        store.createPrivateWorkspace(WorkspaceFields(name = name, color = color, icon = icon))

    private suspend fun errorCode(work: suspend () -> Unit): ErrorCode = try {
        work()
        fail("expected a WorkspaceException")
        error("unreachable")
    } catch (error: WorkspaceException) {
        error.code
    }

    @Test
    fun createsEditsReordersAndListsWorkspaces() = runBlocking {
        val root = File(temp.root, "w1")
        newStore(root)
        val a = createPrivate("Math")
        val b = createPrivate("Physics")
        assertEquals(WorkspaceKind.PRIVATE, a.kind)
        assertEquals(Permission.PRIVATE, a.permission)
        assertEquals("#ff00aa", a.color)
        assertEquals("book", a.icon)
        assertEquals(listOf("Math", "Physics"), store.listWorkspaces().map { it.name })

        store.updateWorkspace(a.id, WorkspaceFields(name = "Mathematics", color = "#00ff00", icon = "star"))
        assertEquals("Mathematics", store.getWorkspace(a.id).name)
        assertEquals("#00ff00", store.getWorkspace(a.id).color)

        store.reorderWorkspace(b.id, 0)
        assertEquals(listOf("Physics", "Mathematics"), store.listWorkspaces().map { it.name })

        // A second store on the same files, as after a restart, sees the same list.
        newStore(root)
        assertEquals(listOf("Physics", "Mathematics"), store.listWorkspaces().map { it.name })
        assertEquals("#00ff00", store.getWorkspace(a.id).color)
        // Updating without a name keeps the name.
        store.updateWorkspace(a.id, WorkspaceFields(icon = "heart"))
        assertEquals("Mathematics", store.getWorkspace(a.id).name)
        assertEquals("heart", store.getWorkspace(a.id).icon)
    }

    @Test
    fun refusesDuplicateWorkspaceNamesIgnoringCase() = runBlocking {
        newStore(File(temp.root, "w1"))
        createPrivate("Math")
        assertEquals(ErrorCode.NAME_TAKEN, errorCode { createPrivate("math") })
        val a = store.listWorkspaces().first()
        // Renaming to its own name is allowed; to another workspace's name is not.
        store.updateWorkspace(a.id, WorkspaceFields(name = "Math"))
        createPrivate("Physics")
        assertEquals(ErrorCode.NAME_TAKEN, errorCode { store.updateWorkspace(a.id, WorkspaceFields(name = "physics")) })
        assertEquals(ErrorCode.INVALID_NAME, errorCode { createPrivate("   ") })
        assertEquals(ErrorCode.INVALID_NAME, errorCode { createPrivate("x".repeat(161)) })
    }

    @Test
    fun aNewWorkspaceWithoutANameGetsTheNextFreeOne() = runBlocking {
        newStore(File(temp.root, "w1"))
        assertEquals("Workspace", store.createPrivateWorkspace().name)
        assertEquals("Workspace 2", store.createPrivateWorkspace().name)
        assertEquals("Workspace 3", store.createPrivateWorkspace().name)
    }

    @Test
    fun reportsWhatRemovingAPrivateWorkspaceDeletesAndDeletesOnlyWhenTold() = runBlocking {
        val root = File(temp.root, "w1")
        newStore(root)
        val w = createPrivate("School")
        store.createFolder(w.id, emptyList(), "term 1")
        val note = store.createNote(w.id, listOf("term 1"))
        store.writeNote(NoteRef(w.id, listOf("term 1"), note.name), bytes("x"))
        store.createNote(w.id, emptyList())
        workspaceDir(root, w.id).resolve("other.pdf").run { parentFile?.mkdirs(); writeText("pdf") }

        val preview = store.deletionPreview(w.id)
        assertEquals(DeletionPreview(notes = 2, others = 1, folders = 1), preview)

        // Forgotten without deleting: the folder is still there.
        store.removeWorkspace(w.id)
        assertEquals(emptyList<Workspace>(), store.listWorkspaces())
        assertTrue(workspaceDir(root, w.id).isDirectory)
        assertEquals(ErrorCode.WORKSPACE_NOT_FOUND, errorCode { store.listFolder(w.id) })

        // Another workspace, deleted with its notes.
        val second = createPrivate("Other")
        store.createNote(second.id, emptyList())
        assertEquals(1, store.deletionPreview(second.id).notes)
        assertEquals(1, store.removeWorkspace(second.id, deleteNotes = true)?.notes)
        assertFalse(workspaceDir(root, second.id).exists())
        // A workspace whose folder is already gone is removed without an error.
        val third = createPrivate("Third")
        assertNotNull(workspaceDir(root, third.id).listFiles())
        workspaceDir(root, third.id).deleteRecursively()
        assertEquals(DeletionPreview(0, 0, 0), store.removeWorkspace(third.id, deleteNotes = true))
        assertNull(store.listWorkspaces().firstOrNull { it.id == third.id })
    }

    @Test
    fun createsNestedFoldersAndListsThemFoldersFirstNaturalOrder() = runBlocking {
        newStore(File(temp.root, "w1"))
        val w = createPrivate()
        store.createFolder(w.id, emptyList(), "terms")
        store.createFolder(w.id, listOf("terms"), "term 10")
        store.createFolder(w.id, listOf("terms"), "term 2")
        store.createNote(w.id, listOf("terms"), content = bytes("b"))
        store.createNote(w.id, listOf("terms"), content = bytes("a"))
        store.createNote(w.id, listOf("terms"), name = "z", content = bytes("z"))
        store.createNote(w.id, listOf("terms"), name = "z", content = bytes("z2"))

        val root = store.listFolder(w.id)
        assertEquals(listOf(EntryKind.FOLDER to "terms"), root.map { it.kind to it.name })
        val inside = store.listEntries(w.id, listOf("terms"), EntryFilter.ALL)
        assertEquals(listOf("term 2", "term 10", "note - 1.rnote", "note.rnote", "z - 1.rnote", "z.rnote"), inside.map { it.name })
        assertTrue(inside.all { it.workspace == w.id && it.segments == listOf("terms") })
        assertEquals(1L, inside.first { it.kind == EntryKind.NOTE }.size)

        assertEquals(listOf("term 2", "term 10"), store.listEntries(w.id, listOf("terms"), EntryFilter.FOLDERS).map { it.name })
        assertEquals(4, store.listEntries(w.id, listOf("terms"), EntryFilter.NOTES).size)
        assertEquals(emptyList<FolderEntry>(), store.listEntries(w.id, listOf("terms"), EntryFilter.OTHER))
        assertEquals(ErrorCode.FOLDER_NOT_FOUND, errorCode { store.listFolder(w.id, listOf("missing")) })
    }

    @Test
    fun reportsOtherFilesListedForImportRecognisedByExtension() = runBlocking {
        val root = File(temp.root, "w1")
        newStore(root)
        val w = createPrivate()
        val dir = workspaceDir(root, w.id).apply { mkdirs() }
        dir.resolve("scan.pdf").writeText("pdf")
        dir.resolve("photo.PNG").writeText("png")
        dir.resolve("page.svg").writeText("svg")
        dir.resolve("ink.xopp").writeText("xopp")
        dir.resolve("todo.txt").writeText("txt")
        dir.resolve("note.rnote").writeText("rnote")
        dir.resolve(".hidden").writeText("h")
        dir.resolve(".rnote-tmp-abc").writeText("tmp")

        val all = store.listFolder(w.id)
        assertEquals(listOf("note.rnote", "ink.xopp", "page.svg", "photo.PNG", "scan.pdf", "todo.txt"), all.map { it.name })
        assertEquals(5, all.count { it.kind == EntryKind.OTHER })
        assertEquals(1, all.count { it.kind == EntryKind.NOTE })
    }

    @Test
    fun readsAndWritesANoteAndRefusesToOverwriteWithoutAsking() = runBlocking {
        newStore(File(temp.root, "w1"))
        val w = createPrivate()
        val created = store.createNote(w.id, emptyList(), content = bytes("first"))
        val ref = NoteRef(w.id, emptyList(), created.name)
        val open = store.readNote(ref)
        assertEquals("first", text(open.bytes))
        assertEquals(5L, open.stamp.size)
        assertEquals(created.modified, open.stamp.modified)
        assertEquals(sha256Of(bytes("first")).toList(), open.stamp.hash.toList())

        val saved = store.writeNote(ref, bytes("second"), expect = open.stamp)
        assertEquals(6L, saved.size)
        assertEquals(sha256Of(bytes("second")).toList(), saved.hash.toList())
        assertEquals("second", text(store.readNote(ref).bytes))
        assertTrue(store.isUnchanged(ref, saved))

        assertEquals(ErrorCode.NAME_TAKEN, errorCode { store.writeNote(ref, bytes("third"), replace = false) })
        assertEquals("second", text(store.readNote(ref).bytes))
        assertFalse(store.isUnchanged(ref, open.stamp))
    }

    @Test
    fun reportsAConflictWhenSomeoneElseChangedTheNoteSinceItWasRead() = runBlocking {
        val root = File(temp.root, "w1")
        newStore(root)
        val w = createPrivate()
        val created = store.createNote(w.id, emptyList(), name = "mine", content = bytes("mine"))
        val ref = NoteRef(w.id, emptyList(), created.name)
        val open = store.readNote(ref)

        // Another program changes the file, size and time.
        val file = workspaceDir(root, w.id).resolve(created.name)
        file.writeText("theirs, longer")
        assertEquals(ErrorCode.MODIFIED, errorCode { store.writeNote(ref, bytes("mine, newer"), expect = open.stamp) })
        assertEquals("theirs, longer", text(store.readNote(ref).bytes))

        // Without a stamp the write is allowed: the caller decided to overwrite.
        store.writeNote(ref, bytes("replaced"))
        assertEquals("replaced", text(store.readNote(ref).bytes))
        assertEquals(ErrorCode.FILE_NOT_FOUND, errorCode { store.readNote(NoteRef(w.id, emptyList(), "missing.rnote")) })
    }

    @Test
    fun renamesWithoutOverwritingAlsoIgnoringCase() = runBlocking {
        newStore(File(temp.root, "w1"))
        val w = createPrivate()
        val a = store.createNote(w.id, emptyList(), content = bytes("a"))
        store.createNote(w.id, emptyList(), name = "B", content = bytes("b"))
        assertEquals(ErrorCode.NAME_TAKEN, errorCode { store.renameEntry(w.id, emptyList(), a.name, "b.rnote") })
        assertEquals(ErrorCode.INVALID_NAME, errorCode { store.renameEntry(w.id, emptyList(), a.name, "") })
        assertEquals(ErrorCode.INVALID_NAME, errorCode { store.renameEntry(w.id, emptyList(), a.name, "a/b") })

        assertEquals("D", store.renameEntry(w.id, emptyList(), a.name, "D").name)
        assertEquals(listOf("B.rnote", "D"), store.listFolder(w.id).map { it.name })
        assertEquals("d", store.renameEntry(w.id, emptyList(), "D", "d").name)
        assertEquals(listOf("B.rnote", "d"), store.listFolder(w.id).map { it.name })
    }

    @Test
    fun renamesAndDuplicatesFoldersWithTheirContent() = runBlocking {
        newStore(File(temp.root, "w1"))
        val w = createPrivate()
        store.createFolder(w.id, emptyList(), "book")
        store.createNote(w.id, listOf("book"), content = bytes("one"))
        store.createFolder(w.id, listOf("book"), "inner")

        val duplicated = store.duplicateEntry(w.id, emptyList(), "book")
        assertEquals("book - 1", duplicated.name)
        assertEquals(listOf("inner", "note.rnote"), store.listFolder(w.id, listOf("book - 1")).map { it.name })
        assertEquals(0, store.listFolder(w.id, listOf("book - 1", "inner")).size)

        val renamed = store.renameEntry(w.id, emptyList(), "book", "notebook")
        assertEquals("notebook", renamed.name)
        assertEquals(listOf("inner", "note.rnote"), store.listFolder(w.id, listOf("notebook")).map { it.name })
        assertEquals(listOf("book - 1", "notebook"), store.listFolder(w.id).map { it.name })
    }

    @Test
    fun duplicatesANoteUnderTheNextFreeDuplicateName() = runBlocking {
        newStore(File(temp.root, "w1"))
        val w = createPrivate()
        val first = store.createNote(w.id, emptyList())
        store.renameEntry(w.id, emptyList(), first.name, "note - 1.rnote")
        assertEquals("note - 2.rnote", store.duplicateEntry(w.id, emptyList(), "note - 1.rnote").name)
        assertEquals("note - 3.rnote", store.duplicateEntry(w.id, emptyList(), "note - 1.rnote").name)
    }

    @Test
    fun movesAndCopiesEntriesBetweenFoldersAndWorkspaces() = runBlocking {
        newStore(File(temp.root, "w1"))
        val a = createPrivate("A")
        val b = createPrivate("B")
        store.createFolder(a.id, emptyList(), "src")
        store.createFolder(b.id, emptyList(), "dst")
        val note = store.createNote(a.id, listOf("src"), name = "plan", content = bytes("plan"))

        val moved = store.moveEntry(EntryRef(a.id, listOf("src"), note.name), EntryRef(a.id, emptyList(), ""))
        assertEquals("plan.rnote", moved.name)
        assertEquals(emptyList<String>(), moved.segments)
        assertEquals(0, store.listFolder(a.id, listOf("src")).size)
        assertEquals("plan", text(store.readNote(NoteRef(a.id, emptyList(), "plan.rnote")).bytes))

        val copied = store.copyEntry(EntryRef(a.id, emptyList(), "plan.rnote"), EntryRef(b.id, listOf("dst"), ""))
        assertEquals(b.id, copied.workspace)
        assertEquals(listOf("dst"), copied.segments)
        assertEquals("plan.rnote", copied.name)
        assertEquals("plan", text(store.readNote(NoteRef(a.id, emptyList(), "plan.rnote")).bytes))
        assertEquals("plan", text(store.readNote(NoteRef(b.id, listOf("dst"), "plan.rnote")).bytes))

        val again = store.copyEntry(EntryRef(a.id, emptyList(), "plan.rnote"), EntryRef(b.id, listOf("dst"), ""))
        assertEquals("plan - 1.rnote", again.name)

        store.createNote(a.id, listOf("src"), name = "plan", content = bytes("second"))
        val clash = store.moveEntry(EntryRef(b.id, listOf("dst"), "plan.rnote"), EntryRef(a.id, listOf("src"), ""))
        assertEquals("plan - 1.rnote", clash.name)
        assertEquals("plan", text(store.readNote(NoteRef(a.id, listOf("src"), "plan - 1.rnote")).bytes))
        assertEquals(listOf("plan - 1.rnote"), store.listFolder(b.id, listOf("dst")).map { it.name })

        // Save a copy under a fixed name.
        val fixed = store.copyNoteAs(EntryRef(a.id, emptyList(), "plan.rnote"), EntryRef(b.id, listOf("dst"), "save.rnote"), replace = true)
        assertEquals("save.rnote", fixed.name)
        assertEquals(ErrorCode.NAME_TAKEN, errorCode {
            store.copyNoteAs(EntryRef(a.id, emptyList(), "plan.rnote"), EntryRef(b.id, listOf("dst"), "save.rnote"), replace = false)
        })
    }

    @Test
    fun refusesToMoveAFolderIntoItself() = runBlocking {
        newStore(File(temp.root, "w1"))
        val w = createPrivate()
        store.createFolder(w.id, emptyList(), "outer")
        store.createFolder(w.id, listOf("outer"), "inner")
        store.createNote(w.id, emptyList(), content = bytes("x"))
        assertEquals(ErrorCode.INVALID_MOVE, errorCode {
            store.moveEntry(EntryRef(w.id, emptyList(), "outer"), EntryRef(w.id, listOf("outer", "inner"), ""))
        })
        assertEquals(ErrorCode.INVALID_MOVE, errorCode {
            store.moveEntry(EntryRef(w.id, emptyList(), "outer"), EntryRef(w.id, listOf("outer"), ""))
        })
        val moved = store.moveEntry(EntryRef(w.id, listOf("outer"), "inner"), EntryRef(w.id, emptyList(), ""))
        assertEquals("inner", moved.name)
        assertEquals(listOf("inner", "outer", "note.rnote"), store.listFolder(w.id).map { it.name })
        assertEquals(emptyList<String>(), store.listFolder(w.id, listOf("inner")).map { it.name })
    }

    @Test
    fun movesANoteOntoAnExistingNoteOnlyWhenAskedToReplace() = runBlocking {
        newStore(File(temp.root, "w1"))
        val w = createPrivate()
        store.createFolder(w.id, emptyList(), "from")
        store.createFolder(w.id, emptyList(), "to")
        store.createNote(w.id, listOf("from"), name = "same", content = bytes("new"))
        store.createNote(w.id, listOf("to"), name = "same", content = bytes("old"))
        // A taken name in the destination gets a duplicate name.
        val clash = store.moveEntry(EntryRef(w.id, listOf("from"), "same.rnote"), EntryRef(w.id, listOf("to"), ""))
        assertEquals("same - 1.rnote", clash.name)
        assertEquals("new", text(store.readNote(NoteRef(w.id, listOf("to"), "same - 1.rnote")).bytes))
        assertEquals("old", text(store.readNote(NoteRef(w.id, listOf("to"), "same.rnote")).bytes))
        store.createNote(w.id, listOf("from"), name = "same", content = bytes("newer"))
        val moved = store.moveEntry(EntryRef(w.id, listOf("from"), "same.rnote"), EntryRef(w.id, listOf("to"), ""), replace = true)
        assertEquals("same.rnote", moved.name)
        assertEquals("newer", text(store.readNote(NoteRef(w.id, listOf("to"), "same.rnote")).bytes))
        assertEquals(emptyList<String>(), store.listFolder(w.id, listOf("from")).map { it.name })
    }

    @Test
    fun deletesAnEntryForGood() = runBlocking {
        val root = File(temp.root, "w1")
        newStore(root)
        val w = createPrivate()
        store.createFolder(w.id, emptyList(), "gone")
        store.createNote(w.id, listOf("gone"), content = bytes("x"))
        store.deleteEntry(w.id, emptyList(), "gone")
        assertEquals(emptyList<String>(), workspaceDir(root, w.id).list()!!.toList())
        assertEquals(ErrorCode.FILE_NOT_FOUND, errorCode { store.deleteEntry(w.id, emptyList(), "gone") })
    }

    @Test
    fun movesEntriesToTheTrashAndRestoresThemToTheirFolder() = runBlocking {
        val root = File(temp.root, "w1")
        newStore(root)
        val w = createPrivate()
        store.createFolder(w.id, emptyList(), "term")
        store.createNote(w.id, listOf("term"), name = "lecture", content = bytes("lecture"))

        val trashed = store.trashEntry(w.id, listOf("term"), "lecture.rnote")
        assertEquals(w.id, trashed.workspace)
        assertEquals("lecture.rnote", trashed.name)
        assertEquals(EntryKind.NOTE, trashed.kind)
        assertEquals(emptyList<String>(), store.listFolder(w.id, listOf("term")).map { it.name })
        assertEquals(listOf("lecture.rnote"), store.listTrash(w.id).map { it.name })

        val restored = store.restoreFromTrash(w.id, "lecture.rnote")
        assertEquals("lecture.rnote", restored.name)
        assertEquals(listOf("term"), restored.segments)
        assertEquals("lecture", text(store.readNote(NoteRef(w.id, listOf("term"), "lecture.rnote")).bytes))
        assertEquals(emptyList<TrashItem>(), store.listTrash(w.id))
        assertEquals(emptyList<String>(), workspaceDir(root, w.id).resolve(".trash").list()!!.toList())
    }

    @Test
    fun keepsSameNameEntriesInTheTrashAndRestoresThemUnderFreeNames() = runBlocking {
        newStore(File(temp.root, "w1"))
        val w = createPrivate()
        val first = store.createNote(w.id, emptyList(), content = bytes("one"))
        store.trashEntry(w.id, emptyList(), first.name)
        val second = store.createNote(w.id, emptyList(), content = bytes("two"))
        assertEquals("note.rnote", second.name)
        assertEquals("note - 1.rnote", store.trashEntry(w.id, emptyList(), "note.rnote").name)
        assertEquals(listOf("note - 1.rnote", "note.rnote"), store.listTrash(w.id).map { it.name }.sorted())

        store.createNote(w.id, emptyList(), content = bytes("three"))
        assertEquals("note - 1.rnote", store.restoreFromTrash(w.id, "note.rnote").name)
        assertEquals("note - 2.rnote", store.restoreFromTrash(w.id, "note - 1.rnote").name)
        assertEquals(listOf("note - 1.rnote", "note - 2.rnote", "note.rnote"), store.listFolder(w.id).map { it.name })
        assertEquals("note - 1.rnote", store.trashPreviewName(w.id, "note - 1.rnote"))
    }

    @Test
    fun restoresEntriesFromMissingFoldersToTheWorkspaceRoot() = runBlocking {
        newStore(File(temp.root, "w1"))
        val w = createPrivate()
        store.createFolder(w.id, emptyList(), "project")
        store.createNote(w.id, listOf("project"), content = bytes("x"))
        store.trashEntry(w.id, listOf("project"), "note.rnote")
        store.deleteEntry(w.id, emptyList(), "project")
        val restored = store.restoreFromTrash(w.id, "note.rnote")
        assertEquals("note.rnote", restored.name)
        assertEquals(listOf("project"), restored.segments)
        assertEquals("x", text(store.readNote(NoteRef(w.id, listOf("project"), "note.rnote")).bytes))
    }

    @Test
    fun trashesAndRestoresFoldersWithTheirContent() = runBlocking {
        newStore(File(temp.root, "w1"))
        val w = createPrivate()
        store.createFolder(w.id, emptyList(), "book")
        store.createNote(w.id, listOf("book"), content = bytes("p1"))
        val trashed = store.trashEntry(w.id, emptyList(), "book")
        assertEquals(EntryKind.FOLDER, trashed.kind)
        assertEquals("book", trashed.name)
        assertEquals(emptyList<String>(), store.listFolder(w.id).map { it.name })
        val restored = store.restoreFromTrash(w.id, "book")
        assertEquals(EntryKind.FOLDER, restored.kind)
        assertEquals("book", restored.name)
        assertEquals(emptyList<String>(), restored.segments)
        assertEquals("p1", text(store.readNote(NoteRef(w.id, listOf("book"), "note.rnote")).bytes))
    }

    @Test
    fun deletesOneTrashEntryOrEmptiesTheTrash() = runBlocking {
        val root = File(temp.root, "w1")
        newStore(root)
        val w = createPrivate()
        store.createNote(w.id, emptyList(), content = bytes("1"))
        store.createNote(w.id, emptyList(), content = bytes("2"))
        store.trashEntry(w.id, emptyList(), "note.rnote")
        store.trashEntry(w.id, emptyList(), "note - 1.rnote")
        store.deleteFromTrash(w.id, "note.rnote")
        assertEquals(listOf("note - 1.rnote"), store.listTrash(w.id).map { it.name })
        assertEquals(emptyList<String>(), workspaceDir(root, w.id).resolve(".trash").list()!!.filter { it.contains("note.rnote") })
        store.emptyTrash(w.id)
        assertEquals(emptyList<TrashItem>(), store.listTrash(w.id))
        assertEquals(emptyList<String>(), workspaceDir(root, w.id).resolve(".trash").list()!!.toList())
    }

    @Test
    fun doesNotListHiddenBookkeepingFiles() = runBlocking {
        newStore(File(temp.root, "w1"))
        val w = createPrivate()
        store.createNote(w.id, emptyList(), content = bytes("x"))
        store.trashEntry(w.id, emptyList(), "note.rnote")
        assertEquals(listOf("note.rnote"), store.listTrash(w.id).map { it.name })
        // The origin record is there, hidden from the listing.
        assertEquals(2, workspaceDir(File(temp.root, "w1"), w.id).resolve(".trash").list()!!.size)
    }

    @Test
    fun searchesEveryFolderOfAWorkspaceOrOfAllByIgnoringCase() = runBlocking {
        newStore(File(temp.root, "w1"))
        val a = createPrivate("A")
        val b = createPrivate("B")
        store.createFolder(a.id, emptyList(), "Notes 2024")
        store.createNote(a.id, listOf("Notes 2024"), name = "grocery", content = bytes("milk"))
        store.createFolder(a.id, listOf("Notes 2024"), "grocery list")
        store.createNote(b.id, emptyList(), name = "GROCERY", content = bytes("bread"))
        store.createNote(b.id, emptyList(), name = "unrelated", content = bytes("x"))

        val inA = store.search("grocery", a.id)
        assertEquals(
            listOf(listOf("Notes 2024") to ("folder" to "grocery list"), listOf("Notes 2024") to ("note" to "grocery.rnote")),
            inA.map { it.segments to (it.entry.kind.name.lowercase() to it.entry.name) },
        )
        val all = store.search("GROCERY")
        assertEquals(listOf("GROCERY.rnote", "grocery list", "grocery.rnote"), all.map { it.entry.name }.sorted())
        assertEquals(emptyList<SearchHit>(), store.search(""))
        assertEquals(emptyList<SearchHit>(), store.search("nothing"))

        store.trashEntry(a.id, listOf("Notes 2024"), "grocery.rnote")
        assertEquals(emptyList<SearchHit>(), store.search("grocery.rnote", a.id))
        assertEquals(ErrorCode.WORKSPACE_NOT_FOUND, errorCode { store.search("x", "nope") })
    }

    @Test
    fun reportsWhatChangedAndWhere() = runBlocking {
        newStore(File(temp.root, "w1"))
        val seen = ArrayList<WorkspaceChange>()
        val subscription = store.addChangeListener { seen.add(it) }
        val w = createPrivate()
        val folder = store.createFolder(w.id, emptyList(), "f")
        assertEquals("f", folder.name)
        val note = store.createNote(w.id, listOf("f"))
        store.writeNote(NoteRef(w.id, listOf("f"), note.name), bytes("1"))
        store.moveEntry(EntryRef(w.id, listOf("f"), note.name), EntryRef(w.id, emptyList(), ""))
        store.trashEntry(w.id, emptyList(), note.name)
        store.restoreFromTrash(w.id, note.name)

        assertEquals(
            listOf("WORKSPACES", "CREATED", "CREATED", "CHANGED", "MOVED", "CREATED", "TRASHED", "RESTORED"),
            seen.map { it.action.name },
        )
        val moved = seen.first { it.action == WorkspaceChange.Action.MOVED }
        assertEquals(w.id, moved.workspace)
        assertEquals(listOf("f"), moved.segments)
        assertEquals(note.name, moved.entry)
        subscription.close()
        store.emptyTrash(w.id)
        assertEquals(8, seen.size)
        assertNotNull(store.changeFlow)
    }

    @Test
    fun storageInfoReportsTheSpace() = runBlocking {
        newStore(File(temp.root, "w1"))
        createPrivate()
        val info = store.storageInfo()
        assertTrue(info.quota != null && info.quota > 0)
        assertTrue(info.available != null && info.available > 0)
        assertTrue(info.usage >= 0)
        assertTrue(info.persistent)
    }

    @Test
    fun errorsAreWorkspaceExceptionWithACodeAndAPlainMessage() = runBlocking {
        newStore(File(temp.root, "w1"))
        val w = createPrivate()
        assertEquals(ErrorCode.WORKSPACE_NOT_FOUND, errorCode { store.listFolder("nope") })
        assertEquals(ErrorCode.FOLDER_NOT_FOUND, errorCode { store.listFolder(w.id, listOf("missing")) })
        assertEquals(ErrorCode.FILE_NOT_FOUND, errorCode { store.readNote(NoteRef(w.id, emptyList(), "missing.rnote")) })
        assertEquals(ErrorCode.INVALID_NAME, errorCode { store.createFolder(w.id, emptyList(), "bad/name") })
        assertEquals(ErrorCode.RESERVED_NAME, errorCode { store.createFolder(w.id, emptyList(), "con") })
        try {
            store.readNote(NoteRef(w.id, emptyList(), "missing.rnote"))
            fail("expected an error")
        } catch (error: WorkspaceException) {
            assertEquals(ErrorCode.FILE_NOT_FOUND, error.code)
            assertTrue(error.message.contains("missing.rnote"))
            assertEquals("file-not-found", error.code.wire)
        }
    }

    @Test
    fun aDamagedListIsKeptAndEveryPrivateFolderIsAdoptedAgain() = runBlocking {
        val root = File(temp.root, "w1")
        newStore(root)
        val school = store.createPrivateWorkspace(WorkspaceFields(name = "School"))
        val work = store.createPrivateWorkspace(WorkspaceFields(name = "Work"))
        store.createNote(school.id, emptyList(), name = "lecture", content = bytes("lecture"))
        store.createNote(work.id, emptyList(), name = "todo", content = bytes("todo"))

        // The list file is damaged: the notes are still in their folders.
        File(root, "workspaces.json").writeText("{broken")

        val again = WorkspaceStore.openWith(FakeStorage(), root)
        val listed = again.listWorkspaces()
        assertEquals(2, listed.size)
        assertEquals(listOf("Workspace", "Workspace 2"), listed.map { it.name })
        assertTrue(listed.all { it.kind == WorkspaceKind.PRIVATE })
        // Both folders are reachable: the notes are not lost.
        val names = listed.flatMap { w -> again.listFolder(w.id).map { it.name } }.sorted()
        assertEquals(listOf("lecture.rnote", "todo.rnote"), names)
        val lecture = listed.first { w -> again.listFolder(w.id).any { it.name == "lecture.rnote" } }
        assertEquals("lecture", text(again.readNote(NoteRef(lecture.id, emptyList(), "lecture.rnote")).bytes))
        // The damaged file was kept under a backup name, and the new list was saved.
        assertTrue(root.list()!!.any { isMetaBackup(it) })
        assertEquals(2, WorkspaceStore.openWith(FakeStorage(), root).listWorkspaces().size)
    }

    @Test
    fun aReadFailureOfTheListIsAnError() = runBlocking {
        val root = File(temp.root, "w1")
        newStore(root)
        createPrivate()
        File(root, "workspaces.json").delete()
        File(root, "workspaces.json").mkdirs()
        try {
            WorkspaceStore.openWith(FakeStorage(), root)
            fail("expected an error")
        } catch (error: WorkspaceException) {
            assertEquals(ErrorCode.UNKNOWN, error.code)
        }
    }

    @Test
    fun aMissingPrivateFolderHasNothingToDelete() = runBlocking {
        val root = File(temp.root, "w1")
        newStore(root)
        val w = createPrivate()
        store.createNote(w.id, emptyList(), content = bytes("x"))
        workspaceDir(root, w.id).deleteRecursively()
        assertEquals(DeletionPreview(0, 0, 0), store.deletionPreview(w.id))
        // Removing the workspace with its notes is not an error either.
        assertEquals(DeletionPreview(0, 0, 0), store.removeWorkspace(w.id, deleteNotes = true))
        assertEquals(emptyList<Workspace>(), store.listWorkspaces())
    }

    @Test
    fun aReadDoesNotWaitForAWriteHoldingTheChangeLock() = runBlocking {
        val root = File(temp.root, "w1")
        newStore(root)
        val w = createPrivate()
        val note = store.createNote(w.id, emptyList(), content = bytes("one"))
        var change: kotlinx.coroutines.Deferred<FolderEntry>? = null
        store.withMutationLock {
            coroutineScope {
                val reading = async(Dispatchers.IO) {
                    withTimeout(2000) { store.listFolder(w.id) }
                }
                assertEquals(listOf("note.rnote"), reading.await().map { it.name })
                val listed = async(Dispatchers.IO) {
                    withTimeout(2000) { store.listWorkspaces() }
                }
                assertEquals(listOf("School"), listed.await().map { it.name })
                val readingNote = async(Dispatchers.IO) {
                    withTimeout(2000) { store.readNote(NoteRef(w.id, emptyList(), note.name)) }
                }
                assertEquals("one", text(readingNote.await().bytes))
                // A change waits for the lock. Seen outside coroutineScope so the scope does not
                // wait for it while the lock is still held.
                change = CoroutineScope(Dispatchers.IO).async {
                    store.createNote(w.id, emptyList(), name = "second", content = bytes("two"))
                }
                delay(150)
                assertFalse(change!!.isCompleted)
            }
        }
        // The lock is free: the change goes ahead.
        val created = change!!.await()
        assertEquals("second.rnote", created.name)
        assertEquals("two", text(store.readNote(NoteRef(w.id, emptyList(), "second.rnote")).bytes))
    }

    @Test
    fun twoConcurrentWritesWithTheSameStampOnlyOneWins() = runBlocking {
        val root = File(temp.root, "w1")
        newStore(root)
        val w = createPrivate()
        val note = store.createNote(w.id, emptyList(), content = bytes("start"))
        val ref = NoteRef(w.id, emptyList(), note.name)
        val stamp = store.readNote(ref).stamp
        repeat(10) { round ->
            val before = store.readNote(ref).stamp
            val results = coroutineScope {
                listOf(
                    async(Dispatchers.IO) { runCatching { store.writeNote(ref, bytes("A$round"), expect = before) } },
                    async(Dispatchers.IO) { runCatching { store.writeNote(ref, bytes("B$round"), expect = before) } },
                ).map { it.await() }
            }
            val succeeded = results.count { it.isSuccess }
            val refused = results.count { it.exceptionOrNull() is WorkspaceException && (it.exceptionOrNull() as WorkspaceException).code == ErrorCode.MODIFIED }
            assertEquals("round $round: ${results.map { it.exceptionOrNull() }}", 1, succeeded)
            assertEquals(1, refused)
        }
        assertTrue(stamp.hash.isNotEmpty())
    }

    @Test
    fun aRenameDuringAWriteDoesNotLoseTheWrite() = runBlocking {
        val root = File(temp.root, "w1")
        newStore(root)
        val w = createPrivate()
        val note = store.createNote(w.id, emptyList(), name = "note", content = bytes("v0"))
        val ref = NoteRef(w.id, emptyList(), note.name)
        repeat(10) { round ->
            val stamp = store.readNote(ref).stamp
            coroutineScope {
                val write = async(Dispatchers.IO) { runCatching { store.writeNote(ref, bytes("v${round + 1}"), expect = stamp) } }
                val duplicate = async(Dispatchers.IO) { runCatching { store.duplicateEntry(w.id, emptyList(), note.name) } }
                write.await()
                duplicate.await()
            }
        }
        // Still one note under the name, and its content is one of the written ones.
        assertEquals(listOf("note.rnote"), store.listFolder(w.id).filter { it.name.startsWith("note") && !it.name.contains(" - ") }.map { it.name })
        assertTrue(text(store.readNote(ref).bytes).startsWith("v"))
    }
}
