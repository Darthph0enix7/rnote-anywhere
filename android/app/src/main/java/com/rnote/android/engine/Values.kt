package com.rnote.android.engine

import androidx.annotation.Keep
import java.nio.ByteBuffer

// The first four are created by the Rust side with exactly these constructors.

/** What changed since the last call. With [all], the other fields are empty. */
@Keep
class Changes(val all: Boolean, val strokes: LongArray, val damage: DoubleArray)

/** A file, and what is missing in it in plain words. */
@Keep
class Output(val bytes: ByteArray, val problems: Array<String>)

/** RGBA with premultiplied alpha. */
@Keep
class Pixels(val pixels: ByteArray, val width: Int, val height: Int)

@Keep
class Svg(val svg: String, val width: Double, val height: Double)

/** Something that lives in Rust and is freed once. */
abstract class Handle internal constructor(private var raw: Long) : AutoCloseable {
    internal val handle: Long
        get() = synchronized(this) { check(raw != 0L) { "It is closed." }; raw }

    /** Hand it over. It counts as closed afterwards. */
    internal fun release(): Long = synchronized(this) { handle.also { raw = 0 } }

    internal abstract fun free(handle: Long)

    /** Not while another thread still uses it. */
    override fun close() {
        val old = synchronized(this) { raw.also { raw = 0 } }
        if (old != 0L) free(old)
    }
}

/** A document that is not shown. Can be used on any thread. */
class Snapshot internal constructor(handle: Long) : Handle(handle) {
    /** The .rnote file. [fast] makes a larger one, for passing it on to an [Exporter]. */
    fun write(fast: Boolean = false): ByteArray = Native.snapshotWrite(handle, fast)

    override fun free(handle: Long) = Native.snapshotFree(handle)

    companion object {
        /** Slow for large files, so not for the main thread. */
        fun read(file: ByteArray) = Snapshot(Native.snapshotRead(file))
    }
}

/** An image of a document. Can be drawn on any thread. The buffers must be direct ones. */
class Picture internal constructor(handle: Long) : Handle(handle) {
    /** All pixels of a bitmap, RGBA with premultiplied alpha. */
    fun copyPixels(out: ByteBuffer) = Native.pictureCopy(handle, out)

    /** Draw an SVG into an area of pixels. [place] is the transform from SVG units to them, a to f. */
    fun draw(place: DoubleArray, width: Int, height: Int, out: ByteBuffer) = Native.pictureDraw(handle, place, width, height, out)

    override fun free(handle: Long) = Native.pictureFree(handle)
}
