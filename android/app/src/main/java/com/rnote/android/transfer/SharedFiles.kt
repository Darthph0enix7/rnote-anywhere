package com.rnote.android.transfer

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Files other apps may read when they get the address: shared ones and those in the clipboard. */
internal class SharedFiles(private val context: Context, folder: String) {
    // Must be inside of the path in res/xml/shared_files.xml
    private val root = File(context.cacheDir, "shared/$folder")

    /** Every call makes a new folder, so that files keep their names and earlier ones stay readable. */
    suspend fun add(files: List<Pair<String, ByteArray>>): List<Uri> = withContext(Dispatchers.IO) {
        val old = System.currentTimeMillis() - KEEP_MS
        root.listFiles()?.filter { it.lastModified() < old }?.forEach { it.deleteRecursively() }
        val folder = File(root, UUID.randomUUID().toString())
        check(folder.mkdirs()) { "There is no space for the file." }
        files.map { (name, bytes) ->
            val file = File(folder, name.replace(Regex("""[/\\\u0000]"""), "_"))
            file.writeBytes(bytes)
            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        }
    }

    private companion object {
        const val KEEP_MS = 24 * 60 * 60 * 1000L
    }
}

/** For the share menu of the system. [name] has no extension. Several files are numbered. */
suspend fun shareIntent(context: Context, name: String, files: List<ExportedFile>): Intent {
    require(files.isNotEmpty()) { "There is nothing to share." }
    val named = files.mapIndexed { i, file ->
        val number = if (files.size > 1) " - page ${(i + 1).toString().padStart(files.size.toString().length, '0')}" else ""
        "$name$number.${file.extension}" to file.bytes
    }
    val uris = SharedFiles(context, "exports").add(named)
    val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    send.type = files[0].mimeType
    // The permission to read is only passed on for what is in the clip
    send.clipData = ClipData.newUri(context.contentResolver, name, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return Intent.createChooser(send, null)
}
