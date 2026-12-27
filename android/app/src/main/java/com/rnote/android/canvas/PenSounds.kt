package com.rnote.android.canvas

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Pen and typewriter sounds, with the same files and rules as the web app and desktop Rnote. Shared by all
 * open notes. Nothing is loaded before sounds are turned on, and a missing sound never disturbs drawing.
 * Only for the main thread.
 */
internal class PenSounds private constructor(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()
    private var brush: AudioTrack? = null
    private var brushFrames = 0
    private var brushRate = 0
    private val stopBrush = Runnable { quietly { brush?.pause() } }

    /** Load everything, so that the first stroke is not silent. */
    fun prepare() {
        if (pool != null) return
        val pool = SoundPool.Builder().setMaxStreams(8).setAudioAttributes(attributes).build()
        this.pool = pool
        quietly {
            for (file in context.assets.list(FOLDER).orEmpty()) {
                val name = file.removeSuffix(".wav")
                if (name != "brush") context.assets.openFd("$FOLDER/$file").use { ids[name] = pool.load(it, 1) }
            }
        }
        thread(name = "brush sound") { quietly { loadBrush() } }
    }

    /** Not in the pool, because that can not begin in the middle of a sound. */
    private fun loadBrush() {
        val file = context.assets.open("$FOLDER/brush.wav").use { it.readBytes() }
        // Written by make-sounds.py: mono, 16 bit, with a header of 44 bytes
        val rate = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN).getInt(24)
        val size = file.size - HEADER
        val track = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(size)
            .build()
        track.write(file, HEADER, size)
        main.post {
            brushFrames = size / 2
            brushRate = rate
            brush = track
        }
    }

    fun marker() = play(numbered("marker", Random.nextInt(MARKER_COUNT)))

    /** To be called for every movement of the brush. It gets silent when the pen rests. */
    fun brush() {
        val track = brush ?: return
        main.removeCallbacks(stopBrush)
        main.postDelayed(stopBrush, BRUSH_TIMEOUT_MS)
        if (track.playState == AudioTrack.PLAYSTATE_PLAYING) return
        quietly {
            track.setPlaybackHeadPosition((BRUSH_STARTS.random() * brushRate).toInt().coerceIn(0, brushFrames - 1))
            track.setLoopPoints(0, brushFrames, -1)
            track.play()
        }
    }

    val brushPlays get() = brush?.playState == AudioTrack.PLAYSTATE_PLAYING
    val isLoaded get() = brush != null && ids.isNotEmpty()

    /** No key means pasted or composed text. */
    fun key(key: String?) {
        for ((name, delay) in soundsForKey(key)) if (delay == 0L) play(name) else main.postDelayed({ play(name) }, delay)
    }

    private fun play(name: String) {
        pool?.play(ids[name] ?: return, 1f, 1f, 1, 0, 1f)
    }

    private inline fun quietly(work: () -> Unit) {
        try {
            work()
        } catch (e: Exception) {
            Log.w("PenSounds", "A sound can not be played.", e)
        }
    }

    companion object {
        private const val FOLDER = "sounds"
        private const val HEADER = 44
        private const val MARKER_COUNT = 15
        private const val KEY_COUNT = 30
        private const val BRUSH_TIMEOUT_MS = 600L
        private const val LINEFEED_DELAY_MS = 200L

        /** Places in the brush recording where a stroke begins, in seconds. */
        private val BRUSH_STARTS = listOf(0.0, 0.91, 4.129, 6.0, 8.56)

        private var shared: PenSounds? = null
        fun of(context: Context) = shared ?: PenSounds(context.applicationContext).also { shared = it }

        private fun numbered(name: String, index: Int) = "${name}_${index.toString().padStart(2, '0')}"

        /** The sounds for a key, with their delay in ms. */
        fun soundsForKey(key: String?, pick: (Int) -> Int = Random::nextInt): List<Pair<String, Long>> {
            if (key == "Enter") return listOf("typewriter_bell" to 0L, "typewriter_linefeed" to LINEFEED_DELAY_MS)
            val types = key == null || key.codePointCount(0, key.length) == 1 || key in setOf("Backspace", "Delete", "Tab")
            return listOf((if (types) numbered("typewriter", pick(KEY_COUNT)) else "typewriter_thump") to 0L)
        }
    }
}
