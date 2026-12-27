package com.rnote.android.ui.overview

import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.theme.RnoteTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Input of the tab overview, as `inert={overviewOpen && !overviewLeaving}` and
 * `.overview.leaving { pointer-events: none }` of `App.svelte` and `Overview.svelte`:
 * while it is open nothing reaches the app below, while it is leaving its layer takes
 * no touches and they reach the app below. Back stays consumed while leaving.
 */
@RunWith(AndroidJUnit4::class)
class OverviewInputTest {
    @get:Rule
    val rule = createComposeRule()

    private val tabs = listOf(
        OverviewTab(1, "First note"),
        OverviewTab(2, "Second note"),
        OverviewTab(3, "Third note"),
    )

    private fun picture(w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
        it.eraseColor(0xFF_FF_FF_FF.toInt())
    }

    /** A full-size page below the overview with a click counter, a counter for each overview callback. */
    private class Counter {
        var below = 0
        var dismissed = 0
        var selected = 0
        var closed = 0
    }

    private fun setOverview(counter: Counter, motion: Boolean) {
        rule.setContent {
            RnoteTheme(reducedMotion = !motion) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("below")
                            .clickable(
                                interactionSource = MutableInteractionSource(),
                                indication = null,
                            ) { counter.below++ },
                    )
                    TabOverview(
                        tabs = tabs,
                        activeId = 2,
                        pageBounds = Rect(0f, 48f, 360f, 600f),
                        thumbnail = { _, w, h -> picture(w, h) },
                        onSelect = { counter.selected++ },
                        onClose = { counter.closed++ },
                        onNewTab = {},
                        onDismiss = { counter.dismissed++ },
                    )
                }
            }
        }
    }

    /** A finger at [at] in window pixels: the root sees the touch and the topmost layer that takes it gets it. */
    private fun tapAt(at: Offset) {
        val root = rule.onRoot().fetchSemanticsNode().boundsInWindow
        rule.onRoot().performTouchInput {
            down(Offset(at.x - root.left, at.y - root.top))
            // A finger stays a moment: a layer that ignores or takes the touch at once is seen
            // the same way, and no click of a layer below can run after the finger lifts.
            advanceEventTime(48)
            up()
        }
    }

    /** Taps the centre of node [tag] as a finger would. */
    private fun tap(tag: String) {
        tapAt(rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInWindow.center)
    }

    /** Where a tap lands on node [tag]: the centre of its bounds in window pixels. */
    private fun centre(tag: String): Offset =
        rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInWindow.center

    /** A place in the header beside the title, where there is nothing to press. */
    private fun tapEmptyHeader() {
        val header = rule.onNodeWithTag("overview-count").fetchSemanticsNode().boundsInWindow
        val overview = rule.onNodeWithTag("overview").fetchSemanticsNode().boundsInWindow
        tapAt(Offset(overview.center.x, header.top + header.height / 2f))
    }

    @Test
    fun whileOpenNoTouchReachesTheAppBelow() {
        val c = Counter()
        setOverview(c, motion = false)
        rule.waitForIdle()
        // The places of the first card and its close button, before anything moves.
        val cardAt = centre("overview-thumb-1")
        val closeAt = centre("overview-close-1")
        tapEmptyHeader()
        assertEquals("empty header tap does not draw on the page", 0, c.below)
        tapAt(closeAt)
        rule.waitForIdle()
        assertEquals("a close button tap does not reach the page", 0, c.below)
        assertEquals("the close button of the card closes it", 1, c.closed)
        assertEquals("closing a card from its button keeps the overview", 0, c.dismissed)
        // The card is still there: a tap on it chooses it and only then the overview goes.
        rule.mainClock.autoAdvance = true
        tapAt(cardAt)
        rule.waitForIdle()
        assertEquals("a card tap does not reach the page", 0, c.below)
        assertEquals("the card was chosen", 1, c.selected)
        assertEquals("choosing a card closes the overview", 1, c.dismissed)
    }

    @Test
    fun whileLeavingNoTouchIsTakenByTheLayer() {
        val c = Counter()
        rule.mainClock.autoAdvance = false
        setOverview(c, motion = true)
        // Opening: wait it out.
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(RnoteMotion.OVERVIEW_MS + 240L)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        // Start leaving with the X of the header; stop in the middle of the zoom.
        rule.onNodeWithTag("overview-close").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(RnoteMotion.OVERVIEW_MS / 2L)
        rule.mainClock.advanceTimeByFrame()
        assertEquals("not gone yet", 0, c.dismissed)

        // Where the card, its close button and the New Tab button sit now.
        val cardAt = centre("overview-thumb-1")
        val closeAt = centre("overview-close-1")
        val newAt = centre("overview-new")
        tapEmptyHeader()
        assertEquals("empty header tap leaves the layer while leaving", 1, c.below)
        tapAt(cardAt)
        assertEquals("card tap leaves the layer while leaving", 2, c.below)
        assertEquals("the card is not chosen while leaving", 0, c.selected)
        tapAt(closeAt)
        assertEquals("close button tap leaves the layer while leaving", 3, c.below)
        assertEquals("the card is not closed while leaving", 0, c.closed)
        tapAt(Offset(newAt.x, newAt.y))
        assertEquals("New Tab tap leaves the layer while leaving", 4, c.below)

        // Run it out.
        rule.mainClock.advanceTimeBy(RnoteMotion.OVERVIEW_MS + 240L)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertEquals("dismissed once", 1, c.dismissed)
        assertEquals("no callback of the layer ran while leaving", 0, c.selected)
        assertEquals("no callback of the layer ran while leaving", 0, c.closed)
    }
}
