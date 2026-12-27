package com.rnote.android.workspace

/** Where a workspace keeps its notes. */
enum class WorkspaceKind { PRIVATE, FOLDER }

/** Permission to read and write a folder workspace. A private workspace is always [PRIVATE]. */
enum class Permission { GRANTED, PROMPT, DENIED, PRIVATE }

/** A workspace: a named root with a colour and an icon. */
data class Workspace(
    val id: String,
    val name: String,
    /** A colour as `#rrggbb`. */
    val color: String,
    val icon: String,
    val kind: WorkspaceKind,
    val permission: Permission,
)

/** What creating or editing a workspace takes. Missing fields keep their defaults. */
data class WorkspaceFields(
    val name: String? = null,
    val color: String? = null,
    val icon: String? = null,
)

/** How a folder is shown: which kinds of entries are wanted. */
enum class EntryFilter { ALL, FOLDERS, NOTES, OTHER }

enum class EntryKind { FOLDER, NOTE, OTHER }

/** One entry of a folder with the metadata the interface shows. */
data class EntryInfo(
    val kind: EntryKind,
    val name: String,
    /** Milliseconds since 1970; 0 when the storage does not report a time. */
    val modified: Long,
    /** Bytes; 0 for folders or when the storage does not report a size. */
    val size: Long,
)

/** One entry of a folder in a workspace, with the address of the folder it is in. */
data class FolderEntry(
    val workspace: String,
    /** Folder segments from the workspace root; empty at the root. */
    val segments: List<String>,
    val entry: EntryInfo,
) {
    val kind: EntryKind get() = entry.kind
    val name: String get() = entry.name
    val modified: Long get() = entry.modified
    val size: Long get() = entry.size
}

/** One entry in a workspace's trash. */
data class TrashItem(val workspace: String, val entry: EntryInfo) {
    val kind: EntryKind get() = entry.kind
    val name: String get() = entry.name
    val modified: Long get() = entry.modified
    val size: Long get() = entry.size
}

/** Identifies a note: the workspace it is in, its folder and its file name. */
data class NoteRef(
    val workspace: String,
    /** Folder names from the workspace root, innermost last. Empty is the root. */
    val segments: List<String>,
    val name: String,
)

/**
 * What a note was when it was read or written: its size, its modified time and the SHA-256 of
 * its bytes. A write checks it: when size and time are both reported and unchanged the note has
 * not changed; otherwise the file is read and the hash compared. A provider that reports no time
 * or a late one is therefore not a conflict when the bytes are the same, and a same-size change
 * made elsewhere is still caught.
 */
data class NoteStamp(
    /** Bytes. */
    val size: Long,
    /** Milliseconds since 1970; 0 when the storage does not report a time. */
    val modified: Long,
    /** SHA-256 of the bytes that were read or written. */
    val hash: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is NoteStamp && size == other.size && modified == other.modified && hash.contentEquals(other.hash)

    override fun hashCode(): Int = 31 * (31 * size.hashCode() + modified.hashCode()) + hash.contentHashCode()
}

/** A search hit: an entry anywhere in a workspace, with its folder. */
data class SearchHit(
    val workspace: String,
    val segments: List<String>,
    val entry: EntryInfo,
)

/** What removing a workspace would delete. Shown before the removal is confirmed. */
data class DeletionPreview(
    val notes: Int,
    val others: Int,
    val folders: Int,
)

/** The app's storage estimate. */
data class StorageInfo(
    /** Bytes the app uses. */
    val usage: Long,
    /** Bytes the storage allows, or null when it does not say. */
    val quota: Long?,
    /** Bytes still available, or null when the quota is unknown. */
    val available: Long?,
    /** True when the storage promised not to evict the app's data under pressure. */
    val persistent: Boolean,
)

/** A note that was written: its entry and the stamp of the bytes written. */
data class WrittenNote(val entry: EntryInfo, val stamp: NoteStamp)

/** The bytes of a note and what the file system says about them. */
data class OpenNote(
    val ref: NoteRef,
    val bytes: ByteArray,
    /** Size, time and hash the bytes were read at. A write checks these. */
    val stamp: NoteStamp,
)

/** Where an entry is: a workspace, a folder in it and the entry's name. */
data class EntryRef(
    val workspace: String,
    val segments: List<String>,
    val name: String,
)

/** What a change tells listeners. */
data class WorkspaceChange(
    val workspace: String,
    /** Folder segments the change is about; empty is the root. */
    val segments: List<String>,
    /** Changed path: entry name when one, plus folder. */
    val entry: String?,
    val action: Action,
) {
    enum class Action { CREATED, CHANGED, DELETED, MOVED, RENAMED, TRASHED, RESTORED, TRASH_EMPTIED, WORKSPACES }
}

/** Defaults and limits shared by the workspace code. */
object WorkspaceDefaults {
    /** GNOME blue 4, the desktop's default. */
    const val COLOR = "#3584e4"
    const val ICON = "folder"
    /** Files bigger than this are not opened; matches web/src/ui/files.ts. */
    const val MAX_FILE_BYTES = 400L * 1024 * 1024
}
