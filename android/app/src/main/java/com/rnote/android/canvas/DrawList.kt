package com.rnote.android.canvas

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path

/** An area in document coordinates. */
class Box(val x0: Double, val y0: Double, val x1: Double, val y1: Double) {
    val isEmpty get() = x0 >= x1 || y0 >= y1
    fun intersects(b: Box) = x0 < b.x1 && b.x0 < x1 && y0 < b.y1 && b.y0 < y1
    fun contains(b: Box) = x0 <= b.x0 && y0 <= b.y0 && x1 >= b.x1 && y1 >= b.y1
    fun union(b: Box) = Box(minOf(x0, b.x0), minOf(y0, b.y0), maxOf(x1, b.x1), maxOf(y1, b.y1))
    fun intersection(b: Box) = Box(maxOf(x0, b.x0), maxOf(y0, b.y0), minOf(x1, b.x1), minOf(y1, b.y1))
    fun sameAs(b: Box) = x0 == b.x0 && y0 == b.y0 && x1 == b.x1 && y1 == b.y1

    companion object {
        fun of(v: DoubleArray, i: Int = 0) = Box(v[i], v[i + 1], v[i + 2], v[i + 3])
    }
}

/** Drawing commands of the engine, ready for a canvas. The numbers are those of protocol.rs. */
class DrawList private constructor(
    private val steps: List<Step>,
    /** What is painted, or null if it is unknown because of a transform. */
    val box: Box?,
) {
    val isEmpty get() = steps.isEmpty()

    /** With an area, parts that do not touch it may be left out. */
    fun draw(canvas: Canvas, area: Box? = null) {
        for (step in steps) step.draw(canvas, area)
    }

    private fun interface Step {
        fun draw(canvas: Canvas, area: Box?)
    }

    private class Chunk {
        val path = Path()
        var x0 = Double.POSITIVE_INFINITY
        var y0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY
        var y1 = Double.NEGATIVE_INFINITY
        var elements = 0
        fun touches(a: Box) = x0 <= a.x1 && a.x0 <= x1 && y0 <= a.y1 && a.y0 <= y1
    }

    private class Reader(private val data: DoubleArray) {
        private val steps = ArrayList<Step>()
        private var i = 0
        private var known = true
        private var x0 = Double.POSITIVE_INFINITY
        private var y0 = Double.POSITIVE_INFINITY
        private var x1 = Double.NEGATIVE_INFINITY
        private var y1 = Double.NEGATIVE_INFINITY

        private fun next() = data[i++]

        /** Long paths are only split between subpaths, so all chunks filled at once equal the path. */
        private fun chunks(margin: Double, split: Boolean): List<Chunk> {
            var chunk = Chunk()
            val chunks = arrayListOf(chunk)
            var x = 0f
            var y = 0f
            fun point() {
                val px = next()
                val py = next()
                if (px - margin < chunk.x0) chunk.x0 = px - margin
                if (py - margin < chunk.y0) chunk.y0 = py - margin
                if (px + margin > chunk.x1) chunk.x1 = px + margin
                if (py + margin > chunk.y1) chunk.y1 = py + margin
                x = px.toFloat()
                y = py.toFloat()
            }
            repeat(next().toInt()) {
                val op = next().toInt()
                if (split && op == 0 && chunk.elements >= CHUNK_ELEMENTS) {
                    chunk = Chunk()
                    chunks += chunk
                }
                chunk.elements++
                val path = chunk.path
                when (op) {
                    0 -> { point(); path.moveTo(x, y) }
                    1 -> { point(); path.lineTo(x, y) }
                    2 -> { point(); val (ax, ay) = x to y; point(); path.quadTo(ax, ay, x, y) }
                    3 -> {
                        point(); val (ax, ay) = x to y
                        point(); val (bx, by) = x to y
                        point(); path.cubicTo(ax, ay, bx, by, x, y)
                    }
                    4 -> path.close()
                    else -> error("unknown path element $op")
                }
            }
            for (c in chunks) {
                x0 = minOf(x0, c.x0); y0 = minOf(y0, c.y0); x1 = maxOf(x1, c.x1); y1 = maxOf(y1, c.y1)
            }
            return chunks
        }

        private fun color(): Int {
            val rgba = next().toLong()
            return ((rgba and 255 shl 24) or (rgba ushr 8)).toInt()
        }

        fun read(): DrawList {
            while (i < data.size) when (val op = next().toInt()) {
                0 -> steps += Step { canvas, _ -> canvas.save() }
                1 -> steps += Step { canvas, _ -> canvas.restore() }
                2 -> {
                    known = false
                    val matrix = matrix(DoubleArray(6) { next() })
                    steps += Step { canvas, _ -> canvas.concat(matrix) }
                }
                3 -> {
                    val path = chunks(0.0, false)[0].path
                    steps += Step { canvas, _ -> canvas.clipPath(path) }
                }
                4 -> steps += fill()
                5 -> steps += stroke()
                else -> error("unknown drawing command $op")
            }
            return DrawList(steps, if (known) Box(x0, y0, x1, y1) else null)
        }

        private fun fill(): Step {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = color()
            val type = if (next() == 1.0) Path.FillType.EVEN_ODD else Path.FillType.WINDING
            val chunks = chunks(0.0, true)
            for (chunk in chunks) chunk.path.fillType = type
            // Inside a transform the boxes are not in document coordinates
            val placed = known
            return Step { canvas, area ->
                val used = if (area != null && placed) chunks.filter { it.touches(area) } else chunks
                if (used.size == 1) canvas.drawPath(used[0].path, paint)
                else if (used.isNotEmpty()) {
                    // One fill for all, so that translucent ink does not get darker where chunks overlap
                    val path = Path()
                    path.fillType = type
                    for (chunk in used) path.addPath(chunk.path)
                    canvas.drawPath(path, paint)
                }
            }
        }

        private fun stroke(): Step {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.style = Paint.Style.STROKE
            paint.color = color()
            val width = next()
            paint.strokeWidth = width.toFloat()
            paint.strokeCap = CAPS[next().toInt()]
            paint.strokeJoin = JOINS[next().toInt()]
            val miter = next()
            paint.strokeMiter = miter.toFloat()
            val offset = next().toFloat()
            var dashes = FloatArray(next().toInt()) { next().toFloat() }
            // Android needs an even number. Repeating an odd list is what other canvases do.
            if (dashes.size % 2 == 1) dashes += dashes
            if (dashes.isNotEmpty()) paint.pathEffect = DashPathEffect(dashes, offset)
            val path = chunks(width * (if (paint.strokeJoin == Paint.Join.MITER) miter else 1.0), false)[0].path
            // For Android, a width of zero is a line of one pixel instead of nothing
            return Step { canvas, _ -> if (width > 0) canvas.drawPath(path, paint) }
        }
    }

    companion object {
        /** Fills with more elements than this are split into chunks that can be skipped one by one. */
        private const val CHUNK_ELEMENTS = 256
        private val CAPS = arrayOf(Paint.Cap.BUTT, Paint.Cap.ROUND, Paint.Cap.SQUARE)
        private val JOINS = arrayOf(Paint.Join.MITER, Paint.Join.ROUND, Paint.Join.BEVEL)

        fun decode(data: DoubleArray) = Reader(data).read()

        /** From a to f, in the order of the engine. */
        fun matrix(v: DoubleArray) = Matrix().apply {
            setValues(floatArrayOf(v[0].toFloat(), v[2].toFloat(), v[4].toFloat(), v[1].toFloat(), v[3].toFloat(), v[5].toFloat(), 0f, 0f, 1f))
        }
    }
}
