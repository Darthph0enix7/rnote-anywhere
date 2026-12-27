package com.rnote.android.ui.notebooks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.components.rnoteClickable
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import kotlin.math.roundToInt

/** The width of the strip of notebooks at the left edge (47 px, 42 px on a narrow sidebar). */
val StripWidth = 47.dp
val StripWidthNarrow = 42.dp

/** The height of one book row: 58 px, at least 48 dp touch target. */
val BookRowHeight = 58.dp

/**
 * The strip of notebooks at the edge of the Workspace page, after `NotebookStrip.svelte`:
 * the books scroll in a column and the actions sit below them: move up and down (a linked
 * pair), add, remove, edit. A book is picked up by a long press, or with a mouse by
 * dragging straight away; the drop line shows where it goes. With the mouse one can also
 * drag from a book without waiting. A mouse right click on a book selects it.
 */
@Composable
fun NotebookStrip(
    workspaces: List<NotebooksWorkspace>,
    currentId: String?,
    onSelect: (String) -> Unit,
    onMove: (Int) -> Unit,
    onReorder: (String, Int) -> Unit,
    onAdd: () -> Unit,
    onRemove: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
    narrow: Boolean = false,
    removeBusy: Boolean = false,
) {
    val colors = LocalRnoteColors.current
    val density = LocalDensity.current
    val width = if (narrow) StripWidthNarrow else StripWidth
    val listState = rememberLazyListState()
    val index = workspaces.indexOfFirst { it.id == currentId }.let { if (it < 0) 0 else it }
    val canRemove = workspaces.size > 1 && currentId != null
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dropAt by remember { mutableStateOf<Int?>(null) }
    var draggingOffset by remember { mutableStateOf(Offset.Zero) }
    // Where in its row the dragged book was picked up: the place in the strip starts there.
    var dragStartY by remember { mutableStateOf(0f) }
    val rowPx = with(density) { BookRowHeight.toPx() }
    val updatedReorder by rememberUpdatedState(onReorder)
    val updatedWorkspaces by rememberUpdatedState(workspaces)
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = modifier
            .width(width)
            .fillMaxHeight()
            .background(colors.surface2)
            .testTag("workspace-list"),
    ) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp),
            ) {
                itemsIndexed(workspaces, key = { _, w -> w.id }) { i, w ->
                    val dragging = draggingId == w.id
                    val dropHere = draggingId != null && dropAt == i
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (dropHere) DropLine(colors.accent)
                        BookRow(
                            workspace = w,
                            selected = w.id == currentId,
                            dragging = dragging,
                            dragOffsetY = if (dragging) draggingOffset.y else 0f,
                            onSelect = { onSelect(w.id) },
                            modifier = Modifier
                                .zIndex(if (dragging) 2f else 0f)
                                .alpha(if (dragging) 0.4f else 1f)
                                .pointerInput(w.id, workspaces.size) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { start ->
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            draggingId = w.id
                                            dropAt = null
                                            draggingOffset = Offset.Zero
                                            dragStartY = start.y
                                        },
                                        onDrag = { change, drag ->
                                            change.consume()
                                            draggingOffset += drag
                                            val id = draggingId ?: return@detectDragGesturesAfterLongPress
                                            val list = updatedWorkspaces
                                            // Where the dragged book started in the strip: its own
                                            // place in the list (not the selected workspace's) and the
                                            // point inside the row it was picked up at. The offset is
                                            // in the list's content, so a scrolled strip needs no shift.
                                            val from = list.indexOfFirst { it.id == id }
                                            if (from < 0) return@detectDragGesturesAfterLongPress
                                            val y = from * rowPx + dragStartY + draggingOffset.y
                                            val target = ((y / rowPx)).roundToInt().coerceIn(0, list.size)
                                            dropAt = target
                                        },
                                        onDragEnd = {
                                            val id = draggingId
                                            val to = dropAt
                                            draggingId = null
                                            dropAt = null
                                            draggingOffset = Offset.Zero
                                            if (id != null && to != null) {
                                                val from = updatedWorkspaces.indexOfFirst { it.id == id }
                                                var target = to
                                                if (from in 0 until target) target -= 1
                                                target = target.coerceIn(0, updatedWorkspaces.size - 1)
                                                if (from >= 0 && target != from) updatedReorder(id, target)
                                            }
                                        },
                                        onDragCancel = {
                                            draggingId = null
                                            dropAt = null
                                            draggingOffset = Offset.Zero
                                        },
                                    )
                                },
                        )
                    }
                }
                if (draggingId != null && dropAt == workspaces.size) {
                    item(key = "drop-end") { DropLine(colors.accent) }
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(androidx.compose.foundation.BorderStroke(RnoteDimens.hairline, colors.borderSoft), RectangleShapeTop)
                .padding(top = 6.dp, bottom = 8.dp)
                .testTag("strip-actions"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The linked pair of move buttons: one rounded block, a hairline between them.
            Column(
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .clip(RoundedCornerShape(RnoteDimens.radiusControl)),
            ) {
                StripButton(
                    icon = "dir-up",
                    contentDescription = "Move Selected Workspace Up",
                    onClick = { onMove(-1) },
                    enabled = index > 0,
                    testTag = "workspace-up",
                    modifier = Modifier.fillMaxWidth(),
                )
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(RnoteDimens.hairline).background(colors.borderSoft))
                StripButton(
                    icon = "dir-down",
                    contentDescription = "Move Selected Workspace Down",
                    onClick = { onMove(1) },
                    enabled = index < workspaces.size - 1,
                    testTag = "workspace-down",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            StripButton(
                icon = "plus",
                contentDescription = "Add Workspace",
                onClick = onAdd,
                enabled = true,
                testTag = "workspace-add",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            )
            StripButton(
                icon = "trash",
                contentDescription = "Remove Selected Workspace",
                onClick = onRemove,
                enabled = canRemove && !removeBusy,
                danger = true,
                testTag = "workspace-remove",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            )
            StripButton(
                icon = "edit",
                contentDescription = "Edit Selected Workspace",
                onClick = onEdit,
                enabled = currentId != null,
                testTag = "workspace-edit",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            )
        }
    }
}

private val RectangleShapeTop = RoundedCornerShape(0.dp)

@Composable
private fun DropLine(color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .height(2.dp)
            .background(color),
    )
}

/** One book of the strip: the full-width row with the book face centred, selected or not. */
@Composable
private fun BookRow(
    workspace: NotebooksWorkspace,
    selected: Boolean,
    dragging: Boolean,
    dragOffsetY: Float,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val needsPermission = workspace.kind == NotebooksKind.Folder &&
        (workspace.permission == NotebooksPermission.Prompt || workspace.permission == NotebooksPermission.Denied)
    val where = if (workspace.kind == NotebooksKind.Folder) "A folder on this device" else "In this app"
    val label = workspace.name + if (needsPermission) ", needs access allowed" else ""
    var draggingNow by remember { mutableStateOf(false) }
    val scale = if (pressed && !dragging) 0.96f else 1f
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(BookRowHeight)
            .background(if (selected) colors.selected else Color.Transparent)
            .then(
                if (dragging) Modifier.graphicsLayer { translationY = dragOffsetY } else Modifier,
            )
            .clip(RoundedCornerShape(0.dp))
            .then(
                rnoteClickable(
                    interactionSource = source,
                    enabled = true,
                    role = Role.Tab,
                    onClick = onSelect,
                ),
            )
            .semantics {
                this.selected = selected
                contentDescription = label
                stateDescription = where
            }
            .testTag("workspace-${workspace.id}"),
        contentAlignment = Alignment.Center,
    ) {
        Box(modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
            NotebookBookFace(
                color = workspace.color,
                letters = firstTwoLetters(workspace.name),
                icon = workspaceIconName(workspace.icon),
                lock = needsPermission,
                opacity = if (selected || pressed) 1f else 0.75f,
                width = 38.dp,
                height = 48.dp,
            )
        }
    }
}

/** A button of the strip: the visible part is the row, the target at least 48 dp with a touch. */
@Composable
private fun StripButton(
    icon: String,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shape = RoundedCornerShape(RnoteDimens.radiusControl)
    Box(
        modifier = modifier
            .height(RnoteDimens.tap)
            .clip(shape)
            .then(rnoteClickable(source, enabled, Role.Button, onClick = onClick))
            .background(if (pressed && enabled) colors.pressed else Color.Transparent)
            .alpha(if (enabled) 1f else 0.4f)
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        RnoteIcon(name = icon, size = 16.dp, tint = if (danger) colors.danger else colors.text)
    }
}
