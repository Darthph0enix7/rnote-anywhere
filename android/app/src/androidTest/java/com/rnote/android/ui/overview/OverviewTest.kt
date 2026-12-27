package com.rnote.android.ui.overview

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.ui.theme.RnoteTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OverviewTest {
    @get:Rule
    val rule = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val tabs = listOf(
        OverviewTab(1, "First note", dirty = true),
        OverviewTab(2, "Second note"),
        OverviewTab(3, "Third note"),
    )

    private fun picture(w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
        it.eraseColor(0xFF_EA_EA_EE.toInt())
    }

    private fun Bitmap.write(name: String) {
        File(context.getExternalFilesDir(null), name).outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun showsTheTabCountCardsAndNewTab() {
        var selected = -1
        var closed = -1
        var created = 0
        var dismissed = 0
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TabOverview(
                        tabs = tabs,
                        activeId = 2,
                        pageBounds = Rect(0f, 100f, 360f, 600f),
                        thumbnail = { _, w, h -> picture(w, h) },
                        onSelect = { selected = it },
                        onClose = { closed = it },
                        onNewTab = { created++ },
                        onDismiss = { dismissed++ },
                    )
                }
            }
        }
        rule.onNodeWithTag("overview").assertIsDisplayed()
        rule.onNodeWithTag("overview-count").assertIsDisplayed()
        rule.onNodeWithTag("overview-card-1").assertIsDisplayed()
        rule.onNodeWithTag("overview-title-3").assertIsDisplayed()
        rule.onNodeWithTag("overview-close-1").performClick()
        assertEquals(1, closed)
        // Choosing another card selects it and closes the overview; the active one only closes it.
        rule.onNodeWithTag("overview-thumb-1").performClick()
        rule.waitForIdle()
        assertEquals(1, selected)
        assertEquals(1, dismissed)
    }

    @Test
    fun newTabClosesAndCallsBack() {
        var created = 0
        var dismissed = 0
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TabOverview(
                        tabs = tabs,
                        activeId = 1,
                        pageBounds = Rect(0f, 100f, 360f, 600f),
                        thumbnail = { _, w, h -> picture(w, h) },
                        onSelect = {},
                        onClose = {},
                        onNewTab = { created++ },
                        onDismiss = { dismissed++ },
                    )
                }
            }
        }
        rule.onNodeWithTag("overview-new").performClick()
        assertEquals(1, created)
        assertEquals(1, dismissed)
    }

    @Test
    fun searchFiltersTheCards() {
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TabOverview(
                        tabs = tabs,
                        activeId = 1,
                        pageBounds = Rect(0f, 100f, 360f, 600f),
                        thumbnail = { _, w, h -> picture(w, h) },
                        onSelect = {},
                        onClose = {},
                        onNewTab = {},
                        onDismiss = {},
                    )
                }
            }
        }
        rule.onNodeWithTag("overview-search-toggle").performClick()
        rule.onNodeWithTag("overview-search").performTextInput("second")
        rule.onNodeWithTag("overview-card-2").assertIsDisplayed()
        rule.onNodeWithTag("overview-card-1").assertDoesNotExist()
    }

    @Test
    fun screenshotsInLightAndDark() {
        var dark by mutableStateOf(false)
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TabOverview(
                        tabs = tabs,
                        activeId = 2,
                        pageBounds = Rect(0f, 100f, 500f, 700f),
                        thumbnail = { _, w, h -> picture(w, h) },
                        onSelect = {},
                        onClose = {},
                        onNewTab = {},
                        onDismiss = {},
                    )
                }
            }
        }
        for (next in listOf(false, true)) {
            dark = next
            rule.waitForIdle()
            rule.onRoot().captureToImage().asAndroidBitmap().write("overview-${if (next) "dark" else "light"}.png")
        }
    }
}