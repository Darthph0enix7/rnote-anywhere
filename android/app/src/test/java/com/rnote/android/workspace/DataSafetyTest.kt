package com.rnote.android.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Failures in the middle of a copy, a move or a trash, on a folder that fails on demand. After
 * every failure the source, or a complete verified copy, must still exist.
 */
class DataSafetyTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun bytes(text: String) = text.toByteArray(Charsets.UTF_8)
    private fun text(bytes: ByteArray) = bytes.toString(Charsets.UTF_8)

    private fun privateDir(name: String = "private"): PrivateDir {
        val file = File(temp.root, name)
        file.mkdirs()
        return PrivateDir(file)
    }

    private fun pickedDir(dir: PrivateDir): PickedLike = PickedLike(dir)

    private fun codeOf(work: () -> Unit): ErrorCode? = try {
        work()
        null
    } catch (error: Fail) {
        error.code
    }

    private fun exists(dir: FsDir, name: String): Boolean = dir.list().any { it.name == name }
    private fun readText(dir: FsDir, name: String): String = text(Tree.readNote(dir, name).first)

    private fun fillFolder(dir: FsDir, prefix: String) {
        Tree.makeFolder(dir, "book")
        Tree.writeNote(dir.subdir("book"), "a.rnote", bytes("$prefix-a"), replace = false, expect = null)
        Tree.writeNote(dir.subdir("book"), "b.rnote", bytes("$prefix-b"), replace = false, expect = null)
        Tree.writeNote(dir.subdir("book"), "c.rnote", bytes("$prefix-c"), replace = false, expect = null)
    }

    // -------------------------------------------------------------------------
    // The trash: the record is written first
    // -------------------------------------------------------------------------

    @Test
    fun aFailedTrashRecordWriteLeavesTheNoteWhereItWas() {
        val root = privateDir()
        Tree.makeFolder(root, "term")
        val term = root.subdir("term")
        Tree.writeNote(term, "lecture.rnote", bytes("lecture"), replace = false, expect = null)
        val trash = root.createDir(".trash")
        val failing = PickedLike(trash)
        failing.fail = { op, name -> op == Op.CREATE_FILE && name.endsWith(".origin.json") }

        assertEquals(ErrorCode.UNKNOWN, codeOf { Tree.trashEntry(term, "lecture.rnote", listOf("term"), failing) })
        assertTrue(exists(term, "lecture.rnote"))
        assertEquals("lecture", readText(term, "lecture.rnote"))
        assertEquals(emptyList<String>(), failing.rawNames())
    }

    @Test
    fun aFailedTrashMoveRemovesTheRecordAndKeepsTheNote() {
        val root = privateDir()
        Tree.writeNote(root, "note.rnote", bytes("one"), replace = false, expect = null)
        val trash = root.createDir(".trash")
        // The record is written, then the move fails on the source read.
        val failing = PickedLike(trash)
        failing.fail = { op, name -> op == Op.CREATE_FILE && name == "note.rnote" }
        assertEquals(ErrorCode.UNKNOWN, codeOf { Tree.trashEntry(root, "note.rnote", emptyList(), failing) })
        assertTrue(exists(root, "note.rnote"))
        assertFalse(failing.rawNames().any { it.endsWith(".origin.json") })
    }

    @Test
    fun aTrashOnAFolderWhoseRecordIsWrittenButMoveFailsLeavesNoRecordNote() {
        val root = privateDir()
        Tree.writeNote(root, "note.rnote", bytes("one"), replace = false, expect = null)
        val trash = root.createDir(".trash")
        val failing = PickedLike(trash)
        failing.fail = { op, name -> op == Op.WRITE && name == "note.rnote" }
        assertEquals(ErrorCode.UNKNOWN, codeOf { Tree.trashEntry(root, "note.rnote", emptyList(), failing) })
        assertTrue(exists(root, "note.rnote"))
        assertEquals(emptyList<String>(), failing.rawNames())
    }

    // -------------------------------------------------------------------------
    // Copies and moves across storages: copy, verify, remove the source
    // -------------------------------------------------------------------------

    @Test
    fun aFailedFolderCopyLeavesTheSourceWholeAndNoPartialCopy() {
        val source = privateDir("source")
        fillFolder(source, "s")
        val dest = pickedDir(privateDir("dest"))
        // The third file of the folder can not be written into the destination.
        dest.fail = { op, name -> (op == Op.CREATE_FILE || op == Op.WRITE) && name == "c.rnote" }

        assertEquals(ErrorCode.UNKNOWN, codeOf { Tree.moveEntry(source, "book", dest, replace = false) })

        // The source folder is whole.
        assertEquals("s-a", readText(source.subdir("book"), "a.rnote"))
        assertEquals("s-b", readText(source.subdir("book"), "b.rnote"))
        assertEquals("s-c", readText(source.subdir("book"), "c.rnote"))
        // Nothing of the incomplete copy is left in the destination.
        assertEquals(emptyList<String>(), dest.rawNames())
    }

    @Test
    fun aMoveWhoseReadBackDiffersKeepsTheSourceAndRemovesTheCopy() {
        val source = privateDir("source")
        fillFolder(source, "s")
        val destDir = privateDir("dest")
        val dest = PickedLike(destDir, corruptWrite = true)

        assertEquals(ErrorCode.VERIFY_FAILED, codeOf { Tree.moveEntry(source, "book", dest, replace = false) })

        assertEquals("s-c", readText(source.subdir("book"), "c.rnote"))
        assertEquals(listOf("book"), source.list().map { it.name })
        assertEquals(emptyList<String>(), destDir.rawNames())
    }

    @Test
    fun aMoveWhoseSourceRemovalFailsKeepsACompleteCopy() {
        val sourceDir = privateDir("source")
        fillFolder(sourceDir, "s")
        val dest = privateDir("dest")
        val source = PrivateDirFailing(sourceDir) { op, name -> op == Op.REMOVE && name == "book" }

        val moved = Tree.moveEntry(source, "book", dest, replace = false)

        assertEquals("book", moved.name)
        // The copy is complete and verified.
        assertEquals("s-a", readText(dest.subdir("book"), "a.rnote"))
        assertEquals("s-b", readText(dest.subdir("book"), "b.rnote"))
        assertEquals("s-c", readText(dest.subdir("book"), "c.rnote"))
        // The source could not be removed and is still there.
        assertTrue(exists(source, "book"))
    }

    @Test
    fun aFileCopyThatFailsAtTheWriteLeavesNoFileAndKeepsTheSource() {
        val source = privateDir("source")
        Tree.writeNote(source, "note.rnote", bytes("payload"), replace = false, expect = null)
        val destDir = privateDir("dest")
        val dest = SoloFailCreate(destDir, "note.rnote")

        assertEquals(ErrorCode.NO_SPACE, codeOf { Tree.copyEntryTo(source, "note.rnote", dest) })
        assertEquals("payload", readText(source, "note.rnote"))
        assertEquals(emptyList<String>(), destDir.rawNames())
    }

    @Test
    fun aFileCopyWhoseReadBackDiffersFailsWithVerifyFailedAndLeavesNoFile() {
        val source = privateDir("source")
        Tree.writeNote(source, "note.rnote", bytes("payload"), replace = false, expect = null)
        val destDir = privateDir("dest")
        val dest = PickedLike(destDir, corruptWrite = true)

        assertEquals(ErrorCode.VERIFY_FAILED, codeOf { Tree.copyEntryTo(source, "note.rnote", dest) })
        assertEquals("payload", readText(source, "note.rnote"))
        assertEquals(emptyList<String>(), destDir.rawNames())
    }

    @Test
    fun aReadFailureInTheMiddleOfACopyKeepsTheSourceAndLeavesNoPartialCopy() {
        val sourceDir = privateDir("source")
        fillFolder(sourceDir, "s")
        val source = PickedLike(sourceDir)
        source.fail = { op, name -> op == Op.READ && name == "b.rnote" }
        val dest = privateDir("dest")

        assertEquals(ErrorCode.UNKNOWN, codeOf { Tree.copyEntryTo(source, "book", dest) })
        assertEquals("s-a", readText(sourceDir.subdir("book"), "a.rnote"))
        assertEquals("s-c", readText(sourceDir.subdir("book"), "c.rnote"))
        assertEquals(emptyList<String>(), dest.rawNames())
    }

    // -------------------------------------------------------------------------
    // Moves in both directions between a private and a picked folder
    // -------------------------------------------------------------------------

    @Test
    fun movesAndCopiesWorkBothWaysBetweenAPrivateAndAPickedFolder() {
        val privateDir = privateDir("private")
        val pickedDir = privateDir("picked")
        val picked = pickedDir(pickedDir)

        // private -> picked, file and folder
        Tree.writeNote(privateDir, "plan.rnote", bytes("plan"), replace = false, expect = null)
        fillFolder(privateDir, "s")
        assertEquals("plan.rnote", Tree.moveEntry(privateDir, "plan.rnote", picked, replace = false).name)
        assertEquals("plan", readText(picked, "plan.rnote"))
        assertFalse(exists(privateDir, "plan.rnote"))
        assertEquals("book", Tree.moveEntry(privateDir, "book", picked, replace = false).name)
        assertEquals("s-c", readText(picked.subdir("book"), "c.rnote"))
        assertFalse(exists(privateDir, "book"))

        // picked -> private, file and folder
        assertEquals("plan.rnote", Tree.moveEntry(picked, "plan.rnote", privateDir, replace = false).name)
        assertEquals("plan", readText(privateDir, "plan.rnote"))
        assertFalse(exists(picked, "plan.rnote"))
        assertEquals("book", Tree.moveEntry(picked, "book", privateDir, replace = false).name)
        assertEquals("s-a", readText(privateDir.subdir("book"), "a.rnote"))
        assertFalse(exists(picked, "book"))

        // copies both ways: private -> picked, then the copy back picked -> private
        assertEquals("plan.rnote", Tree.copyEntryTo(privateDir, "plan.rnote", picked).name)
        assertEquals("plan", readText(picked, "plan.rnote"))
        assertEquals("plan - 1.rnote", Tree.copyEntryTo(picked, "plan.rnote", privateDir).name)
        assertEquals("plan", readText(privateDir, "plan - 1.rnote"))
        assertEquals("book", Tree.copyEntryTo(privateDir, "book", picked).name)
        assertEquals("s-b", readText(picked.subdir("book"), "b.rnote"))
        assertEquals("book - 1", Tree.copyEntryTo(picked, "book", privateDir).name)
        assertEquals("s-c", readText(privateDir.subdir("book - 1"), "c.rnote"))
        assertEquals("s-b", readText(privateDir.subdir("book"), "b.rnote"))
        // The copies leave the originals alone.
        assertEquals("s-b", readText(picked.subdir("book"), "b.rnote"))
    }

    @Test
    fun aRenamedAndDuplicatedEntryKeepsItsContentOnAPickedFolderWithoutNativeRename() {
        val dir = privateDir("picked")
        val picked = PickedLike(dir)
        Tree.writeNote(picked, "note.rnote", bytes("one"), replace = false, expect = null)
        Tree.makeFolder(picked, "book")
        Tree.writeNote(picked.subdir("book"), "in.rnote", bytes("in"), replace = false, expect = null)

        assertEquals("note - 1.rnote", Tree.duplicateEntry(picked, "note.rnote").name)
        assertEquals("one", readText(picked, "note - 1.rnote"))
        assertEquals("book - 1", Tree.duplicateEntry(picked, "book").name)
        assertEquals("in", readText(picked.subdir("book - 1"), "in.rnote"))
        assertEquals("renamed.rnote", Tree.renameEntry(picked, "note.rnote", "renamed.rnote").name)
        assertEquals("one", readText(picked, "renamed.rnote"))
        assertFalse(exists(picked, "note.rnote"))
        assertEquals("in", readText(picked.subdir("book"), "in.rnote"))
    }

    @Test
    fun aCaseOnlyRenameOnAPickedFolderGoesThroughATemporaryName() {
        val dir = privateDir("picked")
        val picked = CaseSensitiveRename(dir)
        Tree.writeNote(picked, "note.rnote", bytes("one"), replace = false, expect = null)
        // A rename that only changes the case: the provider refuses the direct rename (a
        // case-insensitive provider would), the temporary name lets it through.
        assertEquals("Note.rnote", Tree.renameEntry(picked, "note.rnote", "Note.rnote").name)
        assertEquals("one", readText(picked, "Note.rnote"))
    }

    // -------------------------------------------------------------------------
    // Fakes
    // -------------------------------------------------------------------------

    /** A private folder that fails on chosen operations, as a provider that refuses a remove would. */
    private class PrivateDirFailing(private val base: PrivateDir, private val fail: (Op, String) -> Boolean) :
        FsDir by base {
        override fun remove(name: String) {
            if (fail(Op.REMOVE, name)) fail(ErrorCode.UNKNOWN, "injected remove failure: $name")
            base.remove(name)
        }
    }

    /** A private folder whose create fails on one name, to simulate a full disk at the write. */
    private class SoloFailCreate(private val base: PrivateDir, private val failing: String) : FsDir by base {
        override fun createFile(name: String, write: (java.io.OutputStream) -> Unit): String {
            if (name == failing) fail(ErrorCode.NO_SPACE, "injected no space failure")
            return base.createFile(name, write)
        }
    }

    /**
     * A folder that behaves like a case-insensitive provider for a rename that only changes the
     * case: the direct rename to `Note.rnote` fails (the name is "taken"), a temporary name works.
     */
    private class CaseSensitiveRename(private val base: PrivateDir) : FsDir by base {
        override fun renameFrom(fromDir: FsDir, fromName: String, to: String): Boolean {
            if (fromDir !== this) return false
            val existing = base.list().map { it.name.lowercase() }
            if (Names.sameName(fromName, to) && fromName != to && to.lowercase() in existing) return false
            return base.renameFrom(fromDir, fromName, to)
        }
    }
}
