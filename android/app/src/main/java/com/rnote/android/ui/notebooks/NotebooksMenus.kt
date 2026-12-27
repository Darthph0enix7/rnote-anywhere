package com.rnote.android.ui.notebooks

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.components.MenuEntry
import com.rnote.android.ui.components.PopupPlacement
import com.rnote.android.ui.components.RnoteAnchor
import com.rnote.android.ui.components.RnoteMenu
import com.rnote.android.ui.components.RnoteMenuCard
import com.rnote.android.ui.components.RnoteMenuItemRow
import com.rnote.android.ui.components.RnoteMenuSeparator
import com.rnote.android.ui.components.RnotePopup

/**
 * The row menu of a file, after `rowMenuEntries` of `WorkspaceBrowser.svelte` (the desktop's
 * `filerow.ui` without "Open in Default App"): Open, Rename, Duplicate, a separator, Move to
 * Trash. The ids are the web's `data-testid`s of the entries, with the name.
 */
fun rowMenuEntries(
    entry: NotebooksEntry,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onTrash: () -> Unit,
): List<MenuEntry> = listOf(
    MenuEntry.Item("entry-open-${entry.name}", "Open", icon = "open", run = onOpen),
    MenuEntry.Item("entry-rename-${entry.name}", "Rename", icon = "rename", run = onRename),
    MenuEntry.Item("entry-duplicate-${entry.name}", "Duplicate", icon = "duplicate", run = onDuplicate),
    MenuEntry.Separator("sep-${entry.name}"),
    MenuEntry.Item("entry-trash-${entry.name}", "Move to Trash", icon = "trash", danger = true, run = onTrash),
)

/**
 * The folder menu, after `folderMenuEntries` of `WorkspaceBrowser.svelte`: the desktop's
 * "Create new Folder" and "Open Workspace Folder" first, exactly as the desktop words them,
 * then a separator and the web extras: a new note, search, trash and the storage entries.
 */
fun folderMenuEntries(
    searchOpen: Boolean,
    storage: NotebooksStorageInfo?,
    onNewFolder: () -> Unit,
    onOpenWorkspaceFolder: () -> Unit,
    onNewNote: () -> Unit,
    onToggleSearch: () -> Unit,
    onTrash: () -> Unit,
    onPersist: () -> Unit,
): List<MenuEntry> {
    val list = mutableListOf<MenuEntry>(
        MenuEntry.Item("new-folder", "Create new Folder", icon = "folder", run = onNewFolder),
        MenuEntry.Item("open-workspace-folder", "Open Workspace Folder", icon = "folderOpen", run = onOpenWorkspaceFolder),
        MenuEntry.Separator("sep-folder-1"),
        MenuEntry.Item("new-note", "New Note", icon = "new", run = onNewNote),
        MenuEntry.Item("folder-menu-search", if (searchOpen) "Close Search" else "Search Notes", icon = "search", run = onToggleSearch),
        MenuEntry.Item("open-trash", "Trash", icon = "trash", run = onTrash),
    )
    if (storage != null) {
        list += MenuEntry.Separator("sep-folder-2")
        val quota = if (storage.quota != null && storage.quota > 0) " of ${formatBytes(storage.quota)}" else ""
        list += MenuEntry.Item("storage-info", "${formatBytes(storage.usage)} used$quota", icon = "info", disabled = true, run = {})
        if (!storage.persistent) {
            list += MenuEntry.Item("folder-menu-persist", "Keep on this device", icon = "lock", run = onPersist)
        }
    }
    return list
}

/**
 * The row menu of a file as a popover anchored at its menu button / row, after `Menu` of
 * the web app: width 224, right edges in line with the anchor. The test tag is the web's
 * `notebook-row-menu`.
 */
@Composable
fun RowMenuPopup(
    anchor: RnoteAnchor,
    windowSize: IntSize,
    entries: List<MenuEntry>,
    onClose: () -> Unit,
) {
    RnotePopup(
        anchor = anchor,
        windowSize = windowSize,
        placement = PopupPlacement.BelowEnd,
        onDismissRequest = onClose,
        width = 224.dp,
        gap = 6.dp,
        testTag = "notebook-row-menu",
    ) { metrics ->
        RnoteMenuCard(maxHeight = metrics.maxHeight, testTag = "notebook-row-menu-card") {
            for (e in entries) {
                when (e) {
                    is MenuEntry.Separator -> RnoteMenuSeparator()
                    is MenuEntry.Item -> RnoteMenuItemRow(
                        label = e.label,
                        onClick = {
                            onClose()
                            e.run()
                        },
                        leadingIcon = e.icon,
                        danger = e.danger,
                        testTag = e.id,
                    )
                    else -> {}
                }
            }
        }
    }
}

/**
 * The folder menu as a popover anchored under its button, with the small arrow pointing at
 * it, like the GtkPopoverMenu of the desktop's directory controls. Width 260; the web's
 * `workspace-folder-menu`.
 */
@Composable
fun FolderMenuPopup(
    anchor: RnoteAnchor,
    windowSize: IntSize,
    entries: List<MenuEntry>,
    onClose: () -> Unit,
) {
    RnoteMenu(
        anchor = anchor,
        windowSize = windowSize,
        title = "Folder actions",
        entries = entries,
        onClose = onClose,
        width = 260.dp,
        arrow = true,
        testTag = "workspace-folder-menu",
    )
}
