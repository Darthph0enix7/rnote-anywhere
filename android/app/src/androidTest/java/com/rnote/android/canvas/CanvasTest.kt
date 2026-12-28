package com.rnote.android.canvas

import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.MotionEvent.PointerCoords
import android.view.MotionEvent.PointerProperties
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.MainActivity
import com.rnote.android.startApp
import com.rnote.android.engine.Snapshot
import java.io.File
import kotlin.math.sin
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Input is injected into the system, so that it takes the same way as that of a real pen. */
@RunWith(AndroidJUnit4::class)
class CanvasTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun start() {
        scenario = startApp()
        waitIdle()
    }

    @After
    fun stop() = scenario.close()

    private fun <T> onEditor(work: Editor.() -> T): T {
        var out: Result<T>? = null
        scenario.onActivity { out = runCatching { it.canvas.editor!!.work() } }
        return out!!.getOrThrow()
    }

    private fun waitIdle() {
        val end = SystemClock.uptimeMillis() + 15_000
        SystemClock.sleep(50)
        while (!onEditor { isIdle }) {
            assertTrue("tiles are never done", SystemClock.uptimeMillis() < end)
            SystemClock.sleep(20)
        }
        SystemClock.sleep(100)
    }

    private fun Editor.strokes(): Int {
        val b = engine.documentBounds()
        return engine.strokesIn(b[0], b[1], b[2], b[3]).size - 1
    }

    private fun screenshot(name: String): Bitmap {
        val shot = instrumentation.uiAutomation.takeScreenshot()
        val file = File(instrumentation.targetContext.getExternalFilesDir(null), "$name.png")
        file.outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return shot.copy(Bitmap.Config.ARGB_8888, false)
    }

    private val pen = MotionEvent.TOOL_TYPE_STYLUS
    private val finger = MotionEvent.TOOL_TYPE_FINGER

    private fun send(action: Int, tool: Int, down: Long, vararg points: Pair<Float, Float>, buttons: Int = 0) {
        val properties = Array(points.size) { i -> PointerProperties().apply { id = i; toolType = tool } }
        val coords = Array(points.size) { i ->
            PointerCoords().apply { x = points[i].first; y = points[i].second; pressure = 0.6f; size = 1f }
        }
        val source = if (tool == finger) 0x1002 else 0x5002
        val event = MotionEvent.obtain(
            down, SystemClock.uptimeMillis(), action, points.size, properties, coords, 0, buttons, 1f, 1f, 0, 0, source, 0,
        )
        assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true))
        event.recycle()
    }

    /** A finger contact as wide as a hand, given in dp of the screen. */
    private fun sendPalm(action: Int, down: Long, vararg points: Pair<Float, Float>) {
        val properties = Array(points.size) { i -> PointerProperties().apply { id = i; toolType = finger } }
        val coords = Array(points.size) { i ->
            PointerCoords().apply {
                x = points[i].first; y = points[i].second; pressure = 0.5f
                touchMajor = 500f; touchMinor = 400f; size = 0.5f
            }
        }
        val event = MotionEvent.obtain(
            down, SystemClock.uptimeMillis(), action, points.size, properties, coords, 0, 0, 1f, 1f, 0, 0, 0x1002, 0,
        )
        assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true))
        event.recycle()
    }

    @Test
    fun palmContactsDoNotUndoOrSwitchThePen() {
        wave(700f, 700f)
        waitIdle()
        onEditor { assertEquals(1, strokes()) }
        // Well after the pen: the tool is the brush
        SystemClock.sleep(600)
        // Two palm contacts resting: not a two-finger long press that would switch to the eraser
        var down = SystemClock.uptimeMillis()
        sendPalm(MotionEvent.ACTION_DOWN, down, 900f to 900f)
        sendPalm(MotionEvent.ACTION_POINTER_DOWN or (1 shl 8), down, 900f to 900f, 1150f to 900f)
        SystemClock.sleep(700)
        sendPalm(MotionEvent.ACTION_POINTER_UP or (1 shl 8), down, 900f to 900f, 1150f to 900f)
        sendPalm(MotionEvent.ACTION_UP, down, 900f to 900f)
        SystemClock.sleep(200)
        onEditor { assertEquals("a palm switched the pen", "brush", tool) }
        onEditor { assertEquals("a palm undid the stroke", 1, strokes()) }
        // A quick two-palm tap: not an undo
        SystemClock.sleep(300)
        down = SystemClock.uptimeMillis()
        sendPalm(MotionEvent.ACTION_DOWN, down, 900f to 900f)
        sendPalm(MotionEvent.ACTION_POINTER_DOWN or (1 shl 8), down, 900f to 900f, 1150f to 900f)
        sendPalm(MotionEvent.ACTION_POINTER_UP or (1 shl 8), down, 900f to 900f, 1150f to 900f)
        sendPalm(MotionEvent.ACTION_UP, down, 900f to 900f)
        SystemClock.sleep(300)
        onEditor { assertEquals("a palm tap undid the stroke", 1, strokes()) }
        // Two narrow fingers still undo, as the gesture is set
        SystemClock.sleep(900)
        down = SystemClock.uptimeMillis()
        val two = arrayOf(900f to 900f, 1050f to 900f)
        send(MotionEvent.ACTION_DOWN, finger, down, two[0])
        send(MotionEvent.ACTION_POINTER_DOWN or (1 shl 8), finger, down, *two)
        send(MotionEvent.ACTION_POINTER_UP or (1 shl 8), finger, down, *two)
        send(MotionEvent.ACTION_UP, finger, down, two[0])
        SystemClock.sleep(300)
        onEditor { assertEquals("two fingers no longer undo", 0, strokes()) }
    }

    private fun wave(x: Float, y: Float, steps: Int = 60, buttons: Int = 0, lift: Boolean = true) {
        val down = SystemClock.uptimeMillis()
        fun at(i: Int) = x + i * 12f to y + sin(i / 6f) * 120f
        send(MotionEvent.ACTION_DOWN, pen, down, at(0), buttons = buttons)
        for (i in 1..steps) {
            // The engine smooths by time, so the speed has to be that of a real pen
            SystemClock.sleep(8)
            send(MotionEvent.ACTION_MOVE, pen, down, at(i), buttons = buttons)
        }
        if (lift) send(MotionEvent.ACTION_UP, pen, down, at(steps), buttons = buttons)
    }

    private fun isDark(shot: Bitmap, x: Int, y: Int): Boolean {
        for (dx in -6..6) for (dy in -6..6) if (Color.luminance(shot.getPixel(x + dx, y + dy)) < 0.2f) return true
        return false
    }

    /** How far the ink is from the path of [wave], in pixels, at every fifth point. */
    private fun distances(shot: Bitmap, x: Float, y: Float, steps: Int = 60) = (5 until steps step 5).map { i ->
        val px = (x + i * 12f).toInt()
        val py = (y + sin(i / 6f) * 120f).toInt()
        (0..200).firstOrNull { d ->
            Color.luminance(shot.getPixel(px, py + d)) < 0.3f || Color.luminance(shot.getPixel(px, py - d)) < 0.3f
        } ?: 999
    }

    @Test
    fun largeDocumentIsDrawn() {
        val snapshot = Snapshot.read(instrumentation.context.assets.open("example.rnote").readBytes())
        val start = SystemClock.uptimeMillis()
        onEditor { load(snapshot) }
        waitIdle()
        Log.i("CanvasTest", "drawn after ${SystemClock.uptimeMillis() - start} ms")
        screenshot("example")
        onEditor { zoomTo(0.35) }
        SystemClock.sleep(300)
        waitIdle()
        screenshot("example-small")
    }

    @Test
    fun inkIsVisibleWhileWritingAndAfterwards() {
        wave(700f, 700f, lift = false)
        SystemClock.sleep(100)
        val during = screenshot("ink-live")
        onEditor { assertTrue(busy) }
        send(MotionEvent.ACTION_UP, pen, SystemClock.uptimeMillis(), 1420f to 634f)
        waitIdle()
        val after = screenshot("ink-done")
        assertTrue("after writing", isDark(after, 700, 700))
        assertTrue("while writing", isDark(during, 700, 700))
        val off = distances(after, 700f, 700f)
        Log.i("CanvasTest", "distance from the path while writing ${distances(during, 700f, 700f)}, afterwards $off")
        assertTrue("the ink is off by $off", off.max() <= 15)
        onEditor { assertEquals(1, strokes()) }
    }

    @Test
    fun fingersMoveUndoAndRedo() {
        wave(700f, 700f, steps = 20)
        SystemClock.sleep(500)
        val before = onEditor { viewState.value.y }
        var down = SystemClock.uptimeMillis()
        send(MotionEvent.ACTION_DOWN, finger, down, 900f to 900f)
        for (i in 1..20) send(MotionEvent.ACTION_MOVE, finger, down, 900f to 900f - i * 10)
        send(MotionEvent.ACTION_UP, finger, down, 900f to 700f)
        SystemClock.sleep(100)
        val moved = onEditor { viewState.value.y } - before
        assertTrue("moved by $moved", moved > 50)
        down = SystemClock.uptimeMillis()
        val two = arrayOf(900f to 900f, 1200f to 900f)
        send(MotionEvent.ACTION_DOWN, finger, down, two[0])
        send(MotionEvent.ACTION_POINTER_DOWN or (1 shl 8), finger, down, *two)
        send(MotionEvent.ACTION_POINTER_UP or (1 shl 8), finger, down, *two)
        send(MotionEvent.ACTION_UP, finger, down, two[0])
        onEditor {
            assertEquals(0, strokes())
            redo()
            assertEquals(1, strokes())
        }
    }

    @Test
    fun sideButtonErasesWhileItIsHeld() {
        wave(700f, 700f, steps = 20)
        wave(700f, 700f, steps = 20, buttons = MotionEvent.BUTTON_STYLUS_PRIMARY)
        onEditor { assertEquals(0, strokes()) }
        wave(700f, 700f, steps = 20)
        onEditor { assertEquals(1, strokes()) }
    }

    @Test
    fun highlighterLiesBelowInk() {
        wave(700f, 700f)
        val style = Regex("""("brush_config":\{"builder_type":"\w+","style":)"\w+"""")
        val color = Regex(""""stroke_color":\{[^}]*\}""")
        onEditor {
            config = config.replace(style, "$1\"marker\"").replace(color, """"stroke_color":{"r":1.0,"g":0.9,"b":0.0,"a":1.0}""")
        }
        assertTrue(onEditor { config }.contains("\"style\":\"marker\""))
        val down = SystemClock.uptimeMillis()
        send(MotionEvent.ACTION_DOWN, pen, down, 650f to 700f)
        for (i in 1..40) send(MotionEvent.ACTION_MOVE, pen, down, 650f + i * 20 to 700f)
        SystemClock.sleep(100)
        val during = screenshot("marker-live")
        send(MotionEvent.ACTION_UP, pen, down, 1450f to 700f)
        waitIdle()
        val after = screenshot("marker-done")
        onEditor { assertEquals(2, strokes()) }
        // Where the wave crosses the marker, the black ink is on top
        val crossing = 700 + (6 * Math.PI * 12).toInt()
        for ((name, shot) in listOf("while drawing" to during, "afterwards" to after)) {
            assertTrue("ink above the marker $name", isDark(shot, crossing, 700))
            assertTrue("marker $name", Color.blue(shot.getPixel(crossing + 60, 700)) < 60)
        }
    }

    @Test
    fun textComesFromTheKeyboard() {
        onEditor { setTool("typewriter") }
        val down = SystemClock.uptimeMillis()
        send(MotionEvent.ACTION_DOWN, pen, down, 900f to 600f)
        send(MotionEvent.ACTION_UP, pen, down, 900f to 600f)
        onEditor { assertTrue(typing) }
        scenario.onActivity {
            val connection = it.canvas.onCreateInputConnection(EditorInfo())!!
            connection.setComposingText("Hell", 1)
            connection.commitText("Hello", 1)
            connection.commitText(" wrld", 1)
            connection.deleteSurroundingText(3, 0)
            connection.commitText("orld", 1)
        }
        waitIdle()
        screenshot("text")
        val text = onEditor { selectAll(); engine.selectionForExport()!! }
        assertTrue(text, text.contains("Hello world"))
    }
}
