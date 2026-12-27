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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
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

/** State of a tab drag in progress. */
private class TabDrag {
    var dragId by mutableStateOf<Long?>(null)
    var dropIndex by mutableStateOf<Int?>(null)
    var dragX by mutableStateOf(0f)
    var dragWidth by mutableStateOf(0f)
    var dragging by mutableStateOf(false)
    var onDrop: ((Long, Int) -> Unit)? = null
    /** The tabs of the latest composition, so a drag that is already running sees a reorder. */
    var tabs: List<WindowTab> = emptyList()
    val bounds = mutableStateMapOf<Long, Rect>()
}

private class ShownTab(val tab: WindowTab, val appear: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>, var leaving: Boolean = false)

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
    LaunchedEffect(tabs) {
        val ids = tabs.map { it.id }
        for (t in tabs) {
            val found = shown.firstOrNull { it.tab.id == t.id }
            if (found == null) {
                shown.add(ShownTab(t, Animatable(if (motion.enabled) 0f else 1f)))
            } else if (found.tab != t) {
                shown[shown.indexOf(found)] = ShownTab(t, found.appear, found.leaving)
            }
        }
        for (s in shown) if (s.tab.id !in ids) s.leaving = true
        shown.removeAll { it.leaving && it.appear.value <= 0f && it.tab.id !in ids }
    }
    // Leaving tabs first go after the live ones, so the row keeps its order.
    val ordered = shown.filter { !it.leaving } + shown.filter { it.leaving }

    val drag = remember { TabDrag() }
    drag.onDrop = onMove
    drag.tabs = tabs
    val scroll = rememberScrollState()
    var suppressClick by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(RnoteDimens.tabBarHeight * reveal)
            .graphicsLayer { alpha = reveal }
            .background(colors.headerBg)
            .testTag("tabbar"),
    ) {
        val live = maxOf(tabs.size, 1)
        val target = maxOf(104.dp, maxWidth / live)
        val tabWidth by animateDpAsState(target, motion.tween(RnoteMotion.TAB_MS, RnoteMotion.TabEase), label = "tabWidth")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scroll)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (s in ordered) {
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
                Row(
                    modifier = Modifier
                        .height(RnoteDimens.tabBarHeight)
                        .width(tabWidth * s.appear.value)
                        .graphicsLayer { translationX = translation }
                        .clip(shape)
                        .background(
                            when {
                                source -> colors.surface
                                active -> colors.selected
                                else -> androidx.compose.ui.graphics.Color.Transparent
                            },
                        )
                        .onGloballyPositioned { drag.bounds[tab.id] = it.boundsInParent() }
                        .pointerInput(tab.id) {
                            dragTab(
                                id = tab.id,
                                drag = drag,
                                suppress = { suppressClick = true },
                                clearSuppress = { suppressClick = false },
                                onBegin = { drag.dragWidth = (tabWidth * s.appear.value).toPx() },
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
                            .testTag("tab-${tab.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                        s.appear.animateTo(0f, motion.tween(RnoteMotion.TAB_MS, RnoteMotion.TabEase))
                        shown.remove(s)
                    } else {
                        s.appear.animateTo(1f, motion.tween(RnoteMotion.TAB_MS, RnoteMotion.TabEase))
                    }
                }
            }
            RnoteIconButton(
                icon = "plus",
                contentDescription = "New tab",
                onClick = onNewTab,
                iconSize = 16.dp,
                visualSize = 36.dp,
                tint = colors.textDim,
                testTag = "tab-add",
            )
        }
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

/** The index among the other tabs where a pointer at [x] (bar coordinates) wants to drop. */
private fun indexAt(tabs: List<WindowTab>, drag: TabDrag, x: Float, exclude: Long): Int {
    val others = tabs.filter { it.id != exclude }
    val index = others.indexOfFirst { tab ->
        val r = drag.bounds[tab.id] ?: return@indexOfFirst false
        x <= r.left + r.width / 2f
    }
    return if (index < 0) others.size else index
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
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val touch = down.type == PointerType.Touch
        val baseLeft = drag.bounds[id]?.left ?: 0f
        var active = !touch
        var started = false
        val begin = System.currentTimeMillis()
        while (true) {
            val wait = if (touch && !active) (holdMs - (System.currentTimeMillis() - begin)).coerceAtLeast(1) else 500L
            val ev = withTimeoutOrNull(wait) { awaitPointerEvent(PointerEventPass.Initial) }
            if (ev == null) {
                // A finger that rested long enough starts dragging.
                active = true
                continue
            }
            val change = ev.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            val dx = change.position.x - down.position.x
            val dy = change.position.y - down.position.y
            if (!active) {
                if (hypot(dx, dy) > startPx) break // scrolling the bar
                continue
            }
            if (!started) {
                if (!touch && hypot(dx, dy) < startPx) continue
                started = true
                drag.dragId = id
                drag.dragging = true
                onBegin()
                drag.dropIndex = indexAt(drag.tabs, drag, baseLeft + down.position.x, id)
            }
            drag.dragX = dx
            drag.dropIndex = indexAt(drag.tabs, drag, baseLeft + change.position.x, id)
            change.consume()
        }
        val to = drag.dropIndex
        val moved = started
        val from = drag.tabs.indexOfFirst { it.id == id }
        drag.dragId = null
        drag.dropIndex = null
        drag.dragging = false
        drag.dragX = 0f
        if (moved) {
            suppress()
            if (to != null && from >= 0 && to != from) drag.onDrop?.invoke(id, to)
        } else {
            clearSuppress()
        }
    }
}
