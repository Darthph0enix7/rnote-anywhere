package com.rnote.android.ui.notebooks

import kotlinx.coroutines.delay

/**
 * A workspace in memory for the sidebar tests: workspaces, folders of entries, trash, search
 * and the workspace actions, all synchronous. Failures are thrown as [NotebooksError] the way
 * the storage reports them. Every call is written to [log] so a test can assert on it.
 */
class FakeNotebooks(
    var workspaces: MutableList<NotebooksWorkspace> = mutableListOf(ws("w1", "My Notes", "#3584e4", "folder")),
) : NotebooksCallbacks {
    /** Folder contents by `workspace + "/" + segments.join("/")`. */
    val folders = mutableMapOf<String, MutableList<NotebooksEntry>>()
    val trash = mutableMapOf<String, MutableList<NotebooksTrashItem>>()
    val storage = NotebooksStorageInfo(usage = 0, quota = null, persistent = true)
    val log = mutableListOf<String>()
    val opened = mutableListOf<NotebooksNoteRef>()
    val selectedIds = mutableListOf<String>()
    val followMoves = mutableListOf<Pair<NotebooksNoteRef, NotebooksNoteRef>>()
    val forgotten = mutableListOf<NotebooksNoteRef>()

    /** A listing of this folder waits for [gate] to complete (to test slow listings and their order). */
    var folderGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    /** Thrown by the next failing action: message and optional special code. */
    var failure: NotebooksError? = null
    var folderNameOf: (String) -> String? = { null }
    var hasOpenNotes: (String) -> Boolean = { false }
    var choosePicker: (() -> NotebooksFolderPick?)? = null
    /** The tree Uri of each folder workspace, by workspace id. */
    val folderUris = mutableMapOf<String, String>()
    var preview: NotebooksDeletionPreview? = NotebooksDeletionPreview(notes = 2, others = 1, folders = 1)
    /** True: countWorkspaceContent throws, as when the listing fails. */
    var countFails = false
    var listWorkspacesGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    /** Each listing of the trash takes the next gate of [trashGates] and waits for it. */
    val trashGates = ArrayDeque<kotlinx.coroutines.CompletableDeferred<Unit>>()
    /** Creating or updating a workspace waits for this gate to complete. */
    var workspaceGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    /** Creating a folder waits for this gate to complete. */
    var createFolderGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    private fun maybeFail() {
        failure?.let { val e = it; if (e.code != null) failure = null; throw e }
    }

    private fun key(workspace: String, segments: List<String>) = workspace + "/" + segments.joinToString("/")

    override suspend fun listWorkspaces(): List<NotebooksWorkspace> {
        log += "listWorkspaces"
        listWorkspacesGate?.let { it.await() }
        return workspaces.toList()
    }

    override suspend fun listFolder(workspace: String, segments: List<String>): List<NotebooksEntry> {
        log += "listFolder $workspace ${segments.joinToString("/")}"
        val gate = folderGate
        if (gate != null) gate.await()
        maybeFail()
        return folders[key(workspace, segments)]?.toList() ?: emptyList()
    }

    override suspend fun listTrash(workspace: String): List<NotebooksTrashItem> {
        log += "listTrash $workspace"
        val gate = if (trashGates.isEmpty()) null else trashGates.removeFirst()
        gate?.await()
        maybeFail()
        return trash[workspace]?.toList() ?: emptyList()
    }

    override suspend fun storageInfo(): NotebooksStorageInfo? = storage

    override suspend fun createNote(workspace: String, segments: List<String>): NotebooksNoteRef {
        log += "createNote $workspace ${segments.joinToString("/")}"
        maybeFail()
        val dir = folders.getOrPut(key(workspace, segments)) { mutableListOf() }
        val name = uniqueName(dir, "note.rnote")
        dir += NotebooksEntry(name, NotebooksEntryKind.Note)
        return NotebooksNoteRef(workspace, segments, name)
    }

    override suspend fun createFolder(workspace: String, segments: List<String>, name: String) {
        log += "createFolder $workspace $name"
        createFolderGate?.let { it.await() }
        maybeFail()
        val dir = folders.getOrPut(key(workspace, segments)) { mutableListOf() }
        if (dir.any { it.name.equals(name, ignoreCase = true) }) throw NotebooksError("There is already a folder or file called \"$name\" in this folder.")
        dir += NotebooksEntry(name, NotebooksEntryKind.Folder)
    }

    override suspend fun renameEntry(workspace: String, segments: List<String>, name: String, to: String): NotebooksNoteRef {
        log += "renameEntry $name -> $to"
        maybeFail()
        val dir = folders.getOrPut(key(workspace, segments)) { mutableListOf() }
        if (dir.any { it.name.equals(to, ignoreCase = true) && it.name != name }) throw NotebooksError("There is already a folder or file called \"$to\" in this folder.")
        val at = dir.indexOfFirst { it.name == name }
        if (at >= 0) dir[at] = dir[at].copy(name = to)
        return NotebooksNoteRef(workspace, segments, to)
    }

    override suspend fun duplicateEntry(workspace: String, segments: List<String>, name: String) {
        log += "duplicateEntry $name"
        maybeFail()
        val dir = folders.getOrPut(key(workspace, segments)) { mutableListOf() }
        val (stem, ext) = splitExtension(name)
        val copy = "$stem - 1$ext"
        dir += NotebooksEntry(copy, dir.first { it.name == name }.kind)
    }

    override suspend fun moveEntry(from: NotebooksNoteRef, to: NotebooksNoteRef): NotebooksNoteRef {
        log += "moveEntry ${from.name} -> ${to.segments.joinToString("/")}"
        maybeFail()
        val src = folders.getOrPut(key(from.workspace, from.segments)) { mutableListOf() }
        val entry = src.firstOrNull { it.name == from.name } ?: throw NotebooksError("The file is no longer there.")
        src.remove(entry)
        val dst = folders.getOrPut(key(to.workspace, to.segments)) { mutableListOf() }
        dst += entry
        return to.copy(name = entry.name)
    }

    override suspend fun trashEntry(workspace: String, segments: List<String>, name: String) {
        log += "trashEntry $name"
        maybeFail()
        val dir = folders.getOrPut(key(workspace, segments)) { mutableListOf() }
        val entry = dir.firstOrNull { it.name == name } ?: throw NotebooksError("The file is no longer there.")
        dir.remove(entry)
        trash.getOrPut(workspace) { mutableListOf() } += NotebooksTrashItem(entry.name, entry.kind, 32)
    }

    override suspend fun restoreTrash(workspace: String, name: String) {
        log += "restoreTrash $name"
        maybeFail()
        val list = trash.getOrPut(workspace) { mutableListOf() }
        val item = list.firstOrNull { it.name == name } ?: return
        list.remove(item)
        folders.getOrPut(key(workspace, emptyList())) { mutableListOf() } += NotebooksEntry(item.name, item.kind)
    }

    override suspend fun deleteTrash(workspace: String, name: String) {
        log += "deleteTrash $name"
        maybeFail()
        trash.getOrPut(workspace) { mutableListOf() }.removeAll { it.name == name }
    }

    override suspend fun emptyTrash(workspace: String) {
        log += "emptyTrash $workspace"
        maybeFail()
        trash[workspace]?.clear()
    }

    override suspend fun search(query: String, workspace: String?): List<NotebooksSearchHit> {
        log += "search $query"
        maybeFail()
        val hits = mutableListOf<NotebooksSearchHit>()
        val needle = query.lowercase()
        for (w in workspaces) {
            if (workspace != null && w.id != workspace) continue
            for ((k, list) in folders) {
                if (!k.startsWith(w.id + "/")) continue
                val segs = k.removePrefix(w.id + "/").split("/").filter { it.isNotEmpty() }
                for (e in list) {
                    if (e.name.lowercase().contains(needle)) hits += NotebooksSearchHit(w.id, segs, e)
                }
            }
        }
        return hits
    }

    override suspend fun reorderWorkspace(id: String, to: Int) {
        log += "reorderWorkspace $id -> $to"
        maybeFail()
        val from = workspaces.indexOfFirst { it.id == id }
        if (from < 0) return
        val w = workspaces.removeAt(from)
        workspaces.add(to.coerceIn(0, workspaces.size), w)
    }

    override suspend fun removeWorkspace(id: String, deleteNotes: Boolean) {
        log += "removeWorkspace $id $deleteNotes"
        maybeFail()
        workspaces.removeAll { it.id == id }
    }

    override suspend fun requestPermission(id: String) {
        log += "requestPermission $id"
        maybeFail()
        val at = workspaces.indexOfFirst { it.id == id }
        if (at >= 0) workspaces[at] = workspaces[at].copy(permission = NotebooksPermission.Granted)
    }

    override suspend fun deletionPreview(id: String): NotebooksDeletionPreview? = preview

    override suspend fun createPrivateWorkspace(fields: NotebooksFields): NotebooksWorkspace {
        log += "createPrivateWorkspace ${fields.name}"
        workspaceGate?.let { it.await() }
        maybeFail()
        val ws = NotebooksWorkspace("w${workspaces.size + 1}", fields.name, fields.color, fields.icon, NotebooksKind.Private, NotebooksPermission.Private)
        workspaces += ws
        return ws
    }

    override suspend fun addFolderWorkspace(pick: NotebooksFolderPick, fields: NotebooksFields): NotebooksWorkspace {
        log += "addFolderWorkspace ${pick.uri} ${pick.name} ${fields.name}"
        maybeFail()
        val ws = NotebooksWorkspace("w${workspaces.size + 1}", fields.name, fields.color, fields.icon, NotebooksKind.Folder, NotebooksPermission.Granted)
        workspaces += ws
        folderUris[ws.id] = pick.uri
        return ws
    }

    override suspend fun updateWorkspace(id: String, fields: NotebooksFields) {
        log += "updateWorkspace $id ${fields.name}"
        workspaceGate?.let { it.await() }
        maybeFail()
        val at = workspaces.indexOfFirst { it.id == id }
        if (at >= 0) workspaces[at] = workspaces[at].copy(name = fields.name.ifEmpty { workspaces[at].name }, color = fields.color, icon = fields.icon)
    }

    override suspend fun setWorkspaceFolder(id: String, pick: NotebooksFolderPick) {
        log += "setWorkspaceFolder $id ${pick.uri} ${pick.name}"
        maybeFail()
        val at = workspaces.indexOfFirst { it.id == id }
        if (at >= 0) workspaces[at] = workspaces[at].copy(kind = NotebooksKind.Folder, permission = NotebooksPermission.Granted)
        folderUris[id] = pick.uri
    }

    override suspend fun countWorkspaceContent(id: String): Int {
        if (countFails) throw NotebooksError("The workspace could not be read.")
        return (folders[key(id, emptyList())]?.size ?: 0) + (trash[id]?.size ?: 0)
    }

    override fun folderNameOf(id: String): String? = folderNameOf.invoke(id)

    override suspend fun workspaceForFolder(pick: NotebooksFolderPick): NotebooksWorkspace? =
        workspaces.firstOrNull { it.kind == NotebooksKind.Folder && folderUris[it.id] == pick.uri }

    override suspend fun chooseFolder(): NotebooksFolderPick? = choosePicker?.invoke()

    override suspend fun hasOpenNotes(id: String): Boolean = hasOpenNotes.invoke(id)

    override fun followMove(from: NotebooksNoteRef, to: NotebooksNoteRef) {
        followMoves += from to to
    }

    override fun forgetEntry(where: NotebooksNoteRef) {
        forgotten += where
    }

    override fun openNote(ref: NotebooksNoteRef) {
        opened += ref
    }

    override fun workspaceSelected(id: String) {
        selectedIds += id
    }

    private fun uniqueName(dir: List<NotebooksEntry>, name: String): String {
        if (dir.none { it.name.equals(name, ignoreCase = true) }) return name
        val (stem, ext) = splitExtension(name)
        var i = 1
        while (dir.any { it.name.equals("$stem - $i$ext", ignoreCase = true) }) i += 1
        return "$stem - $i$ext"
    }

    companion object {
        fun ws(id: String, name: String, color: String, icon: String, kind: NotebooksKind = NotebooksKind.Private, permission: NotebooksPermission = NotebooksPermission.Private) =
            NotebooksWorkspace(id, name, color, icon, kind, permission)

        fun note(name: String) = NotebooksEntry(name, NotebooksEntryKind.Note)
        fun folder(name: String) = NotebooksEntry(name, NotebooksEntryKind.Folder)
        fun other(name: String) = NotebooksEntry(name, NotebooksEntryKind.Other)
    }
}

/** Waits a little for the engine's coroutines to run (the scope is the UI thread). */
suspend fun settle(ms: Long = 120) = delay(ms)
