package com.rnote.android.app

import android.content.Context
import android.net.Uri
import android.view.KeyEvent
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.rnote.android.canvas.CanvasView
import com.rnote.android.canvas.Editor
import com.rnote.android.engine.Engine
import com.rnote.android.transfer.Clipboard
import com.rnote.android.transfer.Transfer
import com.rnote.android.ui.components.RnoteToast
import com.rnote.android.ui.dialogs.ConfirmQuestion
import com.rnote.android.ui.dialogs.ExportKind
import com.rnote.android.ui.dialogs.Questions
import com.rnote.android.ui.notebooks.NotebooksEngine
import com.rnote.android.ui.settings.EngineConfig
import com.rnote.android.ui.settings.PaletteState
import com.rnote.android.ui.settings.PenStyles
import com.rnote.android.ui.settings.RnoteColor
import com.rnote.android.ui.settings.toJson
import com.rnote.android.ui.settingspage.DocumentConfigEditor
import com.rnote.android.ui.settingspage.isDocumentLook
import com.rnote.android.ui.settingspage.isPageFormat
import com.rnote.android.ui.window.WindowSelectionAction
import com.rnote.android.ui.window.WindowTextFormat
import com.rnote.android.workspace.EntryFilter
import com.rnote.android.workspace.NoteRef
import com.rnote.android.workspace.WorkspaceFields
import com.rnote.android.workspace.WorkspaceStore
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** What the system asks the user for. All return null if the user changed their mind. */
interface Pickers {
    suspend fun folder(): Uri?
    suspend fun open(types: List<String>): Uri?
    suspend fun create(name: String, type: String): Uri?
}

sealed interface AppDialog {
    data class Confirm(val question: ConfirmQuestion, val onDiscard: () -> Unit, val onThird: (() -> Unit)? = null, val onKeep: () -> Unit = {}) : AppDialog
    data class Conflict(val note: Note) : AppDialog
    data class Save(val note: Note, val then: () -> Unit = {}) : AppDialog
    class ImportPdf(val note: Note, val name: String, val bytes: ByteArray) : AppDialog
    class ImportXopp(val note: Note, val name: String, val bytes: ByteArray) : AppDialog
    data class Export(val note: Note, val kind: ExportKind) : AppDialog
    data class PickColor(val title: String, val color: RnoteColor, val alpha: Boolean, val onPick: (RnoteColor) -> Unit) : AppDialog
    data object Shortcuts : AppDialog
    data object About : AppDialog
}

/**
 * What the window shows and does: connects the open notes with settings, workspaces, bars and dialogs.
 * The port of the script of `App.svelte`. Only for the main thread.
 */
class AppModel(
    private val context: Context,
    val scope: CoroutineScope,
    val pickers: Pickers,
    folder: File = context.filesDir,
    private val openStore: suspend () -> WorkspaceStore = { WorkspaceStore.open(context) },
) {
    val settings = AppSettingsStore(File(folder, "settings"))
    private val current get() = settings.state.value
    val files = OutsideFiles(context)
    private val clipboard = Clipboard(context)

    var store by mutableStateOf<WorkspaceStore?>(null)
        private set
    var sidebar by mutableStateOf<NotebooksEngine?>(null)
        private set

    /** The settings are read, so the window can be shown. */
    var ready by mutableStateOf(false)
        private set
    var dialog by mutableStateOf<AppDialog?>(null)
    var overview by mutableStateOf(false)
    var busy by mutableStateOf<String?>(null)
        private set
    var fonts by mutableStateOf(emptyList<String>())
        private set
    var unsaved by mutableStateOf<UnsavedNote?>(null)
        private set
    var workspaceNames by mutableStateOf(emptyMap<String, String>())
        private set
    var developer by mutableStateOf(false)
        private set
    var visualDebug by mutableStateOf(false)
        private set

    /** Where the menu of the page is open, in dp of the drawing area. */
    var contextMenu by mutableStateOf<Offset?>(null)

    /** Counts changes of the settings of pens and document, which the editor does not report. */
    var configVersion by mutableIntStateOf(0)
        private set

    /** The one drawing area. It shows the active note. */
    var canvas: CanvasView? = null
        set(value) {
            field = value
            showActive()
            value?.frontBuffer?.enabled = current.lowLatencyInk
        }

    private var restoring = true

    val notes = Notes(
        context, scope, Recovery(File(folder, "recovery")), files,
        object : Notes.Options {
            override val store get() = this@AppModel.store
            override val autosave get() = current.autosave
            override val autosaveIntervalMs get() = current.autosaveIntervalSecs * 1000L
            override fun prepare(editor: Editor) = this@AppModel.prepare(editor)
            override fun message(text: String, error: Boolean) = toast(text, error)
            override fun changed() = notesChanged()
        },
    )
    private val editor get() = notes.active?.editor

    // Start

    /** [file] was passed on by another app. */
    suspend fun start(file: Uri? = null) {
        settings.load()
        notes.add()
        ready = true
        scope.launch { settings.state.drop(1).collect(::applySettings) }
        scope.launch {
            com.rnote.android.canvas.Fonts.load(context)
            fonts = Engine.fontFamilies()
        }
        try {
            val opened = openStore()
            if (!current.firstWorkspace) {
                if (opened.listWorkspaces().isEmpty()) opened.createPrivateWorkspace(WorkspaceFields(name = "My Notes"))
                settings.update { it.copy(firstWorkspace = true) }
            }
            store = opened
            sidebar = NotebooksEngine(SidebarStore(context, opened, notes, pickers::folder) { ref -> scope.launch { openFromWorkspace(ref) } }, scope, opened)
            scope.launch {
                opened.changeFlow.collect {
                    sidebar?.notifyChanged()
                    readWorkspaceNames()
                }
            }
            readWorkspaceNames()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            toast("The workspaces are not available. Files from other places still work. ${e.message.orEmpty()}", error = true)
        }
        reopenNotes()
        if (file != null) use(file)
        offerUnsaved()
    }

    private suspend fun readWorkspaceNames() {
        workspaceNames = attempt { store?.listWorkspaces()?.associate { it.id to it.name } } ?: workspaceNames
    }

    private suspend fun reopenNotes() {
        val stored = current
        if (store != null && stored.openNotes.isNotEmpty()) whileBusy("Opening your notes…") {
            for (note in stored.openNotes) notes.open(note.toRef(), quiet = true)
            stored.activeNote?.let { notes.findOpen(it.toRef()) }?.let { notes.activate(it.id) }
        }
        restoring = false
        notesChanged()
    }

    private fun StoredNote.toRef() = NoteRef(workspace, segments, name)
    private fun NoteRef.stored() = StoredNote(workspace, segments, name)

    private fun notesChanged() {
        configVersion++
        showActive()
        sidebar?.showOpenNote(notes.active?.ref?.toSidebar())
        // Without the workspaces, nothing could be opened again. The list of the last time is kept then.
        if (restoring || store == null) return
        val open = notes.list.mapNotNull { it.ref?.stored() }
        val active = notes.active?.ref?.stored()
        settings.update { it.copy(openNotes = open, activeNote = active) }
    }

    private fun showActive() {
        canvas?.editor = editor
    }

    /** The app is not visible any more. The system can end it at any time now. */
    suspend fun hidden() {
        notes.flushAll()
        settings.flush()
    }

    suspend fun visible() = notes.checkFiles()

    fun close() {
        canvas?.editor = null
        notes.closeAll()
    }

    // Messages

    val toasts = mutableStateListOf<RnoteToast>()
    private val toastTimers = HashMap<Long, Job>()
    private var nextToast = 1L

    fun toast(text: String, error: Boolean = false) {
        toasts.filter { it.message == text }.forEach { dismissToast(it.id) }
        while (toasts.size >= 4) dismissToast(toasts.first().id)
        val id = nextToast++
        toasts += RnoteToast(id, text, if (error) "error" else "info")
        toastTimers[id] = scope.launch {
            delay(if (error) 20_000 else 6_000)
            dismissToast(id)
        }
    }

    fun dismissToast(id: Long) {
        toasts.removeAll { it.id == id }
        toastTimers.remove(id)?.cancel()
    }

    suspend fun <T> whileBusy(text: String, work: suspend () -> T): T {
        busy = text
        try {
            return work()
        } finally {
            busy = null
        }
    }

    private suspend fun <T> attempt(work: suspend () -> T): T? = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Tells the user if it fails. */
    private fun run(failed: String, work: suspend () -> Unit) {
        scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast("$failed ${e.message ?: "Please try again."}", error = true)
            }
        }
    }

    // Unsaved work of an earlier run

    private val putOff = HashSet<String>()

    private suspend fun offerUnsaved() {
        unsaved = notes.findUnsaved().find { it.id !in putOff }
    }

    fun restoreUnsaved(note: UnsavedNote) {
        unsaved = null
        scope.launch {
            if (!whileBusy("Opening…") { notes.restore(note.id) }) putOff += note.id
            offerUnsaved()
        }
    }

    fun putOffUnsaved(note: UnsavedNote) {
        putOff += note.id
        scope.launch { offerUnsaved() }
    }

    fun deleteUnsaved(note: UnsavedNote) {
        dialog = AppDialog.Confirm(Questions.deleteUnsaved(note.title), onDiscard = {
            scope.launch {
                notes.deleteUnsaved(note.id)
                offerUnsaved()
            }
        })
    }

    // Opening and importing

    fun chooseFile() = run("The file could not be opened.") {
        // Android knows no type for notes, so all files have to be offered
        pickers.open(listOf("*/*"))?.let { use(it) }
    }

    /** [at] is in dp of the drawing area. */
    suspend fun use(uri: Uri, at: Offset? = null) {
        try {
            val name = files.name(uri)
            if (typeOf(name, uri) == "rnote") whileBusy("Opening $name…") { notes.open(uri) }
            else use(name, typeOf(name, uri), files.read(uri).bytes, at)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            toast("The file could not be read. ${e.message.orEmpty()}", error = true)
        }
    }

    private fun typeOf(name: String, uri: Uri? = null): String {
        val end = name.substringAfterLast('.', "").lowercase()
        if (end in USABLE || uri == null) return end
        val type = context.contentResolver.getType(uri) ?: return end
        return MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: end
    }

    private suspend fun use(name: String, type: String, bytes: ByteArray, at: Offset?) {
        if (type == "xopp") {
            // It replaces the document, so it needs an empty note
            dialog = AppDialog.ImportXopp(notes.emptyTab(), name, bytes)
            return
        }
        val note = notes.active ?: return
        when (type) {
            "pdf" -> dialog = AppDialog.ImportPdf(note, name, bytes)
            "txt" -> note.editor.insertText(bytes.decodeToString(), at?.x?.toDouble(), at?.y?.toDouble())
            in PICTURES -> try {
                Transfer(note.editor).insertImage(bytes, at?.x?.toDouble(), at?.y?.toDouble())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast("$name could not be added. ${e.message.orEmpty()}", error = true)
            }
            else -> toast("$name can not be used here. Possible are Rnote, PDF, Xournal++, SVG, PNG, JPEG and text files.", error = true)
        }
    }

    suspend fun openFromWorkspace(ref: NoteRef) {
        if (typeOf(ref.name) == "rnote") {
            whileBusy("Opening ${ref.name}…") { notes.open(ref) }
            return
        }
        try {
            use(ref.name, typeOf(ref.name), checkNotNull(store).readNote(ref).bytes, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            toast("${ref.name} could not be read. ${e.message.orEmpty()}", error = true)
        }
    }

    // Saving and closing

    fun save(note: Note? = notes.active, then: () -> Unit = {}) {
        if (note == null) return
        if (note.conflict) {
            dialog = AppDialog.Conflict(note)
            return
        }
        scope.launch {
            when (notes.save(note)) {
                SaveResult.SAVED -> then()
                SaveResult.NEEDS_PLACE -> dialog = AppDialog.Save(note, then)
                SaveResult.FAILED -> if (note.conflict) dialog = AppDialog.Conflict(note)
            }
        }
    }

    fun saveAs() {
        notes.active?.let { dialog = AppDialog.Save(it) }
    }

    /** Returns whether the note was saved. */
    suspend fun saveToFile(note: Note, name: String): Boolean {
        val file = if (name.endsWith(".rnote", ignoreCase = true)) name else "$name.rnote"
        return notes.saveToFile(note, pickers.create(file, "application/octet-stream") ?: return false)
    }

    suspend fun foldersIn(workspace: String, segments: List<String>): List<String> =
        checkNotNull(store).listEntries(workspace, segments, EntryFilter.FOLDERS).map { it.name }

    fun closeNote(id: Long) {
        scope.launch {
            if (notes.close(id)) return@launch
            val note = notes.list.find { it.id == id } ?: return@launch
            notes.activate(id)
            dialog = if (note.conflict) AppDialog.Conflict(note) else AppDialog.Confirm(
                Questions.saveChanges(note.title),
                onDiscard = { notes.discard(id) },
                onThird = { save(note) { closeNote(id) } },
            )
        }
    }

    fun solveConflict(note: Note, choice: ConflictChoice) {
        dialog = null
        scope.launch {
            val solved = notes.solveConflict(note, choice)
            // A copy of a file from outside needs a place
            if (!solved && choice == ConflictChoice.COPY && note.ref == null && note.uri == null) dialog = AppDialog.Save(note)
        }
    }

    /** Without a decision a conflict stays. Asking again at once would block the note. */
    fun leaveConflict(note: Note) {
        dialog = AppDialog.Confirm(
            Questions.conflictClosed(),
            onDiscard = { notes.discard(note.id) },
            onKeep = { dialog = AppDialog.Conflict(note) },
        )
    }

    fun clearDocument() {
        val note = notes.active ?: return
        dialog = AppDialog.Confirm(Questions.clearNote(), onDiscard = { note.editor.clear() })
    }

    // Settings

    private fun prepare(editor: Editor) {
        try {
            editor.config = current.engineConfig.encode()
        } catch (e: RuntimeException) {
            // Written by another version. The editor keeps its defaults then.
            android.util.Log.w("AppModel", "The stored pen settings can not be used.", e)
        }
        applyPresets(editor)
        applyTo(editor, current)
        editor.visualDebug = visualDebug
        editor.deskColor = deskColor
        editor.onContextMenu = { x, y -> contextMenu = Offset(x.toFloat(), y.toFloat()) }
        editor.onTap = { fingers -> run(if (fingers == 2) current.twoFingerTap else current.threeFingerTap) }
        editor.input.onContact = { contextMenu = null }
    }

    /** A new note starts with the look and the page format that were saved as presets. */
    private fun applyPresets(editor: Editor) {
        val look = current.documentLook?.takeIf { isDocumentLook(it) }
        val format = current.pageFormat?.takeIf { isPageFormat(it) }
        if (look == null && format == null) return
        var document = DocumentConfigEditor(Json.parseToJsonElement(editor.documentConfig).jsonObject)
        if (look != null) document = document.withLook(look)
        if (format != null) document = document.withPageFormat(format)
        try {
            editor.documentConfig = document.json.toString()
        } catch (e: RuntimeException) {
            android.util.Log.w("AppModel", "The stored presets can not be used.", e)
        }
    }

    private fun applyTo(editor: Editor, s: AppSettings) {
        editor.input.touchDrawing = s.touchDrawing
        editor.input.blockPinchZoom = s.blockPinchZoom
        editor.input.inertia = s.inertialScrolling
        editor.input.secondButtonMovesPage = s.secondButtonMovesPage
        editor.input.eraserEndErases = s.eraserEnd
        editor.setRespectBorders(s.respectBorders)
    }

    private fun applySettings(s: AppSettings) {
        for (note in notes.list) applyTo(note.editor, s)
        canvas?.frontBuffer?.enabled = s.lowLatencyInk
    }

    val config: EngineConfig get() = editor?.let { EngineConfig.parse(it.config) } ?: current.engineConfig
    val documentConfig: JsonObject? get() = editor?.let { Json.parseToJsonElement(it.documentConfig).jsonObject }

    fun setConfig(next: EngineConfig) {
        val editor = editor ?: return
        try {
            editor.config = next.encode()
        } catch (e: RuntimeException) {
            toast("This setting could not be used. ${e.message.orEmpty()}", error = true)
        }
        rememberPens()
    }

    private fun rememberPens() {
        val config = editor?.config ?: return
        configVersion++
        settings.update { it.copy(engine = config) }
    }

    fun setDocumentConfig(next: JsonObject) {
        val editor = editor ?: return
        try {
            editor.documentConfig = next.toString()
        } catch (e: RuntimeException) {
            toast("This setting could not be used. ${e.message.orEmpty()}", error = true)
        }
        configVersion++
    }

    fun setTool(tool: String) {
        editor?.setTool(tool)
        rememberPens()
    }

    fun setPalette(next: PaletteState) = settings.update { s ->
        s.copy(
            palette = next.colors.map { StoredColor(it.name, it.color) }, strokeColor = next.stroke, fillColor = next.fill, paletteActive = next.active,
        )
    }

    /** One colour for all pens. It is also applied to the selection or the text that is edited. */
    fun setColor(fill: Boolean, color: RnoteColor) {
        val editor = editor ?: return
        settings.update { if (fill) it.copy(fillColor = color) else it.copy(strokeColor = color) }
        setConfig(config.withPenColor(fill, color))
        val tool = editor.tool
        if (tool == "selector") editor.colorSelection(fill, color.r.toDouble(), color.g.toDouble(), color.b.toDouble(), color.a.toDouble())
        else if (tool == "typewriter" && !fill) editor.setTextAttribute(JsonObject(mapOf("text_color" to color.toJson())).toString())
    }

    fun formatText(change: WindowTextFormat) {
        val editor = editor ?: return
        fun attribute(name: String, value: JsonPrimitive) = JsonObject(mapOf(name to value)).toString()
        when (change) {
            WindowTextFormat.Bold -> editor.toggleTextAttribute(attribute("font_weight", JsonPrimitive(700)))
            WindowTextFormat.Italic -> editor.toggleTextAttribute(attribute("font_style", JsonPrimitive("italic")))
            WindowTextFormat.Underline -> editor.toggleTextAttribute(attribute("underline", JsonPrimitive(true)))
            WindowTextFormat.Strikethrough -> editor.toggleTextAttribute(attribute("strikethrough", JsonPrimitive(true)))
            WindowTextFormat.Reset -> editor.removeTextAttributes()
            is WindowTextFormat.Align -> editor.setTextAlignment(change.alignment)
            is WindowTextFormat.FontSize -> editor.setTextAttribute(attribute("font_size", JsonPrimitive(change.size)))
            is WindowTextFormat.FontFamily -> editor.setTextAttribute(attribute("font_family", JsonPrimitive(change.family)))
        }
        rememberPens()
    }

    fun changeSelection(action: WindowSelectionAction) {
        val editor = editor ?: return
        when (action) {
            WindowSelectionAction.SelectAll -> editor.selectAll()
            WindowSelectionAction.DeselectAll -> editor.deselectAll()
            WindowSelectionAction.InvertColor -> editor.invertSelectionColors()
            WindowSelectionAction.Duplicate -> editor.duplicateSelection()
            WindowSelectionAction.Delete -> editor.deleteSelection()
        }
    }

    fun switchDeveloper(on: Boolean) {
        developer = on
        if (!on) switchVisualDebug(false)
    }

    fun switchVisualDebug(on: Boolean) {
        visualDebug = on && developer
        for (note in notes.list) note.editor.visualDebug = visualDebug
    }

    fun toggleFocusMode() = settings.update { it.copy(focusMode = !it.focusMode) }
    fun toggleFullscreen() = settings.update { it.copy(fullscreen = !it.fullscreen) }

    /** The colour around the page. It belongs to the theme. */
    var deskColor = 0xFFE0E0E3.toInt()
        set(value) {
            field = value
            for (note in notes.list) note.editor.deskColor = value
        }

    /** Opens the print window. Only an activity can do that. */
    var printer: (suspend (Note) -> Unit)? = null

    fun print() = run("Printing did not work.") {
        val note = notes.active
        val printer = printer
        if (note != null && printer != null) whileBusy("Preparing to print…") { printer(note) }
    }

    fun exportJson(suffix: String, text: String) = run("The file could not be saved.") {
        val name = fileNameOf(notes.active?.title ?: "Rnote") + suffix
        pickers.create(name, "application/json")?.let { files.write(it, text.encodeToByteArray()) }
    }

    // Clipboard

    fun copy(cut: Boolean = false) = run("That could not be copied.") { editor?.let { clipboard.copy(it, cut) } }

    fun paste(at: Offset? = null) = run("That could not be pasted.") {
        editor?.let { clipboard.paste(it, at?.x?.toDouble(), at?.y?.toDouble()) }
    }

    // Gestures and keys

    /** Not during a stroke, because another tool would throw it away. */
    fun penDoubleTap() {
        if (dialog == null && !overview && editor?.busy == false) run(current.penDoubleTap)
    }

    fun run(action: AppAction) {
        val editor = editor ?: return
        com.rnote.android.canvas.PenLog.add("action $action")
        val pen = action.penStyle
        when {
            pen != null -> setTool(pen)
            action == AppAction.UNDO -> editor.undo()
            action == AppAction.REDO -> editor.redo()
            action == AppAction.PEN_ERASER -> {
                val tool = editor.tool
                if (tool != "eraser") lastPen = tool
                setTool(if (tool == "eraser") lastPen else "eraser")
            }
            action == AppAction.FOCUS_MODE -> toggleFocusMode()
            action == AppAction.OVERVIEW -> overview = !overview
            action == AppAction.ZOOM_FIT_WIDTH -> editor.zoomToPageWidth()
            action == AppAction.ADD_PAGE -> editor.addPage()
        }
    }

    private var lastPen = "brush"

    /** Returns whether the key is used for this. */
    fun volumeKey(up: Boolean): Boolean {
        when (current.volumeKeys) {
            VolumeKeyAction.NONE -> return false
            VolumeKeyAction.UNDO_REDO -> run(if (up) AppAction.UNDO else AppAction.REDO)
            VolumeKeyAction.PEN_PREVIOUS_NEXT -> {
                val at = PenStyles.indexOf(editor?.tool)
                setTool(PenStyles[Math.floorMod(at + if (up) 1 else -1, PenStyles.size)])
            }
        }
        return true
    }

    fun zoomBy(factor: Double) {
        editor?.let { it.zoomTo(it.zoom * factor) }
    }

    /** The shortcuts of the window. Returns whether the key was used; otherwise it is for the page. */
    fun shortcut(e: KeyEvent): Boolean {
        if (dialog != null || overview || busy != null) return false
        if (e.keyCode == KeyEvent.KEYCODE_F11) {
            toggleFullscreen()
            return true
        }
        val editor = editor ?: return false
        if (!e.isCtrlPressed || e.isAltPressed) return false
        val typing = editor.typing
        val fixedSize = (documentConfig?.get("layout") as? JsonPrimitive)?.content == "fixed_size"
        // By the character, because + and ? are on other keys on other keyboards
        when (e.getUnicodeChar(e.metaState and KeyEvent.META_CTRL_MASK.inv()).toChar()) {
            '?' -> { dialog = AppDialog.Shortcuts; return true }
            '+', '=' -> { zoomBy(1.1); return true }
            '-' -> { zoomBy(1 / 1.1); return true }
        }
        val action: (() -> Unit)? = if (e.isShiftPressed) when (e.keyCode) {
            KeyEvent.KEYCODE_Z -> editor::redo
            KeyEvent.KEYCODE_S -> ::saveAs
            KeyEvent.KEYCODE_O -> { { overview = true } }
            KeyEvent.KEYCODE_P -> { { setConfig(config.let { it.withSnapPositions(!it.snapPositions) }) } }
            KeyEvent.KEYCODE_A -> if (fixedSize) editor::addPage else null
            KeyEvent.KEYCODE_R -> if (fixedSize) editor::removePage else null
            KeyEvent.KEYCODE_I -> ::chooseFile
            KeyEvent.KEYCODE_V -> if (developer) { { switchVisualDebug(!visualDebug) } } else null
            else -> null
        } else when (e.keyCode) {
            KeyEvent.KEYCODE_Z -> editor::undo
            KeyEvent.KEYCODE_Y -> editor::redo
            KeyEvent.KEYCODE_S -> { { save() } }
            KeyEvent.KEYCODE_O -> ::chooseFile
            KeyEvent.KEYCODE_N, KeyEvent.KEYCODE_T -> { { notes.add() } }
            KeyEvent.KEYCODE_W -> { { closeNote(notes.activeId) } }
            KeyEvent.KEYCODE_L -> ::clearDocument
            KeyEvent.KEYCODE_P -> { { print() } }
            KeyEvent.KEYCODE_0 -> { { editor.zoomTo(1.0) } }
            KeyEvent.KEYCODE_C -> { { copy() } }
            KeyEvent.KEYCODE_X -> { { copy(cut = true) } }
            KeyEvent.KEYCODE_V -> { { paste() } }
            KeyEvent.KEYCODE_A -> if (typing) null else editor::selectAll
            KeyEvent.KEYCODE_D -> if (typing) null else editor::duplicateSelection
            in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_6 -> { { setTool(PenStyles[e.keyCode - KeyEvent.KEYCODE_1]) } }
            else -> null
        }
        action?.invoke()
        return action != null
    }

    private companion object {
        val PICTURES = setOf("svg", "png", "jpg", "jpeg", "webp", "gif", "heic", "heif", "bmp")
        val USABLE = PICTURES + setOf("rnote", "xopp", "pdf", "txt")
    }
}
