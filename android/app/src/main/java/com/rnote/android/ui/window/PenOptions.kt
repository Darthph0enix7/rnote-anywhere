package com.rnote.android.ui.window

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Limits, labels and helpers for the pen settings, from `web/src/ui/pens.ts` (desktop Rnote). */
internal object PenOptions {
    data class Choice(val id: String, val label: String, val hint: String = "")

    val brushStyles = listOf(
        Choice("marker", "Marker", "Mark underneath other strokes"),
        Choice("solid", "Solid", "Draw solid color strokes"),
        Choice("textured", "Textured", "Draw textured strokes"),
    )

    val pressureCurves = listOf(
        Choice("const", "Constant", "Same width whatever the pressure"),
        Choice("linear", "Linear", "Width follows the pressure"),
        Choice("sqrt", "Square root", "Easier to reach full width"),
        Choice("cbrt", "Cubic root", "Reaches full width very early"),
        Choice("pow2", "Quadratic Parabola", "Needs more pressure to be wide"),
        Choice("pow3", "Cubic Parabola", "Needs much more pressure to be wide"),
    )

    val pathModels = listOf(
        Choice("simple", "Simple", "Produces line segments from the raw input."),
        Choice("curved", "Curved", "Produces smooth, curved segments."),
        Choice("modeled", "Modeled", "Produces a modeled path with physics based algorithms. Results in the best looking handwriting."),
    )

    data class ShapeGroup(val title: String, val items: List<Choice>)

    val shapeGroups = listOf(
        ShapeGroup(
            "Miscellaneous",
            listOf(Choice("line", "Line"), Choice("arrow", "Arrow"), Choice("rectangle", "Rectangle"), Choice("grid", "Grid")),
        ),
        ShapeGroup(
            "Coordinate Systems",
            listOf(
                Choice("coord_system_2d", "2D coordinate system"),
                Choice("coord_system_3d", "3D coordinate system"),
                Choice("quadrant_coord_system_2d", "2D single quadrant coordinate system"),
            ),
        ),
        ShapeGroup("Ellipses", listOf(Choice("ellipse", "Ellipse"), Choice("foci_ellipse", "Ellipse with foci"))),
        ShapeGroup(
            "Curves & Paths",
            listOf(
                Choice("quadbez", "Quadratic bezier curve"),
                Choice("cubbez", "Cubic bezier curve"),
                Choice("polyline", "Polyline"),
                Choice("polygon", "Polygon"),
            ),
        ),
    )

    val brushTextures = listOf(Choice("dots", "Dots"), Choice("bristles", "Bristles"))

    val lineCaps = listOf(Choice("straight", "Straight"), Choice("rounded", "Round"))
    val lineStyles = listOf(
        Choice("solid", "Solid"),
        Choice("dotted", "Dotted"),
        Choice("dashed_narrow", "Dashed (narrow)"),
        Choice("dashed_equidistant", "Dashed (equidistant)"),
        Choice("dashed_wide", "Dashed (wide)"),
    )
    val roughFills = listOf(
        Choice("solid", "Solid"),
        Choice("hachure", "Hachure"),
        Choice("zig_zag", "Zig-Zag"),
        Choice("zig_zag_line", "Zig-Zag Line"),
        Choice("crosshatch", "Crosshatch"),
        Choice("dots", "Dots"),
        Choice("dashed", "Dashed"),
    )
    val constraintRatios = listOf(
        Choice("one_to_one", "1:1"),
        Choice("three_to_two", "3:2"),
        Choice("golden", "Golden Ratio (1:1.618)"),
    )
    val textAlignments = listOf(
        Triple("start", "Align Left", "text-align-start"),
        Triple("center", "Align Center", "text-align-center"),
        Triple("end", "Align Right", "text-align-end"),
        Triple("fill", "Fill", "text-align-fill"),
    )
    val selectorStyles = listOf(
        Triple("polygon", "Select With a Polygon", "pen-selector-polygon"),
        Triple("rectangle", "Select With a Rectangle", "pen-selector-rectangle"),
        Triple("single", "Select One by One", "pen-selector-single"),
        Triple("intersectingpath", "Select Intersecting Path", "pen-selector-intersectingpath"),
    )
    val toolStyles = listOf(
        Triple("verticalspace", "Insert Vertical Space", "pen-tools-verticalspacetool"),
        Triple("offsetcamera", "Move View", "pen-tools-offsetcameratool"),
        Triple("zoom", "Zoom In/Out", "pen-tools-zoomtool"),
        Triple("laser", "Laser", "pen-tools-laser"),
    )
    val eraserStyles = listOf(
        Triple("trash_colliding_strokes", "Trash Strokes", "pen-eraser-trash-colliding-strokes"),
        Triple("split_colliding_strokes", "Split Strokes", "pen-eraser-split-colliding-strokes"),
    )
    val dotDistributions = listOf(
        Choice("Uniform", "Uniform"),
        Choice("Normal", "Normal"),
        Choice("Exponential", "Exponential"),
        Choice("ReverseExponential", "Reverse Exponential"),
    )

    val shapeIcon: Map<String, String> = mapOf(
        "line" to "shapebuilder-line",
        "arrow" to "shapebuilder-arrow",
        "rectangle" to "shapebuilder-rectangle",
        "grid" to "shapebuilder-grid",
        "coord_system_2d" to "shapebuilder-coordsystem2d",
        "coord_system_3d" to "shapebuilder-coordsystem3d",
        "quadrant_coord_system_2d" to "shapebuilder-quadrantcoordsystem2d",
        "ellipse" to "shapebuilder-ellipse",
        "foci_ellipse" to "shapebuilder-fociellipse",
        "quadbez" to "shapebuilder-quadbez",
        "cubbez" to "shapebuilder-cubbez",
        "polyline" to "shapebuilder-polyline",
        "polygon" to "shapebuilder-polygon",
    )

    const val STROKE_WIDTH_MIN = 0.1
    const val STROKE_WIDTH_MAX = 500.0
    const val ERASER_WIDTH_MIN = 1.0
    const val ERASER_WIDTH_MAX = 500.0
    const val DENSITY_MIN = 0.1
    const val DENSITY_MAX = 100.0
    const val FONT_SIZE_MIN = 1.0
    const val FONT_SIZE_MAX = 512.0

    fun clampNumber(value: Double, min: Double, max: Double): Double = value.coerceIn(min, max)

    fun roundTo(value: Double, digits: Int): Double {
        val f = 10.0.pow(digits)
        return (value * f).roundToLong() / f
    }

    /** Parse a number typed by the user; null when it is not a number (`parseNumber` of pens.ts). */
    fun parseNumber(text: String): Double? {
        val t = text.trim().replace(',', '.')
        if (t.isEmpty() || t == "-" || t == "." || !Regex("^-?\\d*(\\.\\d+)?$").matches(t)) return null
        return t.toDoubleOrNull()
    }

    /** The diameter of the dot of a quick width, from 3 to 18 dp. */
    fun dotSize(w: Double, eraser: Boolean): Double {
        val max = if (eraser) 40.0 else 24.0
        val ratio = kotlin.math.ln(1 + w) / kotlin.math.ln(1 + max)
        return (3 + 15 * kotlin.math.min(1.0, ratio)).toFloat().roundToInt().toDouble()
    }
}
