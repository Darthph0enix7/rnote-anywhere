package com.rnote.android.ui.window

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.components.RnoteAnchor
import com.rnote.android.ui.components.RnoteSlotMenu
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.settings.NamedColor
import com.rnote.android.ui.settings.PaletteDefaults
import com.rnote.android.ui.settings.PaletteState
import com.rnote.android.ui.settings.RnoteColor
import com.rnote.android.ui.settings.colorName
import com.rnote.android.ui.settings.onColor
import com.rnote.android.ui.settings.sameColor
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteShadows
import com.rnote.android.ui.theme.rnoteShadow

/**
 * The colour bar at the top centre, after `ColorBar.svelte`: the stroke pad and
 * the fill pad, a separator, the nine palette colours, then the colour dialog
 * button. All nine colours stay reachable on a phone, where the swatches
 * scroll sideways.
 */
@Composable
internal fun WindowColorBar(
    palette: PaletteState,
    windowSize: IntSize,
    compact: Boolean,
    onPalette: (PaletteState) -> Unit,
    onColorChanged: (ColorTarget, RnoteColor) -> Unit,
    onCustomColor: () -> Unit,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    val active = if (palette.active == ColorTarget.Fill.id) palette.fill else palette.stroke
    var setterSlot by remember { mutableStateOf<Int?>(null) }
    var menu by remember { mutableStateOf<Int?>(null) }
    val swatchBounds = remember { mutableStateMapOf<Int, RnoteAnchor>() }
    val menuAnchor = remember { RnoteAnchor() }

    fun setActive(target: ColorTarget) {
        setterSlot = null
        menu = null
        onPalette(palette.copy(active = target.id))
    }

    fun choose(index: Int) {
        val c = palette.colors[index].color
        setterSlot = index
        menu = null
        val target = ColorTarget.of(palette.active)
        val next = if (target == ColorTarget.Fill) palette.copy(fill = c) else palette.copy(stroke = c)
        onPalette(next)
        onColorChanged(target, c)
    }

    fun resetPalette() {
        onPalette(palette.copy(colors = PaletteDefaults.map { NamedColor(it.name, it.color) }))
        setterSlot = null
        menu = null
        onToast("The colors are back to the default set.")
    }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .keepTouches()
                .rnoteShadow(RnoteDimens.radiusColorBar, RnoteShadows.Shadow1, ring = colors.borderSoft)
                .clip(RoundedCornerShape(RnoteDimens.radiusColorBar))
                .background(colors.barBg)
                .padding(horizontal = 6.dp, vertical = 5.dp)
                .testTag("colorbar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                ColorPad(
                    which = ColorTarget.Stroke,
                    color = palette.stroke,
                    active = palette.active == ColorTarget.Stroke.id,
                    onClick = { setActive(ColorTarget.Stroke) },
                    testTag = "pad-stroke",
                )
                ColorPad(
                    which = ColorTarget.Fill,
                    color = palette.fill,
                    active = palette.active == ColorTarget.Fill.id,
                    onClick = { setActive(ColorTarget.Fill) },
                    testTag = "pad-fill",
                )
            }
            Box(
                modifier = Modifier
                    .padding(horizontal = 1.dp)
                    .width(1.dp)
                    .height(28.dp)
                    .background(colors.border),
            )
            if (compact) {
                Row(
                    // The swatches scroll sideways and take what room is left, so that
                    // the custom colour button stays on the bar (ColorBar.svelte, max-width).
                    modifier = Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Swatches(palette, active, setterSlot, menu, swatchBounds, onChoose = { i -> choose(i) }, onMenu = { i -> menu = i })
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Swatches(palette, active, setterSlot, menu, swatchBounds, onChoose = { i -> choose(i) }, onMenu = { i -> menu = i })
                }
            }
            Box(
                modifier = Modifier
                    .size(RnoteDimens.tap)
                    .clip(RoundedCornerShape(RnoteDimens.radiusControl))
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onCustomColor,
                    )
                    .semantics {
                        contentDescription = "Custom color: ${colorName(active)}"
                    }
                    .testTag("color-custom"),
                contentAlignment = Alignment.Center,
            ) {
                RnoteIcon(name = "preferences-color", size = 18.dp, tint = colors.text)
            }
        }
        if (menu != null) {
            val i = menu!!
            val b = swatchBounds[i]
            if (b != null) {
                menuAnchor.bounds = b.bounds
                menuAnchor.placed = b.placed
                RnoteSlotMenu(
                    anchor = menuAnchor,
                    windowSize = windowSize,
                    entries = listOf("Reset palette" to { resetPalette() }),
                    onClose = { menu = null },
                    testTag = "palette-menu",
                )
            }
        }
    }
}

@Composable
private fun Swatches(
    palette: PaletteState,
    active: RnoteColor,
    setterSlot: Int?,
    menu: Int?,
    bounds: MutableMap<Int, RnoteAnchor>,
    onChoose: (Int) -> Unit,
    onMenu: (Int) -> Unit,
) {
    palette.colors.forEachIndexed { index, named ->
        val selected = sameColor(active, named.color)
        val isSetter = setterSlot == index
        val anchor = bounds.getOrPut(index) { RnoteAnchor() }
        ColorSwatch(
            color = named.color,
            selected = selected,
            setter = isSetter,
            onClick = { onChoose(index) },
            onLongClick = { onMenu(index) },
            testTag = "palette-${named.name.lowercase().replace(' ', '-')}",
            contentDescription = "${named.name} color",
            modifier = Modifier.onGloballyPositioned { position ->
                anchor.bounds = position.boundsInWindow()
                anchor.placed = true
            },
        )
    }
}

/** The stroke or fill pad: `.pad`. */
@Composable
private fun ColorPad(
    which: ColorTarget,
    color: RnoteColor,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val colors = LocalRnoteColors.current
    val on = onColor(color)
    val tint = if (on == Color.Unspecified) colors.text else on
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = Modifier
            .size(RnoteDimens.tap)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = if (which == ColorTarget.Stroke) "Stroke Color" else "Fill Color"
            }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(shape)
                .background(colors.surface)
                .checkerboard()
                .background(color.toCompose())
                .border(1.dp, colors.swatchBorder, shape)
                .then(if (active) Modifier.border(1.dp, colors.accent, shape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            RnoteIcon(
                name = if (which == ColorTarget.Stroke) "stroke-color" else "fill-color",
                size = 18.dp,
                tint = tint,
            )
            if (active) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .size(width = 30.dp, height = 3.dp)
                        .background(tint),
                )
            }
        }
    }
}

/** A palette swatch: `.swatch`. */
@Composable
private fun ColorSwatch(
    color: RnoteColor,
    selected: Boolean,
    setter: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    testTag: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    val on = onColor(color)
    val tint = if (on == Color.Unspecified) colors.text else on
    val shape = RoundedCornerShape(3.dp)
    Box(
        modifier = modifier
            .size(RnoteDimens.tap)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(shape)
                .background(colors.surface)
                .checkerboard()
                .background(color.toCompose())
                .border(1.dp, colors.swatchBorder, shape)
                .then(
                    when {
                        selected -> Modifier.insetLine(tint, 3.dp)
                        setter -> Modifier.border(2.dp, colors.accent, shape)
                        else -> Modifier
                    },
                ),
        )
    }
}

/** A checkerboard behind a colour so that a transparent one can be recognised. */
private fun Modifier.checkerboard(cell: Dp = 8.dp, color: Color = Color(0x59808080)): Modifier =
    this.drawBehind {
        val c = cell.toPx()
        var y = 0
        var row = 0
        while (y < size.height) {
            var x = if (row % 2 == 0) 0f else c
            while (x < size.width) {
                drawRect(color = color, topLeft = Offset(x, y.toFloat()), size = Size(c, c))
                x += c * 2
            }
            y += c.toInt()
            row += 1
        }
    }

/** A line along the bottom inside the swatch: `box-shadow: inset 0 -3px 0 0`. */
private fun Modifier.insetLine(color: Color, height: Dp): Modifier =
    this.drawBehind {
        val h = height.toPx()
        drawRect(color = color, topLeft = Offset(0f, size.height - h), size = Size(size.width, h))
    }
