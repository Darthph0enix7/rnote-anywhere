package com.rnote.android.ui.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.components.RnoteButton
import com.rnote.android.ui.components.RnoteButtonKind
import com.rnote.android.ui.components.RnoteChip
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.components.RnoteMenuItemRow
import com.rnote.android.ui.components.RnoteMenuSeparator
import com.rnote.android.ui.components.RnoteNumberEntry
import com.rnote.android.ui.components.RnoteSegmented
import com.rnote.android.ui.components.RnoteSlider
import com.rnote.android.ui.components.RnoteSwitch
import com.rnote.android.ui.components.RnoteSwitchRow
import com.rnote.android.ui.components.RnoteTextField
import com.rnote.android.ui.components.RnoteToast
import com.rnote.android.ui.components.RnoteToastStack
import com.rnote.android.ui.components.SegmentOption
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteShadows
import com.rnote.android.ui.theme.RnoteTheme
import com.rnote.android.ui.theme.RnoteType
import com.rnote.android.ui.theme.rnoteShadow

/** Shows the basic parts of the interface in the chosen theme, for screenshots. */
@Composable
fun RnoteGallery(dark: Boolean) {
    RnoteTheme(darkTheme = dark) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LocalRnoteColors.current.appBg)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
                    .testTag("gallery"),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Title(if (dark) "Components, dark" else "Components, light")
                ButtonsRow()
                IconButtonsRow()
                SwitchesRow()
                ChipRow()
                WidthRow()
                TextAndSliderRow()
                MenuRows()
            }
            // Shows the toast stack above everything, as the window does.
            RnoteToastStack(
                toasts = listOf(
                    RnoteToast(1, "The colors are back to the default set."),
                    RnoteToast(2, "That could not be pasted.", kind = "error", actionLabel = "Retry"),
                ),
                onDismiss = {},
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 40.dp),
            )
        }
    }
}

@Composable
private fun Title(text: String) {
    Text(text = text, style = RnoteType.sectionTitle, color = LocalRnoteColors.current.text)
}

@Composable
private fun WrapRow(content: @Composable () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun ButtonsRow() {
    WrapRow {
        RnoteButton("Default", onClick = {}, testTag = "btn-default")
        RnoteButton("Primary", onClick = {}, kind = RnoteButtonKind.Primary, testTag = "btn-primary")
        RnoteButton("Danger", onClick = {}, kind = RnoteButtonKind.Danger)
        RnoteButton("Text", onClick = {}, kind = RnoteButtonKind.TextButton)
        RnoteButton("Pill", onClick = {}, kind = RnoteButtonKind.Pill)
        RnoteButton("With icon", onClick = {}, icon = "save", enabled = false)
        RnoteButton("", onClick = {}, icon = "save", testTag = "btn-icon-only")
    }
}

@Composable
private fun IconButtonsRow() {
    val colors = LocalRnoteColors.current
    WrapRow {
        RnoteIconButton("sidebar-reveal", "Show/Hide Sidebar", onClick = {}, testTag = "icon-sidebar")
        RnoteIconButton("tab-new", "New tab", onClick = {})
        RnoteIconButton("focus-mode", "Focus mode", onClick = {}, selected = true)
        RnoteIconButton("close", "Close", onClick = {}, round = true, visualSize = 28.dp, iconSize = 14.dp)
        RnoteIconButton("edit-undo", "Undo", onClick = {}, enabled = false)
        RnoteIconButton("edit-redo", "Redo", onClick = {}, tint = colors.danger)
        RnoteIcon("pen-brush", size = 22.dp)
        RnoteIcon("pen-shaper", size = 22.dp)
        RnoteIcon("pen-typewriter", size = 22.dp)
        RnoteIcon("pen-eraser", size = 22.dp)
        RnoteIcon("pen-selector", size = 22.dp)
        RnoteIcon("pen-tools", size = 22.dp)
    }
}

@Composable
private fun SwitchesRow() {
    WrapRow {
        RnoteSwitch(checked = true, onCheckedChange = {}, testTag = "switch-on")
        RnoteSwitch(checked = false, onCheckedChange = {}, testTag = "switch-off")
        RnoteSwitch(checked = true, onCheckedChange = {}, compact = true)
        RnoteSwitch(checked = false, onCheckedChange = {}, compact = true)
    }
    Row(modifier = Modifier.fillMaxWidth()) {
        RnoteSwitchRow(
            title = "Pen sounds",
            checked = true,
            onCheckedChange = {},
            subtitle = "Play a sound when the pen touches the page",
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ChipRow() {
    WrapRow {
        RnoteChip("Solid", selected = true, onClick = {})
        RnoteChip("Marker", selected = false, onClick = {})
        RnoteChip("Textured", selected = false, onClick = {})
    }
    WrapRow {
        RnoteSegmented(
            options = listOf(
                SegmentOption("zoom-out", icon = "zoom-out", contentDescription = "Zoom out"),
                SegmentOption("zoom-reset", label = "100%", contentDescription = "Reset Zoom"),
                SegmentOption("zoom-in", icon = "zoom-in", contentDescription = "Zoom in"),
            ),
            selected = emptySet(),
            onSelect = {},
            modifier = Modifier.width(220.dp),
            pill = true,
        )
        RnoteSegmented(
            options = listOf(
                SegmentOption("left", label = "Left"),
                SegmentOption("right", label = "Right"),
            ),
            selected = setOf("left"),
            onSelect = {},
            modifier = Modifier.width(180.dp),
            pill = false,
        )
    }
}

@Composable
private fun WidthRow() {
    WrapRow {
        RnoteNumberEntry(
            valueText = "2.0",
            onTextChange = {},
            onCommit = {},
            onPlus = {},
            onMinus = {},
            valueTag = "width-value",
        )
        Row(modifier = Modifier.width(220.dp)) {
            RnoteNumberEntry(
                valueText = "12",
                onTextChange = {},
                onCommit = {},
                onPlus = {},
                onMinus = {},
                vertical = false,
                valueTag = "width-value-h",
            )
        }
    }
}

@Composable
private fun TextAndSliderRow() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        RnoteTextField(value = "", onValueChange = {}, placeholder = "Note name", label = "Name", testTag = "textfield")
        RnoteTextField(value = "Filled", onValueChange = {}, label = "Name")
        RnoteSlider(value = 0.4f, onValueChange = {}, modifier = Modifier.fillMaxWidth().height(48.dp), label = "Density")
    }
}

@Composable
private fun MenuRows() {
    val colors = LocalRnoteColors.current
    Column(
        modifier = Modifier
            .width(264.dp)
            .rnoteShadow(RnoteDimens.radiusPopover, RnoteShadows.Shadow1, ring = colors.borderSoft)
            .background(colors.popoverBg)
            .padding(6.dp),
    ) {
        RnoteMenuItemRow(label = "New", onClick = {}, hint = "Ctrl+N", testTag = "menu-item")
        RnoteMenuItemRow(label = "Color Scheme", onClick = {}, trailingIcon = "dir-right")
        RnoteMenuItemRow(label = "Pen Sounds", onClick = {}, checked = true)
        RnoteMenuSeparator()
        RnoteMenuItemRow(label = "Donate 💝", onClick = {})
        RnoteMenuItemRow(label = "Delete", onClick = {}, danger = true, disabled = true)
    }
}
