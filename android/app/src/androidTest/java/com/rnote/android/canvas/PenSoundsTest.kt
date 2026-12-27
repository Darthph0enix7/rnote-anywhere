package com.rnote.android.canvas

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PenSoundsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun <T> onMain(work: () -> T): T {
        var out: Result<T>? = null
        instrumentation.runOnMainSync { out = runCatching(work) }
        return out!!.getOrThrow()
    }

    private fun until(what: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 5000
        while (!onMain(check)) {
            assertTrue("Never happened: $what", SystemClock.uptimeMillis() < end)
            SystemClock.sleep(20)
        }
    }

    @Test
    fun keysHaveTheSoundsOfTheWebApp() {
        fun of(key: String?) = PenSounds.soundsForKey(key) { 7 }
        assertEquals(listOf("typewriter_bell" to 0L, "typewriter_linefeed" to 200L), of("Enter"))
        for (key in listOf(null, "a", "é", "Backspace", "Delete", "Tab")) assertEquals(listOf("typewriter_07" to 0L), of(key))
        assertEquals(listOf("typewriter_thump" to 0L), of("ArrowLeft"))
    }

    @Test
    fun allSoundsAreInTheApp() {
        assertEquals(50, context.assets.list("sounds")!!.size)
    }

    @Test
    fun theBrushSoundsWhileItMovesAndOnlyIfTurnedOn() {
        val sounds = onMain { PenSounds.of(context) }
        val editor = onMain { Editor(context) }
        fun sample(x: Double) = doubleArrayOf(x, 100.0, 0.5, SystemClock.uptimeMillis().toDouble())
        fun stroke() = onMain {
            editor.penDown(PenButton.entries.first(), sample(100.0))
            editor.penMove(sample(120.0))
            editor.penUp(sample(140.0))
        }
        try {
            stroke()
            assertEquals(false, onMain { sounds.brushPlays })
            onMain { editor.config = editor.config.replace("\"pen_sounds\":false", "\"pen_sounds\":true") }
            until("the sounds are loaded") { sounds.isLoaded }
            onMain { editor.config = editor.config.replace("\"style\":\"marker\"", "\"style\":\"solid\"") }
            stroke()
            assertTrue("the brush is silent", onMain { sounds.brushPlays })
            until("silent again") { !sounds.brushPlays }
        } finally {
            onMain { editor.close() }
        }
    }
}
