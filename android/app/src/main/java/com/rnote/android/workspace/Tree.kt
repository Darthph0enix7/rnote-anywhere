package com.rnote.android.workspace

/**
 * The tree operations every storage shares, written once against [FsDir]. Rename, duplicate,
 * move, copy, trash and restore are expressed through the primitives of the folder, so a private
 * folder and a picked folder behave the same and fail the same way.
 */
internal object Tree {
    private const val ORIGIN_SUFFIX = ".origin.json"

    /** Lists the visible entries of a folder, sorted: folders first, then notes, then other files. */
    fun listDir(dir: FsDir): List<EntryInfo> = Names.sortEntries(dir.list().map { it.toEntry() })

    fun RawEntry.toEntry(): EntryInfo = EntryInfo(kind, name, modified, size)

    /** The child called `name`, exact case, or null. */
    fun findChild(dir: FsDir, name: String): EntryInfo? = dir.list().firstOrNull { it.name == name }?.toEntry()

    /** The child called `name` ignoring case, or null. */
    fun findChildInsensitive(dir: FsDir, name: String): EntryInfo? {
        val lower = name.lowercase()
        return dir.list().firstOrNull { it.name.lowercase() == lower }?.toEntry()
    }

    /** The subfolder called `name`; fails with [ErrorCode.FOLDER_NOT_FOUND] when it is not there. */
    fun openSubdir(dir: FsDir, name: String): FsDir = dir.subdir(name)

    /** A folder's children as a set of lower-case names, ignoring hidden entries. */
    fun nameSet(dir: FsDir): Set<String> = dir.list().filter { !Names.isInternal(it.name) }.map { it.name.lowercase() }.toSet()

    /**
     * Reads a note's bytes in full, with the stamp the bytes were read at. The stamp is taken
     * before the bytes are read, so a change in between shows up as a difference on the next
     * write.
     */
    fun readNote(dir: FsDir, name: String): Pair<ByteArray, NoteStamp> {
        val child = findChild(dir, name)
        if (child == null || child.kind == EntryKind.FOLDER) fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" is no longer there.", name)
        if (child.size > WorkspaceDefaults.MAX_FILE_BYTES) {
            fail(ErrorCode.TOO_BIG, "The file is too large to open here (${Math.round(child.size / 1024.0 / 1024.0)} MB).", name)
        }
        val before = stampOf(dir, child)
        val bytes = dir.read(name)
        return bytes to before
    }

    /** The size and modified time of a note. */
    fun statNote(dir: FsDir, name: String): NoteStamp {
        // See stampMatches: a stamp part the storage does not report stays UNKNOWN and is not checked.
        val child = findChild(dir, name)
        if (child == null || child.kind == EntryKind.FOLDER) fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        return stampOf(dir, child)
    }

    private fun stampOf(dir: FsDir, entry: EntryInfo): NoteStamp = if (dir.reportsMissingStamps) {
        // A picked folder reports 0 for a size or time it does not know.
        NoteStamp(
            size = if (entry.size <= 0) NoteStamp.UNKNOWN else entry.size,
            modified = NoteStamp.UNKNOWN,
        )
    } else {
        NoteStamp(entry.size, entry.modified)
    }

    /**
     * Writes a note. The bytes go to a temporary file first and replace the note only when
     * complete. `replace` must be true to replace an existing note, and `expect`, when given,
     * refuses the write with [ErrorCode.MODIFIED] if the note's size or modified time changed since
     * it was read: someone else changed it.
     */
    fun writeNote(dir: FsDir, name: String, bytes: ByteArray, replace: Boolean, expect: NoteStamp?, verified: Boolean = false): EntryInfo {
        Names.checkName(name)
        val existing = findChild(dir, name)
        if (existing != null && existing.kind == EntryKind.FOLDER) {
            fail(ErrorCode.CONFLICT, "\"$name\" is a folder, so a note can not have that name.", name)
        }
        if (existing != null && !replace) fail(ErrorCode.NAME_TAKEN, "\"$name\" is already there.", name)
        if (existing != null && expect != null && !stampMatches(existing, expect)) {
            fail(ErrorCode.MODIFIED, "\"$name\" was changed by someone else since it was read.", name)
        }
        if (existing == null) {
            if (!verified) {
                dir.writeNew(name, bytes)
                return describe(dir, name, name)
            }
            // A picked folder: write under the real name, read back, and remove it again when the
            // read-back differs, so no half-written file stays under a real name.
            dir.writeNew(name, bytes)
            if (dir.matches(name, bytes)) return describe(dir, name, name)
            dir.removeQuietly(name)
            fail(ErrorCode.VERIFY_FAILED, "\"$name\" did not read back as it was written.", name)
        }
        if (!verified) {
            val temporary = Names.tempName()
            try {
                dir.writeNew(temporary, bytes)
                // The temporary is a new name: a crash up to here leaves the note as it was. The
                // replacement itself happens inside the folder, which keeps the old bytes until
                // the new ones are complete.
                dir.store(temporary, name, true)
            } finally {
                dir.removeQuietly(temporary)
            }
            return describe(dir, name, name)
        }
        // A picked folder can not rename: write in place, then read back. A difference fails with
        // VERIFY_FAILED so the caller keeps its recovery copy.
        dir.overwrite(name, bytes)
        if (!dir.matches(name, bytes)) {
            fail(ErrorCode.VERIFY_FAILED, "\"$name\" did not read back as it was written. Keep your recovery copy.", name)
        }
        return describe(dir, name, name)
    }

    /**
     * Whether a note is still the one a stamp was taken from. A stamp part the storage does not
     * report ([NoteStamp.UNKNOWN]) is not checked. A changed time alone is not a change, because
     * some providers keep stale times across writes; a changed size is.
     */
    fun stampMatches(entry: EntryInfo, expect: NoteStamp): Boolean {
        if (expect.size != NoteStamp.UNKNOWN && entry.size != expect.size) return false
        if (expect.modified != NoteStamp.UNKNOWN && expect.size == NoteStamp.UNKNOWN && entry.modified != expect.modified) return false
        return true
    }

    private fun describe(dir: FsDir, name: String, forError: String): EntryInfo {
        val entry = findChild(dir, name)
        if (entry == null || entry.kind == EntryKind.FOLDER) fail(ErrorCode.UNKNOWN, "Could not write \"$forError\".", forError)
        return entry
    }

    private fun FsDir.removeQuietly(name: String) {
        try {
            remove(name)
        } catch (_: Exception) {
            // already gone or a cleanup that failed; the error that brought us here matters more
        }
    }

    /** Creates a folder, refusing a name that is taken ignoring case. */
    fun makeFolder(dir: FsDir, name: String): EntryInfo {
        Names.checkName(name)
        if (findChildInsensitive(dir, name) != null) fail(ErrorCode.NAME_TAKEN, "\"$name\" is already there.", name)
        val created = dir.mkdir(name)
        return EntryInfo(EntryKind.FOLDER, created.name, 0, 0)
    }

    /** The name a copy or move into `dir` gets: its own when free, else a duplicate name. */
    fun freeNameFor(dir: FsDir, name: String): String {
        val taken = nameSet(dir)
        return Names.trashName(name) { taken.contains(it.lowercase()) }
    }

    /**
     * Renames a folder, note or other file in place. A name that is taken ignoring case is
     * refused. Changing only the case of a name is allowed.
     */
    fun renameEntry(dir: FsDir, name: String, to: String): EntryInfo {
        Names.checkName(to)
        val source = findChild(dir, name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        val clash = findChildInsensitive(dir, to)
        if (clash != null && !Names.sameName(clash.name, name)) fail(ErrorCode.NAME_TAKEN, "\"$to\" is already there.", to)
        if (clash != null && clash.name == name && name == to) return source
        dir.move(name, to, false)
        return findChild(dir, to) ?: fail(ErrorCode.UNKNOWN, "Could not rename \"$name\".", name)
    }

    /** Duplicates an entry in place under its duplicate name. */
    fun duplicateEntry(dir: FsDir, name: String): EntryInfo {
        val source = findChild(dir, name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        val taken = nameSet(dir)
        val target = Names.duplicateName(name) { taken.contains(it.lowercase()) }
        dir.store(name, target, false)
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
            // The same folder under the same name is nothing to do, not a folder put into itself.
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
        if (fromDir.sameAs(toDir) && existing != null && existing.name == name) return source
        if (replace) {
            if (existing != null && existing.kind == EntryKind.FOLDER && source.kind != EntryKind.FOLDER) {
                fail(ErrorCode.NAME_TAKEN, "\"$name\" is a folder.", name)
            }
            if (existing != null && existing.kind != EntryKind.FOLDER && source.kind == EntryKind.FOLDER) {
                fail(ErrorCode.NAME_TAKEN, "\"$name\" is a file.", name)
            }
            toDir.moveFrom(fromDir, name, name, existing != null && existing.kind != EntryKind.FOLDER)
            return findChild(toDir, name) ?: fail(ErrorCode.UNKNOWN, "Could not move \"$name\".", name)
        }
        val chosen = freeNameFor(toDir, name)
        toDir.moveFrom(fromDir, name, chosen, false)
        return findChild(toDir, chosen) ?: fail(ErrorCode.UNKNOWN, "Could not move \"$name\".", name)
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
        toDir.storeFrom(fromDir, name, chosen, false)
        return findChild(toDir, chosen) ?: fail(ErrorCode.UNKNOWN, "Could not copy \"$name\".", name)
    }

    /** Copies an entry onto a fixed name in another folder, replacing a file of that name when `replace`. */
    fun copyEntryAs(fromDir: FsDir, name: String, toDir: FsDir, to: String, replace: Boolean): EntryInfo {
        toDir.storeFrom(fromDir, name, to, replace)
        return findChild(toDir, to) ?: fail(ErrorCode.UNKNOWN, "Could not copy \"$name\".", name)
    }

    /** Puts an entry in the trash folder under a free name and remembers the folder it came from. */
    fun trashEntry(fromDir: FsDir, name: String, fromSegments: List<String>, trash: FsDir): TrashItem {
        val source = findChild(fromDir, name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        val taken = nameSet(trash)
        val target = Names.trashName(name) { taken.contains(it.lowercase()) }
        trash.moveFrom(fromDir, name, target, false)
        fromDir.removeQuietly(name)
        val removed = System.currentTimeMillis()
        val record = originRecord(fromSegments, removed)
        try {
            trash.writeNew(recordName(target), record)
        } catch (error: Exception) {
            // The original entry is already in the trash, so without a record it could only go back
            // to the root. Delete the copy and let the caller try again.
            trash.removeQuietly(target)
            throw error
        }
        val info = source.copy(name = target)
        return TrashItem(workspace = "", entry = info)
    }

    internal fun originRecord(segments: List<String>, removed: Long): ByteArray =
        ("{\"from\":[" + segments.joinToString(",") { quote(it) } + "],\"removed\":$removed}").toByteArray(Charsets.UTF_8)

    private fun quote(value: String): String {
        val out = StringBuilder("\"")
        for (ch in value) {
            when {
                ch == '"' -> out.append("\\\"")
                ch == '\\' -> out.append("\\\\")
                ch == '\n' -> out.append("\\n")
                ch == '\r' -> out.append("\\r")
                ch == '\t' -> out.append("\\t")
                ch.code < 0x20 -> out.append("\\u%04x".format(ch.code))
                else -> out.append(ch)
            }
        }
        return out.append('"').toString()
    }

    /** The name of the hidden file that records where a trashed entry came from. */
    internal fun recordName(entryName: String): String = "$entryName$ORIGIN_SUFFIX"

    private fun readOrigin(trash: FsDir, name: String): List<String> {
        val recordName = recordName(name)
        // The record is a hidden name, so it is looked up through the raw listing.
        if (!trash.rawNames().contains(recordName)) return emptyList()
        return try {
            parseOrigin(trash.read(recordName))
        } catch (_: Exception) {
            // A damaged record: the entry goes back to the workspace root.
            emptyList()
        }
    }

    /** Reads the `from` list of a trash record; empty for anything damaged. */
    internal fun parseOrigin(bytes: ByteArray): List<String> {
        val text = bytes.toString(Charsets.UTF_8)
        val key = "\"from\""
        val start = text.indexOf(key)
        if (start < 0) return emptyList()
        val open = text.indexOf('[', start)
        if (open < 0) return emptyList()
        val close = text.indexOf(']', open + 1)
        if (close < 0) return emptyList()
        val out = ArrayList<String>()
        var i = open + 1
        while (i < close) {
            if (text[i] != '"') {
                i++
                continue
            }
            val value = StringBuilder()
            i++
            while (i < close && text[i] != '"') {
                if (text[i] == '\\' && i + 1 < close) {
                    i++
                    when (text[i]) {
                        'n' -> value.append('\n')
                        'r' -> value.append('\r')
                        't' -> value.append('\t')
                        'u' -> {
                            val hex = text.substring(i + 1, minOf(i + 5, close))
                            value.append(hex.toInt(16).toChar())
                            i += 4
                        }
                        else -> value.append(text[i])
                    }
                } else {
                    value.append(text[i])
                }
                i++
            }
            out.add(value.toString())
            i++
        }
        return out
    }

    /**
     * Puts a trashed entry back where it came from. Missing folders are created. A name that is
     * taken gets a duplicate suffix. Returns where the entry ended up.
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
        // A move that can not cross between folders copies instead and removes the source; a
        // provider that can rename does it in place.
        destination.moveFrom(trash, entryName, target, false)
        trash.removeQuietly(entryName)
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
                current.mkdir(segment)
            }
        }
        return current
    }

    /** How many notes, folders and other entries a folder holds, recursively. Hidden entries left out. */
    fun countUnder(dir: FsDir): DeletionPreview {
        var notes = 0
        var folders = 0
        var others = 0
        for (child in dir.list()) {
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

    /** Removes everything in the trash, hidden records included. */
    fun emptyTrash(trash: FsDir) {
        for (name in trash.rawNames()) {
            try {
                trash.remove(name)
            } catch (_: Exception) {
                // already gone
            }
        }
    }
}
