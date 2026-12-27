package com.rnote.android.ui.dialogs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.transfer.PdfImportPrefs
import com.rnote.android.transfer.PdfPages
import com.rnote.android.transfer.PdfSpacing
import com.rnote.android.ui.theme.RnoteTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImportDialogTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun typedDpiIsUsedByImportAtOnce() {
        var imported: Int? = null
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ImportXoppDialog(
                        visible = true,
                        fileName = "notes.xopp",
                        running = false,
                        error = null,
                        onImport = { imported = it },
                        onClose = {},
                    )
                }
            }
        }
        rule.onNodeWithTag("xopp-dpi").performTextClearance()
        rule.onNodeWithTag("xopp-dpi").performTextInput("150")
        rule.onNodeWithTag("xopp-import").performClick()
        assertEquals(150, imported)
    }

    @Test
    fun typedPageRangeIsUsedByImportAtOnce() {
        var range: Pair<Int, Int>? = null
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
                        onImport = { _, first, last -> range = first to last },
                        onCancelImport = {},
                        onClose = {},
                    )
                }
            }
        }
        rule.onNodeWithTag("pdf-start").performTextClearance()
        rule.onNodeWithTag("pdf-start").performTextInput("3")
        rule.onNodeWithTag("pdf-end").performTextClearance()
        rule.onNodeWithTag("pdf-end").performTextInput("7")
        rule.onNodeWithTag("pdf-import").performClick()
        assertEquals(3 to 7, range)
    }

    @Test
    fun anotherOpeningOfImportStartsFresh() {
        var visible by mutableStateOf(true)
        var imported: Int? = null
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ImportXoppDialog(
                        visible = visible,
                        fileName = "notes.xopp",
                        running = false,
                        error = null,
                        onImport = { imported = it },
                        onClose = {},
                    )
                }
            }
        }
        rule.onNodeWithTag("xopp-dpi").performTextClearance()
        rule.onNodeWithTag("xopp-dpi").performTextInput("300")
        visible = false
        rule.waitForIdle()
        visible = true
        rule.waitForIdle()
        rule.onNodeWithTag("xopp-import").performClick()
        assertEquals("reset to the initial DPI", XOPP_IMPORT_DPI, imported)
    }

    @Test
    fun pdfImportStartsFromTheStoredPrefsAndReusesThemFresh() {
        var visible by mutableStateOf(true)
        var imported: PdfImportPrefs? = null
        val stored = PdfImportPrefs(
            widthPercent = 70.0,
            spacing = PdfSpacing.ONE_PER_PAGE,
            pages = PdfPages.BITMAP,
            bitmapScale = 2.5,
            adjustDocument = true,
        )
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ImportPdfDialog(
                        visible = visible,
                        fileName = "lecture.pdf",
                        openState = PdfOpenState.Ready(12),
                        password = PdfPasswordState(),
                        importState = PdfImportState.Idle,
                        onOpen = {},
                        onUnlock = {},
                        onImport = { prefs, _, _ -> imported = prefs },
                        onCancelImport = {},
                        onClose = {},
                        initialPrefs = stored,
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("pdf-import").performClick()
        assertEquals("the stored prefs are imported as they are", stored, imported)
        // Change one field, close and open again: the fields start from the stored prefs again.
        rule.onNodeWithTag("pdf-adjust").performClick()
        visible = false
        rule.waitForIdle()
        visible = true
        rule.waitForIdle()
        imported = null
        rule.onNodeWithTag("pdf-import").performClick()
        assertEquals("a new opening starts from the stored prefs", stored, imported)
    }
}