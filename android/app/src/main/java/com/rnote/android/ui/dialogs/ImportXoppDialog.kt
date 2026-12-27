package com.rnote.android.ui.dialogs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.rnote.android.ui.components.RnoteButton
import com.rnote.android.ui.components.RnoteButtonKind
import com.rnote.android.ui.components.RnoteDialog
import com.rnote.android.ui.components.RnoteTextField
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction

/** The DPI a new Xournal++ import starts with (`web/src/ui/transfer-ui.ts`). */
const val XOPP_IMPORT_DPI = 96

/**
 * Importing a Xournal++ file, after `web/src/ui/ImportXoppDialog.svelte` and desktop's
 * import dialog: a group "Xournal++ File Import Preferences" with the DPI row. It replaces
 * the note, so the caller offers it in a fresh tab. [onImport] gets the DPI typed; the
 * dialog closes itself through [onClose] once the caller says it is [done].
 */
@Composable
fun ImportXoppDialog(
    visible: Boolean,
    fileName: String,
    running: Boolean,
    error: String?,
    onImport: (dpi: Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    initialDpi: Int = XOPP_IMPORT_DPI,
) {
    var text by remember(fileName, visible) { mutableStateOf(initialDpi.toString()) }
    val dpi = text.trim().toIntOrNull()?.coerceIn(1, 10000) ?: initialDpi

    RnoteDialog(
        visible = visible,
        onDismiss = { if (!running) onClose() },
        title = "Import Xournal++ File",
        subtitle = fileName,
        closeLabel = "Close",
        actions = {
            RnoteButton(text = "Cancel", onClick = onClose, kind = RnoteButtonKind.Pill, enabled = !running)
            RnoteButton(
                text = if (running) "Importing…" else "Import",
                onClick = { onImport(dpi) },
                kind = RnoteButtonKind.Suggested,
                enabled = !running,
                testTag = "xopp-import",
            )
        },
        modifier = modifier,
        testTag = "import-xopp-dialog",
    ) {
        DialogGroup(title = "Xournal++ File Import Preferences") {
            DialogRow(
                title = "DPI",
                subtitle = "Set the preferred DPI for the Xournal++ file",
                first = true,
                enabled = !running,
                control = {
                    SmallField(
                        value = text,
                        onValueChange = { text = it.filter { c -> c.isDigit() }.take(5) },
                        onCommit = {
                            val n = text.trim().toIntOrNull()
                            text = (n ?: initialDpi).coerceIn(1, 10000).toString()
                        },
                        enabled = !running,
                        contentDescription = "DPI",
                        testTag = "xopp-dpi",
                    )
                },
            )
        }
        if (error != null) FormError(text = error, testTag = "xopp-error")
    }
}