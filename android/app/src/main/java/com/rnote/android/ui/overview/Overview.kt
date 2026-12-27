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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.LocalRnoteMotion
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteShadows
import com.rnote.android.ui.theme.RnoteType
import com.rnote.android.ui.theme.rnoteShadow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Places a child at a pixel position inside its parent; the position may be negative. */
private fun Modifier.offsetPx(x: Float, y: Float): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { placeable.place(x.roundToInt(), y.roundToInt()) }
}

/** One tab of the overview, the same fields the tab bar shows. */
data class OverviewTab(
    val id: Int,
    val title: String,
    val dirty: Boolean = false,
)

private const val RADIUS = 11f

/** All pictures together have at most this many pixels, which is 32 MB. */
private const val MAX_PICTURE_PIXELS = 8_000_000f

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
    /** Tabs whose picture is flying: their picture on the card is hidden, as the web hides it. */
    var flying by remember { mutableStateOf(emptySet<Int>()) }

    val pictures = remember { mutableStateMapOf<Int, Bitmap>() }
    var pictureKey by remember { mutableStateOf("") }
    val memoryClass = remember(context) {
        context.getSystemService(ActivityManager::class.java)?.memoryClass ?: 192
    }
    val maxPixels = minOf(MAX_PICTURE_PIXELS, (memoryClass * 1024L * 1024L / 4).toFloat() / max(1, tabs.size))

    // Motion state: the card grows into the page while zoom goes 0 -> 1; when opening the page
    // shrinks into the card while zoom goes 1 -> 0 over the full page picture.
    val zoom = remember { Animatable(if (motion.enabled) 1f else 0f) }
    val body = remember { Animatable(if (motion.enabled) 0f else 1f) }
    var target by remember { mutableStateOf(activeId) }
    val pagePicture = remember { mutableStateMapOf<Int, Bitmap>() }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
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
        LaunchedEffect(layout.cardW, layout.cardH, pageBounds.width, pageBounds.height, tabs.size) {
            val dpr = density.density
            val cover = max(layout.cardW / max(1f, pageBounds.width), layout.cardH / max(1f, pageBounds.height))
            val limit = sqrt(maxPixels / (max(1f, pageBounds.width * dpr) * max(1f, pageBounds.height * dpr)))
            val factor = minOf(cover, limit) * dpr
            val key = "${layout.cardW},${layout.cardH},${pageBounds.width},${pageBounds.height}"
            val changed = pictureKey.isNotEmpty() && pictureKey != key
            pictureKey = key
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

        // The opening: the picture of the active tab over the whole page at first, shrinking into
        // its card while the body fades in.
        LaunchedEffect(Unit) {
            if (!motion.enabled) return@LaunchedEffect
            val dpr = density.density
            val w = (pageBounds.width * dpr).roundToInt().coerceAtLeast(1)
            val h = (pageBounds.height * dpr).roundToInt().coerceAtLeast(1)
            val bitmap = try {
                thumbnail(activeId, w, h)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (bitmap != null) pagePicture[activeId] = bitmap
            zoom.snapTo(1f)
            zoom.animateTo(0f, tween(RnoteMotion.OVERVIEW_MS, easing = RnoteMotion.TabEase))
        }
        LaunchedEffect(Unit) {
            if (!motion.enabled) return@LaunchedEffect
            body.animateTo(1f, tween(RnoteMotion.OVERVIEW_MS, easing = RnoteMotion.TabEase))
        }

        fun leaveTo(id: Int, select: Boolean) {
            if (leaving) return
            leaving = true
            if (select) onSelect(id)
            target = id
            if (!motion.enabled) {
                onDismiss()
                return
            }
            scope.launch {
                flying = flying + id
                body.animateTo(0f, tween(RnoteMotion.OVERVIEW_MS, easing = RnoteMotion.TabEase))
                zoom.snapTo(0f)
                zoom.animateTo(1f, tween(RnoteMotion.OVERVIEW_MS, easing = RnoteMotion.TabEase))
                onDismiss()
            }
        }

        fun leaveOut() {
            if (leaving) return
            leaving = true
            if (!motion.enabled) {
                onDismiss()
                return
            }
            scope.launch {
                body.animateTo(0f, tween(RnoteMotion.OVERVIEW_MS, easing = RnoteMotion.TabEase))
                onDismiss()
            }
        }

        fun newTab() {
            if (leaving) return
            leaving = true
            onNewTab()
            if (!motion.enabled) {
                onDismiss()
                return
            }
            scope.launch {
                body.animateTo(0f, tween(RnoteMotion.TAB_MS, easing = RnoteMotion.TabEase))
                onDismiss()
            }
        }

        BackHandler(enabled = !leaving) {
            if (searching) {
                searching = false
                query = ""
            } else {
                leaveOut()
            }
        }

        val activeIndex = shown.indexOfFirst { it.id == target }.coerceAtLeast(0)
        val card = OverviewLayout.cardRect(width, height, layout, activeIndex)
        val cardRect = Rect(card[0], card[1], card[0] + card[2], card[1] + card[3])

        Box(modifier = Modifier.fillMaxSize().testTag("overview")) {
            // The body: header, cards, New Tab. It is not interactive while leaving.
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
                        onQuery = { query = it },
                        onToggleSearch = {
                            searching = !searching
                            if (!searching) query = ""
                        },
                        onClose = { leaveOut() },
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(top = OverviewLayout.PAD_TOP.dp, bottom = OverviewLayout.BOTTOM.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = if (width < 600f) 20.dp else 40.dp),
                            verticalArrangement = Arrangement.spacedBy(OverviewLayout.GAP.dp),
                        ) {
                            for (row in shown.chunked(max(1, layout.cols))) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    for (tab in row) {
                                        Card(
                                            tab = tab,
                                            active = tab.id == activeId,
                                            picture = pictures[tab.id],
                                            hidden = tab.id in flying || (tab.id == activeId && pagePicture.containsKey(activeId) && body.value < 1f),
                                            width = layout.cardW,
                                            height = layout.cardH,
                                            onOpen = { leaveTo(tab.id, select = true) },
                                            onClose = { onClose(tab.id) },
                                        )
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

            // The flying page picture, after the body so that it is over the cards while it flies:
            // the page at its place (opening, shrinking to its card) or the card growing to the page
            // (closing). It is a clipped, scaled picture of the active page, as the web's `.ov-zoom`.
            val fly = pagePicture[target] ?: pictures[target]
            if (motion.enabled && fly != null && !pageBounds.isEmpty && (leaving || zoom.value > 0f)) {
                val t = when {
                    leaving -> zoom.value
                    else -> 1f - zoom.value
                }
                val from = if (leaving) cardRect else pageBounds
                val to = if (leaving) pageBounds else cardRect
                val x = from.left + (to.left - from.left) * t
                val y = from.top + (to.top - from.top) * t
                val w = from.width + (to.width - from.width) * t
                val h = from.height + (to.height - from.height) * t
                // After opening the picture is hidden; on leaving the card grows into the page.
                Box(
                    modifier = Modifier
                        .offsetPx(x * density.density, y * density.density)
                        .graphicsLayer { this.alpha = if (leaving) 1f else 1f }
                        .size(w.dp, h.dp)
                        .clip(RoundedCornerShape(RADIUS.dp))
                        .graphicsLayer {
                            scaleX = w / max(1f, pageBounds.width)
                            scaleY = h / max(1f, pageBounds.height)
                            transformOrigin = TransformOrigin(0f, 0f)
                        },
                ) {
                    Image(
                        bitmap = fly.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun OverviewHeader(
    count: Int,
    searching: Boolean,
    query: String,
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
        RnoteIconButton(
            icon = "search",
            contentDescription = "Search tabs",
            onClick = onToggleSearch,
            selected = searching,
            iconSize = 18.dp,
            visualSize = 40.dp,
            testTag = "overview-search-toggle",
        )
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (searching) {
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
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
        RnoteIconButton(
            icon = "close",
            contentDescription = "Close Tab Overview",
            onClick = onClose,
            iconSize = 18.dp,
            visualSize = 40.dp,
            testTag = "overview-close",
        )
    }
}

@Composable
private fun Card(
    tab: OverviewTab,
    active: Boolean,
    picture: Bitmap?,
    hidden: Boolean,
    width: Float,
    height: Float,
    onOpen: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(RADIUS.dp)
    Column(
        modifier = Modifier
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
                    ring = if (active) colors.accent else colors.border,
                    spread = if (active) 1.dp else 0.dp,
                )
                .clip(shape)
                .background(colors.desk)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = tab.title + (if (tab.dirty) ", unsaved changes" else ""),
                    role = Role.Button,
                    onClick = onOpen,
                )
                .semantics { if (active) contentDescription = "Current tab: ${tab.title}" }
                .testTag("overview-thumb-${tab.id}"),
        ) {
            if (!hidden && picture != null) {
                Image(
                    bitmap = picture.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (!hidden) {
                // The close button is a 48 dp touch target at the top right corner of the card.
                RnoteIconButton(
                    icon = "close",
                    contentDescription = "Close ${tab.title}",
                    onClick = onClose,
                    iconSize = 14.dp,
                    visualSize = 24.dp,
                    round = true,
                    tint = Color.White,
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
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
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
