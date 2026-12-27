package com.rnote.android.ui.notebooks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.PopupPlacement
import com.rnote.android.ui.components.RnoteAnchor
import com.rnote.android.ui.components.RnoteButton
import com.rnote.android.ui.components.RnoteButtonKind
import com.rnote.android.ui.components.RnoteDialog
import com.rnote.android.ui.components.RnotePopup
import com.rnote.android.ui.components.rememberRnoteAnchor
import com.rnote.android.ui.components.rnoteAnchor
import com.rnote.android.ui.components.rnoteClickable
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteShadows
import com.rnote.android.ui.theme.RnoteType
import com.rnote.android.ui.theme.rnoteShadow

/** What the workspace dialog shows to its caller: the colour picker slot and the sheet flag. */
@Composable
fun NotebookDialogLayer(
    state: NotebooksState,
    dialog: NotebooksDialog,
    actions: NotebooksActions,
    windowSize: IntSize,
    onEndpoint: () -> Unit,
    colorPicker: (@Composable (color: String, onPick: (String) -> Unit, onCancel: () -> Unit) -> Unit)? = null,
) {
    when (dialog) {
        is NotebooksDialog.New -> WorkspaceDialog(
            mode = NotebookDialogMode.New,
            directory = DirectoryState(
                folder = dialog.folder?.name,
                canPick = state.canChooseFolder,
                canSwitch = true,
                why = directoryReason(NotebooksKind.Private, true, 0, dialog.chooseError),
                onChoose = actions::chooseDirectory,
            ),
            error = state.applyError.orEmpty(),
            busy = state.busy == NotebooksBusy.Apply,
            onApply = actions::applyWorkspace,
            onCancel = onEndpoint,
            windowSize = windowSize,
            colorPicker = colorPicker,
        )
        is NotebooksDialog.Edit -> {
            val ws = dialog.workspace
            val folder = dialog.folder?.name ?: if (ws.kind == NotebooksKind.Folder) dialog.folderLabel else null
            WorkspaceDialog(
                mode = NotebookDialogMode.Edit,
                workspace = ws,
                directory = DirectoryState(
                    folder = folder,
                    canPick = state.canChooseFolder,
                    canSwitch = dialog.empty,
                    why = directoryReason(ws.kind, dialog.empty, dialog.emptyCount, dialog.chooseError),
                    onChoose = actions::chooseDirectory,
                ),
                error = state.applyError.orEmpty(),
                busy = state.busy == NotebooksBusy.Apply,
                onApply = actions::applyWorkspace,
                onCancel = onEndpoint,
                windowSize = windowSize,
                colorPicker = colorPicker,
            )
        }
        is NotebooksDialog.Remove -> RemoveWorkspaceDialog(
            text = dialog.text,
            name = dialog.name.ifEmpty { "Workspace" },
            busy = state.busy == NotebooksBusy.Remove,
            onConfirm = actions::removeWorkspace,
            onCancel = actions::dismissDialog,
        )
    }
}

/** What the directory row shows and changes, after the `directory` prop of `NotebookDialog.svelte`. */
data class DirectoryState(
    /** The folder name for a real folder, null for private storage. */
    val folder: String?,
    /** False when the platform has no folder picker. */
    val canPick: Boolean,
    /** False when the workspace may not be switched to a folder (it has notes). */
    val canSwitch: Boolean,
    /** Why the directory can not be changed, or empty. */
    val why: String,
    val onChoose: () -> Unit,
)

enum class NotebookDialogMode { New, Edit }

/**
 * Adds or edits a workspace, after `NotebookDialog.svelte` and the desktop dialog
 * (`dialogs.ui dialog_edit_selected_workspace`): a header bar with Cancel, the centred bold
 * title and a blue Apply; a large live preview of the book (72 x 92, 32 dp icon, 22 px
 * letters); one card with the name, icon, colour and directory rows. The colour swatch
 * opens the colour picker (a slot, built by another part of the app); the icon button
 * opens the icon popover. The name and the folder are the only free text: typed input fills
 * an untouched name only once.
 */
@Composable
fun WorkspaceDialog(
    mode: NotebookDialogMode,
    directory: DirectoryState,
    onApply: (fields: NotebooksFields) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    workspace: NotebooksWorkspace? = null,
    error: String = "",
    busy: Boolean = false,
    windowSize: IntSize = IntSize.Zero,
    colorPicker: (@Composable (color: String, onPick: (String) -> Unit, onCancel: () -> Unit) -> Unit)? = null,
) {
    val colors = LocalRnoteColors.current
    val title = if (mode == NotebookDialogMode.New) "New Workspace" else "Edit Workspace"
    val tag = if (mode == NotebookDialogMode.New) "add-notebook-dialog" else "workspace-dialog"
    var name by remember(mode, workspace?.id) { mutableStateOf(workspace?.name ?: "") }
    var color by remember(mode, workspace?.id) { mutableStateOf(workspace?.color ?: DEFAULT_WORKSPACE_COLOR) }
    var icon by remember(mode, workspace?.id) { mutableStateOf(toNotebookIcon(workspace?.icon)) }
    var localError by remember(mode, workspace?.id) { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    var iconOpen by remember { mutableStateOf(false) }
    val iconAnchor = rememberRnoteAnchor()
    val focus = LocalFocusManager.current
    val kind = if (directory.folder != null || workspace?.kind == NotebooksKind.Folder) NotebooksKind.Folder else NotebooksKind.Private
    val shownError = localError.ifEmpty { error }
    val letters = firstTwoLetters(name.ifEmpty { workspace?.name ?: directory.folder.orEmpty() })
    val dirText = directory.folder ?: "In this app"
    val dirDisabled = directory.folder == null && !directory.canSwitch
    val dirReason = if (!directory.canPick) "This device has no folder picker." else directory.why

    fun apply() {
        if (busy) return
        val trimmed = name.trim()
        if (trimmed.isEmpty() && kind == NotebooksKind.Private) {
            localError = "A workspace needs a name."
            return
        }
        localError = ""
        focus.clearFocus()
        onApply(NotebooksFields(trimmed, color, icon))
    }

    Box(modifier = modifier) {
        RnoteDialog(
            visible = true,
            onDismiss = onCancel,
            title = title,
            wide = false,
            maxWidth = 586.dp,
            headerBar = {
                RnoteButton(
                    text = "Cancel",
                    onClick = onCancel,
                    kind = RnoteButtonKind.Pill,
                    testTag = "workspace-cancel",
                )
                Text(
                    text = title,
                    color = colors.text,
                    style = RnoteType.dialogTitle,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                RnoteButton(
                    text = "Apply",
                    onClick = { apply() },
                    kind = RnoteButtonKind.Suggested,
                    enabled = !busy,
                    testTag = "workspace-apply",
                )
            },
            testTag = tag,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                NotebookBookPreview(
                    color = color,
                    letters = letters,
                    icon = workspaceIconName(icon),
                    modifier = Modifier.testTag("workspace-preview"),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(RnoteDimens.radiusCard))
                        .background(colors.cardBg)
                        .border(1.dp, colors.cardLine, RoundedCornerShape(RnoteDimens.radiusCard)),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Workspace Name row: the label above the editable name, a pencil at the right.
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Workspace Name",
                                    color = colors.textDim,
                                    style = TextStyle(fontSize = 13.12.sp, lineHeight = 16.sp),
                                )
                                BasicTextField(
                                    value = name,
                                    onValueChange = {
                                        name = it
                                        localError = ""
                                    },
                                    singleLine = true,
                                    textStyle = TextStyle(fontSize = 16.sp, color = colors.text),
                                    cursorBrush = SolidColor(colors.accent),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { apply() }),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 32.dp)
                                        .padding(vertical = 2.dp)
                                        .semantics { contentDescription = "Workspace Name" }
                                        .testTag("workspace-name-input"),
                                    decorationBox = { inner ->
                                        Box(contentAlignment = Alignment.CenterStart) {
                                            if (name.isEmpty()) {
                                                Text(
                                                    text = if (kind == NotebooksKind.Folder) "The name of the folder" else "Workspace",
                                                    color = colors.textDim.copy(alpha = 0.7f),
                                                    style = TextStyle(fontSize = 16.sp),
                                                )
                                            }
                                            inner()
                                        }
                                    },
                                )
                            }
                            RnoteIcon(name = "pencil", size = 16.dp, tint = colors.text)
                        }
                        RowSeparator()
                        // Icon row: the button opens the popover of the 51 icons.
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                RowTitle("Icon")
                                RowSubtitle("Change the workspace icon")
                            }
                            RnoteButton(
                                text = "",
                                onClick = { iconOpen = !iconOpen },
                                kind = RnoteButtonKind.Pill,
                                icon = workspaceIconName(icon),
                                iconSize = 18.dp,
                                testTag = "workspace-icon-button",
                                modifier = Modifier
                                    .rnoteAnchor(iconAnchor)
                                    .semantics { contentDescription = "Icon: " + NOTEBOOK_ICON_NAMES[icon] },
                            )
                        }
                        RowSeparator()
                        // Colour row: a swatch only, no hex text; the button opens the colour picker.
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                RowTitle("Color")
                                RowSubtitle("Change the workspace color")
                            }
                            ColorSwatchButton(color = color, onClick = { picking = true })
                        }
                        RowSeparator()
                        // Directory row: the folder name, and the button that opens the folder picker.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (dirDisabled) 0.5f else 1f)
                                .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                RowTitle("Directory")
                                RowSubtitle("Change the workspace directory")
                            }
                            Text(
                                text = dirText,
                                color = colors.textDim,
                                style = TextStyle(fontSize = 13.6.sp),
                                maxLines = 1,
                                overflow = TextOverflow.StartEllipsis,
                                softWrap = false,
                                modifier = Modifier.widthIn(max = 160.dp).testTag("workspace-directory"),
                            )
                            RnoteButton(
                                text = "",
                                onClick = directory.onChoose,
                                kind = RnoteButtonKind.Pill,
                                icon = "folderOpen",
                                iconSize = 18.dp,
                                enabled = !dirDisabled && directory.canPick,
                                testTag = "workspace-directory-button",
                                modifier = Modifier.semantics { contentDescription = "Change the directory" },
                            )
                        }
                    }
                }
                if (dirReason.isNotEmpty()) {
                    Text(
                        text = dirReason,
                        color = colors.textDim,
                        style = TextStyle(fontSize = 12.48.sp, lineHeight = 16.8.sp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp).testTag("workspace-directory-reason"),
                    )
                }
                // Notes kept in the app are lost when the app is uninstalled (ARCHITECTURE.md: the
                // UI says so). Shown for a new workspace without a folder and for a private one.
                if (kind == NotebooksKind.Private) {
                    Text(
                        text = "Notes kept in the app are deleted when the app is uninstalled.",
                        color = colors.textDim,
                        style = TextStyle(fontSize = 12.48.sp, lineHeight = 16.8.sp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp).testTag("workspace-uninstall-notice"),
                    )
                }
                if (shownError.isNotEmpty()) {
                    Text(
                        text = shownError,
                        color = colors.danger,
                        style = TextStyle(fontSize = 13.44.sp, lineHeight = 18.sp),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = shownError }.testTag("workspace-error"),
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
        }

        if (iconOpen) {
            IconPopover(
                anchor = iconAnchor,
                windowSize = windowSize,
                icon = icon,
                onPick = {
                    icon = it
                    iconOpen = false
                },
                onDismiss = { iconOpen = false },
            )
        }
        if (picking && colorPicker != null) {
            colorPicker(color, { picked: String ->
                color = normaliseColor(picked)
                picking = false
            }, { picking = false })
        }
    }
}

/** A colour as `#rrggbb` (it may be `#rrggbbaa` from a picker with alpha). */
fun normaliseColor(hex: String): String {
    val trimmed = hex.trim().lowercase()
    val m = Regex("^#?([0-9a-f]{6})([0-9a-f]{2})?$").find(trimmed) ?: return hex
    return "#" + m.groupValues[1]
}

/**
 * The icon popover: a grid of the 51 desktop icons, 6 columns, 240 px tall and scrollable, and
 * the name of the picked icon below it. Like `.icon-pop` of `NotebookDialog.svelte`: a popover
 * card with its ring and shadow and a small arrow pointing at the button that opened it.
 */
@Composable
private fun IconPopover(
    anchor: RnoteAnchor,
    windowSize: IntSize,
    icon: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    val density = LocalDensity.current
    RnotePopup(
        anchor = anchor,
        windowSize = windowSize,
        placement = PopupPlacement.BelowEnd,
        onDismissRequest = onDismiss,
        width = 240.dp,
        gap = 8.dp,
        testTag = "workspace-icon-popover",
    ) { metrics ->
        val arrowPx = with(density) { 7.dp.roundToPx() }
        val arrowTop = with(density) { 6.dp.roundToPx() }
        val edgeMin = with(density) { 16.dp.toPx().toInt() }
        val edgeMax = with(density) { (240.dp - 16.dp).toPx().toInt() }
        val cardShape = RoundedCornerShape(RnoteDimens.radiusPopover)
        Box {
            if (!metrics.opensAbove) {
                // The arrow along the top edge, pointing up at the button's centre; kept 16 px
                // in from the card's corners, as the web does.
                val centre = (metrics.arrowCenterX - metrics.left).coerceIn(edgeMin, edgeMax)
                Box(
                    modifier = Modifier
                        .offsetPx(centre - arrowPx, -arrowTop + 1)
                        .size(14.dp)
                        .graphicsLayer { rotationZ = 45f }
                        .clip(RoundedCornerShape(topStart = 3.dp))
                        .background(colors.popoverBg),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .rnoteShadow(RnoteDimens.radiusPopover, RnoteShadows.Shadow1, ring = colors.borderSoft)
                    .clip(cardShape)
                    .background(colors.popoverBg)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                        .verticalScroll(rememberScrollState())
                        .testTag("workspace-icon-grid"),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // The 51 icons in 6 columns, like the desktop's RnIconPicker; the grid scrolls.
                    for (row in NOTEBOOK_ICON_KEYS.chunked(6)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (key in row) {
                                val on = icon == key
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (on) colors.selected else Color.Transparent)
                                        .then(if (on) Modifier.border(1.5.dp, colors.accent, RoundedCornerShape(6.dp)) else Modifier)
                                        .then(rnoteClickable(androidx.compose.foundation.interaction.MutableInteractionSource(), true, Role.Button, onClick = { onPick(key) }))
                                        .semantics { contentDescription = NOTEBOOK_ICON_NAMES[key] ?: key }
                                        .testTag("workspace-icon-$key"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    // The icon buttons take the text colour (web: var(--text)), so the
                                    // icons are dark in the light theme and light in the dark one.
                                    RnoteIcon(name = desktopIconName(key), size = 18.dp, tint = colors.text)
                                }
                            }
                            // The last row has fewer than 6 icons: keep the columns aligned.
                            repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                Text(
                    text = NOTEBOOK_ICON_NAMES[icon] ?: icon,
                    color = colors.textDim,
                    style = TextStyle(fontSize = 12.8.sp),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().testTag("workspace-icon-name"),
                )
            }
            if (metrics.opensAbove) {
                // The arrow along the bottom edge, pointing down at the button.
                val centre = (metrics.arrowCenterX - metrics.left).coerceIn(edgeMin, edgeMax)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .offsetPx(centre - arrowPx, arrowTop - 1)
                        .size(14.dp)
                        .graphicsLayer { rotationZ = 45f }
                        .clip(RoundedCornerShape(bottomEnd = 3.dp))
                        .background(colors.popoverBg),
                )
            }
        }
    }
}

/** Offsets a child to a pixel position inside its parent; the offset may be negative (the arrow). */
private fun Modifier.offsetPx(x: Int, y: Int): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { placeable.place(x, y) }
}

@Composable
private fun RowTitle(text: String) {
    val colors = LocalRnoteColors.current
    Text(text = text, color = colors.text, style = TextStyle(fontSize = 15.04.sp, fontWeight = FontWeight.Bold, lineHeight = 18.sp))
}

@Composable
private fun RowSubtitle(text: String) {
    val colors = LocalRnoteColors.current
    Text(text = text, color = colors.textDim, style = TextStyle(fontSize = 12.8.sp, lineHeight = 15.sp))
}

@Composable
private fun RowSeparator() {
    val colors = LocalRnoteColors.current
    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(RnoteDimens.hairline).background(colors.borderSoft))
}

/** The colour button of the workspace dialog: a swatch only (26 x 26 inside a 48 dp target), as on the web. */
@Composable
private fun ColorSwatchButton(color: String, onClick: () -> Unit) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(RnoteDimens.radiusControl)
    Box(
        modifier = Modifier
            .size(RnoteDimens.tap)
            .clip(shape)
            .background(colors.buttonBg)
            .then(rnoteClickable(androidx.compose.foundation.interaction.MutableInteractionSource(), true, Role.Button, onClick = onClick))
            .semantics { contentDescription = "Color of the workspace: $color" }
            .testTag("workspace-color-button"),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(hexColor(color))
                .border(1.dp, colors.swatchBorder, RoundedCornerShape(6.dp)),
        )
    }
}

/** A `#rrggbb` colour as a Compose [Color]. */
fun hexColor(hex: String): Color {
    val c = hexToRgb(hex)
    return Color(c[0], c[1], c[2])
}

/**
 * The removal dialog (`remove-workspace-dialog`): the preview text of what would be lost,
 * Cancel and the destructive Remove, side by side as an AdwAlertDialog.
 */
@Composable
fun RemoveWorkspaceDialog(
    text: String,
    name: String,
    busy: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    RnoteDialog(
        visible = true,
        onDismiss = onCancel,
        title = "Remove $name",
        alert = true,
        actions = {
            RnoteButton(
                text = "Cancel",
                onClick = onCancel,
                kind = RnoteButtonKind.Pill,
                testTag = "remove-workspace-cancel",
            )
            RnoteButton(
                text = "Remove",
                onClick = onConfirm,
                kind = RnoteButtonKind.Destructive,
                enabled = !busy,
                testTag = "remove-workspace-confirm",
            )
        },
        testTag = "remove-workspace-dialog",
    ) {
        Text(
            text = text,
            color = colors.text,
            style = RnoteType.dialogAlertText,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().testTag("remove-workspace-text"),
        )
    }
}
