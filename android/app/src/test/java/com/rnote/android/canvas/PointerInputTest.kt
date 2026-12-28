package com.rnote.android.canvas

import kotlin.math.exp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PointerInputTest {
    private val calls = ArrayList<String>()
    private val buttons = ArrayList<PenButton>()
    private val pressures = ArrayList<Double>()
    private var panned = 0.0
    private var zoomed = 1.0
    private var time = 10_000.0

    private val timers = object : Timers {
        val waiting = ArrayList<Pair<Double, () -> Unit>>()
        var frame: ((Double) -> Unit)? = null
        override fun after(ms: Long, run: () -> Unit): () -> Unit {
            val entry = (time + ms) to run
            waiting += entry
            return { waiting -= entry }
        }
        override fun nextFrame(run: (Double) -> Unit): () -> Unit {
            frame = run
            return { frame = null }
        }
    }

    private val input = PointerInput(object : InputTarget {
        override fun penDown(button: PenButton, sample: DoubleArray): Boolean {
            calls += "down"; buttons += button; pressures += sample[2]
            return true
        }
        override fun penMove(samples: DoubleArray) { calls += "move"; for (i in 2 until samples.size step 4) pressures += samples[i] }
        override fun penUp(sample: DoubleArray) { calls += "up"; pressures += sample[2] }
        override fun penDiscard() { calls += "discard" }
        override fun penHover(eraserEnd: Boolean, sample: DoubleArray) { calls += if (eraserEnd) "hover eraser" else "hover" }
        override fun penLeave() { calls += "leave" }
        override fun setModifiers(bits: Int) { calls += "keys $bits" }
        override fun longPress() { calls += "long press" }
        override fun contextMenu(x: Double, y: Double) { calls += "menu" }
        override fun tap(fingers: Int) { calls += "tap $fingers" }
        override fun panBy(dx: Double, dy: Double) { panned += dx; if (calls.lastOrNull() != "pan") calls += "pan" }
        override fun zoomBy(factor: Double, x: Double, y: Double) { zoomed *= factor; if (calls.lastOrNull() != "zoom") calls += "zoom" }
    }, timers)

    private fun wait(ms: Int) {
        time += ms
        for (entry in timers.waiting.filter { it.first <= time }) { timers.waiting -= entry; entry.second() }
    }

    private fun pen(action: Action, x: Double, pressure: Double = 0.6, tool: Tool = Tool.PEN, first: Boolean = false, second: Boolean = false,
                    middle: Boolean = false, keys: Int = 0, canceled: Boolean = false) {
        time += 10
        val p = Pointer(0, tool, doubleArrayOf(x, 0.0, pressure, time))
        input.handle(PointerEvent(action, time, listOf(p), 0, first, second, middle, keys, canceled))
    }

    /** Fingers at these positions; [changed] is the one that goes down or up. */
    private fun touch(action: Action, vararg x: Double, changed: Int = x.size - 1, canceled: Boolean = false) {
        time += 10
        input.handle(PointerEvent(action, time, x.mapIndexed { i, v -> Pointer(i, Tool.FINGER, doubleArrayOf(v, 0.0, 0.5, time)) }, changed, canceled = canceled))
    }

    @Test
    fun penDrawsAndKeepsItsPressure() {
        pen(Action.DOWN, 0.0)
        pen(Action.MOVE, 10.0, 0.8)
        pen(Action.MOVE, 20.0, 0.0)
        pen(Action.UP, 20.0, 0.0)
        assertEquals(listOf("down", "move", "move", "up"), calls)
        assertEquals(listOf(0.6, 0.8, 0.8, 0.8), pressures)
    }

    @Test
    fun allSamplesBetweenTwoFramesArrive() {
        pen(Action.DOWN, 0.0)
        val samples = doubleArrayOf(1.0, 0.0, 0.1, 1.0, 2.0, 0.0, 0.0, 2.0, 3.0, 0.0, 0.3, 3.0)
        input.handle(PointerEvent(Action.MOVE, time, listOf(Pointer(0, Tool.PEN, samples))))
        assertEquals(listOf(0.6, 0.1, 0.1, 0.3), pressures)
    }

    @Test
    fun buttonsAreToldApart() {
        pen(Action.DOWN, 0.0, first = true); pen(Action.UP, 0.0)
        pen(Action.DOWN, 0.0, second = true); pen(Action.UP, 0.0)
        pen(Action.DOWN, 0.0, tool = Tool.ERASER); pen(Action.UP, 0.0, tool = Tool.ERASER)
        pen(Action.DOWN, 0.0, tool = Tool.MOUSE, second = true); pen(Action.UP, 0.0, tool = Tool.MOUSE)
        pen(Action.DOWN, 0.0); pen(Action.UP, 0.0)
        assertEquals(listOf(PenButton.SIDE, PenButton.SECOND_SIDE, PenButton.ERASER_END, PenButton.RIGHT_MOUSE, PenButton.TIP), buttons)
    }

    @Test
    fun theEraserEndCanBeUsedLikeTheTip() {
        input.eraserEndErases = false
        pen(Action.HOVER, 0.0, tool = Tool.ERASER)
        pen(Action.DOWN, 0.0, tool = Tool.ERASER); pen(Action.UP, 0.0, tool = Tool.ERASER)
        assertEquals(listOf(PenButton.TIP), buttons)
        assertEquals(listOf("hover", "down", "up"), calls)
    }

    @Test
    fun secondButtonCanMoveThePage() {
        input.secondButtonMovesPage = true
        pen(Action.HOVER, 0.0, second = true)
        pen(Action.HOVER, 10.0, second = true)
        pen(Action.DOWN, 10.0, second = true)
        pen(Action.MOVE, 30.0, second = true)
        pen(Action.UP, 30.0)
        assertEquals(listOf("pan"), calls)
        assertEquals(-30.0, panned, 1e-9)
    }

    @Test
    fun secondButtonInAStrokeStartsItsOwn() {
        pen(Action.DOWN, 0.0)
        pen(Action.MOVE, 1.0, second = true)
        assertEquals("a short touch before it is an accident", listOf("down", "discard", "down"), calls)
        pen(Action.MOVE, 2.0, second = true)
        assertEquals("move", calls.last())
        assertEquals(PenButton.SECOND_SIDE, buttons.last())
    }

    @Test
    fun lostEndOfAStrokeIsRepaired() {
        pen(Action.DOWN, 0.0)
        pen(Action.DOWN, 50.0)
        assertEquals(listOf("down", "up", "down"), calls)
    }

    @Test
    fun canceledPenStrokeIsKeptAndCanceledTouchIsNot() {
        pen(Action.DOWN, 0.0)
        pen(Action.CANCEL, 0.0)
        assertEquals(listOf("down", "up"), calls)
        calls.clear()
        wait(1000)
        input.touchDrawing = true
        touch(Action.DOWN, 0.0)
        touch(Action.MOVE, 30.0)
        touch(Action.UP, 30.0, canceled = true)
        assertEquals(listOf("down", "move", "discard"), calls)
    }

    /** A palm beside or instead of fingers makes no gesture. */
    @Test
    fun palmContactsDoNotMakeGestures() {
        fun palmEvent(action: Action, vararg pointers: Pointer, changed: Int = 0) {
            time += 10
            input.handle(PointerEvent(action, time, pointers.toList(), changed))
        }
        fun palm(id: Int, x: Double) = Pointer(id, Tool.FINGER, doubleArrayOf(x, 0.0, 0.5, time + 10), palm = true)
        fun finger(id: Int, x: Double) = Pointer(id, Tool.FINGER, doubleArrayOf(x, 0.0, 0.5, time + 10))
        // Two palm contacts resting: no two-finger long press
        palmEvent(Action.DOWN, palm(0, 200.0))
        palmEvent(Action.DOWN, palm(0, 200.0), palm(1, 300.0), changed = 1)
        wait(700)
        palmEvent(Action.UP, palm(0, 200.0), palm(1, 300.0), changed = 1)
        palmEvent(Action.UP, palm(0, 200.0))
        assertEquals(emptyList<String>(), calls)
        // A palm beside one finger is still one finger: no two-finger tap
        palmEvent(Action.DOWN, finger(0, 0.0))
        palmEvent(Action.DOWN, finger(0, 0.0), palm(1, 300.0), changed = 1)
        palmEvent(Action.UP, finger(0, 0.0))
        assertEquals(emptyList<String>(), calls)
        // Two fingers still tap
        tap(2)
        assertEquals(listOf("tap 2"), calls)
    }

    /** Compose reports a cancel without saying that it was the pen. */
    @Test
    fun aCancelThatLooksLikeAFingerKeepsThePenStroke() {
        pen(Action.DOWN, 0.0)
        pen(Action.MOVE, 10.0)
        touch(Action.CANCEL, 0.0)
        assertEquals(listOf("down", "move", "up"), calls)
        calls.clear()
        pen(Action.DOWN, 20.0)
        pen(Action.UP, 20.0)
        assertEquals(listOf("down", "up"), calls)
    }

    @Test
    fun palmIsIgnoredAroundThePen() {
        pen(Action.HOVER, 0.0)
        touch(Action.DOWN, 50.0)
        touch(Action.MOVE, 90.0)
        pen(Action.DOWN, 0.0)
        touch(Action.DOWN, 50.0)
        touch(Action.MOVE, 90.0)
        pen(Action.UP, 0.0)
        touch(Action.DOWN, 50.0)
        touch(Action.MOVE, 90.0)
        touch(Action.MOVE, 120.0)
        touch(Action.UP, 120.0)
        assertEquals(listOf("hover", "down", "up"), calls)
    }

    @Test
    fun penEndsWhatThePalmStarted() {
        input.touchDrawing = true
        touch(Action.DOWN, 0.0)
        touch(Action.MOVE, 20.0)
        pen(Action.HOVER, 100.0)
        touch(Action.MOVE, 40.0)
        touch(Action.UP, 40.0)
        assertEquals(listOf("down", "move", "discard", "hover"), calls)
    }

    @Test
    fun oneFingerMovesWithoutAJump() {
        touch(Action.DOWN, 0.0)
        touch(Action.MOVE, 5.0)
        assertEquals(emptyList<String>(), calls)
        touch(Action.MOVE, 12.0)
        touch(Action.MOVE, 22.0)
        assertEquals(-10.0, panned, 1e-9)
    }

    @Test
    fun twoFingersMoveAndZoom() {
        touch(Action.DOWN, 0.0)
        touch(Action.DOWN, 0.0, 100.0)
        touch(Action.MOVE, 0.0, 110.0)
        touch(Action.MOVE, 0.0, 220.0)
        assertEquals(-55.0, panned, 1e-9)
        assertEquals(2.0, zoomed, 1e-9)
        input.blockPinchZoom = true
        touch(Action.MOVE, 0.0, 440.0)
        assertEquals(2.0, zoomed, 1e-9)
        // The remaining finger goes on without a jump
        panned = 0.0
        touch(Action.UP, 0.0, 440.0)
        touch(Action.MOVE, 1.0)
        assertEquals(-1.0, panned, 1e-9)
    }

    @Test
    fun secondFingerTurnsDrawingIntoAGesture() {
        input.touchDrawing = true
        touch(Action.DOWN, 0.0)
        touch(Action.MOVE, 10.0)
        touch(Action.DOWN, 10.0, 100.0)
        touch(Action.MOVE, 10.0, 120.0)
        touch(Action.MOVE, 10.0, 160.0)
        assertEquals(listOf("down", "move", "discard", "pan", "zoom"), calls)
    }

    private fun tap(fingers: Int, shift: Double = 0.0, wait: Int = 0, canceled: Boolean = false) {
        val at = DoubleArray(fingers) { it * 100.0 }
        for (n in 1..fingers) touch(Action.DOWN, *at.copyOf(n))
        touch(Action.MOVE, *DoubleArray(fingers) { at[it] + shift })
        wait(wait)
        for (n in fingers downTo 1) touch(Action.UP, *at.copyOf(n), canceled = canceled)
    }

    @Test
    fun tapsWithTwoAndThreeFingers() {
        tap(2, shift = 3.0)
        tap(3)
        assertEquals(listOf("tap 2", "tap 3"), calls)
        calls.clear()
        tap(1)
        tap(4)
        tap(2, shift = 20.0)
        tap(2, canceled = true)
        tap(2, wait = 400)
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun restingFingers() {
        touch(Action.DOWN, 0.0)
        wait(600)
        touch(Action.MOVE, 50.0)
        touch(Action.UP, 50.0)
        assertEquals(listOf("menu"), calls)
        calls.clear()
        tap(2, wait = 600)
        assertEquals(listOf("long press"), calls)
    }

    @Test
    fun pageGlidesAndStopsOnTouch() {
        fun push() { touch(Action.DOWN, 0.0); for (i in 1..6) touch(Action.MOVE, i * 20.0); touch(Action.UP, 120.0) }
        push()
        val before = panned
        var frames = 0
        while (timers.frame != null && frames++ < 1000) { time += 16; timers.frame!!.also { timers.frame = null }(time) }
        assertTrue("$panned", panned < before - 100 && frames < 300)
        push()
        touch(Action.DOWN, 0.0)
        assertEquals(null, timers.frame)
        touch(Action.UP, 0.0)
        input.inertia = false
        push()
        assertEquals(null, timers.frame)
    }

    @Test
    fun altMovesAndZooms() {
        pen(Action.DOWN, 0.0, keys = 4)
        pen(Action.MOVE, 10.0, keys = 4)
        pen(Action.UP, 10.0, keys = 0)
        assertEquals(listOf("keys 4", "pan", "keys 0"), calls)
        input.scroll(0.0, -10.0, 5.0, 5.0, 2)
        assertEquals(exp(0.1), zoomed, 1e-9)
    }

    @Test
    fun resetDropsTheStroke() {
        pen(Action.DOWN, 0.0)
        input.reset()
        pen(Action.MOVE, 10.0)
        pen(Action.UP, 10.0)
        assertEquals(listOf("down", "discard"), calls)
        assertTrue(input.logText.contains("-> TIP"))
    }
}
