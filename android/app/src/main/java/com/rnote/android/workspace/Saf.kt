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

    /** The provider the folder lives in; two folders are only the same within one authority. */
    val authority: String get() = treeUri.authority ?: ""

    /**
     * True when a document id reads as a path (with `/` between folders), as the external storage
     * provider gives them (`primary:Documents/Notes`). Then one id being the prefix of another at
     * a separator means one folder lies inside the other, and different ids are different folders.
     */
    private fun isPathId(id: String): Boolean = id.contains('/')

    private fun docUri(id: String = documentId): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)

    private fun childrenUri(id: String = documentId): Uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, id)

    private class Row(val id: String, val name: String, val isFolder: Boolean, val modified: Long, val size: Long, val flags: Int = 0)

    /**
     * The folder's children as the provider lists them. A query that comes back without a cursor,
     * a cursor with a row it can not name, the provider's "still loading" and "error" extras or a
     * read that fails are all errors: a listing that may be missing entries must not be taken as
     * the whole folder, because a move would copy a part and remove the whole.
     */
    private fun rows(): List<Row> {
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_SIZE,
            Document.COLUMN_FLAGS,
        )
        val cursor = try {
            resolver.query(childrenUri(), columns, null, null, null)
        } catch (error: SecurityException) {
            fail(ErrorCode.PERMISSION_DENIED, "The app can not read the folder of the workspace.")
        } catch (error: Exception) {
            fail(codeOf(error), "Could not list the folder \"$name\".", name)
        } ?: fail(ErrorCode.PERMISSION_DENIED, "The app can not read the folder of the workspace.")
        val out = ArrayList<Row>()
        try {
            cursor.use { it ->
                val extras = it.extras
                if (extras != null) {
                    if (extras.getBoolean(DocumentsContract.EXTRA_LOADING, false)) {
                        fail(ErrorCode.UNKNOWN, "The folder is still loading. Try again in a moment.", name)
                    }
                    if (extras.containsKey(DocumentsContract.EXTRA_ERROR)) {
                        val detail = extras.getString(DocumentsContract.EXTRA_ERROR)
                        fail(ErrorCode.UNKNOWN, "Could not list the folder: ${detail ?: "the provider reported an error"}.", name)
                    }
                }
                val hasFlags = it.getColumnIndex(Document.COLUMN_FLAGS) >= 0
                while (it.moveToNext()) {
                    val id = it.getString(0) ?: fail(ErrorCode.UNKNOWN, "The provider listed an entry without an id.", name)
                    val display = it.getString(1) ?: fail(ErrorCode.UNKNOWN, "The provider listed an entry without a name.", name)
                    out.add(
                        Row(
                            id = id,
                            name = display,
                            isFolder = it.getString(2) == Document.MIME_TYPE_DIR,
                            modified = if (it.isNull(3)) 0L else it.getLong(3),
                            size = if (it.isNull(4)) 0L else it.getLong(4),
                            flags = if (hasFlags && !it.isNull(5)) it.getInt(5) else 0,
                        ),
                    )
                }
            }
        } catch (error: Fail) {
            throw error
        } catch (error: Exception) {
            fail(codeOf(error), "Could not list the folder \"$name\".", name)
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

    override fun allEntries(): List<RawEntry> = rows().map {
        if (it.isFolder) RawEntry(EntryKind.FOLDER, it.name, 0, 0)
        else RawEntry(Names.noteKind(it.name), it.name, it.modified, it.size)
    }

    private fun row(name: String): Row? = rows().firstOrNull { it.name == name }

    private fun dir(row: Row): SafDir = SafDir(resolver, row.id, row.name, treeUri)

    override fun child(name: String): FsDir? = row(name)?.let { dir(it) }

    override fun subdir(name: String): FsDir {
        val found = row(name) ?: fail(ErrorCode.FOLDER_NOT_FOUND, "The folder \"$name\" is no longer there.", name)
        return dir(found)
    }

    override fun openRead(name: String): InputStream {
        val found = row(name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        if (found.isFolder) fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" is a folder, not a note.", name)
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
        // A rename that only changes upper and lower case can be refused by a case-insensitive
        // provider. The caller then tries through a temporary name; a refused rename leaves the
        // name as it was.
        val renamed = try {
            DocumentsContract.renameDocument(resolver, docUri(found.id), to)
        } catch (_: Exception) {
            // A provider that can not rename: the caller copies and removes instead.
            return false
        } ?: return false
        val newId = DocumentsContract.getDocumentId(renamed)
        val actual = displayName(newId) ?: to
        if (actual == to) return true
        // The provider renamed the document under a name nobody asked for. Put the old name back
        // and report that no native rename was done, so the caller copies it under the name asked
        // for and removes the source.
        try {
            DocumentsContract.renameDocument(resolver, docUri(newId), fromName)
        } catch (_: Exception) {
        }
        val restored = displayName(newId) ?: fromName
        if (restored != fromName) {
            fail(
                ErrorCode.UNKNOWN,
                "Could not rename \"$fromName\": the folder calls it \"$restored\".",
                fromName,
            )
        }
        return false
    }

    /**
     * Moves a document into another folder of the same provider with DocumentsContract.moveDocument,
     * where the provider says it can (FLAG_SUPPORTS_MOVE) and the target name is free. The provider
     * moves the whole document, children of a folder included. Returns false when the provider can
     * not move it; a failure the provider reports throws, and [Tree] then copies and verifies.
     */
    override fun moveEntry(fromDir: FsDir, fromName: String, destination: FsDir, destinationName: String): Boolean {
        if (fromDir !is SafDir || destination !is SafDir) return false
        if (fromDir.authority != authority || destination.authority != authority) return false
        val found = fromDir.row(fromName)
            ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$fromName\" no longer exists.", fromName)
        if (found.flags and Document.FLAG_SUPPORTS_MOVE == 0) return false
        if (destination.rows().any { it.name.lowercase() == destinationName.lowercase() }) return false
        val moved = DocumentsContract.moveDocument(resolver, fromDir.docUri(found.id), docUri(), docUri()) ?: return false
        val movedId = DocumentsContract.getDocumentId(moved)
        if ((displayName(movedId) ?: destinationName) != destinationName) {
            // The provider gave the moved file another name. Move it back where it came from and
            // let the caller copy it under the right name; a name nobody asked for must not stay.
            try {
                DocumentsContract.moveDocument(resolver, moved, docUri(), fromDir.docUri())
            } catch (_: Exception) {
            }
            fail(ErrorCode.UNKNOWN, "Could not move \"$fromName\": the provider gave it another name.", fromName)
        }
        return true
    }

    /**
     * Lets the verified new file `staged` take the place of `name`. The provider's own rename is
     * used where it renames to the name asked for (the document keeps its id and the old bytes are
     * gone in one step); otherwise the new bytes are written in place (mode "wt") and read back
     * against the staged file's SHA-256. The staged file is removed afterwards.
     */
    override fun replaceFile(name: String, staged: String) {
        if (renameFrom(this, staged, name)) return
        val target = row(name) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$name\" no longer exists.", name)
        val source = row(staged) ?: fail(ErrorCode.FILE_NOT_FOUND, "\"$staged\" is no longer there.", staged)
        if (target.isFolder || source.isFolder) fail(ErrorCode.CONFLICT, "\"$name\" is a folder.", name)
        val expected = readAll(docUri(source.id))
            ?: fail(ErrorCode.UNKNOWN, "Could not read \"$staged\" back.", staged)
        try {
            writeAt(docUri(target.id), name) { out -> out.write(expected) }
            if (!sameHash(readAll(docUri(target.id)), sha256Of(expected))) {
                fail(ErrorCode.VERIFY_FAILED, "Could not write \"$name\": it did not read back as it was written.", name)
            }
        } finally {
            try {
                DocumentsContract.deleteDocument(resolver, docUri(source.id))
            } catch (_: Exception) {
            }
        }
    }

    /** SHA-256 of a document's bytes, or null when it can not be read. */
    private fun readAll(uri: Uri): ByteArray? = try {
        resolver.openInputStream(uri)?.use { sha256Of(it) }
    } catch (_: Exception) {
        null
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

    /**
     * True when [other] is this folder or lies inside it. The folder may be reached through another
     * tree Uri: one workspace can be `Documents` and another `Documents/Notes`. So the authority and
     * the document id decide, not the tree Uri; where ids are not paths, the provider is asked
     * (DocumentsContract.isChildDocument) and a doubt counts as inside, so a folder is never moved
     * into itself.
     */
    override fun contains(other: FsDir): Boolean {
        if (other !is SafDir) return false
        if (other.authority != authority) return false
        if (other.documentId == documentId) return true
        if (isPathId(documentId) && isPathId(other.documentId)) {
            return other.documentId.startsWith("$documentId/") || other.documentId.startsWith("$documentId\\")
        }
        return try {
            DocumentsContract.isChildDocument(resolver, docUri(), other.docUri())
        } catch (_: Exception) {
            // The provider can not say: refuse the move rather than risk one that never ends.
            true
        }
    }

    /**
     * True when the two are the same folder, whatever tree Uri they were reached through: the
     * authority and the document id are compared. Document ids that are not paths (a provider whose
     * ids can not be read as places) may differ for one folder: the content Uri is then compared,
     * and when that does not match either, false is returned, so nothing is ever written in place
     * onto a folder that may be the same one.
     */
    override fun sameAs(other: FsDir): Boolean {
        if (other !is SafDir) return false
        if (other.authority != authority) return false
        if (other.documentId == documentId) return true
        if (isPathId(documentId) && isPathId(other.documentId)) return false
        return try {
            docUri().normalizeScheme() == other.docUri().normalizeScheme()
        } catch (_: Exception) {
            false
        }
    }

    private fun Uri.normalizeScheme(): String = toString().lowercase().substringBefore('#')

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
        // Taking a permission the app already holds is a no-op: calling it again must not replace or
        // drop the grant the workspace is using now.
        if (hasPersistedPermission(treeUri)) return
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
