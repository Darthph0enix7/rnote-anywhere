package com.rnote.android.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ripple
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.LocalRnoteContentColor
import com.rnote.android.ui.theme.LocalRnoteMotion
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteShadows
import com.rnote.android.ui.theme.RnoteType
import com.rnote.android.ui.theme.rnoteShadow

/**
 * A switch, as the `role="switch"` inputs of controls.css and SettingsBar.svelte.
 * [compact] is the 40 x 24 switch of the settings popovers; the default is the
 * 46 x 26 switch of settings rows (controls.css).
 */
@Composable
fun RnoteSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    compact: Boolean = false,
    testTag: String? = null,
) {
    val colors = LocalRnoteColors.current
    val motion = LocalRnoteMotion.current
    val trackW = if (compact) 40.dp else 46.dp
    val trackH = if (compact) 24.dp else 26.dp
    val thumb = if (compact) 18.dp else 20.dp
    val inset = 3.dp
    val travel = trackW - thumb - inset * 2
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = motion.tween(if (compact) 140 else RnoteMotion.NORMAL_MS, RnoteMotion.Ease),
        label = "switchThumb",
    )
    val trackColor by animateColorSafe(
        target = if (checked) colors.accent else colors.switchBg,
        durationMs = if (compact) 120 else RnoteMotion.NORMAL_MS,
    )
    @Composable
    fun Visual() {
        Box(
            modifier = Modifier
                .size(trackW, trackH)
                .clip(CircleShape)
                .background(trackColor),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .padding(start = inset)
                    .size(thumb)
                    .graphicsLayer { translationX = travel.toPx() * progress }
                    .background(Color.White, CircleShape)
                    // The shadow is drawn behind the white knob; it must come after the
                    // background, or the knob is not drawn at all.
                    .rnoteShadow(
                        radius = thumb / 2,
                        layers = listOf(
                            com.rnote.android.ui.theme.RnoteShadowLayer(
                                dx = 0.dp,
                                dy = if (compact) 1.dp else 2.dp,
                                blur = if (compact) 2.dp else 4.dp,
                                color = Color.Black.copy(alpha = if (compact) 0.25f else 0.20f),
                            ),
                        ),
                    ),
            )
        }
    }
    if (onCheckedChange == null) {
        Box(modifier = modifier.alpha(if (enabled) 1f else 0.5f)) { Visual() }
        return
    }
    var rowModifier = modifier
        .clip(CircleShape)
        .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
        .alpha(if (enabled) 1f else 0.5f)
    if (testTag != null) rowModifier = rowModifier.testTag(testTag)
    Box(modifier = rowModifier, contentAlignment = Alignment.CenterStart) { Visual() }
}

@Composable
private fun animateColorSafe(target: Color, durationMs: Int): androidx.compose.runtime.State<Color> {
    val motion = LocalRnoteMotion.current
    return androidx.compose.animation.animateColorAsState(
        targetValue = target,
        animationSpec = motion.tween(durationMs, RnoteMotion.Ease),
        label = "switchTrack",
    )
}

/**
 * A row with a switch: the whole row toggles, the touch target is at least 48 dp.
 * `.switch-row` of SettingsBar.svelte and `.boxed-row` of controls.css.
 */
@Composable
fun RnoteSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    compact: Boolean = true,
    testTag: String? = null,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    var m = modifier
        .heightIn(min = RnoteDimens.tap)
        .clip(RoundedCornerShape(RnoteDimens.radiusControl))
        .toggleable(value = checked, enabled = enabled, role = Role.Switch, interactionSource = source, indication = null, onValueChange = onCheckedChange)
        .background(if (pressed) colors.hover else Color.Transparent)
        .padding(horizontal = 4.dp, vertical = 4.dp)
    if (testTag != null) m = m.testTag(testTag)
    Row(
        modifier = m,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = if (compact) RnoteType.choiceName else RnoteType.rowTitle, color = colors.text)
            if (subtitle != null) Text(text = subtitle, style = if (compact) RnoteType.choiceHint else RnoteType.rowSubtitle, color = colors.textDim)
        }
        RnoteSwitch(checked = checked, onCheckedChange = null, enabled = enabled, compact = compact)
    }
}

/**
 * A chip of a choice: the `.chip` buttons of the settings popovers. The visible
 * height is 48 dp, the selected one has the accent colour.
 */
@Composable
fun RnoteChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    role: Role = Role.RadioButton,
    testTag: String? = null,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shape = RoundedCornerShape(RnoteDimens.radiusControl)
    var m = modifier
        .heightIn(min = RnoteDimens.tap)
        .widthIn(min = RnoteDimens.tap)
        .clip(shape)
        .then(rnoteClickable(source, enabled, role, onClick = onClick))
        .background(if (selected) colors.accentSoft else colors.surface2)
        .border(RnoteDimens.hairline, if (selected) colors.accentLine else colors.border, shape)
        .alpha(if (enabled) 1f else 0.5f)
    if (testTag != null) m = m.testTag(testTag)
    Box(modifier = m, contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = if (selected) RnoteType.chipActive else RnoteType.chip,
            color = if (pressed) colors.text.copy(alpha = 0.6f) else colors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** One choice of a segmented group: a label, an icon, or both. */
data class SegmentOption(
    val id: String,
    val label: String? = null,
    val icon: String? = null,
    val contentDescription: String = label ?: id,
)

/**
 * Joined buttons for a choice, like `.linked` of controls.css: one row clipped to
 * one rounded rectangle, with a hairline between the buttons. The pressed ones
 * have the colour [activeColor] (the text colour at 30 % like the web, or the
 * button hover colour for the pills of a menu).
 */
@Composable
fun RnoteSegmented(
    options: List<SegmentOption>,
    selected: Set<String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    multiple: Boolean = false,
    pill: Boolean = true,
    activeColor: Color = LocalRnoteColors.current.text.copy(alpha = 0.30f),
    height: Dp = RnoteDimens.tap,
    fill: Boolean = true,
    iconSize: Dp = 16.dp,
    enabled: Boolean = true,
    testTagPrefix: String? = null,
) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(RnoteDimens.radiusControl)
    Row(
        modifier = modifier
            .height(height)
            .clip(shape)
            // One rounded box around the whole group (`.linked` of controls.css).
            .border(RnoteDimens.hairline, colors.border, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, option ->
            val isOn = option.id in selected
            val source = remember(option.id) { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            val background = if (isOn || pressed) {
                if (pressed) colors.pressed else activeColor
            } else {
                if (pill) colors.buttonBg else Color.Transparent
            }
            val cellModifier = (if (fill) Modifier.weight(1f) else Modifier.widthIn(min = height)) then
                Modifier
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(0.dp))
                    .then(
                        if (multiple) {
                            Modifier.toggleable(
                                value = isOn,
                                enabled = enabled,
                                role = Role.Checkbox,
                                interactionSource = source,
                                indication = ripple(color = colors.text.copy(alpha = 0.10f)),
                                onValueChange = { onSelect(option.id) },
                            )
                        } else {
                            Modifier.selectable(
                                selected = isOn,
                                enabled = enabled,
                                role = Role.RadioButton,
                                interactionSource = source,
                                indication = ripple(color = colors.text.copy(alpha = 0.10f)),
                                onClick = { onSelect(option.id) },
                            )
                        },
                    )
                    .background(background)
                    .then(
                        // A hairline between two parts, not a border around each (that would
                        // double the line and break the rounded corners).
                        if (index > 0) {
                            Modifier.drawBehind {
                                drawLine(
                                    color = colors.border,
                                    start = androidx.compose.ui.geometry.Offset(0f, 0f),
                                    end = androidx.compose.ui.geometry.Offset(0f, size.height),
                                    strokeWidth = RnoteDimens.hairline.toPx(),
                                )
                            }
                        } else {
                            Modifier
                        },
                    )
            var m = cellModifier
            if (testTagPrefix != null) m = m.testTag("$testTagPrefix-${option.id}")
            Box(
                modifier = m
                    .semantics { contentDescription = option.contentDescription }
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (option.icon != null) RnoteIcon(name = option.icon, size = iconSize, tint = colors.text)
                    if (option.label != null) {
                        Text(
                            text = option.label,
                            style = RnoteType.chip,
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

