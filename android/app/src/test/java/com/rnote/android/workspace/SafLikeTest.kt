package com.rnote.android.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Tests the rules the picked-folder storage keeps, behind [FsDir]: no rename in place, a write in
 * place followed by a read-back, a provider that reports no size or time, and a read-back that
 * differs. The real [SafDir] runs on these same rules; its Android calls are covered by the device
 * tests in androidTest.
 */
class SafLikeTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun bytes(text: String) = text.toByteArray(Charsets.UTF_8)
    private fun text(bytes: ByteArray) = bytes.toString(Charsets.UTF_8)

    /**
     * A folder that behaves like a picked folder: a rename is a copy into place, then a removal;
     * names are listed with no size and no time unless [reportsSize] is set; the stored bytes can
     * be made to differ on read-back.
     */
    private class PickedLike(
        private val base: FsDir,
        var reportsSize: Boolean = false,
        var corruptOnWrite: Boolean = false,
    ) : FsDir by base {
        override val reportsMissingStamps: Boolean get() = !reportsSize

        override fun list(): List<RawEntry> = base.list().map {
            if (it.kind == EntryKind.FOLDER) it else it.copy(modified = if (reportsSize) it.modified else 0, size = if (reportsSize) it.size else 0)
        }

        override fun subdir(name: String): FsDir = PickedLike(base.subdir(name), reportsSize, corruptOnWrite)

        override fun child(name: String): FsDir? = base.child(name)?.let { PickedLike(it, reportsSize, corruptOnWrite) }

        override fun store(fromName: String, to: String, replace: Boolean) {
            base.store(fromName, to, replace)
            if (corruptOnWrite) dropFirstByte(to)
        }

        override fun storeFrom(fromDir: FsDir, fromName: String, to: String, replace: Boolean) {
            if (fromDir is PickedLike) base.storeFrom(fromDir.inner(), fromName, to, replace) else base.storeFrom(fromDir, fromName, to, replace)
            if (corruptOnWrite) dropFirstByte(to)
        }

        fun inner(): FsDir = base

        override fun mkdir(name: String): FsDir = PickedLike(base.mkdir(name), reportsSize, corruptOnWrite)

        override fun contains(other: FsDir): Boolean = base.contains(if (other is PickedLike) other.inner() else other)

        override fun move(fromName: String, to: String, replace: Boolean) = moveFrom(this, fromName, to, replace)

        override fun moveFrom(fromDir: FsDir, fromName: String, to: String, replace: Boolean) {
            // A picked folder can not rename in place: copy, then remove the source.
            if (fromDir is PickedLike) base.storeFrom(fromDir.inner(), fromName, to, replace) else base.storeFrom(fromDir, fromName, to, replace)
            if (corruptOnWrite) dropFirstByte(to)
            fromDir.remove(fromName)
        }

        override fun writeNew(name: String, bytes: ByteArray) {
            base.writeNew(name, bytes)
            if (corruptOnWrite) dropFirstByte(name)
        }

        override fun overwrite(name: String, bytes: ByteArray) {
            base.overwrite(name, bytes)
            if (corruptOnWrite) dropFirstByte(name)
        }

        /** Loses a byte when the provider stores the file, as a damaged transfer would. */
        private fun dropFirstByte(name: String) {
            val dir = (base as? PrivateDir)?.file ?: return
            val file = File(dir, name)
            val bytes = file.readBytes()
            if (bytes.size > 1) file.writeBytes(bytes.copyOfRange(1, bytes.size))
        }
    }

    private fun plainRoot(name: String = "root"): File {
        val file = File(temp.root, name)
        file.mkdirs()
        return file
    }

    @Test
    fun aPickedFolderTakesAStampWithUnknownSizeAndTimeAndChecksWhatItHas() {
        val dir = PickedLike(PrivateDir(plainRoot()))
        Tree.writeNote(dir, "note.rnote", bytes("mine"), replace = false, expect = null)
        val (_, stamp) = Tree.readNote(dir, "note.rnote")
        assertEquals(NoteStamp(NoteStamp.UNKNOWN, NoteStamp.UNKNOWN), stamp)

        // With no size and no time, nothing can conflict: the write is allowed.
        Tree.writeNote(dir, "note.rnote", bytes("ours"), replace = true, expect = stamp)
        assertEquals("ours", text(Tree.readNote(dir, "note.rnote").first))
        // A folder that reports a size takes a stamp with the size; the time is kept.
        val sized = PickedLike(PrivateDir(plainRoot("second")), reportsSize = true)
        Tree.writeNote(sized, "note.rnote", bytes("mine"), replace = false, expect = null)
        val stamped = Tree.readNote(sized, "note.rnote").second
        assertEquals(4L, stamped.size)
        assertEquals(sized.list().first { it.name == "note.rnote" }.modified, stamped.modified)
    }

    @Test
    fun aPickedFolderThatReportsSizeDetectsAConflictBySize() {
        val dir = PickedLike(PrivateDir(plainRoot()), reportsSize = true)
        Tree.writeNote(dir, "note.rnote", bytes("mine"), replace = false, expect = null)
        val (_, stamp) = Tree.readNote(dir, "note.rnote")
        assertEquals(4L, stamp.size)
        assertEquals(stamp.modified, Tree.statNote(dir, "note.rnote").modified)
        // The other program changed the file to a different size.
        File(temp.root, "root/note.rnote").writeText("changed elsewhere")
        assertEquals(ErrorCode.MODIFIED, codeOf { Tree.writeNote(dir, "note.rnote", bytes("ours"), replace = true, expect = stamp) })
        assertEquals("changed elsewhere", text(Tree.readNote(dir, "note.rnote").first))
    }

    @Test
    fun aPickedFolderReplacesInPlaceAndFailsWithVerifyFailedWhenTheReadBackDiffers() {
        val dir = PickedLike(PrivateDir(plainRoot()))
        Tree.writeNote(dir, "note.rnote", bytes("previous"), replace = false, expect = null)

        dir.corruptOnWrite = true
        val error = codeOf { Tree.writeNote(dir, "note.rnote", bytes("new content"), replace = true, expect = null, verified = true) }
        assertEquals(ErrorCode.VERIFY_FAILED, error)
        // The caller keeps its recovery copy; the file on disk is whatever the provider stored.
        assertTrue(File(temp.root, "root/note.rnote").exists())

        dir.corruptOnWrite = false
        Tree.writeNote(dir, "note.rnote", bytes("good"), replace = true, expect = null, verified = true)
        assertEquals("good", text(Tree.readNote(dir, "note.rnote").first))
    }

    @Test
    fun aNewPickedNoteThatDoesNotReadBackIsRemoved() {
        val dir = PickedLike(PrivateDir(plainRoot()), corruptOnWrite = true)
        assertEquals(ErrorCode.VERIFY_FAILED, codeOf { Tree.writeNote(dir, "new.rnote", bytes("hello"), replace = false, expect = null, verified = true) })
        // No half-written file stays under the real name.
        assertFalse(File(temp.root, "root/new.rnote").exists())
        assertEquals(emptyList<String>(), Tree.listDir(dir).map { it.name })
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
        val other = dir.mkdir("other")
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
        val trash = dir.mkdir(".trash")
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
