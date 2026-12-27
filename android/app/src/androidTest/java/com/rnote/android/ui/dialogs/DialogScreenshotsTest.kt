package com.rnote.android.ui.dialogs

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.ui.theme.RnoteTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Pictures of the dialogs, light and dark, for comparing with the web app by eye. */
@RunWith(AndroidJUnit4::class)
class DialogScreenshotsTest {
    @get:Rule
    val rule = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun Bitmap.write(name: String) {
        File(context.getExternalFilesDir(null), name).outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun samplePage(w: Int = 400, h: Int = 560): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(0xFFFFFFFF.toInt())
        val paint = Paint().apply { color = 0xFF222222.toInt(); strokeWidth = 3f; style = Paint.Style.STROKE }
        canvas.drawLine(40f, 80f, w - 40f, 80f, paint)
        for (i in 0 until 6) canvas.drawLine(40f, 120f + i * 60f, w - 40f - i * 20f, 120f + i * 60f, paint)
        return bmp
    }

    private fun cap(name: String) {
        rule.waitForIdle()
        rule.onRoot().captureToImage().asAndroidBitmap().write(name)
    }

    @Test
    fun exportDialogLightAndDark() {
        var dark by mutableStateOf(false)
        var page by mutableStateOf(1)
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ExportDialog(
                        visible = true,
                        kind = ExportKind.Document,
                        title = "Sketchbook",
                        hasSelection = false,
                        preview = ExportPreview(page, 3, if (page == 1) samplePage(560, 720) else null, busy = page != 1),
                        status = ExportStatus.Idle,
                        onPreview = { _, _ -> },
                        onPage = { page = it },
                        onExport = { _, _, _ -> },
                        onCancelExport = {},
                        onClose = {},
                    )
                }
            }
        }
        cap("export-document-light.png")
        dark = true
        cap("export-document-dark.png")
    }

    @Test
    fun importPdfDialogLightAndDark() {
        var dark by mutableStateOf(false)
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ImportPdfDialog(
                        visible = true,
                        fileName = "lecture-notes.pdf",
                        openState = PdfOpenState.Ready(12),
                        password = PdfPasswordState(),
                        importState = PdfImportState.Idle,
                        onOpen = {},
                        onUnlock = {},
                        onImport = { _, _, _ -> },
                        onCancelImport = {},
                        onClose = {},
                    )
                }
            }
        }
        cap("import-pdf-light.png")
        dark = true
        cap("import-pdf-dark.png")
    }

    @Test
    fun confirmAndConflictLight() {
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ConfirmDialog(
                        visible = true,
                        question = Questions.saveChanges("First note"),
                        onKeep = {},
                        onDiscard = {},
                        onThird = {},
                        onDismiss = {},
                    )
                }
            }
        }
        cap("confirm-light.png")
    }

    @Test
    fun shortcutsLight() {
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) { ShortcutsDialog(visible = true, onClose = {}) }
            }
        }
        cap("shortcuts-light.png")
    }

    @Test
    fun aboutLight() {
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) { AboutDialog(visible = true, onClose = {}) }
            }
        }
        cap("about-light.png")
    }

    @Test
    fun editDocumentDocumentModeLight() {
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    var doc by mutableStateOf(DocConfig())
                    EditDocumentDialog(
                        visible = true,
                        mode = EditDocumentMode.Document,
                        document = doc,
                        onDocument = { doc = it },
                        onClose = {},
                    )
                }
            }
        }
        cap("document-settings-light.png")
    }
}
