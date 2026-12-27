package com.rnote.android.ui.window

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.ui.theme.RnoteTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Back closes, in order: an open menu or popover, the sidebar over the page, focus mode. */
@RunWith(AndroidJUnit4::class)
class WindowBackTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val calls = WindowCalls()

    private fun show(
        initial: RnoteWindowState,
        widthDp: Int? = null,
    ) {
        calls.state = initial
        val outer = initial
        rule.setContent {
            val s = calls.state ?: return@setContent
            RnoteTheme(darkTheme = false, reducedMotion = true) {
                Box(
                    modifier = if (widthDp != null) Modifier.width(widthDp.dp) else Modifier.fillMaxSize(),
                ) {
                    Box(Modifier.fillMaxSize().background(Color.LightGray)) {
                        RnoteWindow(
                            state = s,
                            callbacks = calls.callbacks(),
                            canvas = { m -> Box(m.background(Color(0xFFE0E0E3)).testTag("canvas")) },
                            workspace = { Text("Workspace page") },
                            settings = { Text("Settings page") },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        calls.state = outer
        rule.waitForIdle()
        calls.list.clear()
    }

    private fun pressBack() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test
    fun backClosesAnOpenMenuFirst() {
        show(windowState(sidebar = true, focusMode = true))
        calls.state = calls.state!!.copy(focusMode = false, sidebar = true)
        rule.waitForIdle()
        rule.onNodeWithTag("app-menu-toggle").performClick()
        rule.waitForIdle()
        pressBack()
        assertTrue("the menu closed: ${calls.list}", calls.list.isEmpty())
        rule.onNodeWithTag("app-menu").assertDoesNotExist()
    }

    @Test
    fun backClosesAPopoverBeforeTheSidebarOverThePage() {
        show(windowState(sidebar = false), widthDp = 900)
        rule.onNodeWithTag("settings-tool").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("settings-pop-tool").assertExists()
        // The sidebar opens over the page while the popover is open.
        calls.state = calls.state!!.copy(sidebar = true)
        rule.waitForIdle()
        pressBack()
        // First the popover, the sidebar stays.
        assertTrue("sidebar closed before the popover: ${calls.list}", "sidebarClose" !in calls.list)
        rule.onNodeWithTag("settings-pop-tool").assertDoesNotExist()
        pressBack()
        assertEquals(listOf("sidebarClose"), calls.list)
    }

    @Test
    fun backClosesTheSidebarOverThePageThenFocusModeThenTheApp() {
        show(windowState(sidebar = true), widthDp = 900)
        pressBack()
        assertEquals(listOf("sidebarClose"), calls.list)
        calls.list.clear()
        calls.state = calls.state!!.copy(sidebar = false, focusMode = true)
        rule.waitForIdle()
        pressBack()
        assertEquals(listOf("focusMode"), calls.list)
    }

    @Test
    fun backWithNothingOpenIsLeftToTheApp() {
        // With nothing to close the window does not enable its Back handler.
        show(windowState())
        rule.onNodeWithTag("window").assertExists()
        pressBack()
        assertTrue(calls.list.isEmpty())
    }
}
