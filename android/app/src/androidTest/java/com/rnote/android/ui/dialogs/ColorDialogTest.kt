package com.rnote.android.ui.dialogs

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.ui.settings.RnoteColor
import com.rnote.android.ui.theme.RnoteTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ColorDialogTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun Bitmap.write(name: String) {
        File(context.getExternalFilesDir(null), name).outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun setDialog(
        dark: Boolean = false,
        alpha: Boolean = true,
        color: RnoteColor = RnoteColor(0.148f, 0.632f, 0.41f),
        onSelect: (RnoteColor) -> Unit = {},
        onCancel: () -> Unit = {},
    ) {
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ColorDialog(visible = true, color = color, alpha = alpha, onSelect = onSelect, onCancel = onCancel)
                }
            }
        }
    }

    @Test
    fun paletteShowsTheNineColumnsOfFiveShades() {
        val selected = mutableListOf<RnoteColor>()
        var cancelled = 0
        setDialog(onSelect = { selected += it }, onCancel = { cancelled++ })
        rule.onNodeWithTag("swatch-0-0").assertIsDisplayed()
        rule.onNodeWithTag("swatch-8-4").assertIsDisplayed()
        // Swatch 6-4 is #63452c, the bottom of the brown column.
        rule.onNodeWithTag("swatch-6-4").performClick()
        rule.onNodeWithTag("color-dialog-select").performClick()
        assertEquals(1, selected.size)
        assertEquals("#63452c", selected[0].toHtml())
        rule.onNodeWithTag("color-dialog-cancel").performClick()
        assertEquals(1, cancelled)
    }

    @Test
    fun editorPageIsReachedFromPlusAndHexIsTyped() {
        val selected = mutableListOf<RnoteColor>()
        val custom = mutableListOf<List<RnoteColor>>()
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    var colors by remember { mutableStateOf(emptyList<RnoteColor>()) }
                    ColorDialog(
                        visible = true,
                        color = RnoteColor(0.148f, 0.632f, 0.41f),
                        onSelect = { selected += it },
                        onCancel = {},
                        customColors = colors,
                        onCustomColorsChange = { colors = it; custom += it },
                    )
                }
            }
        }
        rule.onNodeWithTag("color-dialog-plus").performClick()
        rule.onNodeWithTag("color-dialog-square").assertIsDisplayed()
        rule.onNodeWithTag("color-dialog-hue").assertIsDisplayed()
        rule.onNodeWithTag("color-dialog-alpha").assertIsDisplayed()
        rule.onNodeWithTag("color-dialog-input").performTextReplacement("#ff0000")
        rule.onNodeWithTag("color-dialog-select").performClick()
        assertEquals("#ff0000", selected.single().toHtml())
        // The editor's Select makes the colour the newest custom colour.
        assertEquals(listOf("#ff0000"), custom.last().map { it.toHtml() })
    }

    @Test
    fun alphaFalseHidesTheOpacityBarAndTheHexHasSixDigits() {
        val selected = mutableListOf<RnoteColor>()
        setDialog(alpha = false, color = RnoteColor(0.2f, 0.3f, 0.4f, 0.5f), onSelect = { selected += it })
        rule.onNodeWithTag("color-dialog-plus").performClick()
        rule.onNodeWithTag("color-dialog-alpha").assertDoesNotExist()
        rule.onNodeWithTag("color-dialog-input").performTextReplacement("#112233")
        rule.onNodeWithTag("color-dialog-select").performClick()
        assertEquals("#112233", selected.single().toHtml())
        assertEquals(1f, selected.single().a)
    }

    @Test
    fun screenshotsInLightAndDark() {
        var dark by mutableStateOf(false)
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ColorDialog(
                        visible = true,
                        color = RnoteColor(0.148f, 0.632f, 0.41f),
                        onSelect = {},
                        onCancel = {},
                    )
                }
            }
        }
        for (next in listOf(false, true)) {
            dark = next
            rule.waitForIdle()
            val suffix = if (next) "dark" else "light"
            rule.onRoot().captureToImage().asAndroidBitmap().write("color-palette-$suffix.png")
            rule.onNodeWithTag("color-dialog-plus").performClick()
            rule.onNodeWithTag("color-dialog-square").assertIsDisplayed()
            rule.onRoot().captureToImage().asAndroidBitmap().write("color-editor-$suffix.png")
            rule.onNodeWithTag("color-dialog-back").performClick()
            rule.waitForIdle()
        }
    }
}
