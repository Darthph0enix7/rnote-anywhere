package com.rnote.android.ui.dialogs

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.ui.theme.RnoteTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * More pictures for comparing with the web: every export kind with an open dropdown, the
 * import PDF dialog, both colour dialog pages, the conflict question and the shortcuts, in
 * light and dark, on a tablet and 360 dp wide. Popups are not in captureToImage, so the
 * pictures with them come from the screen (uiAutomation.takeScreenshot).
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotsMoreTest {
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

    /** The screen, popups included (captureToImage leaves them out). */
    private fun screen(name: String) {
        rule.waitForIdle()
        val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        bmp.write(name)
    }

    private fun cap(name: String) {
        rule.waitForIdle()
        rule.onRoot().captureToImage().asAndroidBitmap().write(name)
    }

    @androidx.compose.runtime.Composable
    private fun narrow(dark: Boolean, content: @androidx.compose.runtime.Composable () -> Unit) {
        RnoteTheme(darkTheme = dark, reducedMotion = true) {
            Box(modifier = Modifier.width(360.dp).fillMaxSize()) { content() }
        }
    }

    @Test
    fun exportKindsTabletLightDark() {
        var dark by mutableStateOf(false)
        var kind by mutableStateOf(ExportKind.Document)
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ExportDialog(
                        visible = true,
                        kind = kind,
                        title = "Sketchbook",
                        hasSelection = true,
                        preview = ExportPreview(1, 3, samplePage(560, 720)),
                        status = ExportStatus.Idle,
                        onPreview = { _, _ -> },
                        onPage = {},
                        onExport = { _, _, _ -> },
                        onCancelExport = {},
                        onClose = {},
                    )
                }
            }
        }
        for (k in listOf(ExportKind.Document, ExportKind.Pages, ExportKind.Selection)) {
            kind = k
            for (d in listOf(false, true)) {
                dark = d
                rule.waitForIdle()
                cap("export-${k.name.lowercase()}-${if (d) "dark" else "light"}.png")
            }
            dark = false
        }
    }

    @Test
    fun exportWithOpenDropdownTabletLightDark() {
        var dark by mutableStateOf(false)
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ExportDialog(
                        visible = true,
                        kind = ExportKind.Pages,
                        title = "Sketchbook",
                        hasSelection = false,
                        preview = ExportPreview(1, 3, samplePage(560, 720)),
                        status = ExportStatus.Idle,
                        onPreview = { _, _ -> },
                        onPage = {},
                        onExport = { _, _, _ -> },
                        onCancelExport = {},
                        onClose = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("export-order").performClick()
        screen("export-open-dropdown-light.png")
        dark = true
        screen("export-open-dropdown-dark.png")
    }

    @Test
    fun exportNarrow360() {
        var dark by mutableStateOf(false)
        var kind by mutableStateOf(ExportKind.Document)
        rule.setContent {
            narrow(dark) {
                ExportDialog(
                    visible = true,
                    kind = kind,
                    title = "Sketchbook",
                    hasSelection = true,
                    preview = ExportPreview(1, 3, samplePage(560, 720)),
                    status = ExportStatus.Idle,
                    onPreview = { _, _ -> },
                    onPage = {},
                    onExport = { _, _, _ -> },
                    onCancelExport = {},
                    onClose = {},
                )
            }
        }
        for (k in listOf(ExportKind.Document, ExportKind.Pages, ExportKind.Selection)) {
            kind = k
            dark = false
            rule.waitForIdle()
            cap("export-360-${k.name.lowercase()}-light.png")
            dark = true
            rule.waitForIdle()
            cap("export-360-${k.name.lowercase()}-dark.png")
        }
        dark = false
        kind = ExportKind.Pages
        rule.waitForIdle()
        rule.onNodeWithTag("export-order").performClick()
        screen("export-360-open-dropdown-light.png")
        dark = true
        screen("export-360-open-dropdown-dark.png")
    }

    @Test
    fun importPdfLightDarkAndNarrow() {
        var dark by mutableStateOf(false)
        var wide by mutableStateOf(true)
        rule.setContent {
            if (wide) {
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
            } else {
                narrow(dark) {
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
        for (d in listOf(false, true)) {
            dark = d
            wide = true
            rule.waitForIdle()
            cap("import-pdf-tablet-${if (d) "dark" else "light"}.png")
            wide = false
            rule.waitForIdle()
            cap("import-pdf-360-${if (d) "dark" else "light"}.png")
        }
    }

    @Test
    fun colorDialogBothPagesLightDark() {
        var dark by mutableStateOf(false)
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ColorDialog(
                        visible = true,
                        color = com.rnote.android.ui.settings.RnoteColor(0.75f, 0.1f, 0.1f, 0.6f),
                        onSelect = {},
                        onCancel = {},
                    )
                }
            }
        }
        for (d in listOf(false, true)) {
            dark = d
            rule.waitForIdle()
            cap("color-palette-${if (d) "dark" else "light"}.png")
        }
        // To the editor page
        rule.onNodeWithTag("color-dialog-plus").performClick()
        for (d in listOf(false, true)) {
            dark = d
            rule.waitForIdle()
            cap("color-editor-${if (d) "dark" else "light"}.png")
        }
    }

    @Test
    fun conflictQuestionLightDark() {
        var dark by mutableStateOf(false)
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ConfirmDialog(
                        visible = true,
                        question = Questions.conflict("Second note"),
                        onKeep = {},
                        onDiscard = {},
                        onThird = {},
                        onDismiss = {},
                    )
                }
            }
        }
        for (d in listOf(false, true)) {
            dark = d
            rule.waitForIdle()
            screen("conflict-${if (d) "dark" else "light"}.png")
        }
    }

    @Test
    fun conflictQuestionAt360LightDark() {
        var dark by mutableStateOf(false)
        rule.setContent {
            narrow(dark) {
                ConfirmDialog(
                    visible = true,
                    question = Questions.conflict("Second note"),
                    onKeep = {},
                    onDiscard = {},
                    onThird = {},
                    onDismiss = {},
                )
            }
        }
        for (d in listOf(false, true)) {
            dark = d
            rule.waitForIdle()
            screen("conflict-360-${if (d) "dark" else "light"}.png")
        }
    }

    @Test
    fun shortcutsLightDark() {
        var dark by mutableStateOf(false)
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) { ShortcutsDialog(visible = true, onClose = {}) }
            }
        }
        for (d in listOf(false, true)) {
            dark = d
            rule.waitForIdle()
            cap("shortcuts-${if (d) "dark" else "light"}.png")
        }
    }
}
