package com.rnote.android.ui.dialogs

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.transfer.PdfImportPrefs
import com.rnote.android.transfer.PdfPages
import com.rnote.android.ui.theme.RnoteTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

/**
 * A row that is switched off looks switched off: its title and description pale (the web's
 * `.boxed-row:has(:disabled) > .texts { opacity: 0.5 }`) and the field itself pale too
 * (`.spin input:disabled { opacity: 0.45 }`). Checked on the pixels: the darkest ink of the
 * text is much lighter when disabled than when enabled.
 */
@RunWith(AndroidJUnit4::class)
class DisabledFieldLookTest {
    @get:Rule
    val rule = createComposeRule()

    /** The luminance (0..255) of the darkest pixel inside [r] of the root picture. */
    private fun darkest(r: Rect): Int {
        val shot = rule.onRoot().captureToImage().asAndroidBitmap()
        var best = 255
        val x0 = r.left.roundToInt().coerceIn(0, shot.width - 1)
        val x1 = r.right.roundToInt().coerceIn(1, shot.width)
        val y0 = r.top.roundToInt().coerceIn(0, shot.height - 1)
        val y1 = r.bottom.roundToInt().coerceIn(1, shot.height)
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                val p = shot.getPixel(x, y)
                val l = (((p shr 16) and 0xff) * 30 + ((p shr 8) and 0xff) * 59 + (p and 0xff) * 11) / 100
                if (l < best) best = l
            }
        }
        return best
    }

    private fun bounds(tag: String): Rect =
        rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInWindow

    private fun textBounds(label: String): Rect =
        rule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("export-dialog")), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInWindow

    private fun exportDialog(kind: ExportKind) {
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ExportDialog(
                        visible = true,
                        kind = kind,
                        title = "Sketchbook",
                        hasSelection = false,
                        preview = ExportPreview(1, 3, null),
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
    }

    @Test
    fun svgExportPalesTheScaleRowAndItsField() {
        exportDialog(ExportKind.Pages)
        rule.waitForIdle()
        // Svg is the default format: the Bitmap Scale-Factor row is off.
        val field = bounds("export-scale")
        val title = textBounds("Bitmap Scale-Factor")
        val subtitle = textBounds("Set the bitmap scale factor in relation to the actual size on the document")
        val fieldOff = darkest(field)
        val titleOff = darkest(title)
        val subtitleOff = darkest(subtitle)
        // Png: the row is on.
        rule.onNodeWithTag("export-format").performClick()
        rule.onNodeWithTag("export-format-png").performClick()
        rule.waitForIdle()
        val fieldOn = darkest(bounds("export-scale"))
        val titleOn = darkest(textBounds("Bitmap Scale-Factor"))
        val subtitleOn = darkest(textBounds("Set the bitmap scale factor in relation to the actual size on the document"))
        assertTrue("field pale when off: $fieldOff vs $fieldOn on", fieldOff > fieldOn + 30)
        assertTrue("title pale when off: $titleOff vs $titleOn on", titleOff > titleOn + 30)
        assertTrue("subtitle pale when off: $subtitleOff vs $subtitleOn on", subtitleOff > subtitleOn + 30)
    }

    @Test
    fun jpegQualityIsPaleUnlessJpeg() {
        exportDialog(ExportKind.Selection)
        rule.waitForIdle()
        // Default format for a selection is png (not jpeg): the Jpeg Quality row is off.
        val fieldOff = darkest(bounds("export-quality"))
        val titleOff = darkest(textBounds("Jpeg Quality"))
        rule.onNodeWithTag("export-format").performClick()
        rule.onNodeWithTag("export-format-jpeg").performClick()
        rule.waitForIdle()
        val fieldOn = darkest(bounds("export-quality"))
        val titleOn = darkest(textBounds("Jpeg Quality"))
        assertTrue("field pale when off: $fieldOff vs $fieldOn on", fieldOff > fieldOn + 30)
        assertTrue("title pale when off: $titleOff vs $titleOn on", titleOff > titleOn + 30)
    }

    @Test
    fun importPdfVectorPalesTheScaleField() {
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ImportPdfDialog(
                        visible = true,
                        fileName = "lecture.pdf",
                        openState = PdfOpenState.Ready(12),
                        password = PdfPasswordState(),
                        importState = PdfImportState.Idle,
                        onOpen = {},
                        onUnlock = {},
                        onImport = { _, _, _ -> },
                        onCancelImport = {},
                        onClose = {},
                        initialPrefs = PdfImportPrefs(pages = PdfPages.BITMAP),
                    )
                }
            }
        }
        rule.waitForIdle()
        // Bitmap: the scale field is on.
        val fieldOn = darkest(bounds("pdf-scale"))
        val titleOn = rule.onNode(
            hasText("Bitmap Scale-Factor") and hasAnyAncestor(hasTestTag("import-pdf-dialog")),
            useUnmergedTree = true,
        ).fetchSemanticsNode().boundsInWindow.let { darkest(it) }
        // Vector: off (toggle through the Pages Type buttons).
        rule.onNodeWithTag("pdf-type-vector").performClick()
        rule.waitForIdle()
        val fieldOff = darkest(bounds("pdf-scale"))
        val titleOff = rule.onNode(
            hasText("Bitmap Scale-Factor") and hasAnyAncestor(hasTestTag("import-pdf-dialog")),
            useUnmergedTree = true,
        ).fetchSemanticsNode().boundsInWindow.let { darkest(it) }
        assertTrue("field pale when off: $fieldOff vs $fieldOn on", fieldOff > fieldOn + 30)
        assertTrue("title pale when off: $titleOff vs $titleOn on", titleOff > titleOn + 30)
    }
}
