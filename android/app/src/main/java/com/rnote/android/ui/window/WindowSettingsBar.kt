package com.rnote.android.ui.window

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.PopupPlacement
import com.rnote.android.ui.components.RnoteAnchor
import com.rnote.android.ui.components.RnoteChip
import com.rnote.android.ui.components.RnotePopup
import com.rnote.android.ui.components.RnoteSlider
import com.rnote.android.ui.components.RnoteSwitchRow
import com.rnote.android.ui.components.RnoteTextField
import com.rnote.android.ui.components.rememberButtonBackground
import com.rnote.android.ui.components.rnoteClickable
import com.rnote.android.ui.components.rnoteAnchor
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.settings.EngineConfig
import com.rnote.android.ui.settings.PenSlots
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.LocalRnoteMotion
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteShadows
import com.rnote.android.ui.theme.RnoteType
import com.rnote.android.ui.theme.rnoteShadow
import kotlin.math.abs

private val SettingsBarWidth = RnoteDimens.settingsBarWidth
private val ToolSize = RnoteDimens.tap
private val IconSize = 22.dp

/** Which page a popover of the bar shows. */
internal enum class SettingsPop { Tool, Shapes, Config, Type, Emoji }

private fun widthKind(tool: String): String = when (tool) {
    "shaper" -> "shaper"
    "eraser" -> "eraser"
    else -> "brush"
}

private fun formatWidth(w: Double, kind: String): String =
    if (kind == "eraser") kotlin.math.round(w).toLong().toString() else String.format("%.1f", PenOptions.roundTo(w, 1))

/**
 * The left settings bar with a page for each of the six pens, after
 * `SettingsBar.svelte`: per-pen tool buttons, the stroke width picker with its
 * quick widths, and the popovers next to the bar (brush styles, shape builders,
 * configurations, font, emoji).
 */
@Composable
internal fun WindowSettingsBar(
    tool: String,
    config: EngineConfig,
    slots: PenSlots,
    fonts: List<String>,
    leftHanded: Boolean,
    windowSize: IntSize,
    onConfig: (EngineConfig) -> Unit,
    onSlots: (PenSlots) -> Unit,
    onTextFormat: (WindowTextFormat) -> Unit,
    onInsertText: (String) -> Unit,
    onSelection: (WindowSelectionAction) -> Unit,
    modifier: Modifier = Modifier,
    onBounds: (androidx.compose.ui.geometry.Rect) -> Unit = {},
) {
    val colors = LocalRnoteColors.current
    val motion = LocalRnoteMotion.current
    val pens = config.pens
    val brush = pens.brush
    val shaper = pens.shaper
    val typewriter = pens.typewriter
    val eraser = pens.eraser
    val selector = pens.selector
    val tools = pens.tools
    val style = typewriter.textStyle
    val barAnchor = remember { RnoteAnchor() }
    val focusManager = LocalFocusManager.current
    var pop by remember { mutableStateOf<SettingsPop?>(null) }
    // A change of the tool or the closing of a popover takes the value of a field being edited over.
    LaunchedEffect(tool) { pop = null; focusManager.clearFocus() }
    LaunchedEffect(pop) { if (pop == null) focusManager.clearFocus() }
    val toolTitle = when (tool) {
        "brush" -> "Brush"
        "shaper" -> "Shaper"
        "typewriter" -> "Typewriter"
        "eraser" -> "Eraser"
        "selector" -> "Selector"
        else -> "Tools"
    }

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val barMinHeight = minOf(532.dp, maxHeight)
        Box(modifier = Modifier.rnoteAnchor(barAnchor)) {
            Column(
                modifier = Modifier
                    .width(SettingsBarWidth)
                    .heightIn(min = barMinHeight)
                    .keepTouches()
                    .rnoteShadow(RnoteDimens.radiusBar, RnoteShadows.Bar, ring = colors.border)
                    .clip(RoundedCornerShape(RnoteDimens.radiusBar))
                    .background(colors.barBg)
                    .verticalScroll(rememberScrollState())
                    .onGloballyPositioned { onBounds(it.boundsInWindow()) }
                    .padding(6.dp)
                    .testTag("settings-bar")
                    .semantics { contentDescription = "$toolTitle settings" },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // The left bar slides left or right by the order of the tools (penssidebar.ui, GtkStack).
                AnimatedContent(
                    targetState = tool,
                    transitionSpec = {
                        val forward = WindowTools.indexOf(targetState) > WindowTools.indexOf(initialState)
                        val slide = motion.tween<androidx.compose.ui.unit.IntOffset>(RnoteMotion.STACK_MS, RnoteMotion.StackEase)
                        val fade = motion.tween<Float>(RnoteMotion.STACK_MS, RnoteMotion.StackEase)
                        (slideInHorizontally(slide) { w -> if (forward) w else -w } + fadeIn(fade)) togetherWith
                            (slideOutHorizontally(slide) { w -> if (forward) -w else w } + fadeOut(fade))
                    },
                    label = "settingsPage",
                ) { tool ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                when (tool) {
                    "brush" -> {
                        BarButton(
                            icon = "pen-brush-style-${brush.style}",
                            label = "Brush Style: ${PenOptions.brushStyles.firstOrNull { it.id == brush.style }?.label ?: "Brush"}",
                            selected = pop == SettingsPop.Tool,
                            onClick = { pop = if (pop == SettingsPop.Tool) null else SettingsPop.Tool },
                            testTag = "settings-tool",
                        )
                        BarButton(
                            icon = "settings",
                            iconSize = 20.dp,
                            label = "Brush Configuration",
                            selected = pop == SettingsPop.Config,
                            onClick = { pop = if (pop == SettingsPop.Config) null else SettingsPop.Config },
                            testTag = "settings-options",
                        )
                        BarSeparator()
                    }
                    "shaper" -> {
                        BarButton(
                            icon = PenOptions.shapeIcon[shaper.builderType] ?: "shapebuilder-line",
                            label = "Shape Builders: ${PenOptions.shapeGroups.flatMap { it.items }.firstOrNull { it.id == shaper.builderType }?.label ?: shaper.builderType}",
                            selected = pop == SettingsPop.Shapes,
                            onClick = { pop = if (pop == SettingsPop.Shapes) null else SettingsPop.Shapes },
                            testTag = "settings-shape",
                        )
                        BarButton(
                            icon = "settings",
                            iconSize = 20.dp,
                            label = "Shape Configuration",
                            selected = pop == SettingsPop.Config,
                            onClick = { pop = if (pop == SettingsPop.Config) null else SettingsPop.Config },
                            testTag = "settings-options",
                        )
                        BarSeparator()
                    }
                    "eraser" -> {
                        for ((id, label, icon) in PenOptions.eraserStyles) {
                            BarButton(
                                icon = icon,
                                label = label,
                                selected = eraser.style == id,
                                role = Role.RadioButton,
                                onClick = { onConfig(config.withPens { p -> p.withEraser { e -> e.withStyle(id) } }) },
                                testTag = "eraser-mode-$id",
                            )
                        }
                        BarSeparator()
                    }
                    "selector" -> {
                        for ((id, label, icon) in PenOptions.selectorStyles) {
                            BarButton(
                                icon = icon,
                                label = label,
                                selected = selector.style == id,
                                role = Role.RadioButton,
                                onClick = { onConfig(config.withPens { p -> p.withSelector { s -> s.withStyle(id) } }) },
                                testTag = "selector-style-$id",
                            )
                        }
                        BarSeparator()
                        BarButton(
                            icon = "selection-resize-lock-aspectratio",
                            label = "Lock Aspect Ratio While Resizing the Selection",
                            selected = selector.resizeLockAspectRatio,
                            onClick = {
                                val next = !selector.resizeLockAspectRatio
                                onConfig(config.withPens { p -> p.withSelector { s -> s.withResizeLockAspectRatio(next) } })
                            },
                            testTag = "selector-lock-aspect",
                        )
                        BarButton("selection-select-all", "Select All Strokes", false, onClick = { onSelection(WindowSelectionAction.SelectAll) }, testTag = "selector-select-all")
                        BarButton("selection-deselect-all", "Deselect All Strokes", false, onClick = { onSelection(WindowSelectionAction.DeselectAll) }, testTag = "selector-deselect-all")
                        BarButton("selection-invert-color", "Invert Color Brightness of All Selected Strokes", false, onClick = { onSelection(WindowSelectionAction.InvertColor) }, testTag = "selector-invert-color")
                        BarButton("selection-duplicate", "Duplicate Selection", false, onClick = { onSelection(WindowSelectionAction.Duplicate) }, testTag = "selector-duplicate")
                        BarButton("selection-trash", "Delete Selection", false, onClick = { onSelection(WindowSelectionAction.Delete) }, testTag = "selector-delete", danger = true)
                    }
                    "tools" -> {
                        BarButton(
                            icon = "pen-tools-verticalspacetool",
                            label = "Insert Vertical Space",
                            selected = tools.style == "verticalspace",
                            role = Role.RadioButton,
                            onClick = { onConfig(config.withPens { p -> p.withTools { t -> t.withStyle("verticalspace") } }) },
                            testTag = "toolstyle-verticalspace",
                        )
                        BarButton(
                            icon = "settings",
                            iconSize = 16.dp,
                            label = "Vertical-Space Tool Configuration",
                            selected = pop == SettingsPop.Config,
                            onClick = {
                                onConfig(config.withPens { p -> p.withTools { t -> t.withStyle("verticalspace") } })
                                pop = if (pop == SettingsPop.Config) null else SettingsPop.Config
                            },
                            testTag = "settings-options",
                        )
                        BarSeparator()
                        BarButton(
                            icon = "pen-tools-offsetcameratool",
                            label = "Move View",
                            selected = tools.style == "offsetcamera",
                            role = Role.RadioButton,
                            onClick = { onConfig(config.withPens { p -> p.withTools { t -> t.withStyle("offsetcamera") } }) },
                            testTag = "toolstyle-offsetcamera",
                        )
                        BarSeparator()
                        BarButton(
                            icon = "pen-tools-zoomtool",
                            label = "Zoom In/Out",
                            selected = tools.style == "zoom",
                            role = Role.RadioButton,
                            onClick = { onConfig(config.withPens { p -> p.withTools { t -> t.withStyle("zoom") } }) },
                            testTag = "toolstyle-zoom",
                        )
                        BarSeparator()
                        BarButton(
                            icon = "pen-tools-laser",
                            label = "Laser",
                            selected = tools.style == "laser",
                            role = Role.RadioButton,
                            onClick = { onConfig(config.withPens { p -> p.withTools { t -> t.withStyle("laser") } }) },
                            testTag = "toolstyle-laser",
                        )
                    }
                    "typewriter" -> {
                        BarButton(
                            icon = "pen-typewriter-fontchooser",
                            label = "Font Chooser",
                            selected = pop == SettingsPop.Type,
                            onClick = { pop = if (pop == SettingsPop.Type) null else SettingsPop.Type },
                            testTag = "settings-typewriter",
                        )
                        BarSeparator()
                        FontSizePicker(
                            size = style.fontSize,
                            onSize = { s ->
                                val clamped = PenOptions.clampNumber(kotlin.math.round(s).toDouble(), PenOptions.FONT_SIZE_MIN, PenOptions.FONT_SIZE_MAX)
                                onConfig(config.withPens { p -> p.withTypewriter { t -> t.withTextStyle { ts -> ts.withFontSize(clamped) } } })
                                onTextFormat(WindowTextFormat.FontSize(clamped))
                            },
                        )
                        BarSeparator()
                        BarButton(
                            icon = "emojichooser",
                            label = "Pick And Insert Emoji",
                            selected = pop == SettingsPop.Emoji,
                            onClick = { pop = if (pop == SettingsPop.Emoji) null else SettingsPop.Emoji },
                            testTag = "emoji-button",
                        )
                        BarSeparator()
                        BarButton(
                            "reset-state",
                            "Reset Text Attributes",
                            false,
                            onClick = {
                                onConfig(config.withPens { p -> p.withTypewriter { t -> t.withTextStyle { ts -> ts.withFontWeight(500).withFontStyle("regular") } } })
                                onTextFormat(WindowTextFormat.Reset)
                            },
                            testTag = "text-reset",
                        )
                        BarButton(
                            "text-bold",
                            "Bold",
                            style.fontWeight >= 600,
                            onClick = {
                                val next = if (style.fontWeight >= 600) 500 else 700
                                onConfig(config.withPens { p -> p.withTypewriter { t -> t.withTextStyle { ts -> ts.withFontWeight(next) } } })
                                onTextFormat(WindowTextFormat.Bold)
                            },
                            testTag = "text-bold",
                        )
                        BarButton(
                            "text-italic",
                            "Italic",
                            style.fontStyle == "italic",
                            onClick = {
                                val on = style.fontStyle != "italic"
                                onConfig(config.withPens { p -> p.withTypewriter { t -> t.withTextStyle { ts -> ts.withFontStyle(if (on) "italic" else "regular") } } })
                                onTextFormat(WindowTextFormat.Italic)
                            },
                            testTag = "text-italic",
                        )
                        BarButton("text-underline", "Underline", false, onClick = { onTextFormat(WindowTextFormat.Underline) }, testTag = "text-underline")
                        BarButton("text-strikethrough", "Strikethrough", false, onClick = { onTextFormat(WindowTextFormat.Strikethrough) }, testTag = "text-strikethrough")
                        BarSeparator()
                        for ((id, label, icon) in PenOptions.textAlignments) {
                            BarButton(
                                icon = icon,
                                label = label,
                                selected = style.alignment == id,
                                role = Role.RadioButton,
                                onClick = {
                                    onConfig(config.withPens { p -> p.withTypewriter { t -> t.withTextStyle { ts -> ts.withAlignment(id) } } })
                                    onTextFormat(WindowTextFormat.Align(id))
                                },
                                testTag = "align-$id",
                            )
                        }
                    }
                }
                if (tool == "brush" || tool == "shaper" || tool == "eraser") {
                    val kind = widthKind(tool)
                    val width = when (tool) {
                        "shaper" -> shaper.strokeWidth
                        "eraser" -> eraser.width
                        else -> brush.options.strokeWidth
                    }
                    val presets = slots.of(kind)
                    WidthPicker(
                        kind = kind,
                        width = width,
                        presets = presets,
                        onWidth = { w ->
                            val next = if (kind == "eraser") {
                                val v = PenOptions.clampNumber(kotlin.math.round(w).toDouble(), PenOptions.ERASER_WIDTH_MIN, PenOptions.ERASER_WIDTH_MAX)
                                config.withPens { p -> p.withEraser { e -> e.withWidth(v) } }
                            } else {
                                val v = PenOptions.clampNumber(PenOptions.roundTo(w, 1), PenOptions.STROKE_WIDTH_MIN, PenOptions.STROKE_WIDTH_MAX)
                                if (kind == "shaper") {
                                    config.withPens { p -> p.withShaper { s -> s.withStrokeWidth(v) } }
                                } else {
                                    config.withPens { p -> p.withBrush { b -> b.withOptions { o -> o.withStrokeWidth(v) } } }
                                }
                            }
                            onConfig(next)
                        },
                        onPreset = { index, w ->
                            val v = if (kind == "eraser") {
                                PenOptions.clampNumber(kotlin.math.round(w).toDouble(), PenOptions.ERASER_WIDTH_MIN, PenOptions.ERASER_WIDTH_MAX)
                            } else {
                                PenOptions.clampNumber(PenOptions.roundTo(w, 1), PenOptions.STROKE_WIDTH_MIN, PenOptions.STROKE_WIDTH_MAX)
                            }
                            onSlots(slots.with(kind, index, v))
                        },
                    )
                    if (tool == "shaper") BarSeparator()
                }
                    }
                }
            }
            pop?.let { which ->
                SettingsPopover(
                    which = which,
                    tool = tool,
                    config = config,
                    fonts = fonts,
                    leftHanded = leftHanded,
                    barAnchor = barAnchor,
                    windowSize = windowSize,
                    onClose = { focusManager.clearFocus(); pop = null },
                    onConfig = onConfig,
                    onTextFormat = onTextFormat,
                    onInsertText = onInsertText,
                )
            }
        }
    }
}

@Composable
private fun BarButton(
    icon: String,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    iconSize: androidx.compose.ui.unit.Dp = IconSize,
    role: Role = Role.Button,
    danger: Boolean = false,
) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val background = rememberButtonBackground(selected, pressed, colors.selected)
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .size(ToolSize)
            .clip(shape)
            .then(rnoteClickable(source, true, role, onClick = onClick))
            .background(background)
            .semantics { contentDescription = label }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        RnoteIcon(name = icon, size = iconSize, tint = if (danger) colors.danger else colors.text)
    }
}

@Composable
private fun BarSeparator() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(LocalRnoteColors.current.border),
    )
}


/** The stroke width picker (`sb-width`): plus, the value, minus, then the quick widths. */
@Composable
private fun WidthPicker(
    kind: String,
    width: Double,
    presets: List<Double>,
    onWidth: (Double) -> Unit,
    onPreset: (Int, Double) -> Unit,
) {
    val colors = LocalRnoteColors.current
    val focusManager = LocalFocusManager.current
    val step = if (kind == "eraser") 1.0 else 0.1
    var focused by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(formatWidth(width, kind)) }
    LaunchedEffect(width, kind, focused) { if (!focused) text = formatWidth(width, kind) }
    var editPreset by remember { mutableStateOf<Int?>(null) }
    var editText by remember { mutableStateOf("") }
    val editFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    fun commitEdit() {
        editPreset?.let { i -> PenOptions.parseNumber(editText)?.let { v -> onPreset(i, v) } }
        editPreset = null
        focusManager.clearFocus()
    }
    // When the editor opens it takes the focus and selects its text, so that it can be typed over.
    LaunchedEffect(editPreset) {
        if (editPreset != null) {
            editFocus.requestFocus()
        }
    }
    // A change of the tool or of the width closes the editor with its value taken over.
    LaunchedEffect(kind) { if (editPreset != null) commitEdit() }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        StepButton("plus", "Wider", "width-plus") { onWidth(width + step) }
        Box(
            modifier = Modifier
                .width(ToolSize)
                .height(ToolSize)
                .clip(RoundedCornerShape(7.dp))
                .background(if (focused) colors.surface else colors.buttonBg)
                .border(1.dp, if (focused) colors.accent else Color.Transparent, RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.foundation.text.BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = RnoteType.sidebarValue.copy(color = colors.text, textAlign = TextAlign.Center),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = {
                    PenOptions.parseNumber(text)?.let(onWidth)
                    focused = false
                    focusManager.clearFocus()
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged {
                        // Set when the field first receives focus; the initial "not focused"
                        // report, before it seems to have focus, is not leaving it.
                        if (it.isFocused) focused = true
                        else if (focused) {
                            focused = false
                            PenOptions.parseNumber(text)?.let(onWidth)
                        }
                    }
                    .semantics { contentDescription = "Stroke width in pixels" }
                    .testTag("width-value"),
            )
        }
        StepButton("minus", "Narrower", "width-minus") { onWidth(width - step) }
        for ((i, w) in presets.withIndex()) {
            if (editPreset == i) {
                Box(
                    modifier = Modifier
                        .width(ToolSize)
                        .height(ToolSize)
                        .clip(RoundedCornerShape(7.dp))
                        .background(colors.surface)
                        .border(1.dp, colors.accent, RoundedCornerShape(7.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    // The editor opens focused with its text selected: a long press on the quick width
                    // replaces its value by typing.
                    var fieldValue by remember(editPreset) {
                        mutableStateOf(
                            androidx.compose.ui.text.input.TextFieldValue(
                                editText,
                                selection = androidx.compose.ui.text.TextRange(0, editText.length),
                            ),
                        )
                    }
                    var hadFocus by remember(editPreset) { mutableStateOf(false) }
                    androidx.compose.foundation.text.BasicTextField(
                        value = fieldValue,
                        onValueChange = { fieldValue = it; editText = it.text },
                        singleLine = true,
                        textStyle = RnoteType.sidebarValue.copy(color = colors.text, textAlign = TextAlign.Center),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { commitEdit() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(editFocus)
                            .onFocusChanged {
                                // The first report is "not focused" before it takes the focus; not leaving.
                                if (it.isFocused) hadFocus = true
                                else if (hadFocus) commitEdit()
                            }
                            .semantics { contentDescription = "Quick width ${i + 1} in pixels" }
                            .testTag("width-preset-input-$i"),
                    )
                }
            } else {
                val on = abs(width - w) < 0.05
                Box(
                    modifier = Modifier
                        .size(ToolSize)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (on) colors.selected else Color.Transparent)
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onWidth(w) },
                            onLongClick = { editPreset = i; editText = if (kind == "eraser") kotlin.math.round(w).toLong().toString() else w.toString() },
                        )
                        .semantics { contentDescription = "Quick width ${formatWidth(w, kind)} px" }
                        .testTag("width-preset-$i"),
                    contentAlignment = Alignment.Center,
                ) {
                    val dot = PenOptions.dotSize(w, kind == "eraser").toFloat()
                    Box(
                        Modifier
                            .size(dot.dp)
                            .clip(CircleShape)
                            .background(colors.text),
                    )
                }
            }
        }
    }
}

/** A plus or minus step button of the bar (`sb-icon`). */
@Composable
private fun StepButton(icon: String, label: String, testTag: String, onClick: () -> Unit) {
    val colors = LocalRnoteColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .width(ToolSize)
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .then(rnoteClickable(source, true, Role.Button, onClick = onClick))
            .background(if (pressed) colors.hover else colors.buttonBg)
            .semantics { contentDescription = label }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        RnoteIcon(name = icon, size = 16.dp, tint = colors.text)
    }
}

/** The font size stepper of the typewriter (`sb-spin`). */
@Composable
private fun FontSizePicker(size: Double, onSize: (Double) -> Unit) {
    val colors = LocalRnoteColors.current
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(styleSizeText(size)) }
    LaunchedEffect(size, focused) { if (!focused) text = styleSizeText(size) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        StepButton("plus", "Larger text", "font-size-up") { onSize(size + 1) }
        Box(
            modifier = Modifier
                .width(ToolSize)
                .height(40.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(if (focused) colors.surface else colors.buttonBg)
                .border(1.dp, if (focused) colors.accent else Color.Transparent, RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.foundation.text.BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = RnoteType.sidebarValue.copy(color = colors.text, textAlign = TextAlign.Center),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = {
                    PenOptions.parseNumber(text)?.let(onSize)
                    focused = false
                    focusManager.clearFocus()
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged {
                        // The initial "not focused" report before it takes the focus is not leaving.
                        if (it.isFocused) focused = true
                        else if (focused) {
                            focused = false
                            PenOptions.parseNumber(text)?.let(onSize)
                        }
                    }
                    .semantics { contentDescription = "Font size" }
                    .testTag("font-size-input"),
            )
        }
        StepButton("minus", "Smaller text", "font-size-down") { onSize(size - 1) }
    }
}

private fun styleSizeText(size: Double): String = kotlin.math.round(size).toLong().toString()
