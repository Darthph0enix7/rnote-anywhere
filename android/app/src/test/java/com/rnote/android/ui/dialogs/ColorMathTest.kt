package com.rnote.android.ui.dialogs

import com.rnote.android.ui.settings.RnoteColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorMathTest {
    @Test
    fun hexRoundTrip() {
        assertEquals("#3584e4", gnomeColor(0x3584e4).toHtml())
        assertEquals("#112233", RnoteColor(0x11 / 255f, 0x22 / 255f, 0x33 / 255f).toHtml())
        assertEquals("#11223380", RnoteColor(0x11 / 255f, 0x22 / 255f, 0x33 / 255f, 0x80 / 255f).toHtml())
        assertEquals(RnoteColor(1f, 0f, 0f, 1f), parseHexAlpha("#f00"))
        val half = parseHexAlpha("#0000ff80")!!
        assertEquals(0f, half.r)
        assertEquals(1f, half.b)
        assertEquals(0x80 / 255f, half.a, 0.001f)
        assertNull(parseHexAlpha("#12"))
        assertNull(parseHexAlpha("nope"))
        assertEquals("#ff0000", parseHexAlpha("#ff0000")!!.toHtml())
    }

    @Test
    fun hsvConversions() {
        val red = rgbToHsv(RnoteColor(1f, 0f, 0f))
        assertEquals(0f, red.h, 0.01f)
        assertEquals(1f, red.s, 0.01f)
        assertEquals(1f, red.v, 0.01f)
        assertEquals(120f, rgbToHsv(RnoteColor(0f, 1f, 0f)).h, 0.01f)
        assertEquals(240f, rgbToHsv(RnoteColor(0f, 0f, 1f)).h, 0.01f)
        val (r, g, b) = hsvToRgb(240f, 1f, 1f)
        assertEquals(0f, r, 0.001f)
        assertEquals(0f, g, 0.001f)
        assertEquals(1f, b, 0.001f)
        val grey = rgbToHsv(RnoteColor(0.5f, 0.5f, 0.5f))
        assertEquals(0f, grey.s, 0.001f)
        assertEquals(0.5f, grey.v, 0.001f)
        for (h in listOf(0f, 37f, 120f, 200f, 300f, 359f)) {
            val rgb = hsvToRgb(h, 0.7f, 0.8f)
            val back = rgbToHsv(RnoteColor(rgb.first, rgb.second, rgb.third))
            assertEquals(h, back.h, 0.5f)
            assertEquals(0.7f, back.s, 0.01f)
            assertEquals(0.8f, back.v, 0.01f)
        }
    }

    @Test
    fun alphaAndNormalize() {
        assertEquals(50, alphaPercent(RnoteColor(1f, 1f, 1f, 0.5f)))
        assertEquals(0, alphaPercent(RnoteColor(1f, 1f, 1f, 0f)))
        assertEquals(100, alphaPercent(RnoteColor(1f, 1f, 1f, 2f)))
        val n = normalizeColor(RnoteColor(-1f, 2f, 0.5f, 0.5f), alpha = false)
        assertEquals(0f, n.r)
        assertEquals(1f, n.g)
        assertEquals(1f, n.a)
    }

    @Test
    fun customColorsAreNewestFirstAtMostEight() {
        var list = emptyList<RnoteColor>()
        for (i in 0 until 10) list = addCustomColor(list, RnoteColor(i / 10f, 0f, 0f))
        assertEquals(8, list.size)
        assertEquals(RnoteColor(0.9f, 0f, 0f), list.first())
        assertEquals(RnoteColor(0.2f, 0f, 0f), list.last())
        val moved = addCustomColor(list, RnoteColor(0.2f, 0f, 0f))
        assertEquals(RnoteColor(0.2f, 0f, 0f), moved.first())
        assertEquals(8, moved.size)
        val exact = addCustomColorExact(list, RnoteColor(0f, 1f, 0f))
        assertEquals(8, exact.size)
        assertEquals(RnoteColor(0f, 1f, 0f), exact.last())
        assertEquals(list, addCustomColorExact(list, RnoteColor(0.9f, 0f, 0f)))
    }

    @Test
    fun gnomeColorsAreRecognised() {
        assertTrue(isGnomeColor(gnomeColor(0x3584e4)))
        assertFalse(isGnomeColor(RnoteColor(0.1f, 0.2f, 0.3f)))
        assertEquals(9, GnomePalette.size)
        assertEquals(5, GnomePalette[0].shades.size)
    }
}
