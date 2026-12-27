package com.rnote.android.ui.settingspage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.components.RnoteDropdown
import com.rnote.android.ui.components.RnoteOption
import com.rnote.android.ui.components.RnoteSwitch
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.rememberRnoteAnchor
import com.rnote.android.ui.components.rnoteAnchor
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType

/** The six pens as the shortcut rows choose them (PEN_STYLES of defaults.ts), with the tool bar icons. */
val PenStyleChoices: List<Triple<String, String, String>> = listOf(
    Triple("brush", "Brush", "pen-brush"),
    Triple("shaper", "Shaper", "pen-shaper"),
    Triple("typewriter", "Typewriter", "pen-typewriter"),
    Triple("eraser", "Eraser", "pen-eraser"),
    Triple("selector", "Selector", "pen-selector"),
    Triple("tools", "Tools", "pen-tools"),
)

/**
 * The choices of a pen action or mode dropdown: the label and the kind.
 */
@Composable
internal fun ShortcutRow(
    title: String,
    subtitle: String,
    icon: String,
    /** The pen style shown, one of `PenStyleChoices`. */
    style: String,
    /** `temporary`, `permanent`, `toggle` or `disabled`. */
    mode: String,
    windowSize: IntSize,
    onStyle: (String) -> Unit,
    onMode: (String) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** Extra choice below, for the second pen button that can move the page instead. */
    extra: (@Composable () -> Unit)? = null,
) {
    val colors = LocalRnoteColors.current
    val anchorStyle = rememberRnoteAnchor()
    val anchorMode = rememberRnoteAnchor()
    Column(modifier = modifier.fillMaxWidth().testTag(testTag)) {
        Layout(
            content = {
                Row(
                    modifier = Modifier.size(40.dp).alpha(if (enabled) 1f else 0.5f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    RnoteIcon(name = icon, size = 32.dp, tint = colors.text)
                }
                SettingsTexts(title, subtitle, enabled)
                Row(
                    modifier = Modifier.alpha(if (enabled) 1f else 0.5f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Only the icon of the chosen pen is shown, like the icon-only dropdown of the web
                    Box {
                        PenDropdown(
                            choices = PenStyleChoices,
                            selected = style,
                            onSelect = onStyle,
                            anchor = anchorStyle,
                            windowSize = windowSize,
                            label = "$title: pen",
                            enabled = enabled,
                            modifier = Modifier.rnoteAnchor(anchorStyle),
                            testTag = "shortcut-style-$testTag",
                        )
                    }
                    Box {
                        FilledDropdown(
                            options = ModeOptions,
                            selected = mode,
                            onSelect = onMode,
                            anchor = anchorMode,
                            windowSize = windowSize,
                            label = "$title: mode",
                            enabled = enabled,
                            modifier = Modifier.rnoteAnchor(anchorMode),
                            testTag = "shortcut-mode-$testTag",
                        )
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = RnoteDimens.rowHeight)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) { measurables, constraints ->
            val gap = 10.dp.roundToPx()
            val minText = 140.dp.roundToPx()
            val width = constraints.maxWidth
            val picture = measurables[0].measure(constraints.copy(minWidth = 0))
            val controls = measurables[2].measure(constraints.copy(minWidth = 0))
            val beside = width - picture.width - gap - controls.width - gap
            if (beside >= minText) {
                val texts = measurables[1].measure(constraints.copy(minWidth = 0, maxWidth = beside))
                val h = maxOf(picture.height, texts.height, controls.height)
                layout(width, h) {
                    picture.placeRelative(0, (h - picture.height) / 2)
                    texts.placeRelative(picture.width + gap, (h - texts.height) / 2)
                    controls.placeRelative(width - controls.width, (h - controls.height) / 2)
                }
            } else {
                // The controls go below the text, right aligned, like the wrapped rows of the web
                val textsWidth = width - picture.width - gap
                val texts = measurables[1].measure(constraints.copy(minWidth = 0, maxWidth = textsWidth))
                val top = maxOf(picture.height, texts.height)
                val h = top + gap + controls.height
                layout(width, h) {
                    picture.placeRelative(0, (top - picture.height) / 2)
                    texts.placeRelative(picture.width + gap, (top - texts.height) / 2)
                    controls.placeRelative(width - controls.width, top + gap)
                }
            }
        }
        // Extra content (Moves the Page) sits inside the 14 dp side padding of the row, as in web
        if (extra != null) Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp)) { extra() }
    }
}

internal val ModeOptions = listOf(
    RnoteOption("temporary", "Temporary"),
    RnoteOption("permanent", "Permanent"),
    RnoteOption("toggle", "Toggle"),
    RnoteOption("disabled", "Disabled"),
)

/**
 * The switch inside a shortcut row, for the second pen button that moves the page
 * (`.ss-choice` of SettingsPanel.svelte): a 1 px line above, then the choice with its texts.
 */
@Composable
internal fun ShortcutChoice(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Column(modifier = modifier.fillMaxWidth().padding(top = 8.dp)) {
        Box(modifier = Modifier.fillMaxWidth().height(RnoteDimens.hairline).background(colors.borderSoft))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = RnoteDimens.rowHeight)
                .toggleable(value = checked, enabled = true, role = Role.Switch, interactionSource = source, indication = null, onValueChange = onCheckedChange)
                .background(if (pressed) colors.hover else Color.Transparent)
                .padding(vertical = 8.dp)
                .testTag(testTag),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = RnoteType.rowTitle.copy(fontSize = 14.4.sp), color = colors.text)
                Text(subtitle, style = RnoteType.rowSubtitle.copy(fontSize = 12.48.sp), color = colors.textDim)
            }
            RnoteSwitch(checked = checked, onCheckedChange = null, compact = false)
        }
    }
}
