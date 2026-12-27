package com.rnote.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.LocalRnoteMotion
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteShadows
import com.rnote.android.ui.theme.RnoteType
import com.rnote.android.ui.theme.rnoteShadow
import com.rnote.android.ui.window.keepTouchesAfterHandlers
import kotlinx.coroutines.delay

/** A message of the toast stack, after `Overlays.svelte`: info or error, with an optional action button. */
@Immutable
data class RnoteToast(
    val id: Long,
    val message: String,
    val kind: String = "info",
    val actionLabel: String? = null,
)

private class ShownToast(val toast: RnoteToast, val visible: MutableTransitionState<Boolean>)

/**
 * The messages at the bottom centre, above the tool bar. They slide up and
 * fade in over 200 ms, slide down and fade out over 180 ms, and pile up to a
 * few messages. With motion off they are there at once and gone at once.
 */
@Composable
fun RnoteToastStack(
    toasts: List<RnoteToast>,
    onDismiss: (Long) -> Unit,
    onAction: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    val motion = LocalRnoteMotion.current
    val density = LocalDensity.current
    val shown = remember { mutableStateListOf<ShownToast>() }
    val outMs = motion.duration(RnoteMotion.TOAST_OUT_MS)

    LaunchedEffect(toasts) {
        for (t in toasts) {
            if (shown.none { it.toast.id == t.id }) {
                val state = MutableTransitionState(false)
                state.targetState = true
                shown.add(ShownToast(t, state))
            } else {
                // text or kind may change while shown
                val found = shown.first { it.toast.id == t.id }
                if (found.toast != t) shown[shown.indexOf(found)] = ShownToast(t, found.visible)
            }
        }
        val leaving = shown.filter { s -> toasts.none { it.id == s.toast.id } }
        for (s in leaving) s.visible.targetState = false
        if (leaving.isNotEmpty()) {
            if (outMs > 0) delay(outMs.toLong() + 20) else shown.removeAll { s -> toasts.none { it.id == s.toast.id } }
            shown.removeAll { s -> toasts.none { it.id == s.toast.id } }
        }
    }

    val rise = with(density) { 10.dp.roundToPx() }
    Column(
        modifier = modifier
            .widthIn(max = RnoteDimens.toastMaxWidth)
            .keepTouchesAfterHandlers()
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (s in shown.toList()) {
            val t = s.toast
            val leaving = !s.visible.targetState
            AnimatedVisibility(
                visibleState = s.visible,
                enter = if (motion.enabled) {
                    fadeIn(motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.EaseSpring)) +
                        scaleIn(initialScale = 0.96f, animationSpec = motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.EaseSpring)) +
                        slideInVertically(motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.EaseSpring)) { rise }
                } else {
                    EnterTransition.None
                },
                exit = if (motion.enabled) {
                    fadeOut(motion.tween(RnoteMotion.TOAST_OUT_MS, RnoteMotion.Ease)) +
                        scaleOut(targetScale = 0.96f, animationSpec = motion.tween(RnoteMotion.TOAST_OUT_MS, RnoteMotion.Ease)) +
                        slideOutVertically(motion.tween(RnoteMotion.TOAST_OUT_MS, RnoteMotion.Ease)) { rise }
                } else {
                    ExitTransition.None
                },
            ) {
                val error = t.kind == "error"
                val bg = if (error) colors.toastErrorBg else colors.toastBg
                val fg = if (error) Color.White else colors.toastText
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .rnoteShadow(RnoteDimens.radiusToast, RnoteShadows.Shadow2)
                        .clip(RoundedCornerShape(RnoteDimens.radiusToast))
                        .background(bg)
                        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                        .then(if (leaving) Modifier.testTag("toast-leaving") else Modifier.testTag("toast")),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = t.message,
                        style = RnoteType.toast,
                        color = fg,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(vertical = 6.dp),
                    )
                    if (t.actionLabel != null) {
                        RnoteTextAction(
                            text = t.actionLabel,
                            color = fg,
                            onClick = {
                                onAction(t.id)
                                onDismiss(t.id)
                            },
                        )
                    }
                    RnoteIconButton(
                        icon = "close",
                        contentDescription = "Dismiss message",
                        onClick = { onDismiss(t.id) },
                        iconSize = 14.dp,
                        visualSize = 36.dp,
                        round = true,
                        tint = fg,
                    )
                }
            }
        }
    }
}

/** The action button of a toast (`.toast-action`): text, bold, 48 dp tall. */
@Composable
private fun RnoteTextAction(text: String, color: Color, onClick: () -> Unit) {
    RnoteHighlightBox(
        onClick = onClick,
        radius = 18.dp,
        contentDescription = text,
    ) {
        Text(
            text = text,
            style = RnoteType.toast.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
            color = color,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

/** A sized spacer that keeps the stack above the tool bar. */
@Composable
fun ToastBottomSpacer(modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = RnoteDimens.toolbarSpace + RnoteDimens.toastBottomGap) {
    Box(modifier.padding(bottom = height))
}


