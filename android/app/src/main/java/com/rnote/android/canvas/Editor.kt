package com.rnote.android.canvas

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.KeyCharacterMap
import android.view.KeyEvent
import com.rnote.android.engine.Engine
import com.rnote.android.engine.Flags
import com.rnote.android.engine.Snapshot
import kotlin.math.hypot
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class EditorState(
    /** The pen in use, including one that is only active while a button is held. */
    val tool: String,
    /** Whether typed text ends up on the page. */
    val typing: Boolean,
    /** Number of selected strokes. */
    val selected: Int,
    val canUndo: Boolean,
    val canRedo: Boolean,
    val zoom: Double,
)

/** The visible part and the bounds of the document, in document coordinates. For scrollbars. */
data class ViewState(val x: Double, val y: Double, val width: Double, val height: Double, val document: List<Double>)

/** A document without the pixels of its images, and those of them that are new. */
class RecoveryData(val document: Snapshot, val images: Map<Long, ByteArray>)

/**
 * An open note: engine, drawing and input. The rest of the app only talks to this class, on the main
 * thread. It works without a view, and is shown by setting it as the editor of a [CanvasView].
 */
class Editor(private val context: Context) : InputTarget, AutoCloseable {
    internal val engine = Engine()
    internal val renderer = Renderer(engine) { view?.requestFrame() }
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var view: CanvasView? = null
    private var closed = false
    private var width = 0.0
    private var height = 0.0

    val input = PointerInput(this, object : Timers {
        override fun after(ms: Long, run: () -> Unit): () -> Unit {
            val task = Runnable(run)
            main.postDelayed(task, ms)
            return { main.removeCallbacks(task) }
        }

        override fun nextFrame(run: (Double) -> Unit): () -> Unit {
            val task = Choreographer.FrameCallback { run(it / 1e6) }
            Choreographer.getInstance().postFrameCallback(task)
            return { Choreographer.getInstance().removeFrameCallback(task) }
        }
    })

    /** Called after every change of the document. */
    var onChange: () -> Unit = {}

    /** Called when one finger rests on the page. The position is in dp of the drawing area. */
    var onContextMenu: (x: Double, y: Double) -> Unit = { _, _ -> }

    /** Called for a short touch with two or three fingers. */
    var onTap: (fingers: Int) -> Unit = { if (it == 2) undo() else redo() }

    private val _state = MutableStateFlow(readState())
    val state: StateFlow<EditorState> = _state.asStateFlow()
    private val _viewState = MutableStateFlow(readViewState())
    val viewState: StateFlow<ViewState> = _viewState.asStateFlow()

    init {
        scope.launch {
            Fonts.load(context)
            apply(engine.fontsChanged())
        }
    }

    override fun close() {
        if (closed) return
        view?.editor = null
        closed = true
        input.reset()
        main.removeCallbacksAndMessages(null)
        scope.cancel()
        renderer.close()
        engine.close()
    }

    // View

    internal fun attach(view: CanvasView) {
        this.view = view
        renderer.update()
        syncText()
    }

    internal fun detach() {
        input.reset()
        clearFrontNow()
        if (wasTyping) view?.showKeyboard(false)
        wasTyping = false
        view = null
        main.removeCallbacks(blink)
    }

    internal fun resize(width: Int, height: Int, density: Double) {
        this.width = width / density
        this.height = height / density
        engine.setViewSize(this.width, this.height, density)
        renderer.resize(width, height, density)
        renderer.update()
        notifyState()
    }

    internal fun prepareFrame(time: Double) {
        if (engine.needsAnimationFrame() && engine.animationFrame(time)) view?.requestFrame()
        renderer.prepare()
        // The front buffer is cleared after the next frame, which shows the finished stroke itself
        if (frontClearPending) {
            frontClearPending = false
            frontClear?.let { Choreographer.getInstance().removeFrameCallback(it) }
            val callback = Choreographer.FrameCallback {
                frontClear = null
                if (!closed) view?.frontBuffer?.clear()
            }
            frontClear = callback
            Choreographer.getInstance().postFrameCallback(callback)
        }
    }

    /** The front buffer is cleared once the window shows the stroke. */
    private var frontClearPending = false
    private var frontClear: Choreographer.FrameCallback? = null

    private fun cancelFrontClear() {
        frontClearPending = false
        frontClear?.let { Choreographer.getInstance().removeFrameCallback(it) }
        frontClear = null
    }

    /** Clear the front buffer at once, for a stroke that does not stay. */
    private fun clearFrontNow() {
        cancelFrontClear()
        view?.frontBuffer?.clear()
    }

    var deskColor: Int by renderer::deskColor
    var visualDebug: Boolean by renderer::debug

    /** Whether everything visible is drawn. */
    val isIdle get() = renderer.isIdle

    suspend fun thumbnail(maxWidth: Int, maxHeight: Int): Bitmap = renderer.thumbnail(maxWidth, maxHeight)

    private fun readState() = EditorState(
        engine.penStyle(), engine.acceptsText(), engine.selectionLen(), engine.canUndo(), engine.canRedo(), engine.view()[2],
    )

    private fun readViewState(): ViewState {
        val (x, y, zoom) = engine.view()
        return ViewState(x / zoom, y / zoom, width / zoom, height / zoom, engine.documentBounds().asList())
    }

    private var notifyQueued = false

    /** At most once per frame, so that it never slows down input. */
    private fun notifyState() {
        if (notifyQueued) return
        notifyQueued = true
        Choreographer.getInstance().postFrameCallback {
            notifyQueued = false
            if (!closed) {
                _state.value = readState()
                _viewState.value = readViewState()
            }
        }
    }

    private fun documentChanged() {
        onChange()
        notifyState()
    }

    /** Show what a call to the engine changed. */
    private fun apply(bits: Int) {
        renderer.update()
        syncText()
        logTool()
        if (bits and Flags.MODIFIED != 0) documentChanged() else notifyState()
    }

    private var loggedTool = ""

    /** The pen that is in use, in the log of the pen test: shows a tool that was switched without a tap. */
    private fun logTool() {
        val tool = engine.penStyle()
        if (tool != loggedTool) {
            loggedTool = tool
            PenLog.add("tool $tool")
        }
    }

    /** Free what is not on screen. */
    fun trimMemory() = renderer.trimMemory()

    // Document

    /** Show a document. It counts as unchanged. */
    fun load(snapshot: Snapshot) = replace { it.load(snapshot) }

    fun newDocument() = replace { it.newDocument() }

    private fun replace(change: (Engine) -> Unit) {
        input.reset()
        change(engine)
        renderer.dropLive()
        renderer.updateStyle()
        renderer.settleZoom()
        syncText()
        loadMissingFonts()
        notifyState()
    }

    /** Show a document that was stored as [RecoveryData]. Returns how many of its images are missing. */
    fun load(snapshot: Snapshot, images: Map<Long, ByteArray>): Int {
        var missing = 0
        replace {
            it.load(snapshot)
            missing = it.bitmapKeys().count { key -> !(images[key]?.let { pixels -> it.restorePixels(key, pixels) } ?: false) }
        }
        return missing
    }

    /** The document as it is now, to be written to a file on another thread. */
    fun snapshot(): Snapshot = engine.snapshot()

    /** For the recovery copy. Only contains the images that are not in [known] yet. */
    fun recoveryData(known: Set<Long>): RecoveryData {
        val images = engine.bitmapKeys().filter { it !in known }.mapNotNull { key -> engine.bitmapPixels(key)?.let { key to it } }
        return RecoveryData(engine.recoverySnapshot(), images.toMap())
    }

    // Clipboard

    /** The selected text, or null. */
    fun copyText(): String? = engine.copyText()

    /** The selected strokes in the format of desktop Rnote, or null. */
    fun copyStrokes(): String? = engine.copyStrokes()

    /** Remove what is selected. To be used after copying it. */
    fun cutSelection() {
        apply(engine.cutSelection())
        view?.restartInput()
    }

    /** Paste strokes and select them. The position is in dp of the drawing area. */
    fun pasteStrokes(strokes: String, x: Double = width / 4, y: Double = height / 4) {
        val (left, top, zoom) = engine.view()
        apply(engine.pasteStrokes(strokes, (left + x) / zoom, (top + y) / zoom, false))
        loadMissingFonts()
    }

    // For import and export

    /** Where something new goes, in document coordinates. By default near the left upper corner of the view. */
    internal fun insertPosition(x: Double?, y: Double?): Pair<Double, Double> {
        val (left, top, zoom) = engine.view()
        if (x != null && y != null) return (left + x) / zoom to (top + y) / zoom
        val bounds = engine.documentBounds()
        return maxOf((left + INSERT_OFFSET) / zoom, bounds[0]) to maxOf((top + INSERT_OFFSET) / zoom, bounds[1])
    }

    /** Insert everything [add] prepares as one step. */
    internal fun insertPictures(adjustDocument: Boolean, add: (Engine) -> Unit) {
        engine.importCancel()
        add(engine)
        apply(engine.importFinish(adjustDocument))
    }

    internal suspend fun loadFonts(files: List<String>) {
        if (files.isNotEmpty() && Fonts.load(context, files) && !closed) apply(engine.fontsChanged())
    }

    internal suspend fun loadFontsForExport() {
        Fonts.load(context)
        loadFonts(engine.cjkFiles(true).asList())
    }

    /** Whether a stroke or another movement is in progress. */
    val busy get() = penIsDown

    // Settings, as JSON

    var config: String
        get() = engine.engineConfig()
        set(value) {
            apply(engine.setEngineConfig(value))
            readSounds(value)
        }

    // Kept, because the settings are too slow to read for every event
    private var sounds: PenSounds? = null
    private var markerStyle = false

    private fun readSounds(config: String) {
        val json = runCatching { Json.parseToJsonElement(config).jsonObject }.getOrNull() ?: return
        val on = (json["pen_sounds"] as? JsonPrimitive)?.booleanOrNull == true
        sounds = if (on) PenSounds.of(context).also { it.prepare() } else null
        val brush = (json["pens_config"] as? JsonObject)?.get("brush_config") as? JsonObject
        markerStyle = (brush?.get("style") as? JsonPrimitive)?.contentOrNull == "marker"
    }

    var documentConfig: String
        get() = engine.documentConfig()
        set(value) {
            engine.setDocumentConfig(value)
            renderer.updateStyle()
            documentChanged()
        }

    /** As they are now. [state] follows with the next frame. */
    val tool: String get() = engine.penStyle()
    val zoom: Double get() = engine.view()[2]

    fun setTool(tool: String) {
        input.reset()
        apply(engine.changePenStyle(tool))
    }

    /** Run what is assigned to a button in the settings. */
    fun runShortcut(button: String) = apply(engine.shortcutKey(button))

    fun setRespectBorders(on: Boolean) = engine.setRespectBorders(on)

    // Changes

    fun undo() {
        renderer.dropLive()
        apply(engine.undo() or Flags.MODIFIED)
    }

    fun redo() {
        renderer.dropLive()
        apply(engine.redo() or Flags.MODIFIED)
    }

    fun selectAll() = apply(engine.selectAll())
    fun deselectAll() = apply(engine.deselectAll())
    fun duplicateSelection() = apply(engine.duplicateSelection())
    fun deleteSelection() = apply(engine.trashSelection())
    fun invertSelectionColors() = apply(engine.invertSelectionColors())
    fun colorSelection(fill: Boolean, r: Double, g: Double, b: Double, a: Double) = apply(engine.colorSelection(fill, r, g, b, a))
    fun clear() = apply(engine.clearDocument())
    fun addPage() = apply(engine.addPage())
    fun removePage() = apply(engine.removePage())
    fun resizeToFitContent() = apply(engine.resizeToFitContent())
    fun returnToOrigin() = apply(engine.returnToOrigin())

    // Zoom and position

    override fun panBy(dx: Double, dy: Double) {
        // Moving the page under an unfinished stroke would tear the two apart
        if (penIsDown) return
        val (x, y) = engine.view()
        engine.setViewOffset(x + dx, y + dy)
        renderer.update()
        notifyState()
    }

    override fun zoomBy(factor: Double, x: Double, y: Double) = zoomTo(engine.view()[2] * factor, x, y)

    private val settleZoom = Runnable { renderer.settleZoom() }

    /** Zoom around a point of the view, by default its centre. */
    fun zoomTo(zoom: Double, x: Double = width / 2, y: Double = height / 2) {
        if (penIsDown || !zoom.isFinite()) return
        engine.zoomAround(zoom, x, y)
        renderer.update()
        notifyState()
        main.removeCallbacks(settleZoom)
        main.postDelayed(settleZoom, ZOOM_SETTLE_MS)
    }

    fun zoomSmoothly(zoom: Double, x: Double = width / 2, y: Double = height / 2) {
        val start = engine.view()[2]
        val from = System.nanoTime()
        fun step() {
            if (closed) return
            val t = ((System.nanoTime() - from) / 180e6).coerceAtMost(1.0)
            zoomTo(start * (zoom / start).pow(1 - (1 - t).pow(3)), x, y)
            if (t < 1) Choreographer.getInstance().postFrameCallback { step() }
        }
        step()
    }

    /** The page with a margin on both sides fills the width of the view. */
    fun zoomToPageWidth() {
        val format = Json.parseToJsonElement(documentConfig).jsonObject.getValue("format").jsonObject
        zoomTo(width / (format.getValue("width").jsonPrimitive.double + 2 * PAGE_MARGIN))
        returnToOrigin()
    }

    /** Move the visible part so that its left upper corner is at this point of the document. */
    fun scrollTo(x: Double, y: Double) {
        val (oldX, oldY, zoom) = engine.view()
        panBy(x * zoom - oldX, y * zoom - oldY)
    }

    // Text

    val typing get() = !closed && engine.acceptsText()

    private val blink = object : Runnable {
        override fun run() {
            engine.blinkTextCursor()
            view?.requestFrame()
            main.postDelayed(this, BLINK_MS)
        }
    }

    /** What the keyboard covers of the view, in dp. */
    internal var covered = 0.0
        set(value) {
            field = value
            keepCursorVisible()
        }

    private var wasTyping = false

    private fun syncText() {
        main.removeCallbacks(blink)
        val view = view ?: return
        val typing = typing
        if (typing) main.postDelayed(blink, BLINK_MS)
        if (penIsDown) return
        if (typing != wasTyping) {
            wasTyping = typing
            view.restartInput()
            view.showKeyboard(typing)
        }
        if (typing) keepCursorVisible()
    }

    private fun keepCursorVisible() {
        if (covered <= 0 || penIsDown || !typing) return
        val bottom = engine.textCursor()?.get(3) ?: return
        val limit = height - covered - CURSOR_MARGIN
        if (bottom > limit) panBy(0.0, bottom - limit)
    }

    /** Remove characters before the cursor, then insert text there. */
    fun editText(remove: Int, insert: String) {
        engine.setModifiers(0)
        var bits = 0
        repeat(remove) { bits = bits or engine.keyPressed("Backspace") }
        if (insert.isNotEmpty()) bits = bits or engine.textInput(insert)
        sounds?.key(if (insert.isEmpty()) "Backspace" else if (insert == "\n") "Enter" else null)
        apply(bits)
        if (Engine.cjkFilesFor(insert).isNotEmpty()) loadMissingFonts()
    }

    /** Insert text at the cursor, or as a new text on the visible part of the page or at a position in dp. */
    fun insertText(text: String, x: Double? = null, y: Double? = null) {
        val clean = text.replace("\r\n", "\n").replace('\r', '\n')
        if (x != null && y != null) {
            val (left, top, zoom) = engine.view()
            apply(engine.insertTextAt(clean, (left + x) / zoom, (top + y) / zoom))
        } else apply(engine.insertText(clean))
        view?.restartInput()
        loadMissingFonts()
    }

    /** As JSON, for example `{"font_size": 20}`. Without a selection, the whole text and all new ones. */
    fun setTextAttribute(attribute: String) = apply(engine.setTextAttribute(attribute))
    fun toggleTextAttribute(attribute: String) = apply(engine.toggleTextAttribute(attribute))
    fun removeTextAttributes() = apply(engine.removeTextAttributes())
    fun setTextAlignment(alignment: String) = apply(engine.setTextAlignment(alignment))

    /** Load missing fonts for Chinese, Japanese and Korean. Until then, boxes are shown. */
    private fun loadMissingFonts() {
        val files = engine.cjkFiles(false).asList()
        if (files.isNotEmpty()) scope.launch { loadFonts(files) }
    }

    // Keyboard

    private var deadKey = 0

    /** Returns whether the key was used. */
    fun keyDown(e: KeyEvent): Boolean {
        val bits = CanvasView.modifiers(e.metaState)
        if (penIsDown) {
            engine.setModifiers(bits)
            return false
        }
        val ctrl = bits and 2 != 0
        if (ctrl && e.keyCode == KeyEvent.KEYCODE_SPACE) {
            runShortcut("keyboard_ctrl_space")
            return true
        }
        val typing = typing
        if (typing && ctrl) {
            TEXT_SHORTCUTS[e.keyCode]?.let {
                toggleTextAttribute(it)
                return true
            }
        }
        val name = KEY_NAMES[e.keyCode]
        if (name != null) return press(name, bits).also { if (it && typing) view?.restartInput() }
        val char = e.getUnicodeChar(e.metaState and KeyEvent.META_CTRL_MASK.inv())
        if (char == 0) return false
        if (typing && !ctrl) {
            typeCharacter(char)
            return true
        }
        return press(String(Character.toChars(char and KeyCharacterMap.COMBINING_ACCENT_MASK)), bits)
    }

    private fun typeCharacter(char: Int) {
        if (char and KeyCharacterMap.COMBINING_ACCENT != 0) {
            deadKey = char and KeyCharacterMap.COMBINING_ACCENT_MASK
            return
        }
        val combined = if (deadKey != 0) KeyCharacterMap.getDeadChar(deadKey, char) else 0
        deadKey = 0
        editText(0, String(Character.toChars(if (combined != 0) combined else char)))
    }

    private fun press(name: String, bits: Int): Boolean {
        engine.setModifiers(bits)
        val typing = typing
        val result = engine.keyPressed(name)
        if (typing && result and Flags.HANDLED != 0) sounds?.key(name)
        if (result and Flags.REDRAW.inv() != 0) apply(result)
        return result and Flags.HANDLED != 0
    }

    fun keyUp(e: KeyEvent) = engine.setModifiers(CanvasView.modifiers(e.metaState))

    // Pen, called by the input handling

    private var penIsDown = false

    /** Whether the current contact draws a brush stroke. */
    private var inking = false
    private var usesFrontBuffer = false
    private var stroke: LiveStroke? = null

    /** What the current contact changed so far. */
    private var contact = 0
    private var lastClick = doubleArrayOf(0.0, 0.0, Double.NEGATIVE_INFINITY)
    private var clicks = 0

    override fun penDown(button: PenButton, sample: DoubleArray): Boolean {
        contact = engine.penDown(button.code, sample)
        penIsDown = contact and Flags.HANDLED != 0
        val tool = engine.penStyle()
        inking = penIsDown && tool == "brush"
        if (penIsDown && tool == "typewriter") contact = contact or countClick(sample)
        logTool()
        if (!inking) apply(contact)
        else {
            // A new stroke must not lose what is already in the front buffer
            cancelFrontClear()
            val new = LiveStroke(renderer.placement(), engine.liveOpacity(), engine.liveIsBelowInk())
            usesFrontBuffer = view?.frontBuffer?.accepts(new) == true
            PenLog.add(if (usesFrontBuffer) "  live ink straight to the screen" else "  live ink in the window")
            stroke = new
            drawLive()
            notifyState()
            if (markerStyle) sounds?.marker() else sounds?.brush()
        }
        view?.showDrawing(penIsDown)
        return penIsDown
    }

    private fun drawLive() {
        val stroke = stroke ?: return
        val added = DrawList.decode(engine.takeNewInk())
        val tail = DrawList.decode(engine.liveTail())
        if (usesFrontBuffer) {
            view?.frontBuffer?.show(stroke, added, tail)
            return
        }
        if (!added.isEmpty) stroke.settled += added
        stroke.tail = tail
        renderer.live = stroke
        view?.requestFrame()
    }

    /** Double clicks select a word, triple clicks a line. */
    private fun countClick(sample: DoubleArray): Int {
        val (x, y, _, time) = sample
        val again = time - lastClick[2] < MULTI_CLICK_MS && hypot(x - lastClick[0], y - lastClick[1]) < MULTI_CLICK_DP
        lastClick = doubleArrayOf(x, y, time)
        clicks = if (again) clicks + 1 else 1
        view?.restartInput()
        return if (again) engine.selectTextAtCursor(clicks > 2) else 0
    }

    override fun penMove(samples: DoubleArray) {
        val bits = engine.penMove(samples)
        contact = contact or bits
        if (inking) {
            drawLive()
            if (!markerStyle) sounds?.brush()
            return
        }
        renderer.update()
        if (bits and Flags.VIEW != 0) notifyState()
    }

    override fun penUp(sample: DoubleArray) {
        contact = contact or engine.penUp(sample)
        penIsDown = false
        view?.showDrawing(false)
        if (inking) {
            // From now on the window shows it, until it is part of the tiles
            renderer.live = stroke
            renderer.finishLive()
            if (usesFrontBuffer) frontClearPending = true
        }
        stroke = null
        renderer.update(added = true)
        logTool()
        syncText()
        if (contact and Flags.MODIFIED != 0) documentChanged() else notifyState()
    }

    override fun penDiscard() {
        val bits = contact or engine.penDiscard()
        penIsDown = false
        view?.showDrawing(false)
        clearFrontNow()
        renderer.live = null
        stroke = null
        renderer.update()
        logTool()
        if (!inking && bits and Flags.MODIFIED != 0) documentChanged() else notifyState()
    }

    override fun penHover(eraserEnd: Boolean, sample: DoubleArray) {
        val before = engine.penStyle()
        engine.penHover(eraserEnd, sample)
        // Hovering with the eraser end changes the pen
        if (engine.penStyle() != before) apply(0) else view?.requestFrame()
    }

    override fun penLeave() {
        engine.penLeave()
        view?.requestFrame()
    }

    override fun setModifiers(bits: Int) = engine.setModifiers(bits)
    override fun longPress() = runShortcut("touch_two_finger_long_press")
    override fun contextMenu(x: Double, y: Double) = onContextMenu(x, y)
    override fun tap(fingers: Int) = onTap(fingers)

    private companion object {
        const val ZOOM_SETTLE_MS = 150L
        const val BLINK_MS = 800L
        const val MULTI_CLICK_MS = 400
        const val MULTI_CLICK_DP = 12
        const val CURSOR_MARGIN = 24
        const val INSERT_OFFSET = 32
        const val PAGE_MARGIN = 96

        val TEXT_SHORTCUTS = mapOf(
            KeyEvent.KEYCODE_B to """{"font_weight":700}""",
            KeyEvent.KEYCODE_I to """{"font_style":"italic"}""",
            KeyEvent.KEYCODE_U to """{"underline":true}""",
        )
        val KEY_NAMES = mapOf(
            KeyEvent.KEYCODE_DEL to "Backspace", KeyEvent.KEYCODE_FORWARD_DEL to "Delete", KeyEvent.KEYCODE_TAB to "Tab",
            KeyEvent.KEYCODE_ENTER to "Enter", KeyEvent.KEYCODE_NUMPAD_ENTER to "Enter", KeyEvent.KEYCODE_ESCAPE to "Escape",
            KeyEvent.KEYCODE_DPAD_UP to "ArrowUp", KeyEvent.KEYCODE_DPAD_DOWN to "ArrowDown",
            KeyEvent.KEYCODE_DPAD_LEFT to "ArrowLeft", KeyEvent.KEYCODE_DPAD_RIGHT to "ArrowRight",
            KeyEvent.KEYCODE_MOVE_HOME to "Home", KeyEvent.KEYCODE_MOVE_END to "End",
        )
    }
}
