package com.rnote.android.workspace

import java.io.File
import java.io.OutputStream

/** The operations a fake picked folder can be made to fail at. */
internal enum class Op { LIST, CREATE_FILE, WRITE, READ, REMOVE, CREATE_DIR, RENAME, HASH }

/**
 * A folder that behaves like a picked folder: writes go in place and are compared by content
 * hash, a rename is not done natively (a provider that refuses it), and names may be listed with
 * no time. It fails on demand, to test that a failure in the middle of a copy, a move or a trash
 * leaves the source or a complete copy behind.
 */
internal class PickedLike(
    internal val base: FsDir,
    var reportTime: Boolean = true,
    var corruptWrite: Boolean = false,
    var fail: (Op, String) -> Boolean = { _, _ -> false },
) : FsDir by base {
    override val writesInPlace: Boolean get() = true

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
        return created
    }

    override fun writeInPlace(name: String, write: (OutputStream) -> Unit) {
        if (fail(Op.WRITE, name)) fail(ErrorCode.UNKNOWN, "injected write failure: $name")
        base.writeInPlace(name) { out -> writeIfAllowed(out, name, write) }
        if (corruptWrite) corrupt(name)
    }

    private fun writeIfAllowed(out: OutputStream, name: String, write: (OutputStream) -> Unit) {
        if (fail(Op.WRITE, name)) fail(ErrorCode.UNKNOWN, "injected write failure: $name")
        write(out)
    }

    override fun createDir(name: String): FsDir {
        if (fail(Op.CREATE_DIR, name)) fail(ErrorCode.UNKNOWN, "injected folder failure: $name")
        return PickedLike(base.createDir(name), reportTime, corruptWrite, fail)
    }

    override fun renameFrom(fromDir: FsDir, fromName: String, to: String): Boolean = false

    override fun remove(name: String) {
        if (fail(Op.REMOVE, name)) fail(ErrorCode.UNKNOWN, "injected remove failure: $name")
        base.remove(name)
    }

    override fun subdir(name: String): FsDir = PickedLike(base.subdir(name), reportTime, corruptWrite, fail)

    override fun child(name: String): FsDir? = base.child(name)?.let { PickedLike(it, reportTime, corruptWrite, fail) }

    override fun contains(other: FsDir): Boolean = base.contains(unwrap(other))

    override fun sameAs(other: FsDir): Boolean = base.sameAs(unwrap(other))

    override fun contentHash(name: String): ByteArray? {
        if (fail(Op.HASH, name)) fail(ErrorCode.UNKNOWN, "injected hash failure: $name")
        return base.contentHash(name)
    }

    /** Changes a stored byte, as a provider that stored something else would. */
    private fun corrupt(name: String) {
        val file = File((base as? PrivateDir)?.file ?: return, name)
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

/** A folder that reports one file with a chosen size. */
internal class ReportingDir(private val base: FsDir, private val fileName: String, private val size: Long) : FsDir by base {
    override fun list(): List<RawEntry> = base.list().map { if (it.name == fileName) it.copy(size = size) else it }
}
