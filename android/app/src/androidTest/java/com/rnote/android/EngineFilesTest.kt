package com.rnote.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rnote.android.engine.Native
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EngineFilesTest {
    private val assets = InstrumentationRegistry.getInstrumentation().context.assets

    @Test
    fun fixturesSurviveRewriting() {
        val files = assets.list("")!!.filter { it.endsWith(".rnote") }
        assertTrue(files.isNotEmpty())
        for (file in files) {
            val once = Native.rewrite(assets.open(file).readBytes())
            assertArrayEquals(file, once, Native.rewrite(once))
        }
    }

    @Test
    fun damagedFileIsAnException() {
        assertThrows(RuntimeException::class.java) { Native.rewrite(byteArrayOf(1, 2, 3)) }
    }
}
