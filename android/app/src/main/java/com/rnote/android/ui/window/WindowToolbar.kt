package com.rnote.android.ui.window

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.components.rememberButtonBackground
import com.rnote.android.ui.components.rnoteClickable
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteShadows
import com.rnote.android.ui.theme.rnoteShadow

/** The six pens, in the order of the desktop pen picker (penpicker.ui); the icons are desktop's. */
@Composable
internal fun WindowToolbar(
    tool: String,
    canUndo: Boolean,
    canRedo: Boolean,
    compact: Boolean,
    tiny: Boolean,
    onTool: (String) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    val gap = if (tiny) 0.dp else if (compact) 2.dp else 5.dp
    val pad = if (tiny) 4.dp else 6.dp
    val toolWidth = if (compact) 40.dp else 54.dp
    Row(
        modifier = modifier
            .keepTouches()
            .rnoteShadow(RnoteDimens.radiusBar, RnoteShadows.Bar)
            .clip(RoundedCornerShape(RnoteDimens.radiusBar))
            .background(colors.barBg)
            .padding(pad)
            .testTag("toolbar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        for ((id, label, icon) in WindowPens) {
            ToolButton(
                icon = icon,
                label = label,
                selected = tool == id,
                enabled = true,
                width = toolWidth,
                onClick = { onTool(id) },
                testTag = "tool-$id",
            )
        }
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(28.dp)
                .background(colors.border),
        )
        ToolButton(
            icon = "edit-undo",
            label = "Undo",
            selected = false,
            enabled = canUndo,
            width = if (compact) 40.dp else 48.dp,
            onClick = onUndo,
            testTag = "undo",
        )
        ToolButton(
            icon = "edit-redo",
            label = "Redo",
            selected = false,
            enabled = canRedo,
            width = if (compact) 40.dp else 48.dp,
            onClick = onRedo,
            testTag = "redo",
        )
    }
}

/** One button of the tool bar: `.tool-btn`. Height is the 48 dp touch target. */
@Composable
private fun ToolButton(
    icon: String,
    label: String,
    selected: Boolean,
    enabled: Boolean,
    width: Dp,
    onClick: () -> Unit,
    testTag: String,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val background = rememberButtonBackground(selected, pressed && enabled, colors.selected)
    val shape = RoundedCornerShape(RnoteDimens.radiusControl)
    Box(
        modifier = Modifier
            .width(width)
            .height(RnoteDimens.tap)
            .clip(shape)
            .then(rnoteClickable(source, enabled, Role.RadioButton, onClick = onClick))
            .background(background)
            .alpha(if (enabled) 1f else 0.35f)
            .semantics { contentDescription = label }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        RnoteIcon(name = icon, size = 18.dp, tint = colors.text)
    }
}

/** The pens: id, label and icon, the same as `Toolbar.svelte`. */
internal val WindowPens: List<Triple<String, String, String>> = listOf(
    Triple("brush", "Brush", "pen-brush"),
    Triple("shaper", "Shaper", "pen-shaper"),
    Triple("typewriter", "Typewriter", "pen-typewriter"),
    Triple("eraser", "Eraser", "pen-eraser"),
    Triple("selector", "Selector", "pen-selector"),
    Triple("tools", "Tools", "pen-tools"),
)
