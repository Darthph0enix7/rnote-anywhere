package com.rnote.android.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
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
import com.rnote.android.ui.theme.RnoteType

/** The ripple of the interface: a soft tint of the text colour, like the highlight of libadwaita. */
@Composable
internal fun rnoteClickable(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    role: Role? = null,
    onClickLabel: String? = null,
    onClick: () -> Unit,
): Modifier {
    val colors = LocalRnoteColors.current
    return Modifier.clickable(
        interactionSource = interactionSource,
        indication = ripple(color = colors.text.copy(alpha = 0.10f)),
        enabled = enabled,
        role = role,
        onClickLabel = onClickLabel,
        onClick = onClick,
    )
}

/**
 * The background of a button that is on or pressed: the highlight fades in and out
 * over 200 ms (MOTION.md), and is there at once when motion is off.
 */
@Composable
internal fun rememberButtonBackground(on: Boolean, pressed: Boolean, activeColor: Color): Color {
    val motion = LocalRnoteMotion.current
    val alpha = animateFloatAsState(
        targetValue = if (on) 1f else 0f,
        animationSpec = motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.Ease),
        label = "highlight",
    ).value
    val colors = LocalRnoteColors.current
    return if (pressed) colors.pressed else activeColor.copy(alpha = activeColor.alpha * alpha)
}

/**
 * The common core of the buttons of the interface: a rounded box that is clickable,
 * whose background is the pressed or selected highlight. The modifier is the
 * clickable area, which is at least 48 dp (or the visual size when larger).
 */
@Composable
fun RnoteHighlightBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    radius: Dp = RnoteDimens.radiusControl,
    shape: Shape = RoundedCornerShape(radius),
    role: Role? = null,
    testTag: String? = null,
    contentDescription: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val background = rememberButtonBackground(selected, pressed && enabled, colors.selected)
    var m = modifier
        .clip(shape)
        .then(rnoteClickable(source, enabled, role, onClick = onClick))
        .background(background)
    if (testTag != null) m = m.testTag(testTag)
    if (contentDescription != null) m = m.semantics { this.contentDescription = contentDescription }
    if (!enabled) m = m.alpha(0.35f)
    Box(modifier = m, contentAlignment = Alignment.Center, content = content)
}

/**
 * An icon button of the header, bars and lists (`.icon-btn` of app.css): the visible
 * part is [visualSize], the touch target 48 dp. [tint] colours the icon; `on` uses the selected highlight.
 */
@Composable
fun RnoteIconButton(
    icon: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    iconSize: Dp = 18.dp,
    visualSize: Dp = 40.dp,
    round: Boolean = false,
    radius: Dp = RnoteDimens.radiusControl,
    tint: Color = LocalRnoteContentColor.current,
    disabledAlpha: Float = 0.35f,
    testTag: String? = null,
    role: Role = Role.Button,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val background = rememberButtonBackground(selected, pressed && enabled, colors.selected)
    val shape = if (round) CircleShape else RoundedCornerShape(radius)
    var boxModifier = modifier
        .sizeIn(minWidth = RnoteDimens.tap, minHeight = RnoteDimens.tap)
        .clip(shape)
        // No ripple: the press shows as the pressed colour of the one box, like `.icon-btn:active` on the web.
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = role, onClick = onClick)
        .semantics { this.contentDescription = contentDescription }
    if (testTag != null) boxModifier = boxModifier.testTag(testTag)
    Box(modifier = boxModifier, contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(visualSize)
                .clip(shape)
                .background(background)
                .alpha(if (enabled) 1f else disabledAlpha),
            contentAlignment = Alignment.Center,
        ) {
            RnoteIcon(name = icon, size = iconSize, tint = tint)
        }
    }
}

/** What kind of button of app.css this is. */
enum class RnoteButtonKind { Default, Primary, Danger, TextButton, Pill, Suggested, Destructive }

/** A button with text: `.btn`, `.text-btn` and `.pill` of app.css and controls.css. */
@Composable
fun RnoteButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: RnoteButtonKind = RnoteButtonKind.Default,
    enabled: Boolean = true,
    icon: String? = null,
    iconSize: Dp = 16.dp,
    testTag: String? = null,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shape = RoundedCornerShape(
        when (kind) {
            RnoteButtonKind.Default, RnoteButtonKind.Primary, RnoteButtonKind.Danger -> RnoteDimens.radiusButton
            RnoteButtonKind.TextButton -> RnoteDimens.radiusControl
            RnoteButtonKind.Pill, RnoteButtonKind.Suggested, RnoteButtonKind.Destructive -> RnoteDimens.radiusControl
        },
    )
    val background = when (kind) {
        RnoteButtonKind.Default -> when {
            pressed && enabled -> colors.hover
            else -> colors.surface
        }
        RnoteButtonKind.Primary -> if (pressed && enabled) colors.accentStrong else colors.accent
        RnoteButtonKind.Danger -> when {
            pressed && enabled -> colors.danger
            else -> colors.dangerSoft
        }
        RnoteButtonKind.TextButton -> if (pressed && enabled) colors.accentSoft else Color.Transparent
        RnoteButtonKind.Pill -> if (pressed && enabled) colors.pressed else colors.buttonBg
        RnoteButtonKind.Suggested -> if (pressed && enabled) colors.accent.copy(alpha = 1f).lighten() else colors.accent
        RnoteButtonKind.Destructive -> if (pressed && enabled) colors.pressed else colors.buttonBg
    }
    val contentColor = when (kind) {
        RnoteButtonKind.Primary, RnoteButtonKind.Suggested -> colors.onAccent
        RnoteButtonKind.Danger -> if (pressed && enabled) Color.White else colors.danger
        RnoteButtonKind.TextButton -> colors.accentStrong
        RnoteButtonKind.Destructive -> colors.danger
        else -> colors.text
    }
    val textStyle = when (kind) {
        RnoteButtonKind.Default, RnoteButtonKind.Primary, RnoteButtonKind.Danger -> RnoteType.button
        RnoteButtonKind.TextButton -> RnoteType.textButton
        RnoteButtonKind.Pill, RnoteButtonKind.Suggested, RnoteButtonKind.Destructive -> RnoteType.button
    }
    var m = modifier
        .heightIn(min = RnoteDimens.tap)
        .widthIn(min = RnoteDimens.tap)
        .clip(shape)
        .then(rnoteClickable(source, enabled, Role.Button, onClick = onClick))
        .background(background)
        .alpha(if (enabled) 1f else if (kind == RnoteButtonKind.Default || kind == RnoteButtonKind.Primary || kind == RnoteButtonKind.Danger) 0.45f else 0.5f)
    if (kind == RnoteButtonKind.Default || kind == RnoteButtonKind.Primary) {
        m = m.border(
            width = RnoteDimens.hairline,
            color = if (kind == RnoteButtonKind.Primary) colors.accent else colors.border,
            shape = shape,
        )
    }
    if (testTag != null) m = m.testTag(testTag)
    val horizontal = if (kind == RnoteButtonKind.Pill || kind == RnoteButtonKind.Suggested || kind == RnoteButtonKind.Destructive) 14.dp else if (kind == RnoteButtonKind.TextButton) 12.dp else 16.dp
    Box(modifier = m, contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                // No gap when there is only an icon, so the icon sits in the middle.
                horizontalArrangement = if (icon != null && text.isNotEmpty()) Arrangement.spacedBy(8.dp) else Arrangement.Start,
                modifier = Modifier.padding(horizontal = horizontal, vertical = 4.dp),
            ) {
                if (icon != null) RnoteIcon(name = icon, size = iconSize, tint = contentColor)
                if (text.isNotEmpty()) {
                    Text(text = text, style = textStyle, color = contentColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun Color.lighten(): Color = Color(
    red = red + (1f - red) * 0.10f,
    green = green + (1f - green) * 0.10f,
    blue = blue + (1f - blue) * 0.10f,
    alpha = alpha,
)
