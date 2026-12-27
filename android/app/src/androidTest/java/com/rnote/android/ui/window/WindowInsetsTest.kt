package com.rnote.android.ui.window

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The window is edge to edge: its content stays inside the safe area; the header colour goes to the edge. */
@RunWith(AndroidJUnit4::class)
class WindowInsetsTest {
    @get:Rule
    val rule = createComposeRule()

    private val top = 60
    private val bottom = 90
    private val start = 30
    private val insets = WindowInsets(left = start.dp, top = top.dp, right = 0.dp, bottom = bottom.dp)

    @Test
    fun contentStaysInsideTheSafeArea() {
        val calls = WindowCalls()
        rule.showWindow(windowState(), calls, CanvasSpy(), motion = false, safeInsets = insets)
        val d = rule.density.density
        val header = rule.onNodeWithTag("headerbar").getUnclippedBoundsInRoot()
        val toolbar = rule.onNodeWithTag("toolbar").getUnclippedBoundsInRoot()
        val window = rule.onNodeWithTag("window").getUnclippedBoundsInRoot()
        val sidebarToggle = rule.onNodeWithTag("sidebar-toggle").getUnclippedBoundsInRoot()
        assertTrue("header content starts below the status bar: ${header.top.value * d} >= $top", header.top.value * d >= top - 1f)
        assertTrue("header content starts right of the cutout: ${sidebarToggle.left.value * d} >= $start", sidebarToggle.left.value * d >= start - 1f)
        assertTrue(
            "the tool bar stays above the navigation bar: ${toolbar.bottom.value * d} <= ${window.bottom.value * d - bottom}",
            toolbar.bottom.value * d <= window.bottom.value * d - bottom + 1f,
        )
    }

    @Test
    fun theHeaderBackgroundGoesUpToTheEdge() {
        val calls = WindowCalls()
        rule.showWindow(windowState(), calls, CanvasSpy(), motion = false, safeInsets = insets)
        val d = rule.density.density
        // The strip that paints the header colour is above the header content, at the top edge.
        val strip = rule.onNodeWithTag("header-edge").getUnclippedBoundsInRoot()
        val header = rule.onNodeWithTag("headerbar").getUnclippedBoundsInRoot()
        assertTrue("the header colour starts at the window top", strip.top.value * d <= 1f)
        assertTrue("the header colour reaches the header", strip.bottom.value * d >= header.top.value * d - 1f)
        assertTrue("the header colour is only the status bar strip high: ${strip.bottom.value * d} <= ${(top + 2) * d}", strip.bottom.value * d <= (top + 2) * d)
    }

    @Test
    fun theSidebarStaysInsideTheSafeArea() {
        val calls = WindowCalls()
        rule.showWindow(windowState(sidebar = true), calls, CanvasSpy(), motion = false, safeInsets = insets)
        val d = rule.density.density
        val sidebar = rule.onNodeWithTag("sidebar").getUnclippedBoundsInRoot()
        val tab = rule.onNodeWithTag("sidebar-tab-workspace").getUnclippedBoundsInRoot()
        assertTrue("the sidebar header starts below the status bar: ${tab.top.value * d} >= $top", tab.top.value * d >= top - 1f)
        assertTrue("the sidebar ends above the navigation bar: ${sidebar.bottom.value * d} <= ${1600f - bottom}", sidebar.bottom.value * d <= 1600f - bottom + 1f)
    }
}
