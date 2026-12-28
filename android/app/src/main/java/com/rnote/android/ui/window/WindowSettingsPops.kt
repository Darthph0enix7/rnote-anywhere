package com.rnote.android.ui.window

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.PopupPlacement
import com.rnote.android.ui.components.RnoteAnchor
import com.rnote.android.ui.components.RnoteChip
import com.rnote.android.ui.components.RnoteHighlightBox
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.components.RnoteOption
import com.rnote.android.ui.components.RnotePopup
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
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                    "shaper" -> ShaperConfigPop(config, windowSize, onConfig)
                    else -> ToolsConfigPop(config, onConfig)
                }
                SettingsPop.Type -> FontPop(config, fonts, windowSize, onConfig, onTextFormat)
                SettingsPop.Emoji -> EmojiPop(onInsertText, onClose)
            }
        }
    }
}

private fun labelOf(choices: List<PenOptions.Choice>, id: String): String =
    choices.firstOrNull { it.id == id }?.label ?: id

/** Brush Styles: the three brush styles as a card of choice rows, as in `brushpage.ui`. */
@Composable
private fun BrushStylesPop(config: EngineConfig, onConfig: (EngineConfig) -> Unit) {
    val style = config.pens.brush.style
    PopSection {
        for ((i, s) in PenOptions.brushStyles.withIndex()) {
            if (i > 0) PopRowLine()
            PopChoiceRow(
                title = s.label,
                subtitle = s.hint,
                selected = style == s.id,
                icon = "pen-brush-style-${s.id}",
                onClick = { onConfig(config.withPens { p -> p.withBrush { b -> b.withStyle(s.id) } }) },
                testTag = "brush-style-${s.id}",
            )
        }
    }
}

/** Shape Builders: the grouped icon picker of `shaperpage.ui`, each group in its own card. */
@Composable
private fun ShapesPop(config: EngineConfig, onConfig: (EngineConfig) -> Unit) {
    val current = config.pens.shaper.builderType
    val colors = LocalRnoteColors.current
    for (group in PenOptions.shapeGroups) {
        PopSection(group.title) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (item in group.items) {
                    val on = current == item.id
                    val shape = RoundedCornerShape(RnoteDimens.radiusControl)
                    val source = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .size(RnoteDimens.tap)
                            .clip(shape)
                            .then(
                                rnoteClickable(source, true, Role.RadioButton, onClick = {
                                    onConfig(config.withPens { p -> p.withShaper { s -> s.withBuilderType(item.id) } })
                                }),
                            )
                            .background(if (on) colors.accentSoft else colors.surface)
                            .border(RnoteDimens.hairline, if (on) colors.accentLine else colors.borderSoft, shape)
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
}

/**
 * Brush Configuration, after `brushpage.ui`: Path Modelling, Solid Style and (for a
 * textured brush) Textured Style.
 */
@Composable
private fun BrushConfigPop(config: EngineConfig, windowSize: IntSize, onConfig: (EngineConfig) -> Unit) {
    val brush = config.pens.brush
    val options = brush.options
    PopSection("Path Modelling") {
        for ((i, p) in PenOptions.pathModels.withIndex()) {
            if (i > 0) PopRowLine()
            PopChoiceRow(
                title = p.label,
                subtitle = p.hint,
                selected = brush.builderType == p.id,
                onClick = { onConfig(config.withPens { c -> c.withBrush { b -> b.withBuilderType(p.id) } }) },
                testTag = "brush-builder-${p.id}",
            )
        }
    }
    if (brush.style != "marker") {
        PopSection("Solid Style") {
            PopComboRow(
                title = "Pressure Curve",
                subtitle = "Choose a pressure curve",
                selectedLabel = labelOf(PenOptions.pressureCurves, options.pressureCurve),
                options = PenOptions.pressureCurves.map { RnoteOption(it.id, it.label) },
                selected = options.pressureCurve,
                onSelect = { id -> onConfig(config.withPens { c -> c.withBrush { b -> b.withOptions { o -> o.withPressureCurve(id) } } }) },
                windowSize = windowSize,
                testTag = "brush-curve-select",
                menuTestTag = "brush-curve-menu",
                optionTag = { "brush-curve-$it" },
            )
        }
    }
    if (brush.style == "textured") {
        PopSection("Textured Style") {
            PopSpinRow(
                title = "Density",
                subtitle = "The density is the amount of dots per 10x10 area",
                value = options.density,
                min = PenOptions.DENSITY_MIN,
                max = PenOptions.DENSITY_MAX,
                step = 0.1,
                digits = 1,
                label = "Density",
                testTag = "density-range",
                onChange = { v ->
                    val d = PenOptions.clampNumber(PenOptions.roundTo(v, 1), PenOptions.DENSITY_MIN, PenOptions.DENSITY_MAX)
                    onConfig(config.withPens { c -> c.withBrush { b -> b.withOptions { o -> o.withDensity(d) } } })
                },
            )
            PopRowLine()
            PopComboRow(
                title = "Texture",
                subtitle = "Choose the brush texture",
                selectedLabel = labelOf(PenOptions.brushTextures, brush.texture),
                options = PenOptions.brushTextures.map { RnoteOption(it.id, it.label) },
                selected = brush.texture,
                onSelect = { id -> onConfig(config.withPens { c -> c.withBrush { b -> b.withTexture(id) } }) },
                windowSize = windowSize,
                testTag = "brush-texture-select",
                menuTestTag = "brush-texture-menu",
                optionTag = { "brush-texture-$it" },
            )
            PopRowLine()
            PopComboRow(
                title = "Stroke Dots Position Distribution",
                subtitle = "Choose a dots position probability distribution",
                selectedLabel = labelOf(PenOptions.dotDistributions, options.distribution),
                options = PenOptions.dotDistributions.map { RnoteOption(it.id, it.label) },
                selected = options.distribution,
                onSelect = { id -> onConfig(config.withPens { c -> c.withBrush { b -> b.withOptions { o -> o.withDistribution(id) } } }) },
                windowSize = windowSize,
                testTag = "distribution-select",
                menuTestTag = "distribution-select-menu",
            )
        }
    }
}

/**
 * Shape Configuration, after `shaperpage.ui`: Shaper Style, Highlighting, Smooth Style or
 * Rough Style, and Constraints.
 */
@Composable
private fun ShaperConfigPop(config: EngineConfig, windowSize: IntSize, onConfig: (EngineConfig) -> Unit) {
    val shaper = config.pens.shaper
    PopSection("Shaper Style") {
        PopChoiceRow(
            title = "Smooth",
            subtitle = null,
            selected = shaper.style == "smooth",
            icon = "pen-shaper-style-smooth",
            onClick = { onConfig(config.withPens { c -> c.withShaper { s -> s.withStyle("smooth") } }) },
            testTag = "shaper-style-smooth",
        )
        PopRowLine()
        PopChoiceRow(
            title = "Rough",
            subtitle = null,
            selected = shaper.style == "rough",
            icon = "pen-shaper-style-rough",
            onClick = { onConfig(config.withPens { c -> c.withShaper { s -> s.withStyle("rough") } }) },
            testTag = "shaper-style-rough",
        )
    }
    PopSection("Highlighting") {
        PopSwitchRow(
            title = "Highlight-Mode",
            subtitle = "Fade active color",
            checked = shaper.highlightMode,
            onCheckedChange = { on -> onConfig(config.withPens { c -> c.withShaper { s -> s.withHighlightMode(on) } }) },
            testTag = "highlight-mode",
        )
        PopRowLine()
        PopSpinRow(
            title = "Highlight-Opacity",
            subtitle = "Modify the highlight opacity (%)",
            value = (shaper.highlightOpacity * 100).roundToInt().toDouble(),
            min = 0.0,
            max = 100.0,
            step = 1.0,
            digits = 0,
            label = "Highlight-Opacity",
            testTag = "highlight-opacity",
            onChange = { v ->
                onConfig(config.withPens { c ->
                    c.withShaper { s -> s.withHighlightOpacity(PenOptions.clampNumber(kotlin.math.round(v).toDouble(), 0.0, 100.0) / 100.0) }
                })
            },
        )
    }
    if (shaper.style == "smooth") {
        val smooth = shaper.smoothOptions
        PopSection("Smooth Style") {
            PopComboRow(
                title = "Line Cap",
                subtitle = "Choose a line cap",
                selectedLabel = labelOf(PenOptions.lineCaps, smooth.lineCap),
                options = PenOptions.lineCaps.map { RnoteOption(it.id, it.label) },
                selected = smooth.lineCap,
                onSelect = { id ->
                    onConfig(config.withPens { c ->
                        c.withShaper { s ->
                            s.withSmoothOptions { o ->
                                // A straight line cap cannot be dotted: the line style becomes solid
                                val style = if (id == "straight" && o.lineStyle == "dotted") "solid" else o.lineStyle
                                o.withLineCap(id).withLineStyle(style)
                            }
                        }
                    })
                },
                windowSize = windowSize,
                testTag = "shaper-cap-select",
                menuTestTag = "shaper-cap-menu",
                optionTag = { "shaper-cap-$it" },
            )
            PopRowLine()
            PopComboRow(
                title = "Line Style",
                subtitle = "Choose a line style",
                selectedLabel = labelOf(PenOptions.lineStyles, smooth.lineStyle),
                options = PenOptions.lineStyles.map { RnoteOption(it.id, it.label) },
                selected = smooth.lineStyle,
                onSelect = { id ->
                    onConfig(config.withPens { c ->
                        c.withShaper { s ->
                            s.withSmoothOptions { o ->
                                // A dotted line style needs the rounded line cap
                                o.withLineStyle(id).let { if (id == "dotted") it.withLineCap("rounded") else it }
                            }
                        }
                    })
                },
                windowSize = windowSize,
                testTag = "shaper-line-select",
                menuTestTag = "shaper-line-menu",
                optionTag = { "shaper-line-$it" },
            )
        }
    } else {
        val rough = shaper.roughOptions
        PopSection("Rough Style") {
            PopComboRow(
                title = "Fill Style",
                subtitle = "Choose a fill style",
                selectedLabel = labelOf(PenOptions.roughFills, rough.fillStyle),
                options = PenOptions.roughFills.map { RnoteOption(it.id, it.label) },
                selected = rough.fillStyle,
                onSelect = { id -> onConfig(config.withPens { c -> c.withShaper { s -> s.withRoughOptions { o -> o.withFillStyle(id) } } }) },
                windowSize = windowSize,
                testTag = "shaper-fill-select",
                menuTestTag = "shaper-fill-menu",
                optionTag = { "shaper-fill-$it" },
            )
            PopRowLine()
            PopSpinRow(
                title = "Hachure Angle",
                subtitle = "Set the angle of hachure fills",
                value = kotlin.math.round(rough.hachureDegrees),
                min = -180.0,
                max = 180.0,
                step = 2.0,
                digits = 0,
                label = "Hachure Angle",
                testTag = "hachure-range",
                onChange = { v ->
                    val deg = PenOptions.clampNumber(kotlin.math.round(v).toDouble(), -180.0, 180.0)
                    onConfig(config.withPens { c -> c.withShaper { s -> s.withRoughOptions { o -> o.withHachureDegrees(deg) } } })
                },
            )
        }
    }
    val constraints = shaper.constraints
    PopSection("Constraints") {
        PopSwitchRow(
            title = "Enabled",
            subtitle = "Hold Ctrl to temporarily enable/disable constraints when this switch is off/on",
            checked = constraints.enabled,
            onCheckedChange = { on -> onConfig(config.withPens { c -> c.withShaper { s -> s.withConstraints { k -> k.withEnabled(on) } } }) },
            testTag = "constraints-enabled",
        )
        for (r in PenOptions.constraintRatios) {
            PopRowLine()
            PopSwitchRow(
                title = r.label,
                subtitle = null,
                checked = r.id in constraints.ratios,
                onCheckedChange = { onConfig(config.withPens { c -> c.withShaper { s -> s.withConstraints { k -> k.toggleRatio(r.id) } } }) },
                testTag = "constraint-${r.id}",
            )
        }
    }
}

/** Vertical-Space Tool Configuration, after `toolspage.ui`. */
@Composable
private fun ToolsConfigPop(config: EngineConfig, onConfig: (EngineConfig) -> Unit) {
    val tools = config.pens.tools
    PopSection {
        PopSwitchRow(
            title = "Limit movement to Vertical Page Borders",
            subtitle = "Only select elements that are inside or below the page selected, not ones on the left/right",
            checked = tools.limitMovementVerticalBorders,
            onCheckedChange = { on -> onConfig(config.withPens { c -> c.withTools { t -> t.withLimitMovementVerticalBorders(on) } }) },
            testTag = "vs-limit-vertical",
        )
        PopRowLine()
        PopSwitchRow(
            title = "Limit movement to Horizontal Page Borders",
            subtitle = "Only select elements between the current position and the next horizontal border below",
            checked = tools.limitMovementHorizontalBorders,
            onCheckedChange = { on -> onConfig(config.withPens { c -> c.withTools { t -> t.withLimitMovementHorizontalBorders(on) } }) },
            testTag = "vs-limit-horizontal",
        )
    }
}

/** Font: the font list and a typed font name, the text width and the font size presets. */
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
    PopSection("Font") {
        PopComboRow(
            title = "Font",
            subtitle = "Choose a font",
            selectedLabel = style.fontFamily,
            options = all.map { RnoteOption(it, it) },
            selected = style.fontFamily,
            onSelect = { setFamily(it) },
            windowSize = windowSize,
            testTag = "font-select",
            menuTestTag = "font-select-menu",
        )
        PopRowLine()
        PopControlRow(
            title = "Or type a font name",
            subtitle = "Type the name of a font that is not in the list",
        ) {
            RnoteTextField(
                value = familyText,
                onValueChange = { familyText = it },
                onDone = { if (familyText.isNotBlank()) setFamily(familyText.trim()) },
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
                modifier = Modifier.width(140.dp),
                label = "Font name",
                testTag = "font-input",
            )
        }
        PopRowLine()
        PopControlRow(
            title = "Text Width",
            subtitle = "Set the width of the text",
        ) {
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
    PopSection("Font Size") {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (s in listOf(12, 24, 32, 48, 72)) {
                RnoteChip(text = s.toString(), selected = style.fontSize == s.toDouble(), onClick = { setSize(s.toDouble()) }, testTag = "font-size-preset-$s")
            }
        }
    }
}

/** Emoji: the search field, then the emoji of each group in a card. */
@Composable
private fun EmojiPop(onInsert: (String) -> Unit, onClose: () -> Unit) {
    val colors = LocalRnoteColors.current
    var search by remember { mutableStateOf("") }
    val words = remember(search) { search.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() } }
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
        PopSection(group.title) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for ((emoji, name) in items) {
                    RnoteHighlightBox(
                        onClick = {
                            onInsert(emoji)
                            onClose()
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.size(RnoteDimens.tap),
                        contentDescription = name,
                    ) {
                        Text(text = emoji, style = RnoteType.body.copy(fontSize = 21.6.sp), color = colors.text, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}
