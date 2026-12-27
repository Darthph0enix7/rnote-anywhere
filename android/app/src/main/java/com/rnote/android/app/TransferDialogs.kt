package com.rnote.android.app

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.rnote.android.transfer.DocExportPrefs
import com.rnote.android.transfer.DocFormat
import com.rnote.android.transfer.ExportResult
import com.rnote.android.transfer.ExportedFile
import com.rnote.android.transfer.PageFormat
import com.rnote.android.transfer.PagesExportPrefs
import com.rnote.android.transfer.PdfImportPrefs
import com.rnote.android.transfer.SelectionExportPrefs
import com.rnote.android.transfer.Transfer
import com.rnote.android.transfer.TransferException
import com.rnote.android.transfer.prefsJson
import com.rnote.android.transfer.shareIntent
import com.rnote.android.ui.dialogs.ExportDialog
import com.rnote.android.ui.dialogs.ExportKind
import com.rnote.android.ui.dialogs.ExportOptions
import com.rnote.android.ui.dialogs.ExportPreview
import com.rnote.android.ui.dialogs.ExportStatus
import com.rnote.android.ui.dialogs.ExportTarget
import com.rnote.android.ui.dialogs.ImportPdfDialog
import com.rnote.android.ui.dialogs.ImportXoppDialog
import com.rnote.android.ui.dialogs.PdfImportState
import com.rnote.android.ui.dialogs.PdfOpenState
import com.rnote.android.ui.dialogs.PdfPasswordState
import com.rnote.android.ui.dialogs.docPrefsOf
import com.rnote.android.ui.dialogs.pagesPrefsOf
import com.rnote.android.ui.dialogs.selectionPrefsOf
import com.rnote.android.ui.settingspage.DocumentConfigEditor
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// The dialogs for import and export, connected with the work they show.

/** The longer side of a preview, in pixels. */
private const val PREVIEW_SIZE = 1400.0
private const val PREVIEW_PAUSE_MS = 250L

private fun textOf(e: Exception) = e.message?.takeIf { it.isNotBlank() } ?: "Please try again."
private fun <T> idOf(serializer: KSerializer<T>, value: T) = prefsJson.encodeToJsonElement(serializer, value).jsonPrimitive.content
private fun <T> stored(serializer: KSerializer<T>, value: T): JsonObject = prefsJson.encodeToJsonElement(serializer, value).jsonObject

/** A name that can be used for a file everywhere. */
internal fun fileNameOf(title: String) = title.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifEmpty { "Rnote" }

private fun optionsOf(settings: AppSettings, kind: ExportKind): ExportOptions = when (kind) {
    ExportKind.Document -> settings.docExportPrefs.let {
        ExportOptions(it.withBackground, it.withPattern, it.optimizePrinting, idOf(DocFormat.serializer(), it.format), it.order)
    }
    ExportKind.Pages -> settings.pagesExportPrefs.let {
        ExportOptions(it.withBackground, it.withPattern, it.optimizePrinting, idOf(PageFormat.serializer(), it.format), it.order, it.bitmapScale, it.jpegQuality)
    }
    ExportKind.Selection -> settings.selectionExportPrefs.let {
        ExportOptions(
            it.withBackground, it.withPattern, it.optimizePrinting, idOf(PageFormat.serializer(), it.format),
            bitmapScale = it.bitmapScale, jpegQuality = it.jpegQuality, margin = it.margin,
        )
    }
}

private fun AppSettings.with(kind: ExportKind, options: ExportOptions): AppSettings = when (kind) {
    ExportKind.Document -> copy(docExport = stored(DocExportPrefs.serializer(), docPrefsOf(options)))
    ExportKind.Pages -> copy(pagesExport = stored(PagesExportPrefs.serializer(), pagesPrefsOf(options)))
    ExportKind.Selection -> copy(selectionExport = stored(SelectionExportPrefs.serializer(), selectionPrefsOf(options)))
}

/** Lets the user choose a file, or a folder for several files. Returns false if they changed their mind. */
internal suspend fun AppModel.saveExport(context: Context, name: String, files: List<ExportedFile>): Boolean {
    files.singleOrNull()?.let {
        this.files.write(pickers.create("$name.${it.extension}", it.mimeType) ?: return false, it.bytes)
        return true
    }
    val tree = pickers.folder() ?: return false
    val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    val digits = files.size.toString().length
    files.forEachIndexed { i, file ->
        val number = (i + 1).toString().padStart(digits, '0')
        val uri: Uri = withContext(Dispatchers.IO) {
            DocumentsContract.createDocument(context.contentResolver, folder, file.mimeType, "$name - page $number.${file.extension}")
        } ?: throw IOException("A file could not be created in this folder.")
        this.files.write(uri, file.bytes)
    }
    return true
}

@Composable
internal fun ExportLayer(model: AppModel, open: AppDialog.Export, visible: Boolean) {
    val context = LocalContext.current
    val editor = open.note.editor
    val transfer = remember(open) { Transfer(editor) }
    val initial = remember(open) { optionsOf(model.settings.state.value, open.kind) }
    var preview by remember(open) { mutableStateOf(ExportPreview(1, 1, null, busy = true)) }
    var status by remember(open) { mutableStateOf<ExportStatus>(ExportStatus.Idle) }
    var job by remember(open) { mutableStateOf<Job?>(null) }
    val wanted = remember(open) { MutableStateFlow<Pair<ExportOptions, Int>?>(null) }

    LaunchedEffect(open) {
        // Owned by this coroutine, so that it is never closed while it is used
        var pages: Transfer.PagePreview? = null
        try {
            val page = DocumentConfigEditor(Json.parseToJsonElement(editor.documentConfig).jsonObject)
            val scale = (PREVIEW_SIZE / maxOf(page.width, page.height, 1.0)).coerceAtMost(2.0)
            wanted.filterNotNull().collectLatest { (options, number) ->
                preview = preview.copy(busy = true)
                // Several quick changes make one preview
                if (preview.picture != null) delay(PREVIEW_PAUSE_MS)
                try {
                    if (open.kind == ExportKind.Selection) {
                        val file = transfer.exportSelection(selectionPrefsOf(options).copy(format = PageFormat.PNG, bitmapScale = 1.0)).files.single().bytes
                        val picture = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(file, 0, file.size) }
                        preview = ExportPreview(1, 1, picture)
                    } else {
                        val source = pages ?: transfer.openPreview().also { pages = it }
                        val (count, picture) = source.page(pagesPrefsOf(options).copy(bitmapScale = scale), number - 1)
                        preview = ExportPreview(number.coerceIn(1, count.coerceAtLeast(1)), count, picture)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    preview = preview.copy(picture = null, busy = false, error = textOf(e))
                }
            }
        } finally {
            pages?.close()
        }
    }
    DisposableEffect(open) { onDispose { job?.cancel() } }

    ExportDialog(
        visible = visible,
        kind = open.kind,
        title = open.note.title,
        hasSelection = editor.state.value.selected > 0,
        preview = preview,
        status = status,
        onPreview = { options, page -> wanted.value = options to page },
        onPage = { preview = preview.copy(page = it.coerceIn(1, preview.count.coerceAtLeast(1))) },
        onExport = { options, name, target ->
            status = ExportStatus.Running(0, 0)
            job = model.scope.launch {
                status = try {
                    val result: ExportResult = when (open.kind) {
                        ExportKind.Document -> transfer.exportDocument(open.note.title, docPrefsOf(options))
                        ExportKind.Pages -> transfer.exportPages(pagesPrefsOf(options)) { done, total -> status = ExportStatus.Running(done, total) }
                        ExportKind.Selection -> transfer.exportSelection(selectionPrefsOf(options))
                    }
                    val done = if (target == ExportTarget.Share) {
                        context.startActivity(shareIntent(context, fileNameOf(name), result.files))
                        true
                    } else model.saveExport(context, fileNameOf(name), result.files)
                    if (!done) ExportStatus.Idle
                    else if (result.problems.isEmpty()) ExportStatus.Done else ExportStatus.DoneWithProblems(result.problems)
                } catch (e: CancellationException) {
                    status = ExportStatus.Idle
                    throw e
                } catch (e: Exception) {
                    ExportStatus.Failed(textOf(e))
                }
            }
        },
        onCancelExport = { job?.cancel() },
        onClose = { model.dialog = null },
        initialOptions = initial,
        onOptionsChange = { options -> model.settings.update { it.with(open.kind, options) } },
    )
}

@Composable
internal fun ImportPdfLayer(model: AppModel, open: AppDialog.ImportPdf, visible: Boolean) {
    val transfer = remember(open) { Transfer(open.note.editor) }
    val initial = remember(open) { model.settings.state.value.pdfImportPrefs }
    var source by remember(open) { mutableStateOf<Transfer.PdfSource?>(null) }
    var state by remember(open) { mutableStateOf<PdfOpenState>(PdfOpenState.Opening) }
    var password by remember(open) { mutableStateOf(PdfPasswordState()) }
    var progress by remember(open) { mutableStateOf<PdfImportState>(PdfImportState.Idle) }
    var job by remember(open) { mutableStateOf<Job?>(null) }

    DisposableEffect(open) {
        onDispose {
            val (work, pdf) = job to source
            model.scope.launch {
                // Not closed while a page is read from it
                work?.cancelAndJoin()
                pdf?.close()
            }
        }
    }

    fun open(typed: String?) {
        if (typed != null) password = PdfPasswordState(unlocking = true)
        job = model.scope.launch {
            try {
                val pdf = transfer.openPdf(open.bytes, typed)
                source = pdf
                state = PdfOpenState.Ready(pdf.pageCount)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val code = (e as? TransferException)?.code
                val locked = code == TransferException.Code.PASSWORD_NEEDED || code == TransferException.Code.PASSWORD_WRONG
                password = PdfPasswordState(wrong = locked && typed != null)
                state = if (locked) PdfOpenState.NeedsPassword else PdfOpenState.Failed(textOf(e))
            }
        }
    }

    ImportPdfDialog(
        visible = visible,
        fileName = open.name,
        openState = state,
        password = password,
        importState = progress,
        onOpen = ::open,
        onUnlock = ::open,
        onImport = { prefs, first, last ->
            val pdf = source
            if (pdf != null) {
                model.settings.update { it.copy(pdfImport = stored(PdfImportPrefs.serializer(), prefs)) }
                progress = PdfImportState.Running(0, last - first + 1)
                job = model.scope.launch {
                    progress = try {
                        val problems = pdf.insert(prefs, first, last) { done, total -> progress = PdfImportState.Running(done, total) }
                        if (problems.isEmpty() && model.dialog === open) model.dialog = null
                        PdfImportState.Done(problems)
                    } catch (e: CancellationException) {
                        progress = PdfImportState.Idle
                        throw e
                    } catch (e: Exception) {
                        PdfImportState.Failed(textOf(e))
                    }
                }
            }
        },
        onCancelImport = { job?.cancel() },
        onClose = { model.dialog = null },
        initialPrefs = initial,
    )
}

@Composable
internal fun ImportXoppLayer(model: AppModel, open: AppDialog.ImportXopp, visible: Boolean) {
    var running by remember(open) { mutableStateOf(false) }
    var error by remember(open) { mutableStateOf<String?>(null) }
    ImportXoppDialog(
        visible = visible,
        fileName = open.name,
        running = running,
        error = error,
        onImport = { dpi ->
            running = true
            error = null
            model.scope.launch {
                try {
                    val (document, problems) = Transfer.readXopp(open.bytes, dpi.toDouble())
                    model.notes.showConverted(open.note, document, open.name.replace(Regex("\\.xopp$", RegexOption.IGNORE_CASE), ""))
                    if (problems.isNotEmpty()) model.toast("Not everything could be imported. ${problems.joinToString(" ")}", error = true)
                    if (model.dialog === open) model.dialog = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = textOf(e)
                } finally {
                    running = false
                }
            }
        },
        onClose = { model.dialog = null },
    )
}
