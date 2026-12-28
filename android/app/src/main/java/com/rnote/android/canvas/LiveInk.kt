package com.rnote.android.canvas

import android.graphics.Canvas

/** Where the document is on the view, in pixels. */
class Placement(val scale: Double, val left: Long, val top: Long) {
    fun applyTo(canvas: Canvas) {
        canvas.translate(-left.toFloat(), -top.toFloat())
        canvas.scale(scale.toFloat(), scale.toFloat())
    }
}

/** A stroke that is not part of the tiles yet. */
class LiveStroke(val placement: Placement, val opacity: Double, val belowInk: Boolean) {
    /** Final pieces. The end of the stroke can still change and is replaced every time. */
    val settled = ArrayList<DrawList>()
    var tail: DrawList? = null

    fun draw(canvas: Canvas) {
        // Pieces overlap, so the opacity is applied to the whole
        val saved = if (opacity < 1) canvas.saveLayerAlpha(null, (opacity * 255).toInt()) else canvas.save()
        for (list in settled) list.draw(canvas)
        tail?.draw(canvas)
        canvas.restoreToCount(saved)
    }
}
