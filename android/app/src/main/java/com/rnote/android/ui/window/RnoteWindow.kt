package com.rnote.android.ui.window

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.components.RnoteAnchor
import com.rnote.android.ui.components.RnoteButton
import com.rnote.android.ui.components.RnoteMenu
import com.rnote.android.ui.components.RnoteToastStack
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.LocalRnoteMotion
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteShadows
import com.rnote.android.ui.theme.rnoteShadow
import com.rnote.android.ui.theme.sidebarWidth

/**
 * The main window of the app, after `App.svelte`: the header, the tab bar,
 * the sidebar with its two pages, the drawing area with the floating bars over
 * it (colour bar, tool bar, settings bar), focus mode, the left-handed layout,
 * the menus and the toasts. Everything comes from [state] and [callbacks]; the
 * content of the drawing area, the sidebar pages and the dialogs come from
 * slots. It knows nothing about the engine, the canvas or storage.
 */
@Composable
fun RnoteWindow(
    state: RnoteWindowState,
    callbacks: RnoteWindowCallbacks,
    canvas: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    workspace: @Composable () -> Unit = {},
    settings: @Composable () -> Unit = {},
    overlay: @Composable () -> Unit = {},
    /** The safe area the content stays inside: the system bars and the display cutout, not the keyboard. */
    safeInsets: WindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
) {
    val colors = LocalRnoteColors.current
    val motion = LocalRnoteMotion.current
    val density = LocalDensity.current

    val onSidebarClose by rememberUpdatedState(callbacks.onSidebarClose)

    var menu by remember { mutableStateOf<WindowMenu?>(null) }
    var menuAnchor by remember { mutableStateOf<RnoteAnchor?>(null) }
    val canvasAnchor = remember { RnoteAnchor() }
    val headerAppAnchor = remember { RnoteAnchor() }
    val sidebarAppAnchor = remember { RnoteAnchor() }
    val tabAnchors = remember { mutableStateMapOf<Long, RnoteAnchor>() }
    fun tabAnchor(id: Long): RnoteAnchor = tabAnchors.getOrPut(id) { RnoteAnchor() }

    var colorBarRect by remember { mutableStateOf<Rect?>(null) }
    var toolbarRect by remember { mutableStateOf<Rect?>(null) }
    var settingsBarRect by remember { mutableStateOf<Rect?>(null) }
    // A bar that is no longer shown has no bounds; the live ink is not cut out there.
    LaunchedEffect(state.focusMode) {
        if (state.focusMode) {
            colorBarRect = null
            toolbarRect = null
            settingsBarRect = null
        }
    }
    LaunchedEffect(state.settingsBar) {
        if (!state.settingsBar) settingsBarRect = null
    }
    LaunchedEffect(colorBarRect, toolbarRect, settingsBarRect) {
        callbacks.onBarsBounds(WindowBarBounds(colorBarRect, toolbarRect, settingsBarRect))
    }

    fun openMenu(kind: WindowMenu, anchor: RnoteAnchor) {
        if (menu == kind) {
            menu = null
        } else {
            if (state.contextMenuAt != null) callbacks.onContextMenuClosed()
            menuAnchor = anchor
            menu = kind
        }
    }

    fun closeMenu() {
        menu = null
        if (state.contextMenuAt != null) callbacks.onContextMenuClosed()
    }

    val popups = remember { mutableStateListOf<() -> Unit>() }
    // The sidebar is over the page (narrow window): set inside the layout.
    var sidebarOverNow by remember { mutableStateOf(false) }

    /** Back or Escape: an open popup or menu, the sidebar over the page, focus mode. */
    fun handleBack(): Boolean {
        if (popups.isNotEmpty()) {
            popups.last()()
            return true
        }
        if (menu != null || state.contextMenuAt != null) {
            closeMenu()
            return true
        }
        if (sidebarOverNow) {
            onSidebarClose()
            return true
        }
        if (state.focusMode) {
            callbacks.onFocusMode()
            return true
        }
        return false
    }
    // Back is only taken when there is something to close; otherwise it is left to the app.
    val backEnabled = popups.isNotEmpty() || menu != null || state.contextMenuAt != null || sidebarOverNow || state.focusMode
    androidx.activity.compose.BackHandler(enabled = backEnabled) { handleBack() }

    androidx.compose.runtime.CompositionLocalProvider(
        com.rnote.android.ui.components.LocalRnotePopups provides popups,
    ) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.appBg)
            .testTag("window")
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                    handleBack()
                } else {
                    false
                }
            },
    ) {
        val width = maxWidth
        val windowPx = IntSize(constraints.maxWidth, constraints.maxHeight)
        val narrow = width <= RnoteDimens.narrowMaxWidth
        val compact = width <= RnoteDimens.compactMaxWidth
        val tiny = width <= RnoteDimens.tinyMaxWidth
        val showBars = !state.focusMode
        val sidebarShown = state.sidebar && showBars
        val sidebarOver = sidebarShown && narrow
        val fullSideWidth = sidebarWidth(width)
        val overWidth = minOf(fullSideWidth, width * 0.92f)

        // Beside the page the sidebar and the page move together; over the page only the sidebar moves.
        // The sidebar keeps its full width and slides: the layout (and so the drawing area)
        // changes once per animation, when the sidebar is fully in or fully out (MOTION.md).
        val besideTarget = if (sidebarShown && !narrow) 1f else 0f
        val beside by animateFloatAsState(besideTarget, motion.tween(RnoteMotion.SIDEBAR_MS, RnoteMotion.SidebarEasing), label = "sidebarBeside")
        val besideShown = !narrow && (sidebarShown || beside > 0.001f)
        val laidOut = beside >= 0.999f
        val sidePx = with(density) { fullSideWidth.toPx() }
        val pageShift = if (laidOut) beside * sidePx - sidePx else beside * sidePx
        val sideShift = (beside - 1f) * sidePx
        val overTarget = if (sidebarOver) 1f else 0f
        val over by animateFloatAsState(overTarget, motion.tween(RnoteMotion.SIDEBAR_MS, RnoteMotion.SidebarEasing), label = "sidebarOver")
        // While the shade fades out, the sidebar is gone already: the shade must
        // not block input then (MOTION.md).
        val shadeBlocks = sidebarOver
        sidebarOverNow = sidebarOver

        val sidebar: @Composable (Modifier) -> Unit = { m ->
            WindowSidebar(
                page = state.sidebarPage,
                narrow = narrow,
                leftHanded = state.leftHanded,
                appMenuOpen = menu == WindowMenu.App,
                onPage = callbacks.onSidebarPage,
                onClose = callbacks.onSidebarClose,
                onAppMenu = { openMenu(WindowMenu.App, sidebarAppAnchor) },
                appAnchor = sidebarAppAnchor,
                modifier = m,
                workspace = workspace,
                settings = settings,
            )
        }

        // The window is edge to edge: the header colour goes up to the top edge, and
        // everything (header, sidebar, bars, toasts) stays inside the safe area: the
        // system bars and the display cutout, not the keyboard (the drawing area is
        // not resized by the keyboard; a field being edited keeps itself visible).
        val safe = safeInsets
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsTopHeight(safe.only(WindowInsetsSides.Top))
                    .background(colors.headerBg)
                    .testTag("header-edge"),
            )
            Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(safe)) {
            // The sidebar beside the page: its place in the layout is there once the
            // animation is done; until then it and the page slide together with a shift.
            if (besideShown && !state.leftHanded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .width(fullSideWidth)
                        .fillMaxHeight()
                        .graphicsLayer { translationX = sideShift },
                ) {
                    Row(Modifier.fillMaxSize()) {
                        sidebar(Modifier.weight(1f))
                        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.borderSoft))
                    }
                }
            }
            if (besideShown && state.leftHanded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .width(fullSideWidth)
                        .fillMaxHeight()
                        .graphicsLayer { translationX = -sideShift },
                ) {
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.borderSoft))
                        sidebar(Modifier.weight(1f))
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = if (laidOut && !state.leftHanded && !sidebarOver) fullSideWidth else 0.dp,
                        end = if (laidOut && state.leftHanded && !sidebarOver) fullSideWidth else 0.dp,
                    )
                    .graphicsLayer { translationX = if (state.leftHanded) -pageShift else pageShift },
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    WindowHeader(
                        state = state,
                        callbacks = callbacks,
                        compact = compact,
                        tiny = tiny,
                        menuInSidebar = sidebarShown && !narrow,
                        appMenuOpen = menu == WindowMenu.App,
                        canvasMenuOpen = menu == WindowMenu.Canvas,
                        canvasAnchor = canvasAnchor,
                        appAnchor = headerAppAnchor,
                        onSidebarToggle = { callbacks.onSidebarToggle(state.sidebarPage) },
                        onNewTab = callbacks.onNewTab,
                        onOverview = callbacks.onOverview,
                        onFocusMode = callbacks.onFocusMode,
                        onSave = callbacks.onSave,
                        onCanvasMenu = { openMenu(WindowMenu.Canvas, canvasAnchor) },
                        onAppMenu = { openMenu(WindowMenu.App, headerAppAnchor) },
                    )
                    WindowHairline()
                    if (showBars) {
                        WindowTabBar(
                            tabs = state.tabs,
                            activeId = state.activeTab,
                            motion = motion,
                            compact = compact,
                            onSelect = callbacks.onSelectTab,
                            onClose = callbacks.onCloseTab,
                            onMenu = { id, anchor -> openMenu(WindowMenu.Tab(id), anchor) },
                            onNewTab = callbacks.onNewTab,
                            onMove = callbacks.onMoveTab,
                            tabAnchors = ::tabAnchor,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("stage-wrap"),
                    ) {
                        // A touch on the page takes the focus off a field being edited: its value
                        // is taken over before the stroke is drawn (Compose does not do that itself).
                        val focusManager = LocalFocusManager.current
                        canvas(
                            Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                                            if (ev.type == PointerEventType.Press && !ev.changes.all { it.isConsumed }) {
                                                if (ev.changes.any { it.changedToDown() }) {
                                                    focusManager.clearFocus()
                                                }
                                            }
                                        }
                                    }
                                },
                        )
                        if (showBars) {
                            WindowColorBar(
                                palette = state.palette,
                                windowSize = windowPx,
                                compact = compact,
                                onPalette = callbacks.onPalette,
                                onColorChanged = callbacks.onColorChanged,
                                onCustomColor = callbacks.onCustomColor,
                                onToast = callbacks.onToast,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = RnoteDimens.colorBarTop)
                                    .onGloballyPositioned { colorBarRect = it.boundsInWindow() },
                            )
                            WindowToolbar(
                                tool = state.tool,
                                canUndo = state.canUndo,
                                canRedo = state.canRedo,
                                compact = compact,
                                tiny = tiny,
                                onTool = callbacks.onTool,
                                onUndo = callbacks.onUndo,
                                onRedo = callbacks.onRedo,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = RnoteDimens.toolBarBottomTouch)
                                    .onGloballyPositioned { toolbarRect = it.boundsInWindow() },
                            )
                            if (state.settingsBar) {
                                WindowSettingsBar(
                                    tool = state.tool,
                                    config = state.config,
                                    slots = state.slots,
                                    fonts = state.fonts,
                                    leftHanded = state.leftHanded,
                                    windowSize = windowPx,
                                    onConfig = callbacks.onConfig,
                                    onSlots = callbacks.onSlots,
                                    onTextFormat = callbacks.onTextFormat,
                                    onInsertText = callbacks.onInsertText,
                                    onSelection = callbacks.onSelection,
                                    modifier = Modifier
                                        .align(if (state.leftHanded) Alignment.BottomEnd else Alignment.BottomStart)
                                        .fillMaxHeight()
                                        .padding(
                                            top = RnoteDimens.settingsBarTop,
                                            bottom = RnoteDimens.settingsBarBottom,
                                            start = if (state.leftHanded) 0.dp else RnoteDimens.settingsBarMargin,
                                            end = if (state.leftHanded) RnoteDimens.settingsBarMargin else 0.dp,
                                        )
                                        // The keyboard does not resize the canvas; the bar with the
                                        // fields and its popovers stays above the keyboard.
                                        .imePadding(),
                                    onBounds = { settingsBarRect = it },
                                )
                            }
                        }
                    }
                }
            }

            // The sidebar over the page (narrow windows): a shade behind it and the sidebar sliding in.
            if (sidebarOver) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = over }
                        .background(colors.scrim)
                        .testTag("shade")
                        // The shade sees the tap itself; in the Final pass the touch is
                        // consumed, so it never reaches the page below the shade. Only
                        // while the sidebar is open: a shade that slides out blocks nothing.
                        .then(if (shadeBlocks) Modifier.keepTouchesAfterHandlers() else Modifier)
                        .pointerInput(Unit) { detectTapGestures { onSidebarClose() } },
                )
                val shift = with(density) { overWidth.toPx() } * (1f - over)
                Box(
                    modifier = Modifier
                        .align(if (state.leftHanded) Alignment.CenterEnd else Alignment.CenterStart)
                        .width(overWidth)
                        .fillMaxHeight()
                        .graphicsLayer { translationX = if (state.leftHanded) shift else -shift }
                        .rnoteShadow(RnoteDimens.radiusColorBar, RnoteShadows.Shadow2),
                ) {
                    sidebar(Modifier.fillMaxSize())
                }
            }
            if (!showBars) {
                RnoteButton(
                    text = "Show bars",
                    onClick = callbacks.onFocusMode,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                        .alpha(0.6f)
                        .keepTouches()
                        .testTag("focus-exit"),
                )
            }

            RnoteToastStack(
                toasts = state.toasts,
                onDismiss = callbacks.onDismissToast,
                onAction = callbacks.onToastAction,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = RnoteDimens.toolbarSpace + RnoteDimens.toastBottomGap),
            )

            val contextMenu = state.contextMenuAt
            if (contextMenu != null) {
                val pointAnchor = remember(contextMenu) {
                    RnoteAnchor().also {
                        it.bounds = Rect(contextMenu.x, contextMenu.y, contextMenu.x, contextMenu.y)
                        it.placed = true
                    }
                }
                RnoteMenu(
                    anchor = pointAnchor,
                    windowSize = windowPx,
                    title = "Note menu",
                    entries = contextMenuEntries(callbacks),
                    onClose = { callbacks.onContextMenuClosed() },
                    width = 210.dp,
                    arrow = false,
                    testTag = "context-menu",
                )
            } else {
                val open = menu
                val anchor = menuAnchor
                if (open != null && anchor != null) {
                    val title = when (open) {
                        WindowMenu.App -> "Main menu"
                        WindowMenu.Canvas -> "Canvas menu"
                        is WindowMenu.Tab -> "Tab menu"
                        else -> "Note menu"
                    }
                    val entries = when (open) {
                        WindowMenu.App -> appMenuEntries(state, callbacks, tiny)
                        WindowMenu.Canvas -> canvasMenuEntries(state, callbacks)
                        is WindowMenu.Tab -> tabMenuEntries(state, callbacks, open.id)
                        else -> contextMenuEntries(callbacks)
                    }
                    val menuWidth = when (open) {
                        WindowMenu.Canvas -> 300.dp
                        WindowMenu.App -> 264.dp
                        else -> 210.dp
                    }
                    val tag = when (open) {
                        WindowMenu.App -> "app-menu"
                        WindowMenu.Canvas -> "canvas-menu"
                        is WindowMenu.Tab -> "tab-menu"
                        else -> "context-menu"
                    }
                    RnoteMenu(
                        anchor = anchor,
                        windowSize = windowPx,
                        title = title,
                        entries = entries,
                        onClose = { closeMenu() },
                        width = menuWidth,
                        testTag = tag,
                    )
                }
            }

            overlay()
            }
        }
    }
    }
}
