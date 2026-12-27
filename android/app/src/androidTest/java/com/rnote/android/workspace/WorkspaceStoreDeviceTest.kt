package com.rnote.android.workspace

import android.content.Context
import android.os.Bundle
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The workspace storage on a real device: private workspaces in the app's files directory, and a
 * picked folder through a real DocumentsProvider ([TestDocumentsProvider]) queried with
 * DocumentsContract.
 *
 * A test has no system folder picker, so the persisted permission the picker would have granted is
 * supplied by [TestStorage]. The provider is a plain ContentProvider (see [TestDocumentsProvider]),
 * because the platform only lets an app holding MANAGE_DOCUMENTS query a real DocumentsProvider.
 */
@RunWith(AndroidJUnit4::class)
class WorkspaceStoreDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** The app the store runs in. */
    private val context: Context get() = instrumentation.targetContext

    /** The test APK's own files directory, where the provider's folder lives. */

    private fun runBlocking(work: suspend () -> Unit) {
        kotlinx.coroutines.runBlocking { withContext(Dispatchers.Default) { work() } }
    }

    private fun bytes(text: String) = text.toByteArray(Charsets.UTF_8)
    private fun text(bytes: ByteArray) = bytes.toString(Charsets.UTF_8)

    private suspend fun errorCode(work: suspend () -> Unit): ErrorCode = try {
        work()
        fail("expected a WorkspaceException")
        error("unreachable")
    } catch (error: WorkspaceException) {
        error.code
    }

    @Before
    fun cleanStorage() {
        File(context.filesDir, "rnote-workspaces").deleteRecursively()
        File(context.filesDir, "workspaces.json").delete()
        // The provider runs in its own process with its own folder, so it is emptied through it.
        val root = SafDir(context.contentResolver, TestDocumentsProvider.ROOT_ID, "root", treeUri())
        for (name in root.rawNames()) try {
            root.remove(name)
        } catch (_: Exception) {
        }
    }

    private fun treeUri(): Uri =
        DocumentsContract.buildTreeDocumentUri(TestDocumentsProvider.authority(), TestDocumentsProvider.ROOT_ID)

    /** The persisted permission the system folder picker would have granted. */
    private inner class TestStorage(context: Context, var granted: Boolean = true) : AppStorage(context) {
        val released = ArrayList<Uri>()
        val taken = ArrayList<Uri>()
        private val held = HashSet<Uri>()

        /** A grant the picker gave: granted and not released since. */
        override fun hasPersistedPermission(treeUri: Uri): Boolean = granted && treeUri !in released

        override fun takePersistedPermission(treeUri: Uri) {
            taken.add(treeUri)
            held.add(treeUri)
        }

        override fun releasePersistedPermission(treeUri: Uri) {
            released.add(treeUri)
        }
    }

    private fun storeWith(granted: Boolean = true): Pair<WorkspaceStore, TestStorage> {
        val storage = TestStorage(context, granted)
        return WorkspaceStore.openWith(storage, context.filesDir) to storage
    }


    @Test
    fun privateWorkspaceNotesFoldersTrashAndSearchOnTheDevice() = runBlocking {
        val store = WorkspaceStore.open(context)
        val workspace = store.createPrivateWorkspace(WorkspaceFields(name = "School", color = "#ff00aa", icon = "book"))
        assertEquals(WorkspaceKind.PRIVATE, workspace.kind)
        assertEquals(Permission.PRIVATE, workspace.permission)
        assertEquals("School", workspace.name)

        store.createFolder(workspace.id, emptyList(), "term 1")
        val note = store.createNote(workspace.id, listOf("term 1"), name = "lecture", content = bytes("v1"))
        assertEquals("lecture.rnote", note.name)
        val ref = NoteRef(workspace.id, listOf("term 1"), note.name)
        val open = store.readNote(ref)
        assertEquals("v1", text(open.bytes))

        val saved = store.writeNote(ref, bytes("v2"), expect = open.stamp)
        assertEquals(2L, saved.size)
        assertEquals(sha256Of(bytes("v2")).toList(), saved.hash.toList())
        assertEquals("v2", text(store.readNote(ref).bytes))
        assertTrue(store.isUnchanged(ref, saved))
        // A stamp with another time (or size) is checked by the hash: different bytes are a change.
        assertFalse(store.isUnchanged(ref, open.stamp.copy(modified = open.stamp.modified + 1)))
        assertEquals(
            ErrorCode.MODIFIED,
            errorCode { store.writeNote(ref, bytes("v3"), expect = open.stamp.copy(modified = open.stamp.modified + 1)) },
        )

        assertEquals(listOf("lecture.rnote"), store.listEntries(workspace.id, listOf("term 1"), EntryFilter.NOTES).map { it.name })
        assertEquals(listOf("term 1"), store.listEntries(workspace.id, emptyList(), EntryFilter.FOLDERS).map { it.name })

        val trashed = store.trashEntry(workspace.id, listOf("term 1"), "lecture.rnote")
        assertEquals("lecture.rnote", trashed.name)
        assertEquals(listOf("lecture.rnote"), store.listTrash(workspace.id).map { it.name })
        val restored = store.restoreFromTrash(workspace.id, "lecture.rnote")
        assertEquals(listOf("term 1"), restored.segments)
        assertEquals("v2", text(store.readNote(ref).bytes))

        assertEquals(1, store.search("leCture", workspace.id).size)
        assertTrue(store.search("nothing", workspace.id).isEmpty())
        assertEquals(DeletionPreview(notes = 1, others = 0, folders = 1), store.deletionPreview(workspace.id))

        // The list survives a restart of the store.
        val again = WorkspaceStore.open(context)
        assertEquals(listOf("School"), again.listWorkspaces().map { it.name })
        assertEquals("book", again.getWorkspace(workspace.id).icon)
    }

    @Test
    fun aPickedFolderThroughTheSafProviderWorks() = runBlocking {
        val (store, storage) = storeWith(granted = true)
        val uri = treeUri()
        val workspace = store.addFolderWorkspace(uri, WorkspaceFields(name = "Disk"))
        assertEquals(WorkspaceKind.FOLDER, workspace.kind)
        assertEquals(Permission.GRANTED, workspace.permission)
        assertEquals(workspace.id, store.workspaceForFolder(uri)?.id)
        assertNotNull(store.folderName(workspace.id))
        assertTrue(store.folderName(workspace.id)!!.isNotEmpty())

        store.createFolder(workspace.id, emptyList(), "notes")
        val created = store.createNote(workspace.id, listOf("notes"), name = "lecture", content = bytes("hello world"))
        assertEquals("lecture.rnote", created.name)
        val ref = NoteRef(workspace.id, listOf("notes"), "lecture.rnote")
        val open = store.readNote(ref)
        assertEquals("hello world", text(open.bytes))
        val saved = store.writeNote(ref, bytes("second version"), expect = open.stamp)
        assertEquals("second version".length.toLong(), saved.size)
        assertEquals("second version", text(store.readNote(ref).bytes))

        assertEquals("lecture - 1.rnote", store.duplicateEntry(workspace.id, listOf("notes"), "lecture.rnote").name)
        assertEquals(
            listOf("lecture - 1.rnote", "lecture.rnote"),
            store.listEntries(workspace.id, listOf("notes"), EntryFilter.NOTES).map { it.name },
        )

        val renamed = store.renameEntry(workspace.id, listOf("notes"), "lecture.rnote", "talk.rnote")
        assertEquals("talk.rnote", renamed.name)
        assertEquals("second version", text(store.readNote(NoteRef(workspace.id, listOf("notes"), "talk.rnote")).bytes))

        val trashed = store.trashEntry(workspace.id, listOf("notes"), "talk.rnote")
        assertEquals("talk.rnote", trashed.name)
        assertEquals(listOf("talk.rnote"), store.listTrash(workspace.id).map { it.name })
        val restored = store.restoreFromTrash(workspace.id, "talk.rnote")
        assertEquals(listOf("notes"), restored.segments)
        assertEquals("second version", text(store.readNote(NoteRef(workspace.id, listOf("notes"), "talk.rnote")).bytes))
        assertEquals(1, store.search("talk", workspace.id).size)
        assertEquals(DeletionPreview(0, 0, 0), store.deletionPreview(workspace.id))

        // A folder moved into another folder of the picked workspace keeps its content.
        store.createFolder(workspace.id, emptyList(), "archive")
        val moved = store.moveEntry(EntryRef(workspace.id, emptyList(), "archive"), EntryRef(workspace.id, listOf("notes"), ""))
        assertEquals("archive", moved.name)
        assertEquals(listOf("archive"), store.listEntries(workspace.id, listOf("notes"), EntryFilter.FOLDERS).map { it.name })
        assertEquals(listOf("notes"), store.listEntries(workspace.id, emptyList(), EntryFilter.FOLDERS).map { it.name })

        // Losing the permission makes the workspace stay listed, with its state, and refuse access.
        storage.granted = false
        assertEquals(Permission.DENIED, store.listWorkspaces().first { it.id == workspace.id }.permission)
        assertEquals(ErrorCode.NEEDS_PERMISSION, errorCode { store.listFolder(workspace.id) })
        storage.granted = true
        assertEquals(Permission.GRANTED, store.listWorkspaces().first { it.id == workspace.id }.permission)
        assertEquals(listOf("archive", "lecture - 1.rnote", "talk.rnote"), store.listFolder(workspace.id, listOf("notes")).map { it.name })

        // Removing the workspace forgets it; the folder and its files stay.
        store.removeWorkspace(workspace.id, deleteNotes = true)
        assertEquals(emptyList<Workspace>(), store.listWorkspaces())
        // The folder and its files are still in the provider.
        val kept = SafDir(context.contentResolver, TestDocumentsProvider.ROOT_ID, "root", treeUri()).subdir("notes").rawNames()
        assertTrue("talk.rnote" in kept)
        assertNull(WorkspaceStore.openWith(storage, context.filesDir).listWorkspaces().firstOrNull { it.id == workspace.id })
    }

    @Test
    fun aPickedFolderWritesInPlaceAndReportsAVerifyFailure() = runBlocking {
        val (store, _) = storeWith(granted = true)
        val workspace = store.addFolderWorkspace(treeUri(), WorkspaceFields(name = "Disk"))
        val created = store.createNote(workspace.id, emptyList(), name = "note", content = bytes("previous"))
        val ref = NoteRef(workspace.id, emptyList(), created.name)

        store.writeNote(ref, bytes("new content"), expect = null)
        assertEquals("new content", text(store.readNote(ref).bytes))

        // A provider that reads a written file back one byte short makes the read-back differ:
        // VERIFY_FAILED. The provider does that for documents whose name starts with "flaky".
        val plain = store.createNote(workspace.id, emptyList(), name = "plain", content = bytes("previous"))
        val flakyRef = NoteRef(workspace.id, emptyList(), store.renameEntry(workspace.id, emptyList(), plain.name, "flaky.rnote").name)
        assertEquals(ErrorCode.VERIFY_FAILED, errorCode { store.writeNote(flakyRef, bytes("something else"), expect = null) })
        // The provider stored what was written; only its read-back is one byte short.
        assertEquals("something els", text(store.readNote(flakyRef).bytes))
    }

    @Test
    fun movesAndCopiesWorkBothWaysBetweenAPrivateAndAPickedWorkspaceOnTheDevice() = runBlocking {
        val (store, _) = storeWith(granted = true)
        val private = store.createPrivateWorkspace(WorkspaceFields(name = "Private"))
        // A subfolder of the provider as its own tree, so the workspace has a folder of its own.
        val root = SafDir(context.contentResolver, TestDocumentsProvider.ROOT_ID, "root", treeUri())
        root.createDir("shared")
        val sharedUri = DocumentsContract.buildTreeDocumentUri(TestDocumentsProvider.authority(), "shared")
        val picked = store.addFolderWorkspace(sharedUri, WorkspaceFields(name = "Picked"))

        // private -> picked: file and folder
        store.createNote(private.id, emptyList(), name = "plan", content = bytes("plan"))
        store.createFolder(private.id, emptyList(), "book")
        store.createNote(private.id, listOf("book"), name = "a", content = bytes("in-a"))
        store.createNote(private.id, listOf("book"), name = "b", content = bytes("in-b"))
        assertEquals("plan.rnote", store.moveEntry(EntryRef(private.id, emptyList(), "plan.rnote"), EntryRef(picked.id, emptyList(), "plan.rnote")).name)
        assertEquals("plan", text(store.readNote(NoteRef(picked.id, emptyList(), "plan.rnote")).bytes))
        assertEquals(emptyList<String>(), store.listEntries(private.id, emptyList(), EntryFilter.NOTES).map { it.name })
        assertEquals("book", store.moveEntry(EntryRef(private.id, emptyList(), "book"), EntryRef(picked.id, emptyList(), "book")).name)
        assertEquals("in-a", text(store.readNote(NoteRef(picked.id, listOf("book"), "a.rnote")).bytes))
        assertEquals("in-b", text(store.readNote(NoteRef(picked.id, listOf("book"), "b.rnote")).bytes))
        assertEquals(emptyList<String>(), store.listEntries(private.id, emptyList(), EntryFilter.FOLDERS).map { it.name })

        // picked -> private: file and folder
        assertEquals("plan.rnote", store.moveEntry(EntryRef(picked.id, emptyList(), "plan.rnote"), EntryRef(private.id, emptyList(), "plan.rnote")).name)
        assertEquals("plan", text(store.readNote(NoteRef(private.id, emptyList(), "plan.rnote")).bytes))
        assertEquals(emptyList<String>(), store.listEntries(picked.id, emptyList(), EntryFilter.NOTES).map { it.name })
        assertEquals("book", store.moveEntry(EntryRef(picked.id, emptyList(), "book"), EntryRef(private.id, emptyList(), "book")).name)
        assertEquals("in-b", text(store.readNote(NoteRef(private.id, listOf("book"), "b.rnote")).bytes))
        assertEquals(emptyList<String>(), store.listEntries(picked.id, emptyList(), EntryFilter.FOLDERS).map { it.name })

        // copies both ways
        assertEquals("plan.rnote", store.copyEntry(EntryRef(private.id, emptyList(), "plan.rnote"), EntryRef(picked.id, emptyList(), "plan.rnote")).name)
        assertEquals("plan", text(store.readNote(NoteRef(picked.id, emptyList(), "plan.rnote")).bytes))
        assertEquals("plan - 1.rnote", store.copyEntry(EntryRef(picked.id, emptyList(), "plan.rnote"), EntryRef(private.id, emptyList(), "plan.rnote")).name)
        assertEquals("plan", text(store.readNote(NoteRef(private.id, emptyList(), "plan - 1.rnote")).bytes))
        assertEquals("book", store.copyEntry(EntryRef(private.id, emptyList(), "book"), EntryRef(picked.id, emptyList(), "book")).name)
        assertEquals("in-a", text(store.readNote(NoteRef(picked.id, listOf("book"), "a.rnote")).bytes))
        // The originals are still there.
        assertEquals("plan", text(store.readNote(NoteRef(private.id, emptyList(), "plan.rnote")).bytes))
    }

    @Test
    fun aFolderPermissionIsReleasedOnlyWhenNoWorkspaceUsesIt() = runBlocking {
        val (store, storage) = storeWith(granted = true)
        val root = SafDir(context.contentResolver, TestDocumentsProvider.ROOT_ID, "root", treeUri())
        root.createDir("one")
        root.createDir("two")
        val one = DocumentsContract.buildTreeDocumentUri(TestDocumentsProvider.authority(), "one")
        val two = DocumentsContract.buildTreeDocumentUri(TestDocumentsProvider.authority(), "two")

        // Two workspaces on the same folder: removing one keeps the permission.
        val a = store.addFolderWorkspace(one, WorkspaceFields(name = "A"))
        val b = store.addFolderWorkspace(one, WorkspaceFields(name = "B"))
        store.removeWorkspace(a.id)
        assertEquals(emptyList<Uri>(), storage.released.toList())
        store.removeWorkspace(b.id)
        assertEquals(listOf(one), storage.released.toList())

        // Reassigning a workspace to another folder releases the old one when nobody else uses it.
        storage.released.clear()
        val c = store.addFolderWorkspace(one, WorkspaceFields(name = "C"))
        val d = store.addFolderWorkspace(one, WorkspaceFields(name = "D"))
        store.reassignFolder(c.id, two)
        // D still uses "one": the permission stays for it.
        assertEquals(emptyList<Uri>(), storage.released.toList())
        store.reassignFolder(d.id, two)
        assertEquals(listOf(one), storage.released.toList())
        // Reassigning to the folder it already has releases nothing.
        storage.released.clear()
        store.reassignFolder(c.id, two)
        assertEquals(emptyList<Uri>(), storage.released.toList())
    }

    @Test
    fun copyingANoteOntoItselfInAPickedFolderKeepsItWhole() = runBlocking {
        // A picked folder opens a file with "wt", which empties it. Copying a note onto its own
        // place must be recognised before anything is opened, or the only copy is lost.
        val (store, _) = storeWith(granted = true)
        val workspace = store.addFolderWorkspace(treeUri(), WorkspaceFields(name = "Disk"))
        val created = store.createNote(workspace.id, emptyList(), name = "precious", content = bytes("keep me"))
        val ref = EntryRef(workspace.id, emptyList(), created.name)

        val report = store.copyNoteAs(ref, EntryRef(workspace.id, emptyList(), created.name), replace = true)
        assertEquals("precious.rnote", report.name)
        assertEquals(
            "keep me",
            text(store.readNote(NoteRef(workspace.id, emptyList(), "precious.rnote")).bytes),
        )
        assertEquals(listOf("precious.rnote"), store.listEntries(workspace.id, emptyList(), EntryFilter.NOTES).map { it.name })
    }

    @Test
    fun workspaceAndItsSubfolderAreRecognisedAsNestedWhenBothArePicked() = runBlocking {
        // One workspace is the provider root (Documents) and another a subfolder (Documents/Notes).
        // Both are picked folders; the nested one is not a different place for the same folder.
        val (store, _) = storeWith(granted = true)
        val root = SafDir(context.contentResolver, TestDocumentsProvider.ROOT_ID, "root", treeUri())
        root.createDir("Notes")
        val notesUri = DocumentsContract.buildTreeDocumentUri(TestDocumentsProvider.authority(), "Notes")
        val outer = store.addFolderWorkspace(treeUri(), WorkspaceFields(name = "Outer"))
        val inner = store.addFolderWorkspace(notesUri, WorkspaceFields(name = "Inner"))
        store.createNote(outer.id, emptyList(), name = "precious", content = bytes("keep me"))

        // The folder Notes can not be moved or copied into itself (it is inside Outer).
        assertEquals(ErrorCode.INVALID_MOVE, errorCode {
            store.moveEntry(EntryRef(outer.id, emptyList(), "Notes"), EntryRef(inner.id, emptyList(), "Notes"))
        })
        assertEquals(ErrorCode.INVALID_MOVE, errorCode {
            store.copyEntry(EntryRef(outer.id, emptyList(), "Notes"), EntryRef(inner.id, emptyList(), "Notes"))
        })
        assertEquals(listOf("Notes", "precious.rnote"), store.listFolder(outer.id).map { it.name })
        // A note in Inner copied in Outer onto the same name stays whole (the same place through
        // two workspaces: they are different folders though, so this copies under a free name).
        store.createNote(inner.id, emptyList(), name = "inner", content = bytes("inner note"))
        val copied = store.copyEntry(EntryRef(inner.id, emptyList(), "inner.rnote"), EntryRef(outer.id, emptyList(), "inner.rnote"))
        assertEquals("inner.rnote", copied.name)
        assertEquals("inner note", text(store.readNote(NoteRef(outer.id, emptyList(), "inner.rnote")).bytes))
        assertEquals("inner note", text(store.readNote(NoteRef(inner.id, emptyList(), "inner.rnote")).bytes))
    }

    @Test
    fun settingTheFolderAWorkspaceAlreadyHasKeepsItsPermission() = runBlocking {
        val (store, storage) = storeWith(granted = true)
        val folderUri = treeUri()
        val workspace = store.addFolderWorkspace(folderUri, WorkspaceFields(name = "Disk"))
        // The same folder again: the permission must not be taken again and then released.
        val again = store.setWorkspaceFolder(workspace.id, folderUri)
        assertEquals(workspace.id, again.id)
        assertEquals(WorkspaceKind.FOLDER, again.kind)
        assertEquals(Permission.GRANTED, again.permission)
        // The old bug released it: the workspace is still usable and reading the folder works.
        assertEquals(Permission.GRANTED, store.workspacePermission(workspace.id))
        assertEquals(emptyList<FolderEntry>(), store.listFolder(workspace.id))
    }

    @Test
    fun aProviderWithMoveSupportMovesItsDocuments() = runBlocking {
        // TestDocumentsProvider says it supports moving, so a folder moved into another folder of
        // the same picked workspace goes by DocumentsContract.moveDocument, hidden files included.
        val (store, _) = storeWith(granted = true)
        val workspace = store.addFolderWorkspace(treeUri(), WorkspaceFields(name = "Disk"))
        store.createFolder(workspace.id, emptyList(), "from")
        store.createFolder(workspace.id, emptyList(), "to")
        store.createFolder(workspace.id, listOf("from"), "book")
        store.createNote(workspace.id, listOf("from", "book"), name = "in", content = bytes("in"))
        val moved = store.moveEntry(EntryRef(workspace.id, listOf("from"), "book"), EntryRef(workspace.id, listOf("to"), "book"))
        assertEquals("book", moved.name)
        assertEquals(listOf("to"), moved.segments)
        assertEquals("in", text(store.readNote(NoteRef(workspace.id, listOf("to", "book"), "in.rnote")).bytes))
        assertEquals(emptyList<String>(), store.listFolder(workspace.id, listOf("from")).map { it.name })
        // What the platform really sends to DocumentsContract.moveDocument: the source parent is
        // "parentUri" and the target parent is the TARGET_URI extra (recorded by the provider).
        val extras = SafDir(context.contentResolver, TestDocumentsProvider.ROOT_ID, "root", treeUri())
            .openRead(".provider-move-extras.txt").use { it.readBytes() }.toString(Charsets.UTF_8)
        assertTrue("extras: $extras", extras.contains("parentUri=") && extras.contains("from"))
        assertTrue("extras: $extras", extras.contains("android.content.extra.TARGET_URI=") && extras.contains("to\n"))
    }

    private fun providerRoot() = SafDir(context.contentResolver, TestDocumentsProvider.ROOT_ID, "root", treeUri())

    private fun read(dir: FsDir, name: String): String = text(dir.openRead(name).use { it.readBytes() })

    @Test
    fun aFileTooBigToOpenCanBeTrashedInAPickedFolder() = runBlocking {
        val (store, _) = storeWith(granted = true)
        val workspace = store.addFolderWorkspace(treeUri(), WorkspaceFields(name = "Disk"))
        val root = providerRoot()
        // The provider reports a size above the limit for names starting with "huge".
        root.createFile("huge.pdf") { out -> out.write(bytes("pdf")) }
        // Without the provider's move the file is copied, which must not stop at the limit either.
        root.createFile(".provider-fail-always-move") { }
        assertEquals(ErrorCode.TOO_BIG, errorCode { store.readNote(NoteRef(workspace.id, emptyList(), "huge.pdf")) })
        assertEquals("huge.pdf", store.trashEntry(workspace.id, emptyList(), "huge.pdf").name)
        assertFalse("huge.pdf" in root.rawNames())
        assertEquals("pdf", read(root.subdir(".trash"), "huge.pdf"))
    }

    @Test
    fun twoNotesOfOneNameGoThroughTheTrashOfAPickedFolder() = runBlocking {
        val (store, _) = storeWith(granted = true)
        val id = store.addFolderWorkspace(treeUri(), WorkspaceFields(name = "Disk")).id
        for (content in listOf("first", "second")) {
            store.createNote(id, emptyList(), name = "note", content = bytes(content))
            store.trashEntry(id, emptyList(), "note.rnote")
        }
        val trash = providerRoot().subdir(".trash")
        assertEquals("first", read(trash, "note.rnote"))
        assertEquals("second", read(trash, "note - 1.rnote"))

        store.createNote(id, emptyList(), name = "note", content = bytes("third"))
        val restored = store.restoreFromTrash(id, "note.rnote")
        assertEquals("first", read(providerRoot(), restored.name))
        assertEquals("third", read(providerRoot(), "note.rnote"))
        assertEquals(listOf("note - 1.rnote"), store.listTrash(id).map { it.name })
    }

    @Test
    fun aMoveTheProviderRefusesIsCopied() = runBlocking {
        val (store, _) = storeWith(granted = true)
        val id = store.addFolderWorkspace(treeUri(), WorkspaceFields(name = "Disk")).id
        store.createFolder(id, emptyList(), "to")
        store.createNote(id, emptyList(), name = "note", content = bytes("the note"))
        providerRoot().createFile(".provider-fail-always-move") { }
        store.moveEntry(EntryRef(id, emptyList(), "note.rnote"), EntryRef(id, listOf("to"), ""))
        assertEquals("the note", read(providerRoot().subdir("to"), "note.rnote"))
        assertFalse("note.rnote" in providerRoot().rawNames())
    }

    @Test
    fun aMoveThatGivesAnotherNameSaysWhereTheFileIs() = runBlocking {
        // The provider moves "odd.rnote" as "moved-odd.rnote" and keeps that name on the way back.
        val (store, _) = storeWith(granted = true)
        val id = store.addFolderWorkspace(treeUri(), WorkspaceFields(name = "Disk")).id
        store.createFolder(id, emptyList(), "from")
        store.createFolder(id, emptyList(), "to")
        store.createNote(id, listOf("from"), name = "odd", content = bytes("the note"))
        val message = try {
            store.moveEntry(EntryRef(id, listOf("from"), "odd.rnote"), EntryRef(id, listOf("to"), ""))
            "no error"
        } catch (error: WorkspaceException) {
            error.message
        }
        assertTrue(message, message.contains("\"moved-odd.rnote\" in \"from\""))
        assertEquals("the note", read(providerRoot().subdir("from"), "moved-odd.rnote"))
        assertEquals(emptyList<String>(), providerRoot().subdir("to").rawNames())
    }

    @Test
    fun aSearchOfEverythingSkipsAFolderWithoutPermission() = runBlocking {
        val (store, storage) = storeWith(granted = true)
        val picked = store.addFolderWorkspace(treeUri(), WorkspaceFields(name = "Disk"))
        val own = store.createPrivateWorkspace(WorkspaceFields(name = "Own"))
        store.createNote(picked.id, emptyList(), name = "lecture", content = bytes("a"))
        store.createNote(own.id, emptyList(), name = "lecture", content = bytes("b"))
        assertEquals(2, store.search("lecture").size)
        storage.granted = false
        assertEquals(listOf(own.id), store.search("lecture").map { it.workspace })
        assertEquals(ErrorCode.NEEDS_PERMISSION, errorCode { store.search("lecture", picked.id) })
    }

    @Test
    fun aFolderThatIsNotListedInFullIsNeverMovedOrTakenAsEmpty() = runBlocking {
        val (store, _) = storeWith(granted = true)
        val id = store.addFolderWorkspace(treeUri(), WorkspaceFields(name = "Disk")).id
        val own = store.createPrivateWorkspace(WorkspaceFields(name = "Own")).id
        val root = providerRoot()
        // Moving has to copy, so the content of the folder is listed.
        root.createFile(".provider-fail-always-move") { }
        for (broken in listOf("list-null", "list-loading", "list-error", "list-no-id", "list-no-name")) {
            root.createDir("plain").createFile("a.rnote") { out -> out.write(bytes(broken)) }
            assertTrue(root.renameFrom(root, "plain", broken))
            errorCode { store.moveEntry(EntryRef(id, emptyList(), broken), EntryRef(own, emptyList(), "")) }
            errorCode { store.trashEntry(id, emptyList(), broken) }
            val tree = DocumentsContract.buildTreeDocumentUri(TestDocumentsProvider.authority(), broken)
            val inside = store.addFolderWorkspace(tree, WorkspaceFields(name = broken))
            errorCode { store.isEmptyWorkspace(inside.id) }

            assertEquals(broken, emptyList<String>(), store.listFolder(own).map { it.name })
            assertEquals(broken, emptyList<String>(), store.listTrash(id).map { it.name })
            assertTrue(root.renameFrom(root, broken, "plain"))
            assertEquals(broken, read(root.subdir("plain"), "a.rnote"))
            root.remove("plain")
        }
    }

    @Test
    fun aProviderThatRenamesToAnotherNameDoesNotLeaveTheNoteMisnamed() = runBlocking {
        // TestDocumentsProvider renames a name starting with "weird" to "give-weird...". The rename
        // must not leave the note under a name nobody asked for: it is back under the old name and
        // copied under the new one.
        val (store, _) = storeWith(granted = true)
        val workspace = store.addFolderWorkspace(treeUri(), WorkspaceFields(name = "Disk"))
        val created = store.createNote(workspace.id, emptyList(), name = "note", content = bytes("one"))
        val renamed = store.renameEntry(workspace.id, emptyList(), created.name, "weird.rnote")
        assertEquals("weird.rnote", renamed.name)
        assertEquals("one", text(store.readNote(NoteRef(workspace.id, emptyList(), "weird.rnote")).bytes))
        assertEquals(listOf("weird.rnote"), store.listEntries(workspace.id, emptyList(), EntryFilter.NOTES).map { it.name })
    }

    @Test
    fun reassignFolderRefusesAPrivateWorkspace() = runBlocking {
        val (store, _) = storeWith(granted = true)
        val privateWs = store.createPrivateWorkspace(WorkspaceFields(name = "School"))
        assertEquals(ErrorCode.INVALID_MOVE, errorCode { store.reassignFolder(privateWs.id, treeUri()) })
        assertEquals(WorkspaceKind.PRIVATE, store.getWorkspace(privateWs.id).kind)
    }
}
