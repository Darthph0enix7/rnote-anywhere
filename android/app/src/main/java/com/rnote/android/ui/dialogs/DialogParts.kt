package com.rnote.android.ui.dialogs

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.semantics.Role
import com.rnote.android.ui.components.PopupPlacement
import com.rnote.android.ui.components.RnoteMenuCard
import com.rnote.android.ui.components.RnoteMenuItemRow
import com.rnote.android.ui.components.RnotePopup
import com.rnote.android.ui.components.rememberRnoteAnchor
import com.rnote.android.ui.components.rnoteAnchor
import com.rnote.android.ui.icons.RnoteIcon
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.RnoteSwitch
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.LocalRnoteMotion
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType
import kotlin.math.roundToInt

/**
 * A titled group of settings, like `.group` + `.boxed` of `web/src/controls.css`: a bold
 * title above a rounded card of rows, 56 dp tall, separated by hairlines. The option rows
 * are not clickable themselves: the control sits at the right.
 */
@Composable
internal fun DialogGroup(
    title: String,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalRnoteColors.current
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (title.isNotEmpty() || header != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = RnoteType.sectionTitle,
                    color = colors.text,
                    modifier = Modifier.weight(1f),
                )
                if (header != null) header()
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(RnoteDimens.radiusCard))
                .background(colors.cardBg)
                .border(RnoteDimens.hairline, colors.cardLine, RoundedCornerShape(RnoteDimens.radiusCard)),
            content = content,
        )
    }
}

/** A hairline between two rows of a group or a card; nothing before the first row. */
@Composable
internal fun DialogRowSeparator() {
    Box(modifier = Modifier.fillMaxWidth().height(RnoteDimens.hairline).background(LocalRnoteColors.current.cardLine))
}

/**
 * One row of a group: title and subtitle at the left, the control at the right. A disabled
 * row dims its texts, as `.boxed-row:has(:disabled) > .texts` does.
 */
@Composable
internal fun DialogRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    first: Boolean = false,
    control: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = LocalRnoteColors.current
    Column(modifier = modifier.fillMaxWidth()) {
        if (!first) DialogRowSeparator()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = RnoteDimens.rowHeight)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                // The tokens already carry their alpha (--text 80%, --text-dim 55%): a disabled
                // row halves it, a darkening multiplies, it never becomes solid.
                Text(
                    text = title,
                    style = RnoteType.rowTitle,
                    color = colors.text.copy(alpha = colors.text.alpha * if (enabled) 1f else 0.5f),
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = RnoteType.rowSubtitle,
                        color = colors.textDim.copy(alpha = colors.textDim.alpha * if (enabled) 1f else 0.5f),
                    )
                }
            }
            if (control != null) {
                Row(verticalAlignment = Alignment.CenterVertically, content = control)
            }
        }
    }
}

/** A small centred field at the right of a row: 48 dp tall, 8 dp radius, 1 dp border, like `.input`. */
@Composable
internal fun SmallField(
    value: String,
    onValueChange: (String) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    width: Int = 96,
    contentDescription: String? = null,
    testTag: String? = null,
) {
    val colors = LocalRnoteColors.current
    val focusManager = LocalFocusManager.current
    val shape = RoundedCornerShape(8.dp)
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .height(RnoteDimens.tap)
            .width(width.dp)
            // A field that is off is pale, text and ring alike, as `.spin input:disabled`
            // (opacity 0.45) of the web.
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, if (focused) colors.accent else colors.border, shape),
        contentAlignment = Alignment.Center,
    ) {
        BasicTextField(
            value = value,
            onValueChange = { if (enabled) onValueChange(it) },
            enabled = enabled,
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp)
                .onFocusChanged { focused = it.isFocused }
                .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier)
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
            textStyle = RnoteType.input.copy(color = colors.text, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    onCommit()
                    focusManager.clearFocus()
                },
            ),
            decorationBox = { inner -> Box(contentAlignment = Alignment.Center) { inner() } },
        )
    }
}

/** A switch of a group row: the 46 x 26 switch of `controls.css`; the touch target is 48 dp. */
@Composable
internal fun RowSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String? = null,
) {
    RnoteSwitch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        compact = false,
        modifier = modifier.padding(2.dp),
        testTag = testTag,
    )
}

/**
 * A progress line with a bar and a message under it, like `.progress` of ExportDialog.svelte:
 * an 8 dp rounded bar with the accent fill and a small dim message. The fill moves over
 * 160 ms, and not at all with motion off.
 */
@Composable
internal fun DialogProgress(
    done: Int,
    total: Int,
    message: String,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    val colors = LocalRnoteColors.current
    val motion = LocalRnoteMotion.current
    val fraction = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0.05f
    val shown by animateFloatAsState(
        targetValue = fraction,
        animationSpec = motion.tween(160, RnoteMotion.Ease),
        label = "progress",
    )
    Column(
        modifier = modifier.fillMaxWidth().then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(50))
                .background(colors.border),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(shown)
                    .height(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(colors.accent),
            )
        }
        Text(text = message, style = RnoteType.hint.copy(fontSize = 12.8.sp), color = colors.textDim)
    }
}

/** A red message under a form, like `.form-error`. */
@Composable
internal fun FormError(text: String, modifier: Modifier = Modifier, testTag: String? = null) {
    Text(
        text = text,
        style = DialogTextStyle,
        color = LocalRnoteColors.current.danger,
        modifier = modifier.fillMaxWidth().then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
    )
}

/** An accent message, like `.form-ok`. */
@Composable
internal fun FormOk(text: String, modifier: Modifier = Modifier, testTag: String? = null) {
    Text(
        text = text,
        style = DialogTextStyle,
        color = LocalRnoteColors.current.accentStrong,
        modifier = modifier.fillMaxWidth().then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
    )
}

/** A list of things that could not be done, in a soft red card, like `.problems`. */
@Composable
internal fun ProblemsCard(head: String, problems: List<String>, modifier: Modifier = Modifier, testTag: String? = null) {
    val colors = LocalRnoteColors.current
    if (problems.isEmpty()) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.dangerSoft)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text = head, style = DialogTextStyle.copy(fontWeight = FontWeight.SemiBold), color = colors.text)
        for (problem in problems) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "•", style = DialogTextStyle, color = colors.text)
                Text(text = problem, style = DialogTextStyle, color = colors.text, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** A soft accent notice, like `.notice`. */
@Composable
internal fun NoticeCard(text: String, modifier: Modifier = Modifier, testTag: String? = null) {
    val colors = LocalRnoteColors.current
    Text(
        text = text,
        style = DialogTextStyle,
        color = colors.text,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.accentSoft)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
    )
}

/** A plain dim line of text, like `.muted` or `.save-note`. */
@Composable
internal fun MutedText(text: String, modifier: Modifier = Modifier, testTag: String? = null) {
    Text(
        text = text,
        style = DialogTextStyle,
        color = LocalRnoteColors.current.textDim,
        modifier = modifier.fillMaxWidth().then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
    )
}

/** The `.card` of ImportPdfDialog.svelte: a rounded card with a ring. */
@Composable
internal fun DialogCardBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalRnoteColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(RnoteDimens.radiusCard))
            .background(colors.cardBg)
            .border(RnoteDimens.hairline, colors.cardLine, RoundedCornerShape(RnoteDimens.radiusCard))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        content = content,
    )
}

/**
 * A dropdown of a dialog row, after a select of the export and import dialogs: the closed
 * field is only as wide as its options need (the longest label plus the chevron, at least
 * 96 dp, at most 240 dp), so the text at the left of the row gets the rest. The list opens
 * in a popover at the field with [RnotePopup], like the menus; the chosen item is marked
 * with a check.
 */
@Composable
internal fun DialogSelect(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    enabled: Boolean,
    contentDescription: String,
    testTag: String,
    modifier: Modifier = Modifier,
    minWidth: androidx.compose.ui.unit.Dp = 96.dp,
    maxWidth: androidx.compose.ui.unit.Dp = 240.dp,
) {
    val colors = LocalRnoteColors.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val shape = RoundedCornerShape(8.dp)
    val anchor = rememberRnoteAnchor()
    val windowSize = LocalWindowInfo.current.containerSize
    var expanded by remember { mutableStateOf(false) }
    val label = options.firstOrNull { it.first == selected }?.second ?: selected
    // As wide as the widest option: a select of the browser sizes itself to its options. The
    // closed field shows the label in the input style; the list shows it in the menu item
    // style, which is a little larger, so the list is measured with that.
    val widest = options.maxOfOrNull { measurer.measure(it.second, RnoteType.input).size.width } ?: 0
    val widestItem = options.maxOfOrNull { measurer.measure(it.second, RnoteType.menuItem).size.width } ?: 0
    val fieldWidth = with(density) { (widest.toDp() + 16.dp + 6.dp + 20.dp).coerceIn(minWidth, maxWidth) }
    // The list is as wide as its longest entry plus the check mark: the card's 6 + 6 dp, the
    // item's 8 dp start and 12 dp end, the 18 dp check slot and the 6 dp gap (`.menu-item`).
    val listMax = with(density) { (windowSize.width - 16.dp.toPx()).toDp() }.coerceAtLeast(96.dp)
    val listCap = if (listMax < maxWidth) listMax else maxWidth
    val listWidth = with(density) { (widestItem.toDp() + 6.dp + 6.dp + 8.dp + 18.dp + 6.dp + 12.dp) }
        .coerceIn(minWidth.coerceAtMost(listCap), listCap)
    Row(
        modifier = modifier
            .height(RnoteDimens.tap)
            .width(fieldWidth)
            .clip(shape)
            .rnoteAnchor(anchor)
            .background(colors.surface)
            .border(1.dp, if (expanded) colors.accent else colors.border, shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                role = Role.DropdownList,
                onClick = { expanded = true },
            )
            .semantics { this.contentDescription = contentDescription + ": " + label }
            .testTag(testTag)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(text = label, style = RnoteType.input, color = colors.text, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
        RnoteIcon(name = "chevronDown", size = 16.dp, tint = colors.text)
    }
    if (expanded) {
        RnotePopup(
            anchor = anchor,
            windowSize = windowSize,
            placement = PopupPlacement.BelowStart,
            onDismissRequest = { expanded = false },
            width = listWidth,
        ) { metrics ->
            RnoteMenuCard(testTag = testTag + "-menu", maxHeight = metrics.maxHeight) {
                options.forEach { (id, itemLabel) ->
                    RnoteMenuItemRow(
                        label = itemLabel,
                        onClick = {
                            expanded = false
                            onSelect(id)
                        },
                        checked = id == selected,
                        testTag = testTag + "-" + id,
                    )
                }
            }
        }
    }
}
internal val DialogTextStyle = RnoteType.dialogSub.copy(fontSize = 13.76.sp, lineHeight = 19.sp)

/** The percentage a progress fill shows, rounded like the web's width. */
internal fun progressPercent(done: Int, total: Int): Int = if (total > 0) ((done.toFloat() / total) * 100f).roundToInt() else 5