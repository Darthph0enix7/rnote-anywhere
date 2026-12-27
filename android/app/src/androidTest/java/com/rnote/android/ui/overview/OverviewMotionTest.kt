package com.rnote.android.ui.overview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.theme.RnoteTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * The zoom between the page and the cards with motion on, checked frame by frame: where the
 * flying picture is at the start, in the middle and at the end of the 400 ms, and that the
 * layer below is gone (onDismiss once) both for opening and for closing.
 */
@RunWith(AndroidJUnit4::class)
class OverviewMotionTest {
    @get:Rule
    val rule = createComposeRule()

    private val tabs = listOf(
        OverviewTab(1, "First note"),
        OverviewTab(2, "Second note"),
        OverviewTab(3, "Third note"),
    )

    /** A page with content: white, lines across it and coloured corners (red top left, blue bottom right). */
    private fun pagePicture(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(0xFFFFFFFF.toInt())
        val line = Paint().apply { color = 0xFF222222.toInt(); strokeWidth = 6f }
        for (i in 0 until 8) canvas.drawLine(0f, h * (i + 1) / 10f, w.toFloat(), h * (i + 1) / 10f, line)
        val corner = Paint()
        corner.color = 0xFFE01B24.toInt()
        canvas.drawRect(0f, 0f, w / 5f, h / 5f, corner)
        corner.color = 0xFF3584E4.toInt()
        canvas.drawRect(w * 4 / 5f, h * 4 / 5f, w.toFloat(), h.toFloat(), corner)
        return bmp
    }

    /** The bounds of node [tag] in window pixels. */
    private fun bounds(tag: String): Rect = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInWindow

    private fun zoom(): Rect? = try {
        rule.onNodeWithTag("overview-zoom").fetchSemanticsNode().boundsInWindow
    } catch (_: AssertionError) {
        null
    }

    /** tabEase of web/src/ui/motion.ts: cubic-bezier(0.25, 0.1, 0.25, 1). */
    private fun tabEase(x: Float): Float {
        val p1x = 0.25f; val p1y = 0.1f; val p2x = 0.25f; val p2y = 1f
        fun bx(t: Float) = 3 * (1 - t) * (1 - t) * t * p1x + 3 * (1 - t) * t * t * p2x + t * t * t
        fun by(t: Float) = 3 * (1 - t) * (1 - t) * t * p1y + 3 * (1 - t) * t * t * p2y + t * t * t
        var lo = 0f; var hi = 1f
        repeat(30) {
            val mid = (lo + hi) / 2f
            if (bx(mid) < x) lo = mid else hi = mid
        }
        return by((lo + hi) / 2f)
    }

    /** Collects the bounds of the flying picture for every frame until it is gone again. */
    private class Flight(val startTime: Long, val samples: List<Pair<Long, Rect>>, val goneTime: Long)

    private fun recordFlight(maxFrames: Int = 60): Flight {
        var startTime = -1L
        var goneTime = -1L
        val samples = mutableListOf<Pair<Long, Rect>>()
        for (i in 0 until maxFrames) {
            rule.mainClock.advanceTimeByFrame()
            val z = zoom()
            if (z != null) {
                if (startTime < 0) startTime = rule.mainClock.currentTime
                samples += rule.mainClock.currentTime to z
            } else if (startTime >= 0) {
                goneTime = rule.mainClock.currentTime
                break
            }
        }
        return Flight(startTime, samples, goneTime)
    }

    /** Runs the opening to its end (motion on, manual clock). */
    private fun openAndSettle() {
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(RnoteMotion.OVERVIEW_MS + 240L)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    private fun setOverview(activeId: Int, onDismiss: () -> Unit, onSelect: (Int) -> Unit = {}, onNewTab: () -> Unit = {}, onClose: (Int) -> Unit = {}) {
        rule.setContent {
            RnoteTheme(reducedMotion = false) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TabOverview(
                        tabs = tabs,
                        activeId = activeId,
                        pageBounds = Rect(0f, 48f, 1280f, 760f),
                        thumbnail = { _, w, h -> pagePicture(w, h) },
                        onSelect = onSelect,
                        onClose = onClose,
                        onNewTab = onNewTab,
                        onDismiss = onDismiss,
                    )
                }
            }
        }
    }

    /** Checks a flight against the eased path from [from] to [to] over [RnoteMotion.OVERVIEW_MS]. */
    private fun checkFlight(flight: Flight, from: Rect, to: Rect, what: String) {
        assertTrue("$what: samples ${flight.samples.size}", flight.samples.size >= 10)
        val last = flight.samples.last().second
        val rangeX = abs(to.left - from.left) + abs(to.width - from.width) + 1f
        val rangeY = abs(to.top - from.top) + abs(to.height - from.height) + 1f
        // The last sample is at the end of the way (within one frame of it).
        assertTrue("$what: ends at the destination left ${last.left} vs ${to.left}", abs(last.left - to.left) <= 0.06f * rangeX)
        assertTrue("$what: ends at the destination top ${last.top} vs ${to.top}", abs(last.top - to.top) <= 0.06f * rangeY)
        assertTrue("$what: ends at the destination width ${last.width} vs ${to.width}", abs(last.width - to.width) <= 0.06f * rangeX)
        assertTrue("$what: ends at the destination height ${last.height} vs ${to.height}", abs(last.height - to.height) <= 0.06f * rangeY)
        // The first sample is near the start of the way (within one frame).
        val first = flight.samples.first().second
        val firstT = (flight.samples.first().first - flight.startTime).toFloat() / RnoteMotion.OVERVIEW_MS
        val nearStart = 0.06f + tabEase((firstT + 0.04f).coerceIn(0f, 1f)) * 0.9f
        assertTrue("$what: starts near the origin left ${first.left} vs ${from.left}", abs(first.left - from.left) <= nearStart * rangeX)
        assertTrue("$what: starts near the origin top ${first.top} vs ${from.top}", abs(first.top - from.top) <= nearStart * rangeY)
        assertTrue("$what: starts near the origin width ${first.width} vs ${from.width}", abs(first.width - from.width) <= nearStart * rangeX)
        // Every sample lies on the eased path (the time of a frame may be up to one frame off).
        for ((t, r) in flight.samples) {
            val k = ((t - flight.startTime).toFloat() / RnoteMotion.OVERVIEW_MS).coerceIn(0f, 1f)
            val e = tabEase(k)
            val ex = from.left + (to.left - from.left) * e
            val ey = from.top + (to.top - from.top) * e
            val ew = from.width + (to.width - from.width) * e
            val eh = from.height + (to.height - from.height) * e
            val tol = 0.12f
            assertTrue("$what at t=$t: left ${r.left} vs path $ex", abs(r.left - ex) <= tol * rangeX)
            assertTrue("$what at t=$t: top ${r.top} vs path $ey", abs(r.top - ey) <= tol * rangeY)
            assertTrue("$what at t=$t: width ${r.width} vs path $ew", abs(r.width - ew) <= tol * rangeX)
            assertTrue("$what at t=$t: height ${r.height} vs path $eh", abs(r.height - eh) <= tol * rangeY)
        }
        // It was present in the middle of the flight.
        val mid = flight.samples.first { (t, _) -> t - flight.startTime >= RnoteMotion.OVERVIEW_MS / 2 }
        val normalised = (mid.first - flight.startTime).toFloat() / RnoteMotion.OVERVIEW_MS
        assertTrue("$what: sample at the middle $normalised", normalised in 0.4f..0.7f)
    }

    @Test
    fun openingShrinksThePageIntoTheCard() {
        var dismissed = 0
        rule.mainClock.autoAdvance = false
        setOverview(activeId = 2, onDismiss = { dismissed++ })
        rule.mainClock.advanceTimeByFrame()
        val card = bounds("overview-thumb-2")
        val d = rule.density.density
        val page = Rect(0f, 48f * d, 1280f * d, 760f * d)
        val flight = recordFlight()
        checkFlight(flight, from = page, to = card, what = "opening")
        assertEquals("nothing dismissed on opening", 0, dismissed)
        // The flight lasts the 400 ms.
        val span = flight.goneTime - flight.startTime
        assertTrue("flight lasts about 400 ms, was $span", span in (RnoteMotion.OVERVIEW_MS - 16).toLong()..(RnoteMotion.OVERVIEW_MS + 48L))
    }

    @Test
    fun closingGrowsTheCardBackToThePageAndDismissesOnce() {
        var dismissed = 0
        rule.mainClock.autoAdvance = false
        setOverview(activeId = 2, onDismiss = { dismissed++ })
        openAndSettle()
        val card = bounds("overview-thumb-2")
        val d = rule.density.density
        val page = Rect(0f, 48f * d, 1280f * d, 760f * d)
        // Closing with the X of the overview header: the active card grows back to the page.
        rule.onNodeWithTag("overview-close").performClick()
        val flight = recordFlight()
        checkFlight(flight, from = card, to = page, what = "closing")
        assertEquals("dismissed once", 1, dismissed)
        val span = flight.goneTime - flight.startTime
        assertTrue("flight lasts about 400 ms, was $span", span in (RnoteMotion.OVERVIEW_MS - 16).toLong()..(RnoteMotion.OVERVIEW_MS + 48L))
        rule.mainClock.advanceTimeBy(1000)
        rule.waitForIdle()
        assertEquals("still once after longer", 1, dismissed)
    }

    @Test
    fun choosingACardFliesItToThePage() {
        var dismissed = 0
        var selected = -1
        rule.mainClock.autoAdvance = false
        setOverview(activeId = 2, onDismiss = { dismissed++ }, onSelect = { selected = it })
        openAndSettle()
        val card = bounds("overview-thumb-1")
        val d = rule.density.density
        val page = Rect(0f, 48f * d, 1280f * d, 760f * d)
        rule.onNodeWithTag("overview-thumb-1").performClick()
        rule.mainClock.advanceTimeByFrame()
        assertEquals("selected at once", 1, selected)
        val flight = recordFlight()
        checkFlight(flight, from = card, to = page, what = "choosing")
        assertEquals(1, dismissed)
    }

    /** A finger on the New Tab button while the overview is leaving does nothing. */
    @Test
    fun leavingIgnoresInputAndDismissesOnce() {
        var dismissed = 0
        var created = 0
        rule.mainClock.autoAdvance = false
        setOverview(activeId = 2, onDismiss = { dismissed++ }, onNewTab = { created++ })
        openAndSettle()
        rule.onNodeWithTag("overview-close").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(100)
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithTag("overview-new").performClick()
        rule.mainClock.advanceTimeByFrame()
        assertEquals("new tab ignored while leaving", 0, created)
        rule.mainClock.advanceTimeBy(RnoteMotion.OVERVIEW_MS + 240L)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertEquals("dismissed once", 1, dismissed)
    }

    /** During the zoom the cards are not composed again in every frame: only the flying picture's layer changes. */
    @Test
    fun theZoomDoesNotComposeTheCardsAgainInEveryFrame() {
        rule.mainClock.autoAdvance = false
        setOverview(activeId = 2, onDismiss = {})
        // Wait for the opening to settle, then count the compositions of the cards while closing.
        openAndSettle()
        rule.waitForIdle()
        OverviewProbe.cardComposes = 0
        OverviewProbe.bodyComposes = 0
        rule.onNodeWithTag("overview-close").performClick()
        var frames = 0
        for (i in 0 until 20) {
            rule.mainClock.advanceTimeByFrame()
            frames++
        }
        assertTrue("the zoom is still running at frame $frames", zoom() != null)
        val cards = OverviewProbe.cardComposes
        val bodies = OverviewProbe.bodyComposes
        rule.mainClock.advanceTimeBy(RnoteMotion.OVERVIEW_MS + 240L)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        // The overview is composed again when the closing starts (leaving = true), never per
        // frame of the zoom. With the zoom read in composition it was composed once per frame.
        assertTrue("overview body composed $bodies times in $frames frames", bodies <= 3)
        // The cards are composed a few times as the closing starts and the picture starts to
        // fly (the close button hides), never in every frame.
        assertTrue("cards composed $cards times in $frames frames", cards <= 6)
    }

    @Test
    fun newTabFadesOverTheTabTime() {
        var dismissed = 0
        var created = 0
        rule.mainClock.autoAdvance = false
        setOverview(activeId = 2, onDismiss = { dismissed++ }, onNewTab = { created++ })
        openAndSettle()
        rule.onNodeWithTag("overview-new").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(50)
        rule.mainClock.advanceTimeByFrame()
        assertEquals(1, created)
        assertEquals("not gone at once", 0, dismissed)
        rule.mainClock.advanceTimeBy(RnoteMotion.TAB_MS + 100L)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertEquals(1, dismissed)
    }
}
