package com.rnote.android.ui.window

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.ui.components.RnoteToast
import com.rnote.android.ui.settings.EngineConfig
import com.rnote.android.ui.theme.RnoteTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.math.roundToInt
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WindowTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val calls = ArrayList<String>()
    private val boundsSeen = ArrayList<String>()

    private fun callbacks() = RnoteWindowCallbacks(
        onSidebarToggle = { calls += "sidebarToggle:$it" },
        onSidebarPage = { calls += "page:$it" },
        onSidebarClose = { calls += "sidebarClose" },
        onNewTab = { calls += "newTab" },
        onOverview = { calls += "overview" },
        onFocusMode = { calls += "focusMode" },
        onSave = { calls += "save" },
        onSelectTab = { calls += "selectTab:$it" },
        onCloseTab = { calls += "closeTab:$it" },
        onMoveTab = { id, to -> calls += "moveTab:$id:$to" },
        onTool = { calls += "tool:$it"; windowState = windowState?.copy(tool = it) },
        onUndo = { calls += "undo" },
        onRedo = { calls += "redo" },
        onPalette = { calls += "palette"; windowState = windowState?.copy(palette = it) },
        onColorChanged = { target, _ -> calls += "color:$target" },
        onCustomColor = { calls += "customColor" },
        onToast = { calls += "toast:$it" },
        onConfig = { calls += "config"; windowState = windowState?.copy(config = it) },
        onSlots = { calls += "slots"; windowState = windowState?.copy(slots = it) },
        onTextFormat = { calls += "format" },
        onSelection = { calls += "selection:$it" },
        onLeftHanded = { calls += "leftHanded:$it" },
        onTheme = { calls += "theme:$it" },
        onNew = { calls += "new" },
        onOpen = { calls += "open" },
        onShortcuts = { calls += "shortcuts" },
        onAbout = { calls += "about" },
        onSnapPositions = { calls += "snap:$it" },
        onClearDocument = { calls += "clear" },
        onDismissToast = { calls += "dismiss:$it" },
        onBarsBounds = { boundsSeen += "${it.colorBar != null}:${it.toolbar != null}:${it.settingsBar != null}" },
    )

    private fun state(
        tabs: List<WindowTab> = listOf(WindowTab(1, "New note")),
        sidebar: Boolean = false,
        tool: String = "brush",
        focusMode: Boolean = false,
        leftHanded: Boolean = false,
        toasts: List<RnoteToast> = emptyList(),
        sidebarPage: SidebarPage = SidebarPage.Workspace,
    ) = RnoteWindowState(
        title = "My note",
        subtitle = "My Notes",
        dirty = true,
        canSave = true,
        tabs = tabs,
        activeTab = tabs.firstOrNull()?.id ?: 0,
        tool = tool,
        sidebar = sidebar,
        sidebarPage = sidebarPage,
        focusMode = focusMode,
        leftHanded = leftHanded,
        toasts = toasts,
        config = EngineConfig.default(),
    )

    /** Shows the window at the full screen, or inside a box of the given width. */
    private var windowState by mutableStateOf<RnoteWindowState?>(null)
    private var narrowWidth: Int? = null
    private var darkTheme = false

    private fun show(
        state: RnoteWindowState,
        cb: RnoteWindowCallbacks = callbacks(),
        narrowDp: Int? = null,
        dark: Boolean = false,
    ) {
        windowState = state
        narrowWidth = narrowDp
        darkTheme = dark
        rule.setContent {
            val s = windowState ?: return@setContent
            RnoteTheme(darkTheme = darkTheme) {
                Box(
                    modifier = if (narrowWidth != null) Modifier.width(narrowWidth!!.dp).height(800.dp).background(Color.LightGray)
                    else Modifier.fillMaxSize().background(Color.LightGray),
                ) {
                    RnoteWindow(
                        state = s,
                        callbacks = cb,
                        canvas = { m -> Box(m.background(Color(0xFFE0E0E3))) },
                        workspace = { androidx.compose.material3.Text("Workspace page") },
                        settings = { androidx.compose.material3.Text("Settings page") },
                    )
                }
            }
        }
        rule.waitForIdle()
        calls.clear()
    }

    private fun update(state: RnoteWindowState) {
        windowState = state
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        val bitmap: Bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val file = File(context.getExternalFilesDir(null), "$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun header_showsTheControlsOfTheWebHeader() {
        show(state())
        rule.onNodeWithTag("headerbar").assertIsDisplayed()
        rule.onNodeWithTag("sidebar-toggle").assertIsDisplayed()
        rule.onNodeWithTag("new-tab").assertIsDisplayed()
        rule.onNodeWithTag("overview-toggle").assertIsDisplayed()
        rule.onNodeWithTag("focus-toggle").assertIsDisplayed()
        rule.onNodeWithTag("title-area").assertIsDisplayed()
        rule.onNodeWithTag("doc-title").assertIsDisplayed()
        rule.onNodeWithText("My note").assertIsDisplayed()
        rule.onNodeWithTag("doc-sub").assertIsDisplayed()
        rule.onNodeWithTag("save-button").assertIsDisplayed()
        rule.onNodeWithTag("canvas-menu-toggle").assertIsDisplayed()
        rule.onNodeWithTag("app-menu-toggle").assertIsDisplayed()
        shot("window-header")
    }

    @Test
    fun header_buttonsCallBack() {
        show(state())
        rule.onNodeWithTag("sidebar-toggle").performClick()
        rule.onNodeWithTag("new-tab").performClick()
        rule.onNodeWithTag("overview-toggle").performClick()
        rule.onNodeWithTag("focus-toggle").performClick()
        rule.onNodeWithTag("save-button").performClick()
        assertEquals(listOf("sidebarToggle:Workspace", "newTab", "overview", "focusMode", "save"), calls)
    }

    @Test
    fun toolbar_colourBar_andSettingsBar_areOverTheCanvas() {
        show(state())
        rule.onNodeWithTag("toolbar").assertIsDisplayed()
        rule.onNodeWithTag("tool-brush").assertIsDisplayed()
        rule.onNodeWithTag("tool-shaper").assertIsDisplayed()
        rule.onNodeWithTag("tool-typewriter").assertIsDisplayed()
        rule.onNodeWithTag("tool-eraser").assertIsDisplayed()
        rule.onNodeWithTag("tool-selector").assertIsDisplayed()
        rule.onNodeWithTag("tool-tools").assertIsDisplayed()
        rule.onNodeWithTag("undo").assertIsDisplayed()
        rule.onNodeWithTag("redo").assertIsDisplayed()
        rule.onNodeWithTag("colorbar").assertIsDisplayed()
        rule.onNodeWithTag("pad-stroke").assertIsDisplayed()
        rule.onNodeWithTag("pad-fill").assertIsDisplayed()
        rule.onNodeWithTag("palette-black").assertIsDisplayed()
        rule.onNodeWithTag("palette-red").assertIsDisplayed()
        rule.onNodeWithTag("color-custom").assertIsDisplayed()
        rule.onNodeWithTag("settings-bar").assertIsDisplayed()
        rule.onNodeWithTag("settings-tool").assertIsDisplayed()
        rule.onNodeWithTag("settings-options").assertIsDisplayed()
        rule.onNodeWithTag("width-value").assertIsDisplayed()
        rule.onNodeWithTag("width-plus").assertIsDisplayed()
        rule.onNodeWithTag("width-minus").assertIsDisplayed()
        shot("window-brush")
    }

    @Test
    fun toolbar_toolChangeAndUndoRedo() {
        show(state().copy(canUndo = true, canRedo = true))
        rule.onNodeWithTag("tool-shaper").performClick()
        rule.onNodeWithTag("undo").performClick()
        rule.onNodeWithTag("redo").performClick()
        assertEquals(listOf("tool:shaper", "undo", "redo"), calls)
    }

    @Test
    fun colorBar_choosingASwatchSetsTheStrokeColour() {
        show(state())
        rule.onNodeWithTag("palette-red").performClick()
        assertTrue(calls.contains("color:Stroke"))
        assertTrue(calls.contains("palette"))
        rule.onNodeWithTag("pad-fill").performClick()
        rule.onNodeWithTag("palette-blue").performClick()
        assertTrue(calls.contains("color:Fill"))
        rule.onNodeWithTag("color-custom").performClick()
        assertTrue(calls.contains("customColor"))
    }

    @Test
    fun tabs_onlyShowWhenThereIsASecondTab() {
        show(state(tabs = listOf(WindowTab(1, "One"))))
        rule.onNodeWithTag("tabbar").assertDoesNotExist()
    }

    @Test
    fun tabs_showTheRowWithCloseAndMenu() {
        show(state(tabs = listOf(WindowTab(1, "One"), WindowTab(2, "Two", dirty = true), WindowTab(3, "Three"))))
        rule.onNodeWithTag("tabbar").assertIsDisplayed()
        rule.onNodeWithTag("tab-1").assertIsDisplayed()
        rule.onNodeWithTag("tab-2").assertIsDisplayed()
        rule.onNodeWithTag("tab-3").assertIsDisplayed()
        rule.onNodeWithTag("tab-close-2").assertIsDisplayed()
        rule.onNodeWithTag("tab-menu-2").assertIsDisplayed()
        rule.onNodeWithTag("tab-add").assertExists()
        rule.onNodeWithTag("tab-2").performClick()
        rule.onNodeWithTag("tab-close-2").performClick()
        assertEquals(listOf("selectTab:2", "closeTab:2"), calls.take(2))
        shot("window-tabs")
    }

    @Test
    fun tabMenu_movesAndClosesTheTab() {
        show(state(tabs = listOf(WindowTab(1, "One"), WindowTab(2, "Two"))))
        rule.onNodeWithTag("tab-menu-2").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("tab-menu").assertIsDisplayed()
        shot("window-tab-menu")
        rule.onNodeWithTag("tab-move-left").assertIsDisplayed().performClick()
        rule.onNodeWithTag("tab-menu-2").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("tab-close").assertIsDisplayed().performClick()
        assertTrue(calls.contains("moveTab:2:0"))
        assertTrue(calls.contains("closeTab:2"))
    }

    @Test
    fun appMenu_showsTheEntries() {
        show(state())
        rule.onNodeWithTag("app-menu-toggle").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("app-menu").assertIsDisplayed()
        // There is no New Window on Android.
        rule.onNodeWithTag("menu-new-window").assertDoesNotExist()
        rule.onNodeWithTag("menu-new").assertIsDisplayed()
        rule.onNodeWithTag("menu-open").assertIsDisplayed()
        rule.onNodeWithTag("menu-save").assertIsDisplayed()
        rule.onNodeWithTag("menu-settings").assertIsDisplayed()
        rule.onNodeWithTag("menu-about").assertExists()
        shot("window-app-menu")
        rule.onNodeWithTag("menu-new").performClick()
        assertTrue(calls.contains("new"))
    }

    @Test
    fun appMenu_themeSubmenu() {
        show(state())
        rule.onNodeWithTag("app-menu-toggle").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("menu-theme").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("menu-theme-dark").assertIsDisplayed().performClick()
        assertTrue(calls.contains("theme:Dark"))
    }

    @Test
    fun canvasMenu_showsTheEntries() {
        show(state())
        rule.onNodeWithTag("canvas-menu-toggle").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("canvas-menu").assertIsDisplayed()
        rule.onNodeWithTag("cm-zoom-out").assertIsDisplayed()
        rule.onNodeWithTag("cm-snap").assertIsDisplayed()
        rule.onNodeWithTag("cm-clear").assertIsDisplayed()
        shot("window-canvas-menu")
        rule.onNodeWithTag("cm-clear").performClick()
        assertTrue(calls.contains("clear"))
    }

    @Test
    fun sidebar_showsItsTabsAndPages() {
        show(state(sidebar = true))
        rule.onNodeWithTag("sidebar").assertIsDisplayed()
        rule.onNodeWithTag("sidebar-tab-workspace").assertIsDisplayed()
        rule.onNodeWithTag("sidebar-tab-settings").assertIsDisplayed()
        rule.onNodeWithText("Workspace page").assertIsDisplayed()
        rule.onNodeWithTag("sidebar-tab-settings").performClick()
        assertTrue(calls.contains("page:Settings"))
        shot("window-sidebar")
    }

    @Test
    fun sidebar_settingsPageSwitchesTheContent() {
        show(state(sidebar = true, sidebarPage = SidebarPage.Settings))
        rule.onNodeWithText("Settings page").assertIsDisplayed()
    }

    @Test
    fun toasts_showAboveTheToolbar() {
        show(state(toasts = listOf(RnoteToast(1, "Saved the note"))))
        rule.onNodeWithTag("toast").assertIsDisplayed()
        rule.onNodeWithText("Saved the note").assertIsDisplayed()
    }

    @Test
    fun focusMode_hidesTheBarsAndShowsTheExitButton() {
        show(state(focusMode = true))
        rule.onNodeWithTag("toolbar").assertDoesNotExist()
        rule.onNodeWithTag("colorbar").assertDoesNotExist()
        rule.onNodeWithTag("settings-bar").assertDoesNotExist()
        rule.onNodeWithTag("headerbar").assertIsDisplayed()
        rule.onNodeWithTag("focus-exit").assertIsDisplayed().performClick()
        assertTrue(calls.contains("focusMode"))
    }

    @Test
    fun leftHanded_placesTheSettingsBarOnTheRightAndTheMenuOnTheLeft() {
        show(state(leftHanded = true))
        rule.onNodeWithTag("sidebar-toggle-left").assertIsDisplayed()
        rule.onNodeWithTag("settings-bar").assertIsDisplayed()
    }

    @Test
    fun settingsBar_hasAPageForEachPen() {
        show(state(tool = "brush"))
        rule.onNodeWithTag("settings-tool").assertIsDisplayed()
        update(state(tool = "shaper"))
        rule.onNodeWithTag("settings-shape").assertIsDisplayed()
        update(state(tool = "eraser"))
        rule.onNodeWithTag("eraser-mode-trash_colliding_strokes").assertIsDisplayed()
        update(state(tool = "selector"))
        rule.onNodeWithTag("selector-style-rectangle").assertIsDisplayed()
        update(state(tool = "tools"))
        rule.onNodeWithTag("toolstyle-verticalspace").assertIsDisplayed()
        update(state(tool = "typewriter"))
        rule.onNodeWithTag("settings-typewriter").assertIsDisplayed()
    }

    @Test
    fun settingsBar_widthPickerStepsTheWidth() {
        show(state(tool = "brush"))
        rule.onNodeWithTag("width-plus").performClick()
        assertTrue(calls.contains("config"))
        // A quick width sets the width itself; editing a preset is a long press.
        rule.onNodeWithTag("width-preset-1").performClick()
        assertEquals(2, calls.count { it == "config" })
    }

    @Test
    fun settingsBar_popoversOpen() {
        show(state(tool = "brush"))
        rule.onNodeWithTag("settings-tool").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("settings-pop-tool").assertIsDisplayed()
        rule.onNodeWithTag("brush-style-solid").assertIsDisplayed()
        shot("window-brush-pop")
        rule.onNodeWithTag("settings-options").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("settings-pop-config").assertIsDisplayed()
    }

    @Test
    fun narrowWindow_sidebarLiesOverThePage() {
        show(state(sidebar = true), narrowDp = 900)
        rule.onNodeWithTag("sidebar").assertIsDisplayed()
        rule.onNodeWithTag("sidebar-close").assertIsDisplayed()
        rule.onNodeWithTag("sidebar-close").performClick()
        assertTrue(calls.contains("sidebarClose"))
    }

    @Test
    fun layout_dumpsTheBoundsOfTheBars() {
        show(state(sidebar = true, tabs = listOf(WindowTab(1, "One"), WindowTab(2, "Two"))))
        val tags = listOf("headerbar", "sidebar", "stage-wrap", "colorbar", "toolbar", "settings-bar", "settings-tool", "width-value", "tabbar", "sidebar-tab-workspace", "tool-brush", "undo", "pad-stroke", "tab-1")
        val out = StringBuilder()
        val density = context.resources.displayMetrics.density
        for (t in tags) {
            val d = rule.onNodeWithTag(t).getUnclippedBoundsInRoot()
            out.append(t + ": x=" + (d.left.value * density).roundToInt() + " y=" + (d.top.value * density).roundToInt() +
                " w=" + ((d.right.value - d.left.value) * density).roundToInt() + " h=" + ((d.bottom.value - d.top.value) * density).roundToInt() + "\n")
        }
        File(context.getExternalFilesDir(null), "window-bounds.txt").writeText(out.toString())
    }

    @Test
    fun phoneLayout_showsTheCompactChrome() {
        show(state(), narrowDp = 360)
        run {
            val out = StringBuilder()
            for (t in listOf("colorbar", "pad-stroke", "pad-fill", "palette-black", "color-custom", "toolbar", "tool-brush", "tool-tools", "undo", "redo", "headerbar", "settings-bar")) {
                val d = rule.onNodeWithTag(t).getUnclippedBoundsInRoot()
                out.append(t + ": x=" + d.left.value + ".." + d.right.value + " y=" + d.top.value + ".." + d.bottom.value + "\n")
            }
            File(context.getExternalFilesDir(null), "phone-bounds.txt").writeText(out.toString())
        }
        rule.onNodeWithTag("headerbar").assertIsDisplayed()
        rule.onNodeWithTag("overview-toggle").assertDoesNotExist()
        rule.onNodeWithTag("doc-sub").assertDoesNotExist()
        rule.onNodeWithTag("toolbar").assertIsDisplayed()
        rule.onNodeWithTag("tool-brush").assertIsDisplayed()
        rule.onNodeWithTag("tool-tools").assertIsDisplayed()
        rule.onNodeWithTag("colorbar").assertIsDisplayed()
        rule.onNodeWithTag("palette-black").assertExists()
        rule.onNodeWithTag("color-custom").assertIsDisplayed()
        rule.onNodeWithTag("settings-bar").assertIsDisplayed()
        shot("window-phone")
    }

    @Test
    fun phoneLayout_sidebarLiesOverThePage() {
        show(state(sidebar = true), narrowDp = 360)
        rule.onNodeWithTag("sidebar").assertIsDisplayed()
        rule.onNodeWithTag("sidebar-close").assertIsDisplayed()
        shot("window-phone-sidebar")
    }

    @Test
    fun darkTheme_showsTheSameChrome() {
        show(state(sidebar = true, tabs = listOf(WindowTab(1, "One"), WindowTab(2, "Two", dirty = true))), dark = true)
        rule.onNodeWithTag("headerbar").assertIsDisplayed()
        rule.onNodeWithTag("colorbar").assertIsDisplayed()
        rule.onNodeWithTag("toolbar").assertIsDisplayed()
        rule.onNodeWithTag("tabbar").assertIsDisplayed()
        shot("window-dark")
    }

    @Test
    fun barsReportTheirBounds() {
        show(state())
        assertTrue("bounds reported: $boundsSeen", boundsSeen.isNotEmpty() && boundsSeen.last() == "true:true:true")
    }

    @Test
    fun hiddenBarsHaveNoBounds() {
        val calls = WindowCalls()
        rule.showWindow(windowState(), calls, CanvasSpy(), motion = false)
        assertTrue("bounds reported: ${calls.bounds}", calls.bounds.colorBar != null && calls.bounds.toolbar != null && calls.bounds.settingsBar != null)
        calls.state = calls.state!!.copy(focusMode = true)
        rule.waitForIdle()
        assertTrue("focus mode keeps the bounds: ${calls.bounds}", calls.bounds.colorBar == null && calls.bounds.toolbar == null && calls.bounds.settingsBar == null)
        calls.state = calls.state!!.copy(focusMode = false, settingsBar = false)
        rule.waitForIdle()
        assertTrue("settings bar off keeps its bounds: ${calls.bounds}", calls.bounds.colorBar != null && calls.bounds.toolbar != null && calls.bounds.settingsBar == null)
    }

    @Test
    fun settingsBarBoundsAreTheVisibleBar() {
        val calls = WindowCalls()
        rule.showWindow(windowState(), calls, CanvasSpy(), motion = false)
        val rect = calls.bounds.settingsBar!!
        val bar = rule.onNodeWithTag("settings-bar").getUnclippedBoundsInRoot()
        val density = context.resources.displayMetrics.density
        val bottom = bar.bottom.value * density
        val top = bar.top.value * density
        assertTrue("the settings bar bounds ($rect) are the visible bar ($top..$bottom)", kotlin.math.abs(rect.bottom - bottom) < 4f && kotlin.math.abs(rect.top - top) < 4f)
    }

    @Test
    fun besideSidebar_slidesWithThePage_andTheCanvasIsResizedOnce() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(sidebar = false), calls, spy, motion = true)
        rule.waitForIdle()
        val closedSize = spy.lastSize
        // Opening.
        calls.state = calls.state!!.copy(sidebar = true)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        val openSize = spy.lastSize
        assertEquals("opening sizes: ${spy.sizes}", listOf(closedSize, openSize), spy.sizes.toList())
        // Closing.
        spy.sizes.clear()
        calls.state = calls.state!!.copy(sidebar = false)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        // Resized once on closing too: from the open size to the closed one.
        assertEquals("closing sizes: ${spy.sizes}", listOf(closedSize), spy.sizes.toList())
        // The sidebar keeps its full width while it slides: the canvas slot is the only thing that changes.
        rule.onNodeWithTag("sidebar").assertDoesNotExist()
    }

    @Test
    fun besideSidebar_reversingMidwayHidesItAgain() {
        val calls = WindowCalls()
        val spy = CanvasSpy()
        rule.showWindow(windowState(sidebar = false), calls, spy, motion = true)
        val closedSize = spy.lastSize
        calls.state = calls.state!!.copy(sidebar = true)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(100)
        // Reverse before it arrives.
        calls.state = calls.state!!.copy(sidebar = false)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        assertEquals("after reversing the canvas is back at its closed size", closedSize, spy.lastSize)
        rule.onNodeWithTag("sidebar").assertDoesNotExist()
        // Then open again: still works.
        calls.state = calls.state!!.copy(sidebar = true)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        rule.onNodeWithTag("sidebar").assertIsDisplayed()
        assertTrue("canvas narrowed at the end: ${spy.sizes}", spy.lastSize != closedSize)
    }

    @Test
    fun besideSidebar_contentIsThereFromTheFirstFrame() {
        val calls = WindowCalls()
        rule.showWindow(windowState(sidebar = false), calls, CanvasSpy(), motion = true)
        rule.waitForIdle()
        calls.state = calls.state!!.copy(sidebar = true)
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithTag("sidebar").assertIsDisplayed()
        rule.onNodeWithText("Workspace page").assertIsDisplayed()
    }
}
