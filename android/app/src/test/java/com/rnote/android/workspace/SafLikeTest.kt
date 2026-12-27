package com.rnote.android.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Tests the rules a picked folder keeps, behind [FsDir]: a write in place followed by a read-back,
 * a folder that reports no time, and a read-back that differs. The real [SafDir] runs on the same
 * rules; its Android calls are covered by the device tests in androidTest.
 */
class SafLikeTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun bytes(text: String) = text.toByteArray(Charsets.UTF_8)
    private fun text(bytes: ByteArray) = bytes.toString(Charsets.UTF_8)

    private fun plainRoot(name: String = "root"): File {
        val file = File(temp.root, name)
        file.mkdirs()
        return file
    }

    @Test
    fun aPickedFolderReplacesInPlaceAndFailsWithVerifyFailedWhenTheReadBackDiffers() {
        val dir = PickedLike(PrivateDir(plainRoot()))
        Tree.writeNote(dir, "note.rnote", bytes("previous"), replace = false, expect = null)

        dir.corruptWrite = true
        val error = codeOf { Tree.writeNote(dir, "note.rnote", bytes("new content"), replace = true, expect = null) }
        assertEquals(ErrorCode.VERIFY_FAILED, error)
        // The caller keeps its recovery copy; the file on disk is whatever the provider stored.
        assertTrue(File(temp.root, "root/note.rnote").exists())

        dir.corruptWrite = false
        Tree.writeNote(dir, "note.rnote", bytes("good"), replace = true, expect = null)
        assertEquals("good", text(Tree.readNote(dir, "note.rnote").first))
    }

    @Test
    fun aNewPickedNoteThatDoesNotReadBackIsRemoved() {
        val dir = PickedLike(PrivateDir(plainRoot()), corruptWrite = true)
        assertEquals(ErrorCode.VERIFY_FAILED, codeOf { Tree.writeNote(dir, "new.rnote", bytes("hello"), replace = false, expect = null) })
        // No half-written file stays under the real name.
        assertFalse(File(temp.root, "root/new.rnote").exists())
        assertEquals(emptyList<String>(), Tree.listDir(dir).map { it.name })
    }

    @Test
    fun aPickedFolderStampsByContentAndCatchesASameSizeChange() {
        val dir = PickedLike(PrivateDir(plainRoot()))
        Tree.writeNote(dir, "note.rnote", bytes("mine"), replace = false, expect = null)
        val (_, stamp) = Tree.readNote(dir, "note.rnote")
        assertEquals(4L, stamp.size)
        assertEquals(sha256Of(bytes("mine")).toList(), stamp.hash.toList())
        assertTrue(Tree.isUnchanged(dir, "note.rnote", stamp))
        // Another program changed the bytes to the same size; the folder keeps reporting the old
        // time, so only the hash can tell.
        File(temp.root, "root/note.rnote").writeText("ours")
        assertFalse(Tree.isUnchanged(dir, "note.rnote", stamp))
        assertEquals(ErrorCode.MODIFIED, codeOf { Tree.writeNote(dir, "note.rnote", bytes("new!"), replace = true, expect = stamp) })
        assertEquals("ours", text(Tree.readNote(dir, "note.rnote").first))
    }

    @Test
    fun aPickedFolderWithoutTimesIsCheckedByTheHash() {
        val dir = PickedLike(PrivateDir(plainRoot()), reportTime = false)
        Tree.writeNote(dir, "note.rnote", bytes("mine"), replace = false, expect = null)
        val (_, stamp) = Tree.readNote(dir, "note.rnote")
        assertEquals(0L, stamp.modified)
        assertTrue(Tree.isUnchanged(dir, "note.rnote", stamp))
        Tree.writeNote(dir, "note.rnote", bytes("ours"), replace = true, expect = stamp)
        assertEquals("ours", text(Tree.readNote(dir, "note.rnote").first))
    }

    @Test
    fun aPickedFolderCanDuplicateMoveAndRenameWithoutLosingAnything() {
        val dir = PickedLike(PrivateDir(plainRoot()))
        Tree.writeNote(dir, "note.rnote", bytes("one"), replace = false, expect = null)
        Tree.makeFolder(dir, "book")
        Tree.writeNote(dir.subdir("book"), "in.rnote", bytes("in"), replace = false, expect = null)

        assertEquals("note - 1.rnote", Tree.duplicateEntry(dir, "note.rnote").name)
        assertEquals("one", text(Tree.readNote(dir, "note - 1.rnote").first))

        Tree.renameEntry(dir, "note.rnote", "renamed.rnote")
        assertEquals("one", text(Tree.readNote(dir, "renamed.rnote").first))
        assertFalse(Tree.listDir(dir).any { it.name == "note.rnote" })

        // A folder moved into another folder of the same picked workspace keeps its content.
        val other = dir.createDir("other")
        val moved = Tree.moveEntry(dir, "book", other, replace = false)
        assertEquals("book", moved.name)
        assertEquals("in", text(Tree.readNote(other.subdir("book"), "in.rnote").first))
        assertFalse(Tree.listDir(dir).any { it.name == "book" })
    }

    @Test
    fun aPickedFolderTrashAndRestoreKeepsTheRecord() {
        val dir = PickedLike(PrivateDir(plainRoot()))
        Tree.makeFolder(dir, "term")
        Tree.writeNote(dir.subdir("term"), "lecture.rnote", bytes("lecture"), replace = false, expect = null)
        val trash = dir.createDir(".trash")
        val trashed = Tree.trashEntry(dir.subdir("term"), "lecture.rnote", listOf("term"), trash)
        assertEquals("lecture.rnote", trashed.name)
        assertEquals(emptyList<String>(), Tree.listDir(dir.subdir("term")).map { it.name })

        val (name, segments) = Tree.restoreTrashEntry(dir, trash, "lecture.rnote")
        assertEquals("lecture.rnote", name)
        assertEquals(listOf("term"), segments)
        assertEquals("lecture", text(Tree.readNote(dir.subdir("term"), "lecture.rnote").first))
        assertEquals(emptyList<String>(), trash.rawNames())
    }

    private fun codeOf(work: () -> Unit): ErrorCode? = try {
        work()
        null
    } catch (error: Fail) {
        error.code
    }
}
