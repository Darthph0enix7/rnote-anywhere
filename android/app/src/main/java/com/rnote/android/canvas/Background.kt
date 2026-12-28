package com.rnote.android.canvas

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Page background: colour, pattern and page borders, in document coordinates. A port of
 * web/src/editor/background.ts. Only reads the settings; they are changed as JSON elsewhere.
 */
@Serializable
class PageStyle(private val format: Format, private val background: Background) {
    @Serializable
    class Color(val r: Double, val g: Double, val b: Double, val a: Double) {
        fun toArgb(): Int {
            fun byte(v: Double) = (v.coerceIn(0.0, 1.0) * 255).roundToInt()
            return (byte(a) shl 24) or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
        }
    }

    @Serializable
    class Format(
        val width: Double,
        val height: Double,
        @SerialName("border_color") val borderColor: Color,
        @SerialName("show_borders") val showBorders: Boolean,
        @SerialName("show_origin_indicator") val showOrigin: Boolean,
    )

    @Serializable
    class Background(
        val color: Color,
        val pattern: String,
        @SerialName("pattern_size") val size: List<Double>,
        @SerialName("pattern_color") val patternColor: Color,
        /** Thickness of lines and dots. Desktop Rnote ignores it. */
        @SerialName("pattern_width") val width: Double = 1.0,
    )

    val pageColor get() = background.color.toArgb()

    /** Multiples of [step] whose mark, reaching [extent] further, can touch the range. */
    private inline fun multiples(from: Double, to: Double, step: Double, extent: Double, use: (Double) -> Unit) {
        if (!(step > 0)) return
        var k = floor((from - extent) / step)
        while (k * step <= to) use(k++ * step)
    }

    /** Page colour and pattern. Borders and the origin are drawn over the tiles, sharp at every zoom. */
    fun drawBackground(canvas: Canvas, area: Box, scale: Double) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = pageColor
        canvas.drawRect(area.x0.toFloat(), area.y0.toFloat(), area.x1.toFloat(), area.y1.toFloat(), paint)
        drawPattern(canvas, area, scale)
    }

    /** The lines between the pages. [scale] is in dp per document unit, so they keep their size on screen. */
    fun drawBorders(canvas: Canvas, area: Box, scale: Double) {
        if (!format.showBorders) return
        val path = Path()
        multiples(area.x0, area.x1, format.width, 1.0) { path.line(it, area.y0, it, area.y1) }
        multiples(area.y0, area.y1, format.height, 1.0) { path.line(area.x0, it, area.x1, it) }
        canvas.drawPath(path, line(format.borderColor.toArgb(), 2 / scale))
    }

    private fun drawPattern(canvas: Canvas, area: Box, scale: Double) {
        val (sx, sy) = background.size
        val lineWidth = 0.5 * background.width
        val dotSize = 1.5 * background.width
        val hexagonHeight = 2 * background.width
        val isometric = background.pattern.startsWith("isometric")
        val width = if (isometric) sy * sqrt(3.0) else sx
        val finest = if (background.pattern == "lines" || isometric) sy else minOf(sx, sy)
        // Finer patterns would only be a grey haze, and slow to draw
        if (background.pattern == "none" || !(finest * scale >= MIN_SPACING_PX)) return

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = background.patternColor.toArgb()
        val path = Path()
        fun rect(x: Double, y: Double, w: Double, h: Double) =
            canvas.drawRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), paint)
        when (background.pattern) {
            "lines", "grid" -> {
                multiples(area.y0, area.y1, sy, lineWidth) { rect(area.x0, it, area.x1 - area.x0, lineWidth) }
                if (background.pattern == "grid") {
                    multiples(area.x0, area.x1, sx, lineWidth) { rect(it, area.y0, lineWidth, area.y1 - area.y0) }
                }
            }
            "dots" -> {
                val r = (dotSize / 3).toFloat()
                multiples(area.y0, area.y1, sy, dotSize) { y ->
                    multiples(area.x0, area.x1, sx, dotSize) { x ->
                        path.addRoundRect(x.toFloat(), y.toFloat(), (x + dotSize).toFloat(), (y + dotSize).toFloat(), r, r, Path.Direction.CW)
                    }
                }
                canvas.drawPath(path, paint)
            }
            "isometric_dots" -> {
                multiples(area.y0, area.y1, sy, sy) { y ->
                    multiples(area.x0, area.x1, width, width) { x ->
                        path.hexagon(x, y, hexagonHeight)
                        path.hexagon(x + width / 2, y + sy / 2, hexagonHeight)
                    }
                }
                canvas.drawPath(path, paint)
            }
            "isometric_grid" -> {
                val o = lineWidth / 2
                multiples(area.x0, area.x1, width / 2, lineWidth) { path.line(it + o, area.y0, it + o, area.y1) }
                multiples(area.y0, area.y1, sy, sy) { y ->
                    multiples(area.x0, area.x1, width, width) { x ->
                        path.line(x + o, y, x + o + width, y + sy)
                        path.line(x + o, y + sy, x + o + width, y)
                    }
                }
                canvas.drawPath(path, line(paint.color, lineWidth))
            }
        }
    }

    /** The cross at the origin of the document. It has the same size on screen at every zoom level. */
    fun drawOrigin(canvas: Canvas, scale: Double) {
        if (!format.showOrigin) return
        val r = (ORIGIN_SIZE - ORIGIN_LINE_WIDTH) / 2 / scale
        val path = Path()
        path.line(-r, -r, r, r)
        path.line(-r, r, r, -r)
        val paint = line(ORIGIN_COLOR, ORIGIN_LINE_WIDTH / scale)
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawPath(path, paint)
    }

    private fun line(color: Int, width: Double) = Paint(Paint.ANTI_ALIAS_FLAG).also {
        it.style = Paint.Style.STROKE
        it.color = color
        it.strokeWidth = width.toFloat()
    }

    private fun Path.line(x0: Double, y0: Double, x1: Double, y1: Double) {
        moveTo(x0.toFloat(), y0.toFloat())
        lineTo(x1.toFloat(), y1.toFloat())
    }

    private fun Path.hexagon(x: Double, y: Double, height: Double) {
        val half = sqrt(3.0) / 4 * height
        moveTo((x + half).toFloat(), (y + height).toFloat())
        lineTo((x + 2 * half).toFloat(), (y + 0.75 * height).toFloat())
        lineTo((x + 2 * half).toFloat(), (y + 0.25 * height).toFloat())
        lineTo((x + half).toFloat(), y.toFloat())
        lineTo(x.toFloat(), (y + 0.25 * height).toFloat())
        lineTo(x.toFloat(), (y + 0.75 * height).toFloat())
        close()
    }

    companion object {
        private const val MIN_SPACING_PX = 3
        private const val ORIGIN_SIZE = 17
        private const val ORIGIN_LINE_WIDTH = 1.5
        private const val ORIGIN_COLOR = 0xFF26A269.toInt()
        private val json = Json { ignoreUnknownKeys = true }

        /** From [com.rnote.android.engine.Engine.documentConfig]. */
        fun parse(config: String): PageStyle = json.decodeFromString(config)
    }
}
