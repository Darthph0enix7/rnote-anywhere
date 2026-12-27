package com.rnote.android.ui.settingspage

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.PopupPlacement
import com.rnote.android.ui.components.RnoteAnchor
import com.rnote.android.ui.components.RnoteMenuCard
import com.rnote.android.ui.components.RnoteMenuItemRow
import com.rnote.android.ui.components.RnoteOption
import com.rnote.android.ui.components.RnotePopup
import com.rnote.android.ui.components.rnoteClickable
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType

/**
 * The width a dropdown needs so that none of its choices is cut with an ellipsis: the widest
 * label in the style of the dropdown, plus the chevron and the padding of the button.
 */
@Composable
internal fun rememberDropdownWidth(
    options: List<RnoteOption>,
    style: TextStyle,
    iconWidth: Dp = 16.dp,
    padding: Dp = 20.dp,
    spare: Dp = 6.dp,
): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(options, style, density, iconWidth, padding, spare) {
        val widest = options.maxOfOrNull { measurer.measure(it.label, style, maxLines = 1).size.width } ?: 0
        with(density) { widest.toDp() + iconWidth + padding + spare }
    }
}

/**
 * The dropdown of the shortcut rows that shows only the icon of the chosen pen (`iconOnly` of
 * Dropdown.svelte). The list shows the icons and the names of the pens.
 */
@Composable
internal fun PenDropdown(
    choices: List<Triple<String, String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    anchor: RnoteAnchor,
    windowSize: IntSize,
    label: String,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalRnoteColors.current
    var expanded by remember { mutableStateOf(false) }
    val current = choices.firstOrNull { it.first == selected } ?: choices.firstOrNull()
    val shape = RoundedCornerShape(RnoteDimens.radiusControl)
    Box(
        modifier = modifier
            .heightIn(min = RnoteDimens.tap)
            .widthIn(min = RnoteDimens.tap)
            .clip(shape)
            .then(rnoteClickable(remember { MutableInteractionSource() }, enabled, Role.DropdownList, onClick = { expanded = !expanded }))
            .background(colors.buttonBg)
            .then(if (expanded) Modifier.border(2.dp, colors.accentLine, shape) else Modifier)
            .alpha(if (enabled) 1f else 0.5f)
            .semantics { contentDescription = label }
            .testTag("$testTag-button")
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)) {
            if (current != null) RnoteIcon(name = current.third, size = 20.dp, tint = colors.text)
            RnoteIcon(name = "chevronDown", size = 14.dp, tint = colors.text)
        }
    }
    if (expanded) {
        RnotePopup(
            anchor = anchor,
            windowSize = windowSize,
            placement = PopupPlacement.BelowEnd,
            onDismissRequest = { expanded = false },
            width = 200.dp,
            testTag = "$testTag-menu",
        ) { metrics ->
            RnoteMenuCard(maxHeight = metrics.maxHeight, modifier = Modifier.fillMaxWidth()) {
                for ((id, name, icon) in choices) {
                    RnoteMenuItemRow(
                        label = name,
                        onClick = {
                            expanded = false
                            if (id != selected) onSelect(id)
                        },
                        checked = id == selected,
                        leadingIcon = icon,
                        testTag = "$testTag-menu-option-$id",
                    )
                }
            }
        }
    }
}

/**
 * A dropdown with a filled button, like the mode of a shortcut row (`filled` of Dropdown.svelte).
 */
@Composable
internal fun FilledDropdown(
    options: List<RnoteOption>,
    selected: String,
    onSelect: (String) -> Unit,
    anchor: RnoteAnchor,
    windowSize: IntSize,
    label: String,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalRnoteColors.current
    var expanded by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.id == selected } ?: options.firstOrNull()
    val shape = RoundedCornerShape(RnoteDimens.radiusControl)
    // Wide enough for its longest choice ("Temporary"), the chevron and the padding
    val textStyle = RnoteType.choiceName.copy(fontSize = 14.sp)
    val needed = rememberDropdownWidth(options, textStyle, iconWidth = 8.dp, padding = 20.dp)
    Row(
        modifier = modifier
            .heightIn(min = RnoteDimens.tap)
            .width(maxOf(110.dp, needed))
            .clip(shape)
            .then(rnoteClickable(remember { MutableInteractionSource() }, enabled, Role.DropdownList, onClick = { expanded = !expanded }))
            .background(colors.cardBg)
            .then(if (expanded) Modifier.border(2.dp, colors.accentLine, shape) else Modifier.border(1.dp, colors.borderSoft, shape))
            .alpha(if (enabled) 1f else 0.5f)
            .semantics { contentDescription = label }
            .testTag("$testTag-button")
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = current?.label ?: "",
            style = textStyle,
            color = colors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        RnoteIcon(name = "chevronDown", size = 14.dp, tint = colors.text)
    }
    if (expanded) {
        RnotePopup(
            anchor = anchor,
            windowSize = windowSize,
            placement = PopupPlacement.BelowEnd,
            onDismissRequest = { expanded = false },
            width = 200.dp,
            testTag = "$testTag-menu",
        ) { metrics ->
            RnoteMenuCard(maxHeight = metrics.maxHeight, modifier = Modifier.fillMaxWidth()) {
                for (option in options) {
                    RnoteMenuItemRow(
                        label = option.label,
                        onClick = {
                            expanded = false
                            if (option.id != selected) onSelect(option.id)
                        },
                        checked = option.id == selected,
                        testTag = "$testTag-menu-option-${option.id}",
                    )
                }
            }
        }
    }
}

