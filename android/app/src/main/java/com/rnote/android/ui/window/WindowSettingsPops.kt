package com.rnote.android.ui.window

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.PopupPlacement
import com.rnote.android.ui.components.RnoteAnchor
import com.rnote.android.ui.components.RnoteChip
import com.rnote.android.ui.components.RnoteDropdown
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.components.RnoteOption
import com.rnote.android.ui.components.RnotePopup
import com.rnote.android.ui.components.RnoteSlider
import com.rnote.android.ui.components.RnoteSwitchRow
import com.rnote.android.ui.components.RnoteTextField
import com.rnote.android.ui.components.rnoteClickable
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.settings.EngineConfig
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteShadows
import com.rnote.android.ui.theme.RnoteType
import com.rnote.android.ui.theme.rnoteShadow
import kotlin.math.roundToInt

/** The popovers of the settings bar, `sb-pop` of `SettingsBar.svelte`. */
@Composable
internal fun SettingsPopover(
    which: SettingsPop,
    tool: String,
    config: EngineConfig,
    fonts: List<String>,
    leftHanded: Boolean,
    barAnchor: RnoteAnchor,
    windowSize: IntSize,
    onClose: () -> Unit,
    onConfig: (EngineConfig) -> Unit,
    onTextFormat: (WindowTextFormat) -> Unit,
    onInsertText: (String) -> Unit,
) {
    val colors = LocalRnoteColors.current
    val density = LocalDensity.current
    val wide = which != SettingsPop.Tool && which != SettingsPop.Emoji
    val width = if (wide) 320.dp else 280.dp
    val title = when (which) {
        SettingsPop.Tool -> "Brush Styles"
        SettingsPop.Shapes -> "Shape Builders"
        SettingsPop.Type -> "Font"
        SettingsPop.Emoji -> "Emoji"
        SettingsPop.Config -> when (tool) {
            "brush" -> "Brush Configuration"
            "shaper" -> "Shape Configuration"
            else -> "Vertical-Space Tool Configuration"
        }
    }
    val testTag = when (which) {
        SettingsPop.Tool -> "settings-pop-tool"
        SettingsPop.Shapes -> "settings-pop-shapes"
        SettingsPop.Config -> "settings-pop-config"
        SettingsPop.Type -> "settings-pop-typewriter"
        SettingsPop.Emoji -> "settings-pop-emoji"
    }
    val placement = if (leftHanded) PopupPlacement.Start else PopupPlacement.End
    RnotePopup(
        anchor = barAnchor,
        windowSize = windowSize,
        placement = placement,
        onDismissRequest = onClose,
        width = width,
        gap = 8.dp,
        testTag = testTag,
    ) { metrics ->
        val shape = RoundedCornerShape(14.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = with(density) { metrics.maxHeight.toDp() })
                .rnoteShadow(14.dp, RnoteShadows.Shadow2, ring = colors.border)
                .clip(shape)
                .background(colors.surface)
                .verticalScroll(rememberScrollState())
                .padding(10.dp)
                .semantics { contentDescription = title },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = title, style = RnoteType.popHead, color = colors.text, modifier = Modifier.weight(1f))
                RnoteIconButton(
                    icon = "close",
                    contentDescription = "Close",
                    onClick = onClose,
                    iconSize = 16.dp,
                    visualSize = 32.dp,
                    round = true,
                )
            }
            when (which) {
                SettingsPop.Tool -> BrushStylesPop(config, onConfig)
                SettingsPop.Shapes -> ShapesPop(config, onConfig)
                SettingsPop.Config -> when (tool) {
                    "brush" -> BrushConfigPop(config, windowSize, onConfig)
                    "shaper" -> ShaperConfigPop(config, onConfig)
                    else -> ToolsConfigPop(config, onConfig)
                }
                SettingsPop.Type -> FontPop(config, fonts, windowSize, onConfig, onTextFormat)
                SettingsPop.Emoji -> EmojiPop(onInsertText, onClose)
            }
        }
    }
}

@Composable
private fun SubLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = RnoteType.subLabel,
        color = LocalRnoteColors.current.textDim,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun Hint(text: String) {
    Text(text = text, style = RnoteType.choiceHint.copy(fontSize = 12.sp), color = LocalRnoteColors.current.textDim)
}

@Composable
private fun PopChoice(
    label: String,
    hint: String?,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    icon: String? = null,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = RnoteDimens.tap)
            .clip(shape)
            .then(rnoteClickable(source, true, Role.RadioButton, onClick = onClick))
            .background(if (selected) colors.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
            .border(1.dp, if (selected) colors.accentLine else androidx.compose.ui.graphics.Color.Transparent, shape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) RnoteIcon(name = icon, size = 22.dp, tint = colors.text)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = RnoteType.choiceName, color = colors.text)
            if (hint != null) Text(text = hint, style = RnoteType.choiceHint, color = colors.textDim)
        }
        if (selected) RnoteIcon(name = "check", size = 16.dp, tint = colors.accentStrong)
    }
}

@Composable
private fun Chips(choices: List<PenOptions.Choice>, selected: String, onSelect: (String) -> Unit, testTagPrefix: String) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (c in choices) {
            RnoteChip(text = c.label, selected = selected == c.id, onClick = { onSelect(c.id) }, testTag = "$testTagPrefix-${c.id}")
        }
    }
}

@Composable
private fun FieldRow(label: String, control: @Composable () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = label, style = RnoteType.choiceName.copy(fontSize = 12.8.sp), color = LocalRnoteColors.current.textDim, modifier = Modifier.weight(1f))
        control()
    }
}

@Composable
private fun BrushStylesPop(config: EngineConfig, onConfig: (EngineConfig) -> Unit) {
    val style = config.pens.brush.style
    for (s in PenOptions.brushStyles) {
        PopChoice(
            label = s.label,
            hint = s.hint,
            selected = style == s.id,
            icon = "pen-brush-style-${s.id}",
            onClick = { onConfig(config.withPens { p -> p.withBrush { b -> b.withStyle(s.id) } }) },
            testTag = "brush-style-${s.id}",
        )
    }
}

@Composable
private fun ShapesPop(config: EngineConfig, onConfig: (EngineConfig) -> Unit) {
    val current = config.pens.shaper.builderType
    for (group in PenOptions.shapeGroups) {
        SubLabel(group.title)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (item in group.items) {
                val on = current == item.id
                val colors = LocalRnoteColors.current
                val source = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(RnoteDimens.tap)
                        .clip(RoundedCornerShape(RnoteDimens.radiusControl))
                        .then(rnoteClickable(source, true, Role.RadioButton, onClick = { onConfig(config.withPens { p -> p.withShaper { s -> s.withBuilderType(item.id) } }) }))
                        .background(if (on) colors.accentSoft else colors.surface2)
                        .border(1.dp, if (on) colors.accentLine else colors.border, RoundedCornerShape(RnoteDimens.radiusControl))
                        .semantics { contentDescription = item.label; selected = on }
                        .testTag("shape-${item.id}"),
                    contentAlignment = Alignment.Center,
                ) {
                    RnoteIcon(name = PenOptions.shapeIcon[item.id] ?: "shapebuilder-line", size = 22.dp, tint = colors.text)
                }
            }
        }
    }
}

@Composable
private fun BrushConfigPop(config: EngineConfig, windowSize: IntSize, onConfig: (EngineConfig) -> Unit) {
    val brush = config.pens.brush
    val options = brush.options
    SubLabel("Path Modelling")
    for (p in PenOptions.pathModels) {
        PopChoice(p.label, p.hint, brush.builderType == p.id, { onConfig(config.withPens { c -> c.withBrush { b -> b.withBuilderType(p.id) } }) }, "brush-builder-${p.id}")
    }
    SubLabel("Solid Style")
    Chips(PenOptions.pressureCurves, options.pressureCurve, { id -> onConfig(config.withPens { c -> c.withBrush { b -> b.withOptions { o -> o.withPressureCurve(id) } } }) }, "brush-curve")
    Hint(PenOptions.pressureCurves.firstOrNull { it.id == options.pressureCurve }?.hint ?: "")
    if (brush.style == "textured") {
        SubLabel("Textured Style")
        Chips(
            listOf(PenOptions.Choice("dots", "Dots"), PenOptions.Choice("bristles", "Bristles")),
            brush.texture,
            { id -> onConfig(config.withPens { c -> c.withBrush { b -> b.withTexture(id) } }) },
            "brush-texture",
        )
        FieldRow("Density ${PenOptions.roundTo(options.density, 1)}") {
            RnoteSlider(
                value = options.density.toFloat(),
                onValueChange = { v ->
                    val d = PenOptions.clampNumber(PenOptions.roundTo(v.toDouble(), 1), PenOptions.DENSITY_MIN, PenOptions.DENSITY_MAX)
                    onConfig(config.withPens { c -> c.withBrush { b -> b.withOptions { o -> o.withDensity(d) } } })
                },
                modifier = Modifier.width(160.dp),
                valueRange = PenOptions.DENSITY_MIN.toFloat()..PenOptions.DENSITY_MAX.toFloat(),
                step = 0.1f,
                label = "Density",
                testTag = "density-range",
            )
        }
        val anchor = remember { RnoteAnchor() }
        FieldRow("Dots Distribution") {
            RnoteDropdown(
                options = PenOptions.dotDistributions.map { RnoteOption(it.id, it.label) },
                selected = options.distribution,
                onSelect = { id -> onConfig(config.withPens { c -> c.withBrush { b -> b.withOptions { o -> o.withDistribution(id) } } }) },
                anchor = anchor,
                windowSize = windowSize,
                modifier = Modifier.width(150.dp),
                label = "Stroke Dots Position Distribution",
                testTag = "distribution-select",
                menuTestTag = "distribution-select-menu",
            )
        }
    }
}

@Composable
private fun ShaperConfigPop(config: EngineConfig, onConfig: (EngineConfig) -> Unit) {
    val shaper = config.pens.shaper
    SubLabel("Shaper Style")
    PopChoice("Smooth", null, shaper.style == "smooth", { onConfig(config.withPens { c -> c.withShaper { s -> s.withStyle("smooth") } }) }, "shaper-style-smooth", icon = "pen-shaper-style-smooth")
    PopChoice("Rough", null, shaper.style == "rough", { onConfig(config.withPens { c -> c.withShaper { s -> s.withStyle("rough") } }) }, "shaper-style-rough", icon = "pen-shaper-style-rough")
    SubLabel("Highlighting")
    RnoteSwitchRow(
        title = "Highlight-Mode",
        subtitle = "Fade active color",
        checked = shaper.highlightMode,
        onCheckedChange = { on -> onConfig(config.withPens { c -> c.withShaper { s -> s.withHighlightMode(on) } }) },
        testTag = "highlight-mode",
    )
    val opacity = (shaper.highlightOpacity * 100).roundToInt()
    FieldRow("Highlight-Opacity $opacity%") {
        RnoteSlider(
            value = opacity.toFloat(),
            onValueChange = { v -> onConfig(config.withPens { c -> c.withShaper { s -> s.withHighlightOpacity(PenOptions.clampNumber(v.toDouble(), 0.0, 100.0) / 100) } }) },
            modifier = Modifier.width(160.dp),
            valueRange = 0f..100f,
            step = 1f,
            label = "Highlight-Opacity",
            testTag = "highlight-opacity",
        )
    }
    if (shaper.style == "smooth") {
        SubLabel("Smooth Style")
        Chips(PenOptions.lineCaps, shaper.smoothOptions.lineCap, { id ->
            onConfig(config.withPens { c -> c.withShaper { s ->
                s.withSmoothOptions { o ->
                    val style = if (id == "straight" && o.lineStyle == "dotted") "solid" else o.lineStyle
                    o.withLineCap(id).withLineStyle(style)
                }
            } })
        }, "shaper-cap")
        Chips(PenOptions.lineStyles, shaper.smoothOptions.lineStyle, { id ->
            onConfig(config.withPens { c -> c.withShaper { s ->
                s.withSmoothOptions { o -> o.withLineStyle(id).let { if (id == "dotted") it.withLineCap("rounded") else it } }
            } })
        }, "shaper-line")
    } else {
        SubLabel("Rough Style")
        Chips(PenOptions.roughFills, shaper.roughOptions.fillStyle, { id -> onConfig(config.withPens { c -> c.withShaper { s -> s.withRoughOptions { o -> o.withFillStyle(id) } } }) }, "shaper-fill")
        FieldRow("Hachure Angle ${shaper.roughOptions.hachureDegrees.roundToInt()}°") {
            RnoteSlider(
                value = kotlin.math.round(shaper.roughOptions.hachureDegrees).toFloat(),
                onValueChange = { v -> onConfig(config.withPens { c -> c.withShaper { s -> s.withRoughOptions { o -> o.withHachureDegrees(PenOptions.clampNumber(kotlin.math.round(v.toDouble()), -180.0, 180.0)) } } }) },
                modifier = Modifier.width(160.dp),
                valueRange = -180f..180f,
                step = 2f,
                label = "Hachure Angle",
                testTag = "hachure-range",
            )
        }
    }
    SubLabel("Constraints")
    RnoteSwitchRow(
        title = "Enabled",
        subtitle = "Hold Ctrl to temporarily enable/disable constraints when this switch is off/on",
        checked = shaper.constraints.enabled,
        onCheckedChange = { on -> onConfig(config.withPens { c -> c.withShaper { s -> s.withConstraints { k -> k.withEnabled(on) } } }) },
        testTag = "constraints-enabled",
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (r in PenOptions.constraintRatios) {
            RnoteChip(
                text = r.label,
                selected = r.id in shaper.constraints.ratios,
                onClick = { onConfig(config.withPens { c -> c.withShaper { s -> s.withConstraints { k -> k.toggleRatio(r.id) } } }) },
                role = Role.Checkbox,
                testTag = "constraint-${r.id}",
            )
        }
    }
}

@Composable
private fun ToolsConfigPop(config: EngineConfig, onConfig: (EngineConfig) -> Unit) {
    val tools = config.pens.tools
    RnoteSwitchRow(
        title = "Limit movement to Vertical Page Borders",
        subtitle = "Only select elements that are inside or below the page selected, not ones on the left/right",
        checked = tools.limitMovementVerticalBorders,
        onCheckedChange = { on -> onConfig(config.withPens { c -> c.withTools { t -> t.withLimitMovementVerticalBorders(on) } }) },
        testTag = "vs-limit-vertical",
    )
    RnoteSwitchRow(
        title = "Limit movement to Horizontal Page Borders",
        subtitle = "Only select elements between the current position and the next horizontal border below",
        checked = tools.limitMovementHorizontalBorders,
        onCheckedChange = { on -> onConfig(config.withPens { c -> c.withTools { t -> t.withLimitMovementHorizontalBorders(on) } }) },
        testTag = "vs-limit-horizontal",
    )
}

@Composable
private fun FontPop(
    config: EngineConfig,
    fonts: List<String>,
    windowSize: IntSize,
    onConfig: (EngineConfig) -> Unit,
    onTextFormat: (WindowTextFormat) -> Unit,
) {
    val typewriter = config.pens.typewriter
    val style = typewriter.textStyle
    val all = remember(fonts, style.fontFamily) { if (style.fontFamily in fonts) fonts else listOf(style.fontFamily) + fonts }
    var familyText by remember(style.fontFamily) { mutableStateOf(style.fontFamily) }
    var widthText by remember(typewriter.textWidth) { mutableStateOf(kotlin.math.round(typewriter.textWidth).toLong().toString()) }
    fun setFamily(f: String) {
        onConfig(config.withPens { p -> p.withTypewriter { t -> t.withTextStyle { ts -> ts.withFontFamily(f) } } })
        onTextFormat(WindowTextFormat.FontFamily(f))
    }
    fun setSize(size: Double) {
        val s = PenOptions.clampNumber(kotlin.math.round(size).toDouble(), PenOptions.FONT_SIZE_MIN, PenOptions.FONT_SIZE_MAX)
        onConfig(config.withPens { p -> p.withTypewriter { t -> t.withTextStyle { ts -> ts.withFontSize(s) } } })
        onTextFormat(WindowTextFormat.FontSize(s))
    }
    val anchor = remember { RnoteAnchor() }
    FieldRow("Font") {
        RnoteDropdown(
            options = all.map { RnoteOption(it, it) },
            selected = style.fontFamily,
            onSelect = { setFamily(it) },
            anchor = anchor,
            windowSize = windowSize,
            modifier = Modifier.width(160.dp),
            label = "Font",
            testTag = "font-select",
            menuTestTag = "font-select-menu",
        )
    }
    FieldRow("Or type a font name") {
        RnoteTextField(
            value = familyText,
            onValueChange = { familyText = it },
            onDone = { if (familyText.isNotBlank()) setFamily(familyText.trim()) },
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
            modifier = Modifier.width(160.dp),
            label = "Font name",
            testTag = "font-input",
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (s in listOf(12, 24, 32, 48, 72)) {
            RnoteChip(text = s.toString(), selected = style.fontSize == s.toDouble(), onClick = { setSize(s.toDouble()) }, testTag = "font-size-preset-$s")
        }
    }
    FieldRow("Text Width") {
        RnoteTextField(
            value = widthText,
            onValueChange = { widthText = it },
            onDone = {
                PenOptions.parseNumber(widthText)?.let { n ->
                    val w = PenOptions.clampNumber(kotlin.math.round(n).toDouble(), 10.0, 100000.0)
                    widthText = kotlin.math.round(w).toLong().toString()
                    onConfig(config.withPens { p -> p.withTypewriter { t -> t.withTextWidth(w) } })
                }
            },
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
            modifier = Modifier.width(100.dp),
            label = "Text Width",
            testTag = "text-width-input",
        )
    }
}

@Composable
private fun EmojiPop(onInsert: (String) -> Unit, onClose: () -> Unit) {
    val colors = LocalRnoteColors.current
    var search by remember { mutableStateOf("") }
    val words = remember(search) { search.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RnoteTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = "Search emoji",
            label = "Search emoji",
            testTag = "emoji-search",
            modifier = Modifier.fillMaxWidth(),
        )
        for (group in EmojiData.groups) {
            val items = if (words.isEmpty()) group.items else group.items.filter { (_, name) -> words.all { name.lowercase().contains(it) } }
            if (items.isEmpty()) continue
            Text(text = group.title, style = RnoteType.subLabel.copy(letterSpacing = 0.sp), color = colors.textDim)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for ((emoji, name) in items) {
                    Box(
                        modifier = Modifier
                            .size(RnoteDimens.tap)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                onInsert(emoji)
                                onClose()
                            }
                            .semantics { contentDescription = name },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = emoji, style = RnoteType.body.copy(fontSize = 21.6.sp), color = colors.text)
                    }
                }
            }
        }
    }
}
