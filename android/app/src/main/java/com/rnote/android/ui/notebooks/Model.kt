package com.rnote.android.ui.notebooks

import androidx.compose.runtime.Immutable

/** Where a workspace keeps its notes. Mirrors the storage's own WorkspaceKind by value. */
enum class NotebooksKind { Private, Folder }

/** Permission to read and write a folder workspace; a private workspace is always [Private]. */
enum class NotebooksPermission { Granted, Prompt, Denied, Private }

/** A workspace: id, name, colour, icon and where its notes live. */
@Immutable
data class NotebooksWorkspace(
    val id: String,
    val name: String,
    /** A colour as `#rrggbb`. */
    val color: String,
    /** One of the 51 desktop icon keys, e.g. `book` or `science`. */
    val icon: String,
    val kind: NotebooksKind,
    val permission: NotebooksPermission,
)

/** A folder, note or other file in a folder of a workspace. */
@Immutable
data class NotebooksEntry(
    val name: String,
    val kind: NotebooksEntryKind,
)

enum class NotebooksEntryKind { Folder, Note, Other }

/** One item in a workspace's trash. */
@Immutable
data class NotebooksTrashItem(
    val name: String,
    val kind: NotebooksEntryKind,
    val size: Long,
)

/** A search hit: an entry anywhere in the workspace and the folder it is in. */
@Immutable
data class NotebooksSearchHit(
    val workspace: String,
    val segments: List<String>,
    val entry: NotebooksEntry,
)

/** What removing a private workspace would delete. */
@Immutable
data class NotebooksDeletionPreview(
    val notes: Int,
    val others: Int,
    val folders: Int,
)

/** What creating or editing a workspace takes. */
@Immutable
data class NotebooksFields(
    val name: String,
    val color: String,
    val icon: String,
)

/**
 * A folder chosen for a workspace: the address of the folder (the Storage Access Framework
 * tree Uri as a string) and its display name. Two folders in different places can have the
 * same name, so the name alone does not tell them apart.
 */
@Immutable
data class NotebooksFolderPick(
    /** The tree Uri of the picked folder as a string. */
    val uri: String,
    /** The display name of the picked folder. */
    val name: String,
)

/** A note: the workspace, the folder in it and the file name. */
@Immutable
data class NotebooksNoteRef(
    val workspace: String,
    val segments: List<String>,
    val name: String,
)

/** The app's storage estimate. */
@Immutable
data class NotebooksStorageInfo(
    val usage: Long,
    val quota: Long?,
    val persistent: Boolean,
)

/**
 * A failing action of the storage, in the terms the sidebar explains: the message is a
 * sentence for the user, and [code] tells the two cases the page treats specially
 * (a folder that vanished, a picker the user cancelled). `null` code is any other failure.
 */
class NotebooksError(override val message: String, val code: NotebooksErrorCode? = null) : Exception(message)

enum class NotebooksErrorCode { FolderNotFound, Cancelled }

/** What an action names when it can fail with the special codes. */
fun Throwable.isFolderNotFound(): Boolean = this is NotebooksError && code == NotebooksErrorCode.FolderNotFound
fun Throwable.isCancelled(): Boolean = this is NotebooksError && code == NotebooksErrorCode.Cancelled

/** The message of a failing action, never empty. */
fun errorMessage(error: Throwable?): String =
    error?.message?.takeIf { it.isNotBlank() } ?: "Something went wrong."

/** Everything the sidebar's page shows. One immutable value per frame. */
@Immutable
data class NotebooksState(
    /** The workspaces, in strip order. */
    val workspaces: List<NotebooksWorkspace> = emptyList(),
    /** The workspace shown; its folder is [segments]. */
    val workspaceId: String? = null,
    /** Folder names from the workspace root; empty at the root. */
    val segments: List<String> = emptyList(),
    /** The entries of the folder shown; until its listing arrives the previous list stays. */
    val entries: List<NotebooksEntry> = emptyList(),
    /**
     * True when a listing has finished for the folder shown now: only then may "empty" be
     * said. The engine sets it together with [entries], so the two agree.
     */
    val listReady: Boolean = false,
    /** The note open in the active tab, to highlight its row. */
    val openNote: NotebooksNoteRef? = null,
    /** The storage estimate; null while unknown. */
    val storage: NotebooksStorageInfo? = null,
    val loadError: String = "",
    val searchOpen: Boolean = false,
    val query: String = "",
    val hits: List<NotebooksSearchHit> = emptyList(),
    val searching: Boolean = false,
    val trashOpen: Boolean = false,
    val trash: List<NotebooksTrashItem> = emptyList(),
    val trashBusy: Boolean = false,
    /** The workspace dialog on top of the page, or null. */
    val dialog: NotebooksDialog? = null,
    /** The inline name field over the list, or null. */
    val inline: NotebooksInline? = null,
    /** Whether the platform can open a folder on the device. */
    val canChooseFolder: Boolean = true,
    /** The error of the last Apply of the dialog, shown inside it; null when none. */
    val applyError: String? = null,
    /** The long action that is running, shown by a spinner on its button; null when idle. */
    val busy: NotebooksBusy? = null,
)

/** A long-running action shown by a spinner on its button. */
enum class NotebooksBusy { Apply, Inline, Trash, Remove, RemoveAsk }

/** The dialog on top of the page. */
@Immutable
sealed interface NotebooksDialog {
    /** Creating a workspace. [folder] is the picked folder, taking effect with Apply. */
    data class New(val folder: NotebooksFolderPick? = null, val chooseError: String = "") : NotebooksDialog

    /** Editing a workspace. [folder] is the folder picked now, null when none. */
    data class Edit(
        val workspace: NotebooksWorkspace,
        val folder: NotebooksFolderPick? = null,
        /** For a private workspace: whether it is empty and may switch to a folder. */
        val empty: Boolean = true,
        val emptyCount: Int = 0,
        /** The folder name a folder workspace shows in the directory row. */
        val folderLabel: String? = null,
        val chooseError: String = "",
    ) : NotebooksDialog

    /**
     * Removing a workspace: exactly the one the dialog was opened for ([workspaceId] and
     * [name]), what it would remove, and whether its notes go with it.
     */
    data class Remove(val kind: NotebooksKind, val text: String, val workspaceId: String, val name: String) : NotebooksDialog
}

/** The small inline field over the list: a rename or a new folder name. */
@Immutable
data class NotebooksInline(
    /** The entry being renamed, or null for a new folder. */
    val entry: NotebooksEntry?,
    val value: String,
    val error: String = "",
    /**
     * The workspace and folder the field was opened in: a confirm always acts there, even if
     * the page shows another workspace or folder by then (the field stays open while the
     * page changes under it).
     */
    val workspaceId: String? = null,
    val segments: List<String> = emptyList(),
) {
    val renaming: Boolean get() = entry != null
}

/** What the user does on the sidebar. The engine carries every action out and reports back in state. */
interface NotebooksActions {
    fun selectWorkspace(id: String)
    fun openFolder(name: String)
    fun up()
    fun activate(entry: NotebooksEntry)
    fun createNote()
    fun openSearch()
    fun closeSearch()
    fun setQuery(query: String)

    fun openTrash()
    fun closeTrash()
    fun restoreTrash(item: NotebooksTrashItem)
    fun deleteTrash(item: NotebooksTrashItem)
    fun emptyTrash()

    fun startNewFolder()
    fun startRename(entry: NotebooksEntry)
    fun setInlineValue(value: String)
    fun confirmInline()
    fun cancelInline()

    fun duplicate(entry: NotebooksEntry)
    fun trash(entry: NotebooksEntry)

    /** A drag that was dropped: [from] is the entry, [on] the folder it was dropped on or null for the list. */
    fun dropEntry(from: NotebooksEntry, on: NotebooksEntry?)
    fun reorderWorkspace(id: String, to: Int)
    fun moveWorkspace(delta: Int)

    fun startNewWorkspace()
    fun startEditWorkspace()
    fun askRemoveWorkspace()
    fun removeWorkspace()
    fun dismissDialog()

    fun chooseDirectory()
    fun applyWorkspace(fields: NotebooksFields)

    fun addWorkspaceFolder()
    fun requestPermission()
    fun openHit(hit: NotebooksSearchHit)
    /** The app saved a note: the list refreshes. */
    fun notifyChanged()
}

/**
 * What the sidebar asks of the app. Every member is the app's: the sidebar does not know
 * the storage. A failing action throws (usually a [NotebooksError]); the engine shows the
 * message of the error.
 */
interface NotebooksCallbacks {
    suspend fun listWorkspaces(): List<NotebooksWorkspace>

    /** Lists a folder; `segments` is empty at the root. Throws [NotebooksErrorCode.FolderNotFound] when it is gone. */
    suspend fun listFolder(workspace: String, segments: List<String>): List<NotebooksEntry>

    suspend fun listTrash(workspace: String): List<NotebooksTrashItem>
    suspend fun storageInfo(): NotebooksStorageInfo?

    /** Creates a note in the folder; the app opens it. */
    suspend fun createNote(workspace: String, segments: List<String>): NotebooksNoteRef
    suspend fun createFolder(workspace: String, segments: List<String>, name: String)
    suspend fun renameEntry(workspace: String, segments: List<String>, name: String, to: String): NotebooksNoteRef
    suspend fun duplicateEntry(workspace: String, segments: List<String>, name: String)
    suspend fun moveEntry(from: NotebooksNoteRef, to: NotebooksNoteRef): NotebooksNoteRef
    suspend fun trashEntry(workspace: String, segments: List<String>, name: String)

    suspend fun restoreTrash(workspace: String, name: String)
    suspend fun deleteTrash(workspace: String, name: String)
    suspend fun emptyTrash(workspace: String)

    suspend fun search(query: String, workspace: String?): List<NotebooksSearchHit>

    suspend fun reorderWorkspace(id: String, to: Int)
    suspend fun removeWorkspace(id: String, deleteNotes: Boolean)
    suspend fun requestPermission(id: String)
    suspend fun deletionPreview(id: String): NotebooksDeletionPreview?
    suspend fun createPrivateWorkspace(fields: NotebooksFields): NotebooksWorkspace
    suspend fun addFolderWorkspace(pick: NotebooksFolderPick, fields: NotebooksFields): NotebooksWorkspace
    suspend fun updateWorkspace(id: String, fields: NotebooksFields)
    suspend fun setWorkspaceFolder(id: String, pick: NotebooksFolderPick)

    /** How many entries and trash items a private workspace holds; it may switch to a folder only at 0. */
    suspend fun countWorkspaceContent(id: String): Int

    /** The folder name of a folder workspace, or null for a private one. */
    fun folderNameOf(id: String): String?

    /** The workspace that already uses this folder, if any. */
    suspend fun workspaceForFolder(pick: NotebooksFolderPick): NotebooksWorkspace?

    /** Opens the platform's folder picker; null when the user dismissed it. Throws Cancelled when the picker was cancelled. */
    suspend fun chooseFolder(): NotebooksFolderPick?

    /** Whether a note of this workspace is open (this or another window). */
    suspend fun hasOpenNotes(id: String): Boolean

    /** A move of an open note or folder, so the app follows the tab. */
    fun followMove(from: NotebooksNoteRef, to: NotebooksNoteRef)

    /** An entry went to the trash: the app forgets it from its tabs. */
    fun forgetEntry(where: NotebooksNoteRef)

    /** The user opened a note (row, hit or new note): the app opens a tab for it. */
    fun openNote(ref: NotebooksNoteRef)

    /** The user picked a workspace: the app remembers it. */
    fun workspaceSelected(id: String) {}
}

/**
 * What the page showed last time, kept by the app while the page is not shown, so the
 * strip, the folder head and the list are there in the first frame. Keyed by the store
 * that made it: a different store starts clean. Nothing in it is trusted to act on.
 */
@Immutable
data class NotebooksCache(
    /** Identifies the store the cache belongs to. */
    val store: Any? = null,
    /** The workspace that was shown. */
    val workspaceId: String? = null,
    val segments: List<String> = emptyList(),
    val entries: List<NotebooksEntry> = emptyList(),
    /** The workspace the entries belong to. */
    val entriesWorkspace: String? = null,
    val entriesSegments: List<String> = emptyList(),
    /** True once a listing has finished for the entries. */
    val loaded: Boolean = false,
)
