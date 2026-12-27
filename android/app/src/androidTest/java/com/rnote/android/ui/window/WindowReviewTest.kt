package com.rnote.android.ui.window

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Faults that were only seen in the pictures of the window. */
@RunWith(AndroidJUnit4::class)
class WindowReviewTest {
    @get:Rule
    val rule = createComposeRule()

    private fun titleWidth(text: String): Float {
        val b = rule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()
        return b.right.value - b.left.value
    }

    @Test
    fun titlesStayReadableWithManyTabs() {
        rule.showWindow(windowState(tabs = (1L..12L).map { WindowTab(it, "Note $it") }), motion = false)
        assertTrue("title is ${titleWidth("Note 1")} dp wide", titleWidth("Note 1") >= 30f)
    }

    @Test
    fun titlesStayReadableWithManyTabsOnAPhone() {
        rule.showWindow(windowState(tabs = (1L..12L).map { WindowTab(it, "Note $it") }), widthDp = 360, motion = false)
        assertTrue("title is ${titleWidth("Note 1")} dp wide", titleWidth("Note 1") >= 30f)
    }

    @Test
    fun theLabelsOfTheFontFieldsAreNotSqueezed() {
        rule.showWindow(windowState(tool = "typewriter"), motion = false)
        rule.onNodeWithTag("settings-typewriter").performClick()
        rule.waitForIdle()
        for (label in listOf("Or type a font name", "Text Width")) {
            assertTrue("$label is ${titleWidth(label)} dp wide", titleWidth(label) >= 60f)
        }
    }

    /** The workspace list and the settings page scroll themselves; the sidebar must give them a height. */
    @Test
    fun aPageThatScrollsItselfFitsInTheSidebar() {
        rule.showWindow(windowState(sidebar = true), motion = false, sidebarContent = {
            LazyColumn(Modifier.fillMaxSize().testTag("own-list")) { items(200) { Text("Row $it") } }
        })
        val list = rule.onNodeWithTag("own-list").getUnclippedBoundsInRoot()
        val sidebar = rule.onNodeWithTag("sidebar").getUnclippedBoundsInRoot()
        assertTrue("the list ends at ${list.bottom}, the sidebar at ${sidebar.bottom}", kotlin.math.abs(list.bottom.value - sidebar.bottom.value) < 1f)
    }

    /** The main menu keeps 8 dp to the edge of the window; the room for its shadow does not push it away. */
    @Test
    fun theMainMenuKeepsItsPlaceAtTheEdge() {
        rule.showWindow(windowState(), motion = false)
        rule.onNodeWithTag("app-menu-toggle").performClick()
        rule.waitForIdle()
        val entry = rule.onNodeWithText("Keyboard Shortcuts", useUnmergedTree = true).fetchSemanticsNode()
        var card = entry
        while (card.parent != null && card.parent!!.size.width < 320 * rule.density.density) card = card.parent!!
        val d = rule.density.density
        val right = (card.positionOnScreen.x + card.size.width) / d
        val window = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.widthPixels / d
        assertTrue("the menu ends $right of $window dp", window - right in 0f..24f)
    }

    /** The shadow of a popover reaches over the settings bar: a tap there closes it, like any tap outside. */
    @Test
    fun aTapOnTheShadowClosesThePopover() {
        rule.showWindow(windowState(), motion = false)
        rule.onNodeWithTag("settings-tool").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("settings-pop-tool").performTouchInput { click(androidx.compose.ui.geometry.Offset(6f, height / 2f)) }
        rule.waitForIdle()
        rule.onNodeWithTag("settings-pop-tool").assertDoesNotExist()
    }

    /** The angle is shown in degrees and kept in radians, as the engine and the files have it. */
    @Test
    fun theHachureAngleIsKeptInRadians() {
        val options = com.rnote.android.ui.settings.EngineConfig.default().pens.shaper.roughOptions
        org.junit.Assert.assertEquals(-41.0, options.hachureDegrees, 0.1)
        org.junit.Assert.assertEquals(-0.5236, options.withHachureDegrees(-30.0).hachureAngle, 0.001)
    }
}
