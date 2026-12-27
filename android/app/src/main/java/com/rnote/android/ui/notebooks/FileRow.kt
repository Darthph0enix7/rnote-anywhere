package com.rnote.android.ui.notebooks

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
import kotlin.math.max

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
                            onLongPress = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onLongPress?.invoke()
                            },
                            onDragStart = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onDragStart()
                            },
                            onMove = { onDragMove?.invoke(it) },
                            onEnd = { onDragEnd?.invoke() },
                        )
                    }
                } else {
                    Modifier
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
                    modifier = Modifier.weight(1f),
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
 * before the press is a scroll of the list and is not consumed. After the press, a finger
 * that moves past the touch slop picks the row up ([onDragStart]), every move goes to
 * [onMove] in this view's coordinates, and the release drops it ([onEnd]). A press that is
 * released without moving opens the row menu ([onLongPress]) and does not open the row, as
 * the web app's long press does.
 */
suspend fun PointerInputScope.longPressToDrag(
    onLongPress: () -> Unit,
    onDragStart: () -> Unit,
    onMove: (androidx.compose.ui.geometry.Offset) -> Unit,
    onEnd: () -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val longPress = awaitLongPressOrCancellation(down.id)
        if (longPress == null) return@awaitEachGesture
        if (longPress == down) {
            // Released before the press was long enough.
            onLongPress()
            return@awaitEachGesture
        }
        val slop = viewConfiguration.touchSlop
        var picked = false
        var last = longPress.position
        // Until the finger moves past the slop (a pick-up) or lifts (the row menu).
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == longPress.id } ?: break
            if (!change.pressed) break
            if ((change.position - longPress.position).getDistance() > slop) {
                picked = true
                change.consume()
                last = change.position
                onDragStart()
                break
            }
        }
        if (!picked) {
            onLongPress()
            return@awaitEachGesture
        }
        try {
            drag(longPress.id) { change ->
                change.consume()
                last = change.position
                onMove(last)
            }
        } finally {
            onEnd()
        }
    }
}
