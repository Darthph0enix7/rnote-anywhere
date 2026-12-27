package com.rnote.android.ui.notebooks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.RnoteAnchor
import com.rnote.android.ui.components.RnoteButton
import com.rnote.android.ui.components.RnoteButtonKind
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.components.RnoteTextField
import com.rnote.android.ui.components.rememberRnoteAnchor
import com.rnote.android.ui.components.rnoteAnchor
import com.rnote.android.ui.components.rnoteClickable
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens

/**
 * What the Workspace page opens over the window: the folder menu, the row menu, the inline
 * name field and the workspace dialog, with the anchors they point at. The page fills it
 * ([WorkspaceBrowser]) and the app shows it in a layer above everything ([WorkspaceOverlays]),
 * so a dialog dims the whole window, not only the sidebar.
 */
@Stable
class WorkspaceOverlayState {
    internal var folderAnchor by mutableStateOf<RnoteAnchor?>(null)
    internal var rowMenu by mutableStateOf<Pair<NotebooksEntry, RnoteAnchor>?>(null)
    internal var inlineAnchor by mutableStateOf<RnoteAnchor?>(null)
}

@Composable
fun rememberWorkspaceOverlayState(): WorkspaceOverlayState = remember { WorkspaceOverlayState() }

/**
 * The Workspace page of the sidebar, after `web/src/ui/WorkspaceBrowser.svelte` and desktop
 * Rnote's `workspacebrowser.ui`: the strip of notebooks at the edge (47 dp), the folder
 * head with its path and its buttons, then the file list, search or the trash.
 * Every action goes through [NotebooksActions]; the page never calls the storage.
 * It fills the space it is given, from 320 dp wide phones to tablets.
 *
 * The menus, the inline name field and the workspace dialog are not drawn here: they go to
 * [overlay], which the app draws over the whole window with [WorkspaceOverlays].
 *
 * [engine] is the page's state machine ([NotebooksEngine]) and [actions] its actions.
 */
@Composable
fun WorkspaceBrowser(
    engine: NotebooksEngine,
    modifier: Modifier = Modifier,
    overlay: WorkspaceOverlayState = rememberWorkspaceOverlayState(),
) {
    LaunchedEffect(engine) { engine.start() }
    val state = engine.state
    val actions = engine.actions
    WorkspaceBrowserContent(
        state = state,
        actions = actions,
        current = engine.current,
        listReady = engine.isListReady(),
        needsPermission = engine.needsPermission(engine.current),
        isOpen = engine::isOpen,
        overlay = overlay,
        modifier = modifier,
    )
}

/**
 * The page from a plain [NotebooksState] and its actions, without the engine: for previews
 * and tests of the look, and for an app that drives the page itself. The menus and dialogs
 * go to [overlay] and are shown by [WorkspaceOverlays].
 */
@Composable
fun WorkspaceBrowserContent(
    state: NotebooksState,
    actions: NotebooksActions,
    modifier: Modifier = Modifier,
    current: NotebooksWorkspace? = state.workspaces.firstOrNull { it.id == state.workspaceId } ?: state.workspaces.firstOrNull(),
    listReady: Boolean = state.listReady,
    needsPermission: Boolean = current != null && current.kind == NotebooksKind.Folder &&
        (current.permission == NotebooksPermission.Prompt || current.permission == NotebooksPermission.Denied),
    isOpen: (NotebooksEntry) -> Boolean = { isOpenNote(state.openNote, state.workspaceId, state.segments, it.name) },
    overlay: WorkspaceOverlayState = rememberWorkspaceOverlayState(),
) {
    val colors = LocalRnoteColors.current
    // The anchors of the rows (their bounds are in window pixels), so a menu or a field can point at a row.
    // Only rows that are composed now have an anchor: the list's drop target is read from this
    // map, so a row that scrolled away or belongs to another folder must not stay in it.
    val rowAnchors = remember { mutableMapOf<String, RnoteAnchor>() }
    // Drag of a list entry: the entry picked up, its finger in the list and the folder it is over.
    var dragging by remember { mutableStateOf<NotebooksEntry?>(null) }
    var dropTarget by remember { mutableStateOf<String?>(null) }
    var overList by remember { mutableStateOf(false) }
    var listBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }

    fun anchorOfRow(name: String): RnoteAnchor = rowAnchors.getOrPut(name) { RnoteAnchor() }

    // Only rows that are composed now may be drop targets. When a row leaves the composition
    // (scrolled away or another folder) its anchor is taken out of the map: the list's drop
    // target reads the map, so a row that is not on screen is never hit. An open row menu holds
    // the anchor object it was opened with, so it goes on working after the row is gone.
    val rowLeft: (String) -> Unit = { name -> rowAnchors.remove(name) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("workspace-browser"),
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxHeight()) {
                NotebookStrip(
                    workspaces = state.workspaces,
                    currentId = current?.id,
                    onSelect = actions::selectWorkspace,
                    onMove = actions::moveWorkspace,
                    onReorder = actions::reorderWorkspace,
                    onAdd = actions::startNewWorkspace,
                    onRemove = actions::askRemoveWorkspace,
                    onEdit = actions::startEditWorkspace,
                    removeBusy = state.busy == NotebooksBusy.RemoveAsk,
                )
            }
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                val menuAnchor = rememberRnoteAnchor()
                WorkspaceHead(
                    name = current?.name ?: "",
                    segments = state.segments,
                    canUp = state.segments.isNotEmpty(),
                    onUp = actions::up,
                    onMenu = { overlay.folderAnchor = menuAnchor },
                    modifier = Modifier.rnoteAnchor(menuAnchor),
                )
                if (needsPermission && current != null) {
                    Notice(
                        icon = "lock",
                        title = "This folder on this device is locked",
                        sub = "The app needs your permission to read and write its notes again.",
                        button = "Allow Access",
                        buttonKind = RnoteButtonKind.Suggested,
                        buttonTag = "workspace-permission",
                        onButton = actions::requestPermission,
                        testTag = "permission-notice",
                    )
                }
                if (state.searchOpen) {
                    SearchBar(
                        query = state.query,
                        onQuery = actions::setQuery,
                        onClose = actions::closeSearch,
                    )
                }
                if (state.loadError.isNotEmpty()) {
                    Text(
                        text = state.loadError,
                        color = colors.danger,
                        style = TextStyle(fontSize = 13.76.sp, lineHeight = 18.sp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .semantics { liveRegion = LiveRegionMode.Assertive }
                            .testTag("workspace-error"),
                    )
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        state.trashOpen -> TrashList(state, actions)
                        state.query.trim().isNotEmpty() -> SearchResults(state, actions)
                        else -> FileList(
                            state = state,
                            actions = actions,
                            listReady = listReady,
                            isOpen = isOpen,
                            anchorOf = ::anchorOfRow,
                            onRowLeft = rowLeft,
                            onMenu = { entry, anchor -> overlay.rowMenu = entry to anchor },
                            onListBounds = { listBounds = it },
                            dragging = dragging,
                            dropTarget = dropTarget,
                            overList = overList,
                            onDragStart = { entry ->
                                dragging = entry
                                dropTarget = null
                                overList = true
                            },
                            onDragMove = { pos ->
                                val from = dragging ?: return@FileList
                                if (listBounds.contains(pos)) {
                                    overList = true
                                    // The folder row under the finger, if any; a folder can not be dropped on itself.
                                    val hit = state.entries.firstOrNull { it.kind == NotebooksEntryKind.Folder && it.name != from.name && rowAnchors[it.name]?.bounds?.contains(pos) == true }
                                    dropTarget = hit?.name
                                } else {
                                    overList = false
                                    dropTarget = null
                                }
                            },
                            onDragEnd = {
                                val from = dragging
                                val on = dropTarget?.let { name -> state.entries.firstOrNull { it.name == name && it.kind == NotebooksEntryKind.Folder } }
                                val over = overList
                                dragging = null
                                dropTarget = null
                                overList = false
                                // A drag still ends when the list changed under it (a folder was made
                                // or a row went away while the finger was down): the entry is dropped
                                // on what is under the finger now, or onto the list itself.
                                if (from != null) actions.dropEntry(from, on)
                            },
                            onDragCancel = {
                                dragging = null
                                dropTarget = null
                                overList = false
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * The menus, the inline name field and the workspace dialog of the Workspace page, drawn
 * over the whole window in the app's layer above everything: the dialog dims the whole
 * window and a popup is placed against the window, not against the sidebar. The page
 * ([WorkspaceBrowser]) sets the anchors and what is open; this shows it.
 *
 * [colorPicker] is the colour picker of the workspace dialog (built by another part of the
 * app): the colour it opens with, the callback with the picked colour and the cancel.
 */
@Composable
fun WorkspaceOverlays(
    state: NotebooksState,
    actions: NotebooksActions,
    overlay: WorkspaceOverlayState = rememberWorkspaceOverlayState(),
    modifier: Modifier = Modifier,
    onOpenWorkspaceFolder: () -> Unit = actions::addWorkspaceFolder,
    colorPicker: (@Composable (color: String, onPick: (String) -> Unit, onCancel: () -> Unit) -> Unit)? = null,
) {
    // The popups are placed against the window, whatever the size of the sidebar is.
    val windowSize = LocalWindowInfo.current.containerSize

    BackHandler(enabled = overlay.folderAnchor != null || overlay.rowMenu != null || state.inline != null || state.dialog != null) {
        when {
            state.dialog != null -> actions.dismissDialog()
            state.inline != null -> actions.cancelInline()
            overlay.rowMenu != null -> overlay.rowMenu = null
            overlay.folderAnchor != null -> overlay.folderAnchor = null
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        overlay.folderAnchor?.let { anchor ->
            FolderMenuPopup(
                anchor = anchor,
                windowSize = windowSize,
                entries = folderMenuEntries(
                    searchOpen = state.searchOpen,
                    storage = state.storage,
                    onNewFolder = {
                        overlay.inlineAnchor = anchor
                        actions.startNewFolder()
                    },
                    onOpenWorkspaceFolder = onOpenWorkspaceFolder,
                    onNewNote = actions::createNote,
                    onToggleSearch = { if (state.searchOpen) actions.closeSearch() else actions.openSearch() },
                    onTrash = actions::openTrash,
                ),
                onClose = { overlay.folderAnchor = null },
            )
        }
        overlay.rowMenu?.let { (entry, anchor) ->
            RowMenuPopup(
                anchor = anchor,
                windowSize = windowSize,
                entries = rowMenuEntries(
                    entry = entry,
                    onOpen = { actions.activate(entry) },
                    onRename = {
                        overlay.inlineAnchor = anchor
                        actions.startRename(entry)
                    },
                    onDuplicate = { actions.duplicate(entry) },
                    onTrash = { actions.trash(entry) },
                ),
                onClose = { overlay.rowMenu = null },
            )
        }
        state.inline?.let { inline ->
            InlineNamePopup(
                inline = inline,
                anchor = overlay.inlineAnchor,
                windowSize = windowSize,
                onValue = actions::setInlineValue,
                onConfirm = actions::confirmInline,
                onCancel = {
                    overlay.inlineAnchor = null
                    actions.cancelInline()
                },
                busy = state.busy == NotebooksBusy.Inline,
            )
        }
        state.dialog?.let { dialog ->
            NotebookDialogLayer(
                state = state,
                dialog = dialog,
                actions = actions,
                windowSize = windowSize,
                onEndpoint = { actions.dismissDialog() },
                colorPicker = colorPicker,
            )
        }
    }
}

// ---- Notices -------------------------------------------------------------------------

@Composable
private fun Notice(
    icon: String,
    title: String,
    sub: String,
    button: String,
    buttonKind: RnoteButtonKind,
    buttonTag: String,
    onButton: () -> Unit,
    testTag: String,
) {
    val colors = LocalRnoteColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(RnoteDimens.radiusControl))
            .background(colors.dangerSoft)
            .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RnoteIcon(name = icon, size = 16.dp, tint = colors.danger)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = colors.text, style = TextStyle(fontSize = 13.12.sp, fontWeight = FontWeight.Bold, lineHeight = 16.sp))
            Text(text = sub, color = colors.textDim, style = TextStyle(fontSize = 12.16.sp, lineHeight = 15.sp))
        }
        RnoteButton(
            text = button,
            onClick = onButton,
            kind = buttonKind,
            testTag = buttonTag,
            modifier = Modifier.height(48.dp),
        )
    }
}

// ---- Search ----------------------------------------------------------------------------

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val colors = LocalRnoteColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, bottom = 6.dp, top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(modifier = Modifier.weight(1f)) {
            RnoteIcon(
                name = "search",
                size = 16.dp,
                tint = colors.textDim,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp),
            )
            RnoteTextField(
                value = query,
                onValueChange = onQuery,
                placeholder = "Search notes",
                label = "Search notes",
                singleLine = true,
                testTag = "workspace-search",
                modifier = Modifier.fillMaxWidth().padding(start = 30.dp),
            )
        }
        RnoteIconButton(
            icon = "close",
            contentDescription = "Close search",
            onClick = onClose,
            iconSize = 16.dp,
            visualSize = 32.dp,
            testTag = "workspace-search-close",
        )
    }
}

@Composable
private fun SearchResults(state: NotebooksState, actions: NotebooksActions) {
    val colors = LocalRnoteColors.current
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp).testTag("search-results"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp),
    ) {
        if (state.searching) {
            item(key = "searching") { Message("Searching…", colors) }
        }
        if (!state.searching && state.hits.isEmpty()) {
            item(key = "nothing") { Message("Nothing found.", colors) }
        }
        itemsIndexed(state.hits, key = { _, hit -> hit.workspace + "/" + hit.segments.joinToString("/") + "/" + hit.entry.name }) { _, hit ->
            SearchHitRow(hit = hit, onClick = { actions.openHit(hit) })
        }
    }
}

@Composable
private fun SearchHitRow(hit: NotebooksSearchHit, onClick: () -> Unit) {
    val colors = LocalRnoteColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(6.dp))
            .then(rnoteClickable(androidx.compose.foundation.interaction.MutableInteractionSource(), true, Role.Button, onClick = onClick))
            .padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 4.dp)
            .testTag("search-hit"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MimeIcon(kind = mimeFor(hit.entry), size = 16.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = hit.entry.name,
                color = colors.text,
                style = TextStyle(fontSize = 14.08.sp, lineHeight = 17.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = hit.segments.joinToString(" / ").ifEmpty { "/" },
                color = colors.textDim,
                style = TextStyle(fontSize = 11.84.sp, lineHeight = 14.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Message(text: String, colors: com.rnote.android.ui.theme.RnoteColors) {
    Text(
        text = text,
        color = colors.textDim,
        style = TextStyle(fontSize = 13.76.sp),
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
    )
}

// ---- Trash -------------------------------------------------------------------------

@Composable
private fun TrashList(state: NotebooksState, actions: NotebooksActions) {
    val colors = LocalRnoteColors.current
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp).testTag("trash-list"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp),
    ) {
        item(key = "head") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RnoteButton(
                    text = "Back",
                    onClick = actions::closeTrash,
                    kind = RnoteButtonKind.TextButton,
                    icon = "left",
                    testTag = "trash-close",
                )
                Text(
                    text = "Trash",
                    color = colors.text,
                    style = TextStyle(fontSize = 13.12.sp, fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                RnoteButton(
                    text = "Empty Trash",
                    onClick = actions::emptyTrash,
                    kind = RnoteButtonKind.TextButton,
                    enabled = state.busy != NotebooksBusy.Trash && state.trash.isNotEmpty(),
                    testTag = "trash-empty",
                )
            }
        }
        if (state.trashBusy) {
            item(key = "busy") { Message("Loading…", colors) }
        }
        if (!state.trashBusy && state.trash.isEmpty()) {
            item(key = "empty") { Message("The trash is empty.", colors) }
        }
        itemsIndexed(state.trash, key = { _, item -> item.name }) { _, item ->
            TrashRow(item, actions)
        }
    }
}

@Composable
private fun TrashRow(item: NotebooksTrashItem, actions: NotebooksActions) {
    val colors = LocalRnoteColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RnoteIcon(name = "trash", size = 18.dp, tint = colors.textDim)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                color = colors.text,
                style = TextStyle(fontSize = 14.08.sp, lineHeight = 17.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (item.kind == NotebooksEntryKind.Folder) "Folder" else formatBytes(item.size),
                color = colors.textDim,
                style = TextStyle(fontSize = 11.84.sp, lineHeight = 14.sp),
            )
        }
        RnoteIconButton(
            icon = "fresh",
            contentDescription = "Put ${item.name} back",
            onClick = { actions.restoreTrash(item) },
            iconSize = 16.dp,
            visualSize = 32.dp,
            round = true,
            tint = colors.text,
            testTag = "trash-restore",
        )
        RnoteIconButton(
            icon = "close",
            contentDescription = "Delete ${item.name} for good",
            onClick = { actions.deleteTrash(item) },
            iconSize = 16.dp,
            visualSize = 32.dp,
            round = true,
            tint = colors.text,
            testTag = "trash-delete",
        )
    }
}

// ---- The file list -----------------------------------------------------------------

@Composable
private fun FileList(
    state: NotebooksState,
    actions: NotebooksActions,
    listReady: Boolean,
    isOpen: (NotebooksEntry) -> Boolean,
    anchorOf: (String) -> RnoteAnchor,
    onMenu: (NotebooksEntry, RnoteAnchor) -> Unit,
    onListBounds: (androidx.compose.ui.geometry.Rect) -> Unit,
    onRowLeft: (String) -> Unit,
    dragging: NotebooksEntry?,
    dropTarget: String?,
    overList: Boolean,
    onDragStart: (NotebooksEntry) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    val folders = remember(state.entries) { state.entries.filter { it.kind == NotebooksEntryKind.Folder } }
    val notes = remember(state.entries) { state.entries.filter { it.kind == NotebooksEntryKind.Note } }
    val others = remember(state.entries) { state.entries.filter { it.kind == NotebooksEntryKind.Other } }
    val listDroptarget = overList && dropTarget == null && dragging != null
    val listState = rememberLazyListState()
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp)
                .onGloballyPositioned { coords -> onListBounds(coords.boundsInWindow()) }
                .then(if (listDroptarget) Modifier.background(colors.accentSoft) else Modifier)
                .testTag("file-list"),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp),
        ) {
            if (listReady && state.entries.isEmpty()) {
                item(key = "empty-msg") {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Text(
                            text = "This folder is empty.",
                            color = colors.textDim,
                            style = TextStyle(fontSize = 13.76.sp),
                        )
                        RnoteButton(
                            text = "Make a note in a new tab",
                            onClick = actions::createNote,
                            kind = RnoteButtonKind.TextButton,
                            testTag = "empty-new-note",
                        )
                    }
                }
            }
            @Composable
            fun EntryItem(entry: NotebooksEntry) {
                EntryRowHolder(
                    entry = entry,
                    open = isOpen(entry),
                    dropTarget = dropTarget == entry.name,
                    dragging = dragging?.name == entry.name,
                    anchor = anchorOf(entry.name),
                    onActivate = { actions.activate(entry) },
                    onMenu = { onMenu(entry, anchorOf(entry.name)) },
                    onDragStart = { onDragStart(entry) },
                    onDragMove = onDragMove,
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragCancel,
                    onLeave = { onRowLeft(entry.name) },
                )
            }
            for (entry in folders) item(key = "row-${entry.name}") { EntryItem(entry) }
            if (notes.isNotEmpty()) {
                if (folders.isNotEmpty()) item(key = "sep-1") { ListSeparator() }
                for (entry in notes) item(key = "row-${entry.name}") { EntryItem(entry) }
            }
            if (others.isNotEmpty()) {
                if (folders.isNotEmpty() || notes.isNotEmpty()) item(key = "sep-2") { ListSeparator() }
                for (entry in others) item(key = "row-${entry.name}") { EntryItem(entry) }
            }
        }
    }
}

@Composable
private fun ListSeparator() {
    val colors = LocalRnoteColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .height(RnoteDimens.hairline)
            .background(colors.borderSoft),
    )
}

@Composable
private fun EntryRowHolder(
    entry: NotebooksEntry,
    open: Boolean,
    dropTarget: Boolean,
    dragging: Boolean,
    anchor: RnoteAnchor,
    onActivate: () -> Unit,
    onMenu: () -> Unit,
    onDragStart: () -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit = {},
    onLeave: () -> Unit = {},
) {
    // The row left the composition (scrolled away, another folder): its anchor is no longer
    // a drop target, and a row that is not on screen must not be hit by a drag. The anchor
    // object itself stays alive for a row menu that is still open on it.
    DisposableEffect(entry.name) {
        onDispose { onLeave() }
    }
    FileRow(
        entry = entry,
        open = open,
        dropTarget = dropTarget,
        onActivate = onActivate,
        onMenu = onMenu,
        onLongPress = onMenu,
        onDragStart = onDragStart,
        onDragMove = onDragMove,
        onDragEnd = onDragEnd,
        onDragCancel = onDragCancel,
        modifier = Modifier
            .then(if (dragging) Modifier.alpha(0.4f) else Modifier)
            .then(
                Modifier.onGloballyPositioned { coords ->
                    anchor.bounds = coords.boundsInWindow()
                    anchor.placed = true
                },
            ),
    )
}
