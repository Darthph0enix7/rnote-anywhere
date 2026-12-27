package com.rnote.android.transfer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import com.rnote.android.canvas.Editor
import com.rnote.android.engine.Engine
import com.rnote.android.engine.Exporter
import com.rnote.android.engine.Import
import com.rnote.android.engine.Output
import com.rnote.android.engine.Pdf
import com.rnote.android.engine.Pixels
import com.rnote.android.engine.Snapshot
import com.rnote.android.engine.Svg
import java.nio.ByteBuffer
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The message is written for the user. */
class TransferException(val code: Code, message: String) : Exception(message) {
    enum class Code(val id: String, internal val text: String) {
        PASSWORD_NEEDED("password-needed", "This PDF is protected. Enter its password."),
        PASSWORD_WRONG("password-wrong", "The password is not correct."),
        NOT_SUPPORTED("not-supported", "This kind of file can not be read."),
        DAMAGED("damaged", "The file is damaged or uses something that is not supported."),
        TOO_LARGE("too-large", "This is too large. Try a smaller scale."),
        NOTHING_TO_EXPORT("nothing-to-export", "Nothing is selected."),
    }

    internal constructor(code: Code) : this(code, code.text)
}

class ExportedFile(val bytes: ByteArray, val mimeType: String, val extension: String)

/** One file, or one per page. [problems] are things that could not be exported, in plain words. */
class ExportResult(val files: List<ExportedFile>, val problems: List<String>)

/** [done] of [total] pages are finished. */
typealias Progress = (done: Int, total: Int) -> Unit

/** Import and export of a note. Called on the main thread, the work is done on others. */
class Transfer(private val editor: Editor) {

    suspend fun exportDocument(title: String, prefs: DocExportPrefs): ExportResult = withExporter { exporter ->
        val output = background { exporter.document(title, prefsJson.encodeToString(prefs)) }
        collect(listOf(output), when (prefs.format) {
            DocFormat.SVG -> SVG
            DocFormat.PDF -> PDF
            DocFormat.XOPP -> XOPP
        })
    }

    suspend fun exportPages(prefs: PagesExportPrefs, onProgress: Progress = { _, _ -> }): ExportResult = withExporter { exporter ->
        val json = prefsJson.encodeToString(prefs)
        val order = prefsJson.encodeToJsonElement(PageOrder.serializer(), prefs.order).jsonPrimitive.content
        val count = background { exporter.selectPages(order) }
        val pages = List(count) { index ->
            onProgress(index, count)
            background { exporter.page(index, json) }
        }
        onProgress(count, count)
        collect(pages, typeOf(prefs.format))
    }

    suspend fun exportSelection(prefs: SelectionExportPrefs): ExportResult {
        editor.loadFontsForExport()
        val content = editor.engine.selectionForExport() ?: throw TransferException(TransferException.Code.NOTHING_TO_EXPORT)
        val output = background { Exporter.selection(content, prefsJson.encodeToString(prefs)) }
        return collect(listOf(output), typeOf(prefs.format))
    }

    /** Pictures of the pages as an export makes them. Has to be closed, but not while [PagePreview.page] runs. */
    suspend fun openPreview(): PagePreview {
        editor.loadFontsForExport()
        val snapshot = editor.snapshot()
        return PagePreview(background { snapshot.use { Exporter(it.write(fast = true)) } })
    }

    class PagePreview internal constructor(private val exporter: Exporter) : AutoCloseable by exporter {
        /** The number of pages, and the picture of one of them, counted from 0. */
        suspend fun page(prefs: PagesExportPrefs, index: Int): Pair<Int, Bitmap?> = background {
            val count = exporter.selectPages(prefsJson.encodeToJsonElement(PageOrder.serializer(), prefs.order).jsonPrimitive.content)
            if (count == 0) return@background 0 to null
            val file = exporter.page(index.coerceIn(0, count - 1), prefsJson.encodeToString(prefs.copy(format = PageFormat.PNG))).bytes
            count to BitmapFactory.decodeByteArray(file, 0, file.size)
        }
    }

    private suspend fun <T> withExporter(work: suspend (Exporter) -> T): T {
        editor.loadFontsForExport()
        val snapshot = editor.snapshot()
        val exporter = background { snapshot.use { Exporter(it.write(fast = true)) } }
        return exporter.use { work(it) }
    }

    /** Insert a picture and select it. [x] and [y] are in dp of the drawing area. */
    suspend fun insertImage(file: ByteArray, x: Double? = null, y: Double? = null) {
        if (isSvg(file)) {
            val text = background { file.decodeToString(throwOnInvalidSequence = true) }
            editor.loadFonts(Engine.cjkFilesFor(text))
            val svg = background { Import.svg(text) }
            insertOne(svg.width, svg.height, x, y) { engine, left, top, w, h -> engine.add(svg, left, top, w, h, false) }
        } else {
            val pixels = background { readImage(file) }
            insertOne(pixels.width.toDouble(), pixels.height.toDouble(), x, y) { engine, left, top, w, h ->
                engine.add(pixels, left, top, w, h, false)
            }
        }
    }

    private fun insertOne(width: Double, height: Double, x: Double?, y: Double?, add: (Engine, Double, Double, Double, Double) -> Unit) {
        val (left, top) = editor.insertPosition(x, y)
        editor.insertPictures(adjustDocument = false) {
            val ratio = it.fitRatio(width, height, left, top)
            add(it, left, top, width * ratio, height * ratio)
        }
    }

    /** Has to be closed. */
    suspend fun openPdf(file: ByteArray, password: String? = null): PdfSource =
        PdfSource(background { Pdf(file, password) })

    inner class PdfSource internal constructor(private val pdf: Pdf) : AutoCloseable by pdf {
        val pageCount = pdf.pageCount

        /** Insert the pages from [first] to [last], counted from 1. Returns what was left out, in plain words. */
        suspend fun insert(prefs: PdfImportPrefs, first: Int = 1, last: Int = pageCount, onProgress: Progress = { _, _ -> }): List<String> {
            val from = first.coerceIn(1, pageCount)
            val to = last.coerceIn(from, pageCount)
            val (x, y) = editor.insertPosition(null, null)
            val format = prefsJson.parseToJsonElement(editor.documentConfig).jsonObject.getValue("format").jsonObject
            fun size(name: String) = format.getValue(name).jsonPrimitive.content.toDouble()
            val json = prefsJson.encodeToString(prefs)
            val places = background { pdf.place(json, from - 1, to, x, y, size("width"), size("height")) }

            val problems = ArrayList<String>()
            val pages = ArrayList<Pair<Any, Pdf.Place>>()
            places.forEachIndexed { index, place ->
                onProgress(index, places.size)
                try {
                    pages += background {
                        if (prefs.pages == PdfPages.VECTOR) pdf.pageSvg(place.page)
                        else pdf.pageBitmap(place.page, place.width, prefs.bitmapScale)
                    } to place
                } catch (e: TransferException) {
                    problems += "Page ${place.page + 1} was left out. ${e.message}"
                }
            }
            onProgress(places.size, places.size)
            if (pages.isEmpty()) throw TransferException(TransferException.Code.DAMAGED)
            // All at once, so that it is a single step for undo
            editor.insertPictures(prefs.adjustDocument) { engine ->
                for ((page, p) in pages) when (page) {
                    is Svg -> engine.add(page, p.x, p.y, p.width, p.height, true)
                    is Pixels -> engine.add(page, p.x, p.y, p.width, p.height, true)
                }
            }
            return problems
        }
    }

    companion object {
        const val XOPP_DPI = 96.0

        /** Pictures with more pixels are made smaller, because they are stored without compression loss. */
        private const val MAX_IMAGE_PIXELS = 12_000_000.0

        private val SVG = "image/svg+xml" to "svg"
        private val PDF = "application/pdf" to "pdf"
        private val XOPP = "application/x-xopp" to "xopp"
        private val PNG = "image/png" to "png"
        private val JPEG = "image/jpeg" to "jpg"

        private fun typeOf(format: PageFormat) = when (format) {
            PageFormat.SVG -> SVG
            PageFormat.PNG -> PNG
            PageFormat.JPEG -> JPEG
        }

        private fun collect(outputs: List<Output>, type: Pair<String, String>) = ExportResult(
            outputs.map { ExportedFile(it.bytes, type.first, type.second) },
            outputs.flatMapIndexed { i, output -> output.problems.map { if (outputs.size > 1) "Page ${i + 1}: $it" else it } },
        )

        /** Convert a Xournal++ file. Also returns what is missing, in plain words. */
        suspend fun readXopp(file: ByteArray, dpi: Double = XOPP_DPI): Pair<Snapshot, List<String>> = background {
            val output = Import.xopp(file, dpi)
            Snapshot.read(output.bytes) to output.problems.asList()
        }

        /** Errors of the engine start with a code, followed by a colon. */
        private suspend fun <T> background(work: () -> T): T = withContext(Dispatchers.Default) {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: CharacterCodingException) {
                throw TransferException(TransferException.Code.DAMAGED)
            } catch (e: RuntimeException) {
                val message = e.message.orEmpty()
                val code = TransferException.Code.entries.find { message.startsWith("${it.id}: ") }
                    ?: TransferException.Code.DAMAGED.takeIf { message.startsWith("panic: ") }
                    ?: throw e
                val detail = message.substringAfter(": ").takeIf { code == TransferException.Code.DAMAGED && !message.startsWith("panic") }
                throw TransferException(code, if (detail != null) "${code.text} ($detail)" else code.text)
            }
        }

        private val SVG_START = Regex("""^\s*<(\?xml|!doctype svg|!--|svg)""", RegexOption.IGNORE_CASE)

        internal fun isSvg(file: ByteArray) =
            SVG_START.containsMatchIn(String(file, 0, minOf(200, file.size)).removePrefix("\uFEFF"))

        /** All formats the system knows, turned the way the camera was held. */
        internal fun readImage(file: ByteArray): Pixels {
            val bitmap = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(file))) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                    val scale = sqrt(MAX_IMAGE_PIXELS / (info.size.width.toDouble() * info.size.height))
                    if (scale < 1) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                }
            }.getOrNull() ?: return Import.image(file)
            val plain = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
            val pixels = ByteArray(plain.width * plain.height * 4)
            plain.copyPixelsToBuffer(ByteBuffer.wrap(pixels))
            return Pixels(pixels, plain.width, plain.height)
        }

        private fun Engine.add(svg: Svg, x: Double, y: Double, width: Double, height: Double, isPage: Boolean) =
            importSvg(svg.svg, svg.width, svg.height, x, y, width, height, isPage)

        private fun Engine.add(p: Pixels, x: Double, y: Double, width: Double, height: Double, isPage: Boolean) =
            importBitmap(p.pixels, p.width, p.height, x, y, width, height, isPage)
    }
}
