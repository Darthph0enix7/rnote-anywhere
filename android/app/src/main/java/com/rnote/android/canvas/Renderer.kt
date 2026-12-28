package com.rnote.android.canvas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.rnote.android.engine.Engine
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToLong
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Draws the document as tiles of 512 x 512 pixels.
 *
 * The main thread collects what a tile shows, other threads draw it. Every tile has two layers: the
 * page with everything below ink, and the ink. A highlighter stroke is shown between them while it is
 * drawn, where it will end up.
 */
class Renderer(private val engine: Engine, private val requestFrame: () -> Unit) {
    private data class Key(val scale: Double, val col: Long, val row: Long)

    private class Layers(val page: Bitmap, val ink: Bitmap?)

    private class Tile(val key: Key) {
        val raster = Raster(key.scale, key.col * TILE, key.row * TILE, TILE, TILE)
        val area = raster.area
        var layers: Layers? = null
        /** Counts what should be shown, and what the layers contain of it. */
        var wanted = 1
        var shown = 0
        var inFlight = false
        /** The only thing that is missing is this stroke, on top of its layer. */
        var append: Long? = null
        var lastUsed = 0
        /** How often drawing this tile failed, and when it is tried again. */
        var failures = 0
        var retryAt = 0L
        val isCurrent get() = shown == wanted

        fun change(added: Long? = null) {
            wanted++
            append = added
        }
    }

    private class Content(val bounds: Box, val style: PageStyle, val zoom: Double, val below: List<Shape>, val ink: List<Shape>)

    private val main = Handler.createAsync(Looper.getMainLooper())
    private val shapes = Shapes(engine)
    private val tiles = HashMap<Key, Tile>()
    private var inFlight = 0
    private var clock = 0
    private var closed = false

    private var style = PageStyle.parse(engine.documentConfig())
    private var bounds = Box.of(engine.documentBounds())
    private var width = 1
    private var height = 1
    private var density = 1.0
    private var tileScale = 1.0
    var deskColor = 0xFFE0E0E3.toInt()

    /** Finished strokes, until all visible tiles contain them, and the one that is being drawn. */
    private val finished = ArrayList<LiveStroke>()
    var live: LiveStroke? = null

    // What the next frame shows
    private var placement = Placement(1.0, 0, 0)
    private var visible = Box(0.0, 0.0, 0.0, 0.0)
    private var current: List<Tile> = emptyList()

    /** Whether everything visible is drawn. */
    var isIdle = false
        private set

    fun close() {
        closed = true
        clearTiles()
        shapes.close()
    }

    private fun clearTiles() {
        for (tile in tiles.values) drop(tile)
        tiles.clear()
        current = emptyList()
    }

    fun resize(width: Int, height: Int, density: Double) {
        this.width = maxOf(1, width)
        this.height = maxOf(1, height)
        this.density = density
        settleZoom()
    }

    fun placement(): Placement {
        val (x, y, zoom) = engine.view()
        // Whole pixels, so that tiles and live ink line up
        return Placement(zoom * density, (x * density).roundToLong(), (y * density).roundToLong())
    }

    /** Draw tiles at the current zoom. While zooming, the old ones are shown scaled instead. */
    fun settleZoom() {
        tileScale = placement().scale
        changed()
    }

    private fun changed() {
        isIdle = false
        requestFrame()
    }

    /**
     * Take over all changes the engine reports. If a stroke was only [added] on top of its layer, it is
     * drawn onto the tiles instead of drawing them again.
     */
    fun update(added: Boolean = false) {
        val changes = engine.takeChanges()
        if (changes.all) {
            clearTiles()
            shapes.close()
        }
        for (stroke in changes.strokes) shapes.forget(stroke)
        val areas = List(changes.damage.size / 4) { Box.of(changes.damage, it * 4) }
        val top = changes.strokes.singleOrNull()?.takeIf { stroke -> added && !changes.all && areas.all { isTopOfLayer(stroke, it) } }
        for (tile in tiles.values) {
            if (areas.none { it.intersects(tile.area) }) continue
            tile.change(top.takeIf { tile.isCurrent && !tile.inFlight })
        }

        val old = bounds
        bounds = Box.of(engine.documentBounds())
        if (!old.sameAs(bounds)) {
            // Fully inside both means that nothing changed for the tile
            for (tile in tiles.values) if (!(old.contains(tile.area) && bounds.contains(tile.area))) tile.change()
        }
        changed()
    }

    private fun isTopOfLayer(stroke: Long, area: Box): Boolean {
        val (below, ink) = strokesIn(area)
        return below.lastOrNull() == stroke || ink.lastOrNull() == stroke
    }

    /** Those below ink and the others, bottom first. */
    private fun strokesIn(area: Box): Pair<List<Long>, List<Long>> {
        val found = engine.strokesIn(area.x0, area.y0, area.x1, area.y1).asList()
        val split = 1 + found[0].toInt()
        return found.subList(1, split) to found.subList(split, found.size)
    }

    /** The page settings changed. */
    fun updateStyle() {
        style = PageStyle.parse(engine.documentConfig())
        for (tile in tiles.values) tile.change()
        heldOverlay = null
        update()
    }

    // Live strokes

    fun finishLive() {
        live?.let { finished += it }
        live = null
        changed()
    }

    fun dropLive() {
        live = null
        finished.clear()
        heldOverlay = null
        changed()
    }

    // Frames

    private class Range(area: Box, scale: Double) {
        val cols = floor(area.x0 * scale / TILE).toLong()..<ceil(area.x1 * scale / TILE).toLong()
        val rows = floor(area.y0 * scale / TILE).toLong()..<ceil(area.y1 * scale / TILE).toLong()
        val count = (cols.last - cols.first + 1) * (rows.last - rows.first + 1)
    }

    /** Decide what the frame shows and let missing tiles be drawn. To be called right before [draw]. */
    fun prepare() {
        clock++
        placement = placement()
        val scale = placement.scale
        // Far away from it there would be too many tiles, or very blurry ones
        if (tileScale / scale !in 0.5..2.0) tileScale = scale
        visible = Raster(scale, placement.left, placement.top, width, height).area.intersection(bounds)
        var pending = false
        var waitUntil = Long.MAX_VALUE
        val now = SystemClock.uptimeMillis()
        val shown = ArrayList<Tile>()
        if (!visible.isEmpty) {
            val range = Range(visible, tileScale)
            for (row in range.rows) for (col in range.cols) {
                val tile = tile(col, row)
                if (!tile.isCurrent) {
                    pending = true
                    // A tile that failed is tried again later. Until then the strokes stay as live ink.
                    if (tile.retryAt > now) waitUntil = minOf(waitUntil, tile.retryAt) else submit(tile)
                }
                if (tile.layers != null) shown += tile
            }
            if (!pending) prepareSurroundings(range)
        }
        current = shown
        isIdle = !pending && tileScale == scale
        if (!pending) finished.clear()
        if (waitUntil != Long.MAX_VALUE) scheduleRetry(waitUntil - now)
        evict()
    }

    private var retryScheduled = false

    private fun scheduleRetry(delayMs: Long) {
        if (retryScheduled) return
        retryScheduled = true
        main.postDelayed({
            retryScheduled = false
            if (!closed) requestFrame()
        }, delayMs.coerceAtLeast(16))
    }

    /** The tiles around the view, so that they are there when the page moves. */
    private fun prepareSurroundings(range: Range) {
        for (row in range.rows.first - 1..range.rows.last + 1) for (col in range.cols.first - 1..range.cols.last + 1) {
            if (row in range.rows && col in range.cols) continue
            if (!Raster(tileScale, col * TILE, row * TILE, TILE, TILE).area.intersects(bounds)) continue
            val tile = tile(col, row)
            if (!tile.isCurrent) submit(tile)
        }
    }

    private fun tile(col: Long, row: Long): Tile {
        val key = Key(tileScale, col, row)
        return tiles.getOrPut(key) { Tile(key) }.also { it.lastUsed = clock }
    }

    private fun content(area: Box, scale: Double): Content {
        val (below, ink) = strokesIn(area)
        return Content(bounds, style, scale / density, below.map { shapes[it] }, ink.map { shapes[it] })
    }

    /** What another thread has to do for the tile. Everything it needs is collected here. */
    private fun work(tile: Tile): () -> Layers? {
        val base = tile.layers
        val added = tile.append
        if (added == null || base == null) {
            val content = content(tile.area, tile.key.scale)
            return { render(tile.raster, content) }
        }
        val shape = shapes[added]
        val below = engine.isBelowInk(added)
        val bounds = bounds
        return { append(tile.raster, base, bounds, shape, below) }
    }

    private fun submit(tile: Tile) {
        // A short queue, so that the page can move on before old requests are done
        if (tile.inFlight || inFlight >= MAX_IN_FLIGHT) return
        val work = work(tile)
        val version = tile.wanted
        tile.inFlight = true
        inFlight++
        pool.execute {
            val result = runCatching(work).onFailure { Log.e(TAG, "A tile could not be drawn.", it) }.getOrNull()
            main.post { accept(tile, version, result) }
        }
    }

    private fun accept(tile: Tile, version: Int, result: Layers?) {
        inFlight--
        tile.inFlight = false
        if (closed || tiles[tile.key] !== tile) {
            // The tile was dropped while it was being drawn
            result?.let { it.page.recycle(); it.ink?.recycle() }
            tile.layers?.let { it.page.recycle(); it.ink?.recycle() }
            tile.layers = null
            return
        }
        if (result == null) {
            // What is drawn or was allocated just now failed. The tile keeps its old picture, and the
            // strokes that are missing stay on screen as live ink until a later attempt succeeds.
            tile.failures++
            tile.append = null
            tile.retryAt = SystemClock.uptimeMillis() + minOf(MAX_RETRY_MS, BASE_RETRY_MS shl tile.failures.coerceAtMost(5))
            Log.e(TAG, "Tile ${tile.key} could not be drawn (attempt ${tile.failures}); trying again.")
            requestFrame()
            return
        }
        tile.failures = 0
        tile.retryAt = 0
        val old = tile.layers
        tile.shown = version
        if (tile.isCurrent) tile.append = null
        tile.layers = result
        if (old != null && old.page !== result.page) old.page.recycle()
        if (old?.ink !== result.ink) old?.ink?.recycle()
        requestFrame()
    }

    private fun drop(tile: Tile) {
        // Another thread may still copy them
        if (!tile.inFlight) tile.layers?.let { it.page.recycle(); it.ink?.recycle() }
        tile.layers = null
    }

    private fun evict() {
        if (tiles.size <= MAX_TILES) return
        remove(tiles.values.sortedBy { it.lastUsed }.take(tiles.size - MAX_TILES).filter { it.lastUsed != clock })
    }

    private fun remove(old: List<Tile>) {
        for (tile in old) {
            drop(tile)
            tiles.remove(tile.key)
        }
    }

    /** Free what is not visible. */
    fun trimMemory() = remove(tiles.values.filter { it.lastUsed != clock })

    /** The last preview of the tool, shown until the tiles contain what it just added. */
    private var heldOverlay: DrawList? = null

    fun draw(canvas: Canvas) {
        canvas.drawColor(deskColor)
        if (!visible.isEmpty) drawDocument(canvas)
        for (stroke in finished) if (!stroke.belowInk) drawStroke(canvas, stroke)
        live?.let { if (!it.belowInk) drawStroke(canvas, it) }
        val overlay = engine.penOverlay()
        if (overlay.isNotEmpty()) {
            val drawn = DrawList.decode(overlay)
            heldOverlay = drawn
            inDocument(canvas) { drawn.draw(it) }
        } else if (!isIdle) {
            // A shape that was just finished would vanish until its tiles are drawn
            heldOverlay?.let { drawn -> inDocument(canvas) { drawn.draw(it) } }
        } else heldOverlay = null
        if (debug) drawDebug(canvas)
    }

    private fun drawDebug(canvas: Canvas) {
        inDocument(canvas) { DrawList.decode(engine.debugOverlay()).draw(it) }
        val (total, inView, selected, trashed) = engine.debugStatistics()
        val lines = listOf(
            "strokes in store: $total", "strokes in current viewport: $inView", "strokes selected: $selected",
            "strokes trashed: $trashed", "tiles: ${tiles.size}",
        )
        val dp = density.toFloat()
        val right = canvas.width - 20 * dp
        // Below the colour bar
        val top = 76 * dp
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xCC1A1A1A.toInt()
        canvas.drawRect(right - 270 * dp, top, right, top + 100 * dp, paint)
        paint.color = 0xFFCCFFFF.toInt()
        paint.typeface = android.graphics.Typeface.MONOSPACE
        paint.textSize = 12 * dp
        paint.textAlign = android.graphics.Paint.Align.RIGHT
        lines.forEachIndexed { i, line -> canvas.drawText(line, right - 10 * dp, top + (22 + i * 17) * dp, paint) }
    }

    /** Shows bounds, hitboxes and positions, for finding problems. */
    var debug = false
        set(value) {
            if (field == value) return
            field = value
            requestFrame()
        }

    private fun drawDocument(canvas: Canvas) {
        drawPage(canvas)
        val others = if (current.size < Range(visible, tileScale).count) substitutes() else emptyList()
        for (tile in others) drawLayer(canvas, tile, tile.layers?.page)
        val between = (finished + listOfNotNull(live)).filter { it.belowInk }
        if (between.isEmpty()) for (tile in others) drawLayer(canvas, tile, tile.layers?.ink)
        for (tile in current) drawLayer(canvas, tile, tile.layers?.page)
        // Borders and the origin keep their size on screen at every zoom, so they are drawn every frame
        inDocument(canvas) {
            it.clipRect(bounds.x0.toFloat(), bounds.y0.toFloat(), bounds.x1.toFloat(), bounds.y1.toFloat())
            style.drawBorders(it, visible, placement.scale / density)
            style.drawOrigin(it, placement.scale / density)
        }
        if (between.isNotEmpty()) {
            for (stroke in between) drawStroke(canvas, stroke)
            // The page of a tile covers other zoom levels, so their ink must not show there either
            canvas.save()
            for (tile in current) canvas.clipOutRect(target(tile))
            for (tile in others) drawLayer(canvas, tile, tile.layers?.ink)
            canvas.restore()
        }
        for (tile in current) drawLayer(canvas, tile, tile.layers?.ink)
    }

    private inline fun inDocument(canvas: Canvas, draw: (Canvas) -> Unit) {
        canvas.save()
        placement.applyTo(canvas)
        draw(canvas)
        canvas.restore()
    }

    private fun drawStroke(canvas: Canvas, stroke: LiveStroke) = inDocument(canvas) {
        it.clipRect(bounds.x0.toFloat(), bounds.y0.toFloat(), bounds.x1.toFloat(), bounds.y1.toFloat())
        stroke.draw(it)
    }

    private val filter = Paint(Paint.FILTER_BITMAP_FLAG)

    private fun target(tile: Tile): RectF {
        val f = placement.scale / tile.key.scale
        val x = tile.raster.left * f - placement.left
        val y = tile.raster.top * f - placement.top
        return RectF(x.toFloat(), y.toFloat(), (x + TILE * f).toFloat(), (y + TILE * f).toFloat())
    }

    private fun drawLayer(canvas: Canvas, tile: Tile, bitmap: Bitmap?) {
        if (bitmap == null || bitmap.isRecycled) return
        val exact = tile.key.scale == placement.scale
        canvas.drawBitmap(bitmap, null, target(tile), if (exact) null else filter)
    }

    /** The page without strokes, with a shadow. It is there before any tile. */
    private fun drawPage(canvas: Canvas) {
        val s = placement.scale
        val blur = 12 * density
        // Only the visible part, because coordinates of huge pages are not exact enough
        val rect = RectF(
            maxOf(bounds.x0 * s - placement.left, -2 * blur).toFloat(),
            maxOf(bounds.y0 * s - placement.top, -2 * blur).toFloat(),
            minOf(bounds.x1 * s - placement.left, width + 2 * blur).toFloat(),
            minOf(bounds.y1 * s - placement.top, height + 2 * blur).toFloat(),
        )
        val paint = Paint()
        paint.color = style.pageColor
        if (rect.left > 0 || rect.top > 0 || rect.right < width || rect.bottom < height) {
            paint.setShadowLayer(blur.toFloat(), 0f, 0f, 0x40000000)
        }
        canvas.drawRect(rect, paint)
    }

    /**
     * Tiles of other zoom levels to show below the current ones, the best last. Levels that would be
     * covered completely are left out.
     */
    private fun substitutes(): List<Tile> {
        val levels = tiles.values
            .filter { it.key.scale != tileScale && it.layers != null && it.area.intersects(visible) }
            .groupBy { it.key.scale }
        val out = ArrayList<Tile>()
        for ((scale, level) in levels.entries.sortedBy { abs(ln(it.key / placement.scale)) }) {
            out.addAll(0, level)
            for (tile in level) tile.lastUsed = clock
            if (level.size >= Range(visible, scale).count) break
        }
        return out
    }

    /** A sharp picture of what the view shows, not larger than the given size. */
    suspend fun thumbnail(maxWidth: Int, maxHeight: Int): Bitmap {
        val p = placement()
        val f = minOf(1.0, maxWidth / width.toDouble(), maxHeight / height.toDouble())
        val raster = Raster(
            p.scale * f, (p.left * f).roundToLong(), (p.top * f).roundToLong(),
            maxOf(1, (width * f).toInt()), maxOf(1, (height * f).toInt()),
        )
        val content = content(raster.area, p.scale)
        val desk = deskColor
        return withContext(pool.asCoroutineDispatcher()) {
            val layers = render(raster, content)
            val out = Bitmap.createBitmap(raster.width, raster.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(desk)
            canvas.drawBitmap(layers.page, 0f, 0f, null)
            layers.ink?.let { canvas.drawBitmap(it, 0f, 0f, null) }
            out
        }
    }

    private companion object {
        const val TILE = 512
        const val TAG = "Renderer"
        /** About 64 MB of bitmaps at most: a page and an ink layer per tile. */
        const val MAX_TILES = 48
        /** A failed tile is tried again after this, longer each time. */
        const val BASE_RETRY_MS = 100L
        const val MAX_RETRY_MS = 2000L
        val THREADS = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 4)
        val MAX_IN_FLIGHT = THREADS * 2
        val pool = Executors.newFixedThreadPool(THREADS) { work ->
            Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY)
                work.run()
            }, "tiles")
        }

        /** Draw on a canvas in document coordinates, inside of the document. */
        inline fun paint(bitmap: Bitmap, raster: Raster, bounds: Box, draw: (Canvas, Box) -> Unit) {
            val inside = raster.area.intersection(bounds)
            if (inside.isEmpty) return
            val canvas = Canvas(bitmap)
            Placement(raster.scale, raster.left, raster.top).applyTo(canvas)
            canvas.clipRect(inside.x0.toFloat(), inside.y0.toFloat(), inside.x1.toFloat(), inside.y1.toFloat())
            draw(canvas, inside)
        }

        fun empty(raster: Raster) = Bitmap.createBitmap(raster.width, raster.height, Bitmap.Config.ARGB_8888)

        fun render(raster: Raster, content: Content): Layers {
            val page = empty(raster)
            paint(page, raster, content.bounds) { canvas, inside ->
                content.style.drawBackground(canvas, inside, content.zoom)
                for (shape in content.below) shape.draw(canvas, raster, inside)
            }
            if (content.ink.isEmpty()) return Layers(page, null)
            val ink = empty(raster)
            paint(ink, raster, content.bounds) { canvas, inside ->
                for (shape in content.ink) shape.draw(canvas, raster, inside)
            }
            return Layers(page, ink)
        }

        fun append(raster: Raster, base: Layers, bounds: Box, shape: Shape, below: Boolean): Layers? {
            val old = if (below) base.page else base.ink
            // A copy can fail when memory is short. Then the tile is drawn again from scratch later.
            val new = if (old == null) empty(raster) else old.copy(Bitmap.Config.ARGB_8888, true) ?: return null
            paint(new, raster, bounds) { canvas, inside -> shape.draw(canvas, raster, inside) }
            return if (below) Layers(new, base.ink) else Layers(base.page, new)
        }
    }
}
