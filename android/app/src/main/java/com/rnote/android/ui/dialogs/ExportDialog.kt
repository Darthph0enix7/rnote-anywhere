package com.rnote.android.ui.dialogs

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.components.RnoteMenuItemRow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.rnote.android.transfer.DocExportPrefs
import com.rnote.android.transfer.DocFormat
import com.rnote.android.transfer.PageFormat
import com.rnote.android.transfer.PageOrder
import com.rnote.android.transfer.PagesExportPrefs
import com.rnote.android.transfer.SelectionExportPrefs
import com.rnote.android.ui.components.RnoteButton
import com.rnote.android.ui.components.RnoteButtonKind
import com.rnote.android.ui.components.RnoteDialog
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType

/** What is exported: the whole note, its pages as files, or the selected strokes. */
enum class ExportKind { Document, Pages, Selection }

/** Where the exported files go: saved to a place the user picks, or shared to another app. */
enum class ExportTarget { Save, Share }

/** The options of one export, as the dialog shows them. */
data class ExportOptions(
    val withBackground: Boolean,
    val withPattern: Boolean,
    val optimizePrinting: Boolean,
    val format: String,
    val pageOrder: PageOrder = PageOrder.ROWS,
    val bitmapScale: Double = 1.8,
    val jpegQuality: Int = 85,
    val margin: Double = 12.0,
)

/** The state of an export: idle, running with its page count, failed with a message, or done. */
sealed interface ExportStatus {
    data object Idle : ExportStatus
    data class Running(val done: Int, val total: Int) : ExportStatus
    data class Failed(val message: String) : ExportStatus
    data object Done : ExportStatus
    data class DoneWithProblems(val problems: List<String>) : ExportStatus
}

/** The picture of one page of the live preview. */
data class ExportPreview(
    val page: Int,
    val count: Int,
    val picture: Bitmap?,
    val busy: Boolean = false,
    val error: String? = null,
)

/**
 * Exporting a note, its pages or the selection, after `web/src/ui/ExportDialog.svelte` and
 * desktop's export dialogs: the live preview beside the options when the dialog is wide
 * and above them when it is narrow; the options as rows in desktop order and wording with
 * Cancel and Export at the bottom. On Android the result goes to a file or to the share
 * menu, so the dialog offers both ways out, [ExportTarget.Save] and [ExportTarget.Share].
 *
 * [onPreview] is called whenever the options or the shown page change, so the caller can make
 * the picture of that page in its coroutine scope; [preview] holds the last one. [onExport]
 * runs the export and [status] shows its progress and outcome. Nothing here calls the engine.
 */
@Composable
fun ExportDialog(
    visible: Boolean,
    kind: ExportKind,
    title: String,
    hasSelection: Boolean,
    preview: ExportPreview,
    status: ExportStatus,
    onPreview: (ExportOptions, Int) -> Unit,
    onPage: (Int) -> Unit,
    onExport: (ExportOptions, String, ExportTarget) -> Unit,
    onCancelExport: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    initialOptions: ExportOptions = defaultExportOptions(kind),
    onOptionsChange: (ExportOptions) -> Unit = {},
) {
    val heading = when (kind) {
        ExportKind.Document -> "Export Document"
        ExportKind.Pages -> "Export Document Pages"
        ExportKind.Selection -> "Export Selection"
    }
    // Every opening starts fresh from its parameters: a dialog reused for another note (same
    // kind, other title, other initial options) must not show the old name, options or result.
    var options by remember(kind, title, initialOptions, visible) { mutableStateOf(initialOptions) }
    var stem by remember(kind, title, visible) { mutableStateOf(title.ifBlank { "Rnote" }) }
    var finished by remember(kind, title, visible) { mutableStateOf(false) }
    var error by remember(kind, title, visible) { mutableStateOf<String?>(null) }
    var problems by remember(kind, title, visible) { mutableStateOf(emptyList<String>()) }

    val running = status is ExportStatus.Running
    val formats = if (kind == ExportKind.Document) listOf("svg", "pdf", "xopp") else listOf("svg", "png", "jpeg")
    val bitmap = options.format == "png" || options.format == "jpeg"
    val canGo = (kind != ExportKind.Pages || stem.trim().isNotEmpty()) && (kind != ExportKind.Selection || hasSelection)

    // The options or the page changed: ask for a new preview. Only while the dialog is shown:
    // previews of a hidden dialog would draw page pictures nobody sees.
    val previewNow by rememberUpdatedState(preview)
    val onPreviewNow by rememberUpdatedState(onPreview)
    LaunchedEffect(kind, options, preview.page, visible) {
        if (visible) onPreviewNow(options, previewNow.page)
    }

    // The outcome of an export shows under the options.
    LaunchedEffect(status) {
        when (status) {
            is ExportStatus.Failed -> error = status.message
            is ExportStatus.Done -> {
                error = null
                problems = emptyList()
                finished = true
            }
            is ExportStatus.DoneWithProblems -> {
                error = null
                problems = status.problems
                finished = true
            }
            else -> Unit
        }
    }

    // The typed text of the number fields, kept here so a value typed and followed at once by
    // Export is not lost.
    var scaleText by remember(kind, title, visible) { mutableStateOf(fmt(options.bitmapScale)) }
    var qualityText by remember(kind, title, visible) { mutableStateOf(options.jpegQuality.toString()) }
    var marginText by remember(kind, title, visible) { mutableStateOf(options.margin.toInt().toString()) }
    var lastTarget by remember(kind, title, visible) { mutableStateOf(ExportTarget.Save) }

    fun change(next: ExportOptions) {
        options = next
        onOptionsChange(next)
        finished = false
        error = null
        problems = emptyList()
    }

    fun start(target: ExportTarget) {
        error = null
        finished = false
        problems = emptyList()
        lastTarget = target
        // The numbers typed in the fields count, even when Export is pressed before the field
        // is left (the web reads the field on change as well).
        val current = appliedNumbers(options, scaleText, qualityText, marginText)
        options = current
        onOptionsChange(current)
        onExport(current, stem.trim(), target)
    }


    RnoteDialog(
        visible = visible,
        onDismiss = {
            if (running) onCancelExport() else onClose()
        },
        title = heading,
        subtitle = title,
        wide = true,
        closeLabel = "Close",
        actions = {
            if (running) {
                RnoteButton(text = "Cancel", onClick = onCancelExport, kind = RnoteButtonKind.Pill, testTag = "export-cancel")
            } else {
                RnoteButton(text = "Cancel", onClick = onClose, kind = RnoteButtonKind.Pill)
            }
            RnoteButton(
                text = "Share",
                onClick = { start(ExportTarget.Share) },
                kind = RnoteButtonKind.Pill,
                enabled = canGo && !running,
                testTag = "export-share",
            )
            RnoteButton(
                text = "Export",
                onClick = { start(ExportTarget.Save) },
                kind = RnoteButtonKind.Suggested,
                enabled = canGo && !running,
                testTag = "export-go",
            )
        },
        modifier = modifier,
        testTag = "export-dialog",
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().testTag("export-layout")) {
            if (maxWidth >= 700.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(modifier = Modifier.weight(1.15f)) {
                        PreviewPane(
                            page = preview.page,
                            count = preview.count,
                            picture = preview.picture,
                            busy = preview.busy,
                            error = preview.error,
                            onPage = onPage,
                        )
                    }
                    Box(modifier = Modifier.weight(0.85f)) { ExportOptionsColumn(
                        kind = kind,
                        options = options,
                        running = running,
                        stem = stem,
                        onStem = { stem = it; finished = false; error = null; problems = emptyList() },
                        onChange = ::change,
                        status = status,
                        error = error,
                        finished = finished,
                        doneText = if (lastTarget == ExportTarget.Share) "Shared." else "Saved.",
                        problems = problems,
                        narrow = true,
                        scaleText = scaleText,
                        onScaleText = { scaleText = it },
                        qualityText = qualityText,
                        onQualityText = { qualityText = it },
                        marginText = marginText,
                        onMarginText = { marginText = it },
                    ) }
                }
            } else {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    PreviewPane(
                        page = preview.page,
                        count = preview.count,
                        picture = preview.picture,
                        busy = preview.busy,
                        error = preview.error,
                        onPage = onPage,
                        narrow = true,
                    )
                    ExportOptionsColumn(
                        kind = kind,
                        options = options,
                        running = running,
                        stem = stem,
                        onStem = { stem = it; finished = false; error = null; problems = emptyList() },
                        onChange = ::change,
                        status = status,
                        error = error,
                        finished = finished,
                        doneText = if (lastTarget == ExportTarget.Share) "Shared." else "Saved.",
                        problems = problems,
                        narrow = false,
                        scaleText = scaleText,
                        onScaleText = { scaleText = it },
                        qualityText = qualityText,
                        onQualityText = { qualityText = it },
                        marginText = marginText,
                        onMarginText = { marginText = it },
                    )
                }
            }
        }
    }
}

/** The defaults of each export kind, from `Transfer.kt`'s prefs. */
fun defaultExportOptions(kind: ExportKind): ExportOptions = when (kind) {
    ExportKind.Document -> DocExportPrefs().let {
        ExportOptions(it.withBackground, it.withPattern, it.optimizePrinting, it.format.id, it.order)
    }
    ExportKind.Pages -> PagesExportPrefs().let {
        ExportOptions(it.withBackground, it.withPattern, it.optimizePrinting, it.format.id, it.order, it.bitmapScale, it.jpegQuality)
    }
    ExportKind.Selection -> SelectionExportPrefs().let {
        ExportOptions(it.withBackground, it.withPattern, it.optimizePrinting, it.format.id, PageOrder.ROWS, it.bitmapScale, it.jpegQuality, it.margin)
    }
}

/** The export prefs for [ExportKind.Document] from the options shown. */
fun docPrefsOf(options: ExportOptions): DocExportPrefs = DocExportPrefs(
    withBackground = options.withBackground,
    withPattern = options.withPattern,
    optimizePrinting = options.optimizePrinting,
    format = DocFormat.entries.firstOrNull { it.id == options.format } ?: DocFormat.PDF,
    order = options.pageOrder,
)

/** The export prefs for [ExportKind.Pages]. */
fun pagesPrefsOf(options: ExportOptions): PagesExportPrefs = PagesExportPrefs(
    withBackground = options.withBackground,
    withPattern = options.withPattern,
    optimizePrinting = options.optimizePrinting,
    format = PageFormat.entries.firstOrNull { it.id == options.format } ?: PageFormat.SVG,
    order = options.pageOrder,
    bitmapScale = options.bitmapScale,
    jpegQuality = options.jpegQuality,
)

/** The export prefs for [ExportKind.Selection]. */
fun selectionPrefsOf(options: ExportOptions): SelectionExportPrefs = SelectionExportPrefs(
    withBackground = options.withBackground,
    withPattern = options.withPattern,
    optimizePrinting = options.optimizePrinting,
    format = PageFormat.entries.firstOrNull { it.id == options.format } ?: PageFormat.SVG,
    bitmapScale = options.bitmapScale,
    jpegQuality = options.jpegQuality,
    margin = options.margin,
)

private val DocFormat.id: String get() = when (this) {
    DocFormat.SVG -> "svg"
    DocFormat.PDF -> "pdf"
    DocFormat.XOPP -> "xopp"
}

private val PageFormat.id: String get() = when (this) {
    PageFormat.SVG -> "svg"
    PageFormat.PNG -> "png"
    PageFormat.JPEG -> "jpeg"
}

private val PageOrder.id: String get() = when (this) {
    PageOrder.ROWS -> "row_major"
    PageOrder.COLUMNS -> "column_major"
}

@Composable
private fun ExportOptionsColumn(
    kind: ExportKind,
    options: ExportOptions,
    running: Boolean,
    stem: String,
    onStem: (String) -> Unit,
    onChange: (ExportOptions) -> Unit,
    status: ExportStatus,
    error: String?,
    finished: Boolean,
    doneText: String = "Saved.",
    problems: List<String>,
    narrow: Boolean,
    scaleText: String = fmt(options.bitmapScale),
    onScaleText: (String) -> Unit = {},
    qualityText: String = options.jpegQuality.toString(),
    onQualityText: (String) -> Unit = {},
    marginText: String = options.margin.toInt().toString(),
    onMarginText: (String) -> Unit = {},
) {
    val numberScale = scaleText
    val numberQuality = qualityText
    val numberMargin = marginText
    val colors = LocalRnoteColors.current
    val bitmap = options.format == "png" || options.format == "jpeg"
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
        if (kind == ExportKind.Pages) {
            DialogGroup(title = "") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(text = "Page Files Naming:", style = RnoteType.rowTitle, color = colors.text)
                    Text(
                        text = "${stem.ifEmpty { "Rnote" }} - Page 01.${options.format}, ${stem.ifEmpty { "Rnote" }} - Page 02.${options.format}…",
                        style = RnoteType.hint.copy(fontFamily = FontFamily.Monospace),
                        color = colors.textDim,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("export-naming"),
                    )
                    DialogRowSeparator()
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(text = "Export Files Stem Name", style = RnoteType.rowTitle, color = colors.text, modifier = Modifier.weight(1f))
                        SmallField(
                            value = stem,
                            onValueChange = onStem,
                            onCommit = {},
                            width = 150,
                            contentDescription = "Export Files Stem Name",
                            testTag = "export-stem",
                        )
                    }
                }
            }
        }
        DialogGroup(title = "Export Preferences") {
            DialogRow(
                title = "With Background",
                subtitle = "Set whether the background should be exported",
                first = true,
                enabled = !running,
                control = {
                    RowSwitch(
                        checked = options.withBackground,
                        onCheckedChange = { onChange(options.copy(withBackground = it)) },
                        enabled = !running,
                        testTag = "export-background",
                    )
                },
            )
            DialogRow(
                title = "With Pattern",
                subtitle = "Set whether the background pattern should be exported",
                enabled = options.withBackground && !running,
                control = {
                    RowSwitch(
                        checked = options.withPattern,
                        onCheckedChange = { onChange(options.copy(withPattern = it)) },
                        enabled = options.withBackground && !running,
                        testTag = "export-pattern",
                    )
                },
            )
            DialogRow(
                title = "Optimize for Printing",
                subtitle = "Set whether the content should be optimized for printing",
                enabled = !running,
                control = {
                    RowSwitch(
                        checked = options.optimizePrinting,
                        onCheckedChange = { onChange(options.copy(optimizePrinting = it)) },
                        enabled = !running,
                        testTag = "export-printing",
                    )
                },
            )
            DialogRow(
                title = "Export Format",
                subtitle = if (kind == ExportKind.Document) "The export format" else "The export image format",
                enabled = !running,
                control = {
                    FormatChoice(
                        options = if (kind == ExportKind.Document) listOf("svg", "pdf", "xopp") else listOf("svg", "png", "jpeg"),
                        selected = options.format,
                        onSelect = { onChange(options.copy(format = it)) },
                        enabled = !running,
                        contentDescription = "Export Format",
                        testTag = "export-format",
                    )
                },
            )
            if (kind != ExportKind.Selection) {
                DialogRow(
                    title = "Page Order",
                    subtitle = "The page order when documents with layouts that expand in horizontal and vertical directions are cut into pages",
                    enabled = !running,
                    control = {
                        FormatChoice(
                            options = listOf("row_major", "column_major"),
                            selected = options.pageOrder.id,
                            onSelect = { id -> onChange(options.copy(pageOrder = PageOrder.entries.first { it.id == id })) },
                            enabled = !running,
                            contentDescription = "Page Order",
                            testTag = "export-order",
                        )
                    },
                )
            }
            if (kind != ExportKind.Document) {
                DialogRow(
                    title = "Bitmap Scale-Factor",
                    subtitle = "Set the bitmap scale factor in relation to the actual size on the document",
                    enabled = !running,
                    control = {
                        SmallField(
                            value = numberScale,
                            onValueChange = { onScaleText(it.filter { c -> c.isDigit() || c == '.' || c == ',' }.replace(',', '.')) },
                            onCommit = {
                                val n = numberScale.trim().toDoubleOrNull()
                                if (n != null) onChange(options.copy(bitmapScale = n.coerceIn(0.1, 10.0)))
                                onScaleText(fmt(if (n != null) n.coerceIn(0.1, 10.0) else options.bitmapScale))
                            },
                            enabled = bitmap && !running,
                            contentDescription = "Bitmap Scale-Factor",
                            testTag = "export-scale",
                        )
                    },
                )
                DialogRow(
                    title = "Jpeg Quality",
                    subtitle = "Set the quality of the Jpeg image (1 - 100)",
                    enabled = !running,
                    control = {
                        SmallField(
                            value = numberQuality,
                            onValueChange = { onQualityText(it.filter { c -> c.isDigit() }) },
                            onCommit = {
                                val n = numberQuality.trim().toIntOrNull()
                                if (n != null) onChange(options.copy(jpegQuality = n.coerceIn(1, 100)))
                                onQualityText((if (n != null) n.coerceIn(1, 100) else options.jpegQuality).toString())
                            },
                            enabled = options.format == "jpeg" && !running,
                            contentDescription = "Jpeg Quality",
                            testTag = "export-quality",
                        )
                    },
                )
            }
            if (kind == ExportKind.Selection) {
                DialogRow(
                    title = "Margin",
                    subtitle = "Set the margin around the selected area",
                    enabled = !running,
                    control = {
                        SmallField(
                            value = numberMargin,
                            onValueChange = { onMarginText(it.filter { c -> c.isDigit() }) },
                            onCommit = {
                                val n = numberMargin.trim().toDoubleOrNull()
                                if (n != null) onChange(options.copy(margin = n.coerceIn(0.0, 1000.0)))
                                onMarginText((if (n != null) n.coerceIn(0.0, 1000.0) else options.margin).toInt().toString())
                            },
                            enabled = !running,
                            contentDescription = "Margin",
                            testTag = "export-margin",
                        )
                    },
                )
            }
        }
        if (status is ExportStatus.Running) {
            DialogProgress(
                done = status.done,
                total = status.total,
                message = if (status.total > 0) "${status.done} of ${status.total} done" else "Exporting…",
                testTag = "export-progress",
            )
        }
        if (error != null) FormError(text = error, testTag = "export-error")
        if (finished) FormOk(text = doneText, testTag = "export-done")
        ProblemsCard(head = "Some things could not be exported:", problems = problems, testTag = "export-problems")
    }
}

private fun fmt(v: Double): String = if (v == v.toInt().toDouble()) v.toInt().toString() else v.toString()

/** The options with the numbers typed in the fields, clamped as the web does on change. */
internal fun appliedNumbers(options: ExportOptions, scaleText: String, qualityText: String, marginText: String): ExportOptions {
    val scale = scaleText.trim().toDoubleOrNull()?.coerceIn(0.1, 10.0)
    val quality = qualityText.trim().toIntOrNull()?.coerceIn(1, 100)
    val margin = marginText.trim().toDoubleOrNull()?.coerceIn(0.0, 1000.0)
    return options.copy(
        bitmapScale = scale ?: options.bitmapScale,
        jpegQuality = quality ?: options.jpegQuality,
        margin = margin ?: options.margin,
    )
}

/**
 * A dropdown for one option row: the closed field with a chevron, and the list opening in a
 * dialog of its own, as the web's select does. The chosen item is marked by a check.
 */
@Composable
private fun FormatChoice(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    enabled: Boolean,
    contentDescription: String,
    testTag: String,
    labels: Map<String, String> = emptyMap(),
) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(8.dp)
    var expanded by remember { mutableStateOf(false) }
    val label = labels[selected] ?: displayFormat(selected)
    Row(
        modifier = Modifier
            .height(RnoteDimens.tap)
            .widthIn(min = 132.dp, max = 200.dp)
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, if (expanded) colors.accent else colors.border, shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                role = Role.DropdownList,
                onClick = { expanded = true },
            )
            .semantics { this.contentDescription = "$contentDescription: $label" }
            .testTag(testTag)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(text = label, style = RnoteType.input, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        RnoteIcon(name = "chevronDown", size = 16.dp, tint = colors.text)
    }
    if (expanded) {
        Dialog(onDismissRequest = { expanded = false }) {
            Column(
                modifier = Modifier
                    .widthIn(min = 240.dp)
                    .clip(RoundedCornerShape(RnoteDimens.radiusPopover))
                    .background(colors.popoverBg)
                    .border(1.dp, colors.borderSoft, RoundedCornerShape(RnoteDimens.radiusPopover))
                    .padding(6.dp)
                    .testTag("$testTag-menu"),
            ) {
                options.forEach { id ->
                    val itemLabel = labels[id] ?: displayFormat(id)
                    RnoteMenuItemRow(
                        label = itemLabel,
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

private fun displayFormat(id: String): String = when (id) {
    "svg" -> "Svg"
    "pdf" -> "Pdf"
    "png" -> "Png"
    "jpeg" -> "Jpeg"
    "xopp" -> "Xopp"
    "row_major" -> "Horizontal First"
    "column_major" -> "Vertical First"
    else -> id
}

/**
 * The live preview inside the export dialog, after `PreviewPane.svelte`: a frame showing
 * the picture of the current page and, when there are several pages, the paging controls:
 * previous, a Page entry, the count, next. The page number is 1-based.
 */
@Composable
fun PreviewPane(
    page: Int,
    count: Int,
    picture: Bitmap?,
    onPage: (Int) -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    error: String? = null,
    narrow: Boolean = false,
) {
    val colors = LocalRnoteColors.current
    val frameHeight = if (narrow) 220.dp else 340.dp
    var entry by remember(page) { mutableStateOf(page.toString()) }
    var entryError by remember(page) { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth().testTag("export-preview"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(frameHeight)
                .heightIn(min = 160.dp)
                .clip(RoundedCornerShape(RnoteDimens.radiusCard))
                .background(colors.surface2)
                .border(1.dp, colors.borderSoft, RoundedCornerShape(RnoteDimens.radiusCard))
                .semantics { contentDescription = "Preview" }
                .testTag("export-preview-frame"),
            contentAlignment = Alignment.Center,
        ) {
            when {
                error != null -> Text(
                    text = error,
                    style = RnoteType.dialogSub,
                    color = colors.danger,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(12.dp).testTag("export-preview-error"),
                )
                picture != null -> Image(
                    bitmap = picture.asImageBitmap(),
                    contentDescription = "Page $page of $count",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp)
                        .testTag("export-preview-image"),
                )
                else -> Text(
                    text = if (busy) "Preparing the preview…" else "Nothing to show",
                    style = RnoteType.dialogSub,
                    color = colors.textDim,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(12.dp).testTag("export-preview-busy"),
                )
            }
        }
        if (count > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().testTag("export-preview-controls"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RnoteIconButton(
                    icon = "left",
                    contentDescription = "Previous page",
                    onClick = { onPage((page - 1).coerceAtLeast(1)) },
                    enabled = page > 1,
                    iconSize = 16.dp,
                    visualSize = 38.dp,
                    radius = RnoteDimens.radiusControl,
                    testTag = "export-preview-prev",
                )
                BasicTextField(
                    value = entry,
                    onValueChange = { text ->
                        entry = text.filter { it.isDigit() }.take(4)
                        val n = entry.toIntOrNull()
                        entryError = n == null || n < 1 || n > count
                        if (!entryError && n != null) onPage(n)
                    },
                    modifier = Modifier
                        .height(RnoteDimens.tap)
                        .width(72.dp)
                        .clip(RoundedCornerShape(RnoteDimens.radiusControl))
                        .background(colors.surface)
                        .border(1.dp, if (entryError) colors.danger else colors.border, RoundedCornerShape(RnoteDimens.radiusControl))
                        .semantics { contentDescription = "Page" }
                        .testTag("export-preview-page"),
                    singleLine = true,
                    textStyle = RnoteType.input.copy(color = colors.text, textAlign = TextAlign.Center),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            val n = entry.toIntOrNull()
                            if (n == null || n < 1 || n > count) {
                                entry = page.toString()
                                entryError = false
                            } else {
                                onPage(n)
                                entry = n.toString()
                            }
                        },
                    ),
                )
                Text(
                    text = count.toString(),
                    style = RnoteType.body,
                    color = colors.textDim,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(48.dp).testTag("export-preview-count"),
                )
                RnoteIconButton(
                    icon = "right",
                    contentDescription = "Next page",
                    onClick = { onPage((page + 1).coerceAtMost(count)) },
                    enabled = page < count,
                    iconSize = 16.dp,
                    visualSize = 38.dp,
                    radius = RnoteDimens.radiusControl,
                    testTag = "export-preview-next",
                )
            }
        }
    }
}