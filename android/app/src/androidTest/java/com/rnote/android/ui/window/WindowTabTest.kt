package com.rnote.android.ui.window

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Order, drag and closing of the tab row. */
@RunWith(AndroidJUnit4::class)
class WindowTabTest {
    @get:Rule
    val rule = createComposeRule()

    private fun tabs(vararg ids: Long) = ids.map { id -> WindowTab(id, "Note $id") }

    /**
     * A finger drag inside the tab row in small steps: down, a long press
     * (380 ms in the window), then the moves. The start is on the title, away
     * from the buttons.
     */
    private fun dragTab(id: Long, dx: Float, steps: Int = 40) {
        val bar = rule.onNodeWithTag("tabbar").getUnclippedBoundsInRoot()
        val tab = rule.onNodeWithTag("tab-$id").getUnclippedBoundsInRoot()
        val d = rule.density.density
        // Coordinates at the tabbar node (not the window): y in the middle of the bar.
        val y = (bar.bottom.value - bar.top.value) / 2f * d
        val x = (tab.left.value - bar.left.value) * d + 24f
        // The finger rests on the tab first: the window starts a drag after 380 ms without moving.
        rule.onNodeWithTag("tabbar").performTouchInput { down(0, Offset(x, y)) }
        rule.mainClock.advanceTimeBy(420)
        rule.onNodeWithTag("tabbar").performTouchInput {
            for (i in 1..steps) moveTo(0, Offset(x + dx * i / steps, y))
            up(0)
        }
        rule.waitForIdle()
    }

    @Test
    fun dbgPrint() {
        println("TabDbg hello from test")
        rule.showWindow(windowState(tabs = tabs(1, 2, 3)), WindowCalls(), CanvasSpy(), motion = false)
        println("TabDbg after show")
        rule.waitForIdle()
    }

    @Test
    fun shownOrderFollowsTheOrderOfTheTabs() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(tabs = tabs(1, 2, 3)), calls, spy, motion = false)
        calls.state = calls.state!!.copy(tabs = tabs(3, 1, 2))
        rule.waitForIdle()
        val a = rule.onNodeWithTag("tab-3").getUnclippedBoundsInRoot()
        val b = rule.onNodeWithTag("tab-1").getUnclippedBoundsInRoot()
        val c = rule.onNodeWithTag("tab-2").getUnclippedBoundsInRoot()
        assertTrue("tab 3 is left of tab 1 after a reorder", a.left < b.left)
        assertTrue("tab 1 is left of tab 2 after a reorder", b.left < c.left)
    }

    @Test
    fun dragToTheEndInManySmallStepsToTheRight() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(tabs = tabs(1, 2, 3)), calls, spy, motion = false)
        val bar = rule.onNodeWithTag("tabbar").getUnclippedBoundsInRoot()
        val d = rule.density.density
        val w = (bar.right.value - bar.left.value) / 3f * d
        dragTab(1, 2.6f * w, 60)
        assertEquals(listOf("moveTab:1:2"), calls.list)
    }

    @Test
    fun dragToTheStartInManySmallStepsToTheLeft() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(tabs = tabs(1, 2, 3)), calls, spy, motion = false)
        val bar = rule.onNodeWithTag("tabbar").getUnclippedBoundsInRoot()
        val d = rule.density.density
        val w = (bar.right.value - bar.left.value) / 3f * d
        dragTab(3, -2.6f * w, 60)
        assertEquals(listOf("moveTab:3:0"), calls.list)
    }

    @Test
    fun dragToTheNextPlaceOnly() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(tabs = tabs(1, 2, 3)), calls, spy, motion = false)
        val bar = rule.onNodeWithTag("tabbar").getUnclippedBoundsInRoot()
        val d = rule.density.density
        val w = (bar.right.value - bar.left.value) / 3f * d
        // Past the middle of the second tab.
        dragTab(1, 1.6f * w, 50)
        assertEquals(listOf("moveTab:1:1"), calls.list)
    }

    @Test
    fun dragInAScrolledBarUsesTheScrolledPositions() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(tabs = tabs(1, 2, 3, 4, 5, 6, 7, 8)), calls, spy, motion = false)
        rule.onNodeWithTag("tabbar").performTouchInput {
            // A quick finger swipe scrolls the bar sideways.
            swipe(Offset(right - 20f, centerY), Offset(left + 20f, centerY), 200)
        }
        rule.waitForIdle()
        val bar = rule.onNodeWithTag("tabbar").getUnclippedBoundsInRoot()
        val d = rule.density.density
        val last = rule.onNodeWithTag("tab-8").getUnclippedBoundsInRoot()
        assertTrue("the row scrolled: 8 at ${last.left}", last.right.value * d <= bar.right.value * d + 1f)
        // The tabs are 160 dp wide here (1280 / 8): each place is one pitch (tab + gap).
        val pitch = (rule.onNodeWithTag("tab-2").getUnclippedBoundsInRoot().left.value - rule.onNodeWithTag("tab-1").getUnclippedBoundsInRoot().left.value) * d
        dragTab(8, -2.5f * pitch, 60)
        assertEquals(listOf("moveTab:8:5"), calls.list)
    }

    @Test
    fun aPressOnCloseDoesNotStartADrag() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(tabs = tabs(1, 2, 3)), calls, spy, motion = false)
        val close = rule.onNodeWithTag("tab-close-1").getUnclippedBoundsInRoot()
        val d = rule.density.density
        val x = (close.left.value + close.right.value) / 2f * d
        val y = (close.top.value + close.bottom.value) / 2f * d
        rule.onNodeWithTag("tabbar").performTouchInput {
            down(0, Offset(x, y))
            moveTo(0, Offset(x + 20f, y))
            for (i in 1..30) moveTo(0, Offset(x + 20f + 20f * i, y))
            up(0)
        }
        rule.waitForIdle()
        assertTrue("a drag started on the close button: ${calls.list}", calls.list.none { it.startsWith("moveTab") })
    }

    @Test
    fun aPressOnTheMenuDoesNotStartADrag() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(tabs = tabs(1, 2, 3)), calls, spy, motion = false)
        val menu = rule.onNodeWithTag("tab-menu-1").getUnclippedBoundsInRoot()
        val d = rule.density.density
        val x = (menu.left.value + menu.right.value) / 2f * d
        val y = (menu.top.value + menu.bottom.value) / 2f * d
        rule.onNodeWithTag("tabbar").performTouchInput {
            down(0, Offset(x, y))
            moveTo(0, Offset(x + 20f, y))
            for (i in 1..30) moveTo(0, Offset(x + 20f + 20f * i, y))
            up(0)
        }
        rule.waitForIdle()
        assertTrue("a drag started on the menu button: ${calls.list}", calls.list.none { it.startsWith("moveTab") })
    }

    @Test
    fun aCancelledDragDoesNotReorder() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(tabs = tabs(1, 2, 3)), calls, spy, motion = false)
        val bar = rule.onNodeWithTag("tabbar").getUnclippedBoundsInRoot()
        val d = rule.density.density
        val w = (bar.right.value - bar.left.value) / 3f * d
        rule.onNodeWithTag("tabbar").performTouchInput {
            val y = 50f * d
            val x = 40f * d
            down(0, Offset(x, y))
            moveTo(0, Offset(x + 20f, y))
            for (i in 1..20) moveTo(0, Offset(x + w * 1.5f * i / 20f, y))
            cancel()
        }
        rule.waitForIdle()
        assertTrue("a cancelled drag reordered the tabs: ${calls.list}", calls.list.none { it.startsWith("moveTab") })
    }

    @Test
    fun closingTheDraggedTabEndsTheDrag() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(tabs = tabs(1, 2, 3)), calls, spy, motion = false)
        val bar = rule.onNodeWithTag("tabbar").getUnclippedBoundsInRoot()
        val d = rule.density.density
        val w = (bar.right.value - bar.left.value) / 3f * d
        rule.onNodeWithTag("tabbar").performTouchInput {
            val y = 50f * d
            val x = 40f * d
            down(0, Offset(x, y))
            moveTo(0, Offset(x + 20f, y))
            for (i in 1..10) moveTo(0, Offset(x + w * i / 10f, y))
        }
        // The dragged tab disappears while the pointer is still down.
        calls.state = calls.state!!.copy(tabs = tabs(2, 3))
        rule.waitForIdle()
        rule.onNodeWithTag("tabbar").performTouchInput {
            for (i in 1..10) moveTo(0, Offset(40f * d + w * 1.5f + w * i / 10f, 50f * d))
            up(0)
        }
        rule.waitForIdle()
        assertTrue("the drag continued after its tab was closed: ${calls.list}", calls.list.none { it.startsWith("moveTab") })
    }

    @Test
    fun aClosedTabAlwaysGoesAwayWithAnimationsOn() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(tabs = tabs(1, 2, 3, 4, 5)), calls, spy, motion = true)
        rule.waitForIdle()
        calls.state = calls.state!!.copy(tabs = tabs(1))
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1500)
        rule.waitForIdle()
        rule.onNodeWithTag("tab-2").assertDoesNotExist()
        rule.onNodeWithTag("tab-3").assertDoesNotExist()
        rule.onNodeWithTag("tab-4").assertDoesNotExist()
        rule.onNodeWithTag("tab-5").assertDoesNotExist()
        rule.onNodeWithTag("tabbar").assertDoesNotExist()
    }

    @Test
    fun aClosedTabAlwaysGoesAwayWithAnimationsOff() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(tabs = tabs(1, 2, 3, 4)), calls, spy, motion = false)
        calls.state = calls.state!!.copy(tabs = tabs(1, 2))
        rule.waitForIdle()
        rule.onNodeWithTag("tab-3").assertDoesNotExist()
        rule.onNodeWithTag("tab-4").assertDoesNotExist()
        rule.onNodeWithTag("tab-1").assertIsDisplayed()
        rule.onNodeWithTag("tab-2").assertIsDisplayed()
    }

    @Test
    fun theAddButtonIsInViewWithFewTabs() {
        val calls = WindowCalls()
        rule.showWindow(windowState(tabs = tabs(1, 2, 3)), calls, CanvasSpy(), motion = false)
        val bar = rule.onNodeWithTag("tabbar").getUnclippedBoundsInRoot()
        val add = rule.onNodeWithTag("tab-add").getUnclippedBoundsInRoot()
        assertTrue("the new tab button is inside the bar: ${add.right} <= ${bar.right}", add.right.value <= bar.right.value + 0.5f && add.left.value >= bar.left.value)
        val first = rule.onNodeWithTag("tab-1").getUnclippedBoundsInRoot()
        val second = rule.onNodeWithTag("tab-2").getUnclippedBoundsInRoot()
        val third = rule.onNodeWithTag("tab-3").getUnclippedBoundsInRoot()
        // The tabs share the room: each is about a third of the bar and none overlaps.
        assertTrue("tabs fit in the bar: ${third.right} <= ${add.left}", third.right.value <= add.left.value + 0.5f)
        assertTrue(first.left < second.left && second.left < third.left)
    }

    @Test
    fun theBarIsFortyEightDpHigh() {
        val calls = WindowCalls()
        rule.showWindow(windowState(tabs = tabs(1, 2)), calls, CanvasSpy(), motion = false)
        val bar = rule.onNodeWithTag("tabbar").getUnclippedBoundsInRoot()
        val tab = rule.onNodeWithTag("tab-1").getUnclippedBoundsInRoot()
        val heightDp = bar.bottom.value - bar.top.value
        // 48 dp bar (the web's 40 dp row plus room for 48 dp touch targets).
        assertTrue("bar height $heightDp", kotlin.math.abs(heightDp - 48f) < 0.5f)
    }
}
