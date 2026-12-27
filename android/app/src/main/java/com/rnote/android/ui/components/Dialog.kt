package com.rnote.android.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.LocalRnoteMotion
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteShadows
import com.rnote.android.ui.theme.RnoteType
import com.rnote.android.ui.theme.rnoteShadow
import com.rnote.android.ui.window.keepTouches

/**
 * The frame of the dialogs, after libadwaita's AdwDialog as `Dialog.svelte` draws it:
 * a rounded card over a dimmed window with the title centred in the head and a
 * close button at the right, an optional header bar of the content (the
 * AdwHeaderBar style of the desktop dialogs) and the action buttons at the bottom.
 * On a phone it is a bottom sheet with rounded top corners and a grab handle.
 * It sits above the window in an overlay layer; it never changes the layout of
 * the drawing area, and with motion off it is there at once.
 *
 * [visible] keeps the dialog composed while it animates out, so the caller
 * must keep the strings and content stable until it is gone.
 *
 * Back closes it. A tap outside closes only questions ([alert]), as in the web app.
 */
@Composable
fun RnoteDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    wide: Boolean = false,
    alert: Boolean = false,
    sheet: Boolean = false,
    closeLabel: String = "Close",
    maxWidth: Dp? = null,
    headerBar: (@Composable RowScope.() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    testTag: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalRnoteColors.current
    val motion = LocalRnoteMotion.current
    val dismiss by rememberUpdatedState(onDismiss)
    val open by rememberUpdatedState(visible)
    BackHandler(enabled = visible) { dismiss() }

    Box(modifier = modifier.fillMaxSize()) {
        // The dimmed window behind the dialog; it keeps what is under it from being touched.
        AnimatedVisibility(
            visible = visible,
            enter = if (motion.enabled) fadeIn(motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.Ease)) else androidx.compose.animation.EnterTransition.None,
            exit = if (motion.enabled) fadeOut(motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.Ease)) else androidx.compose.animation.ExitTransition.None,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.scrim)
                    .keepTouches()
                    .pointerInput(alert) { detectTapGestures { if (alert && open) dismiss() } },
            )
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.fillMaxSize(),
            enter = if (!motion.enabled) {
                androidx.compose.animation.EnterTransition.None
            } else if (sheet) {
                slideInVertically(motion.tween(240, RnoteMotion.EaseSpring)) { it }
            } else {
                fadeIn(motion.tween(220, RnoteMotion.EaseSpring)) +
                    scaleIn(initialScale = 0.96f, animationSpec = motion.tween(220, RnoteMotion.EaseSpring)) +
                    slideInVertically(motion.tween(220, RnoteMotion.EaseSpring)) { 12 }
            },
            exit = if (!motion.enabled) {
                androidx.compose.animation.ExitTransition.None
            } else if (sheet) {
                slideOutVertically(motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.Ease)) { it } +
                    fadeOut(motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.Ease))
            } else {
                fadeOut(motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.Ease)) +
                    scaleOut(targetScale = 0.96f, animationSpec = motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.Ease)) +
                    slideOutVertically(motion.tween(RnoteMotion.NORMAL_MS, RnoteMotion.Ease)) { 8 }
            },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (sheet) 0.dp else 24.dp),
                contentAlignment = if (sheet) Alignment.BottomCenter else Alignment.Center,
            ) {
                DialogCard(
                    title = title,
                    subtitle = subtitle,
                    wide = wide,
                    alert = alert,
                    sheet = sheet,
                    closeLabel = closeLabel,
                    onDismiss = onDismiss,
                    maxWidth = maxWidth,
                    headerBar = headerBar,
                    actions = actions,
                    testTag = testTag,
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun DialogCard(
    title: String,
    subtitle: String,
    wide: Boolean,
    alert: Boolean,
    sheet: Boolean,
    closeLabel: String,
    onDismiss: () -> Unit,
    maxWidth: Dp?,
    headerBar: (@Composable RowScope.() -> Unit)?,
    actions: (@Composable RowScope.() -> Unit)?,
    testTag: String?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalRnoteColors.current
    val shape = if (sheet) {
        RoundedCornerShape(topStart = RnoteDimens.radiusSheet, topEnd = RnoteDimens.radiusSheet)
    } else {
        RoundedCornerShape(RnoteDimens.radiusDialog)
    }
    val width = maxWidth ?: if (wide) 760.dp else if (alert) 420.dp else 520.dp
    var cardModifier = Modifier
        .widthIn(max = width)
        .fillMaxWidth()
        .then(if (sheet) Modifier.heightIn(max = 720.dp) else Modifier)
        .rnoteShadow(
            radius = if (sheet) RnoteDimens.radiusSheet else RnoteDimens.radiusDialog,
            layers = RnoteShadows.Shadow3,
            ring = colors.borderSoft,
        )
        .clip(shape)
        .background(colors.surface)
        // Otherwise a tap on the card would count as one outside of it
        .keepTouches()
        .semantics { contentDescription = title }
    if (testTag != null) cardModifier = cardModifier.testTag(testTag)
    Column(modifier = cardModifier) {
        if (headerBar != null) {
            // An AdwHeaderBar of the content: flat, a hairline below, no close button unless the content has one
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = headerBar,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(RnoteDimens.hairline)
                    .background(colors.borderSoft),
            )
        } else {
            if (sheet) {
                Box(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(colors.border),
                    )
                }
            }
            Box(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(top = if (sheet) 18.dp else 10.dp, bottom = if (alert) 6.dp else 10.dp, start = 48.dp, end = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(text = title, style = RnoteType.dialogTitle, color = colors.text, textAlign = TextAlign.Center)
                    if (subtitle.isNotEmpty()) {
                        Text(text = subtitle, style = RnoteType.dialogSub, color = colors.textDim, textAlign = TextAlign.Center)
                    }
                }
            }
            RnoteIconButton(
                icon = "close",
                contentDescription = closeLabel,
                onClick = onDismiss,
                iconSize = 18.dp,
                visualSize = 40.dp,
                round = true,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 6.dp),
            )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = if (alert) 8.dp else 14.dp,
                ),
            horizontalAlignment = if (alert) Alignment.CenterHorizontally else Alignment.Start,
            content = content,
        )
        if (actions != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (alert) 8.dp else 12.dp,
                        bottom = if (sheet) 20.dp else if (alert) 16.dp else 14.dp,
                    ),
                horizontalArrangement = if (alert && sheet) androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp) else androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}
