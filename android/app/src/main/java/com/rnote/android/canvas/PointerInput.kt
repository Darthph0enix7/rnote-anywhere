package com.rnote.android.canvas

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/** What a stroke starts with. The codes are part of the interface of the engine. */
enum class PenButton(val code: Int) { TIP(0), ERASER_END(1), SIDE(2), SECOND_SIDE(3), RIGHT_MOUSE(4) }

enum class Tool { PEN, ERASER, FINGER, MOUSE }

enum class Action { DOWN, MOVE, UP, CANCEL, HOVER, HOVER_EXIT }

/** One contact. [samples] are x, y, pressure and time of its movement, oldest first, in dp and ms. */
class Pointer(val id: Int, val tool: Tool, val samples: DoubleArray, /** A palm (a wide finger contact), not a finger that makes gestures. */ val palm: Boolean = false) {
    val x get() = samples[samples.size - 4]
    val y get() = samples[samples.size - 3]
    val pressure get() = samples[samples.size - 2]
    val last get() = samples.copyOfRange(samples.size - 4, samples.size)
}

/** A MotionEvent without Android, so that the rules below can be tested anywhere. */
class PointerEvent(
    val action: Action,
    val time: Double,
    val pointers: List<Pointer>,
    /** The pointer that went down or up. */
    val changed: Int = 0,
    val primaryButton: Boolean = false,
    val secondaryButton: Boolean = false,
    val middleButton: Boolean = false,
    /** Bits of held keys: 1 shift, 2 ctrl, 4 alt. */
    val modifiers: Int = 0,
    /** The system took this contact for a palm. */
    val canceled: Boolean = false,
)

interface InputTarget {
    /** Returns whether something started. */
    fun penDown(button: PenButton, sample: DoubleArray): Boolean
    fun penMove(samples: DoubleArray)
    fun penUp(sample: DoubleArray)
    fun penDiscard()

    /** The pen or mouse moves without touching. */
    fun penHover(eraserEnd: Boolean, sample: DoubleArray)
    fun penLeave()
    fun setModifiers(bits: Int)

    /** Two fingers rest on the page. */
    fun longPress()

    /** One finger rests on the page. */
    fun contextMenu(x: Double, y: Double)

    /** Two or three fingers touched the page shortly. */
    fun tap(fingers: Int)
    fun panBy(dx: Double, dy: Double)
    fun zoomBy(factor: Double, x: Double, y: Double)
}

/** Both return a function that cancels. */
interface Timers {
    fun after(ms: Long, run: () -> Unit): () -> Unit

    /** [run] gets the time of the next frame in ms. */
    fun nextFrame(run: (Double) -> Unit): () -> Unit
}

/**
 * The rules for pen, touch and mouse.
 *
 * The pen always draws. Fingers move the page: one pans, more pan and zoom. With touch drawing on,
 * one finger draws until a second one turns it into a gesture.
 */
class PointerInput(private val target: InputTarget, private val timers: Timers) {
    var touchDrawing = false

    /** Several fingers only move the page. */
    var blockPinchZoom = false

    /** The page keeps moving for a while after a finger pushed it. */
    var inertia = true

    /** The second side button moves the page instead of using its shortcut. */
    var secondButtonMovesPage = false

    /** The eraser end of a pen erases. Otherwise it is used like the tip. */
    var eraserEndErases = true

    /** Told before a contact is handled, for the interface to close menus. */
    var onContact: () -> Unit = {}

    private class Drawing(val id: Int, val tool: Tool, val button: PenButton, val start: Double, var last: DoubleArray)
    private enum class PanBy { BUTTON, ALT, ZOOM }
    private class Panning(val by: PanBy, val startX: Double, val startY: Double, var x: Double, var y: Double)
    private class Finger(var x: Double, var y: Double)

    private var drawing: Drawing? = null
    private var panning: Panning? = null
    private var modifiers = 0
    private var lastPen = Double.NEGATIVE_INFINITY

    private val fingers = LinkedHashMap<Int, Finger>()
    /** Of the current touch, from the first finger down to the last one up. */
    private var touchStart = 0.0
    private var mostFingers = 0
    private var moved = 0.0
    private var maybeTap = false
    private var cancelPress = {}
    /** The latest positions of a single finger: x, y, time. */
    private val track = ArrayDeque<DoubleArray>()
    private var cancelGlide = {}

    /** The latest events and what was made of them, for finding problems with a tablet. */
    val logText get() = PenLog.text

    private fun note(text: String) = PenLog.add(text)

    private var repeated = ""
    private var repeats = 0
    private var longestPause = 0.0
    private var lastTime = 0.0

    /** Movements are only counted, so that the log reaches back over many strokes. */
    private fun record(e: PointerEvent, p: Pointer) {
        val kind = "${e.action} ${p.tool} ${p.id} of ${e.pointers.size}" +
            (if (p.palm) " palm" else "") + (if (e.primaryButton) " button 1" else "") + (if (e.secondaryButton) " button 2" else "") + (if (e.canceled) " canceled" else "")
        val pause = e.time - lastTime
        lastTime = e.time
        if (kind == repeated && (e.action == Action.MOVE || e.action == Action.HOVER)) {
            repeats++
            longestPause = maxOf(longestPause, pause)
            return
        }
        if (repeats > 0) note("  and $repeats more, longest pause ${longestPause.toInt()} ms")
        repeated = kind
        repeats = 0
        longestPause = 0.0
        note("%.0f %s at %.1f %.1f pressure %.3f".format(java.util.Locale.ROOT, e.time, kind, p.x, p.y, p.pressure))
    }

    /** Ends all gestures and drops an unfinished stroke. */
    fun reset() {
        if (drawing != null) target.penDiscard()
        drawing = null
        panning = null
        endTouch()
        cancelGlide()
    }

    fun handle(e: PointerEvent) {
        val p = e.pointers.getOrNull(e.changed) ?: return
        record(e, p)
        if (e.modifiers != modifiers) {
            modifiers = e.modifiers
            target.setModifiers(modifiers)
        }
        when (e.action) {
            Action.DOWN -> {
                cancelGlide()
                onContact()
                if (p.tool == Tool.FINGER) fingerDown(e, p) else penDown(e, p)
            }
            Action.MOVE -> {
                e.pointers.firstOrNull { it.tool != Tool.FINGER }?.let { penMove(e, it) }
                fingersMove(e)
            }
            Action.UP -> up(e, p, e.canceled)
            Action.CANCEL -> {
                // It ends everything. Compose reports it as a finger, even if the pen was drawing.
                panning = null
                if (drawing?.tool == Tool.FINGER) {
                    drawing = null
                    target.penDiscard()
                } else finish()
                endTouch()
            }
            Action.HOVER -> hover(e, p)
            Action.HOVER_EXIT -> {
                notePen(p, e)
                if (panning?.by == PanBy.BUTTON) panning = null
                if (drawing == null) target.penLeave()
            }
        }
    }

    // Pen and mouse

    private fun isPen(tool: Tool) = tool == Tool.PEN || tool == Tool.ERASER

    private fun notePen(p: Pointer, e: PointerEvent) {
        if (isPen(p.tool)) lastPen = e.time
    }

    private fun wantsPan(e: PointerEvent, p: Pointer) =
        e.middleButton || (secondButtonMovesPage && isPen(p.tool) && e.secondaryButton)

    private fun buttonOf(e: PointerEvent, p: Pointer) = when {
        p.tool == Tool.ERASER -> if (eraserEndErases) PenButton.ERASER_END else PenButton.TIP
        p.tool == Tool.MOUSE -> if (e.secondaryButton) PenButton.RIGHT_MOUSE else PenButton.TIP
        e.secondaryButton -> PenButton.SECOND_SIDE
        e.primaryButton -> PenButton.SIDE
        else -> PenButton.TIP
    }

    private fun penDown(e: PointerEvent, p: Pointer) {
        notePen(p, e)
        dropTouch()
        // The end of the last stroke got lost
        finish()
        panning = null
        when {
            wantsPan(e, p) -> startPan(p, PanBy.BUTTON)
            e.modifiers and ALT != 0 -> startPan(p, if (e.modifiers and SHIFT != 0) PanBy.ZOOM else PanBy.ALT)
            else -> startDrawing(p, buttonOf(e, p), e.time)
        }
    }

    private fun startPan(p: Pointer, by: PanBy) {
        panning = Panning(by, p.x, p.y, p.x, p.y)
    }

    private fun penMove(e: PointerEvent, p: Pointer) {
        notePen(p, e)
        if (panning != null) return pan(p)
        val d = drawing ?: return
        if (d.id != p.id || d.tool == Tool.FINGER) return
        // The second side button was pressed in the middle of a stroke
        if (isPen(p.tool) && e.secondaryButton && d.button != PenButton.SECOND_SIDE && p.tool != Tool.ERASER) {
            // A stroke this short is an accident, not ink
            if (e.time - d.start < ACCIDENT_MS) {
                drawing = null
                target.penDiscard()
            } else finish()
            if (secondButtonMovesPage) startPan(p, PanBy.BUTTON) else startDrawing(p, PenButton.SECOND_SIDE, e.time)
            return
        }
        draw(p)
    }

    private fun pan(p: Pointer) {
        val by = panning ?: return
        if (by.by == PanBy.ZOOM) target.zoomBy(exp((by.y - p.y) * DRAG_ZOOM_STEP), by.startX, by.startY)
        else target.panBy(by.x - p.x, by.y - p.y)
        by.x = p.x
        by.y = p.y
    }

    private fun hover(e: PointerEvent, p: Pointer) {
        notePen(p, e)
        // The hand rests on the screen before the pen touches it
        if (isPen(p.tool)) dropTouch()
        if (wantsPan(e, p)) return if (panning == null) startPan(p, PanBy.BUTTON) else pan(p)
        panning = null
        if (drawing == null) target.penHover(p.tool == Tool.ERASER && eraserEndErases, p.last)
    }

    private fun startDrawing(p: Pointer, button: PenButton, time: Double) {
        val sample = p.last
        if (sample[2] <= 0.0) sample[2] = NEUTRAL_PRESSURE
        val accepted = target.penDown(button, sample)
        note("-> $button${if (accepted) "" else ", not used"}")
        drawing = if (accepted) Drawing(p.id, p.tool, button, time, sample) else null
    }

    private fun draw(p: Pointer) {
        val d = drawing ?: return
        val samples = p.samples.copyOf()
        // A touching pen always has some pressure, so zero means that it was not reported
        var pressure = d.last[2]
        for (i in 2 until samples.size step 4) if (samples[i] <= 0.0) samples[i] = pressure else pressure = samples[i]
        d.last = samples.copyOfRange(samples.size - 4, samples.size)
        target.penMove(samples)
    }

    /** End the stroke where it was last seen. */
    private fun finish() {
        val d = drawing ?: return
        drawing = null
        target.penUp(d.last)
    }

    private fun up(e: PointerEvent, p: Pointer, canceled: Boolean) {
        notePen(p, e)
        if (p.tool != Tool.FINGER) panning = null
        else fingerUp(e, p, canceled)
        val d = drawing ?: return
        if (d.id != p.id || d.tool != p.tool) return
        drawing = null
        // The system took over a touch, so it was not meant as ink. A pen stroke is always kept.
        if (canceled && p.tool == Tool.FINGER) target.penDiscard()
        // A lifted pen has no pressure, which would end every stroke in a spike
        else target.penUp(if (canceled) d.last else doubleArrayOf(p.x, p.y, d.last[2], e.time))
    }

    // Fingers

    private fun fingerDown(e: PointerEvent, p: Pointer) {
        val penActive = drawing?.let { it.tool != Tool.FINGER } ?: false
        // A palm resting on the page must never undo a stroke or switch the pen
        if (p.palm || penActive || panning != null || e.time - lastPen < PALM_MS) return
        // Others of a palm beside a finger do not count as fingers of a gesture
        val contacts = e.pointers.count { it.tool == Tool.FINGER && !it.palm }
        if (contacts == 1 || fingers.isEmpty()) {
            endTouch()
            touchStart = e.time
            // Only the first finger may start it. Others would be the rest of a palm or of an old touch.
            maybeTap = contacts == 1
        }
        fingers[p.id] = Finger(p.x, p.y)
        mostFingers = maxOf(mostFingers, fingers.size)
        track.clear()
        cancelPress()
        if (fingers.size == 1 && !touchDrawing) {
            cancelPress = timers.after(LONG_PRESS_MS) {
                endTouch()
                note("context menu")
                target.contextMenu(p.x, p.y)
            }
        } else if (fingers.size == 2) {
            cancelPress = timers.after(LONG_PRESS_MS) {
                maybeTap = false
                note("long press")
                target.longPress()
            }
        }
        if (!touchDrawing) return
        if (fingers.size == 1) startDrawing(p, PenButton.TIP, e.time)
        else if (drawing?.tool == Tool.FINGER) {
            drawing = null
            target.penDiscard()
        }
    }

    private fun fingersMove(e: PointerEvent) {
        if (fingers.isEmpty()) return
        val now = e.pointers.filter { it.id in fingers && it.tool == Tool.FINGER }
        if (now.isEmpty()) return
        val d = drawing
        if (d?.tool == Tool.FINGER) {
            now.firstOrNull { it.id == d.id }?.let(::draw)
            for (p in now) fingers[p.id] = Finger(p.x, p.y)
            return
        }
        val farthest = now.maxOf { p -> fingers.getValue(p.id).let { hypot(p.x - it.x, p.y - it.y) } }
        // The page stands still until a finger really moves, so that taps do not shift it
        if (moved < SLOP) {
            if (farthest < SLOP) return
            moved = farthest
            maybeTap = false
            cancelPress()
            // Start from here, without a jump
            for (p in now) fingers[p.id] = Finger(p.x, p.y)
            return
        }
        val old = now.map { fingers.getValue(it.id) }
        val (fromX, fromY) = old.map { it.x }.average() to old.map { it.y }.average()
        val (toX, toY) = now.map { it.x }.average() to now.map { it.y }.average()
        val from = old.map { hypot(it.x - fromX, it.y - fromY) }.average()
        val to = now.map { hypot(it.x - toX, it.y - toY) }.average()
        for (p in now) fingers[p.id] = Finger(p.x, p.y)
        if (fromX != toX || fromY != toY) target.panBy(fromX - toX, fromY - toY)
        if (now.size == 1) {
            track.addLast(doubleArrayOf(toX, toY, e.time))
            if (track.size > 20) track.removeFirst()
        } else if (!blockPinchZoom && from > 1 && to > 1 && abs(to - from) > 1e-6) target.zoomBy(to / from, toX, toY)
    }

    private fun fingerUp(e: PointerEvent, p: Pointer, canceled: Boolean) {
        if (fingers.remove(p.id) == null) return
        cancelPress()
        if (canceled) maybeTap = false
        if (fingers.isEmpty()) {
            if (maybeTap && mostFingers in 2..3 && e.time - touchStart < TAP_MS) {
                note("tap $mostFingers")
                target.tap(mostFingers)
            }
            else if (!canceled) glide(e.time)
            endTouch()
        }
        track.clear()
    }

    private fun endTouch() {
        cancelPress()
        cancelPress = {}
        fingers.clear()
        track.clear()
        mostFingers = 0
        moved = 0.0
        maybeTap = false
    }

    /** The pen wins against fingers. */
    private fun dropTouch() {
        if (drawing?.tool == Tool.FINGER) {
            drawing = null
            target.penDiscard()
        }
        endTouch()
        cancelGlide()
    }

    /** Let the page run on with the speed of the finger. */
    private fun glide(now: Double) {
        val recent = track.filter { now - it[2] <= SPEED_MS }
        if (!inertia || touchDrawing || recent.size < 2) return
        val (first, last) = recent.first() to recent.last()
        val time = last[2] - first[2]
        if (time <= 0) return
        var vx = (first[0] - last[0]) / time
        var vy = (first[1] - last[1]) / time
        var before = now
        fun step(at: Double) {
            val passed = (at - before).coerceIn(0.0, 50.0)
            before = at
            target.panBy(vx * passed, vy * passed)
            val slower = exp(-passed / INERTIA_MS)
            vx *= slower
            vy *= slower
            cancelGlide = if (hypot(vx, vy) > MIN_SPEED) timers.nextFrame(::step) else ({})
        }
        if (hypot(vx, vy) > MIN_SPEED) cancelGlide = timers.nextFrame(::step)
    }

    /** Mouse wheel and touchpad, in dp. */
    fun scroll(dx: Double, dy: Double, x: Double, y: Double, modifiers: Int) {
        cancelGlide()
        if (modifiers and CTRL != 0) target.zoomBy(exp(-dy.coerceIn(-50.0, 50.0) * 0.01), x, y)
        else if (modifiers and SHIFT != 0 && dx == 0.0) target.panBy(dy, 0.0)
        else target.panBy(dx, dy)
    }

    private companion object {
        const val SHIFT = 1
        const val CTRL = 2
        const val ALT = 4
        const val NEUTRAL_PRESSURE = 0.5
        const val ACCIDENT_MS = 150
        const val LONG_PRESS_MS = 500L
        const val TAP_MS = 300
        /** Movement in dp that does not count as one. */
        const val SLOP = 8.0
        /** Fingers are ignored for this long after the pen, because the hand is still resting there. */
        const val PALM_MS = 400
        /** Zoom for each dp of dragging with Alt and Shift, as on desktop. */
        const val DRAG_ZOOM_STEP = 0.005
        /** The speed of a finger is measured over this time before it is lifted. */
        const val SPEED_MS = 80
        /** The speed falls to a third in this time. */
        const val INERTIA_MS = 325.0
        /** Slower than this, in dp per ms, the page stands still. */
        const val MIN_SPEED = 0.05
    }
}
