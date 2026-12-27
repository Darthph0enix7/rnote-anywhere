package com.rnote.android.workspace

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The workspace storage: the one object the interface talks to for workspaces, folders, notes, the
 * trash, search and storage information. It is the counterpart of `web/src/workspace`.
 *
 * Two kinds of workspace go through the same code:
 *  - private: a folder in the app's `filesDir/rnote-workspaces/<id>`, lost when the app is
 *    uninstalled.
 *  - folder: a folder picked through the Storage Access Framework, with a persistable read and
 *    write permission. If the permission or the folder is gone, the workspace stays listed with a
 *    permission state and the operations fail with [ErrorCode.NEEDS_PERMISSION] or
 *    [ErrorCode.FOLDER_NOT_FOUND].
 *
 * Every operation runs its file work on [Dispatchers.IO] and never on the main thread. Changes are
 * reported on [changes]; the state itself is read through the functions, which do not block the
 * caller's thread.
 */
class WorkspaceStore private constructor(
    private val storage: AppStorage,
    base: File,
) {
    /** The private storage folder of the app, `<filesDir>/rnote-workspaces`. */
    private val privateRootDir = File(base, "rnote-workspaces")

    /** The saved list lives next to the private folder. */
    private val meta = WorkspaceMeta(File(base, "workspaces.json"))
    private val saf = SafProvider(storage)
    private val changes = MutableSharedFlow<WorkspaceChange>(extraBufferCapacity = 64)
    private val listeners = CopyOnWriteArrayList<(WorkspaceChange) -> Unit>()
    /** The workspaces as saved. Written only after the list file was written; read from every thread. */
    @Volatile
    private var records: List<WorkspaceMeta.Stored> = emptyList()
    private var loaded = false

    /**
     * One lock for everything that changes a workspace, its list or its files: a mutation holds
     * it from the first check to the last write, so two calls in flight (an autosave during a
     * rename or a move) run one after the other. Listing, reading and search do not take it and
     * never wait for a long write.
     */
    private val mutation = Mutex()

    /** What changed, in order. Collect it to refresh a folder listing or the workspace list. */
    val changeFlow: SharedFlow<WorkspaceChange> get() = changes.asSharedFlow()

    /** Adds a listener for changes and returns the way to stop listening. */
    fun addChangeListener(listener: (WorkspaceChange) -> Unit): AutoCloseable {
        listeners.add(listener)
        return AutoCloseable { listeners.remove(listener) }
    }

    private fun emit(change: WorkspaceChange) {
        listeners.forEach { it(change) }
        changes.tryEmit(change)
    }

    // Inline, so an early return inside an operation is written return@onIo. The dispatcher is
    // the storage's, so a test can run the file work on a thread of its own.
    private suspend inline fun <T> onIo(crossinline work: () -> T): T = withContext(storage.io) { work() }

    /** A change, one at a time: the lock is held for the whole operation, then the work runs on IO. */
    private suspend inline fun <T> onWrite(crossinline work: () -> T): T = withContext(storage.io) {
        mutation.withLock { work() }
    }

    /** Runs `work` under the change lock; for a test that needs the lock held, nothing else. */
    internal suspend fun <T> withMutationLock(work: suspend () -> T): T = mutation.withLock { work() }

    /**
     * Reads the saved list once. The store only counts as loaded after the read succeeded: a failed
     * read must not leave an empty list behind that the next save would write over the real one.
     */
    private fun load() {
        if (loaded) return
        val read = meta.read()
        if (meta.damaged) {
            records = read
            loaded = true
            adoptPrivateFolders()
            return
        }
        records = read
        loaded = true
        // The list file is missing (a first run, or it was deleted) while the private workspace
        // folders are still there: adopt them, exactly as for a damaged list, so the notes are
        // reachable and the next save does not leave them unlisted.
        if (read.isEmpty() && !missingList(meta)) adoptPrivateFolders()
    }

    private fun missingList(meta: WorkspaceMeta): Boolean = !meta.exists

    /**
     * A damaged or missing list lost which workspaces there were, but the notes are still in the
     * folders of `rnote-workspaces`. Every folder becomes a private workspace again, named
     * "Workspace", "Workspace 2", ... The recovered list is saved right away; a folder that still
     * has no usable name is asked once more by the next load.
     */
    private fun adoptPrivateFolders() {
        val root = privateRoot().file
        val folders = (root.listFiles() ?: emptyArray())
            .filter { it.isDirectory && !Names.isInternal(it.name) && !it.name.startsWith(TEMP_PREFIX) }
            .map { it.name }
            .sorted()
        val adopted = ArrayList<WorkspaceMeta.Stored>()
        for (id in folders) {
            if (records.any { it.id == id }) continue
            adopted.add(
                WorkspaceMeta.Stored(
                    id = id,
                    name = nextWorkspaceName(records + adopted),
                    color = WorkspaceDefaults.COLOR,
                    icon = WorkspaceDefaults.ICON,
                    kind = WorkspaceKind.PRIVATE,
                    folderUri = null,
                    folderName = null,
                    raw = kotlinx.serialization.json.JsonObject(emptyMap()),
                ),
            )
        }
        if (adopted.isNotEmpty()) {
            val next = records + adopted
            try {
                commit(next)
            } catch (_: Exception) {
                // The adopted list is usable now and written with the next save.
                records = next
            }
        }
    }

    /** Writes the list. Records change only when this returns: after a failed save memory and file agree. */
    private fun save(next: List<WorkspaceMeta.Stored> = records) {
        meta.write(next)
    }

    /** Makes `next` the list: written first, and taken into memory only after the write succeeded. */
    private fun commit(next: List<WorkspaceMeta.Stored>) {
        meta.write(next)
        records = next
    }

    private fun find(id: String): WorkspaceMeta.Stored = records.firstOrNull { it.id == id }
        ?: wsError(ErrorCode.WORKSPACE_NOT_FOUND, "That workspace no longer exists.")

    // -------------------------------------------------------------------------
    // Workspaces
    // -------------------------------------------------------------------------

    /** The workspaces, in the order the user put them, with their permissions. */
    suspend fun listWorkspaces(): List<Workspace> = onIo {
        guarded("list the workspaces") {
            load()
            records.map { describe(it) }
        }
    }

    suspend fun getWorkspace(id: String): Workspace = onIo {
        guarded("read the workspace") {
            load()
            describe(find(id))
        }
    }

    /** The permission of a folder workspace: check it without asking the user. */
    suspend fun workspacePermission(id: String): Permission = onIo {
        guarded("read the workspace") {
            load()
            permissionOf(find(id))
        }
    }

    /**
     * Asks for a folder workspace's permission again. The permission is checked against the
     * persisted tree permission: on Android the user grants it through the system folder picker,
     * so the caller should have picked the folder again and pass it to [reassignFolder].
     * Kept for parity with the web store: returns the current permission and does not ask.
     */
    suspend fun requestWorkspacePermission(id: String): Permission = workspacePermission(id)

    private fun permissionOf(record: WorkspaceMeta.Stored): Permission {
        if (record.kind == WorkspaceKind.PRIVATE) return Permission.PRIVATE
        val uri = record.folderUri?.let { Uri.parse(it) } ?: return Permission.DENIED
        if (!saf.hasPermission(uri)) return Permission.DENIED
        return Permission.GRANTED
    }

    private fun describe(record: WorkspaceMeta.Stored): Workspace = Workspace(
        id = record.id,
        name = record.name,
        color = record.color,
        icon = record.icon,
        kind = record.kind,
        permission = permissionOf(record),
    )

    /** Makes a private workspace: its notes go into a new folder in the app's private storage. */
    suspend fun createPrivateWorkspace(fields: WorkspaceFields = WorkspaceFields()): Workspace = onWrite {
        guarded("create the workspace") {
            load()
            val record = WorkspaceMeta.Stored(
                id = newId(),
                name = workspaceName(fields.name),
                color = WorkspaceIcons.cleanColor(fields.color ?: WorkspaceDefaults.COLOR),
                icon = WorkspaceIcons.toNotebookIcon(fields.icon ?: WorkspaceDefaults.ICON),
                kind = WorkspaceKind.PRIVATE,
                folderUri = null,
                folderName = null,
                raw = kotlinx.serialization.json.JsonObject(emptyMap()),
            )
            privateRoot().createDir(record.id)
            commit(records + record)
            emit(WorkspaceChange(record.id, emptyList(), null, WorkspaceChange.Action.WORKSPACES))
            describe(record)
        }
    }

    /**
     * Adds a folder the user picked as a workspace. [treeUri] is the tree Uri the system folder
     * picker granted; its persistable read and write permission is taken and kept. Removing such a
     * workspace later only forgets it; nothing in the folder is deleted.
     */
    suspend fun addFolderWorkspace(treeUri: Uri, fields: WorkspaceFields = WorkspaceFields()): Workspace = onWrite {
        guarded("add the folder") {
            load()
            saf.takePermission(treeUri)
            val record = WorkspaceMeta.Stored(
                id = newId(),
                name = workspaceName(fields.name ?: folderNameOf(treeUri)),
                color = WorkspaceIcons.cleanColor(fields.color ?: WorkspaceDefaults.COLOR),
                icon = WorkspaceIcons.toNotebookIcon(fields.icon ?: WorkspaceDefaults.ICON),
                kind = WorkspaceKind.FOLDER,
                folderUri = treeUri.toString(),
                folderName = folderNameOf(treeUri),
                raw = kotlinx.serialization.json.JsonObject(emptyMap()),
            )
            commit(records + record)
            emit(WorkspaceChange(record.id, emptyList(), null, WorkspaceChange.Action.WORKSPACES))
            describe(record)
        }
    }

    private fun folderNameOf(treeUri: Uri): String = try {
        saf.nameOf(android.provider.DocumentsContract.getTreeDocumentId(treeUri))
    } catch (_: Exception) {
        "Folder"
    }

    /** The folder workspace that already holds this tree Uri, if any: the same folder picked twice is one workspace. */
    suspend fun workspaceForFolder(treeUri: Uri): Workspace? = onIo {
        guarded("read the workspace") {
            load()
            records.firstOrNull { it.kind == WorkspaceKind.FOLDER && it.folderUri == treeUri.toString() }?.let { describe(it) }
        }
    }

    /**
     * Whether a private workspace holds nothing that could be left behind: nothing in its root (no
     * notes, files or folders, even empty ones) and an empty trash or none.
     */
    suspend fun isEmptyWorkspace(id: String): Boolean = onIo {
        guarded("check the workspace") {
            load()
            val record = find(id)
            val dir = try {
                rootOf(record, create = false)
            } catch (error: WorkspaceException) {
                if (error.code == ErrorCode.WORKSPACE_NOT_FOUND) return@onIo true
                throw error
            }
            for (name in dir.rawNames()) {
                if (name == Names.TRASH_SEGMENT) {
                    if (dir.subdir(name).rawNames().isNotEmpty()) return@onIo false
                    continue
                }
                if (name.startsWith(".rnote-tmp-")) continue
                // Any other entry at all, hidden or not: notes, files, folders.
                return@onIo false
            }
            true
        }
    }

    /**
     * Switches a workspace to a picked folder: the workspace keeps its id, name, colour and icon
     * and from then on keeps its notes in that folder. Only a private workspace with nothing
     * stored in it may be switched. A workspace that already is a folder keeps its notes wherever
     * they are. The old private folder is removed to leave nothing behind.
     */
    suspend fun setWorkspaceFolder(id: String, treeUri: Uri): Workspace = onWrite {
        guarded("change the folder") {
            load()
            val record = find(id)
            if (record.kind == WorkspaceKind.PRIVATE && !isEmptyWorkspaceSync(record)) {
                wsError(ErrorCode.NOT_EMPTY, "\"${record.name}\" has notes in it, so its folder can not be changed. Make a new workspace for a folder instead.")
            }
            val previous = record
            if (previous.kind == WorkspaceKind.FOLDER && previous.folderUri == treeUri.toString()) {
                // The folder it already has: nothing changes and no permission is taken again (a
                // grant taken again would be released below and the workspace would lose access).
                return@guarded describe(previous)
            }
            saf.takePermission(treeUri)
            val updated = record.copy(
                kind = WorkspaceKind.FOLDER,
                folderUri = treeUri.toString(),
                folderName = folderNameOf(treeUri),
            )
            commit(records.map { if (it.id == id) updated else it })
            if (previous.kind == WorkspaceKind.FOLDER) releaseIfUnused(previous.folderUri, id)
            if (previous.kind == WorkspaceKind.PRIVATE) {
                try {
                    File(privateRoot().file, previous.id).deleteRecursively()
                } catch (_: Exception) {
                }
            }
            emit(WorkspaceChange(id, emptyList(), null, WorkspaceChange.Action.WORKSPACES))
            describe(updated)
        }
    }

    private fun isEmptyWorkspaceSync(record: WorkspaceMeta.Stored): Boolean {
        val dir = rootOf(record, create = false)
        for (name in dir.rawNames()) {
            if (name == Names.TRASH_SEGMENT) {
                if (dir.subdir(name).rawNames().isNotEmpty()) return false
                continue
            }
            if (name.startsWith(".rnote-tmp-")) continue
            return false
        }
        return true
    }

    /**
     * Points a folder workspace at another picked folder, taking over the folder's name when no
     * name is given. Used when the old folder is gone and the user picks it again. A private
     * workspace is switched with [setWorkspaceFolder].
     */
    suspend fun reassignFolder(id: String, treeUri: Uri): Workspace = onWrite {
        guarded("change the folder") {
            load()
            val record = find(id)
            if (record.kind != WorkspaceKind.FOLDER) {
                wsError(ErrorCode.INVALID_MOVE, "\"${record.name}\" is a private workspace: switch it to a folder with setWorkspaceFolder.")
            }
            val previous = record.folderUri
            if (previous == treeUri.toString()) {
                // The folder it already has: nothing changes and no permission is taken again.
                return@guarded describe(record)
            }
            saf.takePermission(treeUri)
            val updated = record.copy(folderUri = treeUri.toString(), folderName = folderNameOf(treeUri))
            commit(records.map { if (it.id == id) updated else it })
            if (previous != null && previous != updated.folderUri) releaseIfUnused(previous, id)
            emit(WorkspaceChange(id, emptyList(), null, WorkspaceChange.Action.WORKSPACES))
            describe(updated)
        }
    }

    /** The name of a workspace's folder, for display, or null for a private workspace. */
    suspend fun folderName(id: String): String? = onIo {
        guarded("read the workspace") {
            load()
            val record = find(id)
            if (record.kind != WorkspaceKind.FOLDER) return@onIo null
            record.folderName ?: record.folderUri?.let { folderNameOf(Uri.parse(it)) }
        }
    }

    private fun workspaceName(requested: String?): String {
        if (requested == null) return suggestWorkspaceName()
        val trimmed = requested.trim()
        val claimed = records.firstOrNull { Names.sameName(it.name, trimmed) }
        if (claimed != null) wsError(ErrorCode.NAME_TAKEN, "A workspace named \"${claimed.name}\" already exists.")
        if (trimmed.isEmpty()) wsError(ErrorCode.INVALID_NAME, "A workspace needs a name.")
        if (requested.length > 160) wsError(ErrorCode.INVALID_NAME, "A workspace name can have at most 160 characters.")
        return trimmed
    }

    private fun suggestWorkspaceName(): String = nextWorkspaceName(records)

    private fun nextWorkspaceName(existing: List<WorkspaceMeta.Stored>): String {
        val used = existing.map { it.name.trim().lowercase() }.toSet()
        if ("workspace" !in used) return "Workspace"
        for (i in 2 until 100_000) {
            val candidate = "Workspace $i"
            if (candidate.lowercase() !in used) return candidate
        }
        return "Workspace ${existing.size + 1}"
    }

    /** Renames, recolours or changes the icon of a workspace. */
    suspend fun updateWorkspace(id: String, fields: WorkspaceFields): Workspace = onWrite {
        guarded("save the workspace") {
            load()
            val record = find(id)
            var name = record.name
            var color = record.color
            var icon = record.icon
            if (fields.name != null) {
                val trimmed = fields.name.trim()
                val claimed = records.firstOrNull { it.id != id && Names.sameName(it.name, trimmed) }
                if (claimed != null) wsError(ErrorCode.NAME_TAKEN, "A workspace named \"${claimed.name}\" already exists.")
                if (trimmed.isEmpty()) wsError(ErrorCode.INVALID_NAME, "A workspace needs a name.")
                name = trimmed
            }
            if (fields.color != null) color = WorkspaceIcons.cleanColor(fields.color)
            if (fields.icon != null) icon = WorkspaceIcons.toNotebookIcon(fields.icon)
            val updated = record.copy(name = name, color = color, icon = icon)
            commit(records.map { if (it.id == id) updated else it })
            emit(WorkspaceChange(id, emptyList(), null, WorkspaceChange.Action.WORKSPACES))
            describe(updated)
        }
    }

    /** Moves a workspace to another position in the list. */
    suspend fun reorderWorkspace(id: String, toIndex: Int): Unit = onWrite {
        guarded("reorder the workspaces") {
            load()
            val from = records.indexOfFirst { it.id == id }
            if (from < 0) wsError(ErrorCode.WORKSPACE_NOT_FOUND, "That workspace no longer exists.")
            val list = records.toMutableList()
            val record = list.removeAt(from)
            val target = toIndex.coerceIn(0, list.size)
            list.add(target, record)
            commit(list)
            emit(WorkspaceChange(id, emptyList(), null, WorkspaceChange.Action.WORKSPACES))
        }
    }

    /**
     * What removing a workspace would delete: for a private workspace the notes, other files and
     * folders in its storage; for a picked folder nothing, because removing it only forgets it.
     */
    suspend fun deletionPreview(id: String): DeletionPreview = onIo {
        guarded("count the workspace") {
            load()
            val record = find(id)
            if (record.kind == WorkspaceKind.FOLDER) return@onIo DeletionPreview(0, 0, 0)
            val dir = File(privateRoot().file, record.id)
            // A private folder that is already gone has nothing to delete.
            if (!dir.isDirectory) DeletionPreview(0, 0, 0) else Tree.countUnder(PrivateDir(dir))
        }
    }

    /**
     * Removes a workspace from the list. A picked folder is only forgotten; its files stay. A
     * private workspace keeps its storage unless `deleteNotes` is set: pass it only after telling
     * the user how many notes go with it ([deletionPreview]). `deleteNotes = true` deletes its
     * folder, trash included. A missing private folder is not an error.
     */
    suspend fun removeWorkspace(id: String, deleteNotes: Boolean = false): DeletionPreview? = onWrite {
        guarded("remove the workspace") {
            load()
            val record = find(id)
            var preview: DeletionPreview? = null
            if (record.kind == WorkspaceKind.PRIVATE && deleteNotes) {
                val dir = File(privateRoot().file, record.id)
                // A folder that is already gone counts as nothing to delete.
                preview = if (dir.isDirectory) Tree.countUnder(PrivateDir(dir)) else DeletionPreview(0, 0, 0)
                if (dir.exists() && !dir.deleteRecursively()) {
                    wsError(ErrorCode.UNKNOWN, "Could not delete the notes of \"${record.name}\".")
                }
            }
            commit(records.filter { it.id != id })
            if (record.kind == WorkspaceKind.FOLDER) releaseIfUnused(record.folderUri, id)
            emit(WorkspaceChange(id, emptyList(), null, WorkspaceChange.Action.WORKSPACES))
            preview
        }
    }

    // -------------------------------------------------------------------------
    // Listing and search
    // -------------------------------------------------------------------------

    /**
     * Lists a folder: folders first, then notes, then other files, each group in natural name
     * order, with modified time and size. `segments` walks down from the workspace root; empty is
     * the root.
     */
    suspend fun listFolder(workspace: String, segments: List<String> = emptyList()): List<FolderEntry> = onIo {
        guarded("list the folder") {
            load()
            val record = find(workspace)
            val dir = dirAt(record, segments, create = false)
            Tree.listDir(dir).map { FolderEntry(workspace, segments, it) }
        }
    }

    /** The entries of one folder, filtered to what the caller wants to show. */
    suspend fun listEntries(workspace: String, segments: List<String>, filter: EntryFilter): List<FolderEntry> {
        val all = listFolder(workspace, segments)
        return when (filter) {
            EntryFilter.ALL -> all
            EntryFilter.FOLDERS -> all.filter { it.kind == EntryKind.FOLDER }
            EntryFilter.NOTES -> all.filter { it.kind == EntryKind.NOTE }
            EntryFilter.OTHER -> all.filter { it.kind == EntryKind.OTHER }
        }
    }

    /**
     * Searches every folder of one workspace (or of all when `workspace` is null) by name, ignoring
     * case. Hits are folders, notes and other files; folders come first, then natural order within
     * each folder. Trashed and hidden entries are not searched.
     */
    suspend fun search(query: String, workspace: String? = null): List<SearchHit> = onIo {
        guarded("search the workspace") {
            load()
            val needle = query.trim().lowercase()
            if (needle.isEmpty()) return@onIo emptyList()
            val targets = if (workspace == null) records else listOf(find(workspace))
            val hits = ArrayList<SearchHit>()
            for (record in targets) {
                // Searching every workspace must not fail as a whole because one folder can not be
                // opened: a folder without permission (or gone) is skipped, what can be read is
                // searched. A named workspace reports its own failure as before.
                val root = if (workspace == null) {
                    try {
                        dirAt(record, emptyList(), create = false)
                    } catch (_: WorkspaceException) {
                        continue
                    }
                } else {
                    dirAt(record, emptyList(), create = false)
                }
                try {
                    searchInto(record.id, root, emptyList(), needle, hits)
                } catch (error: WorkspaceException) {
                    if (workspace != null) throw error
                }
            }
            hits
        }
    }

    private fun searchInto(workspaceId: String, dir: FsDir, segments: List<String>, needle: String, hits: MutableList<SearchHit>) {
        for (entry in Tree.listDir(dir)) {
            if (entry.name.lowercase().contains(needle)) hits.add(SearchHit(workspaceId, segments, entry))
            if (entry.kind == EntryKind.FOLDER) searchInto(workspaceId, dir.subdir(entry.name), segments + entry.name, needle, hits)
        }
    }

    // -------------------------------------------------------------------------
    // Folders and files
    // -------------------------------------------------------------------------

    /** Creates a folder inside `segments`. The name must be free, ignoring case. */
    suspend fun createFolder(workspace: String, segments: List<String>, name: String): FolderEntry = onWrite {
        guarded("create the folder", name) {
            load()
            val dir = dirAt(find(workspace), segments, create = false)
            val entry = Tree.makeFolder(dir, name)
            emit(WorkspaceChange(workspace, segments, entry.name, WorkspaceChange.Action.CREATED))
            FolderEntry(workspace, segments, entry)
        }
    }

    /**
     * Creates a new note in `segments` with a free name: `note.rnote`, or the next free
     * `note - N.rnote`. `content` defaults to empty. Returns the note's entry, with its stamp, so
     * the caller can start editing it.
     */
    suspend fun createNote(
        workspace: String,
        segments: List<String> = emptyList(),
        name: String? = null,
        content: ByteArray = ByteArray(0),
    ): FolderEntry = onWrite {
        load()
        val record = find(workspace)
        val dir = dirAt(record, segments, create = false)
        val preferred = if (name == null) "note" else Names.checkName(name)
        val chosen = guarded("create the note", preferred) {
            val taken = Tree.listDir(dir).map { it.name.lowercase() }.toSet()
            Names.uniqueNoteName({ taken.contains(it.lowercase()) }, preferred)
        }
        guarded("create the note", chosen) {
            val written = Tree.writeNote(dir, chosen, content, replace = false, expect = null)
            emit(WorkspaceChange(workspace, segments, written.entry.name, WorkspaceChange.Action.CREATED))
            FolderEntry(workspace, segments, written.entry)
        }
    }

    /** Reads a note's bytes, with the stamp that a later write is checked against. */
    suspend fun readNote(ref: NoteRef): OpenNote = onIo {
        guarded("read the note", ref.name) {
            load()
            val dir = dirAt(find(ref.workspace), ref.segments, create = false)
            val (bytes, stamp) = Tree.readNote(dir, ref.name)
            OpenNote(ref, bytes, stamp)
        }
    }

    /**
     * Whether the note is still the one a stamp was taken from. True when the folder reports the
     * same size and time, or when the bytes have the same SHA-256. False for a changed note or one
     * that is gone.
     */
    suspend fun isUnchanged(ref: NoteRef, stamp: NoteStamp): Boolean = onIo {
        guarded("read the note", ref.name) {
            load()
            val dir = dirAt(find(ref.workspace), ref.segments, create = false)
            Tree.isUnchanged(dir, ref.name, stamp)
        }
    }

    /**
     * Writes a note and returns its new stamp. A note that exists is replaced only with
     * `replace = true` (the default is to refuse, so a creator and an editor can not overwrite each
     * other by accident). With `expect`, the write is refused with [ErrorCode.MODIFIED] when the
     * note changed since it was read: when its size or time differ and its bytes hash differently
     * (see [isUnchanged]). A private note is written to one temporary file and renamed over the
     * note; on a picked folder it is written in place and read back, and a read-back that differs
     * fails with [ErrorCode.VERIFY_FAILED] so the caller keeps its recovery copy.
     */
    suspend fun writeNote(ref: NoteRef, bytes: ByteArray, expect: NoteStamp? = null, replace: Boolean = true): NoteStamp = onWrite {
        guarded("save the note", ref.name) {
            load()
            val record = find(ref.workspace)
            val dir = dirAt(record, ref.segments, create = false)
            val written = Tree.writeNote(dir, ref.name, bytes, replace = replace, expect = expect)
            emit(WorkspaceChange(ref.workspace, ref.segments, written.entry.name, WorkspaceChange.Action.CHANGED))
            written.stamp
        }
    }

    /** Renames a folder, note or other file in place. The new name must be free ignoring case. */
    suspend fun renameEntry(workspace: String, segments: List<String>, name: String, to: String): FolderEntry = onWrite {
        guarded("rename the entry", name) {
            load()
            val dir = dirAt(find(workspace), segments, create = false)
            val entry = Tree.renameEntry(dir, name, to)
            emit(WorkspaceChange(workspace, segments, entry.name, WorkspaceChange.Action.RENAMED))
            FolderEntry(workspace, segments, entry)
        }
    }

    /** Duplicates a folder or a note in place: `note - 1.rnote`, as on the desktop. */
    suspend fun duplicateEntry(workspace: String, segments: List<String>, name: String): FolderEntry = onWrite {
        guarded("duplicate the entry", name) {
            load()
            val dir = dirAt(find(workspace), segments, create = false)
            val entry = Tree.duplicateEntry(dir, name)
            emit(WorkspaceChange(workspace, segments, entry.name, WorkspaceChange.Action.CREATED))
            FolderEntry(workspace, segments, entry)
        }
    }

    /**
     * Moves a folder, note or other file into another folder, which may be in another workspace: `to`
     * is an [EntryRef] with the destination's workspace and segments. A name that is taken there
     * gets a duplicate name (`note - 1.rnote`), or, when `replace` is set and the destination is a
     * file, replaces it. Moving a folder inside itself is refused ([ErrorCode.INVALID_MOVE]).
     */
    suspend fun moveEntry(from: EntryRef, to: EntryRef, replace: Boolean = false): FolderEntry = onWrite {
        guarded("move the entry", from.name) {
            load()
            val source = find(from.workspace)
            val target = find(to.workspace)
            val fromDir = dirAt(source, from.segments, create = false)
            val toDir = dirAt(target, to.segments, create = false)
            val sameWorkspace = source.id == target.id
            val entry = Tree.moveEntry(
                fromDir = fromDir,
                name = from.name,
                toDir = toDir,
                replace = replace,
                fromPath = if (sameWorkspace) from.segments else null,
                into = if (sameWorkspace) to.segments else null,
            )
            emit(WorkspaceChange(from.workspace, from.segments, from.name, WorkspaceChange.Action.MOVED))
            emit(WorkspaceChange(to.workspace, to.segments, entry.name, WorkspaceChange.Action.CREATED))
            FolderEntry(to.workspace, to.segments, entry)
        }
    }

    /** Copies a folder, note or other file into another folder or workspace under a free name. */
    suspend fun copyEntry(from: EntryRef, to: EntryRef): FolderEntry = onWrite {
        guarded("copy the entry", from.name) {
            load()
            val source = find(from.workspace)
            val target = find(to.workspace)
            val fromDir = dirAt(source, from.segments, create = false)
            val toDir = dirAt(target, to.segments, create = false)
            val entry = Tree.copyEntryTo(fromDir, from.name, toDir)
            emit(WorkspaceChange(to.workspace, to.segments, entry.name, WorkspaceChange.Action.CREATED))
            FolderEntry(to.workspace, to.segments, entry)
        }
    }

    /**
     * Copies a note under a chosen name in a folder, replacing an existing file of that name when
     * `replace` is set. Used for "save a copy" into a folder of the app.
     */
    suspend fun copyNoteAs(from: EntryRef, to: EntryRef, replace: Boolean = false): FolderEntry = onWrite {
        guarded("copy the note", from.name) {
            load()
            val source = find(from.workspace)
            val target = find(to.workspace)
            val fromDir = dirAt(source, from.segments, create = false)
            val toDir = dirAt(target, to.segments, create = false)
            val entry = Tree.copyEntryAs(fromDir, from.name, toDir, Names.checkName(to.name), replace)
            emit(WorkspaceChange(to.workspace, to.segments, entry.name, WorkspaceChange.Action.CREATED))
            FolderEntry(to.workspace, to.segments, entry)
        }
    }

    /** Deletes a folder, note or other file for good. This does not use the trash. */
    suspend fun deleteEntry(workspace: String, segments: List<String>, name: String): Unit = onWrite {
        guarded("delete the entry", name) {
            load()
            val dir = dirAt(find(workspace), segments, create = false)
            dir.remove(name)
            emit(WorkspaceChange(workspace, segments, name, WorkspaceChange.Action.DELETED))
        }
    }

    /**
     * Moves an entry into the workspace's trash. A name already in the trash gets a duplicate
     * suffix; the entry keeps a record of the folder it came from, so restoring puts it back there.
     */
    suspend fun trashEntry(workspace: String, segments: List<String>, name: String): TrashItem = onWrite {
        guarded("move the entry to the trash", name) {
            load()
            val record = find(workspace)
            val dir = dirAt(record, segments, create = false)
            val trash = trashOf(record, create = true)
            val item = try {
                Tree.trashEntry(dir, name, segments, trash)
            } catch (error: Fail) {
                if (error.code == ErrorCode.UNKNOWN && error.message.contains("original could not be removed")) {
                    // A complete copy is in the trash and its record is kept with it, so the entry
                    // is also listed there. Tell the caller that it is in both places.
                    emit(WorkspaceChange(workspace, emptyList(), null, WorkspaceChange.Action.TRASHED))
                }
                throw error
            }
            emit(WorkspaceChange(workspace, segments, name, WorkspaceChange.Action.TRASHED))
            TrashItem(workspace, item.entry)
        }
    }

    /** The trash of a workspace, newest first. */
    suspend fun listTrash(workspace: String): List<TrashItem> = onIo {
        guarded("list the trash") {
            load()
            val record = find(workspace)
            val trash = try {
                trashOf(record, create = false)
            } catch (error: WorkspaceException) {
                if (error.code == ErrorCode.FOLDER_NOT_FOUND) return@onIo emptyList()
                throw error
            }
            Tree.listTrashDir(trash).map { TrashItem(workspace, it) }
        }
    }

    /**
     * Puts a trashed entry back where it came from, creating missing folders. A name that is taken
     * there gets a duplicate suffix. Returns the entry.
     */
    suspend fun restoreFromTrash(workspace: String, name: String): FolderEntry = onWrite {
        guarded("restore the entry from the trash", name) {
            load()
            val record = find(workspace)
            val root = dirAt(record, emptyList(), create = false)
            val trash = trashOf(record, create = false)
            val (restoredName, segments) = Tree.restoreTrashEntry(root, trash, name)
            val entry = Tree.findChild(dirAt(record, segments, create = false), restoredName)
                ?: EntryInfo(EntryKind.OTHER, restoredName, 0, 0)
            emit(WorkspaceChange(workspace, segments, restoredName, WorkspaceChange.Action.RESTORED))
            FolderEntry(workspace, segments, entry)
        }
    }

    /** Removes one entry from the trash for good. */
    suspend fun deleteFromTrash(workspace: String, name: String): Unit = onWrite {
        guarded("delete from the trash", name) {
            load()
            val record = find(workspace)
            val trash = trashOf(record, create = true)
            // The entry goes first; a record whose entry could not be deleted stays with it.
            Tree.deleteTrashEntry(trash, name)
            emit(WorkspaceChange(workspace, emptyList(), name, WorkspaceChange.Action.DELETED))
        }
    }

    /**
     * Removes everything in a workspace's trash. Each entry is removed before its origin record;
     * a failure does not stop the rest, and the error at the end names what could not be deleted.
     */
    suspend fun emptyTrash(workspace: String): Unit = onWrite {
        guarded("empty the trash") {
            load()
            val trash = trashOf(find(workspace), create = true)
            val failed = Tree.emptyTrash(trash)
            if (failed.isEmpty()) {
                emit(WorkspaceChange(workspace, emptyList(), null, WorkspaceChange.Action.TRASH_EMPTIED))
            } else {
                emit(WorkspaceChange(workspace, emptyList(), null, WorkspaceChange.Action.TRASH_EMPTIED))
                wsError(ErrorCode.UNKNOWN, "Could not delete ${failed.joinToString(", ") { "\"$it\"" }} from the trash.")
            }
        }
    }

    /**
     * The name a removed entry would get in the trash, for a message shown before removing
     * (`"note.rnote"` stays, or becomes `"note - 1.rnote"`).
     */
    suspend fun trashPreviewName(workspace: String, name: String): String = onWrite {
        guarded("check the trash", name) {
            load()
            val trash = trashOf(find(workspace), create = true)
            val names = Tree.listDir(trash).map { it.name.lowercase() }.toSet()
            Names.trashName(name) { names.contains(it.lowercase()) }
        }
    }

    // -------------------------------------------------------------------------
    // Storage information
    // -------------------------------------------------------------------------

    /**
     * How much space the app uses and how much is available on its storage. Android never evicts
     * an app's private files, so `persistent` is true.
     */
    suspend fun storageInfo(): StorageInfo = onIo {
        guarded("read the storage") {
            load()
            val stats = storage.stats()
            StorageInfo(
                usage = usedBytes(),
                quota = stats.totalBytes,
                available = stats.availableBytes,
                persistent = true,
            )
        }
    }

    private fun usedBytes(): Long {
        var total = 0L
        val base = storage.filesDir()
        if (base.isDirectory) {
            base.walkTopDown().forEach { file -> if (file.isFile) total += file.length() }
        }
        return total
    }

    // -------------------------------------------------------------------------
    // Storage access
    // -------------------------------------------------------------------------

    /**
     * Releases the persisted permission of a folder no workspace uses any more. A folder shared by
     * two workspaces keeps its permission: the other one still needs it.
     */
    private fun releaseIfUnused(folderUri: String?, leaving: String) {
        val uri = folderUri ?: return
        val stillUsed = records.any { it.id != leaving && it.kind == WorkspaceKind.FOLDER && it.folderUri == uri }
        if (!stillUsed) {
            try {
                saf.releasePermission(Uri.parse(uri))
            } catch (_: Exception) {
            }
        }
    }

    private fun privateRoot(): PrivateDir {
        if (!privateRootDir.exists() && !privateRootDir.mkdirs()) wsError(ErrorCode.UNKNOWN, "Could not open the app's storage.")
        return PrivateDir(privateRootDir)
    }

    private fun rootOf(record: WorkspaceMeta.Stored, create: Boolean): FsDir {
        if (record.kind == WorkspaceKind.PRIVATE) {
            val dir = File(privateRoot().file, record.id)
            if (!dir.exists()) {
                if (create) dir.mkdirs()
                else wsError(ErrorCode.WORKSPACE_NOT_FOUND, "The workspace no longer exists.")
            }
            return PrivateDir(dir)
        }
        val uri = record.folderUri?.let { Uri.parse(it) }
            ?: wsError(ErrorCode.NEEDS_PERMISSION, "The folder of the workspace \"${record.name}\" is no longer available. Pick the folder again.", record.name)
        if (!saf.hasPermission(uri)) {
            wsError(ErrorCode.NEEDS_PERMISSION, "The app needs permission to use the folder of \"${record.name}\".", record.name)
        }
        return saf.open(uri, record.folderName)
    }

    private fun dirAt(record: WorkspaceMeta.Stored, segments: List<String>, create: Boolean): FsDir {
        var current = rootOf(record, create)
        for (segment in segments) {
            current = current.subdir(segment)
        }
        return current
    }

    private fun trashOf(record: WorkspaceMeta.Stored, create: Boolean): FsDir {
        val root = rootOf(record, create)
        for (name in root.rawNames()) if (name == Names.TRASH_SEGMENT) return root.subdir(name)
        if (create) return root.createDir(Names.TRASH_SEGMENT)
        wsError(ErrorCode.FOLDER_NOT_FOUND, "The workspace has no trash.")
    }

    companion object {
        /** Opens the workspace store: reads the saved list from the app's storage on a background thread. */
        suspend fun open(context: android.content.Context): WorkspaceStore = withContext(Dispatchers.IO) {
            guarded("open the workspace storage", null) {
                val storage = AppStorage(context.applicationContext)
                val store = WorkspaceStore(storage, context.applicationContext.filesDir)
                store.load()
                store
            }
        }

        /** A store with supplied services and storage folder, for tests. */
        internal fun openWith(storage: AppStorage, base: File): WorkspaceStore {
            val store = WorkspaceStore(storage, base)
            guarded("open the workspace storage", null) { store.load() }
            return store
        }

        /** A name no other workspace has, ignoring case. */
        fun suggestWorkspaceName(existing: List<String>): String {
            val used = existing.map { it.trim().lowercase() }.toSet()
            if ("workspace" !in used) return "Workspace"
            for (i in 2 until 100_000) {
                val candidate = "Workspace $i"
                if (candidate.lowercase() !in used) return candidate
            }
            return "Workspace ${existing.size + 1}"
        }

        private fun newId(): String = java.util.UUID.randomUUID().toString()
    }
}
