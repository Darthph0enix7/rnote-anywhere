package com.rnote.android.ui.notebooks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.PopupPlacement
import com.rnote.android.ui.components.RnoteAnchor
import com.rnote.android.ui.components.RnoteButton
import com.rnote.android.ui.components.RnoteButtonKind
import com.rnote.android.ui.components.RnotePopup
import com.rnote.android.ui.components.RnoteTextField
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteShadows
import com.rnote.android.ui.theme.rnoteShadow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip

/** The card of a popover: rounded 15 dp, popover colour, a ring and shadow-1 (`.pop-in` of app.css). */
@Composable
internal fun Modifier.clipPopover(): Modifier {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(RnoteDimens.radiusPopover)
    return this
        .rnoteShadow(RnoteDimens.radiusPopover, RnoteShadows.Shadow1, ring = colors.borderSoft)
        .clip(shape)
        .background(colors.popoverBg)
        .border(RnoteDimens.hairline, colors.borderSoft, shape)
}

/**
 * The small pop-up with one name field, after `InlineName.svelte`: placed at the row or the
 * folder button that asked for it, like the desktop's inline rename and new folder
 * popovers. It is not a dialog with a dark backdrop; the list stays visible around it.
 * The field opens focused with its keyboard; the row name is selected without the
 * extension, so the extension stays when typing a new name. Enter confirms.
 */
@Composable
fun InlineNamePopup(
    inline: NotebooksInline,
    anchor: RnoteAnchor?,
    windowSize: IntSize,
    onValue: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    busy: Boolean = false,
) {
    if (anchor == null || !anchor.placed) return
    val colors = LocalRnoteColors.current
    val renaming = inline.renaming
    val title = if (renaming) "Rename" else "New Folder"
    val label = if (renaming) "New name" else "Folder Name"
    val confirmLabel = if (renaming) "Rename" else "Create"
    val inputTag = if (renaming) "rename-input" else "new-folder-name"
    val confirmTag = if (renaming) "rename-apply" else "new-folder-create"
    val hint = inline.entry?.let {
        if (it.kind == NotebooksEntryKind.Folder) "A folder in this folder." else "The name keeps its extension."
    }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var field by remember(inline.entry?.name, inline.renaming) {
        val initial = inline.value
        val select = if (renaming) {
            val name = inline.entry?.name ?: initial
            splitExtension(name).first.length
        } else {
            0
        }
        mutableStateOf(TextFieldValue(initial, TextRange(0, select.coerceAtMost(initial.length))))
    }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
    RnotePopup(
        anchor = anchor,
        windowSize = windowSize,
        placement = PopupPlacement.BelowStart,
        onDismissRequest = onCancel,
        width = 268.dp,
        gap = 4.dp,
        testTag = "inline-name",
        focusable = true,
    ) { metrics ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = with(androidx.compose.ui.platform.LocalDensity.current) { metrics.maxHeight.toDp() })
                .clipPopover()
                .verticalScroll(rememberScrollState())
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)
                .testTag("inline-name-pop"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                color = colors.text,
                style = TextStyle(fontSize = 15.2.sp, fontWeight = FontWeight.Bold),
            )
            if (hint != null) {
                Text(text = hint, color = colors.textDim, style = TextStyle(fontSize = 12.48.sp))
            }
            Text(text = label, color = colors.textDim, style = TextStyle(fontSize = 12.8.sp))
            LocalField(
                value = field,
                onValueChange = { next ->
                    field = next
                    onValue(next.text)
                },
                onDone = onConfirm,
                testTag = inputTag,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            if (inline.error.isNotEmpty()) {
                Text(
                    text = inline.error,
                    color = colors.danger,
                    style = TextStyle(fontSize = 13.44.sp),
                    modifier = Modifier.testTag("inline-name-error"),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
            ) {
                RnoteButton(
                    text = "Cancel",
                    onClick = onCancel,
                    kind = RnoteButtonKind.Pill,
                    testTag = "inline-name-cancel",
                )
                RnoteButton(
                    text = confirmLabel,
                    onClick = onConfirm,
                    kind = RnoteButtonKind.Suggested,
                    enabled = !busy,
                    testTag = confirmTag,
                )
            }
        }
    }
}

/**
 * The one text field of the inline pop-up: `.input` of app.css, 48 dp tall, a hairline border
 * that turns accent on focus. It takes a [TextFieldValue] so the initial selection (the name
 * without its extension) stays until the user types, unlike the shared String field.
 */
@Composable
private fun LocalField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onDone: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(fontSize = 14.08.sp, color = colors.text),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier
            .heightIn(min = RnoteDimens.tap)
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, if (focused) colors.accent else colors.border, shape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .onFocusChanged { focused = it.isFocused }
            .testTag(testTag),
    )
}
