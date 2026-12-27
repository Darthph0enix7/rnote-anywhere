package com.rnote.android.ui.dialogs

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.RnoteButton
import com.rnote.android.ui.components.RnoteButtonKind
import com.rnote.android.ui.components.RnoteDialog
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.settings.RnoteColor
import com.rnote.android.ui.settings.colorName
import com.rnote.android.ui.settings.sameColor
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.LocalRnoteMotion
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Choosing a colour, after the GNOME colour dialog that desktop Rnote opens from the colour
 * picker (`web/src/ui/ColorDialog.svelte`): the GNOME palette of nine columns of five shades,
 * the custom colours row with the + button, and the editor page with the saturation and
 * brightness square, the hue and opacity bars and the hex entry. `alpha` false hides every
 * mention of opacity. The card is at most 488 dp wide, like GTK's colour chooser.
 *
 * [customColors] is the list the chooser keeps between sessions (newest first, eight at
 * most); the owner stores it whenever [onCustomColorsChange] is called.
 */
@Composable
fun ColorDialog(
    visible: Boolean,
    color: RnoteColor,
    onSelect: (RnoteColor) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Pick a Color",
    alpha: Boolean = true,
    customColors: List<RnoteColor> = emptyList(),
    onCustomColorsChange: (List<RnoteColor>) -> Unit = {},
) {
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val maxWidth = minOf(488.dp, screenWidth - 48.dp)
    val motion = LocalRnoteMotion.current
    // Every opening starts at the palette with the given colour, page and pending edits gone.
    val open = remember(color, alpha, visible) { ColorDialogState(color, alpha, customColors, onCustomColorsChange) }
    val page = open.page

    RnoteDialog(
        visible = visible,
        onDismiss = {
            // Back on the editor page returns to the palette first, like GTK's editor.
            if (open.page == "editor") open.backToPalette() else onCancel()
        },
        title = title,
        closeLabel = "Close",
        maxWidth = maxWidth,
        testTag = "color-dialog",
        actions = {
            RnoteButton(
                text = "Cancel",
                onClick = onCancel,
                kind = RnoteButtonKind.Pill,
                testTag = "color-dialog-cancel",
            )
            RnoteButton(
                text = "Select",
                onClick = { onSelect(open.commit(open.page == "editor")) },
                kind = RnoteButtonKind.Suggested,
                testTag = "color-dialog-select",
            )
        },
        modifier = modifier,
    ) {
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                val forward = targetState == "editor"
                val enter = slideInHorizontally(motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.Ease)) { if (forward) it / 5 else -it / 5 } +
                    fadeIn(motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.Ease))
                val exit = fadeOut(motion.tween(RnoteMotion.FAST_MS, RnoteMotion.Ease))
                enter togetherWith exit
            },
            label = "colorPage",
        ) { shown ->
            if (shown == "palette") ColorPalettePage(open) else ColorEditorPage(open)
        }
    }
}

/** State of one opening of the colour dialog; a new colour starts a new instance. */
internal class ColorDialogState(
    initial: RnoteColor,
    val alpha: Boolean,
    custom: List<RnoteColor>,
    private val onChange: (List<RnoteColor>) -> Unit,
) {
    var picked by mutableStateOf(normalizeColor(initial, alpha))
    var page by mutableStateOf("palette")
    private var saved by mutableStateOf(custom)
    private val pending = mutableListOf<RnoteColor>()
    private var pendingVersion by mutableStateOf(0)

    var hexText by mutableStateOf(if (alpha) toHexAlpha(picked) else toHexAlpha(withAlpha(picked, 1f)))
    var hexError by mutableStateOf(false)
    private var hexFocused by mutableStateOf(false)

    /** The custom row as shown: colours mixed in this visit first, then the saved ones, at most eight. */
    val shownCustom: List<RnoteColor>
        get() {
            pendingVersion
            return (pending + saved).distinctBy { toHexAlpha(it) }.take(CUSTOM_COLORS_MAX)
        }

    /** Where the check mark goes: the first swatch equal to the picked colour ("ci-si" or "custom-i"), or null. */
    val selectedKey: String?
        get() {
            val column = GnomePalette.indexOfFirst { col -> col.shades.any { sameColor(picked, gnomeColor(it)) } }
            if (column >= 0) {
                val shade = GnomePalette[column].shades.indexOfFirst { sameColor(picked, gnomeColor(it)) }
                return "$column-$shade"
            }
            val i = shownCustom.indexOfFirst { sameColor(picked, it) }
            return if (i >= 0) "custom-$i" else null
        }

    fun pick(next: RnoteColor) {
        picked = normalizeColor(next, alpha)
        syncHex()
    }

    /** Shows the picked colour in the hex field unless the user is typing an incomplete value. */
    private fun syncHex() {
        val text = if (alpha) toHexAlpha(picked) else toHexAlpha(withAlpha(picked, 1f))
        if (!hexFocused || parseHexAlpha(hexText) == null) {
            hexText = text
            hexError = false
        }
    }

    /** Typing in the hex field: complete values apply at once; without alpha they keep the opacity. */
    fun onHexInput(value: String) {
        hexText = value
        val t = value.trim()
        val parsed = parseHexAlpha(t)
        if (parsed == null) {
            hexError = t.length >= 3
            return
        }
        hexError = false
        val hasAlpha = Regex("^#?([0-9a-f]{4}|[0-9a-f]{8})$", RegexOption.IGNORE_CASE).matches(t)
        picked = normalizeColor(if (alpha && !hasAlpha) parsed.copy(a = picked.a) else parsed, alpha)
    }

    fun onHexFocus(focused: Boolean) {
        hexFocused = focused
        if (!focused) onHexDone()
    }

    fun onHexDone() {
        hexText = if (alpha) toHexAlpha(picked) else toHexAlpha(withAlpha(picked, 1f))
        hexError = false
    }

    fun rememberPending() {
        if (page != "editor") return
        val value = normalizeColor(picked, alpha)
        if (isGnomeColor(value)) return
        if (saved.any { sameColor(it, value) } || pending.any { sameColor(it, value) }) return
        pending += value
        pendingVersion++
    }

    fun backToPalette() {
        rememberPending()
        page = "palette"
    }

    fun openEditor(seed: RnoteColor? = null) {
        picked = normalizeColor(seed ?: picked, alpha)
        syncHex()
        page = "editor"
    }

    /** Select: the editor's Select makes the colour the newest custom colour; colours mixed in this visit are kept. */
    fun commit(remember: Boolean): RnoteColor {
        val value = normalizeColor(picked, alpha)
        if (remember) {
            saved = addCustomColor(pending.filter { !sameColor(it, value) } + saved, value)
            pending.clear()
            pendingVersion++
            onChange(saved)
        } else if (pending.isNotEmpty()) {
            var next = saved
            for (c in pending.reversed()) {
                if (!sameColor(c, value)) next = addCustomColorExact(next, c)
            }
            saved = next
            pending.clear()
            pendingVersion++
            onChange(saved)
        }
        return value
    }
}

@Composable
private fun ColorPalettePage(open: ColorDialogState) {
    val colors = LocalRnoteColors.current
    val selectedKey = open.selectedKey
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Nine columns, five shades each: the GTK colour chooser grid. Only the outer corners of
        // the whole grid are rounded.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp)
                .testTag("color-dialog-grid"),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (ci in GnomePalette.indices) {
                val column = GnomePalette[ci]
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    for (si in 0 until 5) {
                        val c = gnomeColor(column.shades[si])
                        val key = "$ci-$si"
                        SwatchCell(
                            color = c,
                            selected = selectedKey == key,
                            corner = cornerOf(ci, si),
                            label = "${column.name} ${si + 1}",
                            testTag = "swatch-$key",
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                            onClick = { open.pick(c) },
                            onLongClick = { open.openEditor(c) },
                        )
                    }
                }
            }
        }

        Text(
            text = "Custom",
            style = RnoteType.dialogTitle.copy(fontSize = 14.4.sp),
            color = colors.text,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 2.dp)
                .testTag("color-dialog-custom-row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RnoteIconButton(
                icon = "plus",
                contentDescription = "Add a custom color",
                onClick = { open.openEditor() },
                iconSize = 18.dp,
                visualSize = 44.dp,
                radius = RnoteDimens.radiusControl,
                testTag = "color-dialog-plus",
                tint = colors.text,
            )
            open.shownCustom.forEachIndexed { index, c ->
                CustomSwatch(
                    color = c,
                    selected = selectedKey == "custom-$index",
                    label = "Custom color ${index + 1}: ${colorName(c)}",
                    testTag = "custom-$index",
                    onClick = { open.pick(c) },
                    onLongClick = { open.openEditor(c) },
                )
            }
        }
    }
}

/** The outer corner of the whole grid: only those swatches are rounded. */
private fun cornerOf(ci: Int, si: Int): RoundedCornerShape {
    val last = GnomePalette.lastIndex
    val r = 10.dp
    return RoundedCornerShape(
        topStart = if (ci == 0 && si == 0) r else 0.dp,
        topEnd = if (ci == last && si == 0) r else 0.dp,
        bottomStart = if (ci == 0 && si == 4) r else 0.dp,
        bottomEnd = if (ci == last && si == 4) r else 0.dp,
    )
}

@Composable
private fun SwatchCell(
    color: RnoteColor,
    selected: Boolean,
    corner: RoundedCornerShape,
    label: String,
    testTag: String,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val onSwatch = onColorText(color)
    Box(
        modifier = modifier
            .clip(corner)
            .background(color.toCompose())
            .then(if (selected) Modifier.border(2.dp, onSwatch, corner) else Modifier)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = label,
                onLongClickLabel = "Edit color",
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .semantics { contentDescription = label; this.selected = selected }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) RnoteIcon(name = "check", size = 16.dp, tint = onSwatch)
    }
}

@Composable
private fun CustomSwatch(
    color: RnoteColor,
    selected: Boolean,
    label: String,
    testTag: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(shape)
            .swatchFill(color.toCompose())
            .border(1.dp, colors.swatchBorder, shape)
            .then(if (selected) Modifier.border(2.dp, colors.accent, shape) else Modifier)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = label,
                onLongClickLabel = "Edit color",
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .semantics { contentDescription = label; this.selected = selected }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) RnoteIcon(name = "check", size = 16.dp, tint = onColorText(color))
    }
}

/** Black or white, whichever reads better on the colour (GTK checks the luma against 0.7). */
internal fun onColorText(c: RnoteColor): Color {
    val luma = 0.2126f * c.r + 0.7152f * c.g + 0.0722f * c.b
    return if (luma < 0.7f) Color.White else Color.Black
}

@Composable
private fun ColorEditorPage(open: ColorDialogState) {
    val colors = LocalRnoteColors.current
    val alpha = open.alpha
    val picked = open.picked

    var hsv by remember { mutableStateOf(rgbToHsv(picked)) }
    var hueSticky by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf<String?>(null) }

    // A picked colour changed from outside (the hex field) updates the square. While the user
    // drags the square or the hue bar, the sliders are the source of truth.
    LaunchedEffect(picked, open.page) {
        if (dragging != null || open.page != "editor") return@LaunchedEffect
        val next = rgbToHsv(picked)
        if (next.s == 0f || next.v == 0f) {
            if (hsv.s == 0f && hsv.v == next.v) return@LaunchedEffect
            hsv = Hsv(if (hueSticky) hsv.h else next.h, 0f, next.v)
        } else if (abs(next.h - hsv.h) > 0.001f || abs(next.s - hsv.s) > 0.001f || abs(next.v - hsv.v) > 0.001f) {
            hsv = next
            hueSticky = false
        }
    }

    fun fromHsv(h: Float, s: Float, v: Float) {
        val rgb = hsvToRgb(h, s, v)
        open.pick(picked.copy(r = rgb.first, g = rgb.second, b = rgb.third))
    }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        EditorSquare(
            hsv = hsv,
            onHsv = { h, s, v ->
                hsv = Hsv(h, s, v)
                fromHsv(h, s, v)
            },
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text = "Hue", style = RnoteType.dialogSub.copy(fontSize = 13.12.sp), color = colors.textDim)
            HueBar(
                value = hsv.h / 360f,
                onValueChange = { f ->
                    hueSticky = f > 0f && f < 1f
                    hsv = Hsv(f * 360f, hsv.s, hsv.v)
                    fromHsv(f * 360f, hsv.s, hsv.v)
                },
            )
        }

        if (alpha) {
            val opaque = withAlpha(picked, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Opacity ${alphaPercent(picked)}%",
                    style = RnoteType.dialogSub.copy(fontSize = 13.12.sp),
                    color = colors.textDim,
                    modifier = Modifier.testTag("color-dialog-alpha-value"),
                )
                AlphaBar(
                    value = picked.a,
                    opaque = opaque,
                    onValueChange = { v -> open.pick(withAlpha(picked, v)) },
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Hex", style = RnoteType.dialogSub.copy(fontSize = 13.12.sp), color = colors.textDim)
            HexField(
                value = open.hexText,
                error = open.hexError,
                placeholder = if (alpha) "#rrggbb or #rrggbbaa" else "#rrggbb",
                modifier = Modifier.weight(1f),
                onValueChange = { open.onHexInput(it) },
                onFocusChange = { open.onHexFocus(it) },
                onDone = { open.onHexDone() },
            )
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background((if (alpha) picked else withAlpha(picked, 1f)).toCompose())
                    .border(1.dp, colors.swatchBorder, RoundedCornerShape(8.dp)),
            )
        }

        RnoteButton(
            text = "Back",
            onClick = { open.backToPalette() },
            kind = RnoteButtonKind.TextButton,
            testTag = "color-dialog-back",
            modifier = Modifier.align(Alignment.Start),
        )
    }
}

@Composable
private fun EditorSquare(
    hsv: Hsv,
    onHsv: (Float, Float, Float) -> Unit,
) {
    val hueColor = Color.hsv(hsv.h, 1f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(170.dp)
            .clip(RoundedCornerShape(10.dp))
            .drawWithContent {
                // The web's three layers: hue, white from the left, black from the bottom.
                drawRect(hueColor)
                drawRect(Brush.horizontalGradient(listOf(Color.White, Color.Transparent)))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                drawContent()
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun set(pos: Offset) {
                        val x = (pos.x / size.width).coerceIn(0f, 1f)
                        val y = (pos.y / size.height).coerceIn(0f, 1f)
                        onHsv(hsv.h, x, 1f - y)
                    }
                    set(down.position)
                    down.consume()
                    drag(down.id) { change ->
                        set(change.position)
                        change.consume()
                    }
                }
            }
            .semantics {
                contentDescription = "Saturation and brightness"
                progressBarRangeInfo = ProgressBarRangeInfo(hsv.s, 0f..1f)
            }
            .testTag("color-dialog-square"),
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(170.dp)) {
            val cx = size.width * hsv.s
            val cy = size.height * (1f - hsv.v)
            val r = 9.dp.toPx()
            drawCircle(Color(0f, 0f, 0f, 0.40f), r + 2.dp.toPx(), Offset(cx, cy), style = Stroke(1.dp.toPx()))
            drawCircle(Color.White, r, Offset(cx, cy))
            drawCircle(Color(0f, 0f, 0f, 0.20f), r - 1.5.dp.toPx(), Offset(cx, cy), style = Stroke(1.dp.toPx()))
        }
    }
}

/** A bar with a round knob at [value] (0..1) and 24 dp of room at both ends, as the web's colour bars. */
@Composable
private fun ColorBar(
    value: Float,
    label: String,
    testTag: String,
    onValueChange: (Float) -> Unit,
    content: @Composable () -> Unit,
) {
    // The web's `.cd-slider`: 30 dp tall for fingers, an 18 dp bar inset by 12 dp at both
    // ends, and a 24 dp white round knob centred on the value, with the ring and the soft
    // shadow of `.cd-slider-knob` (0 0 0 1px rgb(0 0 0 / 35%), 0 1px 3px rgb(0 0 0 / 30%)).
    val pad = 12.dp
    val knob = 24.dp
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val padPx = pad.toPx()
                    fun set(pos: Offset) {
                        val inner = (size.width - 2 * padPx).coerceAtLeast(1f)
                        onValueChange(((pos.x - padPx) / inner).coerceIn(0f, 1f))
                    }
                    set(down.position)
                    down.consume()
                    drag(down.id) { change ->
                        set(change.position)
                        change.consume()
                    }
                }
            }
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                setProgress { target ->
                    onValueChange(target.coerceIn(0f, 1f))
                    true
                }
            }
            .testTag(testTag),
    ) {
        Box(
            modifier = Modifier
                .padding(horizontal = pad)
                .fillMaxWidth()
                .height(18.dp)
                .align(Alignment.CenterStart),
        ) { content() }
        Box(
            modifier = Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val parentW = constraints.maxWidth
                    val padPx = pad.roundToPx()
                    val x = (padPx + ((parentW - 2 * padPx) * value.coerceIn(0f, 1f)).roundToInt() - placeable.width / 2)
                    val y = (constraints.maxHeight - placeable.height) / 2
                    layout(placeable.width, placeable.height) { placeable.place(x, y) }
                }
                .size(knob)
                .drawBehind {
                    val r = size.minDimension / 2f
                    val c = center
                    // 0 1px 3px rgb(0 0 0 / 30%): a soft disc just below the knob
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0f, 0f, 0f, 0.30f), Color(0f, 0f, 0f, 0.09f), Color.Transparent),
                            center = Offset(c.x, c.y + 1.dp.toPx()),
                            radius = r + 3.dp.toPx(),
                        ),
                        radius = r + 3.dp.toPx(),
                        center = Offset(c.x, c.y + 1.dp.toPx()),
                    )
                    drawCircle(Color.White, r, c)
                    // 0 0 0 1px rgb(0 0 0 / 35%)
                    drawCircle(Color(0f, 0f, 0f, 0.35f), r, c, style = Stroke(1.dp.toPx()))
                },
        )
    }
}

@Composable
private fun HueBar(value: Float, onValueChange: (Float) -> Unit) {
    val shape = RoundedCornerShape(50)
    val theme = LocalRnoteColors.current
    ColorBar(value, "Hue", "color-dialog-hue", onValueChange) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp)
                .clip(shape)
                .border(1.dp, theme.swatchBorder, shape)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.hsv(0f, 1f, 1f), Color.hsv(60f, 1f, 1f), Color.hsv(120f, 1f, 1f),
                            Color.hsv(180f, 1f, 1f), Color.hsv(240f, 1f, 1f), Color.hsv(300f, 1f, 1f),
                            Color.hsv(360f, 1f, 1f),
                        ),
                    ),
                ),
        )
    }
}

@Composable
private fun AlphaBar(value: Float, opaque: RnoteColor, onValueChange: (Float) -> Unit) {
    val theme = LocalRnoteColors.current
    val shape = RoundedCornerShape(50)
    ColorBar(value, "Opacity", "color-dialog-alpha", onValueChange) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp)
                .clip(shape)
                .drawWithContent {
                    drawCheckerboard(theme)
                    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, opaque.toCompose())))
                    drawContent()
                }
                .border(1.dp, theme.swatchBorder, shape),
        )
    }
}

@Composable
private fun HexField(
    value: String,
    error: Boolean,
    placeholder: String,
    onValueChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    val focusManager = LocalFocusManager.current
    val shape = RoundedCornerShape(8.dp)
    var focused by remember { mutableStateOf(false) }
    val textStyle = TextStyle(fontSize = 13.12.sp, fontFamily = FontFamily.Monospace)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .height(RnoteDimens.tap)
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, if (error) colors.danger else if (focused) colors.accent else colors.border, shape)
            .onFocusChanged { state ->
                if (state.isFocused != focused) {
                    focused = state.isFocused
                    onFocusChange(state.isFocused)
                }
            }
            .semantics { contentDescription = "Hex" }
            .testTag("color-dialog-input"),
        singleLine = true,
        textStyle = textStyle.copy(color = colors.text),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(
            onDone = {
                onDone()
                focusManager.clearFocus()
            },
        ),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(horizontal = 8.dp)) {
                if (value.isEmpty()) Text(text = placeholder, style = textStyle, color = colors.textDim)
                inner()
            }
        },
    )
}

/** Draws a checkerboard over the whole area: the web's `repeating-conic-gradient` behind translucent colours. */
private fun DrawScope.drawCheckerboard(theme: com.rnote.android.ui.theme.RnoteColors, cell: Float = 10.dp.toPx()) {
    drawRect(theme.surface)
    val dark = Color(128, 128, 128, 90)
    var y = 0f
    var row = 0
    while (y < size.height) {
        var x = if (row % 2 == 0) 0f else cell
        while (x < size.width) {
            drawRect(dark, Offset(x, y), androidx.compose.ui.geometry.Size(cell, cell))
            x += 2 * cell
        }
        y += cell
        row++
    }
}

/** A colour over a checkerboard, as the custom swatches show translucent colours. */
private fun Modifier.swatchFill(color: Color): Modifier = this.drawWithContent {
    drawCheckerboard(com.rnote.android.ui.theme.RnoteColors.Light, cell = 6.dp.toPx())
    drawRect(color)
    drawContent()
}