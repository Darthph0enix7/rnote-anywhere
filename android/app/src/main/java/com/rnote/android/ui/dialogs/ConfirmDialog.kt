package com.rnote.android.ui.dialogs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.components.RnoteButton
import com.rnote.android.ui.components.RnoteButtonKind
import com.rnote.android.ui.components.RnoteDialog
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteType

/** One question with a keep choice, a destructive choice and an optional save. */
data class ConfirmQuestion(
    /** `confirm-dialog`, `conflict-dialog` and so on. */
    val id: String,
    val title: String,
    val text: String,
    /** The safe choice, at the left: "Cancel", "Keep it", "Choose a version". */
    val keep: String,
    /** The other choice: "Discard", "Delete", "Clear", "Close the note", "This version". */
    val discard: String,
    /** A third choice, after the discard one: "Save", "Keep both", "The other version". */
    val third: String? = null,
)

/**
 * A short question, after the `confirm-dialog` and `conflict-dialog` of `App.svelte` and the
 * AdwAlertDialog of `Dialog.svelte`: a centred text and the choices side by side across the
 * bottom, each a wide button (`.alert-dialog` and `.alert-actions`), stacked on a phone
 * sheet. The keep choice comes first and is not destructive; the discard choice is the red
 * button; the third choice, when there is one, is the accent one.
 *
 * The buttons carry the web's test tags: `confirm-cancel`, `confirm-discard`, `confirm-save`
 * for a confirm dialog, and `conflict-theirs`, `conflict-mine`, `conflict-copy` for a conflict.
 */
@Composable
fun ConfirmDialog(
    visible: Boolean,
    question: ConfirmQuestion,
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
    onThird: (() -> Unit)? = null,
    // No default: closing a question (X, Back, tap outside) is never one of the choices. For
    // the conflict question `onKeep` is "The other version", so a default would throw the
    // user's changes away; every caller says what closing does.
    onDismiss: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    val conflict = question.id == "conflict-dialog"
    val keepTag = if (conflict) "conflict-theirs" else "confirm-cancel"
    val discardTag = if (conflict) "conflict-mine" else "confirm-discard"
    val thirdTag = if (conflict) "conflict-copy" else "confirm-save"

    // A question is over the whole window: while it is open, Back closes it through
    // onDismiss and never reaches the app below (Escape of the web's Dialog.svelte).
    BackHandler(enabled = visible) { onDismiss() }

    RnoteDialog(
        visible = visible,
        onDismiss = onDismiss,
        title = question.title,
        alert = true,
        closeLabel = "Close",
        actions = {
            // The web's .alert-actions: the choices side by side, each as wide as its own text
            // plus an equal share of the free room (flex: 1 1 auto), and a choice that does not
            // fit on the line of the ones before it starts a new line (flex-wrap: wrap) instead
            // of being cut.
            AlertActions {
                RnoteButton(
                    text = question.keep,
                    onClick = onKeep,
                    kind = RnoteButtonKind.Default,
                    testTag = keepTag,
                )
                RnoteButton(
                    text = question.discard,
                    onClick = onDiscard,
                    kind = RnoteButtonKind.Danger,
                    testTag = discardTag,
                )
                if (question.third != null && onThird != null) {
                    RnoteButton(
                        text = question.third,
                        onClick = onThird,
                        kind = RnoteButtonKind.Primary,
                        testTag = thirdTag,
                    )
                }
            }
        },
        modifier = modifier,
        testTag = question.id,
    ) {
        Text(
            text = question.text,
            style = RnoteType.dialogAlertText,
            color = colors.text,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().testTag("confirm-text"),
        )
    }
}

/**
 * The choices of a question across the bottom, after `.dialog-actions.alert-actions` of
 * `Dialog.svelte`: `display: flex; flex-wrap: wrap; gap: 8px` with `button { flex: 1 1 auto }`.
 * Every button first asks for its own width (flex-basis auto); the free room of its line is
 * then shared equally (flex-grow 1) and a button that does not fit on the line of the ones
 * before it starts a new line instead of having its text cut. Full width on a narrow sheet.
 */
@Composable
private fun AlertActions(content: @Composable () -> Unit) {
    Layout(content = content) { measurables, constraints ->
        val gap = 8.dp.roundToPx()
        val maxW = constraints.maxWidth
        // The width each button asks for, without measuring it yet (a Measurable is measured once).
        val natural = measurables.map { it.maxIntrinsicWidth(constraints.maxHeight) }
        // Greedy lines: each button joins the current line while it fits.
        val lines = mutableListOf<MutableList<Int>>()
        var lineWidth = 0
        for ((i, w) in natural.withIndex()) {
            if (lines.isEmpty() || lineWidth + gap + w > maxW) {
                lines += mutableListOf(i)
                lineWidth = w
            } else {
                lines.last() += i
                lineWidth += gap + w
            }
        }
        val widths = natural.toIntArray()
        for (line in lines) {
            val used = line.sumOf { natural[it] } + gap * (line.size - 1)
            val free = maxW - used
            if (free > 0) {
                val share = free / line.size
                val rest = free - share * line.size
                line.forEachIndexed { k, i -> widths[i] += share + if (k == line.lastIndex) rest else 0 }
            }
        }
        val placeables: List<Placeable> = measurables.mapIndexed { i, m ->
            m.measure(Constraints(minWidth = widths[i], maxWidth = widths[i]))
        }
        val heights = lines.map { line -> line.maxOf { placeables[it].height } }
        val total = heights.sum() + gap * (lines.size - 1)
        layout(maxW, total) {
            var y = 0
            lines.forEachIndexed { li, line ->
                var x = 0
                for (i in line) {
                    placeables[i].placeRelative(x, y)
                    x += widths[i] + gap
                }
                y += heights[li] + gap
            }
        }
    }
}

/** The questions `App.svelte` asks, with their texts. */
object Questions {
    /** Closing a note, tab or window with unsaved changes. */
    fun saveChanges(title: String) = ConfirmQuestion(
        id = "confirm-dialog",
        title = "Save the changes?",
        text = "$title has changes that are not saved.",
        keep = "Cancel",
        discard = "Discard",
        third = "Save",
    )

    /** Asking before a note is cleared. */
    fun clearNote() = ConfirmQuestion(
        id = "confirm-dialog",
        title = "Clear the note?",
        text = "Everything on the pages is removed. Undo brings it back.",
        keep = "Cancel",
        discard = "Clear",
    )

    /** Deleting a recovered unsaved note. */
    fun deleteUnsaved(title: String) = ConfirmQuestion(
        id = "confirm-dialog",
        title = "Delete the unsaved note?",
        text = "The unsaved version of $title will be gone for good.",
        keep = "Keep it",
        discard = "Delete",
    )

    /** The file of a note changed elsewhere: keep theirs, mine or both. */
    fun conflict(title: String) = ConfirmQuestion(
        id = "conflict-dialog",
        title = "$title was changed elsewhere",
        text = "Another window or program changed the file of this note. Which version do you want to keep?",
        keep = "The other version",
        discard = "This version",
        third = "Keep both",
    )

    /** A conflict dialog closed without choosing: changes are not saved until a version is chosen. */
    fun conflictClosed() = ConfirmQuestion(
        id = "confirm-dialog",
        title = "Not saved",
        text = "As long as you do not choose a version, changes to this note are not saved to its file.",
        keep = "Choose a version",
        discard = "Close the note",
    )

    /**
     * An unsaved note found from a previous visit: restore it, keep it for later, or delete it.
     * The web app shows this as a notice over the page; the texts are the same.
     */
    fun restoreUnsaved(title: String, whenText: String) = RestoreQuestion(
        title = "$title has unsaved changes from $whenText.",
    )
}

/** The offer to restore an unsaved note, the one question that has three non-destructive answers. */
data class RestoreQuestion(
    val title: String,
    val time: String = "",
)

/**
 * The restore-unsaved question: the text of the web's `recovery-offer` notice, with its three
 * buttons ("Delete", "Later", "Open"). The web shows it as a card over the page; as a
 * question dialog it waits for the answer instead of hiding in a corner. The test tags are
 * the web's: `recovery-delete`, `recovery-later`, `recovery-restore`.
 */
@Composable
fun RestoreUnsavedDialog(
    visible: Boolean,
    title: String,
    time: String,
    onDelete: () -> Unit,
    onLater: () -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    RnoteDialog(
        visible = visible,
        onDismiss = onLater,
        title = "Unsaved changes",
        alert = true,
        closeLabel = "Close",
        actions = {
            RnoteButton(text = "Delete", onClick = onDelete, kind = RnoteButtonKind.Danger, testTag = "recovery-delete", modifier = Modifier.weight(1f))
            RnoteButton(text = "Later", onClick = onLater, kind = RnoteButtonKind.Default, testTag = "recovery-later", modifier = Modifier.weight(1f))
            RnoteButton(text = "Open", onClick = onRestore, kind = RnoteButtonKind.Primary, testTag = "recovery-restore", modifier = Modifier.weight(1f))
        },
        modifier = modifier,
        testTag = "recovery-offer",
    ) {
        Text(
            text = if (time.isBlank()) title else "$title from $time.",
            style = RnoteType.dialogAlertText,
            color = colors.text,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().testTag("confirm-text"),
        )
    }
}
