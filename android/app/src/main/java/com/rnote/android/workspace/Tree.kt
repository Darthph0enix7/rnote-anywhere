package com.rnote.android.workspace

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

/**
 * The tree operations every storage shares, written once on top of the small operations of
 * [FsDir]. Rename, duplicate, move, copy, trash and restore are the same for a private folder and
 * a picked folder, including moving between the two.
 *
 * Data safety:
 *  - A copied file is written while its SHA-256 is computed; a picked folder's copy is read back
 *    and compared, and a difference fails with [ErrorCode.VERIFY_FAILED].
 *  - A source is removed only after the whole copy, folders included, was written and verified.
 *  - When a copy fails part way, the incomplete copy is removed and the source stays.
 */
internal object Tree {
    private const val ORIGIN_SUFFIX = Names.ORIGIN_SUFFIX
    private val json = Json

    /** Lists the visible entries of a folder, sorted: folders first, then notes, then other files. */
    fun listDir(dir: FsDir): List<EntryInfo> = Names.sortEntries(dir.list().map { it.toEntry() })

    /**
     * Lists the entries of a trash folder for the user: the app's origin records and unfinished
     * temp files left out, but every other hidden file (one an older version copied along, a
     * folder's hidden children) listed: it is in the trash and the user must be able to see and
     * delete it. Folders first, then notes, then other files, in natural order.
     */
    fun listTrashDir(trash: FsDir): List<EntryInfo> = Names.sortEntries(
        trash.allEntries()
            .filter { !it.name.endsWith(ORIGIN_SUFFIX) && !it.name.startsWith(TEMP_PREFIX) }
            .map { it.toEntry() },
    )

    fun RawEntry.toEntry(): EntryInfo = EntryInfo(kind, name, modified, size)

    /** The child called `name`, exact case, or null. */
    fun findChild(dir: FsDir, name: String): EntryInfo? = dir.list().firstOrNull { it.name == name }?.toEntry()

    /** The child called `name` ignoring case, or null. */
    fun findChildInsensitive(dir: FsDir, name: String): EntryInfo? {
        val lower = name.lowercase()
        return dir.list().firstOrNull { it.name.lowercase() == lower }?.toEntry()
    }

    /** A folder's children as a set of lower-case names, ignoring hidden entries. */
    fun nameSet(dir: FsDir): Set<String> = dir.list().filter { !Names.isInternal(it.name) }.map { it.name.lowercase() }.toSet()

    // -------------------------------------------------------------------------
    // Notes and stamps
    // -------------------------------------------------------------------------

    /**
     * Reads a note's bytes in full, with the stamp taken from the same bytes. The listing is read
     * before the bytes, and the hash is of the bytes that were actually read, so the stamp
     * describes exactly what the reader saw.
     */
    fun readNote(dir: FsDir, name: String): Pair<ByteArray, NoteStamp> {
        val child = findChild(dir, name)
        if (child == null || child.kind == EntryKind.FOLDER) fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" is no longer there.", name)
        if (child.size > WorkspaceDefaults.MAX_FILE_BYTES) fail(ErrorCode.TOO_BIG, tooBig(child.size), name)
        // The listing's size is only a hint (a provider may report none or an old one): the bytes
        // read decide, so a file within the limit with no reported size still opens.
        val bytes = dir.openRead(name).use { readUpTo(it, WorkspaceDefaults.MAX_FILE_BYTES + 1) }
        if (bytes.size > WorkspaceDefaults.MAX_FILE_BYTES) fail(ErrorCode.TOO_BIG, tooBig(bytes.size.toLong()), name)
        val hash = sha256Of(bytes)
        return bytes to NoteStamp(size = bytes.size.toLong(), modified = child.modified, hash = hash)
    }

    private fun tooBig(bytes: Long): String =
        "The file is too large to open here (${Math.round(bytes / 1024.0 / 1024.0)} MB)."

    /** The stamp a write gives back: the bytes just written, and what the folder reports now. */
    private fun stampAfterWrite(dir: FsDir, name: String, bytes: ByteArray): NoteStamp {
        val entry = findChild(dir, name) ?: fail(ErrorCode.UNKNOWN, "Could not write \"$name\".", name)
        return NoteStamp(size = bytes.size.toLong(), modified = entry.modified, hash = sha256Of(bytes))
    }

    /**
     * Whether the note at `name` is still the one the stamp was taken from. When the folder reports
     * a modified time, and both the size and the time match the stamp's, it is taken as unchanged
     * and the bytes are not read: a change of the same size within the same second (the same size
     * and the same time) is therefore not caught here. Otherwise (the folder reports no time, or
     * the size or time differs) the file is read and its SHA-256 compared with the stamp's, so a
     * change of the same size made elsewhere is caught by the hash, and a time that moved without
     * a byte changing is not a change.
     */
    fun isUnchanged(dir: FsDir, name: String, stamp: NoteStamp): Boolean {
        val entry = findChild(dir, name)
        if (entry == null || entry.kind == EntryKind.FOLDER) return false
        if (entry.size == stamp.size && entry.modified == stamp.modified && stamp.modified > 0) return true
        return sameHash(dir.contentHash(name), stamp.hash)
    }

    /**
     * Writes a note. `replace` must be true to replace an existing note, and `expect`, when given,
     * refuses the write with [ErrorCode.MODIFIED] when the note changed since it was read (see
     * [isUnchanged]). Returns the entry and the new stamp.
     *
     * A private folder writes one temporary file in the same folder and renames it over the note.
     * A picked folder writes in place with mode "wt" and reads the file back; a difference fails
     * with [ErrorCode.VERIFY_FAILED] so the caller keeps its recovery copy (saving an open note
     * stays in place: the caller's recovery copy is the fallback). A copy that replaces a file
     * never writes over it (see [copyFile]).
     */
    fun writeNote(dir: FsDir, name: String, bytes: ByteArray, replace: Boolean, expect: NoteStamp?): WrittenNote {
        Names.checkName(name)
        val existing = findChild(dir, name)
        if (existing != null && existing.kind == EntryKind.FOLDER) {
            fail(ErrorCode.CONFLICT, "\"$name\" is a folder, so a note can not have that name.", name)
        }
        if (existing != null && !replace) fail(ErrorCode.NAME_TAKEN, "\"$name\" is already there.", name)
        if (existing != null && expect != null && !isUnchanged(dir, name, expect)) {
            fail(ErrorCode.MODIFIED, "\"$name\" was changed by someone else since it was read.", name)
        }
        if (existing == null) {
            dir.createFile(name) { out -> out.write(bytes) }
            if (dir.writesInPlace && !sameHash(dir.contentHash(name), sha256Of(bytes))) {
                dir.removeQuietly(name)
                fail(ErrorCode.VERIFY_FAILED, "\"$name\" did not read back as it was written.", name)
            }
        } else {
            dir.writeInPlace(name) { out -> out.write(bytes) }
            if (dir.writesInPlace && !sameHash(dir.contentHash(name), sha256Of(bytes))) {
                fail(ErrorCode.VERIFY_FAILED, "\"$name\" did not read back as it was written. Keep your recovery copy.", name)
            }
        }
        val entry = findChild(dir, name) ?: fail(ErrorCode.UNKNOWN, "Could not write \"$name\".", name)
        return WrittenNote(entry, stampAfterWrite(dir, name, bytes))
    }

    private fun FsDir.removeQuietly(name: String) {
        try {
            remove(name)
        } catch (_: Exception) {
            // already gone or a cleanup that failed; the error that brought us here matters more
        }
    }

    // -------------------------------------------------------------------------
    // Folders, copies and moves
    // -------------------------------------------------------------------------

    /** Creates a folder, refusing a name that is taken ignoring case. */
    fun makeFolder(dir: FsDir, name: String): EntryInfo {
        Names.checkName(name)
        if (findChildInsensitive(dir, name) != null) fail(ErrorCode.NAME_TAKEN, "\"$name\" is already there.", name)
        val created = dir.createDir(name)
        return EntryInfo(EntryKind.FOLDER, created.name, 0, 0)
    }

    /** The name a copy or move into `dir` gets: its own when free, else a duplicate name. */
    fun freeNameFor(dir: FsDir, name: String): String {
        val taken = nameSet(dir)
        return Names.trashName(name) { taken.contains(it.lowercase()) }
    }

    /**
     * Renames a folder, note or other file in place. A name that is taken ignoring case is
     * refused. Changing only the case of a name is allowed, also on a file system that ignores
     * case: it goes through a temporary name.
     */
    fun renameEntry(dir: FsDir, name: String, to: String): EntryInfo {
        Names.checkName(to)
        val source = findChild(dir, name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        val clash = findChildInsensitive(dir, to)
        if (clash != null && !Names.sameName(clash.name, name)) fail(ErrorCode.NAME_TAKEN, "\"$to\" is already there.", to)
        if (clash != null && clash.name == name && name == to) return source
        val before = nameSet(dir)
        var moved = false
        try {
            moveTo(dir, name, dir, to, replace = false)
            moved = true
        } catch (failure: Fail) {
            // The provider may have renamed the entry but under another name than asked.
            moved = findChild(dir, name) == null && findChild(dir, to) == null
            if (!moved) throw failure
        }
        // What is really there: the name asked for when the rename gave it, else the one new name
        // the provider chose (never a hidden temporary name left behind silently).
        findChild(dir, to)?.let { return it }
        if (Names.sameName(name, to)) findChildInsensitive(dir, to)?.let { return it }
        if (moved) {
            val fresh = dir.list().filter { it.name != name && it.name.lowercase() !in before }
            if (fresh.size == 1) return fresh[0].toEntry()
        }
        fail(ErrorCode.UNKNOWN, "Could not rename \"$name\".", name)
    }

    /** Duplicates an entry in place under its duplicate name. */
    fun duplicateEntry(dir: FsDir, name: String): EntryInfo {
        if (findChild(dir, name) == null) fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        val taken = nameSet(dir)
        val target = Names.duplicateName(name) { taken.contains(it.lowercase()) }
        copyInto(dir, name, dir, target, replace = false)
        return findChild(dir, target) ?: fail(ErrorCode.UNKNOWN, "Could not duplicate \"$name\".", name)
    }

    /**
     * Moves an entry into another folder, possibly in another storage, under a free name. Moving a
     * folder into itself fails with [ErrorCode.INVALID_MOVE]. `fromPath` and `into` are the
     * folders' places from their workspace roots, when the caller knows them.
     */
    fun moveEntry(
        fromDir: FsDir,
        name: String,
        toDir: FsDir,
        replace: Boolean,
        fromPath: List<String>? = null,
        into: List<String>? = null,
    ): EntryInfo {
        val source = findChild(fromDir, name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        if (source.kind == EntryKind.FOLDER) {
            if (fromPath != null && into != null && into.size > fromPath.size && into[fromPath.size] == name &&
                fromPath.indices.all { into[it] == fromPath[it] }
            ) {
                fail(ErrorCode.INVALID_MOVE, "\"$name\" can not be moved inside itself.", name)
            }
            val sourceDir = fromDir.child(name)
            if (!fromDir.sameAs(toDir) && sourceDir != null && sourceDir.contains(toDir)) {
                fail(ErrorCode.INVALID_MOVE, "\"$name\" can not be put inside itself.", name)
            }
        }
        val existing = findChild(toDir, name)
        if (existing != null && existing.kind == EntryKind.FOLDER && source.kind == EntryKind.FOLDER &&
            !(fromDir.sameAs(toDir) && existing.name == name)
        ) {
            fail(ErrorCode.NAME_TAKEN, "\"${toDir.name}\" already has a folder \"$name\".", name)
        }
        if (sameEntry(fromDir, name, toDir, name)) return source
        if (replace) {
            if (existing != null && existing.kind == EntryKind.FOLDER && source.kind != EntryKind.FOLDER) {
                fail(ErrorCode.NAME_TAKEN, "\"$name\" is a folder.", name)
            }
            if (existing != null && existing.kind != EntryKind.FOLDER && source.kind == EntryKind.FOLDER) {
                fail(ErrorCode.NAME_TAKEN, "\"$name\" is a file.", name)
            }
            return moveTo(fromDir, name, toDir, name, replace = true)
        }
        val chosen = freeNameFor(toDir, name)
        return moveTo(fromDir, name, toDir, chosen, replace = false)
    }

    /**
     * True when `fromDir/name` and `toDir/to` are the very same entry: the same folder (also when
     * one workspace is a folder inside another, reached through another tree Uri) and the same
     * name. Moving or copying an entry onto itself must do nothing: writing it onto itself would
     * empty it.
     */
    private fun sameEntry(fromDir: FsDir, name: String, toDir: FsDir, to: String): Boolean =
        fromDir.sameAs(toDir) && toDir.list().any { it.name == to } && to == name && findChild(fromDir, name) != null

    /**
     * Moves `fromDir/name` onto the fixed name `to` in `toDir`. The storage's own move is used where
     * it can (a rename, or DocumentsContract.moveDocument for a provider that supports it): a folder
     * takes all of its children along, hidden ones included. Otherwise it copies (verified) and
     * removes the source only after the copy succeeded. A source that can not be removed is an
     * error that says a copy was made: the copy stays, nothing is deleted, and the caller is told.
     */
    fun moveTo(fromDir: FsDir, name: String, toDir: FsDir, to: String, replace: Boolean): EntryInfo {
        val source = findChild(fromDir, name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        val existing = findChild(toDir, to)
        if (sameEntry(fromDir, name, toDir, to)) return source
        if (existing != null && !replace) fail(ErrorCode.NAME_TAKEN, "\"$to\" is already there.", to)
        if (existing == null) {
            val moved = if (fromDir.sameAs(toDir)) renameInPlace(toDir, name, to) else moveNatively(fromDir, name, toDir, to)
            if (moved) return findChild(toDir, to) ?: fail(ErrorCode.UNKNOWN, "Could not move \"$name\".", name)
        }
        // Copy, verify, then remove the source. A failed copy leaves the source in place.
        copyInto(fromDir, name, toDir, to, replace, Meta.MOVE)
        try {
            fromDir.remove(name)
        } catch (_: Exception) {
            val where = if (fromDir.sameAs(toDir)) "\"$to\"" else "\"$to\" in \"${toDir.name}\""
            throw Fail(
                ErrorCode.UNKNOWN,
                "A copy of \"$name\" was made as $where, but the original could not be removed.",
                name,
                copyMade = true,
            )
        }
        return findChild(toDir, to) ?: fail(ErrorCode.UNKNOWN, "Could not move \"$name\".", name)
    }

    /**
     * The storage's own move into another folder. A provider can report a failure before or after it
     * moved the entry, so after one the place of the entry decides: still at its source, it is copied
     * instead (false); arrived, it counts as moved (true); in neither place, the failure is passed on.
     */
    private fun moveNatively(fromDir: FsDir, name: String, toDir: FsDir, to: String): Boolean {
        val failure = try {
            return toDir.moveEntry(fromDir, name, toDir, to)
        } catch (error: Exception) {
            error
        }
        if (findChild(fromDir, name) != null) return false
        if (findChild(toDir, to) != null) return true
        throw failure
    }

    /**
     * Renames in place. A rename that only changes the case on a file system that ignores case goes
     * through a temporary name. The temporary name looks like the entry's own (`note.rnote~rn-tmp`),
     * so the user can see it, and when the second step fails the old name is put back or the file is
     * found under the temporary name instead of being left where nobody looks.
     */
    private fun renameInPlace(dir: FsDir, name: String, to: String): Boolean {
        if (dir.renameFrom(dir, name, to)) return true
        if (Names.sameName(name, to) && name != to && findChild(dir, name) != null) {
            val temp = Names.caseTempName(name)
            if (dir.renameFrom(dir, name, temp)) {
                if (findChild(dir, to) != null) return true
                if (dir.renameFrom(dir, temp, to)) return true
                if (findChild(dir, to) != null) return true
                val back = findChild(dir, temp)?.let { findChild(dir, name) != null || dir.renameFrom(dir, temp, name) } ?: true
                if (back) return false
                fail(ErrorCode.UNKNOWN, "Could not rename \"$name\"; it is called \"$temp\" now.", name)
            }
        }
        return false
    }

    /** Copies an entry into another folder (possibly another storage) under a free name. */
    fun copyEntryTo(fromDir: FsDir, name: String, toDir: FsDir): EntryInfo {
        val source = findChild(fromDir, name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        if (source.kind == EntryKind.FOLDER) {
            val sourceDir = fromDir.child(name)
            if (sourceDir != null && sourceDir.contains(toDir)) {
                fail(ErrorCode.INVALID_MOVE, "\"$name\" can not be put inside itself.", name)
            }
        }
        val chosen = freeNameFor(toDir, name)
        copyInto(fromDir, name, toDir, chosen, replace = false)
        return findChild(toDir, chosen) ?: fail(ErrorCode.UNKNOWN, "Could not copy \"$name\".", name)
    }

    /**
     * Copies an entry onto a fixed name in another folder, replacing a file of that name when
     * `replace` (by writing a new file, verifying it, and letting it take the old one's place:
     * the old file stays whole when anything fails). Copying an entry onto itself does nothing
     * and returns it.
     */
    fun copyEntryAs(fromDir: FsDir, name: String, toDir: FsDir, to: String, replace: Boolean): EntryInfo {
        val source = findChild(fromDir, name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        // The same place: the copy IS the file. Writing it onto itself would empty it, so nothing
        // is done (also when one workspace is a subfolder of another and both are picked folders).
        if (sameEntry(fromDir, name, toDir, to)) return findChild(toDir, to) ?: source
        if (source.kind == EntryKind.FOLDER) {
            val sourceDir = fromDir.child(name)
            if (sourceDir != null && sourceDir.contains(toDir)) {
                fail(ErrorCode.INVALID_MOVE, "\"$name\" can not be put inside itself.", name)
            }
        }
        copyInto(fromDir, name, toDir, to, replace)
        return findChild(toDir, to) ?: fail(ErrorCode.UNKNOWN, "Could not copy \"$name\".", name)
    }

    /**
     * Copies `fromDir/name` into `toDir` as `to`. A file is streamed from its reader to the
     * destination while its SHA-256 is computed; a picked folder's copy is read back and the
     * checksums compared, a difference fails with [ErrorCode.VERIFY_FAILED]. A folder is copied
     * with all of its children, hidden ones included (see [copyChildren]). When anything fails,
     * what was already copied is removed and the source stays.
     *
     * With `replace` an existing file stays whole until the new one is complete: the copy is
     * written as a new file, verified, and only then takes the old one's place (a rename in a
     * private folder, the verified replacement of a picked folder).
     */
    private fun copyInto(
        fromDir: FsDir,
        name: String,
        toDir: FsDir,
        to: String,
        replace: Boolean,
        meta: Meta = Meta.PERSONAL,
    ) {
        val source = findChild(fromDir, name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        val existing = findChild(toDir, to)
        if (sameEntry(fromDir, name, toDir, to)) return
        if (source.kind == EntryKind.FOLDER) {
            if (existing != null && existing.kind != EntryKind.FOLDER) {
                fail(ErrorCode.CONFLICT, "\"$to\" is a file, so a folder can not have that name.", to)
            }
            if (existing == null) {
                val created = toDir.createDir(to)
                try {
                    copyChildren(fromDir, name, created, meta)
                } catch (error: Exception) {
                    toDir.removeQuietly(to)
                    throw error
                }
            } else {
                val created = toDir.subdir(to)
                copyChildren(fromDir, name, created, meta)
            }
            return
        }
        if (existing != null && existing.kind == EntryKind.FOLDER) {
            fail(ErrorCode.CONFLICT, "\"$to\" is a folder, so a file can not have that name.", to)
        }
        if (existing != null && !replace) fail(ErrorCode.NAME_TAKEN, "\"$to\" is already there.", to)
        copyFile(fromDir, name, toDir, to, replace = existing != null)
    }

    /** Which hidden entries a copy of a folder carries along. */
    private enum class Meta {
        /** A move or trash: every child, hidden files of the user and the app's trash included. */
        MOVE,

        /** A copy or duplicate: only the app's own unfinished temp files are left out, nothing of the user. */
        PERSONAL,
    }

    /**
     * Copies every child of `fromDir/name` into `dest`; what was copied is removed on failure.
     * A move carries everything: hidden files of other apps (`.nomedia`, `.git`) and the app's own
     * trash included. A copy leaves out only the app's own unfinished temporary files.
     */
    private fun copyChildren(fromDir: FsDir, name: String, dest: FsDir, meta: Meta) {
        val source = fromDir.subdir(name)
        val added = ArrayList<String>()
        try {
            for (child in source.allEntries()) {
                if (meta == Meta.PERSONAL && child.name.startsWith(TEMP_PREFIX)) continue
                if (dest.allEntries().any { it.name == child.name }) continue
                if (child.kind == EntryKind.FOLDER) {
                    val created = dest.createDir(child.name)
                    added.add(child.name)
                    copyChildren(source, child.name, created, meta)
                } else {
                    copyFile(source, child.name, dest, child.name, replace = false)
                    added.add(child.name)
                }
            }
        } catch (error: Exception) {
            for (item in added.asReversed()) dest.removeQuietly(item)
            throw error
        }
    }

    /**
     * Copies the file `fromDir/name` into `toDir` as `to`. Without `replace` it is a new file. With
     * `replace` the existing file must stay whole until the new one is safe: the new bytes are
     * written to a new file in the same folder, verified against the checksum, and only then do they
     * take the old file's place ([replaceFile]: a rename where the storage has one, a verified backup
     * and a streamed write in place otherwise).
     * A failure at any step removes the new file and leaves the old one as it was.
     */
    private fun copyFile(fromDir: FsDir, name: String, toDir: FsDir, to: String, replace: Boolean) {
        if (!replace) {
            writeFresh(fromDir, name, toDir, to)
            return
        }
        val staged = freeNameFor(toDir, Names.tempName())
        writeFresh(fromDir, name, toDir, staged, verify = true)
        replaceFile(toDir, to, staged)
    }

    /**
     * Lets the verified new file `staged` take the place of the existing file `name` in `dir`.
     * The old file stays whole until the new one is in place:
     *  - where the storage renames ([FsDir.renameFrom]): the old file is moved to a free, visible
     *    backup name, the staged file is moved to the wanted name, the name and the checksum are
     *    checked, and only then is the backup deleted. A failure puts the old file back: first by
     *    renaming the backup to its name, else by writing its bytes back, and if neither works the
     *    error names the backup;
     *  - where the storage does not rename: a verified copy of the old file is made as backup,
     *    the new bytes are streamed in place (the whole file is never in memory), the checksum is
     *    checked, and only then are the backup and the staged file deleted. A failure writes the
     *    old bytes back from the backup; if that fails too, the backup stays and is named.
     *
     * The staged file is only removed when it is not the last good copy: after it was moved (no
     * file to remove), or when the new file is in place or the old file is back.
     */
    fun replaceFile(dir: FsDir, name: String, staged: String) {
        val target = findChild(dir, name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        // The staged file has a hidden temporary name: it is looked up in the raw listing.
        val source = dir.allEntries().firstOrNull { it.name == staged }
            ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$staged\" is no longer there.", staged)
        if (target.kind == EntryKind.FOLDER || source.kind == EntryKind.FOLDER) {
            fail(ErrorCode.CONFLICT, "\"$name\" is a folder.", name)
        }
        val expected = dir.contentHash(staged)
            ?: fail(ErrorCode.UNKNOWN, "Could not read \"$staged\" back.", staged)
        val backup = freeNameFor(dir, Names.backupName(name))
        if (!dir.renameFrom(dir, name, backup)) {
            replaceInPlace(dir, name, staged, expected)
            return
        }
        // The old file is under the visible backup name and the wanted name is free. The staged
        // file goes to the wanted name. A provider may answer the rename without renaming, or
        // with another name: then it is looked for by its bytes.
        val before = dir.rawNames().toSet()
        val renamed = try {
            dir.renameFrom(dir, staged, name)
        } catch (_: Exception) {
            false
        }
        if (renamed && sameHash(dir.contentHash(name), expected)) {
            // The new file is in place and reads back as written: only now the old one goes.
            dir.removeQuietly(backup)
            return
        }
        val token = tokenStaged(dir, name, staged, backup, expected, before)
        // Where the old bytes are put back: renaming the backup over the wanted name where it is
        // free, else writing them back (a provider whose rename to the wanted name failed after
        // moving the old file aside). False only when neither works: then the backup stays.
        val recovered = recoverOld(dir, name, backup)
        if (token == name) {
            // The staged file took the wanted name but did not read back as written: the old bytes
            // came back over it, or the new bytes stay under the name and the old file as backup.
            if (!recovered) {
                fail(
                    ErrorCode.UNKNOWN,
                    "Could not replace \"$name\": it did not read back as it was written; the old file is kept as \"$backup\".",
                    name,
                )
            }
            fail(ErrorCode.VERIFY_FAILED, "Could not replace \"$name\": it did not read back as it was written.", name)
        }
        if (!recovered) {
            val new = if (token == null) "the new one is no longer there" else "the new one is kept as \"$token\""
            fail(ErrorCode.UNKNOWN, "Could not replace \"$name\": the old file is kept as \"$backup\" and $new.", name)
        }
        // The old file is back under its name: the new file is no longer the last good copy and
        // goes; a name nobody asked for must not stay beside the user's file.
        if (token != null) dir.removeQuietly(token)
        val why = when (token) {
            null -> "it was not changed"
            staged -> "it was not changed"
            else -> "the folder kept the new file as \"$token\""
        }
        fail(ErrorCode.UNKNOWN, "Could not replace \"$name\": $why.", name)
    }

    /**
     * The name the new file (the staged file's bytes) has now, or null when it has none: `name`
     * when it took the wanted name (and read back differently), `staged` when it is still where
     * it was, else the one other name the provider gave it.
     */
    private fun tokenStaged(dir: FsDir, name: String, staged: String, backup: String, expected: ByteArray, before: Set<String>): String? {
        // The staged file is still where it was: no rename happened.
        if (staged in dir.rawNames()) return staged
        // The staged file took the wanted name but reads back differently.
        val entries = dir.allEntries()
        if (entries.any { it.name == name } && sameHash(dir.contentHash(name), expected)) return name
        // The provider renamed it to a name nobody asked for: a name that was not there before.
        for (entry in entries) {
            if (entry.kind == EntryKind.FOLDER || entry.name in before || entry.name == name || entry.name == backup) continue
            if (sameHash(dir.contentHash(entry.name), expected)) return entry.name
        }
        return null
    }

    /**
     * Puts the old file (under `backup`) back under `name`: a rename back first, else its bytes
     * written back and checked. True when the old file is under its name again; when false the
     * backup is still there under its visible name.
     */
    private fun recoverOld(dir: FsDir, name: String, backup: String): Boolean {
        val oldHash = dir.contentHash(backup) ?: return false
        val byRename = try {
            dir.renameFrom(dir, backup, name)
        } catch (_: Exception) {
            false
        }
        if (byRename) return sameHash(dir.contentHash(name), oldHash)
        if (!writeBackOld(dir, name, backup, oldHash)) return false
        // The old bytes are back under the name: the backup is not needed any more.
        dir.removeQuietly(backup)
        return true
    }

    /**
     * Replaces `name` where the storage can not rename: a verified copy of the old file as
     * backup, the new bytes streamed in place, the checksum checked, then the backup and the
     * staged file deleted. A failure puts the old bytes back from the backup; if that fails too,
     * the backup stays and the error names it, and the staged file is kept while it may be the
     * only copy.
     */
    private fun replaceInPlace(dir: FsDir, name: String, staged: String, expected: ByteArray) {
        val oldHash = dir.contentHash(name)
        val backup = freeNameFor(dir, Names.backupName(name))
        val backupError: Fail? = try {
            dir.createFile(backup) { out -> copyFrom(dir, name, out) }
            if (sameHash(dir.contentHash(backup), oldHash)) null
            else {
                dir.removeQuietly(backup)
                Fail(ErrorCode.VERIFY_FAILED, "Could not make a backup of \"$name\" before replacing it.", name)
            }
        } catch (error: Fail) {
            Fail(codeOf(error), "Could not make a backup of \"$name\" before replacing it: ${error.message}", name)
        } catch (error: Exception) {
            Fail(ErrorCode.UNKNOWN, "Could not make a backup of \"$name\" before replacing it: ${error.message}", name)
        }
        if (backupError != null) {
            // The old file is whole and the new one was never put in its place: the staged file
            // is not the last good copy and goes.
            removeStaged(dir, staged)
            throw backupError
        }
        val failure: Fail? = try {
            dir.writeInPlace(name) { out -> copyFrom(dir, staged, out) }
            if (sameHash(dir.contentHash(name), expected)) null
            else Fail(ErrorCode.VERIFY_FAILED, "Could not write \"$name\": it did not read back as it was written.", name)
        } catch (error: Fail) {
            error
        } catch (error: Exception) {
            Fail(codeOf(error), "Could not write \"$name\".", name)
        }
        if (failure == null) {
            // The new file is in place and reads back right: the backup and the staged file go.
            dir.removeQuietly(backup)
            removeStaged(dir, staged)
            return
        }
        // The write failed or read back differently: the old bytes come back from the backup.
        val restored = oldHash != null &&
            (sameHash(dir.contentHash(name), oldHash) || writeBackOld(dir, name, backup, oldHash))
        if (restored) {
            dir.removeQuietly(backup)
            removeStaged(dir, staged)
            throw failure
        }
        val given = if (findChild(dir, name) != null && sameHash(dir.contentHash(name), expected)) {
            // The new bytes are under the wanted name after all: the staged file is then not the
            // last copy and goes, while the backup stays named in the error.
            removeStaged(dir, staged)
            "the new file is under \"$name\""
        } else {
            if (stagedPresent(dir, staged)) "the new file is kept as \"$staged\"" else "the new file is no longer there"
        }
        fail(
            ErrorCode.UNKNOWN,
            "Could not replace \"$name\": ${failure.message} The old file is kept as \"$backup\" and $given.",
            name,
        )
    }

    private fun stagedPresent(dir: FsDir, staged: String): Boolean = dir.rawNames().contains(staged)

    private fun removeStaged(dir: FsDir, staged: String) {
        if (stagedPresent(dir, staged)) dir.removeQuietly(staged)
    }

    /**
     * Writes the backup's bytes back under `name` and checks them, in place when `name` is still
     * there, as a new file when the backup was moved out of the way. False when the storage refused.
     */
    private fun writeBackOld(dir: FsDir, name: String, backup: String, oldHash: ByteArray): Boolean = try {
        if (findChild(dir, name) != null) {
            dir.writeInPlace(name) { out -> copyFrom(dir, backup, out) }
        } else {
            dir.createFile(name) { out -> copyFrom(dir, backup, out) }
        }
        sameHash(dir.contentHash(name), oldHash)
    } catch (_: Exception) {
        false
    }

    /** Streams a file of `dir` into `out` in blocks: the whole file is never held in memory. */
    private fun copyFrom(dir: FsDir, name: String, out: OutputStream) {
        dir.openRead(name).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
            }
        }
    }

    /**
     * Writes a new file `to` in `toDir` from `fromDir/name`, with its SHA-256 computed as it is
     * written. A picked folder's copy is read back and compared, a difference fails with
     * [ErrorCode.VERIFY_FAILED]; when it fails, the new file is removed.
     */
    private fun writeFresh(fromDir: FsDir, name: String, toDir: FsDir, to: String, verify: Boolean = toDir.writesInPlace) {
        val digest = MessageDigest.getInstance("SHA-256")
        val copy = { out: OutputStream ->
            fromDir.openRead(name).use { input ->
                val hashing = DigestOutputStream(out, digest)
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    hashing.write(buffer, 0, read)
                }
                hashing.flush()
            }
        }
        // createFile removes its own half-written file when the write fails.
        toDir.createFile(to) { out -> copy(out) }
        if (verify) {
            val expected = digest.digest()
            if (!sameHash(toDir.contentHash(to), expected)) {
                toDir.removeQuietly(to)
                fail(ErrorCode.VERIFY_FAILED, "Could not write \"$to\": it did not read back as it was written.", to)
            }
        }
    }

    // -------------------------------------------------------------------------
    // The trash
    // -------------------------------------------------------------------------

    /**
     * Puts an entry in the trash folder under a free name and remembers the folder it came from.
     * The origin record is written first; the entry is moved after it. A move that fails removes
     * the record so the trash is as it was; the entry stays where it came from. When the entry
     * could not be removed from its place after a complete, verified copy was made, the record
     * stays with the copy in the trash and the error says that the note is in both places.
     */
    fun trashEntry(fromDir: FsDir, name: String, fromSegments: List<String>, trash: FsDir): TrashItem {
        val source = findChild(fromDir, name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        val taken = nameSet(trash)
        val target = Names.trashName(name) { taken.contains(it.lowercase()) }
        val removed = System.currentTimeMillis()
        val record = originRecord(fromSegments, removed)
        val recordFile = recordName(target)
        // A record left behind without its entry (the entry was removed by hand or by an older
        // version) must not block trashing another entry of that name: the record is replaced.
        if (trash.rawNames().contains(recordFile)) trash.removeQuietly(recordFile)
        trash.createFile(recordFile) { out -> out.write(record) }
        try {
            moveTo(fromDir, name, trash, target, replace = false)
        } catch (error: Exception) {
            // Nothing reached the trash, or a complete copy did: keep the record with the copy, and
            // remove it only when the trash is as it was.
            val copied = try {
                findChild(trash, target) != null
            } catch (_: Exception) {
                true
            }
            if (!copied) trash.removeQuietly(recordFile)
            throw error
        }
        val info = source.copy(name = target)
        return TrashItem(workspace = "", entry = info)
    }

    internal fun originRecord(segments: List<String>, removed: Long): ByteArray =
        buildJsonObject {
            put("from", JsonArray(segments.map { JsonPrimitive(it) }))
            put("removed", JsonPrimitive(removed))
        }.toString().toByteArray(Charsets.UTF_8)

    /** The name of the hidden file that records where a trashed entry came from; the same in every folder. */
    internal fun recordName(entryName: String): String = Names.originName(entryName)

    private fun readOrigin(trash: FsDir, name: String): List<String> {
        val recordName = recordName(name)
        // The record is a hidden name, so it is looked up through the raw listing.
        if (!trash.rawNames().contains(recordName)) return emptyList()
        return try {
            parseOrigin(trash.openRead(recordName).use { readUpTo(it, 1024L * 1024L) })
        } catch (_: Exception) {
            // A damaged record: the entry goes back to the workspace root.
            emptyList()
        }
    }

    /** Reads the `from` list of a trash record; empty for anything damaged. */
    internal fun parseOrigin(bytes: ByteArray): List<String> {
        val text = bytes.toString(Charsets.UTF_8)
        val root = try {
            json.parseToJsonElement(text).jsonObject
        } catch (_: Exception) {
            return emptyList()
        }
        val array = root["from"] as? JsonArray ?: return emptyList()
        val out = ArrayList<String>(array.size)
        for (element in array) {
            val value = element as? JsonPrimitive ?: continue
            if (value.isString) out.add(value.content)
        }
        return out
    }

    /**
     * Puts a trashed entry back where it came from. Missing folders are created. A name that is
     * taken gets a duplicate suffix. The record is removed after the entry left the trash.
     * Returns where the entry ended up.
     */
    fun restoreTrashEntry(workspaceRoot: FsDir, trash: FsDir, entryName: String): Pair<String, List<String>> {
        val record = readOrigin(trash, entryName)
        var destination = workspaceRoot
        var segments = emptyList<String>()
        if (record.isNotEmpty()) {
            try {
                destination = ensurePath(workspaceRoot, record)
                segments = record
            } catch (_: Exception) {
                // A segment was removed or is now a note; the entry goes to the root.
                destination = workspaceRoot
                segments = emptyList()
            }
        }
        val target = freeNameFor(destination, entryName)
        // When this fails the entry is still in the trash, and its record stays with it.
        moveTo(trash, entryName, destination, target, replace = false)
        // The entry left the trash: only now is its record removed.
        trash.removeQuietly(recordName(entryName))
        return target to segments
    }

    /** Makes or opens every folder along `segments` under `root`. */
    fun ensurePath(root: FsDir, segments: List<String>): FsDir {
        var current = root
        for (segment in segments) {
            val existing = findChild(current, segment)
            current = if (existing != null) {
                if (existing.kind != EntryKind.FOLDER) fail(ErrorCode.FOLDER_NOT_FOUND, "\"$segment\" is not a folder.", segment)
                current.subdir(segment)
            } else {
                Names.checkName(segment)
                current.createDir(segment)
            }
        }
        return current
    }

    /** How many notes, folders and other entries a folder holds, recursively. Hidden entries left out. */
    fun countUnder(dir: FsDir): DeletionPreview {
        var notes = 0
        var folders = 0
        var others = 0
        for (child in dir.allEntries()) {
            if (Names.isInternal(child.name)) continue
            if (child.kind == EntryKind.FOLDER) {
                folders++
                val inner = dir.child(child.name)?.let { countUnder(it) }
                if (inner != null) {
                    notes += inner.notes
                    folders += inner.folders
                    others += inner.others
                }
            } else if (child.kind == EntryKind.NOTE) {
                notes++
            } else {
                others++
            }
        }
        return DeletionPreview(notes, others, folders)
    }

    /**
     * Removes everything in the trash for good: each entry first, then its origin record. A record
     * is never removed while its note stays. A failure does not stop the rest; the names that
     * could not be deleted are collected and the caller reports them.
     */
    fun emptyTrash(trash: FsDir): List<String> {
        val names = trash.rawNames()
        val files = names.filterNot { it.endsWith(ORIGIN_SUFFIX) }
        val records = names.filter { it.endsWith(ORIGIN_SUFFIX) }
        val failedEntries = HashSet<String>()
        val failed = ArrayList<String>()
        for (name in files) {
            try {
                trash.remove(name)
            } catch (_: Exception) {
                failedEntries.add(name)
                failed.add(name)
            }
        }
        for (record in records) {
            val base = record.removeSuffix(ORIGIN_SUFFIX)
            // The entry goes first: a record whose entry is still there is not removed.
            if (base in failedEntries) continue
            try {
                trash.remove(record)
            } catch (_: Exception) {
                failed.add(record)
            }
        }
        return failed
    }

    /**
     * Removes one entry from the trash with its record: the entry first, the record after. A
     * record whose entry could not be deleted stays.
     */
    fun deleteTrashEntry(trash: FsDir, name: String) {
        trash.remove(name)
        val record = recordName(name)
        if (trash.rawNames().contains(record)) trash.removeQuietly(record)
    }
}

/** Reads up to [limit] bytes from the stream. */
internal fun readUpTo(stream: InputStream, limit: Long): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (total < limit) {
        val wanted = minOf(buffer.size.toLong(), limit - total).toInt()
        val read = stream.read(buffer, 0, wanted)
        if (read < 0) break
        out.write(buffer, 0, read)
        total += read
    }
    return out.toByteArray()
}
