package com.rnote.android.ui.notebooks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.components.rnoteClickable
import com.rnote.android.ui.theme.LocalRnoteColors

/**
 * One file of the list, after `FileRow.svelte` and desktop Rnote's `filerow.ui`: the icon,
 * the name shortened in the middle, and the round flat menu button at the right.
 * A tap opens the file or the folder; the menu button opens the row menu.
 *
 * The drag of an entry is a long press that moves: holding a row for 520 ms picks it up
 * ([onDragStart]), the finger then drags it ([onDragMove], in window coordinates) and
 * [onDragEnd] drops it. A finger that moves before the press is a scroll of the list, as
 * the list's own scroll is. Holding without moving opens the row menu ([onLongPress]).
 */
@Composable
fun FileRow(
    entry: NotebooksEntry,
    open: Boolean,
    dropTarget: Boolean,
    onActivate: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    onDragStart: (() -> Unit)? = null,
    onDragMove: ((androidx.compose.ui.geometry.Offset) -> Unit)? = null,
    onDragEnd: (() -> Unit)? = null,
    onDragCancel: (() -> Unit)? = null,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shape = RoundedCornerShape(6.dp)
    val background = when {
        dropTarget -> colors.accentSoft
        open -> colors.accent.copy(alpha = if (pressed) 0.38f else 0.30f)
        pressed -> colors.hover
        else -> Color.Transparent
    }
    val haptic = LocalHapticFeedback.current
    // pointerInput(key) keeps the lambdas of the composition in which it started: the
    // callbacks are read through rememberUpdatedState so a gesture that runs across a
    // recomposition (a drag lasting several frames) sees the current state, not the first one.
    val currentLongPress by rememberUpdatedState(onLongPress)
    val currentDragStart by rememberUpdatedState(onDragStart)
    val currentDragMove by rememberUpdatedState(onDragMove)
    val currentDragEnd by rememberUpdatedState(onDragEnd)
    val currentDragCancel by rememberUpdatedState(onDragCancel)
    // Where this row sits in the window, so drag positions (local to the row) can be compared
    // with the window-coordinate bounds of the list and the folder rows.
    var windowOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(background)
            .then(if (dropTarget) Modifier.border(1.dp, colors.accent, shape) else Modifier)
            .then(
                if (onDragStart != null) {
                    Modifier.pointerInput(entry.name) {
                        longPressToDrag(
                            toWindow = { it + windowOrigin },
                            onLongPress = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                currentLongPress?.invoke()
                            },
                            onDragStart = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                currentDragStart?.invoke()
                            },
                            onMove = { currentDragMove?.invoke(it) },
                            onEnd = { currentDragEnd?.invoke() },
                            onDragCancel = { currentDragCancel?.invoke() },
                        )
                    }
                } else {
                    Modifier
                },
            )
            .then(
                Modifier.onGloballyPositioned { coords ->
                    windowOrigin = coords.localToWindow(androidx.compose.ui.geometry.Offset.Zero)
                },
            )
            .testTag("entry-row-${entry.name}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(shape)
                .then(rnoteClickable(source, enabled = true, role = Role.Button, onClick = onActivate))
                .semantics { stateDescription = if (open) "Open" else "" }
                .testTag("entry-${entry.name}"),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MimeIcon(kind = mimeFor(entry), modifier = Modifier.padding(end = 12.dp), size = 16.dp)
                MiddleTruncatedName(name = entry.name, color = colors.text, modifier = Modifier.weight(1f))
            }
        }
        RnoteIconButton(
            icon = "misc-menu",
            contentDescription = "Menu for ${entry.name}",
            onClick = onMenu,
            iconSize = 16.dp,
            visualSize = 32.dp,
            tint = colors.text,
            testTag = "entry-menu-${entry.name}",
            modifier = Modifier.padding(end = 4.dp),
        )
    }
}

/**
 * The name shortened in the middle, after the CSS of `FileRow.svelte`: the head keeps the
 * start of the name and gives way first, the tail keeps the extension and a useful end.
 * The tail is measured: while the row is wide enough it stays whole and the head is
 * ellipsized; on a narrow row the tail itself loses its start (its end, the extension,
 * stays) and the ellipsis leads it. Head and tail always spell the exact name.
 * Screen readers announce the full name.
 */
@Composable
fun MiddleTruncatedName(
    name: String,
    color: Color,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle(fontSize = 15.04.sp, lineHeight = 19.sp),
) {
    val parts = remember(name) { splitForMiddle(name) }
    val textStyle = style.copy(color = color)
    BoxWithConstraints(modifier = modifier.semantics { contentDescription = name }, contentAlignment = Alignment.CenterStart) {
        val density = LocalDensity.current
        val room = with(density) { maxWidth.toPx() }
        if (parts.tail.isEmpty()) {
            BasicText(
                text = parts.head,
                style = textStyle,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.StartEllipsis,
            )
        } else {
            var tailWidth by remember(parts.tail) { mutableStateOf(0f) }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    text = parts.head,
                    style = textStyle,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    // fill = false: the head takes only as much room as its text needs, so the
                    // tail follows it directly (only a name that is too long is shortened).
                    modifier = Modifier.weight(1f, fill = false),
                )
                BasicText(
                    text = parts.tail,
                    style = textStyle,
                    maxLines = 1,
                    softWrap = false,
                    overflow = if (tailWidth > room) TextOverflow.StartEllipsis else TextOverflow.Clip,
                    onTextLayout = { tailWidth = it.size.width.toFloat() },
                    modifier = if (tailWidth > room) Modifier.weight(1f) else Modifier,
                )
            }
        }
    }
}

/**
 * Long press then drag, for the list rows. The press is the platform's long press time
 * (`viewConfiguration.longPressTimeoutMillis`; the web app holds 520 ms). A finger that moves
 * before the press is a scroll of the list and is not consumed.
 *
 * After the long press the finger either lifts or moves:
 * - it lifts without moving: the row menu opens ([onLongPress]); the release is consumed so
 *   the row's own click does not open the note as well;
 * - it moves past the touch slop: the row is picked up ([onDragStart]), every move goes to
 *   [onMove] in window coordinates and the release drops it ([onEnd]);
 * - the gesture is cancelled (the touch was taken away, the system cancelled it): nothing
 *   is dropped; [onDragCancel] runs instead of [onEnd], so a cancelled drag never moves a file.
 */
suspend fun PointerInputScope.longPressToDrag(
    onLongPress: () -> Unit,
    onDragStart: () -> Unit,
    onMove: (androidx.compose.ui.geometry.Offset) -> Unit,
    onEnd: () -> Unit,
    onDragCancel: () -> Unit = {},
    /** Converts a position inside this view to window coordinates; identity when it is the same. */
    toWindow: (androidx.compose.ui.geometry.Offset) -> androidx.compose.ui.geometry.Offset = { it },
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        // Null when the finger lifted or moved past the slop before the press was long enough:
        // a tap (the row opens) or the start of a scroll of the list.
        val longPress = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
        val slop = viewConfiguration.touchSlop
        // Until the finger lifts (the row menu) or moves past the slop (a pick-up).
        var picked = false
        var pickedAt = longPress.position
        var cancelled = false
        while (true) {
            // The Initial pass lets the parent (this row) consume the release before the row's
            // own clickable sees it, so a long press never also opens the note.
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == longPress.id }
            if (change == null) { cancelled = true; break }
            if (change.changedToUp()) {
                // The finger lifted: a long press with no move opens the row menu. The release
                // is consumed so the row's clickable does not also treat it as a tap.
                change.consume()
                break
            }
            if (!change.pressed) {
                // The pointer went away without an up (the system cancelled the touch).
                cancelled = true
                break
            }
            if ((change.position - longPress.position).getDistance() > slop) {
                picked = true
                pickedAt = change.position
                change.consume()
                break
            }
        }
        if (cancelled) {
            // The point vanished without an up: the system took the touch away.
            onDragCancel()
            return@awaitEachGesture
        }
        if (!picked) {
            onLongPress()
            return@awaitEachGesture
        }
        onDragStart()
        onMove(toWindow(pickedAt))
        // Read the events here (not with drag(), which cannot tell a cancelled pointer from a
        // released one): a real release ends the drag, a cancelled pointer cancels it.
        var ended = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == longPress.id }
            if (change == null) break
            if (change.changedToUp()) {
                change.consume()
                ended = true
                break
            }
            if (!change.pressed) break
            change.consume()
            onMove(toWindow(change.position))
        }
        if (ended) onEnd() else onDragCancel()
    }
}
