package com.rnote.android.ui.settingspage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.RnoteDropdown
import com.rnote.android.ui.components.RnoteHighlightBox
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.components.RnoteOption
import com.rnote.android.ui.components.rememberRnoteAnchor
import com.rnote.android.ui.components.rnoteAnchor
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType
import kotlin.math.abs

/*
 * The small controls of the settings page, after `web/src/ui/settings/`:
 * SpinRow, UnitEntry, the colour swatch of EditDocument and the cursor picker.
 */

/**
 * Lets a button act on a typed number that was not confirmed with Done yet, and lets Revert
 * put the field back to the value it shows. A row registers its field here on each composition.
 */
internal class PendingCommit {
    private var text: (() -> String)? = null
    private var commit: ((String) -> Unit)? = null
    private var reset: (() -> Unit)? = null

    fun register(text: () -> String, commit: (String) -> Unit, reset: () -> Unit) {
        this.text = text
        this.commit = commit
        this.reset = reset
    }

    /** Takes a number that was typed but not confirmed. */
    fun now() {
        commit?.invoke(text?.invoke() ?: return)
    }

    /** Puts the field back to the value it shows, throwing away a number that was typed. */
    fun clear() {
        reset?.invoke()
    }
}

/** A number with minus and plus buttons, after SpinRow.svelte: value, minus, plus. */
@Composable
internal fun SpinRow(
    value: Double,
    min: Double,
    max: Double,
    label: String,
    onChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
    step: Double = 1.0,
    digits: Int = 0,
    enabled: Boolean = true,
    testTag: String? = null,
    pending: PendingCommit? = null,
) {
    val colors = LocalRnoteColors.current
    val focusManager = LocalFocusManager.current
    val shown = remember(value, digits) { formatNumber(value, digits) }
    var text by remember(shown) { mutableStateOf(shown) }
    val rounded: (Double) -> Double = { v ->
        val p = Math.pow(10.0, digits.toDouble())
        Math.round(v * p) / p
    }
    fun commit(raw: String) {
        val n = parseNumber(raw)
        if (n == null) {
            text = shown
            return
        }
        val v = rounded(n.coerceIn(min, max))
        text = formatNumber(v, digits)
        if (!sameNumber(v, value)) onChange(v)
    }
    fun bump(delta: Double) {
        // A number that was typed and not confirmed yet is the one the step goes from
        val typed = parseNumber(text)?.let { rounded(it.coerceIn(min, max)) }
        val from = typed ?: value
        val v = rounded((from + delta).coerceIn(min, max))
        if (!sameNumber(v, value)) onChange(v)
    }
    val latestText by rememberUpdatedState(text)
    val latestCommit by rememberUpdatedState<(String) -> Unit> { commit(it) }
    // A typed number is taken when the field loses focus or the row goes away, not only with Done
    DisposableEffect(Unit) { onDispose { latestCommit(latestText) } }
    pending?.register({ latestText }, { latestCommit(it) }, { text = shown })
    Row(
        modifier = modifier.alpha(if (enabled) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        NumberField(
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
        RoundStepButton(
            icon = "minus",
            contentDescription = "Decrease $label",
            enabled = enabled && !atMin(value, min, digits),
            onClick = { bump(-step) },
            testTag = testTag?.let { "$it-minus" },
        )
        RoundStepButton(
            icon = "plus",
            contentDescription = "Increase $label",
            enabled = enabled && !atMax(value, max, digits),
            onClick = { bump(step) },
            testTag = testTag?.let { "$it-plus" },
        )
    }
}

/**
 * The number or length in a spin row: right aligned, 48 dp tall, typed in with the decimal keyboard.
 * The text field is inside a Box, because a single-line text field does not keep a min height itself.
 */
@Composable
private fun NumberField(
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

@Composable
private fun RoundStepButton(
    icon: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String?,
    iconSize: Dp = 16.dp,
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
            RnoteIcon(name = icon, size = iconSize, tint = colors.text)
        }
    }
}

private fun formatNumber(value: Double, digits: Int): String = String.format(java.util.Locale.ROOT, "%.${digits}f", value)
private fun sameNumber(a: Double, b: Double) = abs(a - b) < 1e-9
private fun atMin(value: Double, min: Double, digits: Int) = abs(value - min) <= 1e-9 || value <= min + 1e-9
private fun atMax(value: Double, max: Double, digits: Int) = abs(value - max) <= 1e-9 || value >= max - 1e-9

/** A number in the unit the user chose, after `web/src/ui/settings/measure.ts`. */
internal enum class MeasureUnit(val id: String, val label: String, val step: Double, val digits: Int) {
    PX("px", "Px", 1.0, 0),
    MM("mm", "Mm", 1.0, 1),
    CM("cm", "Cm", 0.1, 2),
    ;

    companion object {
        const val MM_IN_INCH = 25.4
        fun of(id: String): MeasureUnit = entries.firstOrNull { it.id == id } ?: PX

        /** The length [value] in [from] at [fromDpi], as [to] at [toDpi]. */
        fun convert(value: Double, from: MeasureUnit, fromDpi: Double, to: MeasureUnit, toDpi: Double): Double {
            val px = when (from) {
                PX -> value
                MM -> value / MM_IN_INCH * fromDpi
                CM -> value * 10.0 / MM_IN_INCH * fromDpi
            }
            return when (to) {
                PX -> px
                MM -> px / toDpi * MM_IN_INCH
                CM -> px / toDpi * MM_IN_INCH / 10.0
            }
        }
    }
}

/** The length in pixels, rounded to a thousandth so the file stays clean. */
internal fun roundPx(px: Double): Double = Math.round(px * 1000.0) / 1000.0

/** Parses a number with a comma or a point, or null for text that is not one. */
internal fun parseNumber(raw: String): Double? {
    val text = raw.trim().replace(',', '.')
    if (text.isEmpty()) return null
    return text.toDoubleOrNull()?.takeIf { it.isFinite() }
}

private val UnitOptions = MeasureUnit.entries.map { RnoteOption(it.id, it.label) }

/**
 * A length kept in pixels and shown in px, mm or cm for the document's dpi, after UnitEntry.svelte.
 * The unit is chosen with the dropdown; the same unit is passed in with [unit].
 */
@Composable
internal fun UnitEntry(
    valuePx: Double,
    dpi: Double,
    minPx: Double,
    maxPx: Double,
    label: String,
    unit: MeasureUnit,
    onUnit: (MeasureUnit) -> Unit,
    onChangePx: (Double) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String? = null,
    windowSize: androidx.compose.ui.unit.IntSize = androidx.compose.ui.unit.IntSize.Zero,
    pending: PendingCommit? = null,
    followDpi: Boolean = true,
) {
    val colors = LocalRnoteColors.current
    val focusManager = LocalFocusManager.current
    fun display(px: Double) = String.format(java.util.Locale.ROOT, "%.${unit.digits}f", MeasureUnit.convert(px, MeasureUnit.PX, dpi, unit, dpi))
    val shown = remember(valuePx, unit, dpi) { display(valuePx) }
    var text by remember(shown) { mutableStateOf(shown) }

    fun toPx(v: Double) = MeasureUnit.convert(v, unit, dpi, MeasureUnit.PX, dpi)
    // Another dpi changes the pixels of the same physical length, as the web and desktop keep
    // the value shown (UnitEntry.svelte): a page of 210 mm stays 210 mm when the dpi changes
    var lastDpi by remember { mutableStateOf(dpi) }
    val latestValuePx by rememberUpdatedState(valuePx)
    val latestUnit by rememberUpdatedState(unit)
    val latestOnChangePx by rememberUpdatedState(onChangePx)
    if (followDpi) LaunchedEffect(dpi) {
        if (dpi != lastDpi && dpi > 0 && lastDpi > 0) {
            val before = MeasureUnit.convert(latestValuePx, MeasureUnit.PX, lastDpi, latestUnit, lastDpi)
            val px = MeasureUnit.convert(before, latestUnit, dpi, MeasureUnit.PX, dpi)
            if (!sameNumber(px, latestValuePx)) latestOnChangePx(px.coerceIn(minPx, maxPx))
        }
        lastDpi = dpi
    }
    fun commit(raw: String) {
        val n = parseNumber(raw)
        if (n == null) {
            text = shown
            return
        }
        val px = toPx(n).coerceIn(minPx, maxPx)
        text = display(px)
        if (!sameNumber(px, valuePx)) onChangePx(px)
    }
    fun bump(sign: Double) {
        // A number that was typed and not confirmed yet is the one the step goes from
        val typed = parseNumber(text)?.let { toPx(it).coerceIn(minPx, maxPx) }
        val current = typed?.let { MeasureUnit.convert(it, MeasureUnit.PX, dpi, unit, dpi) }
            ?: MeasureUnit.convert(valuePx, MeasureUnit.PX, dpi, unit, dpi)
        val px = toPx(current + sign * unit.step).coerceIn(minPx, maxPx)
        if (!sameNumber(px, valuePx)) onChangePx(px)
    }
    val latestText by rememberUpdatedState(text)
    val latestCommit by rememberUpdatedState<(String) -> Unit> { commit(it) }
    DisposableEffect(Unit) { onDispose { latestCommit(latestText) } }
    pending?.register({ latestText }, { latestCommit(it) }, { text = shown })
    val anchor = rememberRnoteAnchor()
    val atMin = valuePx <= minPx + 1e-9
    val atMax = valuePx >= maxPx - 1e-9
    Row(
        modifier = modifier.alpha(if (enabled) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        NumberField(
            value = text,
            onValueChange = { text = it },
            onDone = {
                commit(text)
                focusManager.clearFocus()
            },
            onFocusChange = { focused -> if (!focused) commit(text) },
            contentDescription = "$label (${unit.label.lowercase()})",
            enabled = enabled,
            testTag = testTag,
        )
        RoundStepButton(
            icon = "minus",
            contentDescription = "Decrease $label",
            enabled = enabled && !atMin,
            onClick = { bump(-1.0) },
            testTag = testTag?.let { "$it-minus" },
        )
        RoundStepButton(
            icon = "plus",
            contentDescription = "Increase $label",
            enabled = enabled && !atMax,
            onClick = { bump(1.0) },
            testTag = testTag?.let { "$it-plus" },
        )
        Box {
            RnoteDropdown(
                options = UnitOptions,
                selected = unit.id,
                onSelect = { onUnit(MeasureUnit.of(it)) },
                anchor = anchor,
                windowSize = windowSize,
                label = "$label: unit",
                enabled = enabled,
                modifier = Modifier.width(72.dp).rnoteAnchor(anchor),
                testTag = testTag?.let { "$it-unit-dropdown" },
                menuTestTag = testTag?.let { "$it-unit-dropdown-menu" },
            )
        }
    }
}

/** The colour button of the Document group (`.swatch` of EditDocument.svelte): a square with the colour. */
@Composable
internal fun ColorSwatchButton(
    color: com.rnote.android.ui.settings.RnoteColor,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String? = null,
) {
    val colors = LocalRnoteColors.current
    // A checkerboard shows where the colour is transparent
    val shape = RoundedCornerShape(10.dp)
    RnoteHighlightBox(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        modifier = modifier
            .size(RnoteDimens.tap)
            .semantics { this.contentDescription = contentDescription }
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(shape)
                .border(1.dp, colors.swatchBorder, shape),
        ) {
            Canvas(modifier = Modifier.size(42.dp)) {
                val cell = 7.dp.toPx()
                val light = Color.White
                val dark = Color(0xFFD0D0D0)
                var y = 0f
                var row = 0
                while (y < size.height) {
                    var x = 0f
                    var col = row
                    while (x < size.width) {
                        drawRect(color = if (col % 2 == 0) light else dark, topLeft = Offset(x, y), size = androidx.compose.ui.geometry.Size(cell, cell))
                        x += cell
                        col++
                    }
                    y += cell
                    row++
                }
                drawRect(color = color.toCompose())
            }
        }
    }
}

/** A text button of the settings page: `.pill`, without the material ink. */
@Composable
internal fun SettingsPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    suggested: Boolean = false,
    testTag: String? = null,
    icon: String? = null,
) {
    val colors = LocalRnoteColors.current
    RnoteHighlightBox(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(RnoteDimens.radiusControl),
        modifier = modifier
            .heightIn(min = RnoteDimens.tap)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = RnoteDimens.tap)
                .clip(RoundedCornerShape(RnoteDimens.radiusControl))
                .background(if (suggested) colors.accent else colors.buttonBg)
                .padding(horizontal = 14.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) RnoteIcon(name = icon, size = 16.dp, tint = if (suggested) colors.onAccent else colors.text)
            Text(
                text = text,
                style = RnoteType.button.copy(fontWeight = FontWeight.Bold),
                color = if (suggested) colors.onAccent else colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * A row of the settings page with a small control: [title], [subtitle] on the left, [control]
 * on the right. When the text would be narrower than 110 dp the control moves below it, like the
 * wrapping rows of the web settings page.
 */
@Composable
internal fun ControlRow(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    testTag: String? = null,
    enabled: Boolean = true,
    control: @Composable () -> Unit,
) {
    Layout(
        content = {
            SettingsTexts(title, subtitle, enabled)
            // In a box, so that an open list does not count as one more child and move the control
            Box { control() }
        },
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = RnoteDimens.rowHeight)
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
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

/** The title and subtitle of a row (`.texts` of controls.css). */
@Composable
internal fun SettingsTexts(title: String, subtitle: String?, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val colors = LocalRnoteColors.current
    Column(modifier = modifier.alpha(if (enabled) 1f else 0.5f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = RnoteType.rowTitle, color = colors.text)
        if (subtitle != null) Text(subtitle, style = RnoteType.rowSubtitle, color = colors.textDim)
    }
}

/** The outline icon button of a group head (`.icon-btn` of EditDocument.svelte), 48 dp touch target. */
@Composable
internal fun GroupIconButton(
    icon: String,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    testTag: String? = null,
) {
    RnoteIconButton(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        enabled = enabled,
        iconSize = 18.dp,
        visualSize = 40.dp,
        round = true,
        testTag = testTag,
    )
}

