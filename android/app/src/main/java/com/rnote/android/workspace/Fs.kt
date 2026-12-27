package com.rnote.android.workspace

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

/** One entry a storage lists. */
data class RawEntry(val kind: EntryKind, val name: String, val modified: Long, val size: Long)

/**
 * A folder, seen through the few operations the workspace storage needs. One implementation wraps
 * a directory in the app's private storage, another a tree picked through the Storage Access
 * Framework. Everything above (rename, duplicate, move, trash) is written once against this
 * interface, so both kinds of workspace behave the same and fail the same way.
 *
 * The implementation keeps the rules the interfaces rely on:
 *
 *  - A write never leaves a half-written file under a real name. New bytes go to a temporary file
 *    whose name starts with `.rnote-tmp-`; a target file's bytes are overwritten only when the new
 *    bytes are complete and readable.
 *  - [store] and [storeFrom] make `to` hold the content of an existing entry. With `replace`, the
 *    earlier bytes at `to` stay readable until the new content is complete. A name that is taken
 *    fails with [ErrorCode.NAME_TAKEN] unless `replace` is set.
 *  - [move] moves or renames where the storage can do it natively, and is otherwise a copy
 *    followed by a removal of the source. It never loses the entry.
 *  - Folders are real directories; a copy of a folder is recursive.
 *
 * Every operation runs on the storage thread. Errors are [Fail]s with a code.
 */
internal interface FsDir {
    /** The folder's own name, for messages. */
    val name: String

    /** The visible entries, hidden bookkeeping left out, unsorted. */
    fun list(): List<RawEntry>

    /** Every name in the folder, hidden entries included. */
    fun rawNames(): List<String>

    /** Makes `to` hold the content of this folder's entry `fromName`: a copy, recursive for a folder. */
    fun store(fromName: String, to: String, replace: Boolean)

    /** Makes `to` hold the content of `fromDir/fromName`, possibly in another folder or workspace. */
    fun storeFrom(fromDir: FsDir, fromName: String, to: String, replace: Boolean)

    /** Moves or renames this folder's entry `fromName` into this folder as `to`. */
    fun move(fromName: String, to: String, replace: Boolean)

    /**
     * Moves or renames `fromDir/fromName` into this folder as `to`, possibly across folders. The
     * entry is gone from its old place afterwards, also when the source and the folder are in
     * different storages (then it is a complete copy followed by a removal), except for a picked
     * folder, whose provider removes the source only when it copied it itself.
     */
    fun moveFrom(fromDir: FsDir, fromName: String, to: String, replace: Boolean)

    /** Reads a file in full; fails with [ErrorCode.TOO_BIG] for a file over the limit. */
    fun read(name: String): ByteArray

    /** Removes an entry; a folder goes recursively. */
    fun remove(name: String)

    /** Makes a new directory; an existing one fails with [ErrorCode.NAME_TAKEN]. */
    fun mkdir(name: String): FsDir

    /** The folder `name`; fails with [ErrorCode.FOLDER_NOT_FOUND] when it is not there. */
    fun subdir(name: String): FsDir

    /** The entry `name` as a folder, or null when it does not exist. */
    fun child(name: String): FsDir?

    /** True when [other] is this folder or lies inside it. */
    fun contains(other: FsDir): Boolean

    /** True when the two are the same folder. */
    fun sameAs(other: FsDir): Boolean

    /** True when the entry `name` holds the bytes [bytes]; false when it differs or can not be read. */
    fun matches(name: String, bytes: ByteArray): Boolean

    /** Writes bytes under a name that does not exist yet. Fails with [ErrorCode.NAME_TAKEN] if it does. */
    fun writeNew(name: String, bytes: ByteArray)

    /**
     * Writes bytes into an existing file in place, for a storage that can not rename. For a picked
     * folder this is mode "wt" and the caller reads back; a private folder writes atomically.
     */
    fun overwrite(name: String, bytes: ByteArray)

    /**
     * Whether a stamp part the storage does not report is left [NoteStamp.UNKNOWN]. True for a
     * picked folder, where a provider can omit sizes and times.
     */
    val reportsMissingStamps: Boolean get() = false
}

/** A directory in the app's private storage: plain files and directories, renamed atomically. */
internal class PrivateDir(val file: File) : FsDir {
    override val name: String get() = file.name

    override fun list(): List<RawEntry> {
        val children = file.listFiles() ?: return emptyList()
        val out = ArrayList<RawEntry>()
        for (child in children) {
            if (Names.isInternal(child.name)) continue
            if (child.isDirectory) {
                out.add(RawEntry(EntryKind.FOLDER, child.name, 0, 0))
            } else if (child.exists()) {
                out.add(RawEntry(Names.noteKind(child.name), child.name, child.lastModified(), child.length()))
            }
        }
        return out
    }

    override fun rawNames(): List<String> = (file.list() ?: emptyArray()).toList()

    override fun store(fromName: String, to: String, replace: Boolean) = storeFrom(this, fromName, to, replace)

    override fun storeFrom(fromDir: FsDir, fromName: String, to: String, replace: Boolean) {
        val source = sourceOf(fromDir, fromName)
        val target = File(file, to)
        if (source.isDirectory) {
            if (target.exists() && !target.isDirectory) fail(ErrorCode.CONFLICT, "\"$to\" is a file, so a folder can not have that name.", to)
            copyDir(source, target)
            return
        }
        if (target.isDirectory) fail(ErrorCode.CONFLICT, "\"$to\" is a folder, so a file can not have that name.", to)
        if (target.exists() && !replace) fail(ErrorCode.NAME_TAKEN, "\"$to\" is already there.", to)
        writeFileAtomically(target, source.readBytes())
    }

    override fun move(fromName: String, to: String, replace: Boolean) = moveFrom(this, fromName, to, replace)

    override fun moveFrom(fromDir: FsDir, fromName: String, to: String, replace: Boolean) {
        val source = sourceOf(fromDir, fromName)
        val target = File(file, to)
        if (target.exists()) {
            if (!replace) fail(ErrorCode.NAME_TAKEN, "\"$to\" is already there.", to)
            if (source.isDirectory || target.isDirectory) {
                fail(ErrorCode.NAME_TAKEN, if (target.isDirectory) "\"$to\" is already a folder." else "\"$to\" is already a file.", to)
            }
            writeFileAtomically(target, source.readBytes())
            if (!source.deleteRecursively()) fail(ErrorCode.UNKNOWN, "Could not remove \"$fromName\".", fromName)
            return
        }
        if (source.renameTo(target)) return
        if (fromDir.sameAs(this)) {
            // A rename can fail on a case-insensitive file system when only the case changes.
            val temporary = File(file, Names.tempName())
            if (source.renameTo(temporary) && temporary.renameTo(target)) return
            temporary.renameTo(source)
            fail(ErrorCode.UNKNOWN, "Could not rename \"$fromName\".", fromName)
        }
        // Copy the whole entry, then remove the source.
        storeFrom(fromDir, fromName, to, false)
        try {
            fromDir.remove(fromName)
        } catch (_: Exception) {
        }
    }

    private fun sourceOf(fromDir: FsDir, fromName: String): File {
        val sourceDir = fromDir as? PrivateDir ?: fail(ErrorCode.UNKNOWN, "Could not reach \"$fromName\".", fromName)
        val source = File(sourceDir.file, fromName)
        if (!source.exists()) fail(ErrorCode.FILE_NOT_FOUND, "\"$fromName\" no longer exists.", fromName)
        return source
    }

    override fun read(name: String): ByteArray {
        val target = File(file, name)
        if (!target.exists()) fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        if (target.length() > WorkspaceDefaults.MAX_FILE_BYTES) {
            fail(ErrorCode.TOO_BIG, "The file is too large to open here (${Math.round(target.length() / 1024.0 / 1024.0)} MB).", name)
        }
        return target.readBytes()
    }

    override fun remove(name: String) {
        val target = File(file, name)
        if (!target.exists()) fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        if (!target.deleteRecursively()) fail(ErrorCode.UNKNOWN, "Could not delete \"$name\".", name)
    }

    override fun mkdir(name: String): FsDir {
        val target = File(file, name)
        if (target.exists()) fail(ErrorCode.NAME_TAKEN, "\"$name\" is already there.", name)
        if (!target.mkdirs()) fail(ErrorCode.UNKNOWN, "Could not create the folder \"$name\".", name)
        return PrivateDir(target)
    }

    override fun subdir(name: String): FsDir {
        val target = File(file, name)
        if (!target.isDirectory) fail(ErrorCode.FOLDER_NOT_FOUND, "The folder \"$name\" is no longer there.", name)
        return PrivateDir(target)
    }

    override fun child(name: String): FsDir? {
        val target = File(file, name)
        return if (target.exists()) PrivateDir(target) else null
    }

    override fun contains(other: FsDir): Boolean {
        if (other !is PrivateDir) return false
        return try {
            val base = file.canonicalFile
            val target = other.file.canonicalFile
            target == base || target.path.startsWith(base.path + File.separator)
        } catch (_: IOException) {
            false
        }
    }

    override fun sameAs(other: FsDir): Boolean {
        if (other !is PrivateDir) return false
        return try {
            other.file.canonicalFile == file.canonicalFile
        } catch (_: IOException) {
            other.file.absoluteFile == file.absoluteFile
        }
    }

    override fun matches(name: String, bytes: ByteArray): Boolean {
        val target = File(file, name)
        if (!target.isFile || target.length() != bytes.size.toLong()) return false
        return try {
            target.readBytes().contentEquals(bytes)
        } catch (_: IOException) {
            false
        }
    }

    override fun writeNew(name: String, bytes: ByteArray) {
        val target = File(file, name)
        if (target.exists()) fail(ErrorCode.NAME_TAKEN, "\"$name\" is already there.", name)
        writeFileAtomically(target, bytes)
    }

    override fun overwrite(name: String, bytes: ByteArray) {
        val target = File(file, name)
        if (!target.exists()) fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        writeFileAtomically(target, bytes)
    }

    private fun copyDir(source: File, destination: File) {
        if (!destination.exists() && !destination.mkdirs()) {
            fail(ErrorCode.UNKNOWN, "Could not create the folder \"${destination.name}\".", destination.name)
        }
        for (child in source.listFiles() ?: emptyArray()) {
            // Only unfinished writes are left out. Anything else would be lost when a folder is copied.
            if (child.name.startsWith(TEMP_PREFIX)) continue
            if (child.isDirectory) {
                copyDir(child, File(destination, child.name))
            } else {
                writeFileAtomically(File(destination, child.name), child.readBytes())
            }
        }
    }

    /**
     * Writes the bytes to a temporary file in the same folder, syncs it, then renames it over the
     * target. A crash at any point leaves the target as it was; a failed temporary is removed. The
     * target is deleted only after the new file is complete, for the case where a rename over an
     * existing name is refused.
     */
    private fun writeFileAtomically(target: File, bytes: ByteArray) {
        val temp = File(file, Names.tempName())
        try {
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (temp.renameTo(target)) return
            if (target.exists()) target.delete()
            if (temp.renameTo(target)) return
            fail(ErrorCode.UNKNOWN, "Could not write \"${target.name}\".", target.name)
        } catch (error: Exception) {
            temp.delete()
            throw error
        }
    }
}

private const val TEMP_PREFIX = ".rnote-tmp-"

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
