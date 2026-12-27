package com.rnote.android.app

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.MotionEvent.PointerCoords
import android.view.MotionEvent.PointerProperties
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.MainActivity
import com.rnote.android.startApp
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The whole app, used with a pen and keys that the system delivers. Without a Compose rule, because that would control the frames of the app. */
@RunWith(AndroidJUnit4::class)
class AppWindowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var scenario: ActivityScenario<MainActivity>? = null

    @After
    fun stop() {
        scenario?.close()
    }

    private fun <T> onApp(work: MainActivity.() -> T): T {
        var out: Result<T>? = null
        scenario!!.onActivity { out = runCatching { it.work() } }
        return out!!.getOrThrow()
    }

    private fun until(what: String, check: MainActivity.() -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10_000
        while (!onApp(check)) {
            assertTrue("Never happened: $what", SystemClock.uptimeMillis() < end)
            SystemClock.sleep(30)
        }
    }

    private fun shot(name: String) {
        SystemClock.sleep(800)
        val file = File(instrumentation.targetContext.getExternalFilesDir(null), "app-$name.png")
        file.outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A line of the pen. The positions are parts of the drawing area. */
    private fun line(x0: Float, y0: Float, x1: Float, y1: Float) {
        val (at, size) = onApp { IntArray(2).also(canvas::getLocationOnScreen) to (canvas.width to canvas.height) }
        val down = SystemClock.uptimeMillis()
        for (i in 0..30) {
            val t = i / 30f
            val point = PointerCoords().apply {
                x = at[0] + size.first * (x0 + (x1 - x0) * t)
                y = at[1] + size.second * (y0 + (y1 - y0) * t)
                pressure = 0.6f
            }
            val action = when (i) { 0 -> MotionEvent.ACTION_DOWN; 30 -> MotionEvent.ACTION_UP; else -> MotionEvent.ACTION_MOVE }
            val event = MotionEvent.obtain(
                down, SystemClock.uptimeMillis(), action, 1, arrayOf(PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }),
                arrayOf(point), 0, 0, 1f, 1f, 0, 0, 0x5002, 0,
            )
            assertTrue("event $i at ${point.x}, ${point.y} was refused", instrumentation.uiAutomation.injectInputEvent(event, true))
            event.recycle()
            SystemClock.sleep(8)
        }
    }

    private fun ctrl(code: Int) {
        val now = SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            instrumentation.sendKeySync(KeyEvent(now, now, action, code, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON))
        }
    }

    @Test
    fun penDrawsOnThePageButNotThroughTheBars() {
        scenario = startApp("{}")
        until("the workspaces are there") { model.sidebar != null }
        shot("start")
        line(0.3f, 0.4f, 0.7f, 0.5f)
        until("the note has a stroke") { model.notes.active!!.unsaved && canvas.editor!!.state.value.canUndo }
        shot("drawn")
        ctrl(KeyEvent.KEYCODE_Z)
        until("undone") { !canvas.editor!!.state.value.canUndo }
        line(0.46f, 0.965f, 0.54f, 0.965f)
        SystemClock.sleep(300)
        assertEquals(false, onApp { canvas.editor!!.state.value.canUndo })
    }

    @Test
    fun theOverviewShowsAllNotesAndLeavesAgain() {
        scenario = startApp("{}")
        line(0.3f, 0.4f, 0.7f, 0.5f)
        onApp { model.notes.add() }
        onApp { model.overview = true }
        shot("overview")
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        until("the overview is gone") { !model.overview }
        assertEquals(2, onApp { model.notes.list.size })
    }

    @Test
    fun settingsAndDialogsAreShown() {
        scenario = startApp("""{"sidebar":true,"sidebar_page":"settings","theme":"dark"}""")
        shot("settings-dark")
        for ((name, dialog) in listOf("about" to AppDialog.About, "shortcuts" to AppDialog.Shortcuts, "save" to AppDialog.Save(onApp { model.notes.active!! }))) {
            onApp { model.dialog = dialog }
            shot(name)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            until("$name is closed") { model.dialog == null }
        }
    }
}
