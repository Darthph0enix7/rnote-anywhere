package com.rnote.android.ui.overview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverviewLayoutTest {
    private fun assertClose(expected: Float, actual: Float, what: String) =
        assertEquals(what, expected.toDouble(), actual.toDouble(), 0.001)

    @Test
    fun hasTheSizesOfDesktop() {
        val l = OverviewLayout.layout(1270f, 798f, 890f / 704f, 2)
        assertClose(400f, l.cardW, "cardW")
        assertClose(316f, l.cardH, "cardH")
        assertEquals(2, l.cols)
    }

    @Test
    fun fitsEveryWindow() {
        val windows = listOf(1280f to 805f, 800f to 1280f, 390f to 844f, 1920f to 1080f)
        for ((w, h) in windows) {
            for (count in listOf(1, 2, 3, 6, 12, 30)) {
                val l = OverviewLayout.layout(w, h, w / (h - 90f), count)
                assertTrue("cols * cardW fits $w x $h count $count", l.cols * l.cardW + (l.cols - 1) * OverviewLayout.GAP <= w - 40f + 0.001f || w < 600f)
                assertTrue("card wide enough $w x $h count $count: ${l.cardW}", l.cardW >= 160f)
                assertTrue("aspect $w x $h count $count: ${l.cardW / l.cardH}", l.cardW / l.cardH > 0.79f)
                assertTrue(l.cols in 1..count.coerceAtLeast(1))
            }
        }
    }

    @Test
    fun hasTwoColumnsOnPhones() {
        assertEquals(2, OverviewLayout.layout(390f, 844f, 0.5f, 6).cols)
        // A single tab has one column (the web clamps cols to the count).
        assertEquals(1, OverviewLayout.layout(360f, 640f, 0.5f, 1).cols)
    }

    @Test
    fun cardsSitCentredInsideTheWindow() {
        val layout = OverviewLayout.layout(1270f, 798f, 890f / 704f, 2)
        val first = OverviewLayout.cardRect(1270f, 798f, layout, 0)
        val second = OverviewLayout.cardRect(1270f, 798f, layout, 1)
        assertClose(40f + (1190f - (2 * 400f + 17f)) / 2f, first[0], "left of the first card")
        assertClose(first[0] + 400f + 17f, second[0], "left of the second card")
        assertClose(OverviewLayout.HEADER + OverviewLayout.PAD_TOP, first[1], "top")
        assertClose(400f, first[2], "width")
        assertClose(316f, first[3], "height")
    }
}
