package com.rnote.android.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The replacement of an existing file in a folder whose provider may or may not rename, driven
 * through the small operations of the folder (`Tree.replaceFile`), so the same code runs in these
 * unit tests and in [SafDir] on the device. The new bytes are staged and verified first (by the
 * caller); `replaceFile` then puts them in place:
 *  - with a storage that renames: the old file is renamed to a free, visible backup name, the
 *    staged file to the wanted name, name and checksum are checked, and only then is the backup
 *    deleted; a failure puts the old file back under its name;
 *  - without rename: a verified copy of the old file is made as backup, the new bytes are streamed
 *    in place, the checksum is checked, then the backup and the staged file are deleted; a failure
 *    writes the old bytes back, and if even that fails the backup stays under the name the error
 *    gives and the staged file is kept while it may be the only other copy.
 */
class ReplaceSafetyTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun bytes(text: String) = text.toByteArray(Charsets.UTF_8)
    private fun text(bytes: ByteArray) = bytes.toString(Charsets.UTF_8)

    /** A renaming folder (like a private folder or a provider that supports rename). */
    private fun dir(name: String, fail: (Op, String) -> Boolean = { _, _ -> false }): OpFake {
        val file = File(temp.root, name).apply { mkdirs() }
        return OpFake(PrivateDir(file), fail)
    }

    /** A picked-like folder without rename: it writes in place only. */
    private fun inPlaceDir(name: String, fail: (Op, String) -> Boolean = { _, _ -> false }): OpFake {
        val file = File(temp.root, name).apply { mkdirs() }
        return OpFake(PrivateDir(file), fail, renames = false)
    }

    private fun fileAt(dir: String, name: String) = File(temp.root, "$dir/$name")

    private fun codeOf(work: () -> Unit): ErrorCode? = try {
        work()
        null
    } catch (error: Fail) {
        error.code
    }

    private fun all(dir: FsDir): List<String> = dir.rawNames().sorted()
    private fun stagedOf(dir: FsDir): List<String> = all(dir).filter { it.startsWith(TEMP_PREFIX) }

    private fun stage(d: FsDir, text: String): String {
        val staged = Tree.freeNameFor(d, Names.tempName())
        d.createFile(staged) { out -> out.write(bytes(text)) }
        return staged
    }

    private fun failOf(work: () -> Unit): Fail? = try {
        work()
        null
    } catch (error: Fail) {
        error
    }

    /** Stages `newText` and replaces `note.rnote` with it. */
    private fun replaceNote(d: FsDir, newText: String): ErrorCode? {
        val staged = stage(d, newText)
        return codeOf { Tree.replaceFile(d, "note.rnote", staged) }
    }

    // -------------------------------------------------------------------------
    // With rename
    // -------------------------------------------------------------------------

    @Test
    fun aReplaceWithRenamePutsTheNewBytesInPlaceAndDeletesTheBackup() {
        val d = dir("renaming")
        d.createFile("note.rnote") { out -> out.write(bytes("the old precious note")) }
        val code = replaceNote(d, "new")

        assertEquals(null, code)
        assertEquals("new", text(fileAt("renaming", "note.rnote").readBytes()))
        assertEquals(listOf("note.rnote"), all(d))
    }

    @Test
    fun aReplaceWhoseStagedFileCanNotTakeTheNamePutsTheOldOneBack() {
        // The first rename (old file to its backup) works; the second (staged file to the wanted
        // name) fails: the old file is renamed back and the staged file is kept where it was.
        val d = dir("rename-fails") { op, name -> op == Op.RENAME && name == "note.rnote" }
        d.createFile("note.rnote") { out -> out.write(bytes("the old precious note")) }
        val code = replaceNote(d, "new")

        assertNotNull(code)
        // The old file is back under its name; the staged file is not the last good copy any
        // more (the caller still holds the source) and goes, like any backup.
        assertEquals("the old precious note", text(fileAt("rename-fails", "note.rnote").readBytes()))
        assertEquals(emptyList<String>(), stagedOf(d))
        assertTrue(all(d).none { it.contains("~rn-backup") })
    }

    @Test
    fun aReplaceWhoseOldFileCanNotBeMovedAsideGoesInPlaceInstead() {
        // The provider refuses to rename the old file to its backup name: the replace falls back
        // to the in-place way behind a verified backup, and the new bytes still land.
        val d = dir("backup-refused") { op, name -> op == Op.RENAME && name.contains("~rn-backup") }
        d.createFile("note.rnote") { out -> out.write(bytes("the old precious note")) }
        val code = replaceNote(d, "new")

        assertEquals(null, code)
        assertEquals("new", text(fileAt("backup-refused", "note.rnote").readBytes()))
        assertEquals(listOf("note.rnote"), all(d))
    }

    @Test
    fun aReplaceWhoseProviderRenamesToAnotherNamePutsTheOldOneBack() {
        // A provider whose rename of the staged file answers with another name than asked: the
        // old file is back under its name, the new bytes are kept under the provider's name, and
        // the error says where.
        val d = RenamingToOther(dir("rename-other"))
        d.createFile("note.rnote") { out -> out.write(bytes("the old precious note")) }
        val staged = stage(d, "new")
        val error = failOf { Tree.replaceFile(d, "note.rnote", staged) }

        assertNotNull(error)
        assertTrue("the error names the provider's name: ${error!!.message}", error.message.contains("renamed-elsewhere"))
        // The old file is back under its name, and the stray name the provider gave the new file
        // does not stay beside it.
        assertEquals("the old precious note", text(fileAt("rename-other", "note.rnote").readBytes()))
        assertTrue("nothing of the new file stays: ${all(d)}", all(d).none { it == "renamed-elsewhere" || it.contains("~rn-backup") })
    }

    // -------------------------------------------------------------------------
    // Without rename: a verified backup, then stream in place
    // -------------------------------------------------------------------------

    @Test
    fun aReplaceWithoutRenameKeepsTheOldBytesWhenTheWriteFails() {
        // The in-place write fails once; restoring the backup also writes in place, so the second
        // write is let through: the old bytes are back and the staged file is removed.
        var attempts = 0
        val d = inPlaceDir("write-fails") { op, name -> op == Op.WRITE && name == "note.rnote" && attempts++ == 0 }
        d.createFile("note.rnote") { out -> out.write(bytes("the old precious note")) }
        val code = replaceNote(d, "new")

        assertNotNull(code)
        assertEquals("the old precious note", text(fileAt("write-fails", "note.rnote").readBytes()))
        assertEquals(listOf("note.rnote"), all(d))
    }

    @Test
    fun aReplaceWithoutRenameRemovesTheStagedFileOnlyWhenTheOldBytesAreBack() {
        // Writing in place always fails: the old bytes can not be put back, so the old file stays
        // as its verified backup and the staged file is kept (it may be the only good copy).
        val d = inPlaceDir("write-always-fails") { op, name -> op == Op.WRITE }
        d.createFile("note.rnote") { out -> out.write(bytes("the old precious note")) }
        val staged = stage(d, "new")
        val error = failOf { Tree.replaceFile(d, "note.rnote", staged) }
        assertNotNull(error)
        // The old bytes could not be written back: the old file stays as its visible backup.
        assertEquals("the old precious note", text(fileAt("write-always-fails", "note.rnote~rn-backup").readBytes()))
        assertTrue("the error names the backup: ${error!!.message}", error.message.contains("note.rnote~rn-backup"))
        assertEquals("the staged file is kept while it is the new copy", 1, stagedOf(d).size)
    }

    @Test
    fun aReplaceWithoutRenameRestoresTheOldBytesWhenTheReadBackDiffers() {
        // The write lands but reads back differently (one-shot): the old bytes are written back
        // from the backup and the staged file is removed.
        val d = CorruptingWrite(inPlaceDir("read-back"), "note.rnote")
        d.createFile("note.rnote") { out -> out.write(bytes("the old precious note")) }
        val code = replaceNote(d, "new")

        assertEquals(ErrorCode.VERIFY_FAILED, code)
        assertEquals("the old precious note", text(fileAt("read-back", "note.rnote").readBytes()))
        assertEquals(listOf("note.rnote"), all(d))
    }

    @Test
    fun aReplaceWithoutRenameLeavesTheBackupNamedWhenEvenTheRestoreFails() {
        // Writing in place always fails, and the backup's bytes can not be read back to write them
        // again either: the backup stays under its visible name the error gives, the old bytes
        // are in it, and the staged file is kept.
        var backupMade = false
        val d = inPlaceDir("restore-fails") { op, name ->
            if (op == Op.CREATE_FILE && name.contains("~rn-backup")) backupMade = true
            op == Op.WRITE || (op == Op.READ && backupMade && name.contains("~rn-backup"))
        }
        d.createFile("note.rnote") { out -> out.write(bytes("the old precious note")) }
        val staged = stage(d, "new")
        val error = failOf { Tree.replaceFile(d, "note.rnote", staged) }
        assertNotNull(error)
        assertTrue("the error names the backup: ${error!!.message}", error.message.contains("note.rnote~rn-backup"))
        assertEquals("the old precious note", text(fileAt("restore-fails", "note.rnote~rn-backup").readBytes()))
        assertEquals("the staged file is kept", 1, stagedOf(d).size)
    }

    @Test
    fun aReplaceWithoutRenameKeepsAnExistingBackupName() {
        // A backup name already visible (a stale one) is not overwritten: the new backup gets the
        // next free name, and after success nothing but the wanted file and the stale backup stay.
        val d = inPlaceDir("stale")
        d.createFile("note.rnote") { out -> out.write(bytes("old")) }
        d.createFile("note.rnote~rn-backup") { out -> out.write(bytes("stale backup")) }
        val code = replaceNote(d, "new")

        assertEquals(null, code)
        assertEquals("new", text(fileAt("stale", "note.rnote").readBytes()))
        assertEquals("stale backup", text(fileAt("stale", "note.rnote~rn-backup").readBytes()))
        assertEquals("no staged file stays", emptyList<String>(), stagedOf(d))
    }

    // -------------------------------------------------------------------------
    // Through PickedLike and the copy path
    // -------------------------------------------------------------------------

    @Test
    fun replacingOnAPickedLikeFolderPutsTheVerifiedCopyInPlace() {
        // PickedLike does not override replaceFile: the shared Tree.replaceFile does the work on
        // the small operations every folder has, so a picked fake and SafDir replace the same way.
        val picked = PickedLike(PrivateDir(File(temp.root, "picked").apply { mkdirs() }))
        Tree.writeNote(picked, "note.rnote", bytes("old"), replace = false, expect = null)
        val source = dir("source")
        source.createFile("new.rnote") { out -> out.write(bytes("new")) }

        assertEquals("note.rnote", Tree.copyEntryAs(source, "new.rnote", picked, "note.rnote", replace = true).name)
        assertEquals("new", text(fileAt("picked", "note.rnote").readBytes()))
        assertEquals(listOf("note.rnote"), all(picked))
    }

    @Test
    fun aFailedReplaceInAPickedFolderNeverDeletesTheOnlyGoodCopy() {
        val picked = PickedLike(PrivateDir(File(temp.root, "picked-fail").apply { mkdirs() }))
        Tree.writeNote(picked, "note.rnote", bytes("the old precious note"), replace = false, expect = null)
        val staged = stage(picked, "new")
        picked.fail = { op, _ -> op == Op.WRITE }

        assertNotNull(codeOf { Tree.replaceFile(picked, "note.rnote", staged) })
        assertEquals("the old precious note", text(fileAt("picked-fail", "note.rnote").readBytes()))
        assertTrue("nothing of the new file is left under a visible name", Tree.listDir(picked).none { it.name.startsWith(TEMP_PREFIX) || it.name.contains("~rn") })
    }

    /** A folder that stores something else than it is given for its first write into the target. */
    private class CorruptingWrite(private val base: OpFake, private val target: String) : FsDir by base {
        private var corrupted = false
        override fun writeInPlace(name: String, write: (java.io.OutputStream) -> Unit) {
            base.writeInPlace(name, write)
            if (name == target && !corrupted) {
                corrupted = true
                File(base.dirFile, name).writeBytes(ByteArray(1))
            }
        }
    }

    /** A folder whose provider moves the staged file somewhere else than asked. */
    private class RenamingToOther(private val base: OpFake) : FsDir by base {
        override fun renameFrom(fromDir: FsDir, fromName: String, to: String): Boolean {
            if (fromDir !is RenamingToOther) return false
            val inner = if (to == "note.rnote" && fromName.startsWith(TEMP_PREFIX)) "renamed-elsewhere" else to
            return base.renameFrom(base, fromName, inner)
        }
        override fun subdir(name: String): FsDir = RenamingToOther(base.subdir(name) as OpFake)
        override fun child(name: String): FsDir? = base.child(name)?.let { RenamingToOther(it as OpFake) }
        override fun sameAs(other: FsDir): Boolean = other is RenamingToOther && base.sameAs(other.base)
    }
}
