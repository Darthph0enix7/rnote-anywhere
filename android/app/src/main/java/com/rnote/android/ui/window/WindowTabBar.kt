package com.rnote.android.ui.window

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.components.RnoteAnchor
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.components.rnoteAnchor
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.motion.RnoteMotionSettings
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType
import kotlin.math.hypot
import kotlinx.coroutines.withTimeoutOrNull

/** How far the pointer moves before a mouse or pen drag starts. */
private val DragStart = 6.dp
/** How long a finger rests on a tab before dragging starts; a quicker move scrolls the bar. */
private const val TouchHoldMs = 380L
/** The gap between two tabs of the row: `.tabbar { gap: 2px }`. */
private val TabGap = 2.dp
/** `.tab { height: 34px }` */
private val TabHeight = 34.dp
/** `.tab-add { min-width: 32px }` */
private val AddButtonWidth = 36.dp
/** The close and menu buttons of a tab: 28 dp each (`.tab-close`, `.tab-more`). */
private val ButtonsWidth = 56.dp
private val TabButtonSlack = 4.dp

/** State of a tab drag in progress. */
private class TabDrag {
    var dragId by mutableStateOf<Long?>(null)
    var dropIndex by mutableStateOf<Int?>(null)
    var dragX by mutableStateOf(0f)
    var dragWidth by mutableStateOf(0f)
    var dragging by mutableStateOf(false)
    var onDrop: ((Long, Int) -> Unit)? = null
    /** Cancel the drag that is running (the dragged tab was closed). */
    var cancel: (() -> Unit)? = null
    /** The tabs of the latest composition, so a drag that is already running sees a reorder. */
    var tabs: List<WindowTab> = emptyList()
    /** Width of a tab in pixels when the drag started, and the gap after it. */
    var tabWidth = 0f
    var gap = 0f
    /** Left edge of the first tab in the row's content, in pixels. */
    var rowStart = 0f
    /** Layout coordinates of each tab, to read a pointer's position in the window. */
    val nodes = mutableStateMapOf<Long, androidx.compose.ui.layout.LayoutCoordinates>()
}

/**
 * A tab of the row. [leaving] is state, so a tab that is closed recomposes and
 * animates out whatever composition changed it.
 */
private class ShownTab(var tab: WindowTab, val appear: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>) {
    var leaving by mutableStateOf(false)
}

/**
 * The row of open tabs under the header, as on desktop Rnote, with a per-tab
 * menu (Move Left, Move Right, Close) and drag reorder. Hidden when only one
 * tab is open. A mouse or pen pointer drags a tab right away; on touch a long
 * press starts the drag, so a quick swipe still scrolls the tab bar.
 */
@Composable
internal fun WindowTabBar(
    tabs: List<WindowTab>,
    activeId: Long,
    motion: RnoteMotionSettings,
    compact: Boolean,
    onSelect: (Long) -> Unit,
    onClose: (Long) -> Unit,
    onMenu: (Long, RnoteAnchor) -> Unit,
    onNewTab: () -> Unit,
    onMove: (Long, Int) -> Unit,
    tabAnchors: (Long) -> RnoteAnchor,
    modifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    var revealTarget by remember { mutableStateOf(0f) }
    LaunchedEffect(tabs.size) { revealTarget = if (tabs.size > 1) 1f else 0f }
    val reveal by animateFloatAsState(revealTarget, motion.tween(RnoteMotion.TAB_MS, RnoteMotion.TabEase), label = "tabReveal")
    if (tabs.size <= 1 && reveal <= 0.001f) return

    val shown = remember { mutableStateListOf<ShownTab>() }
    val drag = remember { TabDrag() }
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val rowStartPx = with(density) { 6.dp.toPx() + TabGap.toPx() }
    drag.onDrop = onMove
    drag.tabs = tabs
    var suppressClick by remember { mutableStateOf(false) }
    LaunchedEffect(tabs) {
        val ids = tabs.map { it.id }
        for (t in tabs) {
            val found = shown.firstOrNull { it.tab.id == t.id }
            if (found == null) {
                shown.add(ShownTab(t, Animatable(if (motion.enabled) 0f else 1f)))
            } else {
                if (found.tab != t) found.tab = t
                found.leaving = false
            }
        }
        for (s in shown) if (s.tab.id !in ids) s.leaving = true
        // The shown order follows the tab list, so the tabs glide to their places.
        val live = ids.mapNotNull { id -> shown.firstOrNull { it.tab.id == id } }
        val leaving = shown.filter { it.tab.id !in ids }
        val next = live + leaving
        if (shown.toList() != next) {
            shown.clear()
            shown.addAll(next)
        }
        // A tab that is closed while it is dragged ends the drag.
        if (drag.dragId != null && drag.dragId !in ids) drag.cancel?.invoke()
        // With animations off a closed tab is gone at once.
        if (!motion.enabled) {
            for (s in shown.toList()) {
                if (s.leaving) {
                    s.appear.snapTo(0f)
                    shown.remove(s)
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(RnoteDimens.tabBarHeight * reveal)
            .graphicsLayer { alpha = reveal }
            .background(colors.headerBg)
            .testTag("tabbar"),
    ) {
        // The tabs share the room left by the "+" button, so it stays in view with few tabs.
        val live = maxOf(tabs.size, 1)
        val room = maxWidth - AddButtonWidth - 12.dp - TabGap * (live + 1).toFloat()
        val target = maxOf(104.dp, room / live)
        val tabWidth by animateDpAsState(target, motion.tween(RnoteMotion.TAB_MS, RnoteMotion.TabEase), label = "tabWidth")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scroll)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // `.tabbar { gap: 2px }`: the gaps keep their place while a tab grows or
            // shrinks, so the shift of a tab is its width plus one gap.
            Spacer(Modifier.width(TabGap))
            // Tabs that are closed stay where they are while they shrink.
            for (s in shown.toList()) {
                androidx.compose.runtime.key(s.tab.id) {
                val tab = s.tab
                val index = tabs.indexOfFirst { it.id == tab.id }
                val shiftTarget = shift(tabs, drag, tab.id, index)
                val shift by animateFloatAsState(
                    targetValue = if (drag.dragId == tab.id) 0f else shiftTarget,
                    animationSpec = motion.tween(RnoteMotion.TAB_MOVE_MS, RnoteMotion.TabEase),
                    label = "tabShift",
                )
                val translation = if (drag.dragId == tab.id) drag.dragX else shift
                val source = drag.dragId == tab.id
                val active = tab.id == activeId
                val shape = RoundedCornerShape(9.dp)
                // The drag gesture keeps the lambdas of its first composition: the current
                // width of the tab is read through state, not captured.
                val tabWidthState = rememberUpdatedState(tabWidth)
                val appearState = rememberUpdatedState(s.appear)
                Row(
                    modifier = Modifier
                        .height(RnoteDimens.tabBarHeight)
                        .width(tabWidth * s.appear.value)
                        .graphicsLayer { translationX = translation }
                        // `.tab`: 34 dp high in the bar, centred (the touch area is the bar's height).
                        .drawBehind {
                            val h = TabHeight.toPx()
                            drawRoundRect(
                                color = when {
                                    source -> colors.surface
                                    active -> colors.selected
                                    else -> androidx.compose.ui.graphics.Color.Transparent
                                },
                                topLeft = androidx.compose.ui.geometry.Offset(0f, (size.height - h) / 2f),
                                size = androidx.compose.ui.geometry.Size(size.width, h),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(9.dp.toPx()),
                            )
                        }
                        .clip(shape)
                        .onGloballyPositioned {
                            drag.nodes[tab.id] = it
                        }
                        .pointerInput("probe", tab.id) {
                            try {
                                awaitPointerEventScope {
                                    while (true) {
                                        val e = awaitPointerEvent()
                                    }
                                }
                            } catch (t: Throwable) {
                                throw t
                            }
                        }
                        .pointerInput(tab.id) {
                            dragTab(
                                id = tab.id,
                                drag = drag,
                                suppress = { suppressClick = true },
                                clearSuppress = { suppressClick = false },
                                onBegin = {
                                    drag.tabWidth = (tabWidthState.value * appearState.value.value).toPx()
                                    drag.gap = TabGap.toPx()
                                    drag.rowStart = rowStartPx
                                    drag.dragWidth = drag.tabWidth + drag.gap
                                },
                            )
                        }
                        .then(if (source) Modifier else Modifier),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                if (suppressClick) suppressClick = false else if (!drag.dragging) onSelect(tab.id)
                            }
                            .padding(start = 12.dp, end = 4.dp)
                            .testTag("tab-${tab.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (tab.dirty) {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(colors.accentStrong),
                            )
                        }
                        Text(
                            text = tab.title,
                            style = if (active) RnoteType.tabTitleActive else RnoteType.tabTitle,
                            color = if (active) colors.text else colors.textDim,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = if (tab.dirty) 6.dp else 0.dp),
                        )
                    }
                    RnoteIconButton(
                        icon = "close",
                        contentDescription = "Close ${tab.title}",
                        onClick = { onClose(tab.id) },
                        iconSize = 14.dp,
                        visualSize = 28.dp,
                        round = true,
                        tint = colors.textDim,
                        testTag = "tab-close-${tab.id}",
                    )
                    if (!compact) {
                        RnoteIconButton(
                            icon = "dots",
                            contentDescription = "Tab menu for ${tab.title}",
                            onClick = { onMenu(tab.id, tabAnchors(tab.id)) },
                            iconSize = 14.dp,
                            visualSize = 28.dp,
                            round = true,
                            tint = colors.textDim,
                            testTag = "tab-menu-${tab.id}",
                            modifier = Modifier.rnoteAnchor(tabAnchors(tab.id)),
                        )
                    }
                }
                LaunchedEffect(s.leaving) {
                    if (s.leaving) {
                        if (motion.enabled) {
                            s.appear.animateTo(0f, motion.tween(RnoteMotion.TAB_MS, RnoteMotion.TabEase))
                        } else {
                            s.appear.snapTo(0f)
                        }
                        shown.remove(s)
                    } else {
                        s.appear.animateTo(1f, motion.tween(RnoteMotion.TAB_MS, RnoteMotion.TabEase))
                    }
                }
                }
            }
            RnoteIconButton(
                icon = "plus",
                contentDescription = "New tab",
                onClick = onNewTab,
                iconSize = 16.dp,
                visualSize = 32.dp,
                tint = colors.textDim,
                testTag = "tab-add",
                modifier = Modifier.width(AddButtonWidth),
            )
        }
        // `.tabbar { border-bottom: 1px solid var(--border-soft) }`
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(RnoteDimens.hairline)
                .background(colors.borderSoft),
        )
    }
}

private fun shift(tabs: List<WindowTab>, drag: TabDrag, id: Long, index: Int): Float {
    val dragId = drag.dragId ?: return 0f
    val drop = drag.dropIndex ?: return 0f
    if (id == dragId) return drag.dragX
    val from = tabs.indexOfFirst { it.id == dragId }
    if (from < 0) return 0f
    return when {
        index > from && index <= drop -> -drag.dragWidth
        index < from && index >= drop -> drag.dragWidth
        else -> 0f
    }
}

/**
 * The index among the other tabs where a pointer at [x] wants to drop, like
 * `indexAt` of `TabBar.svelte`: where the other tabs belong, not where they
 * are drawn while they make room. [x] is in the scrolling row's coordinates
 * (the row starts after its 6 dp padding and one gap).
 * All tabs have the same width, so the place of the k-th tab is
 * k * (width + gap) + the row's left padding. It is computed from the index,
 * not from the drawn bounds: a tab's bounds move with its shift.
 */
private fun indexAt(tabs: List<WindowTab>, drag: TabDrag, x: Float, exclude: Long): Int {
    val others = tabs.filter { it.id != exclude }
    val pitch = drag.tabWidth + drag.gap
    val index = others.indexOfFirst { tab ->
        val k = tabs.indexOf(tab)
        x <= drag.rowStart + k * pitch + drag.tabWidth / 2f
    }
    return if (index < 0) others.size else index
}

/**
 * What a running drag reports to: closing the dragged tab ends the gesture
 * from outside.
 */
private class DragRun {
    /** Set from another composition than the gesture's: the gesture then cancels itself. */
    @Volatile
    var cancelled = false
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.dragTab(
    id: Long,
    drag: TabDrag,
    suppress: () -> Unit,
    clearSuppress: () -> Unit,
    onBegin: () -> Unit,
) {
    val startPx = DragStart.toPx()
    val holdMs = TouchHoldMs
    val buttonZone = size.width.toFloat() - ButtonsWidth.toPx() - TabButtonSlack.toPx()
    awaitEachGesture {
        // Initial pass: the tab's click and the bar's scroll have not consumed the down yet.
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (down.position.x > buttonZone) {
            // Close and menu keep their own clicks (TabBar.svelte): the pointer ends the gesture, no drag.
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
            }
            return@awaitEachGesture
        }
        val touch = down.type == PointerType.Touch
        // Pointer positions in window coordinates: the tab moves with the finger
        // (graphicsLayer), so positions inside the tab stay where the finger was.
        fun winX(p: androidx.compose.ui.geometry.Offset): Float =
            drag.nodes[id]?.localToWindow(p)?.x ?: p.x
        val downWinX = winX(down.position)
        // Where the pointer is in the row's content at the down, filled in at the
        // drag start (the tab width is known then).
        var downRowX = 0f
        val run = DragRun()
        var active = !touch
        var started = false
        var moved = false
        var cancelled = false
        val begin = System.currentTimeMillis()
        try {
            while (true) {
                val wait = if (touch && !active) (holdMs - (System.currentTimeMillis() - begin)).coerceAtLeast(1) else 500L
                val ev = withTimeoutOrNull(wait) { awaitPointerEvent(PointerEventPass.Initial) }
                if (ev == null) {
                    // A finger that rested long enough starts dragging.
                    active = true
                    continue
                }
                if (run.cancelled) {
                    // The tab was closed during the drag: it ends, and nothing is reordered.
                    cancelled = true
                    break
                }
                val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                // A consumed change here was consumed by something above the row (a parent scroll).
                if (change.isConsumed) {
                    cancelled = true
                    break
                }
                val dx = winX(change.position) - downWinX
                val dy = change.position.y - down.position.y
                if (!active) {
                    if (hypot(dx, dy) > startPx) break // the bar scrolls
                    continue
                }
                val rowX = downRowX + dx
                if (!started) {
                    if (!touch && hypot(dx, dy) < startPx) continue
                    started = true
                    drag.dragId = id
                    drag.dragging = true
                    // A tab that is closed during the drag ends it: see DragRun.cancelled.
                    drag.cancel = { run.cancelled = true }
                    onBegin()
                    downRowX = drag.rowStart + drag.tabs.indexOfFirst { it.id == id } * (drag.tabWidth + drag.gap) + down.position.x
                    drag.dropIndex = indexAt(drag.tabs, drag, downRowX, id)
                }
                moved = true
                drag.dragX = dx
                drag.dropIndex = indexAt(drag.tabs, drag, rowX, id)
                change.consume()
            }
        } finally {
            val to = drag.dropIndex
            val from = drag.tabs.indexOfFirst { it.id == id }
            val stillThere = drag.tabs.any { it.id == id }
            drag.cancel = null
            drag.dragId = null
            drag.dropIndex = null
            drag.dragging = false
            drag.dragX = 0f
            if (moved) suppress()
            when {
                // A cancelled gesture never reorders, and neither does a tab that was closed meanwhile.
                cancelled || !stillThere -> Unit
                started && to != null && from >= 0 && to != from -> drag.onDrop?.invoke(id, to)
                !started -> clearSuppress()
            }
        }
    }
}
