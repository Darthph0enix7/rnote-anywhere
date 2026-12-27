package com.rnote.android.ui.overview

import android.app.ActivityManager
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.LocalRnoteContentColor
import com.rnote.android.ui.theme.LocalRnoteMotion
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteShadows
import com.rnote.android.ui.theme.RnoteType
import com.rnote.android.ui.theme.rnoteShadow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One tab of the overview, the same fields the tab bar shows. */
data class OverviewTab(
    val id: Int,
    val title: String,
    val dirty: Boolean = false,
)

/** Counts how often a card is composed; the tests read it to check that a zoom does not
 * compose the overview again in every frame. */
internal object OverviewProbe {
    var cardComposes: Int = 0
    var bodyComposes: Int = 0
}

private const val RADIUS = 11f

/** All pictures together have at most this many pixels, which is 32 MB. */
private const val MAX_PICTURE_PIXELS = 8_000_000f

/** Where the flying picture is at one end of its way, in overview pixels: the page at its
 * place or the card at its place, with the clipped part of the page that shows in it. */
private data class ZoomFrame(
    val tx: Float,
    val ty: Float,
    /** Uniform scale of the page. */
    val scale: Float,
    /** Width of the clipped part of the page picture, in its own (unscaled) pixels. */
    val clipW: Float,
    val clipH: Float,
    /** Corner radius of the clip, unscaled. */
    val radius: Float,
)

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun ZoomFrame.lerpTo(to: ZoomFrame, t: Float): ZoomFrame = ZoomFrame(
    lerp(tx, to.tx, t),
    lerp(ty, to.ty, t),
    lerp(scale, to.scale, t),
    lerp(clipW, to.clipW, t),
    lerp(clipH, to.clipH, t),
    lerp(radius, to.radius, t),
)

/** A rounded rectangle of [clipW] by [clipH] at the origin: the `inset(... round r)` clip-path of the web. */
private class InsetShape(private val clipW: Float, private val clipH: Float, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(
            RoundRect(
                rect = Rect(Offset.Zero, Size(clipW.coerceAtLeast(0f), clipH.coerceAtLeast(0f))),
                cornerRadius = CornerRadius(radius.coerceAtLeast(0f), radius.coerceAtLeast(0f)),
            ),
        )
}

/**
 * All open notes as pictures, like AdwTabOverview on desktop and the web app's
 * `Overview.svelte`: a layer over the whole window with the tab count (or a search
 * field), the cards of the open tabs and the New Tab button. On opening the page
 * shrinks from its place in the window into its card; on closing the chosen card
 * grows back to the page. The window below never moves and is not composed differently.
 *
 * [pageBounds] is the area of the page in the window, in dp relative to the overview.
 * [thumbnail] makes the picture of a tab: it is called from the composition's
 * coroutine scope with the picture size in pixels and may suspend. [activeId] is the
 * tab the page shows. [onDismiss] is called when the layer has gone: the caller
 * removes the overlay then (while leaving, the layer stays composed but ignores input;
 * with motion off in the system everything changes at once).
 *
 * Back (Escape in the web app) closes the search field first, then the overview.
 * The overlay takes the area of its parent, so place it over the whole window.
 */
@Composable
fun TabOverview(
    tabs: List<OverviewTab>,
    activeId: Int,
    pageBounds: Rect,
    thumbnail: suspend (id: Int, width: Int, height: Int) -> Bitmap?,
    onSelect: (Int) -> Unit,
    onClose: (Int) -> Unit,
    onNewTab: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    val motion = LocalRnoteMotion.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var leaving by remember { mutableStateOf(false) }

    val pictures = remember { mutableStateMapOf<Int, Bitmap>() }
    var pictureKey by remember { mutableStateOf("") }
    val memoryClass = remember(context) {
        context.getSystemService(ActivityManager::class.java)?.memoryClass ?: 192
    }
    val maxPixels = minOf(MAX_PICTURE_PIXELS, (memoryClass * 1024L * 1024L / 4).toFloat() / max(1, tabs.size))

    // The bounds of the cards, in window pixels as the layout places them: an incomplete last
    // row starts at the first column, so the arithmetic of OverviewLayout.cardRect does not
    // find the card where the grid puts it.
    val cardBounds = remember { mutableStateMapOf<Int, Rect>() }
    var overviewOrigin by remember { mutableStateOf(Offset.Zero) }

    // Motion state, as the web's `fly`, `fade`, `close`, `choose` and `newTab`.
    // `zoomId` is the tab whose page picture flies between the page and its card.
    var zoomId by remember { mutableStateOf<Int?>(null) }
    var zoomFrom by remember { mutableStateOf<ZoomFrame?>(null) }
    var zoomTo by remember { mutableStateOf<ZoomFrame?>(null) }
    var zoomRunning by remember { mutableStateOf(false) }
    val zoomT = remember { Animatable(0f) }
    val zoomAlpha = remember { Animatable(1f) }
    val body = remember { Animatable(if (motion.enabled) 0f else 1f) }
    var zoomJob by remember { mutableStateOf<Job?>(null) }
    val pagePictures = remember { mutableStateMapOf<Int, Bitmap>() }

    val tabsNow by rememberUpdatedState(tabs)
    val pageNow by rememberUpdatedState(pageBounds)

    suspend fun pagePicture(id: Int): Bitmap? {
        pagePictures[id]?.let { return it }
        val dpr = density.density
        val w = (pageBounds.width * dpr).roundToInt().coerceAtLeast(1)
        val h = (pageBounds.height * dpr).roundToInt().coerceAtLeast(1)
        val bitmap = try {
            thumbnail(id, w, h)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (bitmap != null) pagePictures[id] = bitmap
        return bitmap
    }

    fun endZoom() {
        zoomJob?.cancel()
        zoomJob = null
        zoomId = null
        zoomRunning = false
    }

    fun frameNow(): ZoomFrame? {
        val from = zoomFrom ?: return null
        val to = zoomTo ?: return null
        return from.lerpTo(to, zoomT.value)
    }

    /** The body fades out (closing) or in (opening) over [time]; [done] runs when it is gone. */
    fun fade(out: Boolean, time: Int, done: () -> Unit) {
        val target = if (out) 0f else 1f
        if (time == 0) {
            scope.launch { body.snapTo(target) }
            done()
            return
        }
        scope.launch {
            body.animateTo(target, tween(time, easing = RnoteMotion.TabEase))
            done()
        }
    }

    /**
     * The picture of [id] flies between the page and its card over [RnoteMotion.OVERVIEW_MS],
     * while the body fades the other way over the same time. The picture's opacity changes in
     * the first quarter when opening and the last quarter when closing, as the web shows the
     * page below the tool bars. Turning around mid-way starts from where the picture is.
     */
    fun fly(id: Int, toPage: Boolean, done: () -> Unit) {
        val time = if (motion.enabled) RnoteMotion.OVERVIEW_MS else 0
        if (time == 0) {
            endZoom()
            done()
            return
        }
        val dpr = density.density
        val pageRect = Rect(
            pageNow.left * dpr, pageNow.top * dpr,
            pageNow.right * dpr, pageNow.bottom * dpr,
        )
        val cardRect = cardBounds[id]
        val pagePicture = pagePictures[id]
        if (!pageRect.isEmpty && cardRect != null && !cardRect.isEmpty && pagePicture != null) {
            val atPage = ZoomFrame(pageRect.left, pageRect.top, 1f, pageRect.width, pageRect.height, 0f)
            val s = max(cardRect.width / pageRect.width, cardRect.height / pageRect.height)
            val atCard = ZoomFrame(cardRect.left, cardRect.top, s, cardRect.width / s, cardRect.height / s, RADIUS / s)
            val turning = zoomId == id && zoomRunning && zoomFrom != null && zoomTo != null
            val from = if (turning) frameNow() else null
            val startAlpha = if (turning) zoomAlpha.value else if (toPage) 1f else 0f
            zoomJob?.cancel()
            val job = scope.launch {
                zoomT.snapTo(0f)
                zoomAlpha.snapTo(startAlpha)
                zoomId = id
                zoomFrom = from ?: (if (toPage) atCard else atPage)
                zoomTo = if (toPage) atPage else atCard
                zoomRunning = true
                val transform = launch { zoomT.animateTo(1f, tween(time, easing = RnoteMotion.TabEase)) }
                val alpha = launch {
                    // Opening: the picture is transparent at first and fades in over the first
                    // quarter. Closing: it stays over the page, then fades out over the last.
                    delay((if (toPage) time * 3 / 4 else 0).toLong())
                    zoomAlpha.animateTo(if (toPage) 0f else 1f, tween(time / 4))
                }
                transform.join()
                alpha.cancel()
                zoomId = null
                zoomRunning = false
                zoomAlpha.snapTo(1f)
                if (!toPage) done()
            }
            zoomJob = job
        }
        fade(toPage, time, done)
    }

    fun close() {
        if (leaving) return
        leaving = true
        val id = activeId
        scope.launch {
            val picture = pagePicture(id)
            withFrameNanos { }
            if (picture != null) fly(id, true, onDismiss) else fade(true, if (motion.enabled) RnoteMotion.OVERVIEW_MS else 0, onDismiss)
        }
    }

    fun choose(id: Int) {
        if (leaving) return
        leaving = true
        if (id != activeId) onSelect(id)
        scope.launch {
            val picture = pagePicture(id)
            withFrameNanos { }
            withFrameNanos { }
            if (picture != null) fly(id, true, onDismiss) else fade(true, if (motion.enabled) RnoteMotion.OVERVIEW_MS else 0, onDismiss)
        }
    }

    fun newTab() {
        if (leaving) return
        leaving = true
        onNewTab()
        endZoom()
        fade(true, if (motion.enabled) RnoteMotion.TAB_MS else 0, onDismiss)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { overviewOrigin = it.boundsInWindow().topLeft },
    ) {
        OverviewProbe.bodyComposes++
        val width = maxWidth.value
        val height = maxHeight.value
        val shown = remember(tabs, query) {
            val q = query.trim().lowercase()
            if (q.isEmpty()) tabs else tabs.filter { it.title.lowercase().contains(q) }
        }
        val aspect = if (pageBounds.height > 0f) pageBounds.width / pageBounds.height else width / max(1f, height - 90f)
        val layout = remember(width, height, aspect, shown.size) {
            OverviewLayout.layout(width, height, aspect, shown.size)
        }

        // One picture per tab, made at the size the card shows it, like the web's `take`.
        // Again when the cards change size or a tab appears or goes (not only when the count
        // changes: closing one and opening another must not be missed); the pictures of
        // closed tabs are dropped.
        val ids = tabs.map { it.id }
        LaunchedEffect(layout.cardW, layout.cardH, pageBounds.width, pageBounds.height, ids) {
            val dpr = density.density
            val cover = max(layout.cardW / max(1f, pageBounds.width), layout.cardH / max(1f, pageBounds.height))
            val limit = sqrt(maxPixels / (max(1f, pageBounds.width * dpr) * max(1f, pageBounds.height * dpr)))
            val factor = minOf(cover, limit) * dpr
            val key = "${layout.cardW},${layout.cardH},${pageBounds.width},${pageBounds.height}"
            val changed = pictureKey.isNotEmpty() && pictureKey != key
            pictureKey = key
            pictures.keys.toList().filter { it !in ids }.forEach { pictures.remove(it) }
            pagePictures.keys.toList().filter { it !in ids }.forEach { pagePictures.remove(it) }
            for (tab in tabs) {
                if (!changed && pictures.containsKey(tab.id)) continue
                if (changed) pictures.remove(tab.id)
                val w = (pageBounds.width * factor).roundToInt().coerceAtLeast(1)
                val h = (pageBounds.height * factor).roundToInt().coerceAtLeast(1)
                val bitmap = try {
                    thumbnail(tab.id, w, h)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (bitmap != null) pictures[tab.id] = bitmap
            }
        }

        // Back closes the search field first, then the overview; while the overview is leaving
        // it stays consumed, so it never reaches the app below (the web stops its key there).
        BackHandler(enabled = true) {
            if (leaving) {
                // the layer is on its way out: ignore the key
            } else if (searching) {
                searching = false
                query = ""
            } else {
                close()
            }
        }

        // Opening: the page shrinks from its place into the active card while the body fades in.
        LaunchedEffect(Unit) {
            if (!motion.enabled) return@LaunchedEffect
            withFrameNanos { }
            val picture = pagePicture(activeId)
            if (picture != null) fly(activeId, false) { }
            else fade(false, RnoteMotion.OVERVIEW_MS) { }
        }

        val processing = leaving
        Box(modifier = Modifier.fillMaxSize().testTag("overview")) {
            // The input of the layer, after `inert={overviewOpen && !overviewLeaving}` and
            // `.overview.leaving { pointer-events: none }` of App.svelte and Overview.svelte:
            // while the overview is open a full-size layer takes every touch (also in the empty
            // places of the header and beside the cards), so nothing reaches the app below; while
            // it is leaving the layer is not there any more, the touches reach the app below and
            // the body below drops its click modifiers so that they are not hit on the way out.
            // The layer sits after the body and before the flying picture, so the pen draws on
            // the page while the card grows back to it.
            if (processing) {
                // Nothing here: the layer is not there any more and touches reach the app below
                // (the body's buttons and cards lost their click modifiers for the same reason).
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("overview-sink")
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent().changes.forEach { it.consume() }
                                }
                            }
                        },
                )
            }
            // The body: header, cards, New Tab. It takes no input while leaving.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = body.value }
                    .background(colors.appBg),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    OverviewHeader(
                        count = tabs.size,
                        searching = searching,
                        query = query,
                        enabled = !processing,
                        onQuery = { query = it },
                        onToggleSearch = {
                            searching = !searching
                            if (!searching) query = ""
                        },
                        onClose = { close() },
                    )
                    val scroll = rememberScrollState()
                    val gridWidth = (layout.cols * layout.cardW + (layout.cols - 1) * OverviewLayout.GAP).dp
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            // While leaving the grid scrolls nowhere: a scrollable still takes
                            // the drags and taps of its area, which have to go to the page below.
                            .then(if (processing) Modifier else Modifier.verticalScroll(scroll))
                            .padding(top = OverviewLayout.PAD_TOP.dp, bottom = OverviewLayout.BOTTOM.dp),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Column(
                            modifier = Modifier.width(gridWidth),
                            verticalArrangement = Arrangement.spacedBy(OverviewLayout.GAP.dp),
                        ) {
                            val rows = shown.chunked(max(1, layout.cols))
                            for ((rowIndex, row) in rows.withIndex()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(OverviewLayout.GAP.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    for (tab in row) {
                                        val active = tab.id == activeId
                                        val cardRequester = remember(tab.id) { BringIntoViewRequester() }
                                        // The opening scrolls to the active card (block: nearest).
                                        LaunchedEffect(tab.id, rowIndex) {
                                            if (active) cardRequester.bringIntoView()
                                        }
                                        val flying = zoomId == tab.id && zoomRunning
                                        Card(
                                            tab = tab,
                                            active = active,
                                            picture = pictures[tab.id],
                                            hidden = flying,
                                            closeHidden = flying,
                                            enabled = !processing,
                                            width = layout.cardW,
                                            height = layout.cardH,
                                            modifier = Modifier.bringIntoViewRequester(cardRequester),
                                            onBounds = { rect ->
                                                cardBounds[tab.id] = rect.translate(-overviewOrigin.x, -overviewOrigin.y)
                                            },
                                            onOpen = { choose(tab.id) },
                                            onClose = { onClose(tab.id) },
                                        )
                                    }
                                    // The places of the columns that the last row does not fill
                                    // are not laid out: the row starts at the first column.
                                    for (unused in row.size until layout.cols) {
                                        Spacer(Modifier.width(layout.cardW.dp))
                                    }
                                }
                            }
                            if (shown.isEmpty()) {
                                Text(
                                    text = "No tabs found.",
                                    style = RnoteType.body,
                                    color = colors.textDim,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                                )
                            }
                        }
                    }
                }
                NewTabButton(
                    onClick = { newTab() },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
                    enabled = !leaving,
                )
            }

            // The flying page picture, after the body so that it is over the cards while it
            // flies: the page at its place shrinking into its card (opening) or the card
            // growing back to the page (closing), as the web's `.ov-zoom`. Its size stays the
            // page; the place and the uniform scale are all in graphicsLayer, so nothing is
            // laid out again each frame.
            val flyId = zoomId
            val from = zoomFrom
            val to = zoomTo
            val flyBitmap = if (flyId != null) (pagePictures[flyId] ?: pictures[flyId]) else null
            if (motion.enabled && flyId != null && from != null && to != null && flyBitmap != null && !pageBounds.isEmpty) {
                val pageW = pageBounds.width
                val pageH = pageBounds.height
                val image = flyBitmap.asImageBitmap()
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .size(pageW.dp, pageH.dp)
                        // `zoomT.value` is read only in the layer block: a read during
                        // composition would compose the whole overview again in every frame of
                        // the zoom. In the block only the layer is drawn again.
                        .graphicsLayer {
                            val frame = from.lerpTo(to, zoomT.value)
                            translationX = frame.tx
                            translationY = frame.ty
                            scaleX = frame.scale
                            scaleY = frame.scale
                            transformOrigin = TransformOrigin(0f, 0f)
                            alpha = zoomAlpha.value
                            clip = true
                            shape = InsetShape(frame.clipW, frame.clipH, frame.radius)
                        }
                        .testTag("overview-zoom"),
                )
            }
        }
    }
}

/** A frame wait for Compose; declared here so the file does not need the runtime import in every call. */
private suspend fun withFrameNanos(block: (Long) -> Unit) {
    androidx.compose.runtime.withFrameNanos(block)
}

@Composable
private fun OverviewHeader(
    count: Int,
    searching: Boolean,
    query: String,
    enabled: Boolean,
    onQuery: (String) -> Unit,
    onToggleSearch: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(RnoteDimens.headerHeight)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // While leaving, no button: `RnoteIconButton` stays clickable when it is disabled (a
        // disabled Compose button still takes its hits), so it would swallow the touch that has
        // to reach the app below. The icon is drawn the same way without a button.
        if (enabled) {
            RnoteIconButton(
                icon = "search",
                contentDescription = "Search tabs",
                onClick = onToggleSearch,
                selected = searching,
                iconSize = 18.dp,
                visualSize = 40.dp,
                testTag = "overview-search-toggle",
            )
        } else {
            IconButtonPlaceholder(icon = "search", selected = searching, contentDescription = "Search tabs", testTag = "overview-search-toggle")
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (searching) {
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(RnoteDimens.tap)
                        .clip(shape)
                        .background(colors.surface)
                        .border(1.dp, colors.border, shape)
                        .semantics { contentDescription = "Search tabs" }
                        .testTag("overview-search"),
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 14.08.sp, color = colors.text),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(horizontal = 10.dp)) {
                            if (query.isEmpty()) Text(text = "Search tabs", style = RnoteType.hint, color = colors.textDim)
                            inner()
                        }
                    },
                )
            } else {
                Text(
                    text = if (count == 1) "1 Tab" else "$count Tabs",
                    style = RnoteType.dialogTitle,
                    color = colors.text,
                    maxLines = 1,
                    modifier = Modifier.testTag("overview-count"),
                )
            }
        }
        if (enabled) {
            RnoteIconButton(
                icon = "close",
                contentDescription = "Close Tab Overview",
                onClick = onClose,
                iconSize = 18.dp,
                visualSize = 40.dp,
                testTag = "overview-close",
            )
        } else {
            IconButtonPlaceholder(icon = "close", contentDescription = "Close Tab Overview", testTag = "overview-close")
        }
    }
}

/**
 * The same icon button as `RnoteIconButton` for a compact 40 dp visual, drawn without any
 * click: the 48 dp box the touch target would be, the icon centred in it. Used while the
 * overview is leaving, where a touch must reach the app below.
 */
@Composable
private fun IconButtonPlaceholder(
    icon: String,
    contentDescription: String,
    testTag: String,
    selected: Boolean = false,
) {
    val colors = LocalRnoteColors.current
    Box(
        modifier = Modifier
            .sizeIn(minWidth = RnoteDimens.tap, minHeight = RnoteDimens.tap)
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(RnoteDimens.radiusControl))
                .background(if (selected) colors.selected else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            RnoteIcon(name = icon, size = 18.dp, tint = LocalRnoteContentColor.current)
        }
    }
}

@Composable
private fun Card(
    tab: OverviewTab,
    active: Boolean,
    picture: Bitmap?,
    hidden: Boolean,
    closeHidden: Boolean,
    enabled: Boolean,
    width: Float,
    height: Float,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onBounds: (Rect) -> Unit = {},
) {
    OverviewProbe.cardComposes++
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(RADIUS.dp)
    Column(
        modifier = modifier
            .width(width.dp)
            .testTag("overview-card-${tab.id}"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height.dp)
                .rnoteShadow(
                    radius = RADIUS.dp,
                    layers = RnoteShadows.Shadow1,
                )
                .drawBehind {
                    // The ring of `.ov-thumb`: 1 px in the border colour, 2 px in the accent for
                    // the active card, drawn outside the card and so not under the picture.
                    val stroke = if (active) 2.dp.toPx() else 1.dp.toPx()
                    val r = RADIUS.dp.toPx()
                    drawRoundRect(
                        color = if (active) colors.accent else colors.border,
                        topLeft = Offset(-stroke / 2f, -stroke / 2f),
                        size = Size(size.width + stroke, size.height + stroke),
                        cornerRadius = CornerRadius(r + stroke / 2f, r + stroke / 2f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(stroke),
                    )
                }
                .clip(shape)
                .background(colors.desk)
                .onGloballyPositioned { onBounds(it.boundsInWindow()) }
                .then(
                    // A disabled clickable still takes the hits of its area: while the overview
                    // is leaving there is no click at all, so the touch reaches the page below.
                    if (enabled) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClickLabel = tab.title + (if (tab.dirty) ", unsaved changes" else ""),
                            role = Role.Button,
                            onClick = onOpen,
                        )
                    } else {
                        Modifier
                    },
                )
                .semantics { if (active) contentDescription = "Current tab: ${tab.title}" }
                .testTag("overview-thumb-${tab.id}"),
        ) {
            if (!hidden && picture != null) {
                // Like the web's `object-fit: cover; object-position: 0 0`: the top left corner
                // of the page fills the card and what does not fit is cut off.
                Image(
                    bitmap = picture.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopStart,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (!closeHidden) {
                CardCloseButton(
                    title = tab.title,
                    enabled = enabled,
                    onClick = onClose,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .testTag("overview-close-${tab.id}"),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(OverviewLayout.TITLE.dp)
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (tab.dirty) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(colors.accentStrong)
                        .testTag("overview-dot-${tab.id}"),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = tab.title,
                style = RnoteType.tabTitle,
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("overview-title-${tab.id}"),
            )
        }
    }
}

/**
 * The close button of a card after `.ov-close` of the web: a dark circle, `rgb(40 40 44 / 85
 * %)`, 34 dp for touch, 6 dp from the top right corner, with a white cross, and a 48 dp
 * touch target around it.
 */
@Composable
private fun CardCloseButton(
    title: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(RnoteDimens.tap)
            .clip(CircleShape)
            .then(
                if (enabled) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            )
            .semantics { contentDescription = "Close $title" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 6.dp, end = 6.dp)
                .size(34.dp)
                .clip(CircleShape)
                .background(com.rnote.android.ui.theme.rgba(40, 40, 44, 0.85f)),
            contentAlignment = Alignment.Center,
        ) {
            RnoteIcon(name = "close", size = 14.dp, tint = Color.White)
        }
    }
}

@Composable
private fun NewTabButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier = modifier
            .height(RnoteDimens.tap)
            .rnoteShadow(RnoteDimens.radiusButton, RnoteShadows.Shadow1)
            .clip(shape)
            .background(colors.accent)
            .then(
                if (enabled) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 18.dp)
            .testTag("overview-new"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        RnoteIcon(name = "tab-new", size = 18.dp, tint = Color.White)
        Text(text = "New Tab", style = TextStyle(fontSize = 15.04.sp, fontWeight = FontWeight.Bold), color = Color.White)
    }
}