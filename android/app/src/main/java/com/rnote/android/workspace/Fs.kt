package com.rnote.android.workspace

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** One entry a storage lists. */
data class RawEntry(val kind: EntryKind, val name: String, val modified: Long, val size: Long)

/**
 * A folder, seen through the few small operations the workspace storage needs: listing, streams,
 * create, rename where the storage can, remove. One implementation wraps a directory in the app's
 * private storage, another a tree picked through the Storage Access Framework.
 *
 * The rules that are shared (a copy checked against a checksum before the source is removed, the
 * temporary file of an atomic write, moving across storages) live once in [Tree], on top of these
 * operations. So a private folder and a picked folder behave the same and fail the same way.
 *
 * Errors are [Fail]s with a code. Every operation runs on the storage thread.
 */
internal interface FsDir {
    /** The folder's own name, for messages. */
    val name: String

    /** True when the folder writes in place and needs the read-back check (a picked folder). */
    val writesInPlace: Boolean

    /**
     * The visible entries, hidden bookkeeping left out, unsorted. Fails when the folder could not
     * be listed in full: a listing that may be missing entries is never given as the whole folder.
     */
    fun list(): List<RawEntry>

    /** Every name in the folder, hidden entries included. Fails when the folder could not be listed in full. */
    fun rawNames(): List<String>

    /**
     * Every entry of the folder, hidden entries included (the trash, origin records, other apps'
     * hidden files), unsorted. Fails when the folder could not be listed in full. Used by moves,
     * trash and copies so that nothing of the user is left behind.
     */
    fun allEntries(): List<RawEntry>

    /**
     * Opens a file for reading, whatever its size. The caller stops at its own limit; the size
     * limit of reading a note into memory belongs to [Tree.readNote], not here, so that a large
     * file can still be moved, copied or trashed.
     */
    fun openRead(name: String): InputStream

    /**
     * Creates a new file named `name` and lets `write` fill it. Fails with [ErrorCode.NAME_TAKEN]
     * when the name is taken. Returns the name the storage gave the file; a provider that gives
     * it another name makes the folder remove what it created and fail.
     */
    fun createFile(name: String, write: (OutputStream) -> Unit): String

    /**
     * Writes into an existing file in place: atomically in a private folder (a temporary file,
     * synced, renamed over the target), with mode "wt" in a picked folder (the caller reads back).
     */
    fun writeInPlace(name: String, write: (OutputStream) -> Unit)

    /** Creates a directory named `name` and returns it, as the storage named it. */
    fun createDir(name: String): FsDir

    /**
     * Renames `fromDir/fromName` into this folder as `to`, where the storage can do it natively
     * (same folder and storage). Returns false when it can not: another folder, another storage,
     * an existing name, or a provider that does not rename. Throws on a real failure.
     */
    fun renameFrom(fromDir: FsDir, fromName: String, to: String): Boolean

    /**
     * Moves `fromDir/fromName` into this folder as `destinationName` with the storage's own move
     * (DocumentsContract.moveDocument for a provider that supports it, a rename for a private
     * folder). A folder takes its whole subtree along, hidden files included. Returns false when
     * the storage can not cross folders itself. Throws on a real failure.
     */
    fun moveEntry(fromDir: FsDir, fromName: String, destination: FsDir, destinationName: String): Boolean =
        destination === this && destinationName != fromName && renameFrom(fromDir, fromName, destinationName)

    /**
     * Lets the verified new file `staged` in this folder take the place of the existing file `name`,
     * the old file staying whole until then. A private folder renames (atomic); a picked folder uses
     * the provider's rename when it can, otherwise writes the new bytes in place (mode "wt") and
     * reads them back, and a read-back that differs fails with [ErrorCode.VERIFY_FAILED]. The staged
     * file is gone either way: it was moved, or removed after its bytes were written or when it
     * could not be put in place.
     */
    fun replaceFile(name: String, staged: String)

    /** Removes an entry; a folder goes recursively. */
    fun remove(name: String)

    /** The folder `name`; fails with [ErrorCode.FOLDER_NOT_FOUND] when it is not there. */
    fun subdir(name: String): FsDir

    /** The entry `name` as a folder, or null when it does not exist. */
    fun child(name: String): FsDir?

    /** True when [other] is this folder or lies inside it. */
    fun contains(other: FsDir): Boolean

    /** True when the two are the same folder. */
    fun sameAs(other: FsDir): Boolean

    /** SHA-256 of the file `name`, or null when it can not be read. */
    fun contentHash(name: String): ByteArray?
}

/** A directory in the app's private storage: plain files and directories, renamed atomically. */
internal class PrivateDir(val file: File) : FsDir {
    override val name: String get() = file.name

    override val writesInPlace: Boolean get() = false

    override fun list(): List<RawEntry> {
        val children = listing()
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

    override fun rawNames(): List<String> = listing().map { it.name }

    override fun allEntries(): List<RawEntry> {
        val out = ArrayList<RawEntry>()
        for (child in listing()) {
            if (child.isDirectory) {
                out.add(RawEntry(EntryKind.FOLDER, child.name, 0, 0))
            } else if (child.exists()) {
                out.add(RawEntry(Names.noteKind(child.name), child.name, child.lastModified(), child.length()))
            }
        }
        return out
    }

    /**
     * The folder's children as the file system reports them. A directory that can not be read
     * (`listFiles()` gives null: it is gone, is a file, or the app may not read it) is an error,
     * never an empty folder: a move would copy a part and remove the whole, and a workspace would
     * count as empty.
     */
    private fun listing(): Array<File> =
        file.listFiles() ?: fail(
            if (!file.exists()) ErrorCode.FOLDER_NOT_FOUND else ErrorCode.PERMISSION_DENIED,
            if (!file.exists()) "The folder \"${file.name}\" is no longer there." else "The folder \"${file.name}\" can not be read.",
            file.name,
        )

    override fun openRead(name: String): InputStream {
        val target = File(file, name)
        if (!target.isFile) fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        return try {
            target.inputStream()
        } catch (error: IOException) {
            fail(codeOf(error), "Could not read \"$name\".", name)
        }
    }

    override fun createFile(name: String, write: (OutputStream) -> Unit): String {
        val target = File(file, name)
        if (target.exists()) fail(ErrorCode.NAME_TAKEN, "\"$name\" is already there.", name)
        writeAtomically(target, write)
        return name
    }

    override fun writeInPlace(name: String, write: (OutputStream) -> Unit) {
        val target = File(file, name)
        if (!target.exists()) fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        writeAtomically(target, write)
    }

    override fun createDir(name: String): FsDir {
        val target = File(file, name)
        if (target.exists()) fail(ErrorCode.NAME_TAKEN, "\"$name\" is already there.", name)
        if (!target.mkdirs()) fail(ErrorCode.UNKNOWN, "Could not create the folder \"$name\".", name)
        return PrivateDir(target)
    }

    override fun renameFrom(fromDir: FsDir, fromName: String, to: String): Boolean {
        if (fromDir !is PrivateDir || !fromDir.sameAs(this)) return false
        val source = File(file, fromName)
        if (!source.exists()) fail(ErrorCode.FILE_NOT_FOUND, "\"$fromName\" no longer exists.", fromName)
        val target = File(file, to)
        if (target.exists() && target.name != source.name) return false
        if (source.renameTo(target)) return true
        if (!target.exists()) return false
        // A rename that only changes upper and lower case fails on a case-insensitive file system.
        // Go through a temporary name the file system tells apart, and put the name back if the
        // second step fails.
        if (Names.sameName(fromName, to) && fromName != to) {
            val temporary = File(file, Names.caseTempName(fromName))
            if (source.renameTo(temporary)) {
                if (temporary.renameTo(target)) return true
                if (!temporary.renameTo(source) && !temporary.renameTo(target)) {
                    fail(ErrorCode.UNKNOWN, "Could not rename \"$fromName\": it is now called \"${temporary.name}\".", fromName)
                }
            }
        }
        return false
    }

    override fun moveEntry(fromDir: FsDir, fromName: String, destination: FsDir, destinationName: String): Boolean {
        if (fromDir !is PrivateDir || destination !is PrivateDir) return false
        val source = File(fromDir.file, fromName)
        if (!source.exists()) fail(ErrorCode.FILE_NOT_FOUND, "\"$fromName\" no longer exists.", fromName)
        val target = File(destination.file, destinationName)
        // Never over an existing entry: the caller replaces through a verified copy.
        if (target.exists() && target.name != source.name) return false
        // Same file system, so a plain rename is atomic and does not need more disk space.
        return source.renameTo(target)
    }

    /**
     * Lets the verified new file `staged` take the place of `name`, atomically: a rename in the
     * same folder replaces the old file in one step, so a crash leaves the old file whole or the
     * new one, never a part of either.
     */
    override fun replaceFile(name: String, staged: String) {
        val source = File(file, staged)
        if (!source.exists()) fail(ErrorCode.FILE_NOT_FOUND, "\"$staged\" is no longer there.", staged)
        val target = File(file, name)
        if (!source.renameTo(target)) {
            fail(ErrorCode.UNKNOWN, "Could not replace \"$name\".", name)
        }
    }

    override fun remove(name: String) {
        val target = File(file, name)
        if (!target.exists()) fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        if (!target.deleteRecursively()) fail(ErrorCode.UNKNOWN, "Could not delete \"$name\".", name)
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

    override fun contentHash(name: String): ByteArray? {
        val target = File(file, name)
        if (!target.isFile) return null
        return try {
            target.inputStream().use { sha256Of(it) }
        } catch (_: IOException) {
            null
        }
    }

    /**
     * Writes to a temporary file in the same folder, syncs it, then renames it over the target.
     * A crash at any point leaves the target as it was; a failed temporary is removed. A rename
     * that fails never deletes the target: the error is reported and the old file stays.
     */
    private fun writeAtomically(target: File, write: (OutputStream) -> Unit) {
        val temp = File(file, Names.tempName())
        try {
            FileOutputStream(temp).use { out ->
                write(out)
                out.flush()
                out.fd.sync()
            }
            if (!temp.renameTo(target)) fail(ErrorCode.UNKNOWN, "Could not write \"${target.name}\".", target.name)
        } catch (error: Exception) {
            temp.delete()
            throw error
        }
    }
}

internal const val TEMP_PREFIX = ".rnote-tmp-"

/** SHA-256 of all bytes of a stream, read in blocks. */
internal fun sha256Of(stream: InputStream): ByteArray {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val read = stream.read(buffer)
        if (read < 0) break
        digest.update(buffer, 0, read)
    }
    return digest.digest()
}

/** SHA-256 of some bytes. */
internal fun sha256Of(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

/** True when two checksums are the same. */
internal fun sameHash(a: ByteArray?, b: ByteArray?): Boolean = a != null && b != null && a.contentEquals(b)
