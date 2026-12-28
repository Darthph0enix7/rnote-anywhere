package com.rnote.android.ui.window

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.ui.settings.EngineConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Keyboard fields of the settings bar: they open focused and take their value over. */
@RunWith(AndroidJUnit4::class)
class WindowFieldsTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun quickWidthOpensFocusedWithItsTextSelected() {
        val calls = WindowCalls()
        rule.showWindow(windowState(tool = "brush"), calls, CanvasSpy(), motion = false)
        rule.onNodeWithTag("width-preset-1").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithTag("width-preset-input-1").assertIsDisplayed().assertIsFocused()
        // The text is selected: replacing it types over the whole value.
        rule.onNodeWithTag("width-preset-input-1").performTextReplacement("3")
        // A tap on the canvas takes the value over before the next stroke.
        rule.onNodeWithTag("canvas").performTouchInput { click(center) }
        rule.waitForIdle()
        val preset = calls.state?.slots?.of("brush")?.getOrNull(1)
        assertEquals(3.0, preset ?: 0.0, 0.001)
    }

    @Test
    fun editingTheWidthAndTappingTheCanvasTakesTheValueOver() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(tool = "brush"), calls, spy, motion = false)
        rule.onNodeWithTag("width-value").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("width-value").performTextReplacement("7.5")
        rule.onNodeWithTag("canvas").performTouchInput { click(center) }
        rule.waitForIdle()
        val config = calls.state?.config ?: EngineConfig.default()
        assertEquals(7.5, config.pens.brush.options.strokeWidth, 0.001)
    }

    @Test
    fun doneTakesTheWidthOverAndLeavesTheField() {
        val calls = WindowCalls()
        rule.showWindow(windowState(tool = "brush"), calls, CanvasSpy(), motion = false)
        rule.onNodeWithTag("width-value").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("width-value").performTextReplacement("4.5")
        rule.onNodeWithTag("width-value").performImeAction()
        rule.waitForIdle()
        val config = calls.state?.config ?: EngineConfig.default()
        assertEquals(4.5, config.pens.brush.options.strokeWidth, 0.001)
        rule.onNodeWithTag("width-value").assertIsNotFocused()
    }

    @Test
    fun changingTheToolTakesTheFieldValueOver() {
        val calls = WindowCalls()
        rule.showWindow(windowState(tool = "brush"), calls, CanvasSpy(), motion = false)
        rule.onNodeWithTag("width-value").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("width-value").performTextReplacement("6.0")
        calls.state = calls.state!!.copy(tool = "shaper")
        rule.waitForIdle()
        val config = calls.state?.config ?: EngineConfig.default()
        assertEquals(6.0, config.pens.brush.options.strokeWidth, 0.001)
    }

    @Test
    fun closingThePopoverTakesTheTextWidthOver() {
        val calls = WindowCalls()
        rule.showWindow(windowState(tool = "typewriter"), calls, CanvasSpy(), motion = false)
        rule.onNodeWithTag("settings-typewriter").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithTag("text-width-input")[0].performClick()
        rule.waitForIdle()
        rule.onAllNodesWithTag("text-width-input")[0].performTextReplacement("420")
        // Closing the popover: a tap on its settings button.
        rule.onNodeWithTag("settings-typewriter").performClick()
        rule.waitForIdle()
        val config = calls.state?.config ?: EngineConfig.default()
        assertEquals(420.0, config.pens.typewriter.textWidth, 0.001)
    }

    @Test
    fun theFontDropdownOpensUnderItsField() {
        val calls = WindowCalls()
        rule.showWindow(windowState(tool = "typewriter"), calls, CanvasSpy(), motion = false)
        rule.onNodeWithTag("settings-typewriter").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("font-select").performClick()
        rule.waitForIdle()
        val menus = rule.onAllNodesWithTag("font-select-menu", useUnmergedTree = true)
        val menu = menus[0].fetchSemanticsNode()
        val field = rule.onNodeWithTag("font-select").fetchSemanticsNode()
        val d = rule.density.density
        // The popup has 28 dp room around its card for the shadow.
        val room = 28f
        val menuTopDp = menu.positionOnScreen.y / d + room
        val fieldBottomDp = (field.positionOnScreen.y + field.size.height) / d
        val menuLeftDp = menu.positionOnScreen.x / d + room
        val fieldLeftDp = field.positionOnScreen.x / d
        // The list opens just below the field, with the same left edge.
        assertTrue("menu top $menuTopDp is under field bottom $fieldBottomDp", menuTopDp >= fieldBottomDp - 1f && menuTopDp - fieldBottomDp < 20f)
        assertTrue("menu left $menuLeftDp near field left $fieldLeftDp", kotlin.math.abs(menuLeftDp - fieldLeftDp) < 12f)
    }

    @Test
    fun theDistributionDropdownOpensUnderItsField() {
        val calls = WindowCalls()
        // A textured brush shows the dots distribution dropdown.
        val textured = EngineConfig.default().withPens { p -> p.withBrush { b -> b.withStyle("textured") } }
        rule.showWindow(windowState(tool = "brush").copy(config = textured), calls, CanvasSpy(), motion = false)
        rule.onNodeWithTag("settings-options").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("distribution-select").performScrollTo().performClick()
        rule.waitForIdle()
        val menu = rule.onAllNodesWithTag("distribution-select-menu", useUnmergedTree = true)[0].fetchSemanticsNode()
        val field = rule.onNodeWithTag("distribution-select").fetchSemanticsNode()
        val d = rule.density.density
        // The popup has 28 dp room around its card for the shadow.
        val room = 28f
        val menuTopDp = menu.positionOnScreen.y / d + room
        val menuBottomDp = (menu.positionOnScreen.y + menu.size.height) / d - room
        val fieldTopDp = field.positionOnScreen.y / d
        val fieldBottomDp = (field.positionOnScreen.y + field.size.height) / d
        val below = menuTopDp >= fieldBottomDp - 1f && menuTopDp - fieldBottomDp < 20f
        // Near the bottom of the window the list flips above the field.
        val above = menuBottomDp <= fieldTopDp + 1f && fieldTopDp - menuBottomDp < 20f
        assertTrue("menu $menuTopDp..$menuBottomDp is not beside field $fieldTopDp..$fieldBottomDp", below || above)
    }
}
