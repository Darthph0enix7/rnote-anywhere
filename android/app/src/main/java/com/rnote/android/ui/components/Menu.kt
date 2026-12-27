package com.rnote.android.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.LocalRnoteMotion
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteShadows
import com.rnote.android.ui.theme.RnoteType
import com.rnote.android.ui.theme.rnoteShadow
import kotlin.math.roundToInt

/** One entry of a menu, after the MenuEntry types of `Menu.svelte`. */
sealed interface MenuEntry {
    val id: String

    /** An item that runs an action. [checked] makes it a check item, [icon] is the leading icon of tab menus. */
    data class Item(
        override val id: String,
        val label: String,
        val icon: String? = null,
        val hint: String? = null,
        val danger: Boolean = false,
        val checked: Boolean? = null,
        val disabled: Boolean = false,
        val run: () -> Unit,
    ) : MenuEntry

    data class Separator(override val id: String) : MenuEntry

    data class Header(override val id: String, val text: String) : MenuEntry

    /** Opens another page of the menu, like the submenus of desktop. */
    data class Sub(override val id: String, val label: String, val entries: List<MenuEntry>) : MenuEntry

    /** The desktop's zoom quick controls: zoom out, the current zoom, zoom in, zoom to page width. */
    data class Zoom(
        override val id: String,
        val value: Float,
        val onOut: () -> Unit,
        val onReset: () -> Unit,
        val onIn: () -> Unit,
        val onFit: () -> Unit,
    ) : MenuEntry

    /** The desktop's page quick controls: remove page, add page, resize document to fit content. */
    data class Pages(
        override val id: String,
        val enabled: Boolean,
        val onRemove: () -> Unit,
        val onAdd: () -> Unit,
        val onResize: () -> Unit,
    ) : MenuEntry

    /** The side of the sidebar and fullscreen. */
    data class Layout(
        override val id: String,
        val right: Boolean,
        val fullscreen: Boolean,
        val onSide: (Boolean) -> Unit,
        val onFullscreen: () -> Unit,
    ) : MenuEntry
}

/** The card of a menu: rounded 15 dp, popover colour, a ring and shadow-1, delivering the items. */
@Composable
fun RnoteMenuCard(
    modifier: Modifier = Modifier,
    maxHeight: Int = Int.MAX_VALUE,
    testTag: String? = null,
    content: @Composable () -> Unit,
) {
    val colors = LocalRnoteColors.current
    val density = LocalDensity.current
    var m = modifier
        .fillMaxWidth()
        .heightIn(max = with(density) { maxHeight.toDp() })
        .rnoteShadow(RnoteDimens.radiusPopover, RnoteShadows.Shadow1, ring = colors.borderSoft)
        .clip(RoundedCornerShape(RnoteDimens.radiusPopover))
        .background(colors.popoverBg)
    if (testTag != null) m = m.testTag(testTag)
    Column(modifier = m.verticalScroll(rememberScrollState())) {
        Column(modifier = Modifier.padding(6.dp)) { content() }
    }
}

/** A row of a menu: `.menu-item`. 48 dp tall, the check slot 18 dp wide, an optional hint at the right. */
@Composable
fun RnoteMenuItemRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    disabled: Boolean = false,
    checked: Boolean? = null,
    leadingIcon: String? = null,
    trailingIcon: String? = null,
    hint: String? = null,
    danger: Boolean = false,
    centered: Boolean = false,
    testTag: String? = null,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shape = RoundedCornerShape(RnoteDimens.radiusControl)
    var m = modifier
        .fillMaxWidth()
        .heightIn(min = RnoteDimens.tap)
        .clip(shape)
        .then(rnoteClickable(source, !disabled, Role.Button, onClick = onClick))
        .background(if (pressed && !disabled) colors.pressed else Color.Transparent)
        .alpha(if (disabled) 0.5f else 1f)
        .padding(start = 8.dp, end = 12.dp)
    if (testTag != null) m = m.testTag(testTag)
    Row(modifier = m, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.width(18.dp), contentAlignment = Alignment.Center) {
            when {
                leadingIcon != null -> RnoteIcon(name = leadingIcon, size = 16.dp, tint = if (danger) colors.danger else colors.text)
                checked == true -> RnoteIcon(name = "check", size = 16.dp, tint = colors.text)
            }
        }
        Text(
            text = label,
            style = if (centered) RnoteType.menuItem.copy(fontWeight = FontWeight.Bold) else RnoteType.menuItem,
            color = if (danger) colors.danger else colors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            modifier = Modifier
                .weight(1f)
                .then(if (centered) Modifier.padding(end = 22.dp) else Modifier),
        )
        if (hint != null) {
            Text(text = hint, style = RnoteType.menuHint, color = colors.textDim, maxLines = 1)
        }
        if (trailingIcon != null) RnoteIcon(name = trailingIcon, size = 16.dp, tint = colors.text)
    }
}

/** A horizontal rule between two groups of entries: `.menu-sep`. */
@Composable
fun RnoteMenuSeparator(modifier: Modifier = Modifier) {
    val colors = LocalRnoteColors.current
    Box(
        modifier
            .padding(vertical = 6.dp)
            .fillMaxWidth()
            .height(RnoteDimens.hairline)
            .background(colors.border),
    )
}

/** A heading of a group of entries: `.menu-head`. */
@Composable
fun RnoteMenuHeader(text: String, modifier: Modifier = Modifier) {
    val colors = LocalRnoteColors.current
    Text(
        text = text,
        style = RnoteType.menuHead,
        color = colors.textDim,
        modifier = modifier.padding(start = 32.dp, end = 12.dp, top = 6.dp, bottom = 2.dp),
    )
}

/**
 * The menu of the header and the bars, after `Menu.svelte`: a popover under its
 * anchor with an arrow that points to it, submenu pages with a back row,
 * check items and the quick rows of the canvas and layout menus.
 * With motion off, pages change at once.
 */
@Composable
fun RnoteMenu(
    anchor: RnoteAnchor,
    windowSize: IntSize,
    title: String,
    entries: List<MenuEntry>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 280.dp,
    arrow: Boolean = true,
    testTag: String = "menu",
) {
    val colors = LocalRnoteColors.current
    val motion = LocalRnoteMotion.current
    val density = LocalDensity.current
    var path by remember { mutableStateOf(emptyList<String>()) }
    val page = remember(path, entries) {
        path.fold(Triple("", entries, true)) { at, id ->
            val next = at.second.firstOrNull { it.id == id }
            if (next is MenuEntry.Sub) Triple(next.label, next.entries, true) else at
        }
    }

    RnotePopup(
        anchor = anchor,
        windowSize = windowSize,
        placement = PopupPlacement.Below,
        onDismissRequest = onClose,
        modifier = modifier,
        width = width,
        gap = 8.dp,
        testTag = testTag,
    ) { metrics ->
        val appear = remember { Animatable(if (motion.enabled) 0f else 1f) }
        LaunchedEffect(Unit) { appear.animateTo(1f, motion.tween(RnoteMotion.FAST_MS, RnoteMotion.Ease)) }
        val arrowPx = with(density) { 7.dp.roundToPx() }
        val arrowTop = with(density) { 6.dp.roundToPx() }
        val cardShape = RoundedCornerShape(RnoteDimens.radiusPopover)
        Box(
            modifier = Modifier.graphicsLayer {
                alpha = appear.value
                val s = 0.98f + 0.02f * appear.value
                scaleX = s
                scaleY = s
                translationY = -arrowTop * (1f - appear.value)
            },
        ) {
            if (arrow && !metrics.opensAbove) {
                val arrowX = metrics.arrowCenterX - metrics.left - arrowPx
                Box(
                    modifier = Modifier
                        .offsetPx(arrowX, -arrowTop + 1)
                        .size(14.dp)
                        .graphicsLayer { rotationZ = 45f }
                        .clip(RoundedCornerShape(topStart = 3.dp))
                        .background(colors.popoverBg),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = with(density) { metrics.maxHeight.toDp() })
                    .rnoteShadow(RnoteDimens.radiusPopover, RnoteShadows.Shadow1, ring = colors.borderSoft)
                    .clip(cardShape)
                    .background(colors.popoverBg)
                    .verticalScroll(rememberScrollState())
                    .padding(6.dp),
            ) {
                AnimatedContent(
                    targetState = path,
                    transitionSpec = {
                        val deeper = targetState.size > initialState.size
                        val enter = fadeIn(motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.Ease))
                        val exit = fadeOut(motion.tween(RnoteMotion.FAST_MS, RnoteMotion.Ease))
                        if (deeper) {
                            (enter + slideInHorizontally(motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.Ease)) { 24 }) togetherWith exit
                        } else {
                            (enter + slideInHorizontally(motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.Ease)) { -24 }) togetherWith
                                (exit + slideOutHorizontally(motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.Ease)) { 24 })
                        }
                    },
                    label = "menuPage",
                ) { shownPath ->
                    val shownPage = shownPath.fold(Triple("", entries, true)) { at, id ->
                        val next = at.second.firstOrNull { it.id == id }
                        if (next is MenuEntry.Sub) Triple(next.label, next.entries, true) else at
                    }
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (shownPath.isNotEmpty()) {
                            RnoteMenuItemRow(
                                label = shownPage.first,
                                onClick = { path = shownPath.dropLast(1) },
                                leadingIcon = "dir-left",
                                centered = true,
                                testTag = "menu-back",
                            )
                            RnoteMenuSeparator()
                        }
                        for (entry in shownPage.second) {
                            when (entry) {
                                is MenuEntry.Separator -> RnoteMenuSeparator()
                                is MenuEntry.Header -> RnoteMenuHeader(entry.text)
                                is MenuEntry.Sub -> RnoteMenuItemRow(
                                    label = entry.label,
                                    onClick = { path = shownPath + entry.id },
                                    trailingIcon = "dir-right",
                                    testTag = entry.id,
                                )
                                is MenuEntry.Item -> RnoteMenuItemRow(
                                    label = entry.label,
                                    onClick = {
                                        onClose()
                                        entry.run()
                                    },
                                    disabled = entry.disabled,
                                    checked = entry.checked,
                                    hint = entry.hint,
                                    danger = entry.danger,
                                    testTag = entry.id,
                                )
                                is MenuEntry.Zoom -> MenuQuickRow {
                                    RnoteSegmented(
                                        options = listOf(
                                            SegmentOption("zoom-out", icon = "zoom-out", contentDescription = "Zoom out"),
                                            SegmentOption("zoom-reset", label = "${(entry.value * 100).roundToInt()}%", contentDescription = "Reset Zoom"),
                                            SegmentOption("zoom-in", icon = "zoom-in", contentDescription = "Zoom in"),
                                        ),
                                        selected = emptySet(),
                                        onSelect = { id ->
                                            when (id) {
                                                "zoom-out" -> entry.onOut()
                                                "zoom-reset" -> entry.onReset()
                                                "zoom-in" -> entry.onIn()
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        pill = true,
                                        activeColor = colors.buttonHover,
                                        height = RnoteDimens.tap,
                                        iconSize = 16.dp,
                                        testTagPrefix = "cm",
                                    )
                                    RnoteIconButton(
                                        icon = "zoom-fit-width",
                                        contentDescription = "Zoom to Page Width",
                                        onClick = entry.onFit,
                                        visualSize = 40.dp,
                                        iconSize = 16.dp,
                                        testTag = "cm-fit",
                                    )
                                }
                                is MenuEntry.Pages -> MenuQuickRow {
                                    RnoteSegmented(
                                        options = listOf(
                                            SegmentOption("remove-page", icon = "remove-page", contentDescription = "Remove Page"),
                                            SegmentOption("add-page", icon = "add-page", contentDescription = "Add Page"),
                                            SegmentOption("resize-fit", icon = "resize-to-fit-content", contentDescription = "Resize Document to Fit Content"),
                                        ),
                                        selected = emptySet(),
                                        onSelect = { id ->
                                            when (id) {
                                                "remove-page" -> entry.onRemove()
                                                "add-page" -> entry.onAdd()
                                                "resize-fit" -> entry.onResize()
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        pill = true,
                                        activeColor = colors.buttonHover,
                                        height = RnoteDimens.tap,
                                        iconSize = 16.dp,
                                        enabled = entry.enabled,
                                        testTagPrefix = "cm",
                                    )
                                }
                                is MenuEntry.Layout -> MenuQuickRow {
                                    RnoteSegmented(
                                        options = listOf(
                                            SegmentOption("side-left", icon = "dock-left", contentDescription = "Sidebar on the Left Side"),
                                            SegmentOption("side-right", icon = "dock-right", contentDescription = "Sidebar on the Right Side"),
                                        ),
                                        selected = if (entry.right) setOf("side-right") else setOf("side-left"),
                                        onSelect = { entry.onSide(it == "side-right") },
                                        modifier = Modifier.weight(1f),
                                        pill = true,
                                        activeColor = colors.buttonHover,
                                        height = RnoteDimens.tap,
                                        iconSize = 16.dp,
                                        testTagPrefix = "menu",
                                    )
                                    RnoteIconButton(
                                        icon = "appwindow-fullscreen",
                                        contentDescription = "Fullscreen",
                                        selected = entry.fullscreen,
                                        onClick = {
                                            onClose()
                                            entry.onFullscreen()
                                        },
                                        visualSize = 40.dp,
                                        iconSize = 16.dp,
                                        testTag = "menu-fullscreen",
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A row of quick buttons in a menu: `.menu-quick`. */
@Composable
private fun MenuQuickRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

/** Offsets a child to a pixel position inside its parent; the offset may be negative (the menu arrow). */
private fun Modifier.offsetPx(x: Int, y: Int): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { placeable.place(x, y) }
}

/** A small popover menu with plain text rows, like the palette slot menu of the colour bar (`.palette-menu`). */
@Composable
fun RnoteSlotMenu(
    anchor: RnoteAnchor,
    windowSize: IntSize,
    entries: List<Pair<String, () -> Unit>>,
    onClose: () -> Unit,
    title: String? = null,
    testTag: String = "palette-menu",
    width: Dp = 176.dp,
) {
    val colors = LocalRnoteColors.current
    val motion = LocalRnoteMotion.current
    RnotePopup(
        anchor = anchor,
        windowSize = windowSize,
        placement = PopupPlacement.BelowEnd,
        onDismissRequest = onClose,
        width = width,
        gap = 8.dp,
        testTag = testTag,
    ) { metrics ->
        val appear = remember { Animatable(if (motion.enabled) 0f else 1f) }
        LaunchedEffect(Unit) { appear.animateTo(1f, motion.tween(RnoteMotion.FAST_MS, RnoteMotion.Ease)) }
        val shape = RoundedCornerShape(RnoteDimens.radiusCard)
        Column(
            modifier = Modifier
                .graphicsLayer { alpha = appear.value }
                .fillMaxWidth()
                .heightIn(max = with(LocalDensity.current) { metrics.maxHeight.toDp() })
                .rnoteShadow(RnoteDimens.radiusCard, RnoteShadows.Shadow2, ring = colors.borderSoft)
                .clip(shape)
                .background(colors.popoverBg)
                .verticalScroll(rememberScrollState())
                .padding(6.dp),
        ) {
            for ((id, run) in entries) {
                RnoteMenuItemRow(
                    label = id,
                    onClick = {
                        onClose()
                        run()
                    },
                    testTag = "$testTag-${id.lowercase().replace(' ', '-')}",
                )
            }
        }
    }
}

/** Provide a heading to a list of entries (the title of a menu for screen readers). */
@Composable
fun Modifier.menuLabel(title: String): Modifier = this.semantics { contentDescription = title }
