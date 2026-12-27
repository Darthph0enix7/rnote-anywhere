package com.rnote.android.canvas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import com.rnote.android.engine.Engine
import com.rnote.android.engine.Picture
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.floor

/** An area of pixels. Its left upper corner is [left], [top] in the document enlarged by [scale]. */
class Raster(val scale: Double, val left: Long, val top: Long, val width: Int, val height: Int) {
    val area get() = Box(left / scale, top / scale, (left + width) / scale, (top + height) / scale)
}

/** What a stroke looks like. Can be drawn on any thread, on a canvas in document coordinates. */
sealed interface Shape {
    fun draw(canvas: Canvas, raster: Raster, area: Box)
}

private class CommandShape(private var data: DoubleArray?) : Shape {
    // Decoded by the first thread that needs it, not by the main thread
    private val list by lazy { DrawList.decode(data!!).also { data = null } }

    override fun draw(canvas: Canvas, raster: Raster, area: Box) = list.draw(canvas, area)
}

private class ImageShape(private val source: ImageSource, private val place: DoubleArray) : Shape {
    override fun draw(canvas: Canvas, raster: Raster, area: Box) = source.draw(canvas, raster, place)
}

/** The content of an image, which never changes. Its pixels are made when they are needed first. */
private class ImageSource(private val picture: Picture?) : AutoCloseable {
    private class Rendered(val key: List<Double>, val bitmap: Bitmap, val left: Long, val top: Long)

    private var closed = false
    @Volatile private var pixels: Bitmap? = null
    @Volatile private var rendered: Rendered? = null

    override fun close() = synchronized(this) {
        closed = true
        picture?.close()
        Memory.remove(this)
        dropPixels()
    }

    fun dropPixels() {
        pixels = null
        rendered = null
    }

    /** [place] is from [Engine.imagePlacement]. */
    fun draw(canvas: Canvas, raster: Raster, place: DoubleArray) {
        val done = picture != null && runCatching {
            if (place[10] == 1.0) drawSvg(canvas, raster, place) else drawBitmap(canvas, place)
        }.isSuccess
        if (done) return
        canvas.save()
        canvas.concat(DrawList.matrix(place))
        canvas.drawRect(target(place), Paint().apply { color = Color.argb(64, 200, 60, 60) })
        canvas.restore()
    }

    private fun target(p: DoubleArray) = RectF(-p[6].toFloat(), -p[7].toFloat(), p[6].toFloat(), p[7].toFloat())

    private fun drawBitmap(canvas: Canvas, place: DoubleArray) {
        val bitmap = synchronized(this) {
            if (closed) return
            pixels ?: run {
                val width = place[8].toInt()
                val height = place[9].toInt()
                val buffer = ByteBuffer.allocateDirect(width * height * 4)
                picture!!.copyPixels(buffer)
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                    it.copyPixelsFromBuffer(buffer)
                    it.setHasMipMap(true)
                    pixels = it
                }
            }
        }
        Memory.use(this, bitmap.allocationByteCount)
        canvas.save()
        canvas.concat(DrawList.matrix(place))
        canvas.drawBitmap(bitmap, null, target(place), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        canvas.restore()
    }

    /** Drawn exactly at the pixels of the screen, so that text in PDF pages is sharp at every zoom. */
    private fun drawSvg(canvas: Canvas, raster: Raster, p: DoubleArray) {
        val s = raster.scale
        val hw = p[6]
        val hh = p[7]
        val corners = listOf(-hw to -hh, hw to -hh, hw to hh, -hw to hh)
        val xs = corners.map { (x, y) -> s * (p[0] * x + p[2] * y + p[4]) }
        val ys = corners.map { (x, y) -> s * (p[1] * x + p[3] * y + p[5]) }
        var left = floor(xs.min()).toLong()
        var top = floor(ys.min()).toLong()
        var right = ceil(xs.max()).toLong()
        var bottom = ceil(ys.max()).toLong()
        // The whole page at once if it is not too large, because many tiles need it
        val whole = (right - left).toDouble() * (bottom - top) <= MAX_WHOLE_PIXELS
        if (!whole) {
            left = maxOf(left, raster.left)
            top = maxOf(top, raster.top)
            right = minOf(right, raster.left + raster.width)
            bottom = minOf(bottom, raster.top + raster.height)
        }
        if (right <= left || bottom <= top) return
        val width = (right - left).toInt()
        val height = (bottom - top).toInt()

        fun render(): Bitmap {
            val kx = 2 * hw / p[8]
            val ky = 2 * hh / p[9]
            val transform = doubleArrayOf(
                s * p[0] * kx, s * p[1] * kx, s * p[2] * ky, s * p[3] * ky,
                s * (p[4] - p[0] * hw - p[2] * hh) - left, s * (p[5] - p[1] * hw - p[3] * hh) - top,
            )
            val buffer = ByteBuffer.allocateDirect(width * height * 4)
            picture!!.draw(transform, width, height, buffer)
            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(buffer) }
        }

        val result = synchronized(this) {
            if (closed) return
            if (!whole) Rendered(emptyList(), render(), left, top)
            else {
                val key = p.asList() + s
                rendered?.takeIf { it.key == key } ?: Rendered(key, render(), left, top).also { rendered = it }
            }
        }
        if (whole) Memory.use(this, result.bitmap.allocationByteCount)
        canvas.save()
        canvas.setMatrix(Matrix())
        canvas.drawBitmap(result.bitmap, (result.left - raster.left).toFloat(), (result.top - raster.top).toFloat(), null)
        canvas.restore()
    }

    /** Limits the pixels of all images together. The ones not used for the longest time go first. */
    private object Memory {
        private const val MAX_BYTES = 128L shl 20
        private val used = LinkedHashMap<ImageSource, Int>(16, 0.75f, true)

        @Synchronized
        fun use(source: ImageSource, bytes: Int) {
            used[source] = bytes
            var total = used.values.sumOf { it.toLong() }
            val oldest = used.entries.iterator()
            while (total > MAX_BYTES && oldest.hasNext()) {
                val (other, size) = oldest.next()
                if (other === source) break
                total -= size
                other.dropPixels()
                oldest.remove()
            }
        }

        @Synchronized
        fun remove(source: ImageSource) {
            used.remove(source)
        }
    }

    private companion object {
        const val MAX_WHOLE_PIXELS = 6_000_000.0
    }
}

/** The shapes of a document. Only for the main thread, but the shapes can be passed on. */
class Shapes(private val engine: Engine) : AutoCloseable {
    private val shapes = HashMap<Long, Shape>()
    private val images = HashMap<Long, ImageSource>()

    operator fun get(stroke: Long): Shape = shapes.getOrPut(stroke) {
        engine.strokeCommands(stroke)?.let(::CommandShape) ?: run {
            val source = images.getOrPut(stroke) { ImageSource(runCatching { engine.picture(stroke) }.getOrNull()) }
            ImageShape(source, engine.imagePlacement(stroke)!!)
        }
    }

    /** The stroke changed. Images only move, so their content is kept. */
    fun forget(stroke: Long) {
        shapes.remove(stroke)
    }

    /** Forget everything. It can be used again afterwards. */
    override fun close() {
        shapes.clear()
        images.values.forEach(ImageSource::close)
        images.clear()
    }
}
