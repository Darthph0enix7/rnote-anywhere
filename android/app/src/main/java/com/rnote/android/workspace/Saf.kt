package com.rnote.android.workspace

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.os.StatFs
import android.os.storage.StorageManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.io.FileOutputStream

/**
 * A folder the user picked with the Storage Access Framework, seen through [FsDir].
 *
 * A folder is listed with one children query, never a query per entry: that is what DocumentFile
 * does and it is very slow. A picked folder can not rename atomically, so a new file is created
 * empty and its bytes are written with mode "wt" in one go; an existing file is written in place
 * with mode "wt". Both are read back and compared, and a difference fails with
 * [ErrorCode.VERIFY_FAILED] so the caller keeps its recovery copy.
 *
 * Providers differ. Some report no size, no modified time, or a size or time that does not follow
 * a write. What the storage does not report stays 0 and is not checked: the store takes a stamp
 * with [NoteStamp.UNKNOWN] there.
 */
internal class SafDir(
    private val resolver: ContentResolver,
    val documentId: String,
    override val name: String,
    val treeUri: Uri,
) : FsDir {
    override val reportsMissingStamps: Boolean get() = true

    private fun docUri(id: String = documentId): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)

    private fun childrenUri(id: String = documentId): Uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, id)

    private class Row(val id: String, val name: String, val isFolder: Boolean, val modified: Long, val size: Long)

    private fun rows(): List<Row> {
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_SIZE,
        )
        val cursor = resolver.query(childrenUri(), columns, null, null, null)
            ?: fail(ErrorCode.PERMISSION_DENIED, "The app can not read the folder of the workspace.")
        val out = ArrayList<Row>()
        cursor.use {
            while (it.moveToNext()) {
                val id = it.getString(0) ?: continue
                val display = it.getString(1) ?: continue
                out.add(
                    Row(
                        id = id,
                        name = display,
                        isFolder = it.getString(2) == Document.MIME_TYPE_DIR,
                        modified = if (it.isNull(3)) 0L else it.getLong(3),
                        size = if (it.isNull(4)) 0L else it.getLong(4),
                    ),
                )
            }
        }
        return out
    }

    override fun list(): List<RawEntry> = rows()
        .filter { !Names.isInternal(it.name) }
        .map {
            if (it.isFolder) RawEntry(EntryKind.FOLDER, it.name, 0, 0)
            else RawEntry(Names.noteKind(it.name), it.name, it.modified, it.size)
        }

    override fun rawNames(): List<String> = rows().map { it.name }

    private fun row(name: String): Row? = rows().firstOrNull { it.name == name }

    private fun dir(row: Row): SafDir = SafDir(resolver, row.id, row.name, treeUri)

    override fun child(name: String): FsDir? = row(name)?.let { dir(it) }

    override fun subdir(name: String): FsDir {
        val found = row(name) ?: fail(ErrorCode.FOLDER_NOT_FOUND, "The folder \"$name\" is no longer there.", name)
        return dir(found)
    }

    override fun mkdir(name: String): FsDir {
        val created = DocumentsContract.createDocument(resolver, docUri(), Document.MIME_TYPE_DIR, name)
            ?: fail(ErrorCode.UNKNOWN, "Could not create the folder \"$name\".", name)
        return SafDir(resolver, DocumentsContract.getDocumentId(created), name, treeUri)
    }

    override fun remove(name: String) {
        val found = row(name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        if (!DocumentsContract.deleteDocument(resolver, docUri(found.id))) {
            fail(ErrorCode.UNKNOWN, "Could not delete \"$name\".", name)
        }
    }

    private fun tooBig(bytes: Long): String =
        "The file is too large to open here (${Math.round(bytes / 1024.0 / 1024.0)} MB)."

    override fun read(name: String): ByteArray {
        val found = row(name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        if (found.size > WorkspaceDefaults.MAX_FILE_BYTES) fail(ErrorCode.TOO_BIG, tooBig(found.size), name)
        val bytes = resolver.openInputStream(docUri(found.id))?.use { readUpTo(it, WorkspaceDefaults.MAX_FILE_BYTES + 1) }
            ?: fail(ErrorCode.UNKNOWN, "Could not read \"$name\".", name)
        if (bytes.size > WorkspaceDefaults.MAX_FILE_BYTES) fail(ErrorCode.TOO_BIG, tooBig(bytes.size.toLong()), name)
        return bytes
    }

    private fun createFile(name: String): Uri =
        DocumentsContract.createDocument(resolver, docUri(), "application/octet-stream", name)
            ?: fail(ErrorCode.UNKNOWN, "Could not create \"$name\".", name)

    private fun writeAt(uri: Uri, bytes: ByteArray, name: String) {
        val out = resolver.openOutputStream(uri, "wt") ?: fail(ErrorCode.UNKNOWN, "Could not write \"$name\".", name)
        out.use { stream ->
            stream.write(bytes)
            (stream as? FileOutputStream)?.fd?.sync()
        }
    }

    /** Makes a new file and writes the bytes with mode "wt". Removes it again when the write fails. */
    private fun writeNewFile(name: String, bytes: ByteArray) {
        val created = createFile(name)
        try {
            writeAt(created, bytes, name)
        } catch (error: Exception) {
            try {
                DocumentsContract.deleteDocument(resolver, created)
            } catch (_: Exception) {
            }
            throw error
        }
    }

    override fun writeNew(name: String, bytes: ByteArray) {
        writeNewFile(name, bytes)
    }

    override fun overwrite(name: String, bytes: ByteArray) {
        val found = row(name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        writeAt(docUri(found.id), bytes, name)
    }

    override fun store(fromName: String, to: String, replace: Boolean) = storeFrom(this, fromName, to, replace)

    override fun storeFrom(fromDir: FsDir, fromName: String, to: String, replace: Boolean) {
        val source = fromDir as? SafDir ?: fail(ErrorCode.UNKNOWN, "Could not reach \"$fromName\".", fromName)
        val from = source.row(fromName) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$fromName\" no longer exists.", fromName)
        val toRow = row(to)
        if (from.isFolder) {
            if (toRow != null && !toRow.isFolder) {
                fail(ErrorCode.CONFLICT, "\"$to\" is a file, so a folder can not have that name.", to)
            }
            copyTree(source.dir(from), this, toRow, to)
            return
        }
        if (toRow != null && toRow.isFolder) {
            fail(ErrorCode.CONFLICT, "\"$to\" is a folder, so a file can not have that name.", to)
        }
        if (toRow != null && !replace) fail(ErrorCode.NAME_TAKEN, "\"$to\" is already there.", to)
        copyFile(from, source, this, toRow, to)
    }

    /** Copies a file row of [source] into [into] under `to`, replacing [existing] when given. */
    private fun copyFile(from: Row, source: SafDir, into: SafDir, existing: Row?, to: String) {
        val bytes = source.openChild(from)
        if (existing == null) {
            into.writeNewFile(to, bytes)
            return
        }
        into.writeAt(into.docUri(existing.id), bytes, to)
        if (!into.matches(to, bytes)) {
            fail(ErrorCode.VERIFY_FAILED, "Could not write \"$to\": it did not read back as it was written.", to)
        }
    }

    private fun openChild(from: Row): ByteArray =
        resolver.openInputStream(docUri(from.id))?.use { readUpTo(it, WorkspaceDefaults.MAX_FILE_BYTES + 1) }
            ?: fail(ErrorCode.UNKNOWN, "Could not read \"${from.name}\".", from.name)

    /** Copies the folder [from] into [into] under [to], into [existing] when given. */
    private fun copyTree(from: SafDir, into: SafDir, existing: Row?, to: String = from.name) {
        val destination = when {
            existing == null -> into.mkdir(to) as SafDir
            existing.isFolder -> dir(existing)
            else -> fail(ErrorCode.CONFLICT, "\"$to\" is a file, so a folder can not have that name.", to)
        }
        for (child in from.rows()) {
            // Only unfinished writes are left out. Anything else would be lost when a folder is copied.
            if (child.name.startsWith(".rnote-tmp-")) continue
            if (child.isFolder) {
                copyTree(from.dir(child), destination, destination.row(child.name), child.name)
            } else {
                copyFile(child, from, destination, destination.row(child.name), child.name)
            }
        }
    }

    override fun move(fromName: String, to: String, replace: Boolean) = moveFrom(this, fromName, to, replace)

    override fun moveFrom(fromDir: FsDir, fromName: String, to: String, replace: Boolean) {
        val source = fromDir as? SafDir ?: fail(ErrorCode.UNKNOWN, "Could not reach \"$fromName\".", fromName)
        val found = source.row(fromName) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$fromName\" no longer exists.", fromName)
        val existing = row(to)
        if (existing != null) {
            if (!replace) fail(ErrorCode.NAME_TAKEN, "\"$to\" is already there.", to)
            if (found.isFolder || existing.isFolder) fail(ErrorCode.NAME_TAKEN, "\"$to\" is already a folder.", to)
        }
        // A provider that can rename does it in place where the folders are the same.
        if (existing == null && source.documentId == documentId) {
            if (DocumentsContract.renameDocument(resolver, docUri(found.id), to) != null) return
        }
        if (existing == null) {
            if (found.isFolder) {
                copyTree(source.dir(found), this, null, to)
            } else {
                copyFile(found, source, this, null, to)
            }
            source.remove(fromName)
            return
        }
        copyFile(found, source, this, existing, to)
        source.remove(fromName)
    }

    override fun contains(other: FsDir): Boolean {
        if (other !is SafDir) return false
        return other.documentId == documentId || other.documentId.startsWith("$documentId/")
    }

    override fun sameAs(other: FsDir): Boolean = other is SafDir && other.documentId == documentId

    override fun matches(name: String, bytes: ByteArray): Boolean {
        val found = row(name) ?: return false
        if (found.size != 0L && found.size != bytes.size.toLong()) return false
        return try {
            resolver.openInputStream(docUri(found.id))?.use { stream ->
                readUpTo(stream, bytes.size.toLong() + 1).contentEquals(bytes)
            } ?: false
        } catch (_: Exception) {
            false
        }
    }
}

/** Everything about picked folders that is not one folder's operations: permissions and naming. */
internal class SafProvider(private val storage: AppStorage) {
    private val resolver: ContentResolver get() = storage.resolver

    /**
     * The folder behind a tree Uri. Fails with [ErrorCode.NEEDS_PERMISSION] when the persistable
     * permission is gone, and with [ErrorCode.FOLDER_NOT_FOUND] when the folder itself is gone.
     */
    fun open(treeUri: Uri, folderName: String?): FsDir {
        if (!hasPermission(treeUri)) fail(ErrorCode.NEEDS_PERMISSION, "The app needs permission to use the folder.")
        val id = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: Exception) {
            fail(ErrorCode.FOLDER_NOT_FOUND, "The folder is no longer available.")
        }
        val exists = try {
            resolver.query(
                DocumentsContract.buildDocumentUriUsingTree(treeUri, id),
                arrayOf(Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { it.moveToFirst() } ?: false
        } catch (_: Exception) {
            false
        }
        if (!exists) fail(ErrorCode.FOLDER_NOT_FOUND, "The folder is no longer available.")
        return SafDir(resolver, id, folderName?.takeIf { it.isNotBlank() } ?: nameOf(id), treeUri)
    }

    fun hasPermission(treeUri: Uri): Boolean = storage.hasPersistedPermission(treeUri)

    /** Takes the persistable read and write permission of a tree Uri. */
    fun takePermission(treeUri: Uri) {
        storage.takePersistedPermission(treeUri)
    }

    fun releasePermission(treeUri: Uri) {
        storage.releasePersistedPermission(treeUri)
    }

    /** The folder's display name: the last part of the document id, or `Folder`. */
    fun nameOf(documentId: String): String {
        val tail = documentId.substringAfterLast('/').substringAfterLast(':')
        return tail.ifEmpty { "Folder" }
    }
}

/**
 * The Android services the workspace storage uses: content access, permissions and disk space.
 * Open so a device test can supply the permission state the system picker would have granted.
 */
internal open class AppStorage(val context: Context?) {
    val resolver: ContentResolver
        get() = context?.contentResolver ?: throw IllegalStateException("no context")

    /** Where the file work runs; never the main thread. */
    open val io: CoroutineDispatcher get() = Dispatchers.IO

    /** True when the app holds the persisted read and write permission for a picked tree. */
    open fun hasPersistedPermission(treeUri: Uri): Boolean = resolver.persistedUriPermissions.any {
        it.uri == treeUri && it.isReadPermission && it.isWritePermission
    }

    open fun takePersistedPermission(treeUri: Uri) {
        try {
            resolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: SecurityException) {
            fail(ErrorCode.PERMISSION_DENIED, "The app was not allowed to keep access to the folder.")
        }
    }

    open fun releasePersistedPermission(treeUri: Uri) {
        try {
            resolver.releasePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: SecurityException) {
        }
    }

    open fun filesDir(): File = context?.filesDir ?: throw IllegalStateException("no context")

    open fun stats(): DiskSpace {
        val app = context ?: throw IllegalStateException("no context")
        val volume = app.getSystemService(StorageManager::class.java)?.getStorageVolume(app.filesDir)
        val stat = StatFs(volume?.directory?.path ?: app.filesDir.absolutePath)
        return DiskSpace(stat.totalBytes, stat.availableBytes)
    }
}

internal data class DiskSpace(val totalBytes: Long, val availableBytes: Long)
