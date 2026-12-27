package com.rnote.android.workspace

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

/**
 * A folder the user picked with the Storage Access Framework, seen through [FsDir].
 *
 * A folder is listed with one children query, never a query per entry: that is what DocumentFile
 * does and it is very slow. A picked folder can not rename atomically, so a new file is created
 * empty and its bytes are written with mode "wt" in one go; an existing file is written in place
 * with mode "wt". Both are read back and compared by the caller, and a difference fails with
 * [ErrorCode.VERIFY_FAILED] so the caller keeps its recovery copy. The folder itself never
 * deletes a source it copied: [Tree] does that only after the copy was verified.
 *
 * Providers differ. Some report no size, no modified time, or a size or time that does not follow
 * a write. A stamp then falls back to the content's SHA-256 (see [Tree.isUnchanged]).
 */
internal class SafDir(
    private val resolver: ContentResolver,
    val documentId: String,
    override val name: String,
    val treeUri: Uri,
) : FsDir {
    override val writesInPlace: Boolean get() = true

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

    private fun tooBig(bytes: Long): String =
        "The file is too large to open here (${Math.round(bytes / 1024.0 / 1024.0)} MB)."

    override fun openRead(name: String): InputStream {
        val found = row(name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        if (found.isFolder) fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" is a folder, not a note.", name)
        if (found.size > WorkspaceDefaults.MAX_FILE_BYTES) fail(ErrorCode.TOO_BIG, tooBig(found.size), name)
        return try {
            resolver.openInputStream(docUri(found.id)) ?: fail(ErrorCode.UNKNOWN, "Could not read \"$name\".", name)
        } catch (error: FileNotFoundException) {
            fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        } catch (error: SecurityException) {
            fail(ErrorCode.PERMISSION_DENIED, "The app is not allowed to read \"$name\".", name)
        }
    }

    /** The display name the provider gave a document, or null when it can not be read. */
    private fun displayName(id: String): String? = try {
        resolver.query(docUri(id), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }

    private fun createDocument(mime: String, name: String): String {
        val created = try {
            DocumentsContract.createDocument(resolver, docUri(), mime, name)
        } catch (error: Exception) {
            fail(codeOf(error), "Could not create \"$name\".", name)
        } ?: fail(ErrorCode.UNKNOWN, "Could not create \"$name\".", name)
        val id = DocumentsContract.getDocumentId(created)
        val actual = displayName(id) ?: name
        if (actual != name) {
            // A provider that gives the new document another name would leave a file the app can
            // not find under the name it asked for. Remove it and report the failure.
            try {
                DocumentsContract.deleteDocument(resolver, created)
            } catch (_: Exception) {
            }
            fail(ErrorCode.UNKNOWN, "Could not create \"$name\": the folder gave it another name.", name)
        }
        return id
    }

    private fun writeAt(uri: Uri, name: String, write: (OutputStream) -> Unit) {
        val out = try {
            resolver.openOutputStream(uri, "wt")
        } catch (error: Exception) {
            fail(codeOf(error), "Could not write \"$name\".", name)
        } ?: fail(ErrorCode.UNKNOWN, "Could not write \"$name\".", name)
        out.use { stream -> write(stream); stream.flush() }
    }

    override fun createFile(name: String, write: (OutputStream) -> Unit): String {
        if (row(name) != null) fail(ErrorCode.NAME_TAKEN, "\"$name\" is already there.", name)
        val id = createDocument("application/octet-stream", name)
        try {
            writeAt(docUri(id), name, write)
        } catch (error: Exception) {
            // A file whose write failed is removed again: no half-written file stays under a real name.
            try {
                DocumentsContract.deleteDocument(resolver, docUri(id))
            } catch (_: Exception) {
            }
            throw error
        }
        return name
    }

    override fun writeInPlace(name: String, write: (OutputStream) -> Unit) {
        val found = row(name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        if (found.isFolder) fail(ErrorCode.CONFLICT, "\"$name\" is a folder.", name)
        writeAt(docUri(found.id), name, write)
    }

    override fun createDir(name: String): FsDir {
        if (row(name) != null) fail(ErrorCode.NAME_TAKEN, "\"$name\" is already there.", name)
        val id = createDocument(Document.MIME_TYPE_DIR, name)
        return SafDir(resolver, id, name, treeUri)
    }

    override fun renameFrom(fromDir: FsDir, fromName: String, to: String): Boolean {
        if (fromDir !is SafDir) return false
        if (fromDir.treeUri != treeUri || fromDir.documentId != documentId) return false
        val found = row(fromName) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$fromName\" no longer exists.", fromName)
        if (row(to) != null) return false
        val renamed = try {
            DocumentsContract.renameDocument(resolver, docUri(found.id), to)
        } catch (_: Exception) {
            // A provider that can not rename: the caller copies and removes instead.
            return false
        } ?: return false
        val newId = DocumentsContract.getDocumentId(renamed)
        val actual = displayName(newId) ?: to
        // A rename that only changes upper and lower case can be refused by a case-insensitive
        // provider: then the name is unchanged and the caller tries through a temporary name.
        if (actual != to) return false
        return true
    }

    override fun remove(name: String) {
        val found = row(name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        val deleted = try {
            DocumentsContract.deleteDocument(resolver, docUri(found.id))
        } catch (error: Exception) {
            fail(codeOf(error), "Could not delete \"$name\".", name)
        }
        if (!deleted) fail(ErrorCode.UNKNOWN, "Could not delete \"$name\".", name)
    }

    override fun contains(other: FsDir): Boolean {
        if (other !is SafDir) return false
        return other.treeUri == treeUri && (other.documentId == documentId || other.documentId.startsWith("$documentId/"))
    }

    override fun sameAs(other: FsDir): Boolean =
        other is SafDir && other.treeUri == treeUri && other.documentId == documentId

    override fun contentHash(name: String): ByteArray? {
        val found = row(name) ?: return null
        if (found.isFolder) return null
        return try {
            resolver.openInputStream(docUri(found.id))?.use { stream ->
                // The content decides, never a reported size that may be late.
                sha256Of(stream)
            }
        } catch (_: Exception) {
            null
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

    /** The space of the volume the app's private storage is on. StatFs(filesDir) needs API 18. */
    open fun stats(): DiskSpace {
        val app = context ?: throw IllegalStateException("no context")
        val stat = StatFs(app.filesDir.absolutePath)
        return DiskSpace(stat.totalBytes, stat.availableBytes)
    }
}

internal data class DiskSpace(val totalBytes: Long, val availableBytes: Long)
