package com.rnote.android.engine

// Import and export. Slow, so not for the main thread. Errors the user can do something about start
// with a code and a colon, for example "password-needed: ".

class Exporter(file: ByteArray) : Handle(Native.exporterCreate(file)) {
    fun document(title: String, prefs: String): Output = Native.exportDocument(handle, title, prefs)

    /** Choose the order of the pages. Returns their number. */
    fun selectPages(order: String): Int = Native.exporterSelectPages(handle, order)

    fun page(index: Int, prefs: String): Output = Native.exportPage(handle, index, prefs)

    override fun free(handle: Long) = Native.exporterFree(handle)

    companion object {
        /** [content] comes from [Engine.selectionForExport]. */
        fun selection(content: String, prefs: String): Output = Native.exportSelection(content, prefs)
    }
}

class Pdf(file: ByteArray, password: String?) : Handle(Native.pdfOpen(file, password)) {
    class Place(val page: Int, val x: Double, val y: Double, val width: Double, val height: Double)

    val pageCount: Int get() = Native.pdfPageCount(handle)

    /** Where the pages from [first] up to, but not including [last] go in a document with pages of this size. */
    fun place(prefs: String, first: Int, last: Int, x: Double, y: Double, width: Double, height: Double): List<Place> =
        Native.pdfPlace(handle, prefs, first, last, x, y, width, height).asList().chunked(5) { (page, px, py, w, h) ->
            Place(page.toInt(), px, py, w, h)
        }

    fun pageSvg(index: Int): Svg = Native.pdfPageSvg(handle, index)

    /** [scale] is in pixels per document unit for a page that gets the given width. */
    fun pageBitmap(index: Int, width: Double, scale: Double): Pixels = Native.pdfPageBitmap(handle, index, width, scale)

    override fun free(handle: Long) = Native.pdfFree(handle)
}

object Import {
    /** Read a PNG or JPEG file. */
    fun image(file: ByteArray): Pixels = Native.decodeImage(file)

    fun svg(data: String): Svg = Native.normalizeSvg(data)

    /** Convert a Xournal++ file to a .rnote file. */
    fun xopp(file: ByteArray, dpi: Double): Output = Native.importXopp(file, dpi)
}
