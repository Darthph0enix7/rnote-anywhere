package com.rnote.android.ui.window

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.PopupPlacement
import com.rnote.android.ui.components.RnoteHighlightBox
import com.rnote.android.ui.components.RnoteMenuCard
import com.rnote.android.ui.components.RnoteMenuItemRow
import com.rnote.android.ui.components.RnoteOption
import com.rnote.android.ui.components.RnotePopup
import com.rnote.android.ui.components.RnoteSwitch
import com.rnote.android.ui.components.rememberRnoteAnchor
import com.rnote.android.ui.components.rnoteAnchor
import com.rnote.android.ui.components.rnoteClickable
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType
import kotlin.math.abs

/*
 * The rows and cards of the pen configuration popovers, after the settings page
 * (`ui/settingspage/Groups.kt`, `Parts.kt`): a bold section title above a rounded
 * card of rows separated by hairlines, and rows for choices, switches, combos and
 * numbers with minus and plus buttons.
 */

private val PopSectionTitle = TextStyle(fontSize = 12.8.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.15.sp)

/** A settings section of a popover: a small bold title above a rounded card of rows. */
@Composable
internal fun PopSection(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(RnoteDimens.radiusCard)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title != null) {
            Text(
                text = title,
                style = PopSectionTitle,
                color = colors.text,
                modifier = Modifier.padding(start = 2.dp),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.surface2)
                .border(RnoteDimens.hairline, colors.borderSoft, shape),
        ) {
            content()
        }
    }
}

/** The hairline between two rows of a section card. */
@Composable
internal fun PopRowLine() {
    val colors = LocalRnoteColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(RnoteDimens.hairline)
            .background(colors.cardLine),
    )
}

/** The title and subtitle of a popover row, the same as the rows of the settings page. */
@Composable
internal fun PopTexts(title: String, subtitle: String?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = LocalRnoteColors.current
    Column(modifier = modifier.alpha(if (enabled) 1f else 0.5f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = RnoteType.rowTitle, color = colors.text)
        if (subtitle != null) Text(subtitle, style = RnoteType.rowSubtitle, color = colors.textDim)
    }
}

/**
 * A choice row: optional leading icon, title and subtitle, a check mark at the right
 * when selected. The whole row is clickable; the selected row has the accent tint.
 */
@Composable
internal fun PopChoiceRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
    enabled: Boolean = true,
    role: Role = Role.RadioButton,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = RnoteDimens.rowHeight)
            .then(rnoteClickable(source, enabled, role, onClick = onClick))
            .background(if (selected) colors.accentSoft else if (pressed) colors.hover else Color.Transparent)
            .alpha(if (enabled) 1f else 0.5f)
            .semantics { this.selected = selected }
            .testTag(testTag)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) RnoteIcon(name = icon, size = 22.dp, tint = colors.text)
        PopTexts(title, subtitle, Modifier.weight(1f), enabled)
        Box(modifier = Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (selected) RnoteIcon(name = "check", size = 16.dp, tint = colors.accentStrong)
        }
    }
}

/** A switch row: the whole row toggles, the switch sits at the right. */
@Composable
internal fun PopSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = RnoteDimens.rowHeight)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = source,
                indication = null,
                onValueChange = onCheckedChange,
            )
            .background(if (pressed) colors.hover else Color.Transparent)
            .alpha(if (enabled) 1f else 0.5f)
            .testTag(testTag)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PopTexts(title, subtitle, Modifier.weight(1f), enabled)
        RnoteSwitch(checked = checked, onCheckedChange = null, enabled = enabled, compact = false)
    }
}

/**
 * A row whose texts sit at the left and [control] at the right. When the text would be
 * narrower than 110 dp the control moves below it, as the wrapping rows of the settings page.
 * The passed modifier (anchor, click, tag) covers the whole row, padding included.
 */
@Composable
internal fun PopControlRow(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    control: @Composable () -> Unit,
) {
    Layout(
        content = {
            PopTexts(title, subtitle, enabled = enabled)
            // In a box, so that an open list does not count as one more child and move the control
            Box { control() }
        },
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = RnoteDimens.rowHeight)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) { measurables, constraints ->
        val gap = 12.dp.roundToPx()
        val minText = 110.dp.roundToPx()
        val width = constraints.maxWidth
        val control = measurables[1].measure(constraints.copy(minWidth = 0))
        val beside = width - control.width - gap
        if (beside >= minText) {
            val texts = measurables[0].measure(constraints.copy(minWidth = 0, maxWidth = beside))
            val h = maxOf(texts.height, control.height)
            layout(width, h) {
                texts.placeRelative(0, (h - texts.height) / 2)
                control.placeRelative(width - control.width, (h - control.height) / 2)
            }
        } else {
            val texts = measurables[0].measure(constraints.copy(minWidth = 0, maxWidth = width))
            val h = texts.height + gap + control.height
            layout(width, h) {
                texts.placeRelative(0, 0)
                control.placeRelative(width - control.width, texts.height + gap)
            }
        }
    }
}

/**
 * A combo row: title and subtitle at the left, the current value and a small chevron at the
 * right. Tapping opens a menu of the options; the chosen one is marked with a check.
 * [testTag] is on the whole row, [menuTestTag] on the menu and [optionTag] on its rows.
 */
@Composable
internal fun PopComboRow(
    title: String,
    subtitle: String?,
    selectedLabel: String,
    options: List<RnoteOption>,
    selected: String,
    onSelect: (String) -> Unit,
    windowSize: IntSize,
    testTag: String,
    menuTestTag: String,
    modifier: Modifier = Modifier,
    optionTag: (String) -> String = { "$menuTestTag-$it" },
    enabled: Boolean = true,
) {
    val colors = LocalRnoteColors.current
    val anchor = rememberRnoteAnchor()
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    var expanded by remember { mutableStateOf(false) }
    Box {
        PopControlRow(
            title = title,
            subtitle = subtitle,
            enabled = enabled,
            modifier = modifier
                .rnoteAnchor(anchor)
                .then(rnoteClickable(source, enabled, Role.DropdownList, onClick = { expanded = !expanded }))
                .background(if (expanded) colors.accentSoft else if (pressed) colors.hover else Color.Transparent)
                .alpha(if (enabled) 1f else 0.5f)
                .testTag(testTag),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = selectedLabel,
                    style = RnoteType.rowSubtitle.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                    modifier = Modifier.widthIn(max = 110.dp),
                )
                RnoteIcon(name = "chevronDown", size = 14.dp, tint = colors.textDim)
            }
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
                            testTag = optionTag(option.id),
                            onClick = {
                                expanded = false
                                if (option.id != selected) onSelect(option.id)
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * A spin row: title and subtitle at the left, the numeric value and round minus and plus
 * buttons at the right (value left of the buttons, after `SpinRow` of the settings page).
 * A typed number is taken when the field loses focus, when a step button acts on it and when
 * the popover closes, not only with Done.
 */
@Composable
internal fun PopSpinRow(
    title: String,
    subtitle: String?,
    value: Double,
    min: Double,
    max: Double,
    step: Double,
    digits: Int,
    label: String,
    testTag: String,
    onChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val focusManager = LocalFocusManager.current
    val shown = remember(value, digits) { formatPopNumber(value, digits) }
    var text by remember(shown) { mutableStateOf(shown) }
    fun rounded(v: Double): Double {
        val p = Math.pow(10.0, digits.toDouble())
        return Math.round(v * p) / p
    }
    fun commit(raw: String) {
        val n = PenOptions.parseNumber(raw)
        if (n == null) {
            text = shown
            return
        }
        val v = rounded(n.coerceIn(min, max))
        text = formatPopNumber(v, digits)
        if (abs(v - value) > 1e-9) onChange(v)
    }
    fun bump(delta: Double) {
        // A number that was typed and not confirmed yet is the one the step goes from
        val typed = PenOptions.parseNumber(text)?.let { rounded(it.coerceIn(min, max)) }
        val from = typed ?: value
        val v = rounded((from + delta).coerceIn(min, max))
        if (abs(v - value) > 1e-9) onChange(v)
    }
    val latestText by rememberUpdatedState(text)
    val latestCommit by rememberUpdatedState<(String) -> Unit> { commit(it) }
    // A typed number is taken when the field goes away, not only with Done
    DisposableEffect(Unit) { onDispose { latestCommit(latestText) } }
    val atMin = value <= min + 1e-9
    val atMax = value >= max - 1e-9
    PopControlRow(title = title, subtitle = subtitle, enabled = enabled, modifier = modifier) {
        Row(
            modifier = Modifier.alpha(if (enabled) 1f else 0.5f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PopNumberField(
                value = text,
                onValueChange = { text = it },
                onDone = {
                    commit(text)
                    focusManager.clearFocus()
                },
                onFocusChange = { focused -> if (!focused) commit(text) },
                contentDescription = label,
                enabled = enabled,
                testTag = testTag,
            )
            PopStepButton(
                icon = "minus",
                contentDescription = "Decrease $label",
                enabled = enabled && !atMin,
                onClick = { bump(-step) },
                testTag = "$testTag-minus",
            )
            PopStepButton(
                icon = "plus",
                contentDescription = "Increase $label",
                enabled = enabled && !atMax,
                onClick = { bump(step) },
                testTag = "$testTag-plus",
            )
        }
    }
}

/** The number of a spin row: right aligned, 48 dp tall, typed in with the decimal keyboard. */
@Composable
private fun PopNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    onDone: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    contentDescription: String,
    enabled: Boolean,
    testTag: String?,
) {
    val colors = LocalRnoteColors.current
    Box(
        modifier = Modifier
            .onFocusChanged { onFocusChange(it.hasFocus) }
            .widthIn(min = 56.dp)
            .heightIn(min = RnoteDimens.tap)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .clip(RoundedCornerShape(RnoteDimens.radiusControl))
            .background(colors.hover.copy(alpha = colors.hover.alpha * 0.6f))
            .semantics { this.contentDescription = contentDescription }
            .padding(horizontal = 8.dp, vertical = 12.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(fontSize = 15.2.sp, color = colors.text, textAlign = TextAlign.End),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.widthIn(min = 40.dp),
        )
    }
}

/** A round minus or plus button of a spin row; 48 dp touch target, the visual circle 40 dp. */
@Composable
private fun PopStepButton(
    icon: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val colors = LocalRnoteColors.current
    RnoteHighlightBox(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        modifier = Modifier.size(RnoteDimens.tap),
        testTag = testTag,
        contentDescription = contentDescription,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(colors.buttonBg),
            contentAlignment = Alignment.Center,
        ) {
            RnoteIcon(name = icon, size = 16.dp, tint = colors.text)
        }
    }
}

private fun formatPopNumber(value: Double, digits: Int): String =
    String.format(java.util.Locale.ROOT, "%.${digits}f", value)
