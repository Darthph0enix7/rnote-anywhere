package com.rnote.android.ui.overview

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Sizes of the cards in the tab overview, the same as `web/src/ui/overview-layout.ts`. */
object OverviewLayout {
    const val HEADER = 47f
    const val PAD_TOP = 10f

    /** Room for the New Tab button below the last row. */
    const val BOTTOM = 84f
    const val GAP = 17f
    const val TITLE = 28f
    private const val CARD_MAX = 400f
    private const val CARD_MIN = 200f

    data class Layout(val cardW: Float, val cardH: Float, val cols: Int)

    /**
     * Card width, height and columns. [width] and [height] are the window in dp, [aspect] the
     * width of the page area divided by its height (the card has that shape), [count] the
     * number of shown tabs.
     */
    fun layout(width: Float, height: Float, aspect: Float, count: Int): Layout {
        val narrow = width < 600f
        val room = width - 2f * (if (narrow) 20f else 40f)
        val wanted = if (count <= 1) 1 else if (count <= 4) 2 else if (count <= 9) 3 else 4
        val cols = if (narrow) 2 else max(1, min(wanted, floor((room + GAP) / (CARD_MIN + GAP)).toInt()))
        val rows = max(1, ceil(count / cols.toFloat()).toInt())
        val ratio = min(2f, max(0.8f, if (aspect > 0f) aspect else 1f))
        val widest = min(CARD_MAX, floor((room - GAP * (cols - 1)) / cols))
        // All rows fit the window if the cards do not get too small for that; otherwise they scroll.
        val rowHeight = (height - HEADER - PAD_TOP - BOTTOM - GAP * (rows - 1)) / rows - TITLE
        val cardW = min(widest, max(if (narrow) widest else CARD_MIN, floor(rowHeight * ratio)))
        return Layout(cardW, (cardW / ratio).roundToInt().toFloat(), max(1, min(cols, count)))
    }

    /** Where the card at [index] sits in a window of [width] by [height] dp, relative to the overview. */
    fun cardRect(width: Float, height: Float, layout: Layout, index: Int): FloatArray {
        val cols = max(1, layout.cols)
        val row = index / cols
        val col = index % cols
        val margin = if (width < 600f) 20f else 40f
        val rowWidth = cols * layout.cardW + (cols - 1) * GAP
        val left = margin + (width - 2f * margin - rowWidth) / 2f + col * (layout.cardW + GAP)
        val top = HEADER + PAD_TOP + row * (layout.cardH + TITLE + GAP)
        return floatArrayOf(left, top, layout.cardW, layout.cardH)
    }
}
