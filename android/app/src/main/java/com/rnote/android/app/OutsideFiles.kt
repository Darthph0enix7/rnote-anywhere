package com.rnote.android.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.rnote.android.workspace.NoteStamp
import com.rnote.android.workspace.WorkspaceDefaults
import com.rnote.android.workspace.sha256Of
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class OutsideFile(val name: String, val bytes: ByteArray, val stamp: NoteStamp)

/** Files outside of the workspaces, which the user picked or another app passed on. Errors are written for the user. */
class OutsideFiles(context: Context) {
    private val resolver = context.applicationContext.contentResolver

    suspend fun read(uri: Uri): OutsideFile = withContext(Dispatchers.IO) {
        val bytes = readBytes(uri)
        OutsideFile(nameOf(uri), bytes, stampOf(bytes))
    }

    suspend fun name(uri: Uri): String = withContext(Dispatchers.IO) { nameOf(uri) }

    /** Whether the content is still the same. Throws if it can not be read. */
    suspend fun isUnchanged(uri: Uri, stamp: NoteStamp): Boolean = withContext(Dispatchers.IO) {
        sha256Of(readBytes(uri)).contentEquals(stamp.hash)
    }

    /** Replaces the content. It is read back, because there is no other way to know that it arrived. */
    suspend fun write(uri: Uri, bytes: ByteArray): OutsideFile = withContext(NonCancellable + Dispatchers.IO) {
        explain("written") {
            val out = resolver.openOutputStream(uri, "wt") ?: throw IOException("The file can not be written.")
            out.use { it.write(bytes) }
        }
        val stamp = stampOf(bytes)
        if (!sha256Of(readBytes(uri)).contentEquals(stamp.hash)) throw IOException("The file was not stored completely.")
        OutsideFile(nameOf(uri), bytes, stamp)
    }

    private fun stampOf(bytes: ByteArray) = NoteStamp(bytes.size.toLong(), 0, sha256Of(bytes))

    private fun readBytes(uri: Uri): ByteArray = explain("read") {
        val input = resolver.openInputStream(uri) ?: throw IOException("The file can not be read.")
        input.use {
            val bytes = it.readNBytesUpTo(WorkspaceDefaults.MAX_FILE_BYTES)
            bytes ?: throw IOException("The file is too large.")
        }
    }

    /** Null if there is more than [limit]. */
    private fun java.io.InputStream.readNBytesUpTo(limit: Long): ByteArray? {
        val out = java.io.ByteArrayOutputStream(maxOf(1 shl 16, available()))
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > limit) return null
            out.write(buffer, 0, n)
        }
    }

    private inline fun <T> explain(what: String, work: () -> T): T = try {
        work()
    } catch (e: SecurityException) {
        throw IOException("The app is not allowed to use this file any more. Save the note in another place.", e)
    } catch (e: java.io.FileNotFoundException) {
        throw IOException("The file can not be $what. It may be gone or protected.", e)
    }

    private fun nameOf(uri: Uri): String {
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Note.rnote"
    }
}
