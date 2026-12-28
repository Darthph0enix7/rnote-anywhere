package com.rnote.android.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.rnote.android.canvas.CanvasView
import com.rnote.android.ui.dialogs.AboutDialog
import com.rnote.android.ui.dialogs.ColorDialog
import com.rnote.android.ui.dialogs.ConfirmDialog
import com.rnote.android.ui.dialogs.ExportKind
import com.rnote.android.ui.dialogs.Questions
import com.rnote.android.ui.dialogs.RestoreUnsavedDialog
import com.rnote.android.ui.dialogs.SaveDialog
import com.rnote.android.ui.dialogs.SaveWorkspace
import com.rnote.android.ui.dialogs.ShortcutsDialog
import com.rnote.android.ui.notebooks.WorkspaceBrowser
import com.rnote.android.ui.notebooks.WorkspaceOverlays
import com.rnote.android.ui.notebooks.hexColor
import com.rnote.android.ui.notebooks.rememberWorkspaceOverlayState
import com.rnote.android.ui.overview.OverviewTab
import com.rnote.android.ui.overview.TabOverview
import com.rnote.android.ui.settings.RnoteColor
import com.rnote.android.ui.settingspage.DocumentConfigEditor
import com.rnote.android.ui.settingspage.SettingsPage
import com.rnote.android.ui.settingspage.cursorIcon
import com.rnote.android.ui.settingspage.title
import com.rnote.android.ui.settingspage.withColor
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteTheme
import com.rnote.android.ui.window.ColorTarget
import com.rnote.android.ui.window.RnoteWindow
import com.rnote.android.ui.window.RnoteWindowCallbacks
import com.rnote.android.ui.window.RnoteWindowState
import com.rnote.android.ui.window.SidebarPage
import com.rnote.android.ui.window.WindowBarBounds
import com.rnote.android.ui.window.WindowExport
import com.rnote.android.ui.window.WindowTab
import com.rnote.android.ui.window.WindowTheme
import com.rnote.android.canvas.PenLog
import com.rnote.android.ui.window.keepTouches
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import com.rnote.android.ui.settingspage.ColorTarget as PageColor

private const val DONATE = "https://rnote.flxzt.net/donate/"

/** Everything on the screen: the window with its parts, connected with the [model]. */
@Composable
fun AppRoot(model: AppModel, canvas: CanvasView, onDark: (Boolean) -> Unit) {
    val settings by model.settings.state.collectAsState()
    val dark = when (settings.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    LaunchedEffect(dark) { onDark(dark) }
    RnoteTheme(darkTheme = dark) {
        val colors = LocalRnoteColors.current
        LaunchedEffect(colors) { model.deskColor = colors.desk.toArgb() }
        val note = model.notes.active
        if (model.ready && note != null) MainWindow(model, canvas, settings, note)
        else Box(Modifier.fillMaxSize().background(colors.appBg))
    }
}

private fun openLink(context: Context, model: AppModel, link: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
    } catch (e: ActivityNotFoundException) {
        model.toast("There is no app to open $link", error = true)
    }
}

@Composable
private fun MainWindow(model: AppModel, canvas: CanvasView, settings: AppSettings, note: Note) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val windowSize = LocalWindowInfo.current.containerSize
    val narrow = windowSize.width / density <= RnoteDimens.narrowMaxWidth.value
    // Over the page it is only open for a moment, so that is not remembered
    var openOver by remember { mutableStateOf(false) }
    val sidebarOpen = if (narrow) openOver else settings.sidebar ?: true
    fun setSidebar(open: Boolean) {
        if (narrow) openOver = open else model.settings.update { it.copy(sidebar = open) }
    }

    val editor = note.editor
    val live = key(note.id) { editor.state.collectAsState() }
    // The zoom changes with every frame of a pinch, the rest does not
    val zoom by remember(live) { derivedStateOf { (live.value.zoom * 100).roundToInt() / 100f } }
    val state by remember(live) { derivedStateOf { live.value.copy(zoom = 1.0) } }
    val config = remember(model.configVersion, note, state) { model.config }
    val document = remember(model.configVersion, note, state) { model.documentConfig }

    LaunchedEffect(note, note.conflict) {
        if (note.conflict && model.dialog == null) model.dialog = AppDialog.Conflict(note)
    }

    val overlay = rememberWorkspaceOverlayState()
    var pageBounds by remember { mutableStateOf(Rect.Zero) }
    var bars by remember { mutableStateOf(WindowBarBounds()) }
    LaunchedEffect(bars, pageBounds) {
        canvas.frontBuffer.covered = listOfNotNull(bars.colorBar, bars.toolbar, bars.settingsBar).map {
            val r = it.translate(-pageBounds.left, -pageBounds.top)
            android.graphics.Rect(r.left.toInt(), r.top.toInt(), r.right.roundToInt(), r.bottom.roundToInt())
        }
    }

    LaunchedEffect(canvas, settings.regularCursor, settings.drawingCursor, settings.showDrawingCursor) {
        canvas.setCursors(
            cursorIcon(context, settings.regularCursor),
            cursorIcon(context, if (settings.showDrawingCursor) settings.drawingCursor else "invisible"),
        )
    }

    // The menu is closed before its action runs, so the place is kept here
    val menuAt = model.contextMenu
    val palette = paletteOf(settings, config, state.tool)
    val window = RnoteWindowState(
        title = note.title,
        subtitle = note.ref?.let { ref -> (listOf(model.workspaceNames[ref.workspace].orEmpty()) + ref.segments).joinToString(" / ") }
            ?: if (note.uri != null) "File on this device" else "Draft",
        dirty = note.unsaved,
        canSave = true,
        saveState = when (note.saveState) {
            SaveState.Saved -> "saved"
            SaveState.Waiting -> "waiting"
            SaveState.Saving -> "saving"
            is SaveState.Failed -> "failed"
        },
        zoom = zoom,
        fixedSize = (document?.get("layout") as? JsonPrimitive)?.content == "fixed_size",
        tabs = model.notes.list.map { WindowTab(it.id, it.title, it.unsaved) },
        activeTab = note.id,
        tool = state.tool,
        canUndo = state.canUndo,
        canRedo = state.canRedo,
        sidebar = sidebarOpen,
        sidebarPage = SidebarPage.of(settings.sidebarPage),
        focusMode = settings.focusMode,
        leftHanded = settings.leftHanded,
        palette = palette,
        slots = settings.penSlots.toSlots(),
        config = config,
        fonts = model.fonts,
        toasts = model.toasts.toList(),
        theme = when (settings.theme) {
            ThemeMode.SYSTEM -> WindowTheme.System
            ThemeMode.LIGHT -> WindowTheme.Light
            ThemeMode.DARK -> WindowTheme.Dark
        },
        developer = model.developer,
        visualDebug = model.visualDebug,
        respectBorders = settings.respectBorders,
        touchDrawing = settings.touchDrawing,
        blockPinchZoom = settings.blockPinchZoom,
        hasSelection = state.selected > 0,
        contextMenuAt = menuAt?.let { Offset(pageBounds.left + it.x * density, pageBounds.top + it.y * density) },
    )

    fun change(update: (AppSettings) -> AppSettings) = model.settings.update(update)
    fun showPage(page: SidebarPage) = change { it.copy(sidebarPage = page.id) }
    val callbacks = RnoteWindowCallbacks(
        onSidebarToggle = { page ->
            showPage(page)
            setSidebar(!sidebarOpen)
        },
        onSidebarPage = ::showPage,
        onSidebarClose = { setSidebar(false) },
        onNewTab = { model.notes.add() },
        onOverview = { model.overview = true },
        onFocusMode = model::toggleFocusMode,
        onSave = { model.save() },
        onSaveAs = model::saveAs,
        onZoomOut = { model.zoomBy(1 / 1.1) },
        onZoomReset = { editor.zoomTo(1.0) },
        onZoomIn = { model.zoomBy(1.1) },
        onZoomFit = editor::zoomToPageWidth,
        onAddPage = editor::addPage,
        onRemovePage = editor::removePage,
        onResizeFit = editor::resizeToFitContent,
        onFullscreen = model::toggleFullscreen,
        onSelectTab = model.notes::activate,
        onCloseTab = model::closeNote,
        onMoveTab = model.notes::move,
        onTool = model::setTool,
        onUndo = editor::undo,
        onRedo = editor::redo,
        onPalette = { model.setPalette(it) },
        onColorChanged = { target, color -> model.setColor(target == ColorTarget.Fill, color) },
        onCustomColor = {
            val fill = palette.active == ColorTarget.Fill.id
            model.dialog = AppDialog.PickColor(if (fill) "Fill Color" else "Stroke Color", if (fill) palette.fill else palette.stroke, true) {
                model.setColor(fill, it)
            }
        },
        onToast = { model.toast(it) },
        onConfig = model::setConfig,
        onSlots = { s -> change { it.copy(penSlots = StoredSlots(s.brush, s.shaper, s.eraser)) } },
        onTextFormat = model::formatText,
        onInsertText = { editor.insertText(it) },
        onSelection = model::changeSelection,
        onLeftHanded = { on -> change { it.copy(leftHanded = on) } },
        onTheme = { theme ->
            val mode = when (theme) {
                WindowTheme.System -> ThemeMode.SYSTEM
                WindowTheme.Light -> ThemeMode.LIGHT
                WindowTheme.Dark -> ThemeMode.DARK
            }
            change { it.copy(theme = mode) }
        },
        onDeveloperMode = model::switchDeveloper,
        onVisualDebug = model::switchVisualDebug,
        onExportEngineState = {
            val text = buildJsonObject {
                put("engine_config", config.json)
                document?.let { put("document", it) }
                put("zoom", JsonPrimitive(editor.zoom))
                put("tool", JsonPrimitive(editor.tool))
            }.toString()
            model.exportJson(" - engine state.json", text)
        },
        onExportEngineConfig = { model.exportJson(" - engine config.json", config.encode()) },
        onNew = { model.notes.add() },
        onOpen = { model.chooseFile() },
        onPrint = { model.print() },
        onImportFile = { model.chooseFile() },
        onCopy = { model.copy() },
        onCut = { model.copy(cut = true) },
        onPaste = { model.paste(menuAt) },
        onExport = {
            val kind = when (it) {
                WindowExport.Document -> ExportKind.Document
                WindowExport.Pages -> ExportKind.Pages
                WindowExport.Selection -> ExportKind.Selection
            }
            model.dialog = AppDialog.Export(note, kind)
        },
        onSettings = {
            showPage(SidebarPage.Settings)
            if (settings.focusMode) model.toggleFocusMode()
            setSidebar(true)
        },
        onShortcuts = { model.dialog = AppDialog.Shortcuts },
        onDonate = { openLink(context, model, DONATE) },
        onAbout = { model.dialog = AppDialog.About },
        onSnapPositions = { model.setConfig(config.withSnapPositions(it)) },
        onRespectBorders = { on -> change { it.copy(respectBorders = on) } },
        onPenSounds = { model.setConfig(config.withPenSounds(it)) },
        onTouchDrawing = { on -> change { it.copy(touchDrawing = on) } },
        onBlockPinchZoom = { on -> change { it.copy(blockPinchZoom = on) } },
        onReturnToOrigin = editor::returnToOrigin,
        onClearDocument = model::clearDocument,
        onSelectAll = editor::selectAll,
        onContextMenuClosed = { model.contextMenu = null },
        onDismissToast = model::dismissToast,
        onBarsBounds = { bars = it },
    )

    RnoteWindow(
        state = window,
        callbacks = callbacks,
        canvas = { modifier ->
            AndroidView(factory = { canvas }, modifier = modifier.onGloballyPositioned { pageBounds = it.boundsInWindow() }.testTag("stage"))
        },
        workspace = { model.sidebar?.let { WorkspaceBrowser(it, overlay = overlay) } },
        settings = {
            SettingsPage(
                settings = settings,
                onSettings = model.settings::update,
                engine = config,
                onEngine = model::setConfig,
                document = document,
                onDocument = model::setDocumentConfig,
                windowSize = windowSize,
                onCopy = {
                    val report = "$it\nLow-latency ink: ${settings.lowLatencyInk}\nDouble tap in the system: " +
                        "${PenDoubleTap.systemSetting(context)}\n\nLatest events:\n${PenLog.text}"
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Rnote", report))
                },
                onPickColor = { target, color ->
                    model.dialog = AppDialog.PickColor(target.title, color, target != PageColor.PAGE) { picked ->
                        model.documentConfig?.let { model.setDocumentConfig(DocumentConfigEditor(it).withColor(target, picked).json) }
                    }
                },
            )
        },
        overlay = {
            model.sidebar?.let { sidebar ->
                WorkspaceOverlays(sidebar.state, sidebar.actions, overlay, colorPicker = { color, onPick, onCancel ->
                    val start = hexColor(color)
                    ColorDialog(
                        visible = true,
                        color = RnoteColor(start.red, start.green, start.blue),
                        onSelect = { c ->
                            fun part(v: Float) = (v * 255).roundToInt().coerceIn(0, 255).toString(16).padStart(2, '0')
                            onPick("#" + part(c.r) + part(c.g) + part(c.b))
                        },
                        onCancel = onCancel,
                        alpha = false,
                        customColors = settings.customColors,
                        onCustomColorsChange = { list -> change { it.copy(customColors = list) } },
                    )
                })
            }
            if (model.overview) OverviewLayer(model, note, pageBounds)
            DialogLayer(model, settings)
            model.busy?.let { BusyLayer(it) }
        },
    )
}

@Composable
private fun OverviewLayer(model: AppModel, note: Note, page: Rect) {
    val density = LocalDensity.current.density
    var origin by remember { mutableStateOf(Offset.Zero) }
    val at = page.translate(-origin.x, -origin.y)
    TabOverview(
        tabs = model.notes.list.map { OverviewTab(it.id.toInt(), it.title, it.unsaved) },
        activeId = note.id.toInt(),
        pageBounds = Rect(at.left / density, at.top / density, at.right / density, at.bottom / density),
        thumbnail = { id, width, height -> model.notes.list.find { it.id == id.toLong() }?.editor?.thumbnail(width, height) },
        onSelect = { model.notes.activate(it.toLong()) },
        onClose = { model.closeNote(it.toLong()) },
        onNewTab = { model.notes.add() },
        onDismiss = { model.overview = false },
        modifier = Modifier.onGloballyPositioned { origin = it.boundsInWindow().topLeft }.testTag("overview-layer"),
    )
}

/** One opening of a dialog. Opened again, it starts anew. */
private class Opened(val dialog: AppDialog)

@Composable
private fun DialogLayer(model: AppModel, settings: AppSettings) {
    val dialog = model.dialog
    // A closed dialog is still shown while it fades out
    val last = remember { arrayOfNulls<Opened>(1) }
    remember(dialog) { if (dialog != null) last[0] = Opened(dialog) }
    last[0]?.let { opened -> key(opened) { OneDialog(model, settings, opened.dialog, visible = dialog != null) } }

    val unsaved = model.unsaved
    val offered = remember { arrayOfNulls<UnsavedNote>(1) }
    if (unsaved != null) offered[0] = unsaved
    offered[0]?.let { found ->
        RestoreUnsavedDialog(
            visible = unsaved != null && dialog == null && model.busy == null,
            title = found.title,
            time = remember(found) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(found.time)) },
            onDelete = { model.deleteUnsaved(found) },
            onLater = { model.putOffUnsaved(found) },
            onRestore = { model.restoreUnsaved(found) },
        )
    }
}

@Composable
private fun OneDialog(model: AppModel, settings: AppSettings, dialog: AppDialog, visible: Boolean) {
    val context = LocalContext.current
    fun close() {
        model.dialog = null
    }
    // Closed first, because the answer can open the next dialog
    fun answer(work: () -> Unit) {
        close()
        work()
    }
    when (dialog) {
        is AppDialog.Confirm -> ConfirmDialog(
            visible = visible,
            question = dialog.question,
            onKeep = { answer(dialog.onKeep) },
            onDiscard = { answer(dialog.onDiscard) },
            onThird = dialog.onThird?.let { third -> { answer(third) } },
            onDismiss = ::close,
        )
        is AppDialog.Conflict -> ConfirmDialog(
            visible = visible,
            question = Questions.conflict(dialog.note.title),
            onKeep = { model.solveConflict(dialog.note, ConflictChoice.THEIRS) },
            onDiscard = { model.solveConflict(dialog.note, ConflictChoice.MINE) },
            onThird = { model.solveConflict(dialog.note, ConflictChoice.COPY) },
            onDismiss = { model.leaveConflict(dialog.note) },
        )
        is AppDialog.Save -> {
            // The title changes when the note is saved
            val name = remember { dialog.note.title }
            val saved = remember { booleanArrayOf(false) }
            SaveDialog(
                visible = visible,
                name = name,
                workspaces = model.workspaceNames.map { SaveWorkspace(it.key, it.value) },
                listFolders = model::foldersIn,
                onWorkspace = { workspace, segments, file ->
                    model.notes.saveToWorkspace(dialog.note, workspace, segments, file).also { saved[0] = it }
                },
                onFile = { file -> model.saveToFile(dialog.note, file).also { saved[0] = it } },
                // Closed first, because what follows can open the next dialog
                onClose = {
                    close()
                    if (saved[0]) {
                        saved[0] = false
                        dialog.then()
                    }
                },
            )
        }
        is AppDialog.ImportPdf -> ImportPdfLayer(model, dialog, visible)
        is AppDialog.ImportXopp -> ImportXoppLayer(model, dialog, visible)
        is AppDialog.Export -> ExportLayer(model, dialog, visible)
        is AppDialog.PickColor -> ColorDialog(
            visible = visible,
            color = dialog.color,
            onSelect = { answer { dialog.onPick(it) } },
            onCancel = ::close,
            title = dialog.title,
            alpha = dialog.alpha,
            customColors = settings.customColors,
            onCustomColorsChange = { list -> model.settings.update { it.copy(customColors = list) } },
        )
        AppDialog.Shortcuts -> ShortcutsDialog(visible, ::close)
        AppDialog.About -> AboutDialog(visible, ::close, onOpenLink = { openLink(context, model, it) })
    }
}

@Composable
private fun BusyLayer(text: String) {
    val colors = LocalRnoteColors.current
    Box(Modifier.fillMaxSize().background(colors.scrim).keepTouches().testTag("busy"), contentAlignment = Alignment.Center) {
        Row(
            Modifier.background(colors.appBg, RoundedCornerShape(12.dp)).padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.size(22.dp), color = colors.accent, strokeWidth = 2.5.dp)
            Text(text, color = colors.text)
        }
    }
}
