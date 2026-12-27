package com.rnote.android.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.RnoteButton
import com.rnote.android.ui.components.RnoteButtonKind
import com.rnote.android.ui.components.RnoteDialog
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType

/** One key of a shortcut: what is printed and what a screen reader says. */
data class ShortcutKey(val label: String, val spoken: String = label)

/** One row of the shortcuts window: the action, its keys or its gesture, and a note. */
data class ShortcutRow(
    val action: String,
    val keys: List<ShortcutKey>? = null,
    val gesture: String? = null,
    val note: String? = null,
)

/** A group of rows with its title, and a sub group after them. */
data class ShortcutGroup(val title: String, val rows: List<ShortcutRow>, val sub: List<ShortcutGroup> = emptyList())

private val ctrl: ShortcutKey = ShortcutKey("Ctrl", "Control")
private val shift = ShortcutKey("Shift")
private fun key(label: String, spoken: String = label) = ShortcutKey(label, spoken)

/**
 * The Keyboard Shortcuts groups, after `web/src/ui/ShortcutsDialog.svelte` (from desktop's
 * `shortcuts.ui`): General, Navigation, View, Document (with Drawing inside), the actions
 * worded as on the desktop, keys drawn as keys, one cap per key of the chord.
 *
 * Rows that only make sense in a browser (Quit the Application, New Window) and the notes
 * about keys the browser keeps are left out: the same things are done with the buttons of
 * the app (the + button of the tab bar, the close button on a tab, Clear Document in the
 * canvas menu).
 */
val ShortcutGroups: List<ShortcutGroup> = listOf(
    ShortcutGroup(
        "General",
        listOf(
            ShortcutRow("Show Keyboard Shortcuts", listOf(ctrl, key("?"))),
            ShortcutRow("New Tab", listOf(ctrl, key("T"))),
            ShortcutRow("Close the Active Tab", listOf(ctrl, key("W"))),
            ShortcutRow("Toggle Tabs Overview", listOf(ctrl, shift, key("O"))),
            ShortcutRow("Open the Canvas Menu", listOf(key("F9"))),
            ShortcutRow("Open the App Menu", listOf(key("F10"))),
            ShortcutRow("Toggle Fullscreen", listOf(key("F11"))),
        ),
    ),
    ShortcutGroup(
        "Navigation",
        listOf(
            ShortcutRow("Switch to the 'Brush'", listOf(ctrl, key("1"))),
            ShortcutRow("Switch to the 'Shaper'", listOf(ctrl, key("2"))),
            ShortcutRow("Switch to the 'Typewriter'", listOf(ctrl, key("3"))),
            ShortcutRow("Switch to the 'Eraser'", listOf(ctrl, key("4"))),
            ShortcutRow("Switch to the 'Selector'", listOf(ctrl, key("5"))),
            ShortcutRow("Switch to the 'Tools'", listOf(ctrl, key("6"))),
            ShortcutRow("Toggle the Tools Pen", listOf(ctrl, key("Space"))),
        ),
    ),
    ShortcutGroup(
        "View",
        listOf(
            ShortcutRow("Move View", gesture = "Alt + Drag"),
            ShortcutRow("Zoom in", listOf(ctrl, key("Scroll up"))),
            ShortcutRow("Zoom in", listOf(ctrl, key("+"))),
            ShortcutRow("Zoom in", gesture = "Pinch open"),
            ShortcutRow("Zoom out", listOf(ctrl, key("Scroll down"))),
            ShortcutRow("Zoom out", listOf(ctrl, key("−"))),
            ShortcutRow("Zoom out", gesture = "Pinch close"),
            ShortcutRow("Zoom in/out", gesture = "Alt + Shift + Drag"),
            ShortcutRow("Reset the Zoom to 100%", listOf(ctrl, key("0"))),
        ),
    ),
    ShortcutGroup(
        "Document",
        listOf(
            ShortcutRow("Open Document", listOf(ctrl, key("O"))),
            ShortcutRow("Save Document", listOf(ctrl, key("S"))),
            ShortcutRow("Save Document As", listOf(ctrl, shift, key("S"))),
            ShortcutRow("Snap Positions", listOf(ctrl, shift, key("P"))),
            ShortcutRow("Clear Document", listOf(ctrl, key("L"))),
            ShortcutRow("Add Page (When in Fixed-Size Layout)", listOf(ctrl, shift, key("A"))),
            ShortcutRow("Remove Last Page (When in Fixed-Size Layout)", listOf(ctrl, shift, key("R"))),
            ShortcutRow("Print Document", listOf(ctrl, key("P"))),
            ShortcutRow("Import File", listOf(ctrl, shift, key("I"))),
            ShortcutRow("Bold", listOf(ctrl, key("B"))),
            ShortcutRow("Italic", listOf(ctrl, key("I"))),
            ShortcutRow("Underline", listOf(ctrl, key("U"))),
        ),
        sub = listOf(
            ShortcutGroup(
                "Drawing",
                listOf(
                    ShortcutRow("Copy to Clipboard", listOf(ctrl, key("C"))),
                    ShortcutRow("Cut to Clipboard", listOf(ctrl, key("X"))),
                    ShortcutRow("Paste Clipboard", listOf(ctrl, key("V"))),
                    ShortcutRow("Duplicate Selection", listOf(ctrl, key("D"))),
                    ShortcutRow("Undo", listOf(ctrl, key("Z"))),
                    ShortcutRow("Redo", listOf(ctrl, shift, key("Z"))),
                    ShortcutRow("Select All", listOf(ctrl, key("A"))),
                ),
            ),
        ),
    ),
)

/**
 * The Keyboard Shortcuts window, after `web/src/ui/ShortcutsDialog.svelte`: the groups in the
 * same order and wording, groups in a rounded box with hairlines between rows, keys drawn as
 * small caps with a lower edge (like GtkShortcutsWindow), gestures in a lighter outline.
 * Text and keys sit in the middle of their row vertically; under 520 dp the keys drop below
 * the action, as the web's narrow layout does.
 */
@Composable
fun ShortcutsDialog(
    visible: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    groups: List<ShortcutGroup> = ShortcutGroups,
) {
    val colors = LocalRnoteColors.current
    RnoteDialog(
        visible = visible,
        onDismiss = onClose,
        title = "Keyboard Shortcuts",
        wide = true,
        closeLabel = "Close",
        actions = {
            RnoteButton(text = "Close", onClick = onClose, kind = RnoteButtonKind.Suggested, testTag = "shortcuts-close")
        },
        modifier = modifier,
        testTag = "shortcuts-dialog",
    ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            for (group in groups) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = group.title, style = RnoteType.sectionTitle, color = colors.text)
                    BoxedRows(group.rows)
                    for (sub in group.sub) {
                        Text(
                            text = sub.title,
                            style = RnoteType.rowTitle.copy(fontWeight = FontWeight.Bold),
                            color = colors.text,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        BoxedRows(sub.rows)
                    }
                }
            }
        }
    }
}

/** A rounded box of rows with hairlines between them, `.boxed`: clipped, so no line crosses a corner. */
@Composable
private fun BoxedRows(rows: List<ShortcutRow>) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(RnoteDimens.radiusCard)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.cardBg)
            .border(RnoteDimens.hairline, colors.cardLine, shape),
    ) {
        rows.forEachIndexed { index, row ->
            ShortcutRowView(row, first = index == 0)
        }
    }
}

@Composable
private fun ShortcutRowView(row: ShortcutRow, first: Boolean) {
    val colors = LocalRnoteColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        if (!first) DialogRowSeparator()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(text = row.action, style = RnoteType.rowTitle, color = colors.text, modifier = Modifier.weight(1f))
                if (row.keys != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.keys.forEachIndexed { index, key ->
                            if (index > 0) Text(text = "+", style = RnoteType.hint, color = colors.textDim)
                            KeyCap(key)
                        }
                    }
                } else if (row.gesture != null) {
                    GestureCap(row.gesture)
                }
            }
            if (row.note != null) {
                Text(text = row.note, style = RnoteType.hint, color = colors.textDim)
            }
        }
    }
}

/** A key drawn as a cap: 26 dp tall, 6 dp radius, 1 dp ring and a 2 dp lower edge, like GtkShortcutsWindow. */
@Composable
private fun KeyCap(key: ShortcutKey) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .heightIn(min = 26.dp)
            .drawWithCache {
                val r = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                val edge = 2.dp.toPx()
                val ring = 1.dp.toPx()
                onDrawBehind {
                    drawRoundRect(color = colors.border, cornerRadius = r)
                    drawRoundRect(
                        color = colors.surface,
                        topLeft = Offset(ring, ring),
                        size = Size((size.width - 2 * ring).coerceAtLeast(0f), (size.height - ring - edge).coerceAtLeast(0f)),
                        cornerRadius = CornerRadius((6.dp.toPx() - ring).coerceAtLeast(0f), (6.dp.toPx() - ring).coerceAtLeast(0f)),
                    )
                }
            }
            .padding(start = 7.dp, end = 7.dp, top = 3.dp, bottom = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = key.label,
            style = RnoteType.hint.copy(fontWeight = FontWeight.SemiBold, fontSize = 12.8.sp),
            color = colors.text,
            maxLines = 1,
        )
    }
}

@Composable
private fun GestureCap(gesture: String) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .heightIn(min = 26.dp)
            .border(1.dp, colors.borderSoft, shape)
            .padding(start = 7.dp, end = 7.dp, top = 3.dp, bottom = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = gesture,
            style = RnoteType.hint.copy(fontSize = 12.8.sp),
            color = colors.textDim,
            maxLines = 1,
        )
    }
}
