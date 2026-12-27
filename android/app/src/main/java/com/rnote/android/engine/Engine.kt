package com.rnote.android.engine

import android.os.SystemClock

/** Bits returned by calls that change something. The numbers must match engine.rs. */
object Flags {
    const val REDRAW = 1
    const val VIEW = 2
    const val MODIFIED = 4
    const val REFRESH_UI = 8
    const val RESIZE = 16

    /** The input was used. */
    const val HANDLED = 32
}

/** The time base of pen events, in milliseconds. */
fun now(): Double = SystemClock.uptimeMillis().toDouble()

/**
 * An open document with its pens, history and view. Only for the main thread.
 *
 * Positions are in dp of the drawing area, or in document coordinates where it says so. Settings are
 * JSON with the field names of desktop Rnote.
 */
class Engine : AutoCloseable {
    private var handle = Native.create()

    /** Every later call throws. */
    override fun close() {
        if (handle == 0L) return
        val old = handle
        handle = 0
        Native.free(old)
    }

    /** Show a document. The snapshot can not be used afterwards. */
    fun load(snapshot: Snapshot): Int {
        check(handle != 0L) { "The engine is closed." }
        return Native.load(handle, snapshot.release())
    }

    /** The document as it is now, to be written on another thread. */
    fun snapshot() = Snapshot(Native.snapshot(handle))

    /** The same without the pixels of images, which are stored separately. */
    fun recoverySnapshot() = Snapshot(Native.recoverySnapshot(handle))

    fun picture(stroke: Long) = Picture(Native.picture(handle, stroke))

    fun newDocument(): Int = Native.newDocument(handle)

    fun bitmapKeys(): LongArray = Native.bitmapKeys(handle)

    /** Only to be used directly after loading a recovery file. */
    fun restorePixels(stroke: Long, pixels: ByteArray): Boolean = Native.restorePixels(handle, stroke, pixels)

    /** The pixels of a bitmap for the recovery copy. Null if the data is damaged. */
    fun bitmapPixels(stroke: Long): ByteArray? = Native.bitmapPixels(handle, stroke)

    fun selectionForExport(): String? = Native.selectionForExport(handle)

    /** Whether inserted pictures may cross a page border. */
    fun setRespectBorders(on: Boolean) = Native.setRespectBorders(handle, on)

    /** How much a picture has to be scaled down to be visible as a whole. */
    fun fitRatio(width: Double, height: Double, x: Double, y: Double): Double = Native.fitRatio(handle, width, height, x, y)

    /** Prepare an SVG for `importFinish`. Pages are placed below everything else. */
    fun importSvg(data: String, sourceWidth: Double, sourceHeight: Double, x: Double, y: Double, width: Double, height: Double, isPage: Boolean) = Native.importSvg(handle, data, sourceWidth, sourceHeight, x, y, width, height, isPage)

    /** Prepare a bitmap for `importFinish`. The pixels are RGBA with premultiplied alpha. */
    fun importBitmap(pixels: ByteArray, pixelWidth: Int, pixelHeight: Int, x: Double, y: Double, width: Double, height: Double, isPage: Boolean) = Native.importBitmap(handle, pixels, pixelWidth, pixelHeight, x, y, width, height, isPage)

    /** Insert the prepared pictures as one step. */
    fun importFinish(adjustDocument: Boolean, now: Double = now()): Int = Native.importFinish(handle, adjustDocument, now)

    fun importCancel() = Native.importCancel(handle)

    /**
     * `button` is 0 for the tip, 1 for the eraser end, 2 and 3 for the side buttons of a pen and 4
     * for the right mouse button. The result contains HANDLED if something started.
     */
    fun penDown(button: Int, sample: DoubleArray): Int = Native.penDown(handle, button, sample)

    /** Takes any number of samples, oldest first. */
    fun penMove(samples: DoubleArray): Int = Native.penMove(handle, samples)

    fun penUp(sample: DoubleArray): Int = Native.penUp(handle, sample)

    /** The pen or mouse moves without touching. */
    fun penHover(eraserEnd: Boolean, sample: DoubleArray): Int = Native.penHover(handle, eraserEnd, sample)

    fun takeNewInk(): DoubleArray = Native.takeNewInk(handle)

    fun liveTail(): DoubleArray = Native.liveTail(handle)

    fun liveIsBelowInk(): Boolean = Native.liveIsBelowInk(handle)

    fun liveOpacity(): Double = Native.liveOpacity(handle)

    /** What the pen shows above the document, like handles or a shape that is being drawn. */
    fun penOverlay(): DoubleArray = Native.penOverlay(handle)

    fun debugOverlay(): DoubleArray = Native.debugOverlay(handle)

    /** Number of strokes: all, in the view, selected, trashed. */
    fun debugStatistics(): IntArray = Native.debugStatistics(handle)

    fun needsAnimationFrame(): Boolean = Native.needsAnimationFrame(handle)

    /** Returns whether another frame is needed. */
    fun animationFrame(now: Double = now()): Boolean = Native.animationFrame(handle, now)

    /** The pen in use, including temporary changes. The names are those of the settings. */
    fun penStyle(): String = Native.penStyle(handle)

    fun changePenStyle(style: String, now: Double = now()): Int = Native.changePenStyle(handle, style, now)

    /** Run the action assigned to a button. The names are those of the settings. */
    fun shortcutKey(button: String, now: Double = now()): Int = Native.shortcutKey(handle, button, now)

    /** Bits of the keys that are held: 1 for shift, 2 for ctrl, 4 for alt. */
    fun setModifiers(held: Int) = Native.setModifiers(handle, held)

    /**
     * `pressed` is a single character or the name of a key as in browsers. The result contains
     * HANDLED if it was used.
     */
    fun keyPressed(pressed: String, now: Double = now()): Int = Native.keyPressed(handle, pressed, now)

    fun textInput(text: String, now: Double = now()): Int = Native.textInput(handle, text, now)

    fun acceptsText(): Boolean = Native.acceptsText(handle)

    /** Top x, top y, bottom x, bottom y of the text cursor in the view. Null if there is none. */
    fun textCursor(): DoubleArray? = Native.textCursor(handle)

    fun blinkTextCursor() = Native.blinkTextCursor(handle)

    /** Insert text at the cursor, or as a new text in the visible part of the document. */
    fun insertText(text: String, now: Double = now()): Int = Native.insertText(handle, text, now)

    /** Insert a new text at a position in the document. */
    fun insertTextAt(text: String, x: Double, y: Double, now: Double = now()): Int = Native.insertTextAt(handle, text, x, y, now)

    /** `attribute` as in the file format, for example `{"font_size": 20}`. */
    fun setTextAttribute(attribute: String, now: Double = now()): Int = Native.setTextAttribute(handle, attribute, now)

    fun toggleTextAttribute(attribute: String, now: Double = now()): Int = Native.toggleTextAttribute(handle, attribute, now)

    /** `start`, `center`, `end` or `fill`. */
    fun setTextAlignment(alignment: String, now: Double = now()): Int = Native.setTextAlignment(handle, alignment, now)

    fun selectTextAtCursor(line: Boolean): Int = Native.selectTextAtCursor(handle, line)

    /**
     * Font files for Chinese, Japanese and Korean that the document needs. SVG images only need
     * them for exports.
     */
    fun cjkFiles(withImages: Boolean): Array<String> = Native.cjkFiles(handle, withImages)

    fun selectionLen(): Int = Native.selectionLen(handle)

    /** Color values from 0 to 1. */
    fun colorSelection(fill: Boolean, r: Double, g: Double, b: Double, a: Double, now: Double = now()): Int = Native.colorSelection(handle, fill, r, g, b, a, now)

    /** The selected strokes in the format desktop Rnote uses for its clipboard, or null. */
    fun copyStrokes(): String? = Native.copyStrokes(handle)

    /** The selected text, or null. */
    fun copyText(): String? = Native.copyText(handle)

    /** Remove what is selected. To be used after copying it. */
    fun cutSelection(now: Double = now()): Int = Native.cutSelection(handle, now)

    /** Paste strokes and select them. The position is in document coordinates. */
    fun pasteStrokes(strokes: String, x: Double, y: Double, fit: Boolean, now: Double = now()): Int = Native.pasteStrokes(handle, strokes, x, y, fit, now)

    fun canUndo(): Boolean = Native.canUndo(handle)

    fun canRedo(): Boolean = Native.canRedo(handle)

    /** Offset x, offset y, zoom */
    fun view(): DoubleArray = Native.view(handle)

    fun setViewSize(width: Double, height: Double, scaleFactor: Double): Int = Native.setViewSize(handle, width, height, scaleFactor)

    fun setViewOffset(x: Double, y: Double): Int = Native.setViewOffset(handle, x, y)

    fun zoomAround(zoom: Double, x: Double, y: Double): Int = Native.zoomAround(handle, zoom, x, y)

    fun documentBounds(): DoubleArray = Native.documentBounds(handle)

    /** Changes since the last call. */
    fun takeChanges(): Changes = Native.takeChanges(handle)

    /**
     * Strokes touching the rectangle, bottom first. Those below ink, like highlighter strokes and
     * images, come before the others; their number is the first value.
     */
    fun strokesIn(x0: Double, y0: Double, x1: Double, y1: Double): LongArray = Native.strokesIn(handle, x0, y0, x1, y1)

    /** Drawing commands of a stroke. Null for images, which are drawn with `picture`. */
    fun strokeCommands(stroke: Long): DoubleArray? = Native.strokeCommands(handle, stroke)

    fun isBelowInk(stroke: Long): Boolean = Native.isBelowInk(handle, stroke)

    /**
     * Where an image goes: transform a to f, half width, half height, source width, source height,
     * and 1 for an SVG or 0 for a bitmap. The source size is in SVG units or pixels.
     */
    fun imagePlacement(stroke: Long): DoubleArray? = Native.imagePlacement(handle, stroke)

    /** Format, background and layout. */
    fun documentConfig(): String = Native.documentConfig(handle)

    fun setDocumentConfig(config: String): Int = Native.setDocumentConfig(handle, config)

    /** All settings that belong to the app instead of the document. */
    fun engineConfig(): String = Native.engineConfig(handle)

    fun setEngineConfig(config: String, now: Double = now()): Int = Native.setEngineConfig(handle, config, now)

    fun selectAll(now: Double = now()): Int = Native.selectAll(handle, now)

    fun deselectAll(now: Double = now()): Int = Native.deselectAll(handle, now)

    fun duplicateSelection(now: Double = now()): Int = Native.duplicateSelection(handle, now)

    fun trashSelection(now: Double = now()): Int = Native.trashSelection(handle, now)

    fun invertSelectionColors(now: Double = now()): Int = Native.invertSelectionColors(handle, now)

    fun removeTextAttributes(now: Double = now()): Int = Native.removeTextAttributes(handle, now)

    fun clearDocument(now: Double = now()): Int = Native.clearDocument(handle, now)

    fun removePage(now: Double = now()): Int = Native.removePage(handle, now)

    fun penFinish(now: Double = now()): Int = Native.penFinish(handle, now)

    fun penDiscard(now: Double = now()): Int = Native.penDiscard(handle, now)

    fun penLeave(now: Double = now()): Int = Native.penLeave(handle, now)

    fun undo(now: Double = now()): Int = Native.undo(handle, now)

    fun redo(now: Double = now()): Int = Native.redo(handle, now)

    fun returnToOrigin(): Int = Native.returnToOrigin(handle)

    fun resizeToFitContent(): Int = Native.resizeToFitContent(handle)

    fun addPage(): Int = Native.addPage(handle)

    fun fontsChanged(): Int = Native.fontsChanged(handle)

    companion object {
        /** Add a font file for all documents. Every engine needs [fontsChanged] afterwards. */
        fun addFont(file: ByteArray): List<String> = Native.addFont(file).asList()

        fun fontFamilies(): List<String> = Native.fontFamilies().asList()

        /** Font files for Chinese, Japanese and Korean that a text needs. */
        fun cjkFilesFor(text: String): List<String> = Native.cjkFilesFor(text).asList()
    }
}
