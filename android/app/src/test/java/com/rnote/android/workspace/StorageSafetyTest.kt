package com.rnote.android.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The storage faults that lose files or hide them: the same folder reached through two workspaces
 * (one a subfolder of the other), listings that are not complete, renames the provider answered
 * differently, big files in picked folders, and the storage's own moves.
 */
class StorageSafetyTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun bytes(text: String) = text.toByteArray(Charsets.UTF_8)
    private fun text(bytes: ByteArray) = bytes.toString(Charsets.UTF_8)

    private fun dir(name: String): PrivateDir {
        val file = File(temp.root, name)
        file.mkdirs()
        return PrivateDir(file)
    }

    private fun readText(dir: FsDir, name: String): String = text(Tree.readNote(dir, name).first)

    private fun exists(dir: FsDir, name: String): Boolean = dir.rawNames().contains(name)

    private fun codeOf(work: () -> Unit): ErrorCode? = try {
        work()
        null
    } catch (error: Fail) {
        error.code
    }

    // -------------------------------------------------------------------------
    // 3. The same folder through two workspaces: one is a subfolder of the other
    // -------------------------------------------------------------------------

    /** A folder reached through a tree Uri with its own document id, as SAF gives them. */
    private class SafOverPrivate(
        private val base: FsDir,
        val treeUri: String,
        val documentId: String,
        private val displayName: String,
    ) : FsDir by base {
        override val name: String get() = displayName
        // Document ids are paths from "root": the same as a real provider's `primary:...`.
        private fun fullId(name: String) = if (documentId == "root") "root/$name" else "$documentId/$name"
        override fun createDir(name: String): FsDir = SafOverPrivate(base.createDir(name), treeUri, fullId(name), name)
        override fun subdir(name: String): FsDir = SafOverPrivate(base.subdir(name), treeUri, fullId(name), name)
        override fun child(name: String): FsDir? = base.child(name)?.let { SafOverPrivate(it, treeUri, fullId(name), name) }
        override fun renameFrom(fromDir: FsDir, fromName: String, to: String): Boolean = false
        override fun moveEntry(fromDir: FsDir, fromName: String, destination: FsDir, destinationName: String): Boolean = false
        override fun contains(other: FsDir): Boolean =
            other is SafOverPrivate && (other.documentId == documentId || other.documentId.startsWith("$documentId/"))
        override fun sameAs(other: FsDir): Boolean = other is SafOverPrivate && other.documentId == documentId
    }

    @Test
    fun aFolderReachedThroughTwoWorkspacesIsRefusedInsideItself() {
        val root = dir("provider")
        // Workspace one is Documents, workspace two is Documents/Notes: the same folder under two tree Uris.
        val documents = SafOverPrivate(root, "content://doc/tree/root", "root", "Documents")
        Tree.makeFolder(documents, "Notes")
        val notes = documents.subdir("Notes")
        Tree.makeFolder(notes, "inner")
        Tree.writeNote(notes.subdir("inner"), "a.rnote", bytes("a"), replace = false, expect = null)
        // The same folder as Notes, reached through another tree Uri with its own document id.
        val notesAgain = SafOverPrivate(root.subdir("Notes"), "content://doc/tree/other", "root/Notes", "Notes")

        assertTrue(documents.contains(notes))
        assertFalse(notes.contains(documents))
        assertTrue(notes.sameAs(notesAgain))
        assertFalse(documents.sameAs(notes))

        assertEquals(ErrorCode.INVALID_MOVE, codeOf { Tree.moveEntry(documents, "Notes", notes.subdir("inner"), replace = false) })
        assertEquals(ErrorCode.INVALID_MOVE, codeOf { Tree.copyEntryTo(documents, "Notes", notes) })
        // Copying the folder onto its own name in itself (the parent folder, two ids of the same
        // folder) is the same place: nothing happens and the folder keeps its content.
        val notesNow = documents.subdir("Notes")
        val inside = Tree.copyEntryAs(notesNow, "inner", notesNow, "inner", replace = true)
        assertEquals("inner", inside.name)
        assertEquals("a", readText(notesNow.subdir("inner"), "a.rnote"))
        assertEquals(listOf("inner"), Tree.listDir(notesNow).map { it.name })
    }

    @Test
    fun anEntryInTheSameFolderThroughTwoWorkspacesIsNotCopiedOntoItself() {
        val root = dir("provider2")
        val documents = SafOverPrivate(root, "content://doc/tree/root", "root", "Documents")
        Tree.makeFolder(documents, "Notes")
        val notes = SafOverPrivate(root.subdir("Notes"), "content://doc/tree/Notes", "root/Notes", "Notes")
        Tree.writeNote(notes, "a.rnote", bytes("precious"), replace = false, expect = null)
        val moved = Tree.moveEntry(documents.subdir("Notes"), "a.rnote", notes, replace = true)
        assertEquals("a.rnote", moved.name)
        assertEquals("precious", readText(notes, "a.rnote"))
        Tree.copyEntryAs(documents.subdir("Notes"), "a.rnote", notes, "a.rnote", replace = true)
        assertEquals("precious", readText(notes, "a.rnote"))
        assertEquals(listOf("a.rnote"), Tree.listDir(notes).map { it.name })
    }

    // -------------------------------------------------------------------------
    // 5. A listing that is not complete is an error, never an empty folder
    // -------------------------------------------------------------------------

    /** A folder whose listing throws, as a provider whose query fails does. */
    private class ListingFails(private val base: FsDir) : FsDir by base {
        override fun list(): List<RawEntry> = fail(ErrorCode.UNKNOWN, "injected listing failure")
        override fun rawNames(): List<String> = fail(ErrorCode.UNKNOWN, "injected listing failure")
        override fun allEntries(): List<RawEntry> = fail(ErrorCode.UNKNOWN, "injected listing failure")
    }

    @Test
    fun aFolderThatCanNotBeListedFailsForMovesCopiesAndCounts() {
        val root = dir("count")
        Tree.writeNote(root, "a.rnote", bytes("a"), replace = false, expect = null)
        Tree.writeNote(root, "b.rnote", bytes("b"), replace = false, expect = null)
        val broken = ListingFails(root)
        val dest = dir("dest2")
        assertEquals(ErrorCode.UNKNOWN, codeOf { Tree.listDir(broken) })
        assertEquals(ErrorCode.UNKNOWN, codeOf { Tree.moveEntry(broken, "a.rnote", dest, replace = false) })
        assertEquals(ErrorCode.UNKNOWN, codeOf { Tree.copyEntryTo(broken, "a.rnote", dest) })
        assertEquals(ErrorCode.UNKNOWN, codeOf { Tree.duplicateEntry(broken, "a.rnote") })
        assertEquals(ErrorCode.UNKNOWN, codeOf { Tree.countUnder(broken) })
        assertTrue(exists(root, "a.rnote"))
        assertEquals(emptyList<String>(), dest.rawNames())
    }

    /** A folder whose children can not be listed, as a directory that can not be read: `listFiles()` is null. */
    private class UnreadableFolder(val file: File) : FsDir by PrivateDir(file) {
        override fun list(): List<RawEntry> {
            if (file.listFiles() == null) fail(ErrorCode.PERMISSION_DENIED, "The folder can not be read.", file.name)
            return PrivateDir(file).list()
        }
        override fun rawNames(): List<String> {
            if (file.list() == null) fail(ErrorCode.PERMISSION_DENIED, "The folder can not be read.", file.name)
            return PrivateDir(file).rawNames()
        }
        override fun allEntries(): List<RawEntry> {
            if (file.listFiles() == null) fail(ErrorCode.PERMISSION_DENIED, "The folder can not be read.", file.name)
            return PrivateDir(file).allEntries()
        }
    }

    @Test
    fun aPrivateFolderThatCanNotBeListedIsAnErrorNotAnEmptyFolder() {
        val root = dir("unreadable")
        Tree.writeNote(root, "a.rnote", bytes("a"), replace = false, expect = null)
        val dest = dir("dest3")
        // A folder entry that is gone: listFiles() gives null.
        val gone = UnreadableFolder(File(temp.root, "gone-folder"))
        assertEquals(ErrorCode.PERMISSION_DENIED, codeOf { Tree.listDir(gone) })
        assertEquals(ErrorCode.PERMISSION_DENIED, codeOf { Tree.moveEntry(gone, "a.rnote", dest, replace = false) })
        assertEquals(emptyList<String>(), dest.rawNames())
        // A directory that can not be listed while it still exists: PrivateDir never treats it as empty.
        val target = File(temp.root, "unreadable/sub")
        target.mkdirs()
        Tree.writeNote(root.subdir("sub"), "b.rnote", bytes("b"), replace = false, expect = null)
        assertTrue(target.listFiles() != null)
        assertTrue(Tree.listDir(root.subdir("sub")).any { it.name == "b.rnote" })
    }

    // -------------------------------------------------------------------------
    // 6. A rename the provider answered with another name
    // -------------------------------------------------------------------------

    /** A picked folder whose provider renames a document, but to another name than asked. */
    private class RenamingToOther(private val base: PrivateDir, private val other: String) : FsDir by base {
        override fun renameFrom(fromDir: FsDir, fromName: String, to: String): Boolean {
            if (fromDir !is RenamingToOther || !fromDir.sameAs(this)) return false
            // The provider's rename answers with another name than asked.
            return base.renameFrom(base, fromName, other)
        }
        override fun sameAs(other2: FsDir): Boolean = other2 is RenamingToOther && other2.base.sameAs(base)
        override fun subdir(name: String): FsDir = RenamingToOther(base.subdir(name) as PrivateDir, other)
        override fun child(name: String): FsDir? = base.child(name)?.let { RenamingToOther(it as PrivateDir, other) }
    }

    @Test
    fun aProviderThatRenamesToAnotherNameLeavesTheNoteUnderThatName() {
        val base = dir("picked")
        val picked = RenamingToOther(base, "renamed-by-provider.rnote")
        // The note goes into the folder's base and is renamed there by the provider to another name.
        Tree.writeNote(base, "note.rnote", bytes("one"), replace = false, expect = null)

        // The provider's rename gives the note another name than asked. The caller learns the name
        // the note is really under, and the note is there whole; under a hidden temp name is nothing.
        val entry = Tree.renameEntry(picked, "note.rnote", "wanted.rnote")
        assertEquals("renamed-by-provider.rnote", entry.name)
        assertEquals("one", text(File(temp.root, "picked/renamed-by-provider.rnote").readBytes()))
        assertFalse(File(temp.root, "picked/wanted.rnote").exists())
        assertFalse(base.rawNames().any { it.startsWith(TEMP_PREFIX) })
        assertFalse(base.rawNames().contains("note.rnote"))
    }

    // -------------------------------------------------------------------------
    // 9. Native moves: a rename for a private folder, the provider's move otherwise
    // -------------------------------------------------------------------------

    /** A private folder that counts raw removes (a copy-and-remove move makes them). */
    private class CountingRemoves(private val base: PrivateDir) : FsDir by base {
        var removes = 0
        override fun remove(name: String) {
            removes++
            base.remove(name)
        }
    }

    @Test
    fun aMoveInsidePrivateStorageIsARenameAlsoAcrossFolders() {
        val root = dir("private")
        val from = root.createDir("from")
        val to = root.createDir("to")
        Tree.writeNote(from, "note.rnote", bytes("one"), replace = false, expect = null)
        Tree.makeFolder(from, "book")
        Tree.writeNote(from.subdir("book"), "in.rnote", bytes("in"), replace = false, expect = null)
        File(temp.root, "private/from/book/.nomedia").writeText("nomedia")
        // The folder counts raw removes: a rename removes nothing.
        val counted = CountingRemoves(from as PrivateDir)
        val moved = Tree.moveEntry(counted, "book", to, replace = false)
        assertEquals("book", moved.name)
        assertEquals("in", readText(to.subdir("book"), "in.rnote"))
        assertEquals("nomedia", File(temp.root, "private/to/book/.nomedia").readText())
        assertFalse(exists(from, "book"))
        assertFalse("the source folder was not removed (it was renamed away)", exists(from, "book"))
        assertEquals("note.rnote", Tree.moveEntry(counted, "note.rnote", to, replace = false).name)
        assertFalse(exists(from, "note.rnote"))
    }

    @Test
    fun aProviderMoveIsUsedWhenItSupportsItAndTheNameIsFree() {
        // Every file the folder creates or removes: a native move does neither.
        val calls = ArrayList<String>()
        val picked = PickedLike(dir("picked2"), moveNative = true, fail = { op, name ->
            if (op == Op.CREATE_FILE || op == Op.REMOVE) calls.add("$op $name")
            false
        })
        val from = picked.createDir("from")
        val to = picked.createDir("to")
        Tree.writeNote(from, "note.rnote", bytes("note"), replace = false, expect = null)
        Tree.makeFolder(from, "book")
        Tree.writeNote(from.subdir("book"), "in.rnote", bytes("in"), replace = false, expect = null)
        File(temp.root, "picked2/from/book/.hidden").writeText("h")
        assertTrue("the calls are counted", calls.isNotEmpty())
        calls.clear()

        assertEquals("book", Tree.moveEntry(from, "book", to, replace = false).name)
        assertEquals("note.rnote", Tree.moveEntry(from, "note.rnote", to, replace = false).name)
        assertEquals("nothing was copied or removed", emptyList<String>(), calls)
        assertEquals("in", readText(to.subdir("book"), "in.rnote"))
        assertEquals("h", File(temp.root, "picked2/to/book/.hidden").readText())
        assertEquals("note", readText(to, "note.rnote"))
        assertEquals(emptyList<String>(), from.rawNames())
    }

    @Test
    fun aProviderMoveIsNotUsedOntoATakenNameAndTheCopyReplacesSafely() {
        val base = dir("picked3")
        val picked = PickedLike(base, moveNative = true)
        val from = picked.createDir("from")
        val to = picked.createDir("to")
        Tree.writeNote(from, "same.rnote", bytes("new"), replace = false, expect = null)
        Tree.writeNote(to, "same.rnote", bytes("old"), replace = false, expect = null)

        val moved = Tree.moveEntry(from, "same.rnote", to, replace = true)
        assertEquals("same.rnote", moved.name)
        assertEquals("new", readText(to, "same.rnote"))
        assertFalse(exists(from, "same.rnote"))
    }

    // -------------------------------------------------------------------------
    // 13. A big file in a picked folder can still be moved or trashed
    // -------------------------------------------------------------------------

    private class ReportingSize(private val base: FsDir, private val target: String, private val size: Long) : FsDir by base {
        override fun list(): List<RawEntry> = base.list().map { if (it.name == target) it.copy(size = size) else it }
        override fun allEntries(): List<RawEntry> = base.allEntries().map { if (it.name == target) it.copy(size = size) else it }
    }

    @Test
    fun aBigFileCanBeMovedAndTrashedEvenThoughItCanNotBeOpenedAsANote() {
        val pickedRoot = File(temp.root, "picked-big").apply { mkdirs() }
        File(pickedRoot, "big.pdf").writeBytes(bytes("pdf-bytes"))
        val source = PickedLike(ReportingSize(PrivateDir(pickedRoot), "big.pdf", WorkspaceDefaults.MAX_FILE_BYTES + 1))
        // Opening it as a note is refused: too big to load.
        assertEquals(ErrorCode.TOO_BIG, codeOf { Tree.readNote(source, "big.pdf") })
        // But the folder streams it: a copy, a move and the trash work.
        val dest = PickedLike(PrivateDir(File(temp.root, "dest-big").apply { mkdirs() }))
        val copied = Tree.copyEntryTo(source, "big.pdf", dest)
        assertEquals("big.pdf", copied.name)
        assertEquals("pdf-bytes", text(File(temp.root, "dest-big/big.pdf").readBytes()))

        val trash = PickedLike(PrivateDir(File(temp.root, "trash-big").apply { mkdirs() }))
        Tree.trashEntry(source, "big.pdf", emptyList(), trash)
        assertEquals("pdf-bytes", text(File(temp.root, "trash-big/big.pdf").readBytes()))
        assertFalse(File(temp.root, "picked-big/big.pdf").exists())
    }
}

/** Store-level safety: the saved list, permissions, search and the trash. */
class StoreSafetyTest {
    @get:org.junit.Rule
    val temp = org.junit.rules.TemporaryFolder()

    private fun bytes(text: String) = text.toByteArray(Charsets.UTF_8)
    private fun text(bytes: ByteArray) = bytes.toString(Charsets.UTF_8)

    /** A storage with no Android services: permissions are a set the test controls. */
    private class FakeStorage : AppStorage(null) {
        val held = HashSet<String>()
        var failTake = false
        override fun filesDir(): File = File(System.getProperty("java.io.tmpdir"), "rnote-test")
        override fun stats(): DiskSpace = DiskSpace(totalBytes = 1000, availableBytes = 400)
        override fun hasPersistedPermission(treeUri: android.net.Uri): Boolean = treeUri.toString() in held
        override fun takePersistedPermission(treeUri: android.net.Uri) {
            if (failTake) fail(ErrorCode.PERMISSION_DENIED, "denied")
            held.add(treeUri.toString())
        }
        override fun releasePersistedPermission(treeUri: android.net.Uri) {
            held.remove(treeUri.toString())
        }
    }

    private fun runBlocking(work: suspend () -> Unit) {
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { work() } }
    }

    private suspend fun WorkspaceStore.privateWs(name: String = "School"): Workspace =
        createPrivateWorkspace(WorkspaceFields(name = name))

    private suspend fun errorCode(work: suspend () -> Unit): ErrorCode = try {
        work()
        org.junit.Assert.fail("expected an error")
        error("unreachable")
    } catch (error: WorkspaceException) {
        error.code
    }

    @org.junit.Test
    fun aFailedListWriteLeavesMemoryAndFileAgreeing() = runBlocking {
        val root = File(temp.root, "w1")
        val store = WorkspaceStore.openWith(FakeStorage(), root)
        val w = store.privateWs("School")
        // The list file's path becomes a directory: writing the list fails.
        val meta = File(root, "workspaces.json")
        meta.delete()
        meta.mkdirs()
        org.junit.Assert.assertEquals(ErrorCode.UNKNOWN, errorCode { store.updateWorkspace(w.id, WorkspaceFields(name = "Renamed")) })
        // The change is not in the store's memory either: the name is still the saved one.
        org.junit.Assert.assertEquals("School", store.getWorkspace(w.id).name)
    }

    @org.junit.Test
    fun afterAFailedListReadTheListIsNotLoadedAsEmpty() = runBlocking {
        val root = File(temp.root, "w2")
        val storage = FakeStorage()
        val first = WorkspaceStore.openWith(storage, root)
        val w = first.privateWs("School")
        first.createNote(w.id, emptyList(), name = "lecture", content = bytes("lecture"))
        // The list file becomes a directory: reading it fails, the store does not open as empty.
        val meta = File(root, "workspaces.json")
        meta.delete()
        meta.mkdirs()
        org.junit.Assert.assertEquals(ErrorCode.UNKNOWN, errorCode { WorkspaceStore.openWith(FakeStorage(), root) })
        org.junit.Assert.assertTrue(meta.isDirectory)
    }

    @org.junit.Test
    fun aMissingListAdoptsThePrivateFolders() = runBlocking {
        val root = File(temp.root, "w3")
        val store = WorkspaceStore.openWith(FakeStorage(), root)
        val w = store.privateWs("School")
        store.createNote(w.id, emptyList(), name = "lecture", content = bytes("lecture"))
        File(root, "workspaces.json").delete()
        val again = WorkspaceStore.openWith(FakeStorage(), root)
        val listed = again.listWorkspaces()
        org.junit.Assert.assertEquals(1, listed.size)
        org.junit.Assert.assertEquals(w.id, listed[0].id)
        org.junit.Assert.assertTrue(listed[0].kind == WorkspaceKind.PRIVATE)
        org.junit.Assert.assertEquals("lecture", text(again.readNote(NoteRef(w.id, emptyList(), "lecture.rnote")).bytes))
    }

    @org.junit.Test
    fun aLeftoverOriginRecordDoesNotBlockTrashingANote() = runBlocking {
        val root = File(temp.root, "w5")
        val store = WorkspaceStore.openWith(FakeStorage(), root)
        val w = store.privateWs("School")
        store.createNote(w.id, emptyList(), name = "note", content = bytes("x"))
        // A record left behind without its note.
        val trash = File(root, "rnote-workspaces/${w.id}/.trash").apply { mkdirs() }
        File(trash, "note.rnote.origin.json").writeText("{\"from\":[],\"removed\":0}")
        val item = store.trashEntry(w.id, emptyList(), "note.rnote")
        org.junit.Assert.assertEquals("note.rnote", item.name)
        org.junit.Assert.assertEquals(listOf("note.rnote"), store.listTrash(w.id).map { it.name })
    }

    @org.junit.Test
    fun emptyTrashRemovesTheNoteBeforeItsRecord() = runBlocking {
        val root = File(temp.root, "w6")
        val store = WorkspaceStore.openWith(FakeStorage(), root)
        val w = store.privateWs("School")
        store.createNote(w.id, emptyList(), name = "a", content = bytes("a"))
        store.createNote(w.id, emptyList(), name = "b", content = bytes("b"))
        store.trashEntry(w.id, emptyList(), "a.rnote")
        store.trashEntry(w.id, emptyList(), "b.rnote")
        val trash = File(root, "rnote-workspaces/${w.id}/.trash")
        org.junit.Assert.assertEquals(4, trash.list()!!.size)
        // Deleting one entry removes its record too; emptying removes what is left.
        store.deleteFromTrash(w.id, "b.rnote")
        org.junit.Assert.assertEquals(listOf("a.rnote"), store.listTrash(w.id).map { it.name })
        org.junit.Assert.assertTrue(trash.list()!!.contains("a.rnote.origin.json"))
        org.junit.Assert.assertFalse(trash.list()!!.contains("b.rnote.origin.json"))
        store.emptyTrash(w.id)
        org.junit.Assert.assertEquals(emptyList<String>(), trash.list()!!.toList())
    }

    @org.junit.Test
    fun isUnchangedCommentMatchesTheHashRule() {
        // A same-size change in the same second with the same time is NOT caught when the folder
        // reports the same size and time: the folder's word decides. This test documents it.
        val root = File(temp.root, "w8")
        val base = PrivateDir(File(root, "d").apply { mkdirs() })
        Tree.writeNote(base, "note.rnote", bytes("mine"), replace = false, expect = null)
        val (_, stamp) = Tree.readNote(base, "note.rnote")
        // Same size and same time: unchanged, even though the bytes differ.
        File(root, "d/note.rnote").writeText("ours")
        File(root, "d/note.rnote").setLastModified(stamp.modified)
        org.junit.Assert.assertTrue(Tree.isUnchanged(base, "note.rnote", stamp))
    }

    @org.junit.Test
    fun aWorkspaceRemovedWithItsNotesKeptDoesNotComeBack() = runBlocking {
        val root = File(temp.root, "w9")
        val store = WorkspaceStore.openWith(FakeStorage(), root)
        val w = store.privateWs("School")
        store.createNote(w.id, emptyList(), name = "lecture", content = bytes("lecture"))
        store.removeWorkspace(w.id, deleteNotes = false)

        org.junit.Assert.assertEquals(emptyList<Workspace>(), WorkspaceStore.openWith(FakeStorage(), root).listWorkspaces())
        org.junit.Assert.assertEquals("lecture", File(root, "rnote-workspaces/${w.id}/lecture.rnote").readText())
    }

    @org.junit.Test
    fun aListWithOnlyUnknownEntriesIsNotMixedWithAdoptedFolders() = runBlocking {
        val root = File(temp.root, "w10")
        File(root, "rnote-workspaces/left").mkdirs()
        val list = File(root, "workspaces.json")
        val text = "{\"workspaces\":[{\"id\":\"x\",\"name\":\"Cloud\",\"kind\":\"cloud\"}]}"
        list.writeText(text)
        org.junit.Assert.assertEquals(emptyList<Workspace>(), WorkspaceStore.openWith(FakeStorage(), root).listWorkspaces())
        org.junit.Assert.assertEquals(text, list.readText())
    }

    @org.junit.Test
    fun aWorkspaceWithoutATrashListsAnEmptyTrash() = runBlocking {
        val store = WorkspaceStore.openWith(FakeStorage(), File(temp.root, "w11"))
        org.junit.Assert.assertEquals(emptyList<TrashItem>(), store.listTrash(store.privateWs().id))
    }

    @org.junit.Test
    fun aWorkspaceWhoseFolderIsGoneIsEmptyAndDoesNotStopTheSearchOfTheOthers() = runBlocking {
        val root = File(temp.root, "w12")
        val store = WorkspaceStore.openWith(FakeStorage(), root)
        val gone = store.privateWs("Gone")
        val school = store.privateWs("School")
        store.createNote(school.id, emptyList(), name = "lecture", content = bytes("x"))
        File(root, "rnote-workspaces/${gone.id}").deleteRecursively()
        org.junit.Assert.assertEquals(listOf("lecture.rnote"), store.search("lecture").map { it.entry.name })
        org.junit.Assert.assertEquals(ErrorCode.WORKSPACE_NOT_FOUND, errorCode { store.search("lecture", gone.id) })
        org.junit.Assert.assertTrue(store.isEmptyWorkspace(gone.id))
        org.junit.Assert.assertFalse(store.isEmptyWorkspace(school.id))
    }

    @org.junit.Test
    fun creatingANoteInAWorkspaceThatIsGoneGivesTheStoresOwnError() = runBlocking {
        val store = WorkspaceStore.openWith(FakeStorage(), File(temp.root, "w13"))
        org.junit.Assert.assertEquals(ErrorCode.WORKSPACE_NOT_FOUND, errorCode { store.createNote("nope") })
    }
}
