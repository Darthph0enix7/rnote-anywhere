package com.rnote.android.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Moving entries: a storage's own move must never put a file over another one, a failure of the
 * provider's move falls back to a verified copy, a trash record stays with its entry, and a move
 * carries every hidden file along (unfinished temp files included).
 */
class MoveSafetyTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun bytes(text: String) = text.toByteArray(Charsets.UTF_8)
    private fun text(bytes: ByteArray) = bytes.toString(Charsets.UTF_8)

    private fun priv(name: String): PrivateDir = PrivateDir(File(temp.root, name).apply { mkdirs() })

    private fun fileAt(dir: String, name: String) = File(temp.root, "$dir/$name")

    private fun codeOf(work: () -> Unit): ErrorCode? = try {
        work()
        null
    } catch (error: Fail) {
        error.code
    }

    // -------------------------------------------------------------------------
    // 4. A private folder's own move never goes over an existing entry
    // -------------------------------------------------------------------------

    @Test
    fun aPrivateMoveOntoAnExistingFileOfTheSameNameInAnotherFolderIsRefused() {
        val root = priv("root")
        val from = root.createDir("from") as PrivateDir
        val to = root.createDir("to") as PrivateDir
        from.createFile("note.rnote") { out -> out.write(bytes("the new one")) }
        to.createFile("note.rnote") { out -> out.write(bytes("the old one")) }

        assertFalse("an existing target is never replaced by the storage's own move", to.moveEntry(from, "note.rnote", to, "note.rnote"))
        assertEquals("the old one", text(fileAt("root/to", "note.rnote").readBytes()))
        assertEquals("the new one", text(fileAt("root/from", "note.rnote").readBytes()))
    }

    @Test
    fun aMoveReplaceOfAFolderTooRefusesAnExistingTargetOfTheSameName() {
        val root = priv("root")
        val from = root.createDir("from") as PrivateDir
        val to = root.createDir("to") as PrivateDir
        val sourceBook = from.createDir("book") as PrivateDir
        sourceBook.createFile("a.rnote") { out -> out.write(bytes("new")) }
        val targetBook = to.createDir("book") as PrivateDir
        targetBook.createFile("b.rnote") { out -> out.write(bytes("old")) }

        // A folder is never moved over another folder of that name.
        assertEquals(ErrorCode.NAME_TAKEN, codeOf { Tree.moveEntry(from, "book", to, replace = true) })
        assertEquals("old", text(fileAt("root/to/book", "b.rnote").readBytes()))
        assertEquals("new", text(fileAt("root/from/book", "a.rnote").readBytes()))
    }

    // -------------------------------------------------------------------------
    // 3. A failed provider move falls back to a verified copy; where the file is matters
    // -------------------------------------------------------------------------

    @Test
    fun aProviderMoveThatFailsWhileTheSourceStaysFallsBackToACopy() {
        val root = priv("root")
        val from = root.createDir("from") as PrivateDir
        val to = root.createDir("to") as PrivateDir
        from.createFile("note.rnote") { out -> out.write(bytes("the note")) }
        val destination = ThrowingMove(to, moveFirst = false)

        val moved = Tree.moveEntry(from, "note.rnote", destination, replace = false)
        assertEquals("note.rnote", moved.name)
        assertEquals("the note", text(fileAt("root/to", "note.rnote").readBytes()))
        assertEquals(listOf<String>(), from.rawNames().sorted())
    }

    @Test
    fun aProviderMoveThatThrowsAfterTheFileArrivedCountsAsMoved() {
        val root = priv("root")
        val from = root.createDir("from") as PrivateDir
        val to = root.createDir("to") as PrivateDir
        from.createFile("note.rnote") { out -> out.write(bytes("the note")) }
        val destination = ThrowingMove(to, moveFirst = true)

        val moved = Tree.moveEntry(from, "note.rnote", destination, replace = false)
        assertEquals("note.rnote", moved.name)
        assertEquals("the note", text(fileAt("root/to", "note.rnote").readBytes()))
        assertEquals(listOf<String>(), from.rawNames().sorted())
    }

    /** A folder whose move throws: before moving, or after the file arrived. */
    private class ThrowingMove(private val base: PrivateDir, private val moveFirst: Boolean) : FsDir by base {
        override fun moveEntry(fromDir: FsDir, fromName: String, destination: FsDir, destinationName: String): Boolean {
            if (moveFirst) {
                val inner = when (fromDir) {
                    is ThrowingMove -> fromDir.base
                    is PrivateDir -> fromDir
                    else -> error("unexpected source $fromDir")
                }
                base.moveEntry(inner, fromName, base, destinationName)
            }
            throw IllegalStateException("injected provider move failure")
        }
        override fun subdir(name: String): FsDir = ThrowingMove(base.subdir(name) as PrivateDir, moveFirst)
        override fun child(name: String): FsDir? = base.child(name)?.let { ThrowingMove(it as PrivateDir, moveFirst) }
        override fun sameAs(other: FsDir): Boolean = other is ThrowingMove && base.sameAs(other.base)
        override fun contains(other: FsDir): Boolean = other is ThrowingMove && base.contains(other.base)
        override fun remove(name: String) = base.remove(name)
    }

    // -------------------------------------------------------------------------
    // 5. A trash record stays while its entry is in the trash
    // -------------------------------------------------------------------------

    @Test
    fun aFailedRestoreThatLeavesTheEntryInTheTrashKeepsItsOriginRecord() {
        val root = priv("root")
        val notes = root.createDir("notes") as PrivateDir
        val trash = (root.createDir(".trash") as PrivateDir)
        notes.createFile("note.rnote") { out -> out.write(bytes("the note")) }
        val item = Tree.trashEntry(notes, "note.rnote", listOf("notes"), trash)
        assertEquals("note.rnote", item.entry.name)
        // The trash can not remove the entry any more: the restore copies, verifies, then fails
        // to remove the trash copy. The entry is still in the trash, so its record must stay.
        val stuckTrash = OpFake(trash, fail = { op, name -> op == Op.REMOVE && name == "note.rnote" })

        val code = codeOf { Tree.restoreTrashEntry(root, stuckTrash, "note.rnote") }
        assertNotNull("the restore failed", code)
        assertTrue("the entry is still in the trash", trash.rawNames().contains("note.rnote"))
        assertTrue("the origin record stays with it: ${trash.rawNames()}", trash.rawNames().contains(Tree.recordName("note.rnote")))
    }

    // -------------------------------------------------------------------------
    // 6. A move and a trash carry every hidden file, temp files included
    // -------------------------------------------------------------------------

    @Test
    fun aMoveCarriesTheUnfinishedTempFilesAlong() {
        val root1 = priv("root1")
        val root2 = priv("root2")
        val book = Tree.makeFolder(root1, "book").let { root1.subdir("book") as PrivateDir }
        book.createFile("a.rnote") { out -> out.write(bytes("note")) }
        book.createFile("${TEMP_PREFIX}unfinished") { out -> out.write(bytes("half")) }
        val destination = NoMove(root2)

        Tree.moveEntry(root1, "book", destination, replace = false)

        assertEquals("the folder left its old place", emptyList<String>(), root1.rawNames())
        val moved = root2.subdir("book")
        assertEquals(setOf("a.rnote", "${TEMP_PREFIX}unfinished"), moved.rawNames().toSet())
        assertEquals("half", text(fileAt("root2/book", "${TEMP_PREFIX}unfinished").readBytes()))
        assertEquals("note", text(fileAt("root2/book", "a.rnote").readBytes()))
    }

    @Test
    fun aTrashOfAFolderCarriesTheUnfinishedTempFilesAlong() {
        val root = priv("root")
        val trash = (root.createDir(".trash") as PrivateDir)
        val book = Tree.makeFolder(root, "book").let { root.subdir("book") as PrivateDir }
        book.createFile("a.rnote") { out -> out.write(bytes("note")) }
        book.createFile("${TEMP_PREFIX}unfinished") { out -> out.write(bytes("half")) }
        val stuck = NoMove(trash)

        val item = Tree.trashEntry(root, "book", emptyList(), stuck)
        assertEquals("book", item.entry.name)
        assertTrue("the whole folder is in the trash", trash.child("book") != null)
        val inTrash = trash.subdir("book")
        assertEquals(setOf("a.rnote", "${TEMP_PREFIX}unfinished"), inTrash.rawNames().toSet())
        assertEquals("half", text(fileAt("root/.trash/book", "${TEMP_PREFIX}unfinished").readBytes()))
    }

    // -------------------------------------------------------------------------
    // 9 and 11. What a failure says, and a trash that can not be emptied in full
    // -------------------------------------------------------------------------

    @Test
    fun aMoveThatCanNotRemoveTheOriginalSaysThatACopyWasMade() {
        val from = OpFake(priv("from"), fail = { op, _ -> op == Op.REMOVE })
        val to = priv("to")
        from.createFile("note.rnote") { out -> out.write(bytes("the note")) }
        val error = org.junit.Assert.assertThrows(Fail::class.java) { Tree.moveEntry(from, "note.rnote", to, replace = false) }
        assertTrue(error.copyMade)
        assertTrue(error.message, error.message.contains("in \"to\""))
        assertEquals("the note", text(fileAt("from", "note.rnote").readBytes()))
        assertEquals("the note", text(fileAt("to", "note.rnote").readBytes()))
    }

    @Test
    fun emptyingTheTrashKeepsAFileThatCanNotBeDeletedWithItsRecord() {
        val root = priv("root")
        val trash = root.createDir(".trash") as PrivateDir
        for (name in listOf("a.rnote", "b.rnote")) {
            root.createFile(name) { out -> out.write(bytes(name)) }
            Tree.trashEntry(root, name, emptyList(), trash)
        }
        val stuck = OpFake(trash, fail = { op, name -> op == Op.REMOVE && name == "a.rnote" })
        assertEquals(listOf("a.rnote"), Tree.emptyTrash(stuck))
        assertEquals(setOf("a.rnote", Tree.recordName("a.rnote")), trash.rawNames().toSet())
        assertEquals("a.rnote", text(fileAt("root/.trash", "a.rnote").readBytes()))
    }

    /** A folder without the storage's own move: only a copy is possible. */
    private class NoMove(private val base: PrivateDir) : FsDir by base {
        override fun moveEntry(fromDir: FsDir, fromName: String, destination: FsDir, destinationName: String): Boolean = false
        override fun subdir(name: String): FsDir = NoMove(base.subdir(name) as PrivateDir)
        override fun child(name: String): FsDir? = base.child(name)?.let { NoMove(it as PrivateDir) }
        override fun sameAs(other: FsDir): Boolean = other is NoMove && base.sameAs(other.base)
        override fun contains(other: FsDir): Boolean = other is NoMove && base.contains(other.base)
        override fun renameFrom(fromDir: FsDir, fromName: String, to: String): Boolean = false
        override fun remove(name: String) = base.remove(name)
    }
}
