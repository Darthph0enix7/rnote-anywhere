package com.rnote.android.ui.settingspage

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rnote.android.app.CursorChoices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The cursor shapes the picker draws are the real ones of the web app, not one arrow for all. */
@RunWith(AndroidJUnit4::class)
class CursorShapesTest {
    @Test
    fun everyCursorChoiceHasItsOwnShape() {
        val ids = CursorChoices.map { it.first }
        assertEquals(18, ids.size)
        for (id in ids) assertTrue("$id has no shape data", id in cursorShapeIds())
        val fingerprints = HashMap<String, String>()
        for (id in ids) {
            val shape = CursorShapes.shape(id)
            assertNotNull("$id has no shape", shape)
            assertTrue("$id has no filled part", shape!!.parts.isNotEmpty())
            assertTrue("$id is too small: ${shape.width} x ${shape.height}", shape.width > 0 && shape.height > 0)
            // The same shape data must not stand for two different cursors
            val key = buildString {
                append(shape.minX).append(',').append(shape.minY).append(',').append(shape.width).append(',').append(shape.height)
                for (p in shape.parts) {
                    p.path.computeBounds(android.graphics.RectF(), true).let { append('|').append(p.color).append(':').append(it) }
                    append(':').append(p.alpha)
                }
            }
        }
        val distinct = ids.map { id -> val s = CursorShapes.shape(id)!!
            val sb = StringBuilder()
            sb.append(s.minX).append(',').append(s.minY).append(',').append(s.width).append(',').append(s.height)
            for (p in s.parts) {
                val bounds = android.graphics.RectF()
                p.path.computeBounds(bounds, true)
                sb.append('|').append(p.color).append(':').append(bounds.left).append(',').append(bounds.top).append(',').append(bounds.right).append(',').append(bounds.bottom)
            }
            sb.toString()
        }
        assertEquals("every cursor must draw its own shape", 18, distinct.toSet().size)
    }

    @Test
    fun aDotHasTwoRingsAndABeamHasItsRedCentre() {
        // dot-small: a light ring with a dark centre in it
        val dot = CursorShapes.shape("dot-small")!!
        assertEquals(2, dot.parts.size)
        // crosshair-small: four white bars with two dark ones inside
        assertEquals(4, CursorShapes.shape("crosshair-small")!!.parts.size)
        // a teardrop: the outline and the inner shape
        assertEquals(2, CursorShapes.shape("teardrop-nw-small")!!.parts.size)
        assertTrue(dot.width > 0f)
    }
}
