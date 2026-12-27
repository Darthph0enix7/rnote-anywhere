package com.rnote.android.ui.settingspage

import androidx.compose.foundation.background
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
import com.rnote.android.ui.components.RnoteSwitchRow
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

/** A switch row of the settings page: title, subtitle, switch, 48 dp tall, the whole row toggles. */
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
    RnoteSwitchRow(
        title = title,
        subtitle = subtitle,
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        compact = false,
        testTag = testTag,
        modifier = modifier.padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** A row of a group with a control that belongs to the row: the `.boxed-row` of controls.css. */
@Composable
internal fun RowBox(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)) { content() }
}
