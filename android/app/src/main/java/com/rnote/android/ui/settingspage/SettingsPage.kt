package com.rnote.android.ui.settingspage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.rnote.android.app.AppAction
import com.rnote.android.app.AppSettings
import com.rnote.android.app.CursorChoices
import com.rnote.android.app.PenButtonAction
import com.rnote.android.app.ScreenOrientation
import com.rnote.android.app.ThemeMode
import com.rnote.android.app.VolumeKeyAction
import com.rnote.android.ui.components.RnoteDropdown
import com.rnote.android.ui.components.RnoteHighlightBox
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.components.RnoteMenuCard
import com.rnote.android.ui.components.RnoteOption
import com.rnote.android.ui.components.RnotePopup
import com.rnote.android.ui.components.PopupPlacement
import com.rnote.android.ui.components.RnoteSwitchRow
import com.rnote.android.ui.components.rememberRnoteAnchor
import com.rnote.android.ui.components.rnoteAnchor
import com.rnote.android.ui.settings.EngineConfig
import com.rnote.android.ui.settings.RnoteColor
import com.rnote.android.ui.settings.obj
import com.rnote.android.ui.settings.withField
import com.rnote.android.ui.settings.PensConfig
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

// The Settings page of the sidebar, after `web/src/ui/SettingsPanel.svelte`:
// the groups General, Page Format, Document, Button Shortcuts of desktop Rnote, then the
// settings of Touch and Pen, Gestures, Volume Keys, Screen and Appearance of the app, and a
// pen test area for finding out what a tablet's pen sends.
//
// The page has plain state and callbacks. It does not call the engine or the canvas.

/** The text of an action, as the pickers show it. */
fun actionLabel(action: AppAction): String = when (action) {
    AppAction.NONE -> "Nothing"
    AppAction.UNDO -> "Undo"
    AppAction.REDO -> "Redo"
    AppAction.PEN_ERASER -> "Switch pen and eraser"
    AppAction.PEN_BRUSH -> "Brush"
    AppAction.PEN_SHAPER -> "Shaper"
    AppAction.PEN_TYPEWRITER -> "Typewriter"
    AppAction.PEN_ERASER_PEN -> "Eraser"
    AppAction.PEN_SELECTOR -> "Selector"
    AppAction.PEN_TOOLS -> "Tools"
    AppAction.FOCUS_MODE -> "Focus mode"
    AppAction.OVERVIEW -> "Tab overview"
    AppAction.ZOOM_FIT_WIDTH -> "Zoom to page width"
    AppAction.ADD_PAGE -> "Add page"
}

/** What the pen side buttons can choose: a pen action, or nothing. */
fun penActions(): List<AppAction> = listOf(
    AppAction.NONE, AppAction.PEN_ERASER_PEN, AppAction.PEN_BRUSH, AppAction.PEN_SHAPER,
    AppAction.PEN_TYPEWRITER, AppAction.PEN_SELECTOR, AppAction.PEN_TOOLS,
)

/** What the taps with two and three fingers can do: the settings-page list of AppAction. */
fun tapActions(): List<AppAction> = listOf(
    AppAction.NONE, AppAction.UNDO, AppAction.REDO, AppAction.PEN_ERASER,
    AppAction.PEN_BRUSH, AppAction.PEN_SHAPER, AppAction.PEN_TYPEWRITER, AppAction.PEN_ERASER_PEN,
    AppAction.PEN_SELECTOR, AppAction.PEN_TOOLS, AppAction.FOCUS_MODE, AppAction.OVERVIEW,
    AppAction.ZOOM_FIT_WIDTH, AppAction.ADD_PAGE,
)

/** Stored names of the choices, as the enum serializers write them: `none`, `undo_redo`, `pen_eraser`... */
fun actionId(a: AppAction): String = enumId(a)
fun actionById(id: String): AppAction? = enumById(AppAction.entries, id)
fun penModeId(m: PenButtonAction): String = enumId(m)
fun penModeById(id: String): PenButtonAction? = enumById(PenButtonAction.entries, id)
fun volumeId(v: VolumeKeyAction): String = enumId(v)
fun volumeById(id: String): VolumeKeyAction? = enumById(VolumeKeyAction.entries, id)
fun orientationId(o: ScreenOrientation): String = enumId(o)
fun orientationById(id: String): ScreenOrientation? = enumById(ScreenOrientation.entries, id)
fun themeId(t: ThemeMode): String = enumId(t)
fun themeById(id: String): ThemeMode? = enumById(ThemeMode.entries, id)

private inline fun <reified T : Enum<T>> enumId(value: T): String =
    kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.serializer<T>(), value).trim('"')

private inline fun <reified T : Enum<T>> enumById(values: List<T>, id: String): T? =
    values.firstOrNull { enumId(it) == id }

/** The ids the pickers use; the enumerators of [enumId] are compile-time constants for the common cases. */
private object ThemeId {
    val SYSTEM = "system"
    val LIGHT = "light"
    val DARK = "dark"
}
private object VolumeId {
    val NONE = "none"
    val UNDO_REDO = "undo_redo"
    val PEN_PREVIOUS_NEXT = "pen_previous_next"
}
private object OrientationId {
    val SYSTEM = "system"
    val PORTRAIT = "portrait"
    val LANDSCAPE = "landscape"
}

fun penButtonActionLabel(a: PenButtonAction): String = when (a) {
    PenButtonAction.NONE -> "Disabled"
    PenButtonAction.TEMPORARY -> "Temporary"
    PenButtonAction.PERMANENT -> "Permanent"
    PenButtonAction.TOGGLE -> "Toggle"
}

private val ThemeOptions = listOf(
    RnoteOption(ThemeId.SYSTEM, "Follow the System"),
    RnoteOption(ThemeId.LIGHT, "Light"),
    RnoteOption(ThemeId.DARK, "Dark"),
)

private val VolumeOptions = listOf(
    RnoteOption(VolumeId.NONE, "Nothing"),
    RnoteOption(VolumeId.UNDO_REDO, "Undo and Redo"),
    RnoteOption(VolumeId.PEN_PREVIOUS_NEXT, "Previous and Next Pen"),
)

private val OrientationOptions = listOf(
    RnoteOption(OrientationId.SYSTEM, "Follow the Device"),
    RnoteOption(OrientationId.PORTRAIT, "Portrait"),
    RnoteOption(OrientationId.LANDSCAPE, "Landscape"),
)

private val HoverOptions = listOf(
    RnoteOption("none", "Nothing"),
    RnoteOption("dot", "A dot"),
    RnoteOption("cursor", "A cursor"),
)

/**
 * The whole settings page.
 *
 * @param settings the app's own settings; [onSettings] is called with a change to apply, as
 *   [AppSettingsStore.update] takes it, so a change made elsewhere is never undone.
 * @param engine the engine configuration; [onEngine] is called with the changed value.
 * @param document the document of the open note, as JSON in the form of `EngineConfig`; null
 *   when no note is open (the format and document rows are then disabled).
 * @param onDocument called with the changed document.
 * @param windowSize the window in pixels, for the popups of the dropdowns.
 * @param onCopy called with the report of the pen test; the app puts it on the clipboard.
 */
@Composable
fun SettingsPage(
    settings: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
    engine: EngineConfig,
    onEngine: (EngineConfig) -> Unit,
    document: JsonObject?,
    onDocument: (JsonObject) -> Unit,
    windowSize: IntSize,
    onCopy: (String) -> Unit,
    onPickColor: (target: ColorTarget, color: RnoteColor) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    val doc = remember(document) { document?.let { DocumentConfigEditor(it) } }
    Box(modifier = modifier.fillMaxSize().background(colors.appBg).testTag("settings-panel")) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 32.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 800.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                GeneralGroup(settings, onSettings, engine, onEngine, doc != null)
                Box(modifier = Modifier.alpha(if (doc != null) 1f else 0.5f)) {
                    PageFormatGroup(
                        document = doc ?: DocumentConfigEditor(defaultDocumentConfig()),
                        windowSize = windowSize,
                        onDocument = { onDocument(it.json) },
                        onSavePreset = { doc?.let { d -> onSettings { it.copy(pageFormat = d.pageFormat()) } } },
                        onRestorePreset = { settings.pageFormat?.let { f -> doc?.let { onDocument(it.withPageFormat(f).json) } } },
                        canRestore = isPageFormat(settings.pageFormat),
                    )
                }
                Box(modifier = Modifier.alpha(if (doc != null) 1f else 0.5f)) {
                    DocumentGroup(
                        document = doc ?: DocumentConfigEditor(defaultDocumentConfig()),
                        windowSize = windowSize,
                        onDocument = { onDocument(it.json) },
                        onPicking = { target -> onPickColor(target, doc?.colorOf(target) ?: DocumentConfigEditor(defaultDocumentConfig()).colorOf(target)) },
                        onSavePreset = { doc?.let { d -> onSettings { s -> s.copy(documentLook = d.look()) } } },
                        onRestorePreset = { settings.documentLook?.let { look -> doc?.let { onDocument(it.withLook(look).json) } } },
                        canRestore = isDocumentLook(settings.documentLook),
                    )
                }
                ButtonShortcutsGroup(settings, onSettings, engine, onEngine, windowSize)
                TouchGroup(settings, onSettings, engine, onEngine, windowSize)
                PenGroup(settings, onSettings, windowSize)
                GesturesGroup(settings, onSettings, windowSize)
                VolumeKeysGroup(settings, onSettings, windowSize)
                ScreenGroup(settings, onSettings, windowSize)
                AppearanceGroup(settings, onSettings, windowSize)
                PenTestGroup(onCopy)
                Text(
                    text = "The settings are kept on this device.",
                    style = RnoteType.rowSubtitle,
                    color = colors.textDim,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 0.dp),
                )
            }
        }
    }
}

// ---- General ------------------------------------------------------------------------

@Composable
private fun GeneralGroup(
    settings: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
    engine: EngineConfig,
    onEngine: (EngineConfig) -> Unit,
    hasDoc: Boolean,
) {
    SettingsGroup("General", "settings-general") {
        SettingsSwitchRow(
            title = "Autosave",
            subtitle = "Enable or disable autosave",
            checked = settings.autosave,
            onCheckedChange = { onSettings { s -> s.copy(autosave = it) } },
            testTag = "setting-autosave",
        )
        RowLine()
        ControlRow("Autosave Interval (secs)", "Set the autosave interval in seconds", enabled = settings.autosave) {
            SpinRow(
                value = settings.autosaveIntervalSecs.toDouble(), min = 5.0, max = 9999.0, step = 1.0, digits = 0,
                label = "Autosave Interval (secs)",
                onChange = { onChangeValue -> onSettings { s -> s.copy(autosaveIntervalSecs = Math.round(onChangeValue).toInt().coerceIn(5, 9999)) } },
                enabled = settings.autosave,
                testTag = "setting-autosave-interval",
            )
        }
        RowLine()
        SettingsSwitchRow(
            title = "Optimize for E-Paper Displays",
            subtitle = "Changes certain UI elements and modifies behaviour of tools for optimized usage on E-Paper displays",
            checked = engine.optimizeEpd,
            onCheckedChange = { onEngine(engine.withOptimizeEpd(it)) },
            testTag = "setting-epaper",
        )
        RowLine()
        SettingsSwitchRow(
            title = "Inertial Touch Scrolling",
            subtitle = "Set whether touch scrolling on the canvas is inertial.",
            checked = settings.inertialScrolling,
            onCheckedChange = { onSettings { s -> s.copy(inertialScrolling = it) } },
            testTag = "setting-inertial",
        )
        RowLine()
        ControlsRow("Regular Cursor", "Set the regular cursor") {
            CursorPicker(
                value = settings.hoverCursorId,
                onSelect = { onSettings { s -> s.copy(hoverCursorId = it) } },
                label = "Regular Cursor",
                testTag = "setting-regular-cursor",
            )
        }
        RowLine()
        SettingsSwitchRow(
            title = "Show Drawing Cursor",
            subtitle = "Set whether the drawing cursor is visible",
            checked = settings.showDrawingCursor,
            onCheckedChange = { onSettings { s -> s.copy(showDrawingCursor = it) } },
            testTag = "setting-show-drawing-cursor",
        )
        RowLine()
        ControlsRow("Drawing Cursor", "Set the drawing cursor", enabled = settings.showDrawingCursor) {
            CursorPicker(
                value = settings.drawingCursor,
                onSelect = { onSettings { s -> s.copy(drawingCursor = it) } },
                label = "Drawing Cursor",
                testTag = "setting-drawing-cursor",
                enabled = settings.showDrawingCursor,
            )
        }
    }
}

@Composable
private fun ControlsRow(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    control: @Composable () -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = RnoteDimens.rowHeight)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsTexts(title, subtitle, enabled, Modifier.weight(1f))
        control()
    }
}

/**
 * The cursor picker, after CursorPicker.svelte: a button with the icon of the cursor in use,
 * opening a grid of the 18 cursors with the name of the chosen one below.
 */
@Composable
private fun CursorPicker(
    value: String,
    onSelect: (String) -> Unit,
    label: String,
    testTag: String,
    enabled: Boolean = true,
) {
    val colors = LocalRnoteColors.current
    var expanded by remember { mutableStateOf(false) }
    val anchor = rememberRnoteAnchor()
    val current = CursorChoices.firstOrNull { it.first == value } ?: CursorChoices[0]
    Box(modifier = Modifier.rnoteAnchor(anchor)) {
        RnoteIconButton(
            icon = "cursor",
            contentDescription = label,
            onClick = { expanded = !expanded },
            selected = expanded,
            enabled = enabled,
            iconSize = 22.dp,
            visualSize = 42.dp,
            radius = 10.dp,
            testTag = testTag,
        )
    }
    if (expanded) {
        RnotePopup(
            anchor = anchor,
            windowSize = IntSize(1200, 1600),
            placement = PopupPlacement.BelowEnd,
            onDismissRequest = { expanded = false },
            width = 280.dp,
            testTag = "$testTag-menu",
        ) { metrics ->
            RnoteMenuCard(modifier = Modifier.fillMaxWidth(), maxHeight = metrics.maxHeight) {
                Text(
                    text = current.second,
                    style = RnoteType.rowSubtitle,
                    color = colors.textDim,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                )
                Column(modifier = Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                    CursorChoices.chunked(5).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            for ((id, name) in row) {
                                val selected = id == value
                                RnoteHighlightBox(
                                    onClick = {
                                        expanded = false
                                        onSelect(id)
                                    },
                                    selected = selected,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.size(RnoteDimens.tap),
                                    contentDescription = name,
                                    testTag = "$testTag-option-$id",
                                ) {
                                    RnoteIcon(name = "cursor", size = 22.dp, tint = if (selected) colors.accent else colors.text)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---- Button Shortcuts ---------------------------------------------------------------

private val ShortcutRows = listOf(
    ShortcutRowInfo("stylus_primary_button", "Stylus Primary Button Action", "Set the action for the primary stylus button", "stylus-button-primary"),
    ShortcutRowInfo("stylus_secondary_button", "Stylus Secondary Button Action", "Set the action for the secondary stylus button", "stylus-button-secondary"),
    ShortcutRowInfo("mouse_secondary_button", "Mouse Secondary Button Action", "Set the action for the secondary mouse button", "mouse-button-secondary"),
    ShortcutRowInfo("touch_two_finger_long_press", "Touch Two-Finger Long-Press Action", "Set the action for the touch two-finger long-press gesture", "touch-two-finger-long-press"),
    ShortcutRowInfo("keyboard_ctrl_space", "Keyboard Ctrl-Space Action", "Set the action for the keyboard Ctrl plus Space shortcut", "keyboard-ctrl-space-shortcut"),
    ShortcutRowInfo("drawing_pad_button_0", "Drawing Pad Button 1 Action", "Set the action for button 1 on a drawing pad", "drawing-pad-button-1"),
    ShortcutRowInfo("drawing_pad_button_1", "Drawing Pad Button 2 Action", "Set the action for button 2 on a drawing pad", "drawing-pad-button-2"),
    ShortcutRowInfo("drawing_pad_button_2", "Drawing Pad Button 3 Action", "Set the action for button 3 on a drawing pad", "drawing-pad-button-3"),
    ShortcutRowInfo("drawing_pad_button_3", "Drawing Pad Button 4 Action", "Set the action for button 4 on a drawing pad", "drawing-pad-button-4"),
)

/** One row of Button Shortcuts: the engine shortcut key, the texts of the web app and the desktop icon of the button. */
private data class ShortcutRowInfo(val key: String, val title: String, val subtitle: String, val icon: String)

/** The engine shortcut key of a stored action row. */
private fun shortcutOf(engine: EngineConfig, key: String): Pair<String, String> {
    val o = engine.pens.shortcuts.obj(key).obj("change_pen_style")
    val style = (o["style"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotEmpty() } ?: defaultShortcut(key).first
    val mode = (o["mode"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotEmpty() } ?: defaultShortcut(key).second
    return style to mode
}

private fun defaultsOf(key: String): Pair<String, String> = when (key) {
    "stylus_primary_button" -> "eraser" to "temporary"
    "stylus_secondary_button" -> "selector" to "temporary"
    "mouse_secondary_button" -> "shaper" to "temporary"
    "touch_two_finger_long_press" -> "eraser" to "toggle"
    "keyboard_ctrl_space" -> "tools" to "toggle"
    "drawing_pad_button_0" -> "brush" to "permanent"
    "drawing_pad_button_1" -> "shaper" to "permanent"
    "drawing_pad_button_2" -> "typewriter" to "permanent"
    "drawing_pad_button_3" -> "eraser" to "permanent"
    else -> "brush" to "temporary"
}
private fun defaultShortcut(key: String) = defaultsOf(key)

private fun changeShortcut(engine: EngineConfig, key: String, style: String, mode: String): EngineConfig {
    val action = buildJsonObject { putJsonObject("change_pen_style") { put("style", style); put("mode", mode) } }
    return engine.withPens { PensConfig(it.json.withField("shortcuts", it.shortcuts.withField(key, action))) }
}

@Composable
private fun ButtonShortcutsGroup(
    settings: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
    engine: EngineConfig,
    onEngine: (EngineConfig) -> Unit,
    windowSize: IntSize,
) {
    SettingsGroup("Button Shortcuts", "settings-shortcuts") {
        ShortcutRows.forEachIndexed { index, row ->
            if (index > 0) RowLine()
            val key = row.key
            val (style, mode) = shortcutOf(engine, key)
            val disabled = key == "stylus_secondary_button" && settings.secondButtonMovesPage
            ShortcutRow(
                title = row.title,
                subtitle = row.subtitle,
                icon = row.icon,
                style = style,
                mode = mode,
                windowSize = windowSize,
                onStyle = { onEngine(changeShortcut(engine, key, it, mode)) },
                onMode = { onEngine(changeShortcut(engine, key, style, it)) },
                testTag = "shortcut-$key",
                enabled = !disabled,
                extra = if (key == "stylus_secondary_button") {
                    {
                        ShortcutChoice(
                            title = "Moves the Page",
                            subtitle = "Hold the button to move the page. Turn this off to use the action above.",
                            checked = settings.secondButtonMovesPage,
                            onCheckedChange = { onSettings { s -> s.copy(secondButtonMovesPage = it) } },
                            testTag = "setting-second-button-moves-page",
                        )
                    }
                } else null,
            )
        }
    }
}

// ---- Touch and Pen ------------------------------------------------------------------

@Composable
private fun TouchGroup(
    settings: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
    engine: EngineConfig,
    onEngine: (EngineConfig) -> Unit,
    windowSize: IntSize,
) {
    SettingsGroup("Touch and Pen", "settings-touch-pen") {
        SettingsSwitchRow(
            title = "Draw With Touch Input",
            subtitle = "A finger draws instead of moving the page",
            checked = settings.touchDrawing,
            onCheckedChange = { onSettings { s -> s.copy(touchDrawing = it) } },
            testTag = "setting-touch-drawing",
        )
        RowLine()
        SettingsSwitchRow(
            title = "Block Pinch to Zoom",
            subtitle = "Two fingers only move the page",
            checked = settings.blockPinchZoom,
            onCheckedChange = { onSettings { s -> s.copy(blockPinchZoom = it) } },
            testTag = "setting-block-pinch",
        )
        RowLine()
        SettingsSwitchRow(
            title = "Respect Borders When Pasting",
            subtitle = "Pasted strokes stay inside the page borders",
            checked = settings.respectBorders,
            onCheckedChange = { onSettings { s -> s.copy(respectBorders = it) } },
            testTag = "setting-respect-borders",
        )
        RowLine()
        SettingsSwitchRow(
            title = "Snap Positions",
            subtitle = "Snap strokes to the pattern grid",
            checked = engine.snapPositions,
            onCheckedChange = { onEngine(engine.withSnapPositions(it)) },
            testTag = "setting-snap",
        )
        RowLine()
        SettingsSwitchRow(
            title = "Pen Sounds",
            subtitle = "A soft pencil sound while drawing",
            checked = engine.penSounds,
            onCheckedChange = { onEngine(engine.withPenSounds(it)) },
            testTag = "setting-pen-sounds",
        )
        RowLine()
        SettingsSwitchRow(
            title = "Left-Handed Layout",
            subtitle = "Sidebar and tool bars on the other side",
            checked = settings.leftHanded,
            onCheckedChange = { onSettings { s -> s.copy(leftHanded = it) } },
            testTag = "setting-left-handed",
        )
    }
}

@Composable
private fun PenGroup(
    settings: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
    windowSize: IntSize,
) {
    val anchorFirst = rememberRnoteAnchor()
    val anchorSecond = rememberRnoteAnchor()
    val anchorFirstMode = rememberRnoteAnchor()
    val anchorSecondMode = rememberRnoteAnchor()
    val anchorHover = rememberRnoteAnchor()
    val actionOptions = penActions().map { RnoteOption(actionId(it), actionLabel(it)) }
    val modeOptions = PenButtonAction.entries.map { RnoteOption(penModeId(it), penButtonActionLabel(it)) }
    SettingsGroup("Pen", "settings-pen") {
        ControlRow("First Side Button", "Set the action for the first side button of the pen") {
            RnoteDropdown(
                options = actionOptions,
                selected = actionId(settings.penFirstButton),
                onSelect = { id -> actionById(id)?.let { a -> onSettings { it.copy(penFirstButton = a) } } },
                anchor = anchorFirst,
                windowSize = windowSize,
                label = "First Side Button",
                modifier = Modifier.width(150.dp).rnoteAnchor(anchorFirst),
                testTag = "setting-pen-first-action",
                menuTestTag = "setting-pen-first-action-menu",
            )
            RnoteDropdown(
                options = modeOptions,
                selected = penModeId(settings.penFirstButtonMode),
                onSelect = { id -> penModeById(id)?.let { m -> onSettings { it.copy(penFirstButtonMode = m) } } },
                anchor = anchorFirstMode,
                windowSize = windowSize,
                label = "First Side Button: mode",
                modifier = Modifier.width(120.dp).rnoteAnchor(anchorFirstMode),
                testTag = "setting-pen-first-mode",
                menuTestTag = "setting-pen-first-mode-menu",
            )
        }
        RowLine()
        ControlRow("Second Side Button", "Set the action for the second side button of the pen", enabled = !settings.secondButtonMovesPage) {
            RnoteDropdown(
                options = actionOptions,
                selected = actionId(settings.penSecondButton),
                onSelect = { id -> actionById(id)?.let { a -> onSettings { it.copy(penSecondButton = a) } } },
                anchor = anchorSecond,
                windowSize = windowSize,
                label = "Second Side Button",
                enabled = !settings.secondButtonMovesPage,
                modifier = Modifier.width(150.dp).rnoteAnchor(anchorSecond),
                testTag = "setting-pen-second-action",
                menuTestTag = "setting-pen-second-action-menu",
            )
            RnoteDropdown(
                options = modeOptions,
                selected = penModeId(settings.penSecondButtonMode),
                onSelect = { id -> penModeById(id)?.let { m -> onSettings { it.copy(penSecondButtonMode = m) } } },
                anchor = anchorSecondMode,
                windowSize = windowSize,
                label = "Second Side Button: mode",
                enabled = !settings.secondButtonMovesPage,
                modifier = Modifier.width(120.dp).rnoteAnchor(anchorSecondMode),
                testTag = "setting-pen-second-mode",
                menuTestTag = "setting-pen-second-mode-menu",
            )
        }
        RowLine()
        SettingsSwitchRow(
            title = "Eraser End",
            subtitle = "The eraser end of the pen erases",
            checked = settings.eraserEnd,
            onCheckedChange = { onSettings { s -> s.copy(eraserEnd = it) } },
            testTag = "setting-eraser-end",
        )
        RowLine()
        SettingsSwitchRow(
            title = "Low-Latency Ink",
            subtitle = "Draw ink straight to the screen. Turn this off if ink flickers.",
            checked = settings.lowLatencyInk,
            onCheckedChange = { onSettings { s -> s.copy(lowLatencyInk = it) } },
            testTag = "setting-low-latency",
        )
        RowLine()
        ControlRow("Pointer While Hovering", "What the pen shows while it hovers above the page") {
            RnoteDropdown(
                options = HoverOptions,
                selected = settings.hoverCursor,
                onSelect = { onSettings { s -> s.copy(hoverCursor = it) } },
                anchor = anchorHover,
                windowSize = windowSize,
                label = "Pointer While Hovering",
                modifier = Modifier.width(130.dp).rnoteAnchor(anchorHover),
                testTag = "setting-hover-pointer",
                menuTestTag = "setting-hover-pointer-menu",
            )
        }
    }
}

// ---- Gestures -------------------------------------------------------------------------

@Composable
private fun GesturesGroup(
    settings: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
    windowSize: IntSize,
) {
    val anchorTwo = rememberRnoteAnchor()
    val anchorThree = rememberRnoteAnchor()
    val anchorLong = rememberRnoteAnchor()
    val options = tapActions().map { RnoteOption(actionId(it), actionLabel(it)) }
    SettingsGroup("Gestures", "settings-gestures") {
        ControlRow("Two-Finger Tap", "Set the action for a short tap with two fingers") {
            RnoteDropdown(
                options = options,
                selected = actionId(settings.twoFingerTap),
                onSelect = { id -> actionById(id)?.let { a -> onSettings { it.copy(twoFingerTap = a) } } },
                anchor = anchorTwo,
                windowSize = windowSize,
                label = "Two-Finger Tap",
                modifier = Modifier.width(170.dp).rnoteAnchor(anchorTwo),
                testTag = "setting-two-finger-tap",
                menuTestTag = "setting-two-finger-tap-menu",
            )
        }
        RowLine()
        ControlRow("Three-Finger Tap", "Set the action for a short tap with three fingers") {
            RnoteDropdown(
                options = options,
                selected = actionId(settings.threeFingerTap),
                onSelect = { id -> actionById(id)?.let { a -> onSettings { it.copy(threeFingerTap = a) } } },
                anchor = anchorThree,
                windowSize = windowSize,
                label = "Three-Finger Tap",
                modifier = Modifier.width(170.dp).rnoteAnchor(anchorThree),
                testTag = "setting-three-finger-tap",
                menuTestTag = "setting-three-finger-tap-menu",
            )
        }
        RowLine()
        ControlRow("Two-Finger Long Press", "Set the action for resting two fingers on the page") {
            RnoteDropdown(
                options = options.filter { it.id != AppAction.FOCUS_MODE.name && it.id != AppAction.OVERVIEW.name && it.id != AppAction.ZOOM_FIT_WIDTH.name && it.id != AppAction.ADD_PAGE.name },
                selected = actionId(settings.twoFingerLongPress),
                onSelect = { id -> actionById(id)?.let { a -> onSettings { it.copy(twoFingerLongPress = a) } } },
                anchor = anchorLong,
                windowSize = windowSize,
                label = "Two-Finger Long Press",
                modifier = Modifier.width(170.dp).rnoteAnchor(anchorLong),
                testTag = "setting-two-finger-long-press",
                menuTestTag = "setting-two-finger-long-press-menu",
            )
        }
    }
}

// ---- Volume keys ------------------------------------------------------------------

@Composable
private fun VolumeKeysGroup(
    settings: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
    windowSize: IntSize,
) {
    val anchor = rememberRnoteAnchor()
    SettingsGroup("Volume Keys", "settings-volume-keys") {
        ControlRow("Volume Keys", "Volume up undoes, volume down redoes, or step through the pens. Off by default.") {
            RnoteDropdown(
                options = VolumeOptions,
                selected = volumeId(settings.volumeKeys),
                onSelect = { id -> volumeById(id)?.let { v -> onSettings { it.copy(volumeKeys = v) } } },
                anchor = anchor,
                windowSize = windowSize,
                label = "Volume Keys",
                modifier = Modifier.width(170.dp).rnoteAnchor(anchor),
                testTag = "setting-volume-keys",
                menuTestTag = "setting-volume-keys-menu",
            )
        }
    }
}

// ---- Screen -----------------------------------------------------------------------

@Composable
private fun ScreenGroup(
    settings: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
    windowSize: IntSize,
) {
    val anchor = rememberRnoteAnchor()
    SettingsGroup("Screen", "settings-screen") {
        SettingsSwitchRow(
            title = "Keep the Screen On",
            subtitle = "The screen stays on while a note is open",
            checked = settings.keepScreenOn,
            onCheckedChange = { onSettings { s -> s.copy(keepScreenOn = it) } },
            testTag = "setting-keep-screen-on",
        )
        RowLine()
        ControlRow("Orientation Lock", "Set the orientation, or follow the device") {
            RnoteDropdown(
                options = OrientationOptions,
                selected = orientationId(settings.orientation),
                onSelect = { id -> orientationById(id)?.let { o -> onSettings { it.copy(orientation = o) } } },
                anchor = anchor,
                windowSize = windowSize,
                label = "Orientation Lock",
                modifier = Modifier.width(170.dp).rnoteAnchor(anchor),
                testTag = "setting-orientation",
                menuTestTag = "setting-orientation-menu",
            )
        }
    }
}

// ---- Appearance ---------------------------------------------------------------------

@Composable
private fun AppearanceGroup(
    settings: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
    windowSize: IntSize,
) {
    val anchor = rememberRnoteAnchor()
    SettingsGroup("Appearance", "settings-appearance") {
        ControlRow("Color Scheme", "Follow the system, or always light or dark") {
            RnoteDropdown(
                options = ThemeOptions,
                selected = themeId(settings.theme),
                onSelect = { id -> themeById(id)?.let { t -> onSettings { it.copy(theme = t) } } },
                anchor = anchor,
                windowSize = windowSize,
                label = "Color Scheme",
                modifier = Modifier.width(170.dp).rnoteAnchor(anchor),
                testTag = "setting-theme",
                menuTestTag = "setting-theme-menu",
            )
        }
    }
}

// ---- Pen test ---------------------------------------------------------------------

@Composable
private fun PenTestGroup(onCopy: (String) -> Unit) {
    SettingsGroup("Pen Test", "settings-pen-test") {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Draw here with your pen. This shows what the tablet's pen sends: the tool, the pressure, the tilt, the pressed buttons and the number of samples per second. Copy the information to send it with a report.",
                style = RnoteType.rowSubtitle,
                color = LocalRnoteColors.current.textDim,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            PenTestField(onCopy = onCopy)
        }
    }
}
