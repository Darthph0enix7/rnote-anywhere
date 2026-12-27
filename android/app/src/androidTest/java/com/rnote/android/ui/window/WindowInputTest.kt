package com.rnote.android.ui.window

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import com.rnote.android.ui.theme.RnoteTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.ui.components.RnoteToast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Touches that land on what floats over the page must not reach the page below. */
@RunWith(AndroidJUnit4::class)
class WindowInputTest {
    @get:Rule
    val rule = createComposeRule()

    /** A touch at a point of the canvas slot (window pixels relative to the stage). */
    private fun tapStage(x: Float, y: Float) {
        val stage = rule.onNodeWithTag("stage-wrap").getUnclippedBoundsInRoot()
        val d = rule.density.density
        rule.onNodeWithTag("canvas").performTouchInput { click(Offset(x - stage.left.value * d, y - stage.top.value * d)) }
    }

    /** A touch at a point of the window. */
    private fun tapWindow(x: Float, y: Float) {
        rule.onNodeWithTag("window").performTouchInput { click(Offset(x, y)) }
    }

    @Test
    fun gapsOfTheColorBarDoNotDraw() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(), calls, spy)
        rule.onNodeWithTag("colorbar").assertIsDisplayed()
        val bar = rule.onNodeWithTag("colorbar").getUnclippedBoundsInRoot()
        val stroke = rule.onNodeWithTag("pad-stroke").getUnclippedBoundsInRoot()
        val fill = rule.onNodeWithTag("pad-fill").getUnclippedBoundsInRoot()
        val d = rule.density.density
        val gap = (stroke.right.value + fill.left.value) / 2f * d
        val cx = (bar.left.value + bar.right.value) / 2f * d
        val cy = (stroke.top.value + stroke.bottom.value) / 2f * d
        tapStage(cx, cy)
        assertTrue("sanity: a tap on a pad keeps the box", spy.pointerEvents == 0)
        tapStage(gap, cy)
        assertEquals("a gap between the pads let the touch through", 0, spy.pointerEvents)
        tapStage(cx, bar.bottom.value * d - 1f)
        assertEquals("the padding of the colour bar let the touch through", 0, spy.pointerEvents)
        tapStage(bar.left.value * d + 1f, cy)
        assertEquals("the left padding of the colour bar let the touch through", 0, spy.pointerEvents)
    }

    @Test
    fun gapsOfTheToolbarDoNotDraw() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(), calls, spy)
        val bar = rule.onNodeWithTag("toolbar").getUnclippedBoundsInRoot()
        val brush = rule.onNodeWithTag("tool-brush").getUnclippedBoundsInRoot()
        val shaper = rule.onNodeWithTag("tool-shaper").getUnclippedBoundsInRoot()
        val d = rule.density.density
        val gap = (brush.right.value + shaper.left.value) / 2f * d
        val cy = (bar.top.value + bar.bottom.value) / 2f * d
        tapStage(gap, cy)
        assertEquals("a gap between two tool buttons let the touch through", 0, spy.pointerEvents)
        tapStage(gap, bar.bottom.value * d - 1f)
        assertEquals("the padding of the tool bar let the touch through", 0, spy.pointerEvents)
        tapStage(gap, bar.top.value * d + 1f)
        assertEquals("the padding of the tool bar let the touch through", 0, spy.pointerEvents)
    }

    @Test
    fun settingsBarKeepsItsTouches() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(), calls, spy)
        val bar = rule.onNodeWithTag("settings-bar").getUnclippedBoundsInRoot()
        val d = rule.density.density
        val base = spy.pointerEvents
        tapStage(bar.right.value * d - 3f, bar.bottom.value * d - 3f)
        assertEquals("a touch on the settings bar reached the canvas", base, spy.pointerEvents)
    }

    @Test
    fun theCanvasStillDrawsOutsideTheBars() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(), calls, spy)
        val stage = rule.onNodeWithTag("stage-wrap").getUnclippedBoundsInRoot()
        val d = rule.density.density
        tapStage((stage.left.value + stage.right.value) / 2f * d, (stage.top.value + stage.bottom.value) / 2f * d)
        assertTrue("the canvas slot did not see a touch on the page", spy.pointerEvents > 0)
    }

    @Test
    fun theToastKeepsItsTouches() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(toasts = listOf(RnoteToast(1, "Saved the note"))), calls, spy)
        val toast = rule.onNodeWithTag("toast").getUnclippedBoundsInRoot()
        val d = rule.density.density
        tapStage((toast.left.value + toast.right.value) / 2f * d, (toast.top.value + toast.bottom.value) / 2f * d)
        assertEquals("a touch on the toast reached the canvas", 0, spy.pointerEvents)
    }

    @Test
    fun shadeReadsTheCloseCallbackOfTheLatestComposition() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        var latest: RnoteWindowState? = null
        calls.state = windowState(sidebar = true)
        rule.setContent {
            val s = calls.state ?: return@setContent
            val version = s.subtitle
            RnoteTheme {
                Box(Modifier.width(900.dp)) {
                    RnoteWindow(
                        state = s,
                        callbacks = RnoteWindowCallbacks(onSidebarClose = { calls.list += "close:$version" }),
                        canvas = { m -> Box(m) },
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("shade").assertExists()
        calls.state = calls.state!!.copy(subtitle = "second")
        rule.waitForIdle()
        calls.list.clear()
        rule.onNodeWithTag("shade").performTouchInput { click(center) }
        assertEquals(listOf("close:second"), calls.list)
    }

    @Test
    fun shadeBlocksThePageWhileOpen() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(sidebar = true), calls, spy, widthDp = 900)
        val side = rule.onNodeWithTag("sidebar").getUnclippedBoundsInRoot()
        val d = rule.density.density
        tapWindow((side.right.value + 40f) * d, 400f * d)
        assertEquals("a touch on the shade reached the page below it", 0, spy.pointerEvents)
        assertTrue(calls.list.contains("sidebarClose"))
    }

    @Test
    fun shadeThatSlidesOutBlocksNothing() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(sidebar = true), calls, spy, widthDp = 900)
        val shade = rule.onNodeWithTag("shade").getUnclippedBoundsInRoot()
        val d = rule.density.density
        calls.state = calls.state!!.copy(sidebar = false)
        rule.waitForIdle()
        val base = spy.pointerEvents
        // A touch where the shade still fades out goes to the page.
        tapWindow((shade.right.value - 40f) * d, 400f * d)
        assertTrue("the shade that slides out blocked the page", spy.pointerEvents > base)
        rule.onNodeWithTag("shade").assertDoesNotExist()
    }

    @Test
    fun touchInAnEmptyPlaceOfTheSidebarOverThePageKeepsItOpen() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(sidebar = true), calls, spy, widthDp = 900)
        val side = rule.onNodeWithTag("sidebar").getUnclippedBoundsInRoot()
        val d = rule.density.density
        // The page content is short, so the lower part of the sidebar is empty.
        tapWindow((side.left.value + side.right.value) / 2f * d, (side.bottom.value - 30f) * d)
        assertTrue("a touch on an empty place of the sidebar closed it: ${calls.list}", "sidebarClose" !in calls.list)
        assertEquals("the sidebar let the touch through to the page", 0, spy.pointerEvents)
        // The shade beside the sidebar still closes it.
        tapWindow((side.right.value + 20f) * d, 300f * d)
        assertTrue("a touch on the shade did not close the sidebar: ${calls.list}", "sidebarClose" in calls.list)
    }
}
