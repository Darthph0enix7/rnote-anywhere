package com.rnote.android.app

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.rnote.android.transfer.DocExportPrefs
import com.rnote.android.transfer.Transfer
import java.io.FileOutputStream
import kotlin.concurrent.thread

/** Opens the print window of the system with a note. [activity] must be an activity, the system wants that. */
internal suspend fun print(activity: Context, note: Note) {
    val file = Transfer(note.editor).exportDocument(note.title, DocExportPrefs()).files.single().bytes
    val name = fileNameOf(note.title)
    activity.getSystemService(PrintManager::class.java).print(name, PdfPrint(name, file), null)
}

private class PdfPrint(private val name: String, private val file: ByteArray) : PrintDocumentAdapter() {
    override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?, callback: LayoutResultCallback, extras: Bundle?) {
        if (cancel?.isCanceled == true) return callback.onLayoutCancelled()
        // The pages are finished already, the system fits them on the paper
        callback.onLayoutFinished(
            PrintDocumentInfo.Builder("$name.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), old == null,
        )
    }

    override fun onWrite(pages: Array<out PageRange>?, target: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback) {
        thread {
            try {
                FileOutputStream(target.fileDescriptor).use { it.write(file) }
                if (cancel?.isCanceled == true) callback.onWriteCancelled() else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback.onWriteFailed(e.message)
            }
        }
    }
}
