package com.rnote.android.ui.dialogs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.rnote.android.ui.components.RnoteButton
import com.rnote.android.ui.components.RnoteButtonKind
import com.rnote.android.ui.components.RnoteDialog
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** A workspace a note can be saved into: its id and the name shown in the list. */
@Immutable
data class SaveWorkspace(val id: String, val name: String)

/**
 * Asks where a note goes: into a workspace, or to a file, after `web/src/ui/SaveDialog.svelte`.
 * A group of rows holds the name and, when there are workspaces, the workspace; under it the
 * folder in the chosen workspace: the path, "Up" and one row per folder, or "No folders here."
 * once the listing of the shown folder is in and empty. Cancel, Save as file and, with
 * workspaces, the suggested Save in workspace sit at the bottom. The web says "Notebook";
 * Android says "Workspace", the word its sidebar uses.
 *
 * The dialog knows nothing of storage: [listFolders] names the folders of a folder, and
 * [onWorkspace] and [onFile] save and return whether they did. An answer that arrives late is
 * checked against the workspace and folder shown before it is used. Closing (X, Back, a tap
 * outside) only calls [onClose]; it never saves.
 */
@Composable
fun SaveDialog(
    visible: Boolean,
    /** The name offered first, selected when the field gets the focus. */
    name: String,
    /** Workspaces that can be written to. Empty: only a file is possible. */
    workspaces: List<SaveWorkspace>,
    /** The names of the folders in a folder. Throws with a message for the user. */
    listFolders: suspend (workspace: String, segments: List<String>) -> List<String>,
    /** Both return whether the note was saved. */
    onWorkspace: suspend (workspace: String, segments: List<String>, name: String) -> Boolean,
    onFile: suspend (name: String) -> Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    // Every opening starts fresh: the name, selected as the web selects it, the first
    // workspace and its root. The shown state is the key, so the dialog closed and opened
    // again (or for another note) starts anew.
    var text by remember(visible, name) { mutableStateOf(TextFieldValue(name, TextRange(0, name.length))) }
    var workspace by remember(visible) { mutableStateOf(workspaces.firstOrNull()?.id ?: "") }
    var segments by remember(visible) { mutableStateOf(emptyList<String>()) }
    // The folders listed, with the workspace and folder they are of. null until the listing of
    // the shown folder is in: then "No folders here." is not said yet.
    var listed by remember(visible) { mutableStateOf<Listed?>(null) }
    var listError by remember(visible) { mutableStateOf<String?>(null) }
    var saveError by remember(visible) { mutableStateOf<String?>(null) }
    var working by remember(visible) { mutableStateOf(false) }

    // The shown workspace and folder, for the listing to check a late answer against.
    val shownWorkspace by rememberUpdatedState(workspace)
    val shownSegments by rememberUpdatedState(segments)
    val listNow by rememberUpdatedState(listFolders)
    val onWorkspaceNow by rememberUpdatedState(onWorkspace)
    val onFileNow by rememberUpdatedState(onFile)
    val onCloseNow by rememberUpdatedState(onClose)

    // Workspaces can arrive after the dialog opened: choose the first then, and read its
    // folders. While a save is running the shown workspace stays until the answer is in.
    LaunchedEffect(workspaces, working) {
        if (!visible || working) return@LaunchedEffect
        if (workspaces.isEmpty()) {
            if (workspace.isNotEmpty()) {
                workspace = ""
                segments = emptyList()
            }
        } else if (workspace.isEmpty() || workspaces.none { it.id == workspace }) {
            // The first is chosen when the workspaces arrive (as the web does in its effect).
            workspace = workspaces.first().id
            segments = emptyList()
        }
    }

    // The listing of the shown workspace and folder, restarted whenever either changes.
    LaunchedEffect(visible, workspace, segments, working) {
        if (!visible || workspace.isEmpty()) return@LaunchedEffect
        // Nothing of the old folder's listing stays: not its folders and not its "No folders".
        listed = null
        listError = null
        val id = workspace
        val path = segments
        try {
            val list = listNow(id, path)
            // A late answer that is not for the workspace and folder shown now is dropped.
            if (id == shownWorkspace && path == shownSegments) listed = Listed(id, path, list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (id == shownWorkspace && path == shownSegments) {
                listError = e.message?.takeIf { it.isNotBlank() } ?: "The folders could not be read."
            }
        }
    }

    fun save(trySave: suspend () -> Boolean) {
        // A second tap while saving does nothing.
        if (working) return
        working = true
        saveError = null
        scope.launch {
            val saved = try {
                trySave()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // After an exception the dialog stays open with everything typed.
                e.message?.takeIf { it.isNotBlank() }?.let { saveError = it }
                false
            }
            working = false
            if (saved) onCloseNow()
        }
    }

    fun saveInWorkspace() {
        val typed = text.text.trim()
        if (typed.isEmpty() || workspace.isEmpty()) return
        save { onWorkspaceNow(workspace, segments, typed) }
    }

    fun saveAsFile() {
        val typed = text.text.trim()
        if (typed.isEmpty()) return
        save { onFileNow(typed) }
    }

    // Back closes the dialog and never saves; it stops at the dialog while it is open.
    BackHandler(enabled = visible) { onCloseNow() }

    val canSave = !working && text.text.trim().isNotEmpty()
    RnoteDialog(
        visible = visible,
        onDismiss = onCloseNow,
        title = "Save note",
        closeLabel = "Close",
        actions = {
            RnoteButton(text = "Cancel", onClick = onCloseNow, kind = RnoteButtonKind.Pill)
            RnoteButton(
                text = "Save as file",
                onClick = { saveAsFile() },
                kind = RnoteButtonKind.Pill,
                enabled = canSave,
                testTag = "save-file",
            )
            if (workspace.isNotEmpty()) {
                RnoteButton(
                    text = "Save in workspace",
                    onClick = { saveInWorkspace() },
                    kind = RnoteButtonKind.Suggested,
                    enabled = canSave,
                    testTag = "save-notebook",
                )
            }
        },
        modifier = modifier,
        testTag = "save-dialog",
    ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            DialogGroup(title = "") {
                SaveNameRow(
                    value = text,
                    onValueChange = { text = it },
                    // Done saves like the suggested button: in the workspace when there is
                    // one, else as a file.
                    onDone = { if (workspace.isNotEmpty()) saveInWorkspace() else saveAsFile() },
                )
                if (workspaces.isNotEmpty()) {
                    DialogRow(
                        title = "Workspace",
                        control = {
                            DialogSelect(
                                options = workspaces.map { it.id to it.name },
                                selected = workspace,
                                onSelect = { id ->
                                    if (id != workspace) {
                                        workspace = id
                                        // Another workspace starts at its root.
                                        segments = emptyList()
                                    }
                                },
                                enabled = !working,
                                contentDescription = "Workspace",
                                testTag = "save-workspace",
                            )
                        },
                    )
                }
            }
            if (workspaces.isNotEmpty()) {
                SaveFolderSection(
                    segments = segments,
                    listed = listed?.takeIf { it.workspace == workspace && it.segments == segments },
                    error = listError,
                    enabled = !working,
                    onUp = { segments = segments.dropLast(1) },
                    onEnter = { folder -> segments = segments + folder },
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MutedText(text = "There is no workspace here, so the note is saved as a file.")
                    if (listError != null) FormError(text = listError!!)
                }
            }
            if (saveError != null) FormError(text = saveError!!)
        }
    }
}

/** The path line of the folder list: `/` at the root, `/ a b` inside it. */
internal fun savePathLine(segments: List<String>): String = (listOf("/") + segments).joinToString(" ")

/** The folders read for one workspace and one folder. */
@Immutable
private data class Listed(val workspace: String, val segments: List<String>, val folders: List<String>)

/** The "Name" row: its title and a field that selects its text when typing starts. */
@Composable
private fun SaveNameRow(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onDone: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    val focusManager = LocalFocusManager.current
    val shape = RoundedCornerShape(8.dp)
    var focused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    // The field asks for the focus when the dialog appears, as the web's data-autofocus does.
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    DialogRow(
        title = "Name",
        first = true,
        control = {
            Box(
                modifier = Modifier
                    .width(180.dp)
                    .heightIn(min = RnoteDimens.tap)
                    .clip(shape)
                    .background(colors.surface)
                    .border(RnoteDimens.hairline, if (focused) colors.accent else colors.border, shape),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = RnoteType.input.copy(color = colors.text, textAlign = TextAlign.End),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            onDone()
                            focusManager.clearFocus()
                        },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = RnoteDimens.tap)
                        .padding(horizontal = 10.dp)
                        .focusRequester(focusRequester)
                        .testTag("save-name")
                        // onFocusChanged reports "not focused" once as the field appears: only
                        // a gain sets the focus, a loss after it clears it.
                        .onFocusChanged {
                            if (it.isFocused) focused = true else if (focused) focused = false
                        }
                        .semantics { contentDescription = "Name" },
                    decorationBox = { inner ->
                        // A tap anywhere in the field puts the cursor in it and the text is
                        // all selected from the start, so typing replaces the offered name.
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = RnoteDimens.tap)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { focusRequester.requestFocus() },
                                ),
                            contentAlignment = Alignment.CenterStart,
                        ) { inner() }
                    },
                )
            }
        },
    )
}

/**
 * The "Folder" group: the path `/ a b`, the boxed list with "Up" when below the root, one
 * button row per folder, and "No folders here." when the listing is in and empty. A long
 * list scrolls inside the dialog, up to a share of the window height, so the buttons below
 * stay visible with the keyboard open.
 */
@Composable
private fun SaveFolderSection(
    segments: List<String>,
    listed: Listed?,
    error: String?,
    enabled: Boolean,
    onUp: () -> Unit,
    onEnter: (String) -> Unit,
) {
    val colors = LocalRnoteColors.current
    val window = LocalWindowInfo.current.containerSize
    // The list takes at most 30% of the window, between 96 and 320 dp, so the actions
    // below it stay in view when the keyboard is open (the web caps it at 30vh).
    val listCap = with(LocalDensity.current) {
        val byWindow = (window.height * 0.30f).toDp()
        byWindow.coerceIn(96.dp, 320.dp)
    }
    val listCapPx = with(LocalDensity.current) { listCap.roundToPx() }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = "Folder", style = RnoteType.sectionTitle, color = colors.text)
        Text(
            text = savePathLine(segments),
            style = DialogTextStyle.copy(fontSize = 12.8.sp),
            color = colors.textDim,
            modifier = Modifier.fillMaxWidth().testTag("save-folder"),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // The dialog body scrolls vertically, so children are measured with unbounded
                // height: the cap is given as a constraint so the list scrolls inside itself.
                .then(Modifier.layout { measurable, constraints ->
                    val cap = constraints.copy(maxHeight = minOf(constraints.maxHeight, listCapPx))
                    val placeable = measurable.measure(cap)
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                })
                .clip(RoundedCornerShape(RnoteDimens.radiusCard))
                .background(colors.cardBg)
                .border(RnoteDimens.hairline, colors.cardLine, RoundedCornerShape(RnoteDimens.radiusCard))
                .verticalScroll(rememberScrollState())
                .testTag("save-folder-list"),
            verticalArrangement = Arrangement.Top,
        ) {
            if (segments.isNotEmpty()) {
                FolderRow(
                    icon = "up",
                    text = "Up",
                    enabled = enabled,
                    testTag = "save-folder-up",
                    onClick = onUp,
                )
            }
            val folders = listed?.folders
            if (folders != null) {
                for (folder in folders) {
                    FolderRow(
                        icon = "right",
                        text = folder,
                        enabled = enabled,
                        testTag = "save-folder-$folder",
                        onClick = { onEnter(folder) },
                    )
                }
                if (folders.isEmpty()) {
                    DialogRowSeparator()
                    Text(
                        text = "No folders here.",
                        style = RnoteType.rowSubtitle,
                        color = colors.textDim,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = RnoteDimens.rowHeight)
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                            .testTag("save-folder-empty"),
                    )
                }
            }
        }
        if (error != null) FormError(text = error)
    }
}

/** One folder of the boxed list: an icon and a name, a touch target as tall as a row. */
@Composable
private fun FolderRow(
    icon: String,
    text: String,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        DialogRowSeparator()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = RnoteDimens.rowHeight)
                .then(if (enabled) Modifier else Modifier.alpha(0.5f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .testTag(testTag)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RnoteIcon(name = icon, size = 16.dp, tint = colors.textDim)
            Text(
                text = text,
                style = RnoteType.rowTitle,
                color = colors.text,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
