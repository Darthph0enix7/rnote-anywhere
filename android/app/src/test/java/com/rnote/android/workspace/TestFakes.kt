package com.rnote.android.workspace

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/** The operations a fake picked folder can be made to fail at. */
internal enum class Op { LIST, CREATE_FILE, WRITE, READ, REMOVE, CREATE_DIR, RENAME, HASH, MOVE }

/**
 * A folder that behaves like a picked folder: writes go in place with mode "wt" (an existing file
 * is emptied before the new bytes are written, as a provider does), are compared by content hash,
 * renames are not done natively (a provider that refuses it) unless [moveNative] is set for moves,
 * and names may be listed with no time. It fails on demand, to test that a failure in the middle of
 * a copy, a move or a trash leaves the source or a complete copy behind.
 *
 * [clock] moves the modified time of every file the fake creates or writes, so a test can make a
 * change fall in the same second as the stamp it was taken from.
 */
internal class PickedLike(
    internal val base: FsDir,
    var reportTime: Boolean = true,
    var corruptWrite: Boolean = false,
    var fail: (Op, String) -> Boolean = { _, _ -> false },
    var clock: Long = 0,
    var moveNative: Boolean = false,
) : FsDir by base {
    override val writesInPlace: Boolean get() = true

    /** The private folder this fake wraps: its own folder, not the bottom one. */
    private fun dirFile(): File {
        var current: FsDir = base
        while (current is PickedLike) current = current.base
        return (current as PrivateDir).file
    }

    private fun fileOf(name: String): File = File(dirFile(), name)

    override fun list(): List<RawEntry> {
        if (fail(Op.LIST, "")) fail(ErrorCode.UNKNOWN, "injected list failure")
        return base.list().map { if (reportTime) it else it.copy(modified = 0) }
    }

    override fun rawNames(): List<String> {
        if (fail(Op.LIST, "")) fail(ErrorCode.UNKNOWN, "injected list failure")
        return base.rawNames()
    }

    override fun openRead(name: String): java.io.InputStream {
        if (fail(Op.READ, name)) fail(ErrorCode.UNKNOWN, "injected read failure: $name")
        return base.openRead(name)
    }

    override fun createFile(name: String, write: (OutputStream) -> Unit): String {
        if (fail(Op.CREATE_FILE, name)) fail(ErrorCode.UNKNOWN, "injected create failure: $name")
        val created = base.createFile(name) { out -> writeIfAllowed(out, name, write) }
        if (corruptWrite) corrupt(name)
        stamp(name)
        return created
    }

    override fun writeInPlace(name: String, write: (OutputStream) -> Unit) {
        if (fail(Op.WRITE, name)) fail(ErrorCode.UNKNOWN, "injected write failure: $name")
        val file = fileOf(name)
        if (!file.isFile) fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        // Mode "wt" of a provider: the document is emptied before the new bytes are written.
        FileOutputStream(file).use { out -> writeIfAllowed(out, name, write) }
        if (corruptWrite) corrupt(name)
        stamp(name)
    }

    private fun writeIfAllowed(out: OutputStream, name: String, write: (OutputStream) -> Unit) {
        if (fail(Op.WRITE, name)) fail(ErrorCode.UNKNOWN, "injected write failure: $name")
        write(out)
    }

    /** Moves the file's time to the fake clock, when one is set. */
    private fun stamp(name: String) {
        if (clock > 0) fileOf(name).setLastModified(clock)
    }

    override fun createDir(name: String): FsDir {
        if (fail(Op.CREATE_DIR, name)) fail(ErrorCode.UNKNOWN, "injected folder failure: $name")
        return PickedLike(base.createDir(name), reportTime, corruptWrite, fail, clock, moveNative)
    }

    override fun renameFrom(fromDir: FsDir, fromName: String, to: String): Boolean = false

    /**
     * A provider with FLAG_SUPPORTS_MOVE moves a document and its whole subtree, hidden children
     * included, with one call into any folder of the same tree, as DocumentsContract.moveDocument
     * does. It does not move onto a taken name.
     */
    override fun moveEntry(fromDir: FsDir, fromName: String, destination: FsDir, destinationName: String): Boolean {
        if (!moveNative || destination !is PickedLike) return false
        val source = (fromDir as? PickedLike)?.fileOf(fromName) ?: return false
        val target = destination.fileOf(destinationName)
        if (target.exists()) return false
        if (fail(Op.MOVE, fromName)) fail(ErrorCode.UNKNOWN, "injected move failure: $fromName")
        return source.renameTo(target)
    }

    override fun remove(name: String) {
        if (fail(Op.REMOVE, name)) fail(ErrorCode.UNKNOWN, "injected remove failure: $name")
        base.remove(name)
    }

    override fun subdir(name: String): FsDir = PickedLike(base.subdir(name), reportTime, corruptWrite, fail, clock, moveNative)

    override fun child(name: String): FsDir? = base.child(name)?.let { PickedLike(it, reportTime, corruptWrite, fail, clock, moveNative) }

    override fun contains(other: FsDir): Boolean = base.contains(unwrap(other))

    override fun sameAs(other: FsDir): Boolean = base.sameAs(unwrap(other))

    override fun contentHash(name: String): ByteArray? {
        if (fail(Op.HASH, name)) fail(ErrorCode.UNKNOWN, "injected hash failure: $name")
        return base.contentHash(name)
    }

    /** Changes a stored byte, as a provider that stored something else would. */
    private fun corrupt(name: String) {
        val file = fileOf(name)
        if (!file.isFile) return
        val bytes = file.readBytes()
        if (bytes.isNotEmpty()) {
            bytes[0] = (bytes[0].toInt() xor 0x55).toByte()
            file.writeBytes(bytes)
        }
    }
}

/** The private folder under a fake picked folder, when the container wraps one. */
internal fun unwrap(dir: FsDir): FsDir = if (dir is PickedLike) dir.unwrap() else dir

internal fun PickedLike.unwrap(): FsDir = this.base

/**
 * A private folder that fails on chosen operations and counts what goes through it. A picked
 * folder never does its own replacing or moving: [Tree.replaceFile] and [Tree.moveTo] run those
 * through the small operations of the folder (create, rename, streams, remove), so the tests that
 * count what a move or a replace does count the very operations [SafDir] performs.
 */
internal class OpFake(
    private val base: PrivateDir,
    val fail: (Op, String) -> Boolean = { _, _ -> false },
    val renames: Boolean = true,
) : FsDir by base {
    var removes = 0
    var renameCalls = 0
    var writes = 0

    override fun createFile(name: String, write: (OutputStream) -> Unit): String {
        if (fail(Op.CREATE_FILE, name)) fail(ErrorCode.UNKNOWN, "injected create failure: $name")
        return base.createFile(name, write)
    }

    override fun writeInPlace(name: String, write: (OutputStream) -> Unit) {
        writes++
        if (fail(Op.WRITE, name)) {
            // Mode "wt" of a provider empties the file before its bytes are written: a write that
            // fails in the middle leaves the file empty or part written, never the old bytes.
            File(base.file, name).writeBytes(ByteArray(0))
            fail(ErrorCode.UNKNOWN, "injected write failure: $name")
        }
        base.writeInPlace(name, write)
    }

    override fun openRead(name: String): java.io.InputStream {
        if (fail(Op.READ, name)) fail(ErrorCode.UNKNOWN, "injected read failure: $name")
        return base.openRead(name)
    }

    override fun createDir(name: String): FsDir {
        if (fail(Op.CREATE_DIR, name)) fail(ErrorCode.UNKNOWN, "injected folder failure: $name")
        return OpFake(base.createDir(name) as PrivateDir, fail, renames)
    }

    override fun renameFrom(fromDir: FsDir, fromName: String, to: String): Boolean {
        renameCalls++
        if (!renames) return false
        // Like [SafDir], a rename the provider refuses is answered with false, not an error.
        if (fail(Op.RENAME, to)) return false
        val target = unwrapFake(fromDir) ?: return false
        return base.renameFrom(target, fromName, to)
    }

    override fun remove(name: String) {
        removes++
        if (fail(Op.REMOVE, name)) fail(ErrorCode.UNKNOWN, "injected remove failure: $name")
        base.remove(name)
    }

    override fun subdir(name: String): FsDir = OpFake(base.subdir(name) as PrivateDir, fail, renames)

    override fun child(name: String): FsDir? = base.child(name)?.let { OpFake(it as PrivateDir, fail, renames) }

    override fun sameAs(other: FsDir): Boolean = other is OpFake && base.sameAs(other.base)

    override fun contains(other: FsDir): Boolean = other is OpFake && base.contains(other.base)

    private fun unwrapFake(dir: FsDir): PrivateDir? = (dir as? OpFake)?.base

    internal val dirFile: File get() = base.file
}

/** A folder that reports one file with a chosen size. */
internal class ReportingDir(private val base: FsDir, private val fileName: String, private val size: Long) : FsDir by base {
    override fun list(): List<RawEntry> = base.list().map { if (it.name == fileName) it.copy(size = size) else it }
}
