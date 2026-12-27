package com.rnote.android.ui.overview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.theme.RnoteTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * Pictures of the zoom between the page and its card at 0, 25, 50, 75 and 100 % of the way,
 * opening (the page shrinks into the card) and closing (the card grows back to the page).
 * The percentage is the progress of the animation in the eased time, read from where the
 * flying picture is. Taken from the screen after waitForIdle (uiAutomation.takeScreenshot).
 */
@RunWith(AndroidJUnit4::class)
class OverviewZoomStepsTest {
    @get:Rule
    val rule = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private val tabs = listOf(
        OverviewTab(1, "First note"),
        OverviewTab(2, "Second note"),
        OverviewTab(3, "Third note"),
    )

    /** A page with content: white, lines, a red corner at the top left and a blue one at the bottom right. */
    private fun pagePicture(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(0xFFFFFFFF.toInt())
        val line = Paint().apply { color = 0xFF222222.toInt(); strokeWidth = maxOf(2f, w / 120f) }
        for (i in 0 until 8) canvas.drawLine(0f, h * (i + 1) / 10f, w.toFloat(), h * (i + 1) / 10f, line)
        val corner = Paint()
        corner.color = 0xFFE01B24.toInt()
        canvas.drawRect(0f, 0f, w / 5f, h / 5f, corner)
        corner.color = 0xFF3584E4.toInt()
        canvas.drawRect(w * 4 / 5f, h * 4 / 5f, w.toFloat(), h.toFloat(), corner)
        return bmp
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val bmp = instrumentation.uiAutomation.takeScreenshot()
        File(context.getExternalFilesDir(null), name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun zoomRect(): Rect? = try {
        rule.onNodeWithTag("overview-zoom", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
    } catch (_: AssertionError) {
        null
    }

    private fun progress(z: Rect, from: Rect, to: Rect): Float {
        val dw = to.width - from.width
        val dh = to.height - from.height
        return if (abs(dw) >= abs(dh)) (z.width - from.width) / dw else (z.height - from.height) / dh
    }

    /**
     * Steps the clock frame by frame and takes a picture when the zoom is at [from]→[to]
     * progress 0, 25, 50, 75 and 100 %. [name] is the prefix of the files.
     */
    private fun steps(from: Rect, to: Rect, name: String) {
        val targets = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        var next = 0
        var frames = 0
        while (next < targets.size && frames < 120) {
            rule.mainClock.advanceTimeByFrame()
            frames++
            val z = zoomRect() ?: continue
            val p = progress(z, from, to)
            while (next < targets.size && p >= targets[next] - 0.02f) {
                shot("$name-${(targets[next] * 100).toInt().toString().padStart(2, '0')}.png")
                next++
            }
        }
        // The zoom is over: a last frame so the settled state is there for the caller.
        if (next < targets.size) shot("$name-missing-${next}.png")
    }

    private fun setOverview() {
        rule.setContent {
            RnoteTheme(reducedMotion = false) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TabOverview(
                        tabs = tabs,
                        activeId = 2,
                        pageBounds = Rect(0f, 48f, 1000f, 760f),
                        thumbnail = { _, w, h -> pagePicture(w, h) },
                        onSelect = {},
                        onClose = {},
                        onNewTab = {},
                        onDismiss = {},
                    )
                }
            }
        }
    }

    @Test
    fun zoomStepsOpeningAndClosing() {
        rule.mainClock.autoAdvance = false
        setOverview()
        rule.mainClock.advanceTimeByFrame()
        val d = rule.density.density
        val page = Rect(0f, 48f * d, 1000f * d, 760f * d)
        val card = rule.onNodeWithTag("overview-thumb-2", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        // Opening: the page shrinks into the card of the active tab.
        steps(from = page, to = card, name = "overview-zoom-open")
        // Let the opening finish, then close with the X of the header: the active card grows back.
        rule.mainClock.advanceTimeBy(RnoteMotion.OVERVIEW_MS + 240L)
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithTag("overview-close").performClick()
        steps(from = card, to = page, name = "overview-zoom-close")
        rule.mainClock.advanceTimeBy(RnoteMotion.OVERVIEW_MS + 240L)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }
}
