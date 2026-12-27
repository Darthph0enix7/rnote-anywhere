package com.rnote.android.ui.window

import com.rnote.android.ui.components.MenuEntry

/** The entries of the app menu, after `menuEntries()` of `App.svelte`. */
internal fun appMenuEntries(state: RnoteWindowState, callbacks: RnoteWindowCallbacks, tiny: Boolean): List<MenuEntry> {
    val out = ArrayList<MenuEntry>()
    out += MenuEntry.Layout(
        id = "menu-layout",
        right = state.leftHanded,
        fullscreen = false,
        onSide = callbacks.onLeftHanded,
        onFullscreen = callbacks.onFullscreen,
    )
    out += MenuEntry.Separator("sep-layout")
    out += MenuEntry.Sub(
        id = "menu-theme",
        label = "Color Scheme",
        entries = listOf(
            MenuEntry.Item("menu-theme-system", "Follow System", checked = state.theme == WindowTheme.System, run = { callbacks.onTheme(WindowTheme.System) }),
            MenuEntry.Item("menu-theme-light", "Light", checked = state.theme == WindowTheme.Light, run = { callbacks.onTheme(WindowTheme.Light) }),
            MenuEntry.Item("menu-theme-dark", "Dark", checked = state.theme == WindowTheme.Dark, run = { callbacks.onTheme(WindowTheme.Dark) }),
        ),
    )
    if (state.developer) {
        out += MenuEntry.Sub(
            id = "menu-developer",
            label = "Developer Menu",
            entries = listOf(
                MenuEntry.Item("menu-visual-debug", "Visual Debugging", checked = state.visualDebug, run = { callbacks.onVisualDebug(!state.visualDebug) }),
                MenuEntry.Item("menu-export-state", "Export Engine State", run = callbacks.onExportEngineState),
                MenuEntry.Item("menu-export-config", "Export Engine Config", run = callbacks.onExportEngineConfig),
            ),
        )
    }
    out += MenuEntry.Item("menu-developer-mode", "Developer Mode", checked = state.developer, run = { callbacks.onDeveloperMode(!state.developer) })
    // No "New Window" on Android: two windows would edit the same notes and recovery files.
    out += MenuEntry.Separator("sep-files")
    out += MenuEntry.Item("menu-new", "New", run = callbacks.onNew)
    if (tiny) {
        out += MenuEntry.Item("menu-overview", "Tab Overview", run = callbacks.onOverview)
    }
    out += MenuEntry.Item("menu-open", "Open", run = callbacks.onOpen)
    out += MenuEntry.Item("menu-save", "Save", run = callbacks.onSave)
    out += MenuEntry.Item("menu-save-as", "Save As", run = callbacks.onSaveAs)
    out += MenuEntry.Separator("sep-transfer")
    out += MenuEntry.Item("menu-print", "Print", run = callbacks.onPrint)
    out += MenuEntry.Item("menu-import", "Import File", run = callbacks.onImportFile)
    out += MenuEntry.Sub(
        id = "menu-clipboard",
        label = "Clipboard",
        entries = listOf(
            MenuEntry.Item("menu-copy", "Copy", icon = "duplicate", run = callbacks.onCopy),
            MenuEntry.Item("menu-cut", "Cut", run = callbacks.onCut),
            MenuEntry.Item("menu-paste", "Paste", run = callbacks.onPaste),
        ),
    )
    out += MenuEntry.Sub(
        id = "menu-export",
        label = "Export…",
        entries = listOf(
            MenuEntry.Item("menu-export-doc", "Export Document", run = { callbacks.onExport(WindowExport.Document) }),
            MenuEntry.Item("menu-export-pages", "Export Document Pages", run = { callbacks.onExport(WindowExport.Pages) }),
            MenuEntry.Item("menu-export-sel", "Export Selection", disabled = !state.hasSelection, run = { callbacks.onExport(WindowExport.Selection) }),
        ),
    )
    out += MenuEntry.Separator("sep-app")
    out += MenuEntry.Item("menu-settings", "Settings", run = callbacks.onSettings)
    out += MenuEntry.Item("menu-shortcuts", "Keyboard Shortcuts", run = callbacks.onShortcuts)
    out += MenuEntry.Item("menu-donate", "Donate 💝", run = callbacks.onDonate)
    out += MenuEntry.Item("menu-about", "About Rnote", run = callbacks.onAbout)
    return out
}

/** The entries of the canvas menu. */
internal fun canvasMenuEntries(state: RnoteWindowState, callbacks: RnoteWindowCallbacks): List<MenuEntry> = listOf(
    MenuEntry.Zoom(
        id = "cm-zoom",
        value = state.zoom,
        onOut = callbacks.onZoomOut,
        onReset = callbacks.onZoomReset,
        onIn = callbacks.onZoomIn,
        onFit = callbacks.onZoomFit,
    ),
    MenuEntry.Pages(
        id = "cm-pages",
        enabled = state.fixedSize,
        onRemove = callbacks.onRemovePage,
        onAdd = callbacks.onAddPage,
        onResize = callbacks.onResizeFit,
    ),
    MenuEntry.Separator("sep-canvas-1"),
    MenuEntry.Item("cm-snap", "Snap Positions", checked = state.config.snapPositions, run = { callbacks.onSnapPositions(!state.config.snapPositions) }),
    MenuEntry.Item("cm-borders", "Respect Borders When Pasting", checked = state.respectBorders, run = { callbacks.onRespectBorders(!state.respectBorders) }),
    MenuEntry.Item("cm-sounds", "Pen Sounds", checked = state.config.penSounds, run = { callbacks.onPenSounds(!state.config.penSounds) }),
    MenuEntry.Item("cm-touch", "Draw With Touch Input", checked = state.touchDrawing, run = { callbacks.onTouchDrawing(!state.touchDrawing) }),
    MenuEntry.Item("cm-pinch", "Block Pinch to Zoom", checked = state.blockPinchZoom, run = { callbacks.onBlockPinchZoom(!state.blockPinchZoom) }),
    MenuEntry.Separator("sep-canvas-2"),
    MenuEntry.Item("cm-origin", "Return to Origin Page", run = callbacks.onReturnToOrigin),
    MenuEntry.Item("cm-clear", "Clear Document", run = callbacks.onClearDocument),
)

/** The entries of a tab's menu (Move Left, Move Right, Close). */
internal fun tabMenuEntries(state: RnoteWindowState, callbacks: RnoteWindowCallbacks, id: Long): List<MenuEntry> {
    val index = state.tabs.indexOfFirst { it.id == id }
    return listOf(
        MenuEntry.Item("tab-move-left", "Move Left", icon = "left", disabled = index <= 0, run = { callbacks.onMoveTab(id, index - 1) }),
        MenuEntry.Item("tab-move-right", "Move Right", icon = "right", disabled = index >= state.tabs.size - 1, run = { callbacks.onMoveTab(id, index + 1) }),
        MenuEntry.Item("tab-close", "Close", icon = "close", run = { callbacks.onCloseTab(id) }),
    )
}

/** The entries of the context menu of the page. */
internal fun contextMenuEntries(callbacks: RnoteWindowCallbacks): List<MenuEntry> = listOf(
    MenuEntry.Item("menu-copy", "Copy", icon = "duplicate", run = callbacks.onCopy),
    MenuEntry.Item("menu-cut", "Cut", run = callbacks.onCut),
    MenuEntry.Item("menu-paste", "Paste", run = callbacks.onPaste),
    MenuEntry.Separator("sep-context"),
    MenuEntry.Item("ctx-select-all", "Select All", icon = "selector", run = callbacks.onSelectAll),
)
