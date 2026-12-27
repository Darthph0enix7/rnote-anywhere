package com.rnote.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType
import kotlin.math.roundToInt

/**
 * A text field: `.input` of app.css. 48 dp tall, a hairline border that turns
 * accent on focus with a soft accent ring, like the web's focus style.
 */
@Composable
fun RnoteTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    label: String? = null,
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Done,
    onDone: (() -> Unit)? = null,
    textAlign: TextAlign = TextAlign.Start,
    textStyle: TextStyle = RnoteType.input,
    enabled: Boolean = true,
    testTag: String? = null,
) {
    val colors = LocalRnoteColors.current
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    var boxModifier = Modifier
        .heightIn(min = RnoteDimens.tap)
        .alpha(if (enabled) 1f else 0.5f)
        .clip(shape)
        .background(if (focused) colors.surface else colors.surface)
        .border(RnoteDimens.hairline, if (focused) colors.accent else colors.border, shape)
        .then(
            if (focused) {
                Modifier.drawBehind {
                    // the soft accent ring of the web's focus style (box-shadow: 0 0 0 3px accent-soft)
                    val ring = 3.dp.toPx()
                    drawRoundRect(
                        color = colors.accentSoft,
                        topLeft = Offset(ring / 2f, ring / 2f),
                        size = Size(size.width - ring, size.height - ring),
                        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = ring),
                    )
                }
            } else {
                Modifier
            },
        )
        .padding(horizontal = 10.dp, vertical = 6.dp)
    if (testTag != null) boxModifier = boxModifier.testTag(testTag)
    if (label != null) boxModifier = boxModifier.semantics { contentDescription = label }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        // The width the caller gives comes first; without one the field fills the row.
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged {
                // onFocusChanged reports "not focused" once as the field appears, before
                // it has the focus: only a loss after it had the focus is leaving it.
                if (it.isFocused) focused = true
                else if (focused) {
                    focused = false
                    onDone?.invoke()
                }
            }
            .then(boxModifier),
        enabled = enabled,
        textStyle = textStyle.copy(color = colors.text, textAlign = textAlign),
        singleLine = singleLine,
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onDone = {
                onDone?.invoke()
                focusManager.clearFocus()
            },
        ),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty() && placeholder != null) {
                    Text(text = placeholder, style = textStyle, color = colors.textDim, maxLines = 1)
                }
                inner()
            }
        },
    )
}

/**
 * A number with a plus and a minus button, stacked as in the desktop stroke
 * width picker (plus, value, minus) or side by side. The value can be typed
 * in; [onCommit] is called with the typed text when editing ends.
 */
@Composable
fun RnoteNumberEntry(
    valueText: String,
    onTextChange: (String) -> Unit,
    onCommit: (String) -> Unit,
    onPlus: () -> Unit,
    onMinus: () -> Unit,
    modifier: Modifier = Modifier,
    vertical: Boolean = true,
    valueLabel: String = "Value",
    plusContentDescription: String = "Increase",
    minusContentDescription: String = "Decrease",
    keyboardType: KeyboardType = KeyboardType.Decimal,
    valueTag: String? = null,
    plusTag: String? = null,
    minusTag: String? = null,
    enabled: Boolean = true,
    valueModifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val shapeTop = RoundedCornerShape(topStart = 9.dp, topEnd = 9.dp)
    val shapeBottom = RoundedCornerShape(bottomStart = 9.dp, bottomEnd = 9.dp)

    @Composable
    fun ValueField(fieldModifier: Modifier = Modifier) {
        val shape = RoundedCornerShape(0.dp)
        Box(
            modifier = valueModifier
                .heightIn(min = RnoteDimens.tap)
                .widthIn(min = RnoteDimens.tap)
                .then(fieldModifier)
                .clip(shape)
                .background(if (focused) colors.surface else colors.buttonBg)
                .border(RnoteDimens.hairline, if (focused) colors.accent else Color.Transparent, shape),
            contentAlignment = Alignment.Center,
        ) {
            BasicTextField(
                value = valueText,
                onValueChange = onTextChange,
                enabled = enabled,
                singleLine = true,
                textStyle = RnoteType.sidebarValue.copy(color = colors.text, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focused = false
                        focusManager.clearFocus()
                        onCommit(valueText)
                    },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged {
                        val wasFocused = focused
                        focused = it.isFocused
                        if (wasFocused && !it.isFocused) onCommit(valueText)
                    }
                    .semantics { contentDescription = valueLabel }
                    .then(if (valueTag != null) Modifier.testTag(valueTag) else Modifier),
            )
        }
    }

    @Composable
    fun PlusButton(shape: androidx.compose.ui.graphics.Shape) {
        StepButton(
            icon = "plus",
            contentDescription = plusContentDescription,
            onClick = onPlus,
            enabled = enabled,
            shape = shape,
            iconSize = 16.dp,
            testTag = plusTag,
        )
    }

    @Composable
    fun MinusButton(shape: androidx.compose.ui.graphics.Shape) {
        StepButton(
            icon = "minus",
            contentDescription = minusContentDescription,
            onClick = onMinus,
            enabled = enabled,
            shape = shape,
            iconSize = 16.dp,
            testTag = minusTag,
        )
    }

    if (vertical) {
        Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PlusButton(shapeTop)
            ValueField(Modifier.width(RnoteDimens.tap))
            MinusButton(shapeBottom)
        }
    } else {
        Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
            MinusButton(RoundedCornerShape(topStart = 9.dp, bottomStart = 9.dp))
            ValueField(Modifier.weight(1f))
            PlusButton(RoundedCornerShape(topEnd = 9.dp, bottomEnd = 9.dp))
        }
    }
}

/** A plus or minus button of a number entry: the block of the width picker (button-bg, hover button-hover). */
@Composable
private fun StepButton(
    icon: String,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean,
    shape: androidx.compose.ui.graphics.Shape,
    iconSize: Dp,
    testTag: String?,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    var m = Modifier
        .size(RnoteDimens.tap)
        .clip(shape)
        .then(rnoteClickable(source, enabled, Role.Button, onClick = onClick))
        .background(if (pressed) colors.buttonHover else colors.buttonBg)
        .alpha(if (enabled) 1f else 0.5f)
        .semantics { this.contentDescription = contentDescription }
    if (testTag != null) m = m.testTag(testTag)
    Box(modifier = m, contentAlignment = Alignment.Center) {
        RnoteIcon(name = icon, size = iconSize, tint = colors.text)
    }
}

/** One option of a dropdown. */
data class RnoteOption(val id: String, val label: String)

/**
 * A dropdown: the closed field looks like an `.input` select with a chevron; the
 * list opens below it through [RnotePopup]. The list items are 48 dp tall,
 * the chosen one is marked with a check.
 */
@Composable
fun RnoteDropdown(
    options: List<RnoteOption>,
    selected: String,
    onSelect: (String) -> Unit,
    anchor: RnoteAnchor,
    windowSize: androidx.compose.ui.unit.IntSize,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
    testTag: String? = null,
    menuTestTag: String? = null,
) {
    val colors = LocalRnoteColors.current
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.id == selected }?.label ?: selected
    val shape = RoundedCornerShape(8.dp)
    var m = modifier
        .heightIn(min = RnoteDimens.tap)
        .clip(shape)
        .rnoteAnchor(anchor)
        .background(colors.surface)
        .border(RnoteDimens.hairline, if (expanded) colors.accent else colors.border, shape)
        .then(
            rnoteClickable(
                interactionSource = remember { MutableInteractionSource() },
                enabled = enabled,
                role = Role.DropdownList,
                onClick = { expanded = !expanded },
            ),
        )
        .semantics { if (label != null) contentDescription = label }
        .alpha(if (enabled) 1f else 0.5f)
    // The tag is on the whole control (48 dp tall), before the padding.
    if (testTag != null) m = m.testTag(testTag)
    m = m.padding(horizontal = 10.dp, vertical = 8.dp)
    // Field and list in one box: the open list is not one more child of a Row around it.
    Box {
    Row(modifier = m, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = selectedLabel,
            style = RnoteType.input,
            color = colors.text,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        RnoteIcon(name = "chevronDown", size = 16.dp, tint = colors.text)
    }
    if (expanded) {
        RnotePopup(
            anchor = anchor,
            windowSize = windowSize,
            placement = PopupPlacement.BelowStart,
            onDismissRequest = { expanded = false },
            width = 240.dp,
            testTag = menuTestTag,
        ) { metrics ->
            RnoteMenuCard(testTag = menuTestTag, maxHeight = metrics.maxHeight) {
                options.forEach { option ->
                    RnoteMenuItemRow(
                        label = option.label,
                        checked = option.id == selected,
                        testTag = menuTestTag?.let { "$it-${option.id}" },
                        onClick = {
                            expanded = false
                            onSelect(option.id)
                        },
                    )
                }
            }
        }
    }
    }
}

/**
 * A slider of the settings popovers (`input[type=range]` with the accent colour):
 * a thin track, the accent fill up to the value and a round accent thumb.
 */
@Composable
fun RnoteSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    step: Float = 0f,
    enabled: Boolean = true,
    label: String? = null,
    testTag: String? = null,
) {
    val colors = LocalRnoteColors.current
    val density = LocalDensity.current
    val thumbRadius = with(density) { 9.dp.toPx() }
    val trackHeight = with(density) { 4.dp.toPx() }
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it != 0f } ?: 1f

    fun valueAt(x: Float, width: Float): Float {
        val fraction = ((x - thumbRadius) / (width - thumbRadius * 2)).coerceIn(0f, 1f)
        var v = valueRange.start + fraction * span
        if (step > 0f) {
            v = (kotlin.math.round((v - valueRange.start) / step) * step) + valueRange.start
        }
        return v.coerceIn(valueRange.start, valueRange.endInclusive)
    }

    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    var sliderModifier = modifier
        .heightIn(min = RnoteDimens.tap)
        .alpha(if (enabled) 1f else 0.5f)
        .pointerInput(enabled, valueRange, step) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                val w = size.width.toFloat()
                onValueChange(valueAt(down.position.x, w))
                down.consume()
                drag(down.id) { change ->
                    onValueChange(valueAt(change.position.x, w))
                    change.consume()
                }
            }
        }
        .semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange)
            if (label != null) contentDescription = label
            setProgress { target ->
                onValueChange(target.coerceIn(valueRange.start, valueRange.endInclusive))
                true
            }
        }
    if (testTag != null) sliderModifier = sliderModifier.testTag(testTag)
    Canvas(modifier = sliderModifier) {
        val cy = size.height / 2f
        val left = thumbRadius
        val right = size.width - thumbRadius
        val trackLeft = left
        val trackWidth = right - left
        if (trackWidth <= 0f) return@Canvas
        drawRoundRect(
            color = colors.switchBg,
            topLeft = Offset(trackLeft, cy - trackHeight / 2f),
            size = Size(trackWidth, trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
        )
        drawRoundRect(
            color = colors.accent,
            topLeft = Offset(trackLeft, cy - trackHeight / 2f),
            size = Size(trackWidth * fraction, trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
        )
        drawCircle(
            color = colors.accent,
            radius = thumbRadius,
            center = Offset(left + trackWidth * fraction, cy),
        )
    }
}
