package com.rnote.android.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.rnote.android.ui.notebooks.NotebooksCallbacks
import com.rnote.android.ui.notebooks.NotebooksDeletionPreview
import com.rnote.android.ui.notebooks.NotebooksEntry
import com.rnote.android.ui.notebooks.NotebooksEntryKind
import com.rnote.android.ui.notebooks.NotebooksError
import com.rnote.android.ui.notebooks.NotebooksErrorCode
import com.rnote.android.ui.notebooks.NotebooksFields
import com.rnote.android.ui.notebooks.NotebooksFolderPick
import com.rnote.android.ui.notebooks.NotebooksKind
import com.rnote.android.ui.notebooks.NotebooksNoteRef
import com.rnote.android.ui.notebooks.NotebooksPermission
import com.rnote.android.ui.notebooks.NotebooksSearchHit
import com.rnote.android.ui.notebooks.NotebooksStorageInfo
import com.rnote.android.ui.notebooks.NotebooksTrashItem
import com.rnote.android.ui.notebooks.NotebooksWorkspace
import com.rnote.android.workspace.EntryKind
import com.rnote.android.workspace.EntryRef
import com.rnote.android.workspace.ErrorCode
import com.rnote.android.workspace.FolderEntry
import com.rnote.android.workspace.NoteRef
import com.rnote.android.workspace.Permission
import com.rnote.android.workspace.Workspace
import com.rnote.android.workspace.WorkspaceException
import com.rnote.android.workspace.WorkspaceFields
import com.rnote.android.workspace.WorkspaceKind
import com.rnote.android.workspace.WorkspaceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun NotebooksNoteRef.toRef() = NoteRef(workspace, segments, name)
internal fun NoteRef.toSidebar() = NotebooksNoteRef(workspace, segments, name)

/** Connects the workspace page of the sidebar with the storage and the open notes. For the main thread. */
class SidebarStore(
    context: Context,
    private val store: WorkspaceStore,
    private val notes: Notes,
    /** The folder picker of the system. Null if the user closed it. */
    private val pickFolder: suspend () -> Uri?,
    private val onOpen: (NoteRef) -> Unit,
) : NotebooksCallbacks {
    private val resolver = context.applicationContext.contentResolver
    private var folderNames = emptyMap<String, String>()

    /** Errors in the terms of the sidebar. */
    private suspend fun <T> told(work: suspend () -> T): T = try {
        work()
    } catch (e: WorkspaceException) {
        throw NotebooksError(
            e.message,
            when (e.code) {
                ErrorCode.FOLDER_NOT_FOUND -> NotebooksErrorCode.FolderNotFound
                ErrorCode.CANCELLED -> NotebooksErrorCode.Cancelled
                else -> null
            },
        )
    }

    private fun Workspace.shown() = NotebooksWorkspace(
        id, name, color, icon,
        if (kind == WorkspaceKind.PRIVATE) NotebooksKind.Private else NotebooksKind.Folder,
        when (permission) {
            Permission.GRANTED -> NotebooksPermission.Granted
            Permission.PROMPT -> NotebooksPermission.Prompt
            Permission.DENIED -> NotebooksPermission.Denied
            Permission.PRIVATE -> NotebooksPermission.Private
        },
    )

    private fun EntryKind.shown() = when (this) {
        EntryKind.FOLDER -> NotebooksEntryKind.Folder
        EntryKind.NOTE -> NotebooksEntryKind.Note
        EntryKind.OTHER -> NotebooksEntryKind.Other
    }

    private fun FolderEntry.ref() = NotebooksNoteRef(workspace, segments, name)
    private fun NotebooksFields.stored() = WorkspaceFields(name.takeIf { it.isNotBlank() }, color, icon)

    override suspend fun listWorkspaces() = told {
        val all = store.listWorkspaces()
        folderNames = all.filter { it.kind == WorkspaceKind.FOLDER }.mapNotNull { w -> store.folderName(w.id)?.let { w.id to it } }.toMap()
        all.map { it.shown() }
    }

    override suspend fun listFolder(workspace: String, segments: List<String>) =
        told { store.listFolder(workspace, segments).map { NotebooksEntry(it.name, it.kind.shown()) } }

    override suspend fun listTrash(workspace: String) =
        told { store.listTrash(workspace).map { NotebooksTrashItem(it.name, it.kind.shown(), it.size) } }

    override suspend fun storageInfo(): NotebooksStorageInfo? =
        told { store.storageInfo().let { NotebooksStorageInfo(it.usage, it.quota, it.persistent) } }

    override suspend fun createNote(workspace: String, segments: List<String>) =
        told { notes.createIn(workspace, segments).toSidebar() }

    override suspend fun createFolder(workspace: String, segments: List<String>, name: String) =
        told { store.createFolder(workspace, segments, name); Unit }

    override suspend fun renameEntry(workspace: String, segments: List<String>, name: String, to: String) =
        told { store.renameEntry(workspace, segments, name, to).ref() }

    override suspend fun duplicateEntry(workspace: String, segments: List<String>, name: String) =
        told { store.duplicateEntry(workspace, segments, name); Unit }

    override suspend fun moveEntry(from: NotebooksNoteRef, to: NotebooksNoteRef) = told {
        store.moveEntry(EntryRef(from.workspace, from.segments, from.name), EntryRef(to.workspace, to.segments, to.name)).ref()
    }

    override suspend fun trashEntry(workspace: String, segments: List<String>, name: String) =
        told { store.trashEntry(workspace, segments, name); Unit }

    override suspend fun restoreTrash(workspace: String, name: String) = told { store.restoreFromTrash(workspace, name); Unit }
    override suspend fun deleteTrash(workspace: String, name: String) = told { store.deleteFromTrash(workspace, name) }
    override suspend fun emptyTrash(workspace: String) = told { store.emptyTrash(workspace) }

    override suspend fun search(query: String, workspace: String?) = told {
        store.search(query, workspace).map { NotebooksSearchHit(it.workspace, it.segments, NotebooksEntry(it.entry.name, it.entry.kind.shown())) }
    }

    override suspend fun reorderWorkspace(id: String, to: Int) = told { store.reorderWorkspace(id, to) }

    override suspend fun removeWorkspace(id: String, deleteNotes: Boolean) = told {
        store.removeWorkspace(id, deleteNotes)
        notes.forgetWorkspace(id)
    }

    /** Android only gives a lost permission back when the folder is picked again. */
    override suspend fun requestPermission(id: String) {
        val uri = pickFolder() ?: return
        told { store.reassignFolder(id, uri); Unit }
    }

    override suspend fun deletionPreview(id: String): NotebooksDeletionPreview? =
        told { store.deletionPreview(id).let { NotebooksDeletionPreview(it.notes, it.others, it.folders) } }

    override suspend fun createPrivateWorkspace(fields: NotebooksFields) = told { store.createPrivateWorkspace(fields.stored()).shown() }

    override suspend fun addFolderWorkspace(pick: NotebooksFolderPick, fields: NotebooksFields) =
        told { store.addFolderWorkspace(Uri.parse(pick.uri), fields.stored()).shown() }

    override suspend fun updateWorkspace(id: String, fields: NotebooksFields) = told { store.updateWorkspace(id, fields.stored()); Unit }

    override suspend fun setWorkspaceFolder(id: String, pick: NotebooksFolderPick) =
        told { store.setWorkspaceFolder(id, Uri.parse(pick.uri)); Unit }

    /** Hidden files count as well: with any of them the workspace is not empty. */
    override suspend fun countWorkspaceContent(id: String): Int = told {
        if (store.isEmptyWorkspace(id)) 0
        else (store.listFolder(id).size + store.listTrash(id).size).coerceAtLeast(1)
    }

    override fun folderNameOf(id: String): String? = folderNames[id]

    override suspend fun workspaceForFolder(pick: NotebooksFolderPick): NotebooksWorkspace? =
        told { store.workspaceForFolder(Uri.parse(pick.uri))?.shown() }

    override suspend fun chooseFolder(): NotebooksFolderPick? = pickFolder()?.let { NotebooksFolderPick(it.toString(), nameOf(it)) }

    private suspend fun nameOf(tree: Uri): String = withContext(Dispatchers.IO) {
        runCatching {
            val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            resolver.query(folder, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Folder"
    }

    override suspend fun hasOpenNotes(id: String) = notes.list.any { it.ref?.workspace == id }
    override fun followMove(from: NotebooksNoteRef, to: NotebooksNoteRef) = notes.followMove(from.toRef(), to.toRef())
    override fun forgetEntry(where: NotebooksNoteRef) = notes.forget(where.toRef())
    override fun openNote(ref: NotebooksNoteRef) = onOpen(ref.toRef())
}
