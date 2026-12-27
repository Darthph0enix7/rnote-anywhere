package com.rnote.android.ui.overview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.boundsInWindow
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

    /** A page with content: white, lines across it, a red corner at the top left and a blue one
     *  at the bottom right, so that the cropping of the cards and the zoom can be judged. */
    private fun picture(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(0xFFFFFFFF.toInt())
        val line = Paint().apply { color = 0xFF222222.toInt(); strokeWidth = maxOf(2f, w / 120f) }
        for (i in 0 until 8) canvas.drawLine(0f, h * (i + 1) / 10f, w.toFloat(), h * (i + 1) / 10f, line)
        val corner = Paint()
        corner.color = 0xFFE01B24.toInt()
        canvas.drawRect(0f, 0f, w / 5f, h / 5f, corner)
        corner.color = 0xFF3584E4.toInt()
        canvas.drawRect(w * 4 / 5f, h * 4 / 5f, w.toFloat(), h.toFloat(), corner)
        return bmp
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
    @Test
    fun cardsHaveTheGapAndTheLastRowStartsAtTheFirstColumn() {
        val many = (1..5).map { OverviewTab(it, "Note $it") }
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TabOverview(
                        tabs = many,
                        activeId = 1,
                        pageBounds = Rect(0f, 48f, 1280f, 760f),
                        thumbnail = { _, w, h -> picture(w, h) },
                        onSelect = {},
                        onClose = {},
                        onNewTab = {},
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        val d = rule.density.density
        val r1 = rule.onNodeWithTag("overview-card-1", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        val r2 = rule.onNodeWithTag("overview-card-2", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        val r3 = rule.onNodeWithTag("overview-card-3", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        val r4 = rule.onNodeWithTag("overview-card-4", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        assertEquals("gap between cards", OverviewLayout.GAP * d, r2.left - r1.right, 1.5f)
        assertEquals("gap between cards", OverviewLayout.GAP * d, r3.left - r2.right, 1.5f)
        assertTrue("three columns, card 4 is on a second row: ${r4.top} vs ${r1.top}", r4.top > r1.top + 100f)
        assertEquals("a short last row starts at the first column", r1.left, r4.left, 1.5f)
    }

    @Test
    fun picturesAreRequestedByIdsAndClosedTabsAreDropped() {
        var list by mutableStateOf(listOf(OverviewTab(1, "One"), OverviewTab(2, "Two")))
        val requested = mutableListOf<Int>()
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TabOverview(
                        tabs = list,
                        activeId = 1,
                        pageBounds = Rect(0f, 48f, 600f, 760f),
                        thumbnail = { id, w, h -> requested += id; picture(w, h) },
                        onSelect = {},
                        onClose = {},
                        onNewTab = {},
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        assertTrue("first opening asks for both: $requested", requested.contains(1) && requested.contains(2))
        // Close tab 2 and open tab 3: the count stays two, the ids change.
        requested.clear()
        list = listOf(OverviewTab(1, "One"), OverviewTab(3, "Three"))
        rule.waitForIdle()
        assertTrue("new tab 3 gets a picture: $requested", requested.contains(3))
        assertTrue("tab 2 is not asked again: $requested", !requested.contains(2))
        assertTrue(!requested.contains(1) || requested.count { it == 1 } <= 1)
        // Tab 3 has a picture where its card is.
        rule.onNodeWithTag("overview-thumb-3").assertIsDisplayed()
    }

    @Test
    fun closeButtonIsADarkCircleWithATouchTargetOf48() {
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TabOverview(
                        tabs = tabs,
                        activeId = 1,
                        pageBounds = Rect(0f, 48f, 600f, 760f),
                        thumbnail = { _, w, h -> picture(w, h) },
                        onSelect = {},
                        onClose = {},
                        onNewTab = {},
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        val d = rule.density.density
        val button = rule.onNodeWithTag("overview-close-2").fetchSemanticsNode().boundsInWindow
        assertTrue("touch target 48 dp: ${button.width / d} x ${button.height / d}", button.width >= 48f * d - 1f && button.height >= 48f * d - 1f)
        val thumb = rule.onNodeWithTag("overview-thumb-2").fetchSemanticsNode().boundsInWindow
        // The circle sits at the top right corner of the card, the touch target covers it.
        assertTrue("button at the top right: ${button.left} ${button.top} vs ${thumb.left} ${thumb.top} ${thumb.right}", button.left >= thumb.right - 48f * d - 1f && button.top < thumb.top + 2f * d)
        // The circle is dark: 34 dp, 6 dp from the corner, rgb(40 40 44 / 85%) over the picture.
        val shot = rule.onRoot().captureToImage().asAndroidBitmap()
        val cx = (thumb.right - 6f * d - 17f * d).toInt()
        val cy = (thumb.top + 6f * d + 17f * d).toInt()
        // Sample inside the circle but outside the white cross (11 dp left of the centre).
        val p = shot.getPixel(cx - (11f * d).toInt(), cy)
        val r = (p shr 16) and 0xff; val g = (p shr 8) and 0xff; val b = p and 0xff
        assertTrue("dark circle over the white page: rgb($r,$g,$b) at $cx,$cy", r < 110 && g < 110 && b < 120)
        // Just outside the circle (6 dp left of it) the page picture is white, not the circle.
        val q = shot.getPixel((thumb.right - 6f * d - 34f * d - 4f * d).toInt(), cy)
        assertTrue("outside the circle is the white picture: ${Integer.toHexString(q)}", ((q shr 16) and 0xff) > 200)
    }

    @Test
    fun activeCardHasATwoPixelAccentRing() {
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TabOverview(
                        tabs = tabs,
                        activeId = 2,
                        pageBounds = Rect(0f, 48f, 600f, 760f),
                        thumbnail = { _, w, h -> picture(w, h) },
                        onSelect = {},
                        onClose = {},
                        onNewTab = {},
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        val d = rule.density.density
        val thumb = rule.onNodeWithTag("overview-thumb-2").fetchSemanticsNode().boundsInWindow
        val shot = rule.onRoot().captureToImage().asAndroidBitmap()
        // The ring is drawn outside the card by 2 dp (4 px): sample just outside the left edge, mid height.
        val p = shot.getPixel((thumb.left - 1).toInt(), (thumb.top + thumb.height / 2).toInt())
        val r = (p shr 16) and 0xff; val g = (p shr 8) and 0xff; val b = p and 0xff
        assertTrue("accent ring outside the card: rgb($r,$g,$b) at ${thumb.left - 1},${thumb.top + thumb.height / 2} thumb $thumb d=$d", b > r + 40 && b > 150)
        // An inactive card has a 1 dp ring in the border colour (a faint grey darkening) - not accent.
        val other = rule.onNodeWithTag("overview-thumb-1").fetchSemanticsNode().boundsInWindow
        val q = shot.getPixel((other.left - 1).toInt(), (other.top + other.height / 2).toInt())
        val qb = q and 0xff
        val qr = (q shr 16) and 0xff
        val qg = (q shr 8) and 0xff
        assertTrue("inactive ring is grey: rgb($qr,$qg,$qb)", qb < 240 && Math.abs(qb - qr) < 25)
    }

    @Test
    fun overviewWithOneThreeNineTabsLightDark() {
        var dark by mutableStateOf(false)
        var tabs by mutableStateOf(listOf(OverviewTab(1, "One note")))
        rule.setContent {
            RnoteTheme(darkTheme = dark, reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TabOverview(
                        tabs = tabs,
                        activeId = 1,
                        pageBounds = Rect(0f, 48f, 1000f, 760f),
                        thumbnail = { _, w, h -> picture(w, h) },
                        onSelect = {},
                        onClose = {},
                        onNewTab = {},
                        onDismiss = {},
                    )
                }
            }
        }
        val counts = listOf(
            1 to listOf(OverviewTab(1, "One note")),
            3 to listOf(OverviewTab(1, "One note", true), OverviewTab(2, "Two note pw"), OverviewTab(3, "Three note pw")),
            9 to (1..9).map { OverviewTab(it, "Note $it") },
        )
        for ((count, list) in counts) {
            tabs = list
            for (d in listOf(false, true)) {
                dark = d
                rule.waitForIdle()
                rule.onRoot().captureToImage().asAndroidBitmap().write("overview-$count-${if (d) "dark" else "light"}.png")
            }
        }
    }

    @Test
    fun overviewInTheMiddleOfTheZoom() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            RnoteTheme(reducedMotion = false) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TabOverview(
                        tabs = listOf(OverviewTab(1, "One note"), OverviewTab(2, "Two note"), OverviewTab(3, "Three note")),
                        activeId = 2,
                        pageBounds = Rect(0f, 48f, 1000f, 760f),
                        thumbnail = { _, w, h -> picture(w, h) },
                        onSelect = {},
                        onClose = {},
                        onNewTab = {},
                        onDismiss = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(200)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.onRoot().captureToImage().asAndroidBitmap().write("overview-zoom-middle-light.png")
        rule.mainClock.advanceTimeBy(300)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.onRoot().captureToImage().asAndroidBitmap().write("overview-settled-light.png")
    }

    @Test
    fun openingScrollsToTheActiveCard() {
        val many = (1..12).map { OverviewTab(it, "Note $it") }
        rule.setContent {
            RnoteTheme(reducedMotion = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TabOverview(
                        tabs = many,
                        activeId = 12,
                        pageBounds = Rect(0f, 48f, 1000f, 760f),
                        thumbnail = { _, w, h -> picture(w, h) },
                        onSelect = {},
                        onClose = {},
                        onNewTab = {},
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.waitForIdle()
        val root = rule.onRoot().fetchSemanticsNode().boundsInWindow
        val active = rule.onNodeWithTag("overview-card-12", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        assertTrue("the active card is in the visible part: ${active.top}..${active.bottom} in $root", active.top >= root.top && active.bottom <= root.bottom)
    }

}