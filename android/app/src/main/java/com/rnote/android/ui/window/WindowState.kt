package com.rnote.android.ui.window

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.rnote.android.ui.components.RnoteToast
import com.rnote.android.ui.settings.EngineConfig
import com.rnote.android.ui.settings.PaletteState
import com.rnote.android.ui.settings.PenSlots

/** The two pages of the sidebar, `SidebarPage` of `web/src/ui/preferences.ts`. */
enum class SidebarPage(val id: String) {
    Workspace("workspace"),
    Settings("settings"),
    ;

    companion object {
        fun of(id: String): SidebarPage = if (id == Settings.id) Settings else Workspace
    }
}

/** One open note in the tab bar, `TabView` of the web app. */
@Immutable
data class WindowTab(
    val id: Long,
    val title: String,
    val dirty: Boolean = false,
)

/** The pen of the tool bar, in the order of the desktop pen picker. */
val WindowTools: List<String> = listOf("brush", "shaper", "typewriter", "eraser", "selector", "tools")

/** What the selector page asks the editor to do (`SelectionAction` of the web app). */
enum class WindowSelectionAction { SelectAll, DeselectAll, InvertColor, Duplicate, Delete }

/** What the typewriter page asks the editor to do (`TextFormat` of the web app). */
sealed interface WindowTextFormat {
    data object Bold : WindowTextFormat
    data object Italic : WindowTextFormat
    data object Underline : WindowTextFormat
    data object Strikethrough : WindowTextFormat
    data object Reset : WindowTextFormat
    data class Align(val alignment: String) : WindowTextFormat
    data class FontSize(val size: Double) : WindowTextFormat
    data class FontFamily(val family: String) : WindowTextFormat
}

/** Which colour a chosen palette colour goes to. */
enum class ColorTarget(val id: String) {
    Stroke("stroke"),
    Fill("fill"),
    ;

    companion object {
        fun of(id: String): ColorTarget = if (id == Fill.id) Fill else Stroke
    }
}

/** The export choice of the app menu. */
enum class WindowExport { Document, Pages, Selection }

/** The theme choice of the app menu. */
enum class WindowTheme { System, Light, Dark }

/** Which of the window's menus is open (the web `menu` state of App.svelte). */
sealed interface WindowMenu {
    data object App : WindowMenu
    data object Canvas : WindowMenu
    data class Tab(val id: Long) : WindowMenu
    /** The context menu of the page, at a point in the drawing area (window pixels). */
    data class Context(val x: Float, val y: Float) : WindowMenu
}

/**
 * The bounds of the floating bars over the drawing area, in window pixels, so
 * the caller can cut them out of the live ink that is drawn above the window.
 */
@Immutable
data class WindowBarBounds(
    val colorBar: Rect? = null,
    val toolbar: Rect? = null,
    val settingsBar: Rect? = null,
)

/**
 * Everything the window shows. It is immutable; the caller builds a new state
 * from its own model and passes it to [RnoteWindow]. The window knows nothing
 * about the engine, the canvas or storage.
 */
@Immutable
data class RnoteWindowState(
    val title: String = "Rnote",
    val subtitle: String = "",
    val dirty: Boolean = false,
    val canSave: Boolean = false,
    /** `saved`, `waiting`, `saving` or `failed`. */
    val saveState: String = "saved",
    val zoom: Float = 1f,
    /** The document is in fixed-size layout, so the page quick buttons work. */
    val fixedSize: Boolean = false,
    val tabs: List<WindowTab> = emptyList(),
    val activeTab: Long = 0,
    val tool: String = "brush",
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val sidebar: Boolean = false,
    val sidebarPage: SidebarPage = SidebarPage.Workspace,
    val focusMode: Boolean = false,
    val leftHanded: Boolean = false,
    val palette: PaletteState = PaletteState(),
    val slots: PenSlots = PenSlots(),
    val config: EngineConfig = EngineConfig.default(),
    val fonts: List<String> = emptyList(),
    val toasts: List<RnoteToast> = emptyList(),
    /** The settings bar next to the drawing area is shown (`ui.panel == 'tool'`). */
    val settingsBar: Boolean = true,
    val theme: WindowTheme = WindowTheme.System,
    val developer: Boolean = false,
    val visualDebug: Boolean = false,
    val respectBorders: Boolean = false,
    val touchDrawing: Boolean = false,
    val blockPinchZoom: Boolean = false,
    /** A selection exists, so Export Selection is enabled. */
    val hasSelection: Boolean = false,
    /** The context menu of the page is open at this point (window pixels), or null. */
    val contextMenuAt: Offset? = null,
)
