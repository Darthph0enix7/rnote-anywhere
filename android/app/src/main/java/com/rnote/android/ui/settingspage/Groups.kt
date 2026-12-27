package com.rnote.android.ui.settingspage

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.components.RnoteSwitch
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType

/**
 * The frame of a settings group, after `.group` of controls.css and the settings page of
 * `SettingsPanel.svelte`: a bold title above a rounded card that holds the rows.
 */
@Composable
internal fun SettingsGroup(
    title: String,
    testTag: String,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = LocalRnoteColors.current
    Column(
        modifier = modifier.fillMaxWidth().testTag(testTag),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(text = title, style = RnoteType.sectionTitle, color = colors.text, modifier = Modifier.weight(1f))
            if (actions != null) actions()
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(RnoteDimens.radiusCard))
                .background(colors.cardBg)
                .testTag("$testTag-panel"),
        ) {
            content()
        }
    }
}

/** The hairline between two rows of a group: `.boxed > * + *` of controls.css. */
@Composable
internal fun RowLine() {
    val colors = LocalRnoteColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(RnoteDimens.hairline)
            .background(colors.cardLine),
    )
}

/**
 * A switch row of the settings page, the `.boxed-row` of controls.css with an `input.switch`:
 * the same 14 dp side padding and 8 dp top and bottom as every other row, the texts with their
 * 3 dp gap, 12 dp to the switch, and the whole row toggles. The switch is 46 x 26 dp.
 */
@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String,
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
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, interactionSource = source, indication = null, onValueChange = onCheckedChange)
            .background(if (pressed) colors.hover else Color.Transparent)
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsTexts(title, subtitle, enabled, Modifier.weight(1f))
        RnoteSwitch(checked = checked, onCheckedChange = null, enabled = enabled, compact = false)
    }
}
