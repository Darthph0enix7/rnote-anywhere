package com.rnote.android.transfer

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.canvas.Editor
import com.rnote.android.engine.Snapshot
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TransferTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun onEditor(work: suspend (Editor) -> Unit) = runBlocking {
        withContext(Dispatchers.Main) {
            Editor(context).use {
                it.resize(2560, 1600, 2.0)
                work(it)
            }
        }
    }

    private fun picture(format: Bitmap.CompressFormat, width: Int = 60, height: Int = 40): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.argb(255, 200, 30, 30))
        return ByteArrayOutputStream().also { bitmap.compress(format, 100, it) }.toByteArray()
    }

    private fun Editor.strokes() = engine.documentBounds().let { engine.strokesIn(it[0], it[1], it[2], it[3]).size - 1 }

    private suspend fun expect(code: TransferException.Code, work: suspend () -> Unit) {
        try {
            work()
        } catch (e: TransferException) {
            assertEquals(code, e.code)
            return
        }
        fail("no error")
    }

    @Test
    fun everyFormatOfALargeDocument() = onEditor { editor ->
        editor.load(Snapshot.read(instrumentation.context.assets.open("example.rnote").readBytes()))
        val transfer = Transfer(editor)
        val start = System.nanoTime()
        val starts = mapOf(DocFormat.PDF to "%PDF", DocFormat.SVG to "<?xml", DocFormat.XOPP to "\u001f")
        for ((format, expected) in starts) {
            val file = transfer.exportDocument("Example", DocExportPrefs(format = format)).files.single()
            val head = String(file.bytes, 0, 5, Charsets.ISO_8859_1)
            assertTrue("$format starts with $head", head.startsWith(expected) || format == DocFormat.SVG && head.startsWith("<svg"))
            File(context.getExternalFilesDir(null), "example.${file.extension}").writeBytes(file.bytes)
        }
        Log.i("CanvasTest", "three exports took ${(System.nanoTime() - start) / 1_000_000} ms")
        var last = 0 to 0
        val pages = transfer.exportPages(PagesExportPrefs(format = PageFormat.PNG, bitmapScale = 0.5)) { done, total -> last = done to total }
        assertTrue(pages.files.size > 1)
        assertEquals(pages.files.size to pages.files.size, last)
    }

    @Test
    fun picturesOfAllKinds() = onEditor { editor ->
        val transfer = Transfer(editor)
        @Suppress("DEPRECATION")
        for (format in listOf(Bitmap.CompressFormat.PNG, Bitmap.CompressFormat.JPEG, Bitmap.CompressFormat.WEBP)) transfer.insertImage(picture(format))
        transfer.insertImage("""<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><rect width="9" height="9"/></svg>""".toByteArray(), 200.0, 200.0)
        assertEquals(4, editor.strokes())
        editor.undo()
        assertEquals(3, editor.strokes())
        expect(TransferException.Code.DAMAGED) { transfer.insertImage(byteArrayOf(1, 2, 3)) }
        val large = Transfer.readImage(picture(Bitmap.CompressFormat.PNG, 6000, 4000))
        assertTrue("${large.width} x ${large.height}", large.width in 4200..4250 && large.pixels.size == large.width * large.height * 4)
    }

    @Test
    fun selectionNeedsStrokes() = onEditor { editor ->
        val transfer = Transfer(editor)
        expect(TransferException.Code.NOTHING_TO_EXPORT) { transfer.exportSelection(SelectionExportPrefs()) }
        transfer.insertImage(picture(Bitmap.CompressFormat.PNG))
        val file = transfer.exportSelection(SelectionExportPrefs(format = PageFormat.JPEG)).files.single()
        assertEquals("jpg", file.extension)
    }

    @Test
    fun pdfPagesAreOneStep() = onEditor { editor ->
        editor.load(Snapshot.read(instrumentation.context.assets.open("example.rnote").readBytes()))
        val transfer = Transfer(editor)
        val file = transfer.exportDocument("Example", DocExportPrefs()).files.single().bytes
        editor.newDocument()
        for (type in PdfPages.entries) transfer.openPdf(file).use { pdf ->
            assertTrue(pdf.pageCount > 1)
            assertEquals(emptyList<String>(), pdf.insert(PdfImportPrefs(pages = type, bitmapScale = 0.5), first = 1, last = 2))
            assertEquals(2, editor.strokes())
            editor.undo()
            assertEquals(0, editor.strokes())
        }
        expect(TransferException.Code.NOT_SUPPORTED) { transfer.openPdf(byteArrayOf(1, 2, 3)) }
    }

    @Test
    fun xournalFilesAreConverted() = onEditor { editor ->
        editor.load(Snapshot.read(instrumentation.context.assets.open("example.rnote").readBytes()))
        val file = Transfer(editor).exportDocument("Example", DocExportPrefs(format = DocFormat.XOPP)).files.single().bytes
        editor.newDocument()
        val (snapshot, _) = Transfer.readXopp(file)
        editor.load(snapshot)
        assertTrue(editor.strokes() > 100)
        expect(TransferException.Code.DAMAGED) { Transfer.readXopp(byteArrayOf(1)) }
    }
}
