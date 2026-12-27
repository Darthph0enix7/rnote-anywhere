package com.rnote.android.ui.window

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.RnoteToast
import com.rnote.android.ui.settings.EngineConfig
import com.rnote.android.ui.theme.RnoteTheme

/** What the canvas slot saw: pointer events that reached it. */
class CanvasSpy {
    var pointerEvents by mutableStateOf(0)
    var sizes by mutableStateOf(ArrayList<String>())
    var lastSize by mutableStateOf("")
    fun record(size: androidx.compose.ui.unit.IntSize) {
        val t = "${size.width}x${size.height}"
        if (t != lastSize) {
            lastSize = t
            sizes.add(t)
        }
    }
}

/** Collects what the window asked the app to do. */
class WindowCalls {
    val list = java.util.Collections.synchronizedList(ArrayList<String>())
    var bounds = WindowBarBounds()
    var state by mutableStateOf<RnoteWindowState?>(null)

    fun callbacks(motion: Boolean = true) = RnoteWindowCallbacks(
        onSidebarToggle = { list += "sidebarToggle:$it" },
        onSidebarPage = { list += "page:$it" },
        onSidebarClose = { list += "sidebarClose" },
        onNewTab = { list += "newTab" },
        onOverview = { list += "overview" },
        onFocusMode = { list += "focusMode"; state = state?.copy(focusMode = !(state?.focusMode ?: false)) },
        onSave = { list += "save" },
        onSelectTab = { list += "selectTab:$it" },
        onCloseTab = { list += "closeTab:$it" },
        onMoveTab = { id, to -> list += "moveTab:$id:$to" },
        onTool = { list += "tool:$it"; state = state?.copy(tool = it) },
        onUndo = { list += "undo" },
        onRedo = { list += "redo" },
        onPalette = { list += "palette"; state = state?.copy(palette = it) },
        onColorChanged = { target, _ -> list += "color:$target" },
        onCustomColor = { list += "customColor" },
        onToast = { list += "toast:$it" },
        onConfig = { list += "config"; state = state?.copy(config = it) },
        onSlots = { list += "slots"; state = state?.copy(slots = it) },
        onTextFormat = { list += "format:$it" },
        onInsertText = { list += "insert:$it" },
        onSelection = { list += "selection:$it" },
        onLeftHanded = { list += "leftHanded:$it" },
        onTheme = { list += "theme:$it" },
        onNew = { list += "new" },
        onOpen = { list += "open" },
        onShortcuts = { list += "shortcuts" },
        onAbout = { list += "about" },
        onSnapPositions = { list += "snap:$it" },
        onClearDocument = { list += "clear" },
        onDismissToast = { list += "dismiss:$it" },
        onBarsBounds = { bounds = it; list += "bounds:${it.colorBar != null}:${it.toolbar != null}:${it.settingsBar != null}" },
    )
}

fun windowState(
    tabs: List<WindowTab> = listOf(WindowTab(1, "New note")),
    sidebar: Boolean = false,
    tool: String = "brush",
    focusMode: Boolean = false,
    leftHanded: Boolean = false,
    toasts: List<RnoteToast> = emptyList(),
    sidebarPage: SidebarPage = SidebarPage.Workspace,
    settingsBar: Boolean = true,
    activeTab: Long = tabs.firstOrNull()?.id ?: 0,
) = RnoteWindowState(
    title = "My note",
    subtitle = "My Notes",
    dirty = true,
    canSave = true,
    tabs = tabs,
    activeTab = activeTab,
    tool = tool,
    sidebar = sidebar,
    sidebarPage = sidebarPage,
    focusMode = focusMode,
    leftHanded = leftHanded,
    toasts = toasts,
    settingsBar = settingsBar,
    config = EngineConfig.default(),
)

/**
 * Shows the window with a canvas slot that counts what reaches it and logs
 * the sizes it is laid out with. Returns the state holder and the spy.
 */
fun ComposeContentTestRule.showWindow(
    initial: RnoteWindowState,
    calls: WindowCalls = WindowCalls(),
    spy: CanvasSpy = CanvasSpy(),
    widthDp: Int? = null,
    heightDp: Int? = null,
    dark: Boolean = false,
    motion: Boolean = true,
    sidebarContent: @Composable () -> Unit = { Text("Workspace page") },
    safeInsets: androidx.compose.foundation.layout.WindowInsets? = null,
) {
    calls.state = initial
    val outer = initial
    setContent {
        val s = calls.state ?: return@setContent
        RnoteTheme(darkTheme = dark, reducedMotion = !motion) {
            Box(
                modifier = if (widthDp != null || heightDp != null) {
                    Modifier
                        .then(if (widthDp != null) Modifier.width(widthDp.dp) else Modifier.fillMaxSize())
                        .then(if (heightDp != null) Modifier.height(heightDp.dp) else Modifier.height(800.dp))
                        .background(Color.LightGray)
                } else {
                    Modifier.fillMaxSize().background(Color.LightGray)
                },
            ) {
                RnoteWindow(
                    state = s,
                    callbacks = calls.callbacks(motion),
                    canvas = { m ->
                        Box(
                            m
                                .background(Color(0xFFE0E0E3))
                                .testTag("canvas")
                                .onGloballyPositioned { spy.record(it.size) }
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                                            spy.pointerEvents += ev.changes.size
                                        }
                                    }
                                },
                        )
                    },
                    workspace = sidebarContent,
                    settings = { Text("Settings page") },
                    safeInsets = safeInsets ?: WindowInsets.systemBars.union(WindowInsets.displayCutout),
                )
            }
        }
    }
    waitForIdle()
    calls.state = outer
    waitForIdle()
    calls.list.clear()
}
