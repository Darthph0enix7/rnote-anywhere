package com.rnote.android.ui.window

import androidx.compose.runtime.Immutable
import com.rnote.android.ui.settings.EngineConfig
import com.rnote.android.ui.settings.PaletteState
import com.rnote.android.ui.settings.PenSlots
import com.rnote.android.ui.settings.RnoteColor

/**
 * What the window asks the caller to do. Every action of the web app's App,
 * Header, TabBar, Toolbar, ColorBar, SettingsBar and Sidebar is one field;
 * the default does nothing.
 */
@Immutable
class RnoteWindowCallbacks(
    // Header
    val onSidebarToggle: (SidebarPage) -> Unit = {},
    val onSidebarPage: (SidebarPage) -> Unit = {},
    val onSidebarClose: () -> Unit = {},
    val onNewTab: () -> Unit = {},
    val onOverview: () -> Unit = {},
    val onFocusMode: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onSaveAs: () -> Unit = {},
    val onZoomOut: () -> Unit = {},
    val onZoomReset: () -> Unit = {},
    val onZoomIn: () -> Unit = {},
    val onZoomFit: () -> Unit = {},
    val onAddPage: () -> Unit = {},
    val onRemovePage: () -> Unit = {},
    val onResizeFit: () -> Unit = {},
    val onFullscreen: () -> Unit = {},

    // Tabs
    val onSelectTab: (Long) -> Unit = {},
    val onCloseTab: (Long) -> Unit = {},
    /** The tab was dragged to another place; [toIndex] is its new index. */
    val onMoveTab: (Long, Int) -> Unit = { _, _ -> },

    // Tool bar
    val onTool: (String) -> Unit = {},
    val onUndo: () -> Unit = {},
    val onRedo: () -> Unit = {},

    // Colours
    val onPalette: (PaletteState) -> Unit = {},
    val onColorChanged: (ColorTarget, RnoteColor) -> Unit = { _, _ -> },
    /** The custom colour button was pressed; the caller opens its colour dialog. */
    val onCustomColor: () -> Unit = {},
    /** A message the window shows itself, like the palette reset. */
    val onToast: (String) -> Unit = {},

    // Pen settings
    val onConfig: (EngineConfig) -> Unit = {},
    val onSlots: (PenSlots) -> Unit = {},
    val onTextFormat: (WindowTextFormat) -> Unit = {},
    val onInsertText: (String) -> Unit = {},
    val onSelection: (WindowSelectionAction) -> Unit = {},

    // App menu
    val onLeftHanded: (Boolean) -> Unit = {},
    val onTheme: (WindowTheme) -> Unit = {},
    val onDeveloperMode: (Boolean) -> Unit = {},
    val onVisualDebug: (Boolean) -> Unit = {},
    val onExportEngineState: () -> Unit = {},
    val onExportEngineConfig: () -> Unit = {},
    val onNewWindow: () -> Unit = {},
    val onNew: () -> Unit = {},
    val onOpen: () -> Unit = {},
    val onPrint: () -> Unit = {},
    val onImportFile: () -> Unit = {},
    val onCopy: () -> Unit = {},
    val onCut: () -> Unit = {},
    val onPaste: () -> Unit = {},
    val onExport: (WindowExport) -> Unit = {},
    val onSettings: () -> Unit = {},
    val onShortcuts: () -> Unit = {},
    val onDonate: () -> Unit = {},
    val onAbout: () -> Unit = {},

    // Canvas menu
    val onSnapPositions: (Boolean) -> Unit = {},
    val onRespectBorders: (Boolean) -> Unit = {},
    val onPenSounds: (Boolean) -> Unit = {},
    val onTouchDrawing: (Boolean) -> Unit = {},
    val onBlockPinchZoom: (Boolean) -> Unit = {},
    val onReturnToOrigin: () -> Unit = {},
    val onClearDocument: () -> Unit = {},

    // Context menu
    val onSelectAll: () -> Unit = {},
    val onContextMenuClosed: () -> Unit = {},

    // Toasts
    val onDismissToast: (Long) -> Unit = {},
    val onToastAction: (Long) -> Unit = {},

    /** The floating bars moved; their bounds in window pixels, to cut the live ink out. */
    val onBarsBounds: (WindowBarBounds) -> Unit = {},
)
