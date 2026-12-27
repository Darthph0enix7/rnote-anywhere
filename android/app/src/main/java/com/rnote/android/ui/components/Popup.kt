package com.rnote.android.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

/** The bounds of a control in window coordinates, so a popup can point to it. */
@Stable
class RnoteAnchor {
    var bounds: Rect by mutableStateOf(Rect.Zero)
    var placed: Boolean by mutableStateOf(false)
}

@Composable
fun rememberRnoteAnchor(): RnoteAnchor = remember { RnoteAnchor() }

/**
 * Where the popup content is in the window, in pixels: the popup has a window
 * of its own (a Compose `Popup`), so `boundsInWindow` of a control inside it
 * is relative to that window. Anchors inside a popup add this offset so that
 * a menu opened from inside a popover still sits at the control.
 */
val LocalRnotePopupOffset = androidx.compose.runtime.staticCompositionLocalOf { androidx.compose.ui.geometry.Offset.Zero }

/**
 * Records the bounds of this control in window coordinates. A control inside
 * a popup (a dropdown of a popover) adds the popup's place in the window.
 */
@Composable
fun Modifier.rnoteAnchor(anchor: RnoteAnchor): Modifier {
    val offset = LocalRnotePopupOffset.current
    return this.onGloballyPositioned {
        anchor.bounds = it.boundsInWindow().translate(offset.x, offset.y)
        anchor.placed = true
    }
}

/** Where a popup sits relative to its anchor. */
enum class PopupPlacement {
    /** Centred under the anchor, like a menu of the header (Menu.svelte). */
    Below,

    /** Under the anchor, left edges in line, like a dropdown list. */
    BelowStart,

    /** Under the anchor, right edges in line, like the palette menu of the colour bar. */
    BelowEnd,

    /** Beside the anchor on its right side (the settings bar of a right-handed user). */
    End,

    /** Beside the anchor on its left side (the settings bar of a left-handed user). */
    Start,

    /** Under the anchor, across the window (the settings bar on a phone). */
    StretchBelow,
}

/** What the content of a popup needs to know to draw itself in its place. */
@Immutable
data class PopupMetrics(
    /** Left edge in window pixels. */
    val left: Int,
    /** Top edge in window pixels. */
    val top: Int,
    /** Room for the card, in pixels. */
    val maxHeight: Int,
    val opensAbove: Boolean,
    /** Centre of the arrow in window pixels (for menus). */
    val arrowCenterX: Int,
)

private val FlipThreshold = 200.dp
/** Room around a popup card for its shadow (Shadow2: 40 dp blur). */
internal val ShadowRoom = 28.dp

/**
 * A popover in its own layer above the window (a Compose `Popup`), anchored to
 * [anchor]. The layout of the window never changes. It closes when a pointer
 * goes down outside it or back is pressed; with motion off it is there at once.
 */
/**
 * The popovers and menus that are open, innermost last: the window asks them
 * to close on Back and Escape before it closes a menu, the sidebar over the
 * page and focus mode, in that order.
 */
val LocalRnotePopups = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.snapshots.SnapshotStateList<() -> Unit>> { androidx.compose.runtime.mutableStateListOf() }

@Composable
fun RnotePopup(
    anchor: RnoteAnchor,
    windowSize: IntSize,
    placement: PopupPlacement,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    gap: Dp = 8.dp,
    margin: Dp = 8.dp,
    maxHeightFraction: Float = 0.7f,
    focusable: Boolean = false,
    dismissOnClickOutside: Boolean = true,
    testTag: String? = null,
    content: @Composable (PopupMetrics) -> Unit,
) {
    if (!anchor.placed) return
    // Back and Escape close the popup (dismissOnBackPress), before anything of the window.
    val popups = LocalRnotePopups.current
    val dismiss = androidx.compose.runtime.rememberUpdatedState(onDismissRequest)
    androidx.compose.runtime.DisposableEffect(popups) {
        val run: () -> Unit = { dismiss.value() }
        popups.add(run)
        onDispose { popups.remove(run) }
    }
    val density = LocalDensity.current
    val a = anchor.bounds
    val m = with(density) { margin.roundToPx() }
    val g = with(density) { gap.roundToPx() }
    val flip = with(density) { FlipThreshold.roundToPx() }
    val w = windowSize.width
    val h = windowSize.height
    // Room around the card for its shadow: the popup window is as large as its content,
    // and a shadow drawn outside the card would be cut off by it.
    val room = with(density) { ShadowRoom.roundToPx() }
    val fixedW = width?.let { with(density) { it.roundToPx() } }
    val anchorLeft = a.left.roundToInt()
    val anchorTop = a.top.roundToInt()
    val anchorRight = a.right.roundToInt()
    val anchorBottom = a.bottom.roundToInt()
    val anchorCenter = a.center.x.roundToInt()

    val metrics: PopupMetrics
    val posX: Int
    val belowRoom: Int
    val aboveRoom: Int
    when (placement) {
        PopupPlacement.Below, PopupPlacement.BelowStart, PopupPlacement.BelowEnd -> {
            val cw = fixedW ?: (w - 2 * m)
            posX = when (placement) {
                PopupPlacement.Below -> (anchorCenter - cw / 2).coerceIn(m, (w - cw - m).coerceAtLeast(m))
                PopupPlacement.BelowStart -> anchorLeft.coerceIn(m, (w - cw - m).coerceAtLeast(m))
                else -> (anchorRight - cw).coerceIn(m, (w - cw - m).coerceAtLeast(m))
            }
            belowRoom = (h - m - anchorBottom - g).coerceAtLeast(0)
            aboveRoom = (anchorTop - g - m).coerceAtLeast(0)
            val opensAbove = belowRoom < flip && aboveRoom > belowRoom
            val room = if (opensAbove) aboveRoom else belowRoom
            metrics = PopupMetrics(posX, if (opensAbove) anchorTop - g else anchorBottom + g, room, opensAbove, anchorCenter)
        }
        PopupPlacement.End, PopupPlacement.Start -> {
            val cw = fixedW ?: (w - 2 * m)
            posX = if (placement == PopupPlacement.End) {
                val right = anchorRight + g
                if (right + cw <= w - m) right else (anchorLeft - cw - g).coerceAtLeast(m)
            } else {
                val left = anchorLeft - cw - g
                if (left >= m) left else (anchorRight + g).coerceAtMost(w - cw - m)
            }
            belowRoom = 0
            aboveRoom = 0
            val maxH = minOf((h * maxHeightFraction).toInt(), h - 2 * m)
            metrics = PopupMetrics(posX, anchorTop.coerceIn(m, (h - maxH - m).coerceAtLeast(m)), maxH, false, anchorCenter)
        }
        PopupPlacement.StretchBelow -> {
            val cw = w - 2 * m
            posX = m
            belowRoom = (h - m - anchorBottom - g).coerceAtLeast(0)
            aboveRoom = anchorTop - g - m
            val maxH = minOf(belowRoom, (h * maxHeightFraction).toInt())
            metrics = PopupMetrics(posX, anchorBottom + g, maxH, false, anchorCenter)
        }
    }

    // Where the popup window is in the window, set by the position provider: controls
    // inside the popup (a dropdown of a popover) measure from it.
    val placedAt = remember(metrics, w, h, m, g) { androidx.compose.runtime.mutableStateOf(IntOffset.Zero) }
    val provider = remember(metrics, w, h, m, g) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                // The card keeps the margin to the edges; the room for its shadow may reach past them.
                val low = m - room
                val x = (metrics.left - room).coerceIn(low, (windowSize.width - popupContentSize.width - low).coerceAtLeast(low))
                val lowest = (windowSize.height - popupContentSize.height - low).coerceAtLeast(low)
                val y = if (metrics.opensAbove) {
                    (metrics.top - popupContentSize.height + room).coerceAtLeast(low)
                } else {
                    (metrics.top - room).coerceAtMost(lowest)
                }
                placedAt.value = IntOffset(x, y)
                return IntOffset(x, y)
            }
        }
    }
    Popup(
        popupPositionProvider = provider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(
            focusable = focusable,
            dismissOnClickOutside = dismissOnClickOutside,
            dismissOnBackPress = true,
            clippingEnabled = false,
        ),
    ) {
        var boxModifier = modifier
        if (testTag != null) boxModifier = boxModifier.testTag(testTag)
        // Controls inside the popup (a dropdown of a popover) measure in the popup's
        // own window; their anchors add the popup's place in the window.
        androidx.compose.runtime.CompositionLocalProvider(
            LocalRnotePopupOffset provides androidx.compose.ui.geometry.Offset(placedAt.value.x.toFloat(), placedAt.value.y.toFloat()),
        ) {
            Box(
                modifier = boxModifier
                    .then(if (width != null) Modifier.width(width + ShadowRoom * 2) else Modifier)
                    .pointerInput(dismissOnClickOutside, room) {
                        // The room for the shadow belongs to this window but not to the card
                        if (!dismissOnClickOutside) return@pointerInput
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val outside = event.changes.any {
                                    it.changedToDownIgnoreConsumed() && (it.position.x < room || it.position.y < room ||
                                        it.position.x >= size.width - room || it.position.y >= size.height - room)
                                }
                                if (outside) {
                                    event.changes.forEach { it.consume() }
                                    dismiss.value()
                                }
                            }
                        }
                    }
                    .padding(ShadowRoom),
            ) {
                content(metrics)
            }
        }
    }
}
