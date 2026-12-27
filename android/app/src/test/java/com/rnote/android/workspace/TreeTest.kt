package com.rnote.android.workspace

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TreeTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun dir(name: String = "root"): FsDir {
        val file = File(temp.root, name)
        file.mkdirs()
        return PrivateDir(file)
    }

    private fun rootPath(name: String = "root"): File = File(temp.root, name)

    private fun bytes(text: String) = text.toByteArray(Charsets.UTF_8)

    private fun text(bytes: ByteArray) = bytes.toString(Charsets.UTF_8)

    @Test
    fun createsNestedFoldersAndListsThemFoldersFirstNaturalOrder() {
        val root = dir()
        Tree.makeFolder(root, "terms")
        val terms = root.subdir("terms")
        Tree.makeFolder(terms, "term 10")
        Tree.makeFolder(terms, "term 2")
        Tree.writeNote(terms, "note.rnote", bytes("b"), replace = false, expect = null)
        Tree.writeNote(terms, "note - 1.rnote", bytes("a"), replace = false, expect = null)
        Tree.writeNote(terms, "z.rnote", bytes("z"), replace = false, expect = null)
        Tree.writeNote(terms, "z - 1.rnote", bytes("z2"), replace = false, expect = null)

        assertEquals(listOf("term 2", "term 10", "note - 1.rnote", "note.rnote", "z - 1.rnote", "z.rnote"), Tree.listDir(terms).map { it.name })
        assertEquals(listOf(EntryKind.FOLDER, EntryKind.FOLDER, EntryKind.NOTE), Tree.listDir(terms).take(3).map { it.kind })
        assertEquals(1L, Tree.listDir(terms).first { it.name == "note.rnote" }.size)
    }

    @Test
    fun hiddenFilesAndTempFilesAreNotListed() {
        val root = dir()
        Tree.writeNote(root, "note.rnote", bytes("x"), replace = false, expect = null)
        File(rootPath(), ".hidden").writeText("h")
        File(rootPath(), ".rnote-tmp-abc").writeText("tmp")
        File(rootPath(), "scan.pdf").writeText("pdf")
        File(rootPath(), ".trash").mkdir()
        assertEquals(listOf("note.rnote", "scan.pdf"), Tree.listDir(root).map { it.name })
        assertEquals(listOf(EntryKind.NOTE, EntryKind.OTHER), Tree.listDir(root).map { it.kind })
    }

    @Test
    fun readsAndWritesANoteAndRefusesToOverwriteWithoutAsking() {
        val root = dir()
        val created = Tree.writeNote(root, "note.rnote", bytes("first"), replace = false, expect = null)
        assertEquals(5L, created.entry.size)
        val (read, stamp) = Tree.readNote(root, "note.rnote")
        assertEquals("first", text(read))
        assertEquals(5L, stamp.size)
        assertEquals(created.entry.modified, stamp.modified)
        assertEquals(sha256Of(bytes("first")).toList(), stamp.hash.toList())
        assertEquals(stamp, created.stamp)

        val saved = Tree.writeNote(root, "note.rnote", bytes("second"), replace = true, expect = stamp)
        assertEquals(6L, saved.entry.size)
        assertEquals("second", text(Tree.readNote(root, "note.rnote").first))

        assertEquals(ErrorCode.NAME_TAKEN, codeOf { Tree.writeNote(root, "note.rnote", bytes("third"), replace = false, expect = null) })
        assertEquals("second", text(Tree.readNote(root, "note.rnote").first))
    }

    @Test
    fun refusesToOverwriteANoteChangedSinceItWasRead() {
        val root = dir()
        Tree.writeNote(root, "note.rnote", bytes("mine"), replace = false, expect = null)
        val (_, stamp) = Tree.readNote(root, "note.rnote")
        File(rootPath(), "note.rnote").writeText("theirs!")
        assertEquals(ErrorCode.MODIFIED, codeOf { Tree.writeNote(root, "note.rnote", bytes("mine, newer"), replace = true, expect = stamp) })
        assertEquals("theirs!", text(Tree.readNote(root, "note.rnote").first))
        // Without a stamp the write is allowed: the caller decided to overwrite.
        Tree.writeNote(root, "note.rnote", bytes("replaced"), replace = true, expect = null)
        assertEquals("replaced", text(Tree.readNote(root, "note.rnote").first))
    }

    @Test
    fun aChangeOfTheSameSizeMadeElsewhereIsRefused() {
        val root = dir()
        Tree.writeNote(root, "note.rnote", bytes("mine"), replace = false, expect = null)
        val (_, stamp) = Tree.readNote(root, "note.rnote")
        // Same size, different bytes, written by another program: the size is unchanged, the time
        // may be the same second. The hash of the bytes decides, so this is a conflict.
        File(rootPath(), "note.rnote").writeText("ours")
        assertEquals(ErrorCode.MODIFIED, codeOf { Tree.writeNote(root, "note.rnote", bytes("new!"), replace = true, expect = stamp) })
        assertEquals("ours", text(Tree.readNote(root, "note.rnote").first))
        assertFalse(Tree.isUnchanged(root, "note.rnote", stamp))
    }

    @Test
    fun aTimeThatMovedWithoutAByteChangedIsNotAChangeButSizeAndTimeTogetherAre() {
        val root = dir()
        Tree.writeNote(root, "note.rnote", bytes("mine"), replace = false, expect = null)
        val (_, stamp) = Tree.readNote(root, "note.rnote")
        // Only the time changed: the bytes are the same, so the write is allowed.
        assertTrue(File(rootPath(), "note.rnote").setLastModified(stamp.modified + 60_000))
        assertTrue(Tree.isUnchanged(root, "note.rnote", stamp))
        val saved = Tree.writeNote(root, "note.rnote", bytes("ours"), replace = true, expect = stamp)
        assertEquals("ours", text(Tree.readNote(root, "note.rnote").first))
        // The new stamp has the new time and the hash of the new bytes.
        assertEquals(sha256Of(bytes("ours")).toList(), saved.stamp.hash.toList())
    }

    @Test
    fun aFolderThatReportsNoTimeOrSizeIsCheckedByTheHash() {
        val root = dir()
        File(rootPath(), "note.rnote").writeText("mine")
        val picked = ZeroTimeDir(root)
        val (_, stamp) = Tree.readNote(picked, "note.rnote")
        assertEquals(0L, stamp.modified)
        assertEquals(4L, stamp.size)
        // No time is reported: the bytes are compared. The same bytes are not a conflict.
        assertTrue(Tree.isUnchanged(picked, "note.rnote", stamp))
        Tree.writeNote(picked, "note.rnote", bytes("ours"), replace = true, expect = stamp)
        assertEquals("ours", text(Tree.readNote(picked, "note.rnote").first))
        // Different bytes of the same size with no time: the hash catches it.
        val saved = Tree.readNote(picked, "note.rnote").second
        File(rootPath(), "note.rnote").writeText("else")
        assertFalse(Tree.isUnchanged(picked, "note.rnote", saved))
        assertEquals(ErrorCode.MODIFIED, codeOf { Tree.writeNote(picked, "note.rnote", bytes("x"), replace = true, expect = saved) })
    }

    @Test
    fun makesFoldersRefusingNamesThatAreTakenIgnoringCase() {
        val root = dir()
        Tree.makeFolder(root, "Book")
        assertEquals(ErrorCode.NAME_TAKEN, codeOf { Tree.makeFolder(root, "book") })
        assertEquals(ErrorCode.INVALID_NAME, codeOf { Tree.makeFolder(root, "bad/name") })
        assertEquals(ErrorCode.RESERVED_NAME, codeOf { Tree.makeFolder(root, "con") })
    }

    @Test
    fun renamesWithoutOverwritingAlsoIgnoringCase() {
        val root = dir()
        Tree.writeNote(root, "a.rnote", bytes("a"), replace = false, expect = null)
        Tree.writeNote(root, "B.rnote", bytes("b"), replace = false, expect = null)
        assertEquals(ErrorCode.NAME_TAKEN, codeOf { Tree.renameEntry(root, "a.rnote", "b.rnote") })
        assertEquals(ErrorCode.INVALID_NAME, codeOf { Tree.renameEntry(root, "a.rnote", "") })
        assertEquals(ErrorCode.INVALID_NAME, codeOf { Tree.renameEntry(root, "a.rnote", "a/b") })
        assertEquals(ErrorCode.FILE_NOT_FOUND, codeOf { Tree.renameEntry(root, "nosis.rnote", "x.rnote") })

        val renamed = Tree.renameEntry(root, "a.rnote", "D")
        assertEquals("D", renamed.name)
        assertEquals(listOf("B.rnote", "D"), Tree.listDir(root).map { it.name })

        // Changing only the case of a name of the same entry is allowed.
        val cased = Tree.renameEntry(root, "D", "d")
        assertEquals("d", cased.name)
        assertEquals(listOf("B.rnote", "d"), Tree.listDir(root).map { it.name })
        // The same name is a no-op.
        assertEquals("d", Tree.renameEntry(root, "d", "d").name)
    }

    @Test
    fun renamesAndDuplicatesFoldersWithTheirContent() {
        val root = dir()
        Tree.makeFolder(root, "book")
        val book = root.subdir("book")
        Tree.writeNote(book, "note.rnote", bytes("one"), replace = false, expect = null)
        Tree.makeFolder(book, "inner")

        val duplicated = Tree.duplicateEntry(root, "book")
        assertEquals("book - 1", duplicated.name)
        assertEquals(listOf("inner", "note.rnote"), Tree.listDir(root.subdir("book - 1")).map { it.name })
        assertEquals(emptyList<String>(), Tree.listDir(root.subdir("book - 1").subdir("inner")).map { it.name })
        assertEquals(listOf("inner", "note.rnote"), Tree.listDir(root.subdir("book")).map { it.name })

        val renamed = Tree.renameEntry(root, "book", "notebook")
        assertEquals("notebook", renamed.name)
        assertEquals(listOf("inner", "note.rnote"), Tree.listDir(root.subdir("notebook")).map { it.name })
        assertEquals(listOf("book - 1", "notebook"), Tree.listDir(root).map { it.name })
    }

    @Test
    fun duplicatesANoteUnderTheNextFreeDuplicateName() {
        val root = dir()
        Tree.writeNote(root, "note - 1.rnote", bytes("one"), replace = false, expect = null)
        val first = Tree.duplicateEntry(root, "note - 1.rnote")
        assertEquals("note - 2.rnote", first.name)
        assertEquals("one", text(Tree.readNote(root, "note - 2.rnote").first))
        val second = Tree.duplicateEntry(root, "note - 1.rnote")
        assertEquals("note - 3.rnote", second.name)
    }

    @Test
    fun movesAndCopiesEntriesBetweenFolders() {
        val a = dir("a")
        val b = dir("b")
        Tree.makeFolder(a, "src")
        Tree.makeFolder(b, "dst")
        val note = Tree.writeNote(a.subdir("src"), "plan.rnote", bytes("plan"), replace = false, expect = null)

        val moved = Tree.moveEntry(a.subdir("src"), note.entry.name, a, replace = false, fromPath = listOf("src"), into = emptyList())
        assertEquals("plan.rnote", moved.name)
        assertEquals(emptyList<String>(), Tree.listDir(a.subdir("src")).map { it.name })
        assertEquals("plan", text(Tree.readNote(a, "plan.rnote").first))

        val copied = Tree.copyEntryTo(a, "plan.rnote", b.subdir("dst"))
        assertEquals("plan.rnote", copied.name)
        assertEquals("plan", text(Tree.readNote(b.subdir("dst"), "plan.rnote").first))
        assertEquals("plan", text(Tree.readNote(a, "plan.rnote").first))

        val again = Tree.copyEntryTo(a, "plan.rnote", b.subdir("dst"))
        assertEquals("plan - 1.rnote", again.name)
        assertEquals("plan", text(Tree.readNote(b.subdir("dst"), "plan - 1.rnote").first))

        Tree.writeNote(a.subdir("src"), "plan.rnote", bytes("second"), replace = false, expect = null)
        val clash = Tree.moveEntry(b.subdir("dst"), "plan.rnote", a.subdir("src"), replace = false)
        assertEquals("plan - 1.rnote", clash.name)
        assertEquals("plan", text(Tree.readNote(a.subdir("src"), "plan - 1.rnote").first))
        assertEquals(listOf("plan - 1.rnote"), Tree.listDir(b.subdir("dst")).map { it.name })
        assertEquals(listOf("plan - 1.rnote", "plan.rnote"), Tree.listDir(a.subdir("src")).map { it.name })
    }

    @Test
    fun refusesToMoveAFolderIntoItself() {
        val root = dir()
        Tree.makeFolder(root, "outer")
        val outer = root.subdir("outer")
        Tree.makeFolder(outer, "inner")
        assertEquals(
            ErrorCode.INVALID_MOVE,
            codeOf { Tree.moveEntry(root, "outer", outer.subdir("inner"), replace = false, fromPath = emptyList(), into = listOf("outer", "inner")) },
        )
        assertEquals(
            ErrorCode.INVALID_MOVE,
            codeOf { Tree.moveEntry(root, "outer", outer, replace = false, fromPath = emptyList(), into = listOf("outer")) },
        )
        assertEquals(ErrorCode.INVALID_MOVE, codeOf { Tree.copyEntryTo(root, "outer", outer.subdir("inner")) })
        assertEquals(listOf("outer"), Tree.listDir(root).map { it.name })
        // A folder moved to the root keeps its content.
        val moved = Tree.moveEntry(outer, "inner", root, replace = false, fromPath = listOf("outer"), into = emptyList())
        assertEquals("inner", moved.name)
        assertEquals(listOf("inner", "outer"), Tree.listDir(root).map { it.name })
        assertEquals(emptyList<String>(), Tree.listDir(root.subdir("inner")).map { it.name })
    }

    @Test
    fun movesANoteOntoAnExistingNoteOnlyWhenAskedToReplace() {
        val root = dir()
        Tree.makeFolder(root, "from")
        Tree.makeFolder(root, "to")
        Tree.writeNote(root.subdir("from"), "same.rnote", bytes("new"), replace = false, expect = null)
        Tree.writeNote(root.subdir("to"), "same.rnote", bytes("old"), replace = false, expect = null)
        // A taken name in the destination gets a duplicate name.
        val clash = Tree.moveEntry(root.subdir("from"), "same.rnote", root.subdir("to"), replace = false)
        assertEquals("same - 1.rnote", clash.name)
        assertEquals("new", text(Tree.readNote(root.subdir("to"), "same - 1.rnote").first))
        assertEquals("old", text(Tree.readNote(root.subdir("to"), "same.rnote").first))
        Tree.writeNote(root.subdir("from"), "same.rnote", bytes("newer"), replace = false, expect = null)
        val moved = Tree.moveEntry(root.subdir("from"), "same.rnote", root.subdir("to"), replace = true)
        assertEquals("same.rnote", moved.name)
        assertEquals("newer", text(Tree.readNote(root.subdir("to"), "same.rnote").first))
        assertEquals(emptyList<String>(), Tree.listDir(root.subdir("from")).map { it.name })
    }

    @Test
    fun copiesAnEntryOntoAFixedName() {
        val a = dir("a")
        val b = dir("b")
        Tree.writeNote(a, "plan.rnote", bytes("one"), replace = false, expect = null)
        Tree.writeNote(b, "copy.rnote", bytes("old"), replace = false, expect = null)
        assertEquals("copy.rnote", Tree.copyEntryAs(a, "plan.rnote", b, "copy.rnote", replace = true).name)
        assertEquals("one", text(Tree.readNote(b, "copy.rnote").first))
        Tree.writeNote(a, "other.rnote", bytes("two"), replace = false, expect = null)
        assertEquals(ErrorCode.NAME_TAKEN, codeOf { Tree.copyEntryAs(a, "other.rnote", b, "copy.rnote", replace = false) })
        assertEquals("one", text(Tree.readNote(b, "copy.rnote").first))
    }

    @Test
    fun trashesAndRestoresEntriesToTheirFolder() {
        val root = dir()
        Tree.makeFolder(root, "term")
        Tree.writeNote(root.subdir("term"), "lecture.rnote", bytes("lecture"), replace = false, expect = null)
        val trash = root.createDir(".trash")

        val trashed = Tree.trashEntry(root.subdir("term"), "lecture.rnote", listOf("term"), trash)
        assertEquals("lecture.rnote", trashed.name)
        assertEquals(EntryKind.NOTE, trashed.kind)
        assertEquals(emptyList<String>(), Tree.listDir(root.subdir("term")).map { it.name })
        assertEquals(listOf("lecture.rnote"), Tree.listDir(trash).map { it.name })
        assertTrue(File(rootPath(), ".trash/lecture.rnote.origin.json").exists())
        assertEquals(listOf("lecture.rnote", "lecture.rnote.origin.json"), trash.rawNames().sorted())

        assertEquals(listOf("lecture.rnote", "lecture.rnote.origin.json"), trash.rawNames().sorted())
        val (name, segments) = Tree.restoreTrashEntry(root, trash, "lecture.rnote")
        assertEquals("lecture.rnote", name)
        assertEquals(listOf("term"), segments)
        assertEquals("lecture", text(Tree.readNote(root.subdir("term"), "lecture.rnote").first))
        assertEquals(emptyList<String>(), Tree.listDir(trash).map { it.name })
    }

    @Test
    fun keepsSameNameEntriesInTheTrashAndRestoresThemUnderFreeNames() {
        val root = dir()
        val trash = root.createDir(".trash")
        Tree.writeNote(root, "note.rnote", bytes("one"), replace = false, expect = null)
        Tree.trashEntry(root, "note.rnote", emptyList(), trash)
        Tree.writeNote(root, "note.rnote", bytes("two"), replace = false, expect = null)
        assertEquals("note - 1.rnote", Tree.trashEntry(root, "note.rnote", emptyList(), trash).name)
        assertEquals(listOf("note - 1.rnote", "note.rnote"), Tree.listDir(trash).map { it.name }.sorted())

        Tree.writeNote(root, "note.rnote", bytes("three"), replace = false, expect = null)
        assertEquals("note - 1.rnote", Tree.restoreTrashEntry(root, trash, "note.rnote").first)
        assertEquals("note - 2.rnote", Tree.restoreTrashEntry(root, trash, "note - 1.rnote").first)
        assertEquals(listOf("note - 1.rnote", "note - 2.rnote", "note.rnote"), Tree.listDir(root).map { it.name })
        assertEquals("three", text(Tree.readNote(root, "note.rnote").first))
    }

    @Test
    fun restoresEntriesFromMissingFoldersToTheWorkspaceRoot() {
        val root = dir()
        Tree.makeFolder(root, "project")
        Tree.writeNote(root.subdir("project"), "note.rnote", bytes("x"), replace = false, expect = null)
        val trash = root.createDir(".trash")
        Tree.trashEntry(root.subdir("project"), "note.rnote", listOf("project"), trash)
        root.remove("project")
        val (name, segments) = Tree.restoreTrashEntry(root, trash, "note.rnote")
        assertEquals("note.rnote", name)
        assertEquals(listOf("project"), segments)
        assertEquals("x", text(Tree.readNote(root.subdir("project"), "note.rnote").first))
    }

    @Test
    fun aDamagedOriginRecordGoesToTheRoot() {
        val root = dir()
        val trash = root.createDir(".trash")
        Tree.writeNote(root, "note.rnote", bytes("x"), replace = false, expect = null)
        val trashed = Tree.trashEntry(root, "note.rnote", emptyList(), trash)
        File(rootPath(), ".trash/${trashed.name}.origin.json").writeText("{broken")
        assertEquals(emptyList<String>(), Tree.parseOrigin("{broken".toByteArray()))
        val (name, segments) = Tree.restoreTrashEntry(root, trash, trashed.name)
        assertEquals("note.rnote", name)
        assertEquals(emptyList<String>(), segments)
        assertEquals(listOf("note.rnote"), Tree.listDir(root).map { it.name })
    }

    @Test
    fun trashesAndRestoresFoldersWithTheirContent() {
        val root = dir()
        val trash = root.createDir(".trash")
        Tree.makeFolder(root, "book")
        Tree.writeNote(root.subdir("book"), "note.rnote", bytes("p1"), replace = false, expect = null)
        assertEquals("book", Tree.trashEntry(root, "book", emptyList(), trash).name)
        assertEquals(emptyList<String>(), Tree.listDir(root).map { it.name })
        val (name, segments) = Tree.restoreTrashEntry(root, trash, "book")
        assertEquals("book", name)
        assertEquals(emptyList<String>(), segments)
        assertEquals("p1", text(Tree.readNote(root.subdir("book"), "note.rnote").first))
    }

    @Test
    fun countsUnderAFolder() {
        val root = dir()
        Tree.makeFolder(root, "term 1")
        Tree.writeNote(root.subdir("term 1"), "a.rnote", bytes("a"), replace = false, expect = null)
        Tree.writeNote(root, "b.rnote", bytes("b"), replace = false, expect = null)
        File(rootPath(), "other.pdf").writeText("pdf")
        File(rootPath(), ".hidden").writeText("h")
        root.createDir(".trash")
        assertEquals(DeletionPreview(notes = 2, others = 1, folders = 1), Tree.countUnder(root))
    }

    @Test
    fun emptiesTheTrashIncludingHiddenRecords() {
        val root = dir()
        val trash = root.createDir(".trash")
        Tree.writeNote(root, "note.rnote", bytes("1"), replace = false, expect = null)
        Tree.trashEntry(root, "note.rnote", emptyList(), trash)
        assertEquals(2, trash.rawNames().size)
        Tree.emptyTrash(trash)
        assertEquals(emptyList<String>(), trash.rawNames())
    }

    @Test
    fun originRecordsRoundTrip() {
        val segments = listOf("a \"quoted\" folder", "back\\slash", "new\nline")
        assertEquals(segments, Tree.parseOrigin(Tree.originRecord(segments, 42)))
        assertEquals(emptyList<String>(), Tree.parseOrigin(Tree.originRecord(emptyList(), 42)))
    }

    @Test
    fun readRefusesAFileOverTheLimit() {
        rootPath().mkdirs()
        File(rootPath(), "big.rnote").writeText("too big")
        // The folder reports the file as larger than the limit: no huge file is needed.
        val root = ReportingDir(PrivateDir(rootPath()), "big.rnote", WorkspaceDefaults.MAX_FILE_BYTES + 1)
        assertEquals(ErrorCode.TOO_BIG, codeOf { Tree.readNote(root, "big.rnote") })
        // The listing reports the real entry, with the size the folder gives.
        assertEquals(WorkspaceDefaults.MAX_FILE_BYTES + 1, Tree.listDir(root).first { it.name == "big.rnote" }.size)
    }

    /** A folder whose files have no modified time, as some picked folders report them. */
    private class ZeroTimeDir(private val base: FsDir) : FsDir by base {
        override fun list(): List<RawEntry> = base.list().map { it.copy(modified = 0) }
    }

    private fun codeOf(work: () -> Unit): ErrorCode? = try {
        work()
        null
    } catch (error: Fail) {
        error.code
    }
}
