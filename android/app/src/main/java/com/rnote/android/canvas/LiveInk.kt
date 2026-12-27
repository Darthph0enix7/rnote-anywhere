package com.rnote.android.canvas

import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import androidx.graphics.lowlatency.LowLatencyCanvasView
import kotlin.math.ceil
import kotlin.math.floor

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

/**
 * Shows the stroke that is being drawn without waiting for the next frame: in the front buffer, which
 * the display reads directly. It lies above the whole window.
 */
class FrontBuffer(context: Context) {
    val view = LowLatencyCanvasView(context)

    /** The user can turn it off, because some devices show it badly. */
    var enabled = true

    /** The visible part of the drawing area, and what the interface covers of it. In pixels of the view. */
    @Volatile var clip = Rect()
    @Volatile var covered: List<Rect> = emptyList()

    // Shared with the drawing thread
    private val lock = Any()
    private var stroke: LiveStroke? = null
    private var dirty: Box? = null
    private var requests = 0
    @Volatile private var frames = 0

    init {
        view.setRenderCallback(object : LowLatencyCanvasView.Callback {
            override fun onRedrawRequested(canvas: Canvas, width: Int, height: Int) {
                canvas.drawColor(Color.TRANSPARENT, BlendMode.CLEAR)
            }

            override fun onDrawFrontBufferedLayer(canvas: Canvas, width: Int, height: Int) = paint(canvas)
        })
    }

    /** Whether it can show this stroke. If the device never drew what was asked for, it does not work there. */
    fun accepts(stroke: LiveStroke) =
        enabled && view.isAttachedToWindow && stroke.opacity >= 1 && !stroke.belowInk && (frames > 0 || requests < 20)

    fun show(stroke: LiveStroke, added: DrawList, tail: DrawList) {
        synchronized(lock) {
            this.stroke = stroke
            for (list in listOfNotNull(stroke.tail, added, tail)) {
                val box = list.box
                if (!list.isEmpty && box != null) dirty = dirty?.union(box) ?: box
            }
            if (!added.isEmpty) stroke.settled += added
            stroke.tail = tail
            requests++
        }
        view.renderFrontBufferedLayer()
    }

    /** Hides it together with the next frame of the window. */
    fun clear() {
        synchronized(lock) {
            stroke = null
            dirty = null
        }
        view.clear()
    }

    /** Only repaints what changed: the old tail, the new ink and the new tail. */
    private fun paint(canvas: Canvas) {
        synchronized(lock) {
            frames++
            val stroke = stroke ?: return
            val area = dirty ?: return
            dirty = null
            val p = stroke.placement
            val saved = canvas.save()
            canvas.clipRect(clip)
            for (rect in covered) canvas.clipOutRect(rect)
            canvas.clipRect(
                floor(area.x0 * p.scale - p.left).toInt() - 2, floor(area.y0 * p.scale - p.top).toInt() - 2,
                ceil(area.x1 * p.scale - p.left).toInt() + 2, ceil(area.y1 * p.scale - p.top).toInt() + 2,
            )
            canvas.drawColor(Color.TRANSPARENT, BlendMode.CLEAR)
            p.applyTo(canvas)
            val margin = 3 / p.scale
            val around = Box(area.x0 - margin, area.y0 - margin, area.x1 + margin, area.y1 + margin)
            for (list in stroke.settled) if (list.box?.intersects(around) != false) list.draw(canvas)
            stroke.tail?.draw(canvas)
            canvas.restoreToCount(saved)
        }
    }
}
