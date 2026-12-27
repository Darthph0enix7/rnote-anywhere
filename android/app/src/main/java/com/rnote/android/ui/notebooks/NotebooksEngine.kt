package com.rnote.android.ui.notebooks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The sidebar's engine: the port of `web/src/ui/WorkspaceBrowser.svelte`. It holds the one
 * immutable [state] and carries every action out through [callbacks]. The composables call
 * [actions]; they never call the storage.
 *
 * The rules of the web page hold here:
 * - The old list stays on screen until the listing for the folder shown now has finished
 *   (no empty flash when switching workspaces or opening a folder); a late answer of an
 *   older request is dropped. `listReady` is true only when the entries belong to the
 *   folder shown now, so "empty" is said only then.
 * - A folder that vanished falls back to the root.
 * - Every error is shown: [NotebooksState.loadError] at the top of the page, the inline
 *   field's own error inside it, the dialog's inside the dialog.
 *
 * [cache] is the listing of the last time the page was shown, if the app kept it.
 */
class NotebooksEngine(
    private val callbacks: NotebooksCallbacks,
    private val scope: CoroutineScope,
    /** Identifies the store whose cache this page uses; a different one starts clean. */
    store: Any? = null,
    cache: NotebooksCache? = null,
    private val searchDelayMs: Long = 220,
    private val reloadDelayMs: Long = 150,
) {
    private val usableCache: NotebooksCache? = cache?.takeIf { store != null && it.store === store }

    var state by mutableStateOf(
        if (usableCache == null) {
            NotebooksState()
        } else {
            NotebooksState(
                workspaceId = usableCache.workspaceId,
                segments = usableCache.segments,
                entries = usableCache.entries,
                listReady = usableCache.loaded &&
                    usableCache.entriesWorkspace == usableCache.workspaceId &&
                    usableCache.entriesSegments == usableCache.segments,
            )
        },
    )
        private set

    /** The workspace the entries of [NotebooksState.entries] belong to and the folder they are in. */
    private var entriesAt: Pair<String?, List<String>> =
        if (usableCache == null) null to emptyList() else usableCache.entriesWorkspace to usableCache.entriesSegments

    /** The latest listing request; answers of older ones are dropped. */
    private var folderRequest = 0
    private var searchTimer: Job? = null
    private var reloadTimer: Job? = null
    private var searchRequest = 0
    private var booted = false

    /** The workspace shown: the one named, else the first. */
    val current: NotebooksWorkspace?
        get() = state.workspaces.firstOrNull { it.id == state.workspaceId } ?: state.workspaces.firstOrNull()

    private fun shownKey(): Pair<String?, List<String>> = current?.id to state.segments

    /** The rows still belong to the folder shown before, e.g. the second tap of a double tap. */
    private fun stale(): Boolean = entriesAt != shownKey()

    private fun setEntries(where: Pair<String?, List<String>>, entries: List<NotebooksEntry>) {
        entriesAt = where
        state = state.copy(entries = entries, listReady = true)
    }

    private fun setPending() {
        state = state.copy(listReady = false)
    }

    /** The listing as of now, for the app to keep while the page is not shown. */
    fun snapshot(store: Any? = null): NotebooksCache = NotebooksCache(
        store = store,
        workspaceId = state.workspaceId,
        segments = state.segments,
        entries = state.entries,
        entriesWorkspace = entriesAt.first,
        entriesSegments = entriesAt.second,
        loaded = state.listReady,
    )

    // ---- Start and refresh -------------------------------------------------------------

    /** Reads the workspaces the first time the page shows them. */
    fun start() {
        if (booted) return
        booted = true
        scope.launch { loadWorkspaces(pick = true) }
    }

    /** The store reported a change (a note was saved here or in another window): refresh after a pause. */
    fun notifyChanged() {
        if (!booted) return
        reloadTimer?.cancel()
        reloadTimer = scope.launch {
            delay(reloadDelayMs)
            loadWorkspaces(pick = false)
            if (state.trashOpen) refreshTrashQuiet()
        }
    }

    /** The note in the active tab, or null: its row is marked. */
    fun showOpenNote(ref: NotebooksNoteRef?) {
        if (state.openNote != ref) state = state.copy(openNote = ref)
    }

    private suspend fun refreshTrashQuiet() {
        val id = state.workspaceId ?: return
        try {
            val trash = callbacks.listTrash(id)
            // A late answer is dropped: show it only if the same workspace is still shown and
            // the trash is still open.
            if (state.trashOpen && state.workspaceId == id) state = state.copy(trash = trash)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
        }
    }

    private suspend fun loadWorkspaces(pick: Boolean) {
        try {
            val list = callbacks.listWorkspaces()
            if (pick) {
                if (state.workspaceId == null && list.isNotEmpty()) {
                    state = state.copy(workspaceId = list.first().id)
                }
            } else if (state.workspaceId != null && list.none { it.id == state.workspaceId }) {
                entriesAt = null to emptyList()
                state = state.copy(workspaceId = list.firstOrNull()?.id, segments = emptyList(), listReady = false, entries = emptyList())
            }
            state = state.copy(workspaces = list)
            loadFolder()
            val storage = try {
                callbacks.storageInfo()
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                null
            }
            state = state.copy(storage = storage)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            state = state.copy(loadError = errorMessage(e))
        }
    }

    /**
     * Lists the folder shown now. The old list stays on screen until the new one arrives;
     * a late answer of an older request is dropped.
     */
    private suspend fun loadFolder() {
        val request = ++folderRequest
        val workspaceId = state.workspaceId
        val where = state.segments
        if (workspaceId == null) {
            setEntries(null to emptyList(), emptyList())
            return
        }
        val key = workspaceId to where
        try {
            state = state.copy(loadError = "")
            // Like desktop: without files that can not be opened
            val all = callbacks.listFolder(workspaceId, where)
            if (request != folderRequest) return
            setEntries(key, all.filter(::isListed))
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            if (request != folderRequest) return
            if (e.isFolderNotFound()) {
                // The folder vanished (renamed elsewhere or on disk): show the root.
                if (state.workspaceId == workspaceId && state.segments == where && where.isNotEmpty()) {
                    setPending()
                    state = state.copy(segments = emptyList())
                    loadFolder()
                }
                return
            }
            setEntries(key, emptyList())
            state = state.copy(loadError = errorMessage(e))
        }
    }

    // ---- What the page shows -----------------------------------------------------------

    /** True when the list shown may say "empty": the listing of the folder shown now is in. */
    fun isListReady(): Boolean = state.listReady && !stale()

    fun needsPermission(workspace: NotebooksWorkspace?): Boolean =
        workspace != null && workspace.kind == NotebooksKind.Folder &&
            (workspace.permission == NotebooksPermission.Prompt || workspace.permission == NotebooksPermission.Denied)

    fun isOpen(entry: NotebooksEntry): Boolean = isOpenNote(state.openNote, state.workspaceId, state.segments, entry.name)

    // ---- Workspaces --------------------------------------------------------------------

    private fun selectWorkspace(id: String) {
        if (id != state.workspaceId) {
            setPending()
            state = state.copy(workspaceId = id, segments = emptyList(), trashOpen = false)
        }
        scope.launch {
            loadFolder()
            callbacks.workspaceSelected(id)
        }
    }

    private fun openFolder(name: String) {
        setPending()
        state = state.copy(segments = state.segments + name)
        scope.launch { loadFolder() }
    }

    private fun up() {
        if (state.segments.isEmpty()) return
        setPending()
        state = state.copy(segments = state.segments.dropLast(1))
        scope.launch { loadFolder() }
    }

    private fun activate(entry: NotebooksEntry) {
        val id = state.workspaceId ?: return
        if (stale()) return
        if (entry.kind == NotebooksEntryKind.Folder) {
            openFolder(entry.name)
        } else {
            callbacks.openNote(NotebooksNoteRef(id, state.segments, entry.name))
        }
    }

    private fun createNote() {
        val id = state.workspaceId ?: return
        val segments = state.segments
        scope.launch {
            try {
                val made = callbacks.createNote(id, segments)
                state = state.copy(openNote = made)
                callbacks.openNote(made)
                loadFolder()
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                state = state.copy(loadError = errorMessage(e))
            }
        }
    }

    private fun moveWorkspace(delta: Int) {
        val w = current ?: return
        val index = state.workspaces.indexOfFirst { it.id == w.id }
        val to = index + delta
        if (index < 0 || to < 0 || to >= state.workspaces.size) return
        reorderWorkspace(w.id, to)
    }

    private fun reorderWorkspace(id: String, to: Int) {
        scope.launch {
            try {
                callbacks.reorderWorkspace(id, to)
                state = state.copy(workspaces = callbacks.listWorkspaces())
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                state = state.copy(loadError = errorMessage(e))
            }
        }
    }

    private fun startNewWorkspace() {
        state = state.copy(dialog = NotebooksDialog.New(), applyError = null)
    }

    private fun startEditWorkspace() {
        val w = current ?: return
        scope.launch {
            val (empty, count) = checkEmpty(w)
            if (current?.id != w.id) return@launch
            state = state.copy(
                dialog = NotebooksDialog.Edit(
                    workspace = w,
                    empty = empty,
                    emptyCount = count,
                    folderLabel = if (w.kind == NotebooksKind.Folder) callbacks.folderNameOf(w.id) else null,
                ),
                applyError = null,
            )
        }
    }

    /**
     * How many entries and trash items a private workspace holds: it may switch to a folder
     * only at 0. A failure to count is not 0: it is [ContentCountUnknown], which counts as
     * "not empty", because a change of folder must never be allowed on an unknown count.
     */
    private suspend fun countContent(id: String): Int = try {
        callbacks.countWorkspaceContent(id)
    } catch (e: Throwable) {
        if (e is CancellationException) throw e
        ContentCountUnknown
    }

    private suspend fun checkEmpty(w: NotebooksWorkspace): Pair<Boolean, Int> {
        if (w.kind != NotebooksKind.Private) return false to 0
        val count = countContent(w.id)
        return (count == 0) to count
    }

    private fun askRemoveWorkspace() {
        val w = current ?: return
        if (state.workspaces.size <= 1) return
        scope.launch {
            state = state.copy(busy = NotebooksBusy.RemoveAsk)
            val preview = try {
                callbacks.deletionPreview(w.id)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                null
            } finally {
                state = state.copy(busy = null)
            }
            val text = preview?.let { removalText(w, it) } ?: removalTextWithoutPreview(w)
            state = state.copy(dialog = NotebooksDialog.Remove(w.kind, text, w.id, w.name))
        }
    }

    private fun removeWorkspace() {
        val d = state.dialog as? NotebooksDialog.Remove ?: return
        // A second tap on the same button while it runs must not start the action again.
        if (state.busy == NotebooksBusy.Remove) return
        scope.launch {
            state = state.copy(busy = NotebooksBusy.Remove)
            try {
                callbacks.removeWorkspace(d.workspaceId, deleteNotes = d.kind == NotebooksKind.Private)
                val list = callbacks.listWorkspaces()
                state = state.copy(workspaces = list, dialog = null)
                val first = list.firstOrNull()
                if (first != null) {
                    selectWorkspace(first.id)
                } else {
                    entriesAt = null to emptyList()
                    state = state.copy(workspaceId = null, segments = emptyList(), entries = emptyList(), listReady = true)
                }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                state = state.copy(loadError = errorMessage(e), dialog = null)
            } finally {
                state = state.copy(busy = null)
            }
        }
    }

    /** "Open Workspace Folder" of the folder menu: picks a folder and adds it as a workspace. */
    private fun addWorkspaceFolder() {
        scope.launch {
            val pick = try {
                callbacks.chooseFolder()
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                // A picker closed by the user is not an error.
                if (!e.isCancelled()) state = state.copy(loadError = errorMessage(e))
                return@launch
            } ?: return@launch
            try {
                val existing = callbacks.workspaceForFolder(pick)
                if (existing != null) {
                    state = state.copy(workspaces = callbacks.listWorkspaces())
                    selectWorkspace(existing.id)
                    return@launch
                }
                // Folders in different places can have the same name, workspaces can not
                val taken = callbacks.listWorkspaces().map { it.name.lowercase() }.toSet()
                var name = pick.name
                var i = 2
                while (name.lowercase() in taken) {
                    name = "${pick.name} $i"
                    i += 1
                }
                val made = callbacks.addFolderWorkspace(pick, NotebooksFields(name, DEFAULT_WORKSPACE_COLOR, DEFAULT_WORKSPACE_ICON))
                state = state.copy(workspaces = callbacks.listWorkspaces())
                selectWorkspace(made.id)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                state = state.copy(loadError = errorMessage(e))
            }
        }
    }

    private fun requestPermission() {
        val w = current ?: return
        scope.launch {
            try {
                callbacks.requestPermission(w.id)
                val list = callbacks.listWorkspaces()
                state = state.copy(workspaces = list)
                if (list.firstOrNull { it.id == w.id }?.permission == NotebooksPermission.Granted) loadFolder()
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                state = state.copy(loadError = errorMessage(e))
            }
        }
    }

    // ---- Workspace dialog --------------------------------------------------------------

    /** The directory button: asks the platform for a folder; only remembered in the dialog. */
    private fun chooseDirectory() {
        if (state.dialog !is NotebooksDialog.New && state.dialog !is NotebooksDialog.Edit) return
        scope.launch {
            try {
                val pick = callbacks.chooseFolder() ?: return@launch
                setDialogFolder(pick)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                if (e.isCancelled()) return@launch
                setDialogChooseError(errorMessage(e))
            }
        }
    }

    private fun setDialogFolder(pick: NotebooksFolderPick) {
        state = when (val d = state.dialog) {
            is NotebooksDialog.New -> state.copy(dialog = d.copy(folder = pick, chooseError = ""))
            is NotebooksDialog.Edit -> state.copy(dialog = d.copy(folder = pick, chooseError = ""))
            else -> state
        }
    }

    private fun setDialogChooseError(message: String) {
        state = when (val d = state.dialog) {
            is NotebooksDialog.New -> state.copy(dialog = d.copy(chooseError = message))
            is NotebooksDialog.Edit -> state.copy(dialog = d.copy(chooseError = message))
            else -> state
        }
    }

    /** Why this folder can not be used for the workspace, or null. */
    private suspend fun folderProblem(pick: NotebooksFolderPick, id: String?): String? {
        val existing = callbacks.workspaceForFolder(pick)
        if (existing != null && existing.id != id) return "This folder already is the workspace \"${existing.name}\"."
        // Their next save would go to the new folder
        if (id != null && existing == null && callbacks.hasOpenNotes(id)) {
            return "Close the open notes of this workspace first, then change its folder."
        }
        return null
    }

    /**
     * Saves the workspace dialog. A new workspace starts private; with a folder picked it is
     * a real folder from the start, and the folder's name is used when no name was typed.
     * The directory change of an edit takes effect only now.
     */
    private fun applyWorkspace(fields: NotebooksFields) {
        val d = state.dialog
        if (d !is NotebooksDialog.New && d !is NotebooksDialog.Edit) return
        // A second tap on Apply while it runs must not create or update the workspace twice.
        if (state.busy == NotebooksBusy.Apply) return
        scope.launch {
            state = state.copy(busy = NotebooksBusy.Apply, applyError = null)
            try {
                val problem = applyNotebook(fields, d)
                state = state.copy(applyError = problem)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                state = state.copy(applyError = errorMessage(e))
            } finally {
                state = state.copy(busy = null)
            }
        }
    }

    private suspend fun applyNotebook(fields: NotebooksFields, d: NotebooksDialog): String? {
        val pick = when (d) {
            is NotebooksDialog.New -> d.folder
            is NotebooksDialog.Edit -> d.folder
            else -> null
        }
        if (pick != null) {
            folderProblem(pick, (d as? NotebooksDialog.Edit)?.workspace?.id)?.let { return it }
        }
        return when (d) {
            is NotebooksDialog.New -> {
                val made = if (pick != null) {
                    callbacks.addFolderWorkspace(pick, fields.copy(name = fields.name.ifEmpty { pick.name }))
                } else {
                    callbacks.createPrivateWorkspace(fields)
                }
                state = state.copy(workspaces = callbacks.listWorkspaces(), dialog = null)
                selectWorkspace(made.id)
                null
            }
            is NotebooksDialog.Edit -> {
                val before = d.workspace
                // A private workspace may only become a folder while it is empty; check again
                // here in case a note was made while the dialog was open.
                if (pick != null && before.kind == NotebooksKind.Private) {
                    val (empty, _) = checkEmpty(before)
                    if (!empty) return "This workspace has notes in it, so its folder can not be changed."
                }
                callbacks.updateWorkspace(before.id, fields)
                if (pick != null) callbacks.setWorkspaceFolder(before.id, pick)
                state = state.copy(workspaces = callbacks.listWorkspaces(), dialog = null)
                if (pick != null && state.workspaceId == before.id) {
                    setPending()
                    loadFolder()
                }
                null
            }
            else -> null
        }
    }

    private fun dismissDialog() {
        state = state.copy(dialog = null, applyError = null)
    }

    // ---- Entries: menu actions and the inline fields ----------------------------------

    private fun startNewFolder() {
        state = state.copy(inline = NotebooksInline(entry = null, value = "", workspaceId = state.workspaceId, segments = state.segments))
    }

    private fun startRename(entry: NotebooksEntry) {
        state = state.copy(
            inline = NotebooksInline(
                entry = entry,
                value = entry.name,
                error = state.inline?.error ?: "",
                workspaceId = state.workspaceId,
                segments = state.segments,
            ),
        )
    }

    private fun cancelInline() {
        state = state.copy(inline = null)
    }

    private fun setInlineValue(value: String) {
        val inline = state.inline ?: return
        state = state.copy(inline = inline.copy(value = value, error = ""))
    }

    private fun confirmInline() {
        val inline = state.inline ?: return
        // A second tap on the same button must not start the action again.
        if (state.busy == NotebooksBusy.Inline) return
        // Confirm in the workspace and folder the field was opened in, not in whatever the
        // page shows now (the field stays open while the page changes under it).
        val id = inline.workspaceId ?: return
        val typed = inline.value.trim()
        if (typed.isEmpty()) return
        val segments = inline.segments
        if (!inline.renaming) {
            scope.launch {
                state = state.copy(busy = NotebooksBusy.Inline)
                try {
                    callbacks.createFolder(id, segments, typed)
                    if (state.inline === inline) state = state.copy(inline = null)
                    loadFolder()
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    if (state.inline === inline) setInlineError(errorMessage(e))
                } finally {
                    state = state.copy(busy = null)
                }
            }
            return
        }
        val original = inline.entry!!
        val name = original.name
        val to = renamedTo(original, typed)
        if (to == name) {
            state = state.copy(inline = null)
            return
        }
        scope.launch {
            state = state.copy(busy = NotebooksBusy.Inline)
            try {
                val made = callbacks.renameEntry(id, segments, name, to)
                if (state.inline === inline) state = state.copy(inline = null)
                callbacks.followMove(NotebooksNoteRef(id, segments, name), made)
                loadFolder()
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                if (state.inline === inline) setInlineError(errorMessage(e))
            } finally {
                state = state.copy(busy = null)
            }
        }
    }

    private fun setInlineError(message: String) {
        val inline = state.inline ?: return
        state = state.copy(inline = inline.copy(error = message))
    }

    private fun duplicate(entry: NotebooksEntry) {
        val id = state.workspaceId ?: return
        val segments = state.segments
        scope.launch {
            try {
                callbacks.duplicateEntry(id, segments, entry.name)
                loadFolder()
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                state = state.copy(loadError = errorMessage(e))
            }
        }
    }

    private fun trash(entry: NotebooksEntry) {
        val id = state.workspaceId ?: return
        val segments = state.segments
        scope.launch {
            try {
                callbacks.trashEntry(id, segments, entry.name)
                callbacks.forgetEntry(NotebooksNoteRef(id, segments, entry.name))
                loadFolder()
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                state = state.copy(loadError = errorMessage(e))
            }
        }
    }

    /** A drag that was dropped: the entry moved into the folder [on], or into this folder. */
    private fun dropEntry(from: NotebooksEntry, on: NotebooksEntry?) {
        val id = state.workspaceId ?: return
        if (stale()) return
        val segments = state.segments
        if (on != null && from.name == on.name && from.kind == NotebooksEntryKind.Folder) return
        val ref = NotebooksNoteRef(id, segments, from.name)
        val target = NotebooksNoteRef(id, if (on == null) segments else segments + on.name, from.name)
        scope.launch {
            try {
                val moved = callbacks.moveEntry(ref, target)
                callbacks.followMove(ref, moved)
                loadFolder()
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                state = state.copy(loadError = errorMessage(e))
            }
        }
    }

    // ---- Search ------------------------------------------------------------------------

    private fun openSearch() {
        state = state.copy(searchOpen = true, trashOpen = false)
    }

    private fun closeSearch() {
        searchTimer?.cancel()
        searchRequest += 1
        state = state.copy(searchOpen = false, query = "", hits = emptyList(), searching = false)
    }

    private fun setQuery(query: String) {
        state = state.copy(query = query)
        searchTimer?.cancel()
        searchTimer = scope.launch {
            delay(searchDelayMs)
            runSearch()
        }
    }

    private suspend fun runSearch() {
        val q = state.query.trim()
        if (q.isEmpty()) {
            state = state.copy(hits = emptyList(), searching = false)
            return
        }
        val request = ++searchRequest
        state = state.copy(searching = true)
        try {
            val hits = callbacks.search(q, state.workspaceId)
            if (request == searchRequest) state = state.copy(hits = hits)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            if (request == searchRequest) state = state.copy(hits = emptyList(), loadError = errorMessage(e))
        } finally {
            if (request == searchRequest) state = state.copy(searching = false)
        }
    }

    // ---- Trash -------------------------------------------------------------------------

    private fun openTrash() {
        val id = state.workspaceId ?: return
        searchTimer?.cancel()
        searchRequest += 1
        // The old list goes at once: the items of the previous trash (another workspace or an
        // earlier opening) must never be shown, and "delete for good" takes the name from it.
        state = state.copy(trashOpen = true, trash = emptyList(), searchOpen = false, query = "", hits = emptyList(), searching = false, trashBusy = true)
        scope.launch {
            try {
                val trash = callbacks.listTrash(id)
                // Drop a late answer: it belongs to the trash of another workspace or to an
                // opening that is over.
                if (state.trashOpen && state.workspaceId == id) state = state.copy(trash = trash)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                if (state.trashOpen && state.workspaceId == id) state = state.copy(loadError = errorMessage(e))
            } finally {
                if (state.trashOpen && state.workspaceId == id) state = state.copy(trashBusy = false)
            }
        }
    }

    private fun closeTrash() {
        state = state.copy(trashOpen = false)
    }

    private suspend fun refreshTrash(id: String) {
        val trash = callbacks.listTrash(id)
        // Only the trash of the workspace shown, and only while it is open.
        if (state.trashOpen && state.workspaceId == id) state = state.copy(trash = trash)
    }

    private fun restoreTrash(item: NotebooksTrashItem) {
        val id = state.workspaceId ?: return
        scope.launch {
            try {
                callbacks.restoreTrash(id, item.name)
                refreshTrash(id)
                loadFolder()
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                state = state.copy(loadError = errorMessage(e))
            }
        }
    }

    private fun deleteTrash(item: NotebooksTrashItem) {
        val id = state.workspaceId ?: return
        scope.launch {
            try {
                callbacks.deleteTrash(id, item.name)
                refreshTrash(id)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                state = state.copy(loadError = errorMessage(e))
            }
        }
    }

    private fun emptyTrash() {
        val id = state.workspaceId ?: return
        // A second tap while the trash empties must not start it twice.
        if (state.busy == NotebooksBusy.Trash) return
        scope.launch {
            state = state.copy(busy = NotebooksBusy.Trash)
            try {
                callbacks.emptyTrash(id)
                // Only the trash of the workspace shown, and only while it is open.
                if (state.trashOpen && state.workspaceId == id) state = state.copy(trash = emptyList())
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                if (state.trashOpen && state.workspaceId == id) state = state.copy(loadError = errorMessage(e))
            } finally {
                state = state.copy(busy = null)
            }
        }
    }

    private fun openHit(hit: NotebooksSearchHit) {
        // Close the search in every case: a hit opens the note or shows the folder.
        closeSearch()
        if (hit.entry.kind == NotebooksEntryKind.Folder) {
            // Show that folder: its workspace first, then the path into it (the hit names the
            // folder it is in, so the folder itself is one step further).
            val segments = hit.segments + hit.entry.name
            setPending()
            state = if (state.workspaceId != hit.workspace) {
                callbacks.workspaceSelected(hit.workspace)
                state.copy(workspaceId = hit.workspace, segments = segments, trashOpen = false)
            } else {
                state.copy(segments = segments)
            }
            scope.launch { loadFolder() }
            return
        }
        callbacks.openNote(NotebooksNoteRef(hit.workspace, hit.segments, hit.entry.name))
    }

    // ---- The actions the composables call ----------------------------------------------

    val actions: NotebooksActions = object : NotebooksActions {
        override fun selectWorkspace(id: String) = this@NotebooksEngine.selectWorkspace(id)
        override fun openFolder(name: String) = this@NotebooksEngine.openFolder(name)
        override fun up() = this@NotebooksEngine.up()
        override fun activate(entry: NotebooksEntry) = this@NotebooksEngine.activate(entry)
        override fun createNote() = this@NotebooksEngine.createNote()
        override fun openSearch() = this@NotebooksEngine.openSearch()
        override fun closeSearch() = this@NotebooksEngine.closeSearch()
        override fun setQuery(query: String) = this@NotebooksEngine.setQuery(query)
        override fun openTrash() = this@NotebooksEngine.openTrash()
        override fun closeTrash() = this@NotebooksEngine.closeTrash()
        override fun restoreTrash(item: NotebooksTrashItem) = this@NotebooksEngine.restoreTrash(item)
        override fun deleteTrash(item: NotebooksTrashItem) = this@NotebooksEngine.deleteTrash(item)
        override fun emptyTrash() = this@NotebooksEngine.emptyTrash()
        override fun startNewFolder() = this@NotebooksEngine.startNewFolder()
        override fun startRename(entry: NotebooksEntry) = this@NotebooksEngine.startRename(entry)
        override fun setInlineValue(value: String) = this@NotebooksEngine.setInlineValue(value)
        override fun confirmInline() = this@NotebooksEngine.confirmInline()
        override fun cancelInline() = this@NotebooksEngine.cancelInline()
        override fun duplicate(entry: NotebooksEntry) = this@NotebooksEngine.duplicate(entry)
        override fun trash(entry: NotebooksEntry) = this@NotebooksEngine.trash(entry)
        override fun dropEntry(from: NotebooksEntry, on: NotebooksEntry?) = this@NotebooksEngine.dropEntry(from, on)
        override fun reorderWorkspace(id: String, to: Int) = this@NotebooksEngine.reorderWorkspace(id, to)
        override fun moveWorkspace(delta: Int) = this@NotebooksEngine.moveWorkspace(delta)
        override fun startNewWorkspace() = this@NotebooksEngine.startNewWorkspace()
        override fun startEditWorkspace() = this@NotebooksEngine.startEditWorkspace()
        override fun askRemoveWorkspace() = this@NotebooksEngine.askRemoveWorkspace()
        override fun removeWorkspace() = this@NotebooksEngine.removeWorkspace()
        override fun dismissDialog() = this@NotebooksEngine.dismissDialog()
        override fun chooseDirectory() = this@NotebooksEngine.chooseDirectory()
        override fun applyWorkspace(fields: NotebooksFields) = this@NotebooksEngine.applyWorkspace(fields)
        override fun addWorkspaceFolder() = this@NotebooksEngine.addWorkspaceFolder()
        override fun requestPermission() = this@NotebooksEngine.requestPermission()
        override fun openHit(hit: NotebooksSearchHit) = this@NotebooksEngine.openHit(hit)
        override fun notifyChanged() = this@NotebooksEngine.notifyChanged()
    }
}
