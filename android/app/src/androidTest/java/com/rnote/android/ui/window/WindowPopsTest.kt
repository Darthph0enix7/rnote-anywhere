package com.rnote.android.ui.window

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.ui.settings.EngineConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The configuration popovers of the settings bar: sections, rows and the config fields they write. */
@RunWith(AndroidJUnit4::class)
class WindowPopsTest {
    @get:Rule
    val rule = createComposeRule()

    private var calls = WindowCalls()

    private fun show(tool: String, config: EngineConfig = EngineConfig.default(), fonts: List<String> = emptyList()) {
        calls = WindowCalls()
        rule.showWindow(windowState(tool = tool).copy(config = config, fonts = fonts), calls, CanvasSpy(), motion = false)
    }

    private fun config(): EngineConfig = calls.state?.config ?: EngineConfig.default()

    private fun update(config: EngineConfig) {
        calls.state = calls.state!!.copy(config = config)
        rule.waitForIdle()
    }

    /** A button of the bar or the open menu, outside the scrolling content of a popover. */
    private fun tap(tag: String) {
        rule.onNodeWithTag(tag).performClick()
        rule.waitForIdle()
    }

    /** A row or button inside a popover: scrolled into view first. */
    private fun tapIn(tag: String) {
        rule.onNodeWithTag(tag).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun assertRowExists(tag: String) {
        rule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
    }

    private fun field(tag: String) =
        rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)

    private fun textured(density: Double = 5.0): EngineConfig =
        EngineConfig.default().withPens { p ->
            p.withBrush { b -> b.withStyle("textured").withOptions { o -> o.withDensity(density) } }
        }

    private fun rough(): EngineConfig =
        EngineConfig.default().withPens { p -> p.withShaper { s -> s.withStyle("rough") } }

    // ---- Brush styles ------------------------------------------------------------------

    @Test
    fun brushStyles_areChoiceRowsThatSelect() {
        show("brush")
        tap("settings-tool")
        rule.onNodeWithTag("settings-pop-tool").assertIsDisplayed()
        rule.onNodeWithText("Brush Styles").assertIsDisplayed()
        assertRowExists("brush-style-marker")
        assertRowExists("brush-style-solid")
        assertRowExists("brush-style-textured")
        rule.onNodeWithTag("brush-style-solid").performScrollTo().assertIsSelected()
        tapIn("brush-style-marker")
        assertEquals("marker", config().pens.brush.style)
        rule.onNodeWithTag("brush-style-marker").performScrollTo().assertIsSelected()
        rule.onNodeWithTag("brush-style-solid").performScrollTo().assertIsNotSelected()
        tapIn("brush-style-textured")
        assertEquals("textured", config().pens.brush.style)
    }

    // ---- Brush configuration -----------------------------------------------------------

    @Test
    fun brushConfig_showsTheSectionsOfDesktop() {
        show("brush")
        tap("settings-options")
        rule.onNodeWithTag("settings-pop-config").assertIsDisplayed()
        rule.onNodeWithText("Brush Configuration").assertIsDisplayed()
        rule.onNodeWithText("Path Modelling").assertIsDisplayed()
        rule.onNodeWithText("Solid Style").assertIsDisplayed()
        rule.onNodeWithText("Textured Style").assertDoesNotExist()
        assertRowExists("brush-builder-simple")
        assertRowExists("brush-builder-curved")
        assertRowExists("brush-builder-modeled")
        assertRowExists("brush-curve-select")

        // A textured brush adds the Textured Style section
        update(textured())
        rule.onNodeWithText("Textured Style").performScrollTo().assertIsDisplayed()
        assertRowExists("density-range")
        assertRowExists("density-range-minus")
        assertRowExists("density-range-plus")
        assertRowExists("distribution-select")
        rule.onNodeWithText("Pressure Curve").assertExists()

        // A marker has no solid or textured style options
        update(EngineConfig.default().withPens { p -> p.withBrush { b -> b.withStyle("marker") } })
        rule.onNodeWithText("Path Modelling").assertExists()
        rule.onNodeWithText("Solid Style").assertDoesNotExist()
        rule.onNodeWithText("Textured Style").assertDoesNotExist()
    }

    @Test
    fun brushConfig_choiceRowSelectsThePathModel() {
        show("brush")
        tap("settings-options")
        rule.onNodeWithTag("brush-builder-modeled").performScrollTo().assertIsSelected()
        tapIn("brush-builder-curved")
        assertEquals("curved", config().pens.brush.builderType)
        rule.onNodeWithTag("brush-builder-curved").performScrollTo().assertIsSelected()
        rule.onNodeWithTag("brush-builder-simple").performScrollTo().assertIsNotSelected()
        tapIn("brush-builder-simple")
        assertEquals("simple", config().pens.brush.builderType)
    }

    @Test
    fun brushConfig_comboRowsChangeTheConfig() {
        show("brush", textured())
        tap("settings-options")
        // Pressure curve
        tapIn("brush-curve-select")
        tap("brush-curve-pow2")
        assertEquals("pow2", config().pens.brush.options.pressureCurve)
        tapIn("brush-curve-select")
        tap("brush-curve-linear")
        assertEquals("linear", config().pens.brush.options.pressureCurve)
        // The row shows the chosen value
        rule.onNodeWithText("Linear").assertExists()
        // Dots distribution
        tapIn("distribution-select")
        tap("distribution-select-menu-Uniform")
        assertEquals("Uniform", config().pens.brush.options.distribution)
        tapIn("distribution-select")
        tap("distribution-select-menu-ReverseExponential")
        assertEquals("ReverseExponential", config().pens.brush.options.distribution)
    }

    @Test
    fun brushConfig_densitySpinRowStepsTypesAndClamps() {
        show("brush", textured(5.0))
        tap("settings-options")
        tapIn("density-range-plus")
        assertEquals(5.1, config().pens.brush.options.density, 0.0001)
        tapIn("density-range-minus")
        assertEquals(5.0, config().pens.brush.options.density, 0.0001)

        // A typed number is used by the next step
        rule.onNodeWithTag("density-range").performScrollTo().performClick()
        rule.waitForIdle()
        field("density-range").performTextReplacement("12.7")
        rule.waitForIdle()
        tapIn("density-range-plus")
        assertEquals(12.8, config().pens.brush.options.density, 0.0001)

        // Typing a value and closing the popover takes it over, clamped to the maximum
        rule.onNodeWithTag("density-range").performScrollTo().performClick()
        rule.waitForIdle()
        field("density-range").performTextReplacement("999")
        rule.waitForIdle()
        tap("settings-options")
        rule.onNodeWithTag("settings-pop-config").assertDoesNotExist()
        assertEquals(PenOptions.DENSITY_MAX, config().pens.brush.options.density, 0.0001)

        // At the bounds the step buttons are disabled
        update(textured(PenOptions.DENSITY_MIN))
        tap("settings-options")
        rule.onNodeWithTag("density-range-minus").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("density-range-plus").performScrollTo().assertIsDisplayed()
        update(textured(PenOptions.DENSITY_MAX))
        rule.onNodeWithTag("density-range-plus").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("density-range-minus").performScrollTo().assertIsDisplayed()
    }

    // ---- Shape configuration -----------------------------------------------------------

    @Test
    fun shaperConfig_showsTheSectionsOfDesktop() {
        show("shaper")
        tap("settings-options")
        rule.onNodeWithTag("settings-pop-config").assertIsDisplayed()
        rule.onNodeWithText("Shape Configuration").assertIsDisplayed()
        for (title in listOf("Shaper Style", "Highlighting", "Smooth Style", "Constraints")) {
            rule.onNodeWithText(title).performScrollTo().assertIsDisplayed()
        }
        rule.onNodeWithText("Rough Style").assertDoesNotExist()
        for (tag in listOf(
            "shaper-style-smooth", "shaper-style-rough",
            "highlight-mode", "highlight-opacity", "highlight-opacity-minus", "highlight-opacity-plus",
            "shaper-cap-select", "shaper-line-select",
            "constraints-enabled", "constraint-one_to_one", "constraint-three_to_two", "constraint-golden",
        )) {
            assertRowExists(tag)
        }
        rule.onNodeWithTag("shaper-style-smooth").performScrollTo().assertIsSelected()

        // A rough shaper shows its own style section
        update(rough())
        rule.onNodeWithText("Rough Style").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Smooth Style").assertDoesNotExist()
        for (tag in listOf("shaper-fill-select", "hachure-range", "hachure-range-minus", "hachure-range-plus")) {
            assertRowExists(tag)
        }
        rule.onNodeWithTag("shaper-style-rough").performScrollTo().assertIsSelected()
    }

    @Test
    fun shaperConfig_choiceRowsSelectTheStyle() {
        show("shaper")
        tap("settings-options")
        tapIn("shaper-style-rough")
        assertEquals("rough", config().pens.shaper.style)
        rule.onNodeWithTag("shaper-style-rough").performScrollTo().assertIsSelected()
        rule.onNodeWithTag("shaper-style-smooth").performScrollTo().assertIsNotSelected()
        tapIn("shaper-style-smooth")
        assertEquals("smooth", config().pens.shaper.style)
    }

    @Test
    fun shaperConfig_comboRowsChangeTheConfig() {
        show("shaper")
        tap("settings-options")
        // Line cap
        tapIn("shaper-cap-select")
        tap("shaper-cap-rounded")
        assertEquals("rounded", config().pens.shaper.smoothOptions.lineCap)
        // A dotted line style needs the rounded line cap
        tapIn("shaper-line-select")
        tap("shaper-line-dotted")
        assertEquals("dotted", config().pens.shaper.smoothOptions.lineStyle)
        assertEquals("rounded", config().pens.shaper.smoothOptions.lineCap)
        // A straight line cap turns a dotted line solid
        tapIn("shaper-cap-select")
        tap("shaper-cap-straight")
        assertEquals("straight", config().pens.shaper.smoothOptions.lineCap)
        assertEquals("solid", config().pens.shaper.smoothOptions.lineStyle)
        tapIn("shaper-line-select")
        tap("shaper-line-dashed_wide")
        assertEquals("dashed_wide", config().pens.shaper.smoothOptions.lineStyle)

        // Rough fill style
        tapIn("shaper-style-rough")
        tapIn("shaper-fill-select")
        tap("shaper-fill-crosshatch")
        assertEquals("crosshatch", config().pens.shaper.roughOptions.fillStyle)
        rule.onNodeWithText("Crosshatch").assertExists()
    }

    @Test
    fun shaperConfig_spinRowsStepTypeAndClamp() {
        show("shaper")
        tap("settings-options")
        // Highlight opacity: default 45 %
        tapIn("highlight-opacity-plus")
        assertEquals(0.46, config().pens.shaper.highlightOpacity, 0.0001)
        tapIn("highlight-opacity-minus")
        assertEquals(0.45, config().pens.shaper.highlightOpacity, 0.0001)
        // Typed value is taken when the popover closes
        rule.onNodeWithTag("highlight-opacity").performScrollTo().performClick()
        rule.waitForIdle()
        field("highlight-opacity").performTextReplacement("80")
        rule.waitForIdle()
        tap("settings-options")
        assertEquals(0.80, config().pens.shaper.highlightOpacity, 0.0001)
        // The bounds disable the step buttons
        tap("settings-options")
        update(EngineConfig.default().withPens { p -> p.withShaper { s -> s.withHighlightOpacity(1.0) } })
        rule.onNodeWithTag("highlight-opacity-plus").performScrollTo().assertIsNotEnabled()
        update(EngineConfig.default().withPens { p -> p.withShaper { s -> s.withHighlightOpacity(0.0) } })
        rule.onNodeWithTag("highlight-opacity-minus").performScrollTo().assertIsNotEnabled()

        // Hachure angle: shown in degrees, kept in radians, steps of 2
        update(rough())
        tapIn("hachure-range-plus")
        assertEquals(-39.0, Math.toDegrees(config().pens.shaper.roughOptions.hachureAngle), 0.01)
        tapIn("hachure-range-minus")
        assertEquals(-41.0, Math.toDegrees(config().pens.shaper.roughOptions.hachureAngle), 0.01)
        update(EngineConfig.default().withPens { p -> p.withShaper { s -> s.withStyle("rough").withRoughOptions { o -> o.withHachureDegrees(180.0) } } })
        rule.onNodeWithTag("hachure-range-plus").performScrollTo().assertIsNotEnabled()
        update(EngineConfig.default().withPens { p -> p.withShaper { s -> s.withStyle("rough").withRoughOptions { o -> o.withHachureDegrees(-180.0) } } })
        rule.onNodeWithTag("hachure-range-minus").performScrollTo().assertIsNotEnabled()
        update(EngineConfig.default().withPens { p -> p.withShaper { s -> s.withStyle("rough").withRoughOptions { o -> o.withHachureDegrees(-180.0) } } })
        tapIn("hachure-range-plus")
        assertEquals(-178.0, Math.toDegrees(config().pens.shaper.roughOptions.hachureAngle), 0.01)
    }

    @Test
    fun shaperConfig_switchesToggle() {
        show("shaper")
        tap("settings-options")
        rule.onNodeWithTag("highlight-mode").performScrollTo().assertIsOff()
        tapIn("highlight-mode")
        assertTrue(config().pens.shaper.highlightMode)
        rule.onNodeWithTag("highlight-mode").performScrollTo().assertIsOn()
        tapIn("highlight-mode")
        assertFalse(config().pens.shaper.highlightMode)

        rule.onNodeWithTag("constraints-enabled").performScrollTo().assertIsOff()
        tapIn("constraints-enabled")
        assertTrue(config().pens.shaper.constraints.enabled)
        rule.onNodeWithTag("constraints-enabled").performScrollTo().assertIsOn()

        // The defaults have the 1:1 ratio on; the others are off
        rule.onNodeWithTag("constraint-one_to_one").performScrollTo().assertIsOn()
        rule.onNodeWithTag("constraint-three_to_two").performScrollTo().assertIsOff()
        rule.onNodeWithTag("constraint-golden").performScrollTo().assertIsOff()
        tapIn("constraint-golden")
        assertTrue("golden" in config().pens.shaper.constraints.ratios)
        rule.onNodeWithTag("constraint-golden").performScrollTo().assertIsOn()
        tapIn("constraint-three_to_two")
        assertTrue("three_to_two" in config().pens.shaper.constraints.ratios)
        tapIn("constraint-one_to_one")
        assertFalse("one_to_one" in config().pens.shaper.constraints.ratios)
        rule.onNodeWithTag("constraint-one_to_one").performScrollTo().assertIsOff()
    }

    // ---- Tools configuration -----------------------------------------------------------

    @Test
    fun toolsConfig_switchesToggle() {
        show("tools")
        tap("settings-options")
        rule.onNodeWithTag("settings-pop-config").assertIsDisplayed()
        rule.onNodeWithText("Vertical-Space Tool Configuration").assertIsDisplayed()
        rule.onNodeWithText("Limit movement to Vertical Page Borders").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Limit movement to Horizontal Page Borders").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("vs-limit-vertical").performScrollTo().assertIsOff()
        rule.onNodeWithTag("vs-limit-horizontal").performScrollTo().assertIsOff()
        tapIn("vs-limit-vertical")
        assertTrue(config().pens.tools.limitMovementVerticalBorders)
        assertFalse(config().pens.tools.limitMovementHorizontalBorders)
        tapIn("vs-limit-horizontal")
        assertTrue(config().pens.tools.limitMovementHorizontalBorders)
        tapIn("vs-limit-vertical")
        assertFalse(config().pens.tools.limitMovementVerticalBorders)
    }

    // ---- Shape builders ----------------------------------------------------------------

    @Test
    fun shapeBuilders_areCardsOfIconButtonsThatSelect() {
        show("shaper")
        tap("settings-shape")
        rule.onNodeWithTag("settings-pop-shapes").assertIsDisplayed()
        rule.onNodeWithText("Shape Builders").assertIsDisplayed()
        for (title in listOf("Miscellaneous", "Coordinate Systems", "Ellipses", "Curves & Paths")) {
            rule.onNodeWithText(title).performScrollTo().assertIsDisplayed()
        }
        assertRowExists("shape-line")
        assertRowExists("shape-arrow")
        assertRowExists("shape-ellipse")
        assertRowExists("shape-polygon")
        rule.onNodeWithTag("shape-line").performScrollTo().assertIsSelected()
        tapIn("shape-arrow")
        assertEquals("arrow", config().pens.shaper.builderType)
        rule.onNodeWithTag("shape-arrow").performScrollTo().assertIsSelected()
        rule.onNodeWithTag("shape-line").performScrollTo().assertIsNotSelected()
    }

    // ---- Font and emoji ----------------------------------------------------------------

    @Test
    fun fontPop_hasSectionsRowsAndSizePresets() {
        show("typewriter", fonts = listOf("serif", "sans-serif"))
        tap("settings-typewriter")
        rule.onNodeWithTag("settings-pop-typewriter").assertIsDisplayed()
        rule.onNodeWithText("Font Size").performScrollTo().assertIsDisplayed()
        for (tag in listOf("font-select", "font-input", "text-width-input", "font-size-preset-12", "font-size-preset-24", "font-size-preset-32", "font-size-preset-48", "font-size-preset-72")) {
            assertRowExists(tag)
        }
        rule.onNodeWithText("Or type a font name").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Text Width").performScrollTo().assertIsDisplayed()
        assertEquals(32.0, config().pens.typewriter.textStyle.fontSize, 0.001)
        tapIn("font-size-preset-24")
        assertEquals(24.0, config().pens.typewriter.textStyle.fontSize, 0.001)
        tapIn("font-size-preset-72")
        assertEquals(72.0, config().pens.typewriter.textStyle.fontSize, 0.001)

        // The font combo changes the font family
        tapIn("font-select")
        assertTrue(rule.onAllNodesWithTag("font-select-menu").fetchSemanticsNodes().isNotEmpty())
        tap("font-select-menu-sans-serif")
        assertEquals("sans-serif", config().pens.typewriter.textStyle.fontFamily)
        rule.onNodeWithTag("font-select").assertTextContains("sans-serif")
    }

    @Test
    fun emojiPop_searchesAndInserts() {
        show("typewriter")
        tap("emoji-button")
        rule.onNodeWithTag("settings-pop-emoji").assertIsDisplayed()
        rule.onNodeWithTag("emoji-search").assertIsDisplayed()
        rule.onNodeWithTag("emoji-search").performTextReplacement("waving hand")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("waving hand").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue("inserted: ${calls.list}", calls.list.contains("insert:👋"))
        rule.onNodeWithTag("settings-pop-emoji").assertDoesNotExist()
    }

    // ---- Layout ------------------------------------------------------------------------

    /** Every row and control of the popovers stays inside the popover card and is 48 dp tall. */
    @Test
    fun rowsStayInsideThePopoverAndAreTouchable() {
        show("shaper")
        val density = rule.density.density
        fun checkInside(popTag: String, vararg tags: String) {
            val pop = rule.onNodeWithTag(popTag).fetchSemanticsNode().boundsInRoot
            for (tag in tags) {
                val b = rule.onNodeWithTag(tag).performScrollTo().fetchSemanticsNode().boundsInRoot
                val heightDp = b.height / density
                assertTrue("$tag starts at ${b.left + pop.left} px, before the popover", b.left >= pop.left - 1f && b.left >= 0f)
                assertTrue("$tag ends at ${b.right} px, past the popover ${pop.right}", b.right <= pop.right + 1f)
                // Text fields keep their 48 dp box around the field; their tag sits on the text itself
                if (!tag.endsWith("-input")) assertTrue("$tag is only $heightDp dp tall", heightDp >= 47.5f)
            }
        }
        tap("settings-options")
        checkInside(
            "settings-pop-config",
            "shaper-style-smooth", "shaper-style-rough", "highlight-mode", "highlight-opacity",
            "highlight-opacity-minus", "highlight-opacity-plus", "shaper-cap-select", "shaper-line-select",
            "constraints-enabled", "constraint-one_to_one", "constraint-three_to_two", "constraint-golden",
        )
        update(rough())
        checkInside("settings-pop-config", "shaper-fill-select", "hachure-range", "hachure-range-minus", "hachure-range-plus")

        // Brush
        calls.state = calls.state!!.copy(tool = "brush")
        rule.waitForIdle()
        tap("settings-options")
        checkInside("settings-pop-config", "brush-builder-simple", "brush-builder-curved", "brush-builder-modeled", "brush-curve-select")
        update(textured())
        checkInside("settings-pop-config", "density-range", "density-range-minus", "density-range-plus", "distribution-select")

        // Brush styles
        tap("settings-tool")
        checkInside("settings-pop-tool", "brush-style-marker", "brush-style-solid", "brush-style-textured")

        // Shape builders
        calls.state = calls.state!!.copy(tool = "shaper")
        rule.waitForIdle()
        tap("settings-shape")
        checkInside("settings-pop-shapes", "shape-line", "shape-arrow", "shape-rectangle", "shape-polygon")

        // Tools
        calls.state = calls.state!!.copy(tool = "tools")
        rule.waitForIdle()
        tap("settings-options")
        checkInside("settings-pop-config", "vs-limit-vertical", "vs-limit-horizontal")

        // Font
        calls.state = calls.state!!.copy(tool = "typewriter")
        rule.waitForIdle()
        tap("settings-typewriter")
        checkInside("settings-pop-typewriter", "font-select", "font-input", "text-width-input", "font-size-preset-24")
    }
}
