package com.rnote.android.workspace

import android.content.Context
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
        DocumentsContract.buildTreeDocumentUri(TestDocumentsProvider.AUTHORITY, TestDocumentsProvider.ROOT_ID)

    /** The persisted permission the system folder picker would have granted. */
    private inner class TestStorage(context: Context, var granted: Boolean = true) : AppStorage(context) {
        override fun hasPersistedPermission(treeUri: Uri): Boolean = granted
        override fun takePersistedPermission(treeUri: Uri) {
            granted = true
        }
        override fun releasePersistedPermission(treeUri: Uri) {
            granted = false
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
        assertEquals("v2", text(store.readNote(ref).bytes))
        assertEquals(ErrorCode.MODIFIED, errorCode { store.writeNote(ref, bytes("v3"), expect = NoteStamp(1, open.stamp.modified)) })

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
}
