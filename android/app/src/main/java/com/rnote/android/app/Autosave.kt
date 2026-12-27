package com.rnote.android.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface SaveState {
    data object Saved : SaveState
    data object Waiting : SaveState
    data object Saving : SaveState
    data class Failed(val error: Exception) : SaveState
}

/**
 * Decides when a note is written: a pause after the last change, but not later than [longest] after the
 * first one. There is only one write at a time. A failed one is tried again after a growing pause.
 *
 * Only for the main thread. Times are in ms.
 */
class Autosave(
    private val scope: CoroutineScope,
    private val pause: () -> Long,
    private val longest: () -> Long,
    private val clock: () -> Long,
    private val onState: (SaveState) -> Unit,
    /** Writes the document as it is now. Throws if that failed. */
    private val write: suspend () -> Unit,
) {
    private val lock = Mutex()
    private var timer: Job? = null
    private var changes = 0
    private var written = 0
    private var firstChange = 0L
    private var failures = 0
    private var failure: SaveState.Failed? = null
    private var closed = false

    val unsaved get() = changes != written

    fun changed() {
        if (closed) return
        if (!unsaved) firstChange = clock()
        changes++
        // A running write schedules the next one itself
        if (!lock.isLocked) schedule()
    }

    /** Write now. Returns whether everything is saved. */
    suspend fun flush(): Boolean {
        repeat(5) {
            if (!writeNow()) return false
            if (!unsaved) return true
        }
        return false
    }

    /** A write that is running is finished. */
    fun close() {
        closed = true
        timer?.cancel()
    }

    private fun schedule() {
        timer?.cancel()
        if (closed) return
        val wait = if (failures > 0) (RETRY_MS shl (failures - 1).coerceAtMost(10)).coerceAtMost(MAX_RETRY_MS)
        else minOf(pause(), firstChange + longest() - clock()).coerceAtLeast(0)
        onState(failure ?: SaveState.Waiting)
        timer = scope.launch {
            delay(wait)
            timer = null
            writeNow()
        }
    }

    private suspend fun writeNow(): Boolean {
        val done = lock.withLock {
            timer?.cancel()
            timer = null
            if (!unsaved) return true
            val version = changes
            onState(SaveState.Saving)
            try {
                withContext(NonCancellable) { write() }
                written = version
                firstChange = clock()
                failures = 0
                failure = null
            } catch (e: Exception) {
                failures++
                failure = SaveState.Failed(e)
            }
            failure == null
        }
        if (!closed) if (unsaved) schedule() else onState(SaveState.Saved)
        return done
    }

    private companion object {
        const val RETRY_MS = 2000L
        const val MAX_RETRY_MS = 60_000L
    }
}
