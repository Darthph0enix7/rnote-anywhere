package com.rnote.android.app

import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutosaveTest {
    private val writes = ArrayList<Long>()
    private var state: SaveState = SaveState.Saved
    private var fails = false

    private fun TestScope.autosave(duration: Long = 0) =
        Autosave(backgroundScope, { 1000 }, { 5000 }, { currentTime }, { state = it }) {
            writes += currentTime
            delay(duration)
            if (fails) throw IOException("full")
        }

    @Test
    fun writesAfterAPause() = runTest {
        val autosave = autosave()
        autosave.changed()
        advanceTimeBy(900)
        autosave.changed()
        assertEquals(SaveState.Waiting, state)
        advanceTimeBy(1001)
        assertEquals(listOf(1900L), writes)
        assertEquals(SaveState.Saved, state)
        assertFalse(autosave.unsaved)
    }

    @Test
    fun writesDuringLongWork() = runTest {
        val autosave = autosave()
        repeat(20) {
            autosave.changed()
            advanceTimeBy(500)
        }
        assertEquals(5000L, writes.first())
    }

    @Test
    fun changeDuringAWriteIsWrittenAsWell() = runTest {
        val autosave = autosave(duration = 300)
        autosave.changed()
        advanceTimeBy(1100)
        autosave.changed()
        advanceTimeBy(201)
        assertTrue(autosave.unsaved)
        advanceTimeBy(3000)
        assertEquals(2, writes.size)
        assertEquals(SaveState.Saved, state)
    }

    @Test
    fun failedWriteIsTriedAgainLater() = runTest {
        val autosave = autosave()
        fails = true
        autosave.changed()
        assertFalse(autosave.flush())
        assertTrue(state is SaveState.Failed)
        assertTrue(autosave.unsaved)
        advanceTimeBy(7000)
        assertEquals(listOf(0L, 2000L, 6000L), writes)
        fails = false
        assertTrue(autosave.flush())
        assertEquals(SaveState.Saved, state)
    }

    @Test
    fun flushWaitsForARunningWrite() = runTest {
        val autosave = autosave(duration = 300)
        autosave.changed()
        launch { autosave.flush() }
        runCurrent()
        assertTrue(autosave.flush())
        assertEquals(300L, currentTime)
        assertEquals(1, writes.size)
    }

    @Test
    fun closedOneDoesNothing() = runTest {
        val autosave = autosave()
        autosave.changed()
        autosave.close()
        autosave.changed()
        advanceTimeBy(20_000)
        assertEquals(emptyList<Long>(), writes)
    }
}
