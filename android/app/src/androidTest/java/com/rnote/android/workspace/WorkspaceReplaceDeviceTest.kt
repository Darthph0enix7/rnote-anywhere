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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Replacing an existing file in a picked folder, on the device, through [TestDocumentsProvider]:
 * `copyNoteAs(replace = true)` and `moveEntry(replace = true)` compare content byte by byte, the
 * same with and without rename support, and with a failure in each step: renaming the old file
 * aside, renaming the staged file into its place, creating the backup, writing in place, the
 * read-back differing, and the restore failing. The old bytes are never lost, the new bytes are
 * never the only copy while they were not put in place, and nothing nobody asked for stays.
 *
 * The provider is told how to fail by hidden marker files in the folder it works in (see
 * [TestDocumentsProvider]).
 */
@RunWith(AndroidJUnit4::class)
class WorkspaceReplaceDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext

    /** The provider's root through the provider itself, as the store sees it. */
    private fun providerDir(dir: String = ""): SafDir {
        val root = SafDir(context.contentResolver, TestDocumentsProvider.ROOT_ID, "root", treeUri())
        return if (dir.isEmpty()) root else root.subdir(dir) as SafDir
    }

    private fun bytes(text: String) = text.toByteArray(Charsets.UTF_8)
    private fun text(bytes: ByteArray) = bytes.toString(Charsets.UTF_8)

    private fun treeUri(): Uri =
        DocumentsContract.buildTreeDocumentUri(TestDocumentsProvider.authority(), TestDocumentsProvider.ROOT_ID)

    private class TestStorage(context: Context) : AppStorage(context) {
        override fun hasPersistedPermission(treeUri: Uri): Boolean = true
        override fun takePersistedPermission(treeUri: Uri) {}
        override fun releasePersistedPermission(treeUri: Uri) {}
    }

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
        val root = SafDir(context.contentResolver, TestDocumentsProvider.ROOT_ID, "root", treeUri())
        for (name in root.rawNames()) try {
            root.remove(name)
        } catch (_: Exception) {
        }
        File(context.filesDir, "provider-move-extras.txt").delete()
    }

    private suspend fun pickedWorkspace(): WorkspaceStore {
        val store = WorkspaceStore.openWith(TestStorage(context), context.filesDir)
        store.addFolderWorkspace(treeUri(), WorkspaceFields(name = "Disk"))
        return store
    }

    /** A hidden marker in the folder `dir` of the provider ("" is the root), made through it. */
    private fun marker(dir: String, name: String) {
        val folder = if (dir.isEmpty()) providerDir() else providerDir(dir)
        folder.createFile(name) { out -> out.write(ByteArray(0)) }
    }

    private fun removeMarker(dir: String, name: String) {
        val folder = if (dir.isEmpty()) providerDir() else providerDir(dir)
        if (folder.rawNames().contains(name)) folder.remove(name)
    }

    private fun providerNames(dir: String): List<String> {
        val folder = if (dir.isEmpty()) providerDir() else providerDir(dir)
        return folder.rawNames().filterNot { it.startsWith(".provider-") }.sorted()
    }

    private fun stagingNames(dir: String): List<String> {
        val folder = if (dir.isEmpty()) providerDir() else providerDir(dir)
        return folder.rawNames().filter { it.startsWith(TEMP_PREFIX) }
    }

    private fun big(seed: Int, size: Int): ByteArray = ByteArray(size) { i -> ((i * 31 + seed * 17) and 0xff).toByte() }

    /** A note with known bytes written through the provider, so the test sets its content. */
    private fun putNote(dir: String, name: String, content: ByteArray) {
        if (dir.isNotEmpty() && !providerDir().rawNames().contains(dir)) providerDir().createDir(dir)
        val folder = if (dir.isEmpty()) providerDir() else providerDir(dir)
        if (folder.rawNames().contains(name)) folder.remove(name)
        folder.createFile(name) { out -> out.write(content) }
    }

    private fun read(dir: String, name: String): ByteArray {
        val folder = if (dir.isEmpty()) providerDir() else providerDir(dir)
        return folder.openRead(name).use { it.readBytes() }
    }

    @Test
    fun copyNoteAsReplacingWithRenameKeepsTheContentByteForByte() = runBlocking {
        val store = pickedWorkspace()
        val ws = store.listWorkspaces().first()
        val old = big(1, 300_000)
        val new = big(2, 120_000)
        putNote("", "note.rnote", old)
        putNote("", "new.rnote", new)

        val replaced = store.copyNoteAs(EntryRef(ws.id, emptyList(), "new.rnote"), EntryRef(ws.id, emptyList(), "note.rnote"), replace = true)
        assertEquals("note.rnote", replaced.name)
        assertTrue(read("", "note.rnote").contentEquals(new))
        assertEquals(listOf("new.rnote", "note.rnote"), providerNames(""))
    }

    @Test
    fun copyNoteAsReplacingWithoutRenameKeepsTheContentByteForByte() = runBlocking {
        val store = pickedWorkspace()
        val ws = store.listWorkspaces().first()
        val old = big(3, 300_000)
        val new = big(4, 120_000)
        putNote("", "note.rnote", old)
        putNote("", "new.rnote", new)
        marker("", ".provider-no-rename")

        store.copyNoteAs(EntryRef(ws.id, emptyList(), "new.rnote"), EntryRef(ws.id, emptyList(), "note.rnote"), replace = true)
        assertTrue(read("", "note.rnote").contentEquals(new))
        assertEquals(listOf("new.rnote", "note.rnote"), providerNames(""))
        assertEquals(emptyList<String>(), stagingNames(""))
    }

    @Test
    fun moveEntryReplacingWithAndWithoutRenameKeepsTheContentByteForByte() = runBlocking {
        val store = pickedWorkspace()
        val ws = store.listWorkspaces().first()
        for (noRename in listOf(false, true)) {
            val root = providerDir()
            for (name in root.rawNames()) root.remove(name)
            val old = big(5, 200_000)
            val new = big(6, 150_000)
            putNote("from", "note.rnote", new)
            putNote("to", "note.rnote", old)
            if (noRename) marker("", ".provider-no-rename")

            val moved = store.moveEntry(EntryRef(ws.id, listOf("from"), "note.rnote"), EntryRef(ws.id, listOf("to"), "note.rnote"), replace = true)
            assertEquals("note.rnote", moved.name)
            assertTrue("rename=$noRename", read("to", "note.rnote").contentEquals(new))
            assertEquals("rename=$noRename", emptyList<String>(), providerNames("from"))
            assertEquals("rename=$noRename", listOf("note.rnote"), providerNames("to"))
        }
    }

    // -------------------------------------------------------------------------
    // A failure in each step
    // -------------------------------------------------------------------------

    @Test
    fun aFailedRenameOfTheOldFileAsideFallsBackToTheVerifiedInPlaceReplace() = runBlocking {
        // The provider can not move the old file to its backup name: the replace goes in place
        // behind a verified backup instead, and the new content still lands byte for byte.
        val store = pickedWorkspace()
        val ws = store.listWorkspaces().first()
        val old = big(7, 100_000)
        val new = big(8, 90_000)
        putNote("", "note.rnote", old)
        putNote("", "new.rnote", new)
        marker("", ".provider-fail-always-rename=note.rnote~rn-backup")

        store.copyNoteAs(EntryRef(ws.id, emptyList(), "new.rnote"), EntryRef(ws.id, emptyList(), "note.rnote"), replace = true)
        assertTrue(read("", "note.rnote").contentEquals(new))
        assertEquals(listOf("new.rnote", "note.rnote"), providerNames(""))
    }

    @Test
    fun aFailedRenameOfTheStagedFileIntoPlacePutsTheOldFileBack() = runBlocking {
        val store = pickedWorkspace()
        val ws = store.listWorkspaces().first()
        // The old file goes to its backup name, then the staged file can not take "note.rnote".
        val old = big(9, 100_000)
        val new = big(10, 80_000)
        putNote("", "note.rnote", old)
        putNote("", "new.rnote", new)
        marker("", ".provider-fail-rename=note.rnote")

        assertNotNull(errorCode {
            store.copyNoteAs(EntryRef(ws.id, emptyList(), "new.rnote"), EntryRef(ws.id, emptyList(), "note.rnote"), replace = true)
        })
        // The old file is back under its name, byte for byte; no backup and no visible stray stays.
        assertTrue(read("", "note.rnote").contentEquals(old))
        assertEquals(listOf("new.rnote", "note.rnote"), providerNames(""))
    }

    @Test
    fun aFailedBackupCreationLeavesTheOldFileWhole() = runBlocking {
        val store = pickedWorkspace()
        val ws = store.listWorkspaces().first()
        val old = big(11, 100_000)
        val new = big(12, 80_000)
        putNote("", "note.rnote", old)
        putNote("", "new.rnote", new)
        marker("", ".provider-no-rename")
        marker("", ".provider-fail-always-create=note.rnote~rn-backup")

        assertNotNull(errorCode {
            store.copyNoteAs(EntryRef(ws.id, emptyList(), "new.rnote"), EntryRef(ws.id, emptyList(), "note.rnote"), replace = true)
        })
        assertTrue(read("", "note.rnote").contentEquals(old))
        assertEquals(listOf("new.rnote", "note.rnote"), providerNames(""))
    }

    @Test
    fun aFailedWriteInPlacePutsTheOldBytesBackWhenTheRestoreWorks() = runBlocking {
        val store = pickedWorkspace()
        val ws = store.listWorkspaces().first()
        // The write into the wanted name fails once; the restore write is let through.
        val old = big(13, 100_000)
        val new = big(14, 80_000)
        putNote("", "note.rnote", old)
        putNote("", "new.rnote", new)
        marker("", ".provider-no-rename")
        marker("", ".provider-fail-write=note.rnote")

        assertNotNull(errorCode {
            store.copyNoteAs(EntryRef(ws.id, emptyList(), "new.rnote"), EntryRef(ws.id, emptyList(), "note.rnote"), replace = true)
        })
        assertTrue(read("", "note.rnote").contentEquals(old))
        assertEquals(listOf("new.rnote", "note.rnote"), providerNames(""))
    }

    @Test
    fun aFailedWriteAndAFailedRestoreKeepTheBackupNamedInTheError() = runBlocking {
        // The write into the wanted name succeeds but every read-back comes back one byte short,
        // so the old bytes can not be verified back either: the old file stays as its visible
        // backup, the error names it, and the staged new file is kept while it is the new copy.
        val store = pickedWorkspace()
        val ws = store.listWorkspaces().first()
        val old = big(15, 100_000)
        val new = big(16, 80_000)
        putNote("", "note.rnote", old)
        putNote("", "new.rnote", new)
        marker("", ".provider-no-rename")
        marker("", ".provider-corrupt-always=note.rnote")

        val error = try {
            store.copyNoteAs(EntryRef(ws.id, emptyList(), "new.rnote"), EntryRef(ws.id, emptyList(), "note.rnote"), replace = true)
            null
        } catch (failure: WorkspaceException) {
            failure
        }
        assertNotNull(error)
        assertTrue("the error names the backup: ${error!!.message}", error.message.contains("note.rnote~rn-backup"))
        val backupBytes = read("", "note.rnote~rn-backup")
        assertTrue("the old bytes are in the visible backup: got ${backupBytes.size} of ${old.size}", backupBytes.contentEquals(old))
        assertTrue("the staged file is kept: ${providerNames("")}", stagingNames("").isNotEmpty())
    }

    @Test
    fun aWriteThatFailsBeforeItStartsLeavesTheOldFileWhole() = runBlocking {
        val store = pickedWorkspace()
        val ws = store.listWorkspaces().first()
        val old = big(21, 100_000)
        val new = big(22, 80_000)
        putNote("", "note.rnote", old)
        putNote("", "new.rnote", new)
        marker("", ".provider-no-rename")
        marker("", ".provider-fail-always-write=note.rnote")

        assertNotNull(errorCode {
            store.copyNoteAs(EntryRef(ws.id, emptyList(), "new.rnote"), EntryRef(ws.id, emptyList(), "note.rnote"), replace = true)
        })
        // The provider refused the write before it touched the file: the old file is whole, the
        // backup made for it is not needed any more and goes with the staged file.
        assertTrue(read("", "note.rnote").contentEquals(old))
        assertEquals(listOf("new.rnote", "note.rnote"), providerNames(""))
    }

    @Test
    fun aReadBackThatDiffersPutsTheOldBytesBack() = runBlocking {
        val store = pickedWorkspace()
        val ws = store.listWorkspaces().first()
        // The read-back after the write comes one byte short, once; the restore reads back whole.
        val old = big(17, 100_000)
        val new = big(18, 80_000)
        putNote("", "note.rnote", old)
        putNote("", "new.rnote", new)
        marker("", ".provider-no-rename")
        marker("", ".provider-corrupt=note.rnote")

        assertEquals(ErrorCode.VERIFY_FAILED, errorCode {
            store.copyNoteAs(EntryRef(ws.id, emptyList(), "new.rnote"), EntryRef(ws.id, emptyList(), "note.rnote"), replace = true)
        })
        // The old bytes are back under the name, byte for byte, and the staged file is gone.
        assertTrue(read("", "note.rnote").contentEquals(old))
        assertEquals(listOf("new.rnote", "note.rnote"), providerNames(""))
    }

    @Test
    fun aMovingReplaceThatFailsKeepsTheSourceNoteWhole() = runBlocking {
        val store = pickedWorkspace()
        val ws = store.listWorkspaces().first()
        val old = big(19, 100_000)
        val new = big(20, 80_000)
        putNote("from", "note.rnote", new)
        putNote("to", "note.rnote", old)
        marker("to", ".provider-no-rename")
        marker("to", ".provider-fail-always-write=note.rnote")

        assertNotNull(errorCode {
            store.moveEntry(EntryRef(ws.id, listOf("from"), "note.rnote"), EntryRef(ws.id, listOf("to"), "note.rnote"), replace = true)
        })
        // The source is untouched and the old target is whole under its name, nothing else stays.
        assertTrue(read("from", "note.rnote").contentEquals(new))
        assertTrue(read("to", "note.rnote").contentEquals(old))
        assertEquals(listOf("note.rnote"), providerNames("to"))
    }
}
