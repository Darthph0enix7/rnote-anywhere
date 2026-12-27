package com.rnote.android.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rnote.android.transfer.PdfImportPrefs
import com.rnote.android.transfer.PdfPages
import com.rnote.android.transfer.PdfSpacing
import com.rnote.android.ui.components.RnoteButton
import com.rnote.android.ui.components.RnoteButtonKind
import com.rnote.android.ui.components.RnoteDialog
import com.rnote.android.ui.components.RnoteTextField
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType

/** What opening the PDF so far gave: still opening, the page count, a password question, or an error. */
sealed interface PdfOpenState {
    data object Opening : PdfOpenState
    data class Ready(val pageCount: Int) : PdfOpenState
    data object NeedsPassword : PdfOpenState
    data class Failed(val message: String) : PdfOpenState
}

/** The password prompt's answer: the field is empty, a password was wrong, or unlocking is under way. */
data class PdfPasswordState(
    val wrong: Boolean = false,
    val unlocking: Boolean = false,
    val empty: Boolean = false,
    val error: String? = null,
)

/** The progress of the import: idle, running with page counts, failed, or done with problems. */
sealed interface PdfImportState {
    data object Idle : PdfImportState
    data class Running(val done: Int, val total: Int) : PdfImportState
    data class Failed(val message: String) : PdfImportState
    data class Done(val problems: List<String> = emptyList()) : PdfImportState
}

/**
 * Importing a PDF as pages, after `web/src/ui/ImportPdfDialog.svelte` and desktop's import
 * dialog: an Info card with the file name and page count, then the "Pdf Import Preferences"
 * group with Start Page, End Page, Adjust Document, Page Width (%), Page Spacing, Pages Type
 * (Vector | Bitmap) and Bitmap Scale-Factor. A protected PDF shows the "Encrypted PDF" alert
 * ("Enter the PDF password", Cancel and Unlock).
 *
 * [openState] is what [onOpen] (called once with no password when the dialog opens, and again
 * with the password typed) answered; [password] shows the prompt's own state. [importState]
 * is the progress of [onImport]. None of the file work happens here.
 */
@Composable
fun ImportPdfDialog(
    visible: Boolean,
    fileName: String,
    openState: PdfOpenState,
    password: PdfPasswordState,
    importState: PdfImportState,
    onOpen: (password: String?) -> Unit,
    onUnlock: (password: String) -> Unit,
    onImport: (PdfImportPrefs, first: Int, last: Int) -> Unit,
    onCancelImport: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    val opened = openState is PdfOpenState.Ready || openState is PdfOpenState.NeedsPassword
    // Every opening starts fresh: the state is keyed by the shown flag, so a new opening of the
    // same file resets the fields and asks for the open state again.
    var started by remember(fileName, visible) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(fileName, visible) {
        if (visible && !started && !opened) {
            started = true
            onOpen(null)
        }
    }

    val needsPassword = openState is PdfOpenState.NeedsPassword
    val pageCount = (openState as? PdfOpenState.Ready)?.pageCount ?: 0

    if (needsPassword) {
        var text by remember(fileName, visible) { mutableStateOf("") }
        RnoteDialog(
            visible = visible,
            onDismiss = onClose,
            title = "Encrypted PDF",
            subtitle = "is password protected",
            alert = true,
            closeLabel = "Close",
            actions = {
                RnoteButton(text = "Cancel", onClick = onClose, kind = RnoteButtonKind.Pill)
                RnoteButton(
                    text = if (password.unlocking) "Opening…" else "Unlock",
                    onClick = {
                        if (text.isEmpty()) onUnlock("") else onUnlock(text)
                    },
                    kind = RnoteButtonKind.Suggested,
                    enabled = !password.unlocking,
                    testTag = "pdf-unlock",
                )
            },
            modifier = modifier,
            testTag = "import-pdf-dialog",
        ) {
            DialogCardBox(modifier = Modifier.testTag("pdf-password-box")) {
                Text(text = "Enter the PDF password", style = RnoteType.rowTitle, color = colors.text)
                if (fileName.isNotEmpty()) Text(text = fileName, style = RnoteType.rowSubtitle, color = colors.textDim)
                RnoteTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    label = "Enter the PDF password",
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                    onDone = { onUnlock(text) },
                    testTag = "pdf-password",
                )
            }
            val message = password.error
                ?: if (password.wrong) "That password is not correct. Please try again." else null
            if (message != null) FormError(text = message, testTag = "pdf-password-error")
        }
        return
    }

    val importing = importState is PdfImportState.Running
    val problems = (importState as? PdfImportState.Done)?.problems ?: emptyList()
    val error = (importState as? PdfImportState.Failed)?.message
            ?: (openState as? PdfOpenState.Failed)?.message

    var startText by remember(fileName, visible) { mutableStateOf("1") }
    var endText by remember(fileName, visible) { mutableStateOf("") }
    val startPage = startText.toIntOrNull()?.coerceIn(1, pageCount.coerceAtLeast(1)) ?: 1
    val endPage = endText.toIntOrNull()?.coerceIn(1, pageCount.coerceAtLeast(1)) ?: pageCount
    var prefs by remember(fileName, visible) { mutableStateOf(PdfImportPrefs()) }

    // The end page starts as the last page once the count is known, and stays empty (the last
    // page) until the user types something: a value typed over it must not be put back.
    var endEdited by remember(fileName, visible) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(pageCount, visible) {
        if (visible && !endEdited && pageCount > 0) endText = pageCount.toString()
    }

    RnoteDialog(
        visible = visible,
        onDismiss = {
            if (importing) onCancelImport() else onClose()
        },
        title = "Import Pdf",
        subtitle = fileName,
        closeLabel = "Close",
        actions = {
            when {
                importing -> RnoteButton(text = "Cancel", onClick = onCancelImport, kind = RnoteButtonKind.Pill, testTag = "pdf-cancel")
                problems.isNotEmpty() || (importState is PdfImportState.Done) -> {
                    RnoteButton(text = "Cancel", onClick = onClose, kind = RnoteButtonKind.Pill)
                    RnoteButton(text = "Done", onClick = onClose, kind = RnoteButtonKind.Suggested, testTag = "pdf-close")
                }
                else -> {
                    RnoteButton(text = "Cancel", onClick = onClose, kind = RnoteButtonKind.Pill)
                    RnoteButton(
                        text = "Import",
                        onClick = { onImport(prefs, startPage, endPage) },
                        kind = RnoteButtonKind.Suggested,
                        enabled = openState is PdfOpenState.Ready && !importing && startPage <= endPage,
                        testTag = "pdf-import",
                    )
                }
            }
        },
        modifier = modifier,
        testTag = "import-pdf-dialog",
    ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (openState is PdfOpenState.Opening) MutedText(text = "Opening $fileName…", testTag = "pdf-opening")
        if (error != null) NoticeCard(text = error, testTag = "pdf-open-error")
        if (openState is PdfOpenState.Ready) {
            DialogCardBox(modifier = Modifier.testTag("pdf-info")) {
                Text(
                    text = "Info",
                    style = RnoteType.sectionTitle,
                    color = colors.text,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
                InfoLine("File name") { Text(text = fileName, style = RnoteType.body, color = colors.text) }
                InfoLine("Pages") {
                    Text(
                        text = pageCount.toString(),
                        style = RnoteType.body,
                        color = colors.text,
                        modifier = Modifier.testTag("pdf-pages"),
                    )
                }
            }
        }
        DialogGroup(title = "Pdf Import Preferences") {
            DialogRow(
                title = "Start Page",
                first = true,
                enabled = !importing,
                control = {
                    SimpleNumberField(
                        value = startText,
                        onValueChange = { startText = it },
                        onCommit = {
                            val n = startText.trim().toIntOrNull()
                            val clamped = n?.coerceIn(1, pageCount.coerceAtLeast(1)) ?: 1
                            startText = clamped.toString()
                            if ((endText.toIntOrNull() ?: pageCount) < clamped) endText = clamped.toString()
                        },
                        enabled = !importing,
                        label = "Start Page",
                        testTag = "pdf-start",
                    )
                },
            )
            DialogRow(
                title = "End Page",
                enabled = !importing,
                control = {
                    SimpleNumberField(
                        value = endText,
                        onValueChange = { endText = it; endEdited = true },
                        onCommit = {
                            val n = endText.trim().toIntOrNull()
                            val clamped = n?.coerceIn(1, pageCount.coerceAtLeast(1)) ?: pageCount
                            endText = clamped.toString()
                            if ((startText.toIntOrNull() ?: 1) > clamped) startText = clamped.toString()
                        },
                        enabled = !importing,
                        label = "End Page",
                        testTag = "pdf-end",
                    )
                },
            )
            DialogRow(
                title = "Adjust Document",
                subtitle = "Whether the document layout should be adjusted to the Pdf",
                enabled = !importing,
                control = {
                    RowSwitch(
                        checked = prefs.adjustDocument,
                        onCheckedChange = { prefs = prefs.copy(adjustDocument = it) },
                        enabled = !importing,
                        testTag = "pdf-adjust",
                    )
                },
            )
            DialogRow(
                title = "Page Width (%)",
                subtitle = "Set the width of imported Pdf's in percentage to the format width",
                enabled = !prefs.adjustDocument && !importing,
                control = {
                    BusyNumberField(
                        valueText = prefs.widthPercent.toInt().toString(),
                        onValue = { text ->
                            val n = text.toIntOrNull() ?: return@BusyNumberField
                            prefs = prefs.copy(widthPercent = n.coerceIn(1, 100).toDouble())
                        },
                        onCommit = { text ->
                            val n = text.trim().toIntOrNull()
                            prefs = prefs.copy(widthPercent = (n ?: 50).coerceIn(1, 100).toDouble())
                        },
                        enabled = !prefs.adjustDocument && !importing,
                        label = "Page Width (%)",
                        testTag = "pdf-width",
                    )
                },
            )
            DialogRow(
                title = "Page Spacing",
                subtitle = "How Pdf pages are spaced",
                enabled = !importing,
                control = {
                    ChoiceField(
                        options = listOf("continuous", "one_per_document_page"),
                        labels = mapOf("continuous" to "Continuous", "one_per_document_page" to "One per Document Page"),
                        selected = spacingId(prefs.spacing),
                        onSelect = { id ->
                            prefs = prefs.copy(spacing = if (id == "one_per_document_page") PdfSpacing.ONE_PER_PAGE else PdfSpacing.CONTINUOUS)
                        },
                        enabled = !importing,
                        label = "Page Spacing",
                        testTag = "pdf-spacing",
                    )
                },
            )
            DialogRow(
                title = "Pages Type",
                subtitle = "Set whether Pdf's should be imported as vector or bitmap images",
                enabled = !importing,
                control = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RnoteButton(
                            text = "Vector",
                            onClick = { prefs = prefs.copy(pages = PdfPages.VECTOR) },
                            kind = if (prefs.pages == PdfPages.VECTOR) RnoteButtonKind.Suggested else RnoteButtonKind.Pill,
                            enabled = !importing,
                            testTag = "pdf-type-vector",
                        )
                        RnoteButton(
                            text = "Bitmap",
                            onClick = { prefs = prefs.copy(pages = PdfPages.BITMAP) },
                            kind = if (prefs.pages == PdfPages.BITMAP) RnoteButtonKind.Suggested else RnoteButtonKind.Pill,
                            enabled = !importing,
                            testTag = "pdf-type-bitmap",
                        )
                    }
                },
            )
            DialogRow(
                title = "Bitmap Scale-Factor",
                subtitle = "Set the bitmap scale factor in relation to the actual size on the document",
                enabled = prefs.pages == PdfPages.BITMAP && !importing,
                control = {
                    BusyNumberField(
                        valueText = fmt(prefs.bitmapScale),
                        onValue = { text ->
                            val n = text.toDoubleOrNull() ?: return@BusyNumberField
                            prefs = prefs.copy(bitmapScale = n.coerceIn(0.1, 10.0))
                        },
                        onCommit = { text ->
                            val n = text.trim().toDoubleOrNull()
                            prefs = prefs.copy(bitmapScale = (n ?: 1.8).coerceIn(0.1, 10.0))
                        },
                        enabled = prefs.pages == PdfPages.BITMAP && !importing,
                        label = "Bitmap Scale-Factor",
                        testTag = "pdf-scale",
                    )
                },
            )
        }
        if (importState is PdfImportState.Running) {
            DialogProgress(
                done = importState.done,
                total = importState.total,
                message = if (importState.total > 0) "${importState.done} of ${importState.total} pages" else "Importing…",
                testTag = "pdf-progress",
            )
        }
        if (importState is PdfImportState.Failed) FormError(text = importState.message, testTag = "pdf-error")
        ProblemsCard(head = "Some pages could not be imported:", problems = problems, testTag = "pdf-problems")
        }
    }
}

@Composable
private fun InfoLine(label: String, value: @Composable () -> Unit) {
    val colors = LocalRnoteColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(text = label, style = RnoteType.body, color = colors.textDim, modifier = Modifier.weight(0.35f))
        androidx.compose.foundation.layout.Box(modifier = Modifier.weight(0.65f)) { value() }
    }
}

private fun spacingId(spacing: PdfSpacing): String = when (spacing) {
    PdfSpacing.CONTINUOUS -> "continuous"
    PdfSpacing.ONE_PER_PAGE -> "one_per_document_page"
}

private fun fmt(v: Double): String = if (v == v.toInt().toDouble()) v.toInt().toString() else v.toString()

@Composable
private fun SimpleNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    onCommit: () -> Unit,
    enabled: Boolean,
    label: String,
    testTag: String,
) {
    SmallField(
        value = value,
        onValueChange = { onValueChange(it.filter { c -> c.isDigit() }) },
        onCommit = onCommit,
        enabled = enabled,
        contentDescription = label,
        testTag = testTag,
    )
}

/** A field that shows the value of the prefs and writes every typed number into them. */
@Composable
private fun BusyNumberField(
    valueText: String,
    onValue: (String) -> Unit,
    onCommit: (String) -> Unit,
    enabled: Boolean,
    label: String,
    testTag: String,
) {
    var text by remember(valueText) { mutableStateOf(valueText) }
    SmallField(
        value = text,
        onValueChange = { next ->
            text = next.filter { c -> c.isDigit() || c == '.' }
            onValue(text)
        },
        onCommit = {
            onCommit(text)
            text = valueText
        },
        enabled = enabled,
        contentDescription = label,
        testTag = testTag,
    )
}

@Composable
private fun ChoiceField(
    options: List<String>,
    labels: Map<String, String>,
    selected: String,
    onSelect: (String) -> Unit,
    enabled: Boolean,
    label: String,
    testTag: String,
) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(8.dp)
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .height(RnoteDimens.tap)
            .widthIn(min = 132.dp, max = 200.dp)
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, if (expanded) colors.accent else colors.border, shape)
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClick = { expanded = true },
            )
            .semantics { contentDescription = "$label: ${labels[selected] ?: selected}" }
            .testTag(testTag)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = labels[selected] ?: selected,
            style = RnoteType.input,
            color = colors.text,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        androidx.compose.material3.Icon(
            imageVector = com.rnote.android.ui.icons.RnoteIcons.vector("chevronDown"),
            contentDescription = null,
            tint = colors.text,
            modifier = Modifier.size(16.dp),
        )
    }
    if (expanded) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { expanded = false }) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(RnoteDimens.radiusPopover))
                    .background(colors.popoverBg)
                    .border(1.dp, colors.borderSoft, RoundedCornerShape(RnoteDimens.radiusPopover))
                    .padding(6.dp),
            ) {
                options.forEach { id ->
                    com.rnote.android.ui.components.RnoteMenuItemRow(
                        label = labels[id] ?: id,
                        onClick = {
                            expanded = false
                            onSelect(id)
                        },
                        checked = id == selected,
                        testTag = "$testTag-$id",
                    )
                }
            }
        }
    }
}