package com.rnote.android.engine

import java.nio.ByteBuffer

/**
 * The functions of the Rust engine, see engine/crates/ink-android/src. Names and types must match.
 * They throw RuntimeException. Nothing but the classes next to this one should call them.
 */
internal object Native {
    init {
        System.loadLibrary("ink_android")
    }

    // engine.rs
    @JvmStatic external fun create(): Long
    @JvmStatic external fun free(engine: Long)
    @JvmStatic external fun load(engine: Long, snapshot: Long): Int
    @JvmStatic external fun newDocument(engine: Long): Int
    @JvmStatic external fun snapshot(engine: Long): Long
    @JvmStatic external fun recoverySnapshot(engine: Long): Long
    @JvmStatic external fun bitmapKeys(engine: Long): LongArray
    @JvmStatic external fun restorePixels(engine: Long, stroke: Long, pixels: ByteArray): Boolean
    @JvmStatic external fun bitmapPixels(engine: Long, stroke: Long): ByteArray?
    @JvmStatic external fun selectionForExport(engine: Long): String?
    @JvmStatic external fun setRespectBorders(engine: Long, on: Boolean)
    @JvmStatic external fun fitRatio(engine: Long, width: Double, height: Double, x: Double, y: Double): Double
    @JvmStatic external fun importSvg(engine: Long, data: String, sourceWidth: Double, sourceHeight: Double, x: Double, y: Double, width: Double, height: Double, isPage: Boolean)
    @JvmStatic external fun importBitmap(engine: Long, pixels: ByteArray, pixelWidth: Int, pixelHeight: Int, x: Double, y: Double, width: Double, height: Double, isPage: Boolean)
    @JvmStatic external fun importFinish(engine: Long, adjustDocument: Boolean, now: Double): Int
    @JvmStatic external fun importCancel(engine: Long)
    @JvmStatic external fun penDown(engine: Long, button: Int, sample: DoubleArray): Int
    @JvmStatic external fun penMove(engine: Long, samples: DoubleArray): Int
    @JvmStatic external fun penUp(engine: Long, sample: DoubleArray): Int
    @JvmStatic external fun penHover(engine: Long, eraserEnd: Boolean, sample: DoubleArray): Int
    @JvmStatic external fun takeNewInk(engine: Long): DoubleArray
    @JvmStatic external fun liveTail(engine: Long): DoubleArray
    @JvmStatic external fun liveIsBelowInk(engine: Long): Boolean
    @JvmStatic external fun liveOpacity(engine: Long): Double
    @JvmStatic external fun penOverlay(engine: Long): DoubleArray
    @JvmStatic external fun debugOverlay(engine: Long): DoubleArray
    @JvmStatic external fun debugStatistics(engine: Long): IntArray
    @JvmStatic external fun needsAnimationFrame(engine: Long): Boolean
    @JvmStatic external fun animationFrame(engine: Long, now: Double): Boolean
    @JvmStatic external fun penStyle(engine: Long): String
    @JvmStatic external fun changePenStyle(engine: Long, style: String, now: Double): Int
    @JvmStatic external fun shortcutKey(engine: Long, button: String, now: Double): Int
    @JvmStatic external fun setModifiers(engine: Long, held: Int)
    @JvmStatic external fun keyPressed(engine: Long, pressed: String, now: Double): Int
    @JvmStatic external fun textInput(engine: Long, text: String, now: Double): Int
    @JvmStatic external fun acceptsText(engine: Long): Boolean
    @JvmStatic external fun textCursor(engine: Long): DoubleArray?
    @JvmStatic external fun blinkTextCursor(engine: Long)
    @JvmStatic external fun insertText(engine: Long, text: String, now: Double): Int
    @JvmStatic external fun insertTextAt(engine: Long, text: String, x: Double, y: Double, now: Double): Int
    @JvmStatic external fun setTextAttribute(engine: Long, attribute: String, now: Double): Int
    @JvmStatic external fun toggleTextAttribute(engine: Long, attribute: String, now: Double): Int
    @JvmStatic external fun setTextAlignment(engine: Long, alignment: String, now: Double): Int
    @JvmStatic external fun selectTextAtCursor(engine: Long, line: Boolean): Int
    @JvmStatic external fun addFont(file: ByteArray): Array<String>
    @JvmStatic external fun fontFamilies(): Array<String>
    @JvmStatic external fun cjkFiles(engine: Long, withImages: Boolean): Array<String>
    @JvmStatic external fun cjkFilesFor(text: String): Array<String>
    @JvmStatic external fun selectionLen(engine: Long): Int
    @JvmStatic external fun colorSelection(engine: Long, fill: Boolean, r: Double, g: Double, b: Double, a: Double, now: Double): Int
    @JvmStatic external fun copyStrokes(engine: Long): String?
    @JvmStatic external fun copyText(engine: Long): String?
    @JvmStatic external fun cutSelection(engine: Long, now: Double): Int
    @JvmStatic external fun pasteStrokes(engine: Long, strokes: String, x: Double, y: Double, fit: Boolean, now: Double): Int
    @JvmStatic external fun canUndo(engine: Long): Boolean
    @JvmStatic external fun canRedo(engine: Long): Boolean
    @JvmStatic external fun view(engine: Long): DoubleArray
    @JvmStatic external fun setViewSize(engine: Long, width: Double, height: Double, scaleFactor: Double): Int
    @JvmStatic external fun setViewOffset(engine: Long, x: Double, y: Double): Int
    @JvmStatic external fun zoomAround(engine: Long, zoom: Double, x: Double, y: Double): Int
    @JvmStatic external fun documentBounds(engine: Long): DoubleArray
    @JvmStatic external fun takeChanges(engine: Long): Changes
    @JvmStatic external fun strokesIn(engine: Long, x0: Double, y0: Double, x1: Double, y1: Double): LongArray
    @JvmStatic external fun strokeCommands(engine: Long, stroke: Long): DoubleArray?
    @JvmStatic external fun isBelowInk(engine: Long, stroke: Long): Boolean
    @JvmStatic external fun imagePlacement(engine: Long, stroke: Long): DoubleArray?
    @JvmStatic external fun picture(engine: Long, stroke: Long): Long
    @JvmStatic external fun documentConfig(engine: Long): String
    @JvmStatic external fun setDocumentConfig(engine: Long, config: String): Int
    @JvmStatic external fun engineConfig(engine: Long): String
    @JvmStatic external fun setEngineConfig(engine: Long, config: String, now: Double): Int
    @JvmStatic external fun selectAll(engine: Long, now: Double): Int
    @JvmStatic external fun deselectAll(engine: Long, now: Double): Int
    @JvmStatic external fun duplicateSelection(engine: Long, now: Double): Int
    @JvmStatic external fun trashSelection(engine: Long, now: Double): Int
    @JvmStatic external fun invertSelectionColors(engine: Long, now: Double): Int
    @JvmStatic external fun removeTextAttributes(engine: Long, now: Double): Int
    @JvmStatic external fun clearDocument(engine: Long, now: Double): Int
    @JvmStatic external fun removePage(engine: Long, now: Double): Int
    @JvmStatic external fun penFinish(engine: Long, now: Double): Int
    @JvmStatic external fun penDiscard(engine: Long, now: Double): Int
    @JvmStatic external fun penLeave(engine: Long, now: Double): Int
    @JvmStatic external fun undo(engine: Long, now: Double): Int
    @JvmStatic external fun redo(engine: Long, now: Double): Int
    @JvmStatic external fun returnToOrigin(engine: Long): Int
    @JvmStatic external fun resizeToFitContent(engine: Long): Int
    @JvmStatic external fun addPage(engine: Long): Int
    @JvmStatic external fun fontsChanged(engine: Long): Int

    // files.rs
    @JvmStatic external fun snapshotRead(file: ByteArray): Long
    @JvmStatic external fun snapshotWrite(snapshot: Long, fast: Boolean): ByteArray
    @JvmStatic external fun snapshotFree(snapshot: Long)

    // picture.rs
    @JvmStatic external fun pictureCopy(picture: Long, out: ByteBuffer)
    @JvmStatic external fun pictureDraw(picture: Long, place: DoubleArray, width: Int, height: Int, out: ByteBuffer)
    @JvmStatic external fun pictureFree(picture: Long)

    // transfer.rs
    @JvmStatic external fun exporterCreate(file: ByteArray): Long
    @JvmStatic external fun exporterFree(exporter: Long)
    @JvmStatic external fun exportDocument(exporter: Long, title: String, prefs: String): Output
    @JvmStatic external fun exporterSelectPages(exporter: Long, order: String): Int
    @JvmStatic external fun exportPage(exporter: Long, index: Int, prefs: String): Output
    @JvmStatic external fun exportSelection(content: String, prefs: String): Output
    @JvmStatic external fun decodeImage(file: ByteArray): Pixels
    @JvmStatic external fun normalizeSvg(data: String): Svg
    @JvmStatic external fun importXopp(file: ByteArray, dpi: Double): Output
    @JvmStatic external fun pdfOpen(file: ByteArray, password: String?): Long
    @JvmStatic external fun pdfFree(pdf: Long)
    @JvmStatic external fun pdfPageCount(pdf: Long): Int
    @JvmStatic external fun pdfPlace(pdf: Long, prefs: String, first: Int, last: Int, x: Double, y: Double, width: Double, height: Double): DoubleArray
    @JvmStatic external fun pdfPageSvg(pdf: Long, index: Int): Svg
    @JvmStatic external fun pdfPageBitmap(pdf: Long, index: Int, width: Double, scale: Double): Pixels
}
