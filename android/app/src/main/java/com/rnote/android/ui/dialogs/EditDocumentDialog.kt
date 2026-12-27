package com.rnote.android.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.rnote.android.ui.components.RnoteButton
import com.rnote.android.ui.components.RnoteButtonKind
import com.rnote.android.ui.components.RnoteDialog
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.components.RnoteMenuItemRow
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.settings.RnoteColor
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The part of a document the Android app edits as a dialog: the page format and the look
 * (layout, borders, colours, pattern), after the Page Format and Document groups of
 * `web/src/ui/EditDocument.svelte`. [mode] selects one of the two groups, as the web's
 * settings panel does; [document] is the document configuration as the engine keeps it and
 * [onDocument] gets it back changed.
 *
 * The page format (width, height, dpi) is only applied with Apply and Revert throws the draft
 * away, as on desktop. Everything in the Document group acts at once. Colours open through
 * [picking]: the caller puts the [ColorDialog] over the dialog and feeds the choice back.
 */
enum class EditDocumentMode { PageFormat, Document }

/** The document configuration the dialog shows. The engine stores it as JSON; the Android
 *  app already has a JSON editor (`DocumentConfigEditor` of `ui.settingspage`). This is the
 *  plain data the dialog needs, and [toJson] and [fromJson] convert between them. */
data class DocConfig(
    val width: Double = 1123.0,
    val height: Double = 1587.0,
    val dpi: Double = 96.0,
    val showBorders: Boolean = true,
    val borderColor: RnoteColor = RnoteColor(0.1f, 0.1f, 0.1f, 0.15f),
    val showOriginIndicator: Boolean = true,
    val layout: String = "infinite",
    val backgroundColor: RnoteColor = RnoteColor.White,
    val pattern: String = "dots",
    val patternColor: RnoteColor = RnoteColor(0.1f, 0.1f, 0.1f, 0.55f),
    val patternSize: List<Double> = listOf(32.0, 32.0),
    val patternWidth: Double = 1.0,
) {
    val orientation: String get() = if (width <= height) "portrait" else "landscape"
}

/** The formats the format list offers (`web/src/ui/pages.ts`). */
val FormatPresets: List<Pair<String, String?>> = listOf(
    "a6" to "A6", "a5" to "A5", "a4" to "A4", "a3" to "A3", "a2" to "A2",
    "us_letter" to "US Letter", "us_legal" to "US Legal", "custom" to "Custom size",
)

private val FormatPresetMm: Map<String, Pair<Double, Double>> = mapOf(
    "a6" to (105.0 to 148.0), "a5" to (148.0 to 210.0), "a4" to (210.0 to 297.0),
    "a3" to (297.0 to 420.0), "a2" to (420.0 to 594.0),
    "us_letter" to (215.9 to 279.4), "us_legal" to (215.9 to 355.6),
)

/** The preset a size belongs to, allowing a pixel of rounding either way (`pages.ts`). */
fun detectFormatPreset(width: Double, height: Double, dpi: Double): String {
    if (!width.isFinite() || !height.isFinite() || !dpi.isFinite() || dpi <= 0) return "custom"
    val short = minOf(width, height)
    val long = maxOf(width, height)
    for ((id, mm) in FormatPresetMm) {
        val a = mm.first / 25.4 * dpi
        val b = mm.second / 25.4 * dpi
        if (abs(short - a) <= 1.5 && abs(long - b) <= 1.5) return id
    }
    return "custom"
}

/** The pixel size of a preset at [dpi], in whole pixels, rotated by [portrait]. */
fun presetPixels(id: String, portrait: Boolean, dpi: Double): Pair<Double, Double> {
    val mm = FormatPresetMm[id] ?: return 1123.0 to 1587.0
    val w = (mm.first / 25.4 * dpi).roundToInt().toDouble()
    val h = (mm.second / 25.4 * dpi).roundToInt().toDouble()
    return if (portrait) w to h else h to w
}

/** Invert the brightness of the page, pattern and border colours (`EditDocument.svelte:invertColors`). */
fun DocConfig.inverted(): DocConfig {
    fun inv(c: RnoteColor) = RnoteColor(1f - c.r, 1f - c.g, 1f - c.b, c.a)
    var next = copy(backgroundColor = inv(backgroundColor), patternColor = inv(patternColor), borderColor = inv(borderColor))
    if (next.backgroundColor.a == 0f && next.borderColor.a == 0f) next = next.copy(backgroundColor = RnoteColor.White)
    return next
}

/**
 * The Document Settings dialog: [EditDocumentMode.PageFormat] shows the format (format
 * list, orientation, width, height, dpi, Apply and Revert); [EditDocumentMode.Document]
 * shows the layout, borders, colours, pattern, origin indicator and Invert. The test tags
 * are the web's (`format-select`, `orientation-portrait`, `format-width`, `format-dpi`,
 * `format-apply`, `layout-select`, `show-borders`, `border-color`, `bg-color`,
 * `pattern-select`, `pattern-color`, `pattern-size-w`, `pattern-height`, `pattern-width`,
 * `show-origin`, `invert-colors`, and the two groups' `…-group`).
 *
 * [onPickColor] is called with the target whose swatch was pressed ("border", "page" or
 * "pattern"); the caller opens the [ColorDialog] over this dialog and calls [onDocument] with
 * the chosen colour, or passes [colorPicker] content to compose over it.
 */
@Composable
fun EditDocumentDialog(
    visible: Boolean,
    mode: EditDocumentMode,
    document: DocConfig?,
    onDocument: (DocConfig) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onPickColor: (String) -> Unit = {},
    colorPicker: (@Composable (onSelect: (RnoteColor) -> Unit, onCancel: () -> Unit) -> Unit)? = null,
) {
    val hasDoc = document != null
    val colors = LocalRnoteColors.current

    // The format draft: applied with Apply, thrown away by Revert.
    var widthPx by remember(document?.width, document?.height, document?.dpi) { mutableStateOf(document?.width ?: 1123.0) }
    var heightPx by remember(document?.width, document?.height, document?.dpi) { mutableStateOf(document?.height ?: 1587.0) }
    var dpi by remember(document?.width, document?.height, document?.dpi) { mutableStateOf(document?.dpi ?: 96.0) }
    var presetId by remember(document?.width, document?.height, document?.dpi) {
        mutableStateOf(if (document != null) detectFormatPreset(document.width, document.height, document.dpi) else "custom")
    }
    val portrait = widthPx <= heightPx

    // The colour being picked: "border", "page" or "pattern".
    var picking by remember { mutableStateOf<String?>(null) }

    RnoteDialog(
        visible = visible,
        onDismiss = onClose,
        title = if (mode == EditDocumentMode.PageFormat) "Page Format" else "Document Settings",
        closeLabel = "Close",
        actions = {
            RnoteButton(text = "Close", onClick = onClose, kind = RnoteButtonKind.Pill, testTag = "edit-document-close")
        },
        modifier = modifier,
        testTag = if (mode == EditDocumentMode.PageFormat) "page-format-group" else "document-group",
    ) {
        if (document == null) {
            MutedText(text = "This note is not ready yet.")
            return@RnoteDialog
        }
        if (mode == EditDocumentMode.PageFormat) {
            DialogGroup(
                title = "Page Format",
            ) {
                DialogRow(
                    title = "Format",
                    subtitle = "Choose a format",
                    first = true,
                    control = {
                        Choice(
                            options = FormatPresets.map { it.first },
                            labels = FormatPresets.associate { it.first to (it.second ?: it.first) },
                            selected = presetId,
                            onSelect = { id ->
                                presetId = id
                                val mm = FormatPresetMm[id]
                                if (mm != null) {
                                    val w = (mm.first / 25.4 * dpi).toDouble()
                                    val h = (mm.second / 25.4 * dpi).toDouble()
                                    widthPx = if (portrait) w else h
                                    heightPx = if (portrait) h else w
                                }
                            },
                            enabled = hasDoc,
                            label = "Format",
                            testTag = "format-select",
                        )
                    },
                )
                DialogRow(
                    title = "Orientation",
                    subtitle = "Set the format orientation",
                    control = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RnoteButton(
                                text = "Portrait",
                                onClick = { if (!portrait) { val w = widthPx; widthPx = heightPx; heightPx = w } },
                                kind = if (portrait) RnoteButtonKind.Suggested else RnoteButtonKind.Pill,
                                enabled = hasDoc,
                                testTag = "orientation-portrait",
                            )
                            RnoteButton(
                                text = "Landscape",
                                onClick = { if (portrait) { val w = widthPx; widthPx = heightPx; heightPx = w } },
                                kind = if (!portrait) RnoteButtonKind.Suggested else RnoteButtonKind.Pill,
                                enabled = hasDoc,
                                testTag = "orientation-landscape",
                            )
                        }
                    },
                )
                DialogRow(
                    title = "Width",
                    subtitle = "Set the format width",
                    enabled = hasDoc && presetId == "custom",
                    control = {
                        NumberEntry(
                            value = widthPx,
                            onValue = { widthPx = it; presetId = detectFormatPreset(widthPx, heightPx, dpi) },
                            min = 1.0,
                            max = 30000.0,
                            digits = 0,
                            enabled = hasDoc && presetId == "custom",
                            label = "Width",
                            testTag = "format-width",
                        )
                    },
                )
                DialogRow(
                    title = "Height",
                    subtitle = "Set the format height",
                    enabled = hasDoc && presetId == "custom",
                    control = {
                        NumberEntry(
                            value = heightPx,
                            onValue = { heightPx = it; presetId = detectFormatPreset(widthPx, heightPx, dpi) },
                            min = 1.0,
                            max = 30000.0,
                            digits = 0,
                            enabled = hasDoc && presetId == "custom",
                            label = "Height",
                            testTag = "format-height",
                        )
                    },
                )
                DialogRow(
                    title = "Dpi",
                    subtitle = "Set the Dpi (dots per inch). Defaults to 96.",
                    enabled = hasDoc,
                    control = {
                        NumberEntry(
                            value = dpi,
                            onValue = { dpi = it.roundToInt().toDouble().coerceIn(1.0, 5000.0); presetId = detectFormatPreset(widthPx, heightPx, dpi) },
                            min = 1.0,
                            max = 5000.0,
                            digits = 0,
                            enabled = hasDoc,
                            label = "Dpi",
                            testTag = "format-dpi",
                        )
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RnoteButton(
                        text = "Revert",
                        onClick = {
                            widthPx = document.width
                            heightPx = document.height
                            dpi = document.dpi
                            presetId = "custom"
                        },
                        kind = RnoteButtonKind.Pill,
                        enabled = hasDoc,
                        testTag = "format-revert",
                    )
                    RnoteButton(
                        text = "Apply",
                        onClick = {
                            onDocument(
                                document.copy(
                                    width = widthPx,
                                    height = heightPx,
                                    dpi = dpi,
                                ),
                            )
                        },
                        kind = RnoteButtonKind.Suggested,
                        enabled = hasDoc,
                        testTag = "format-apply",
                    )
                }
            }
        } else {
            val pattern = document.pattern
            val widthEnabled = pattern == "grid" || pattern == "dots"
            val heightEnabled = pattern != "none"
            val thicknessEnabled = pattern != "none"
            DialogGroup(title = "Document") {
                DialogRow(
                    title = "Document Layout",
                    subtitle = "Set the document layout",
                    first = true,
                    control = {
                        Choice(
                            options = listOf("fixed_size", "continuous_vertical", "semi_infinite", "infinite"),
                            labels = mapOf(
                                "fixed_size" to "Fixed Size",
                                "continuous_vertical" to "Continuous Vertical",
                                "semi_infinite" to "Semi Infinite",
                                "infinite" to "Infinite",
                            ),
                            selected = document.layout,
                            onSelect = { onDocument(document.copy(layout = it)) },
                            enabled = hasDoc,
                            label = "Document Layout",
                            testTag = "layout-select",
                        )
                    },
                )
                DialogRow(
                    title = "Show Format Borders",
                    subtitle = "Set whether the format borders are shown",
                    enabled = hasDoc,
                    control = {
                        RowSwitch(
                            checked = document.showBorders,
                            onCheckedChange = { onDocument(document.copy(showBorders = it)) },
                            enabled = hasDoc,
                            testTag = "show-borders",
                        )
                    },
                )
                DialogRow(
                    title = "Format Border Color",
                    subtitle = "Set the format border color",
                    enabled = hasDoc && document.showBorders,
                    control = {
                        ColorSwatch(
                            color = document.borderColor,
                            description = "Format Border Color",
                            enabled = hasDoc && document.showBorders,
                            testTag = "border-color",
                            onClick = { onPickColor("border"); picking = "border" },
                        )
                    },
                )
                DialogRow(
                    title = "Color",
                    subtitle = "Set the background color",
                    control = {
                        ColorSwatch(
                            color = document.backgroundColor,
                            description = "Background Color",
                            enabled = hasDoc,
                            testTag = "bg-color",
                            onClick = { onPickColor("page"); picking = "page" },
                        )
                    },
                )
                DialogRow(
                    title = "Pattern",
                    subtitle = "Choose a background pattern",
                    control = {
                        Choice(
                            options = listOf("none", "lines", "grid", "dots", "isometric_grid", "isometric_dots"),
                            labels = mapOf(
                                "none" to "None", "lines" to "Lines", "grid" to "Grid", "dots" to "Dots",
                                "isometric_grid" to "Isometric Grid", "isometric_dots" to "Isometric Dots",
                            ),
                            selected = pattern,
                            onSelect = { onDocument(document.copy(pattern = it)) },
                            enabled = hasDoc,
                            label = "Pattern",
                            testTag = "pattern-select",
                        )
                    },
                )
                DialogRow(
                    title = "Pattern Color",
                    subtitle = "Set the background pattern color",
                    control = {
                        ColorSwatch(
                            color = document.patternColor,
                            description = "Pattern Color",
                            enabled = hasDoc,
                            testTag = "pattern-color",
                            onClick = { onPickColor("pattern"); picking = "pattern" },
                        )
                    },
                )
                DialogRow(
                    title = "Pattern Width",
                    subtitle = "Set the background pattern width",
                    enabled = hasDoc && widthEnabled,
                    control = {
                        NumberEntry(
                            value = document.patternSize.getOrElse(0) { 32.0 },
                            onValue = { onDocument(document.copy(patternSize = listOf(it.coerceIn(1.0, 128.0), document.patternSize.getOrElse(1) { 32.0 }))) },
                            min = 1.0, max = 128.0, digits = 0,
                            enabled = hasDoc && widthEnabled,
                            label = "Pattern Width",
                            testTag = "pattern-size-w",
                        )
                    },
                )
                DialogRow(
                    title = "Pattern Height",
                    subtitle = "Set the background pattern height",
                    enabled = hasDoc && heightEnabled,
                    control = {
                        NumberEntry(
                            value = document.patternSize.getOrElse(1) { 32.0 },
                            onValue = { onDocument(document.copy(patternSize = listOf(document.patternSize.getOrElse(0) { 32.0 }, it.coerceIn(1.0, 128.0)))) },
                            min = 1.0, max = 128.0, digits = 0,
                            enabled = hasDoc && heightEnabled,
                            label = "Pattern Height",
                            testTag = "pattern-height",
                        )
                    },
                )
                DialogRow(
                    title = "Pattern Thickness",
                    subtitle = "Set the thickness of the pattern lines and dots",
                    enabled = hasDoc && thicknessEnabled,
                    control = {
                        NumberEntry(
                            value = document.patternWidth,
                            onValue = { onDocument(document.copy(patternWidth = it.coerceIn(0.25, 4.0))) },
                            min = 0.25, max = 4.0, digits = 2,
                            enabled = hasDoc && thicknessEnabled,
                            label = "Pattern Thickness",
                            testTag = "pattern-width",
                        )
                    },
                )
                DialogRow(
                    title = "Show Origin Indicator",
                    subtitle = "Set whether the document origin indicator is shown",
                    enabled = hasDoc,
                    control = {
                        RowSwitch(
                            checked = document.showOriginIndicator,
                            onCheckedChange = { onDocument(document.copy(showOriginIndicator = it)) },
                            enabled = hasDoc,
                            testTag = "show-origin",
                        )
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "Invert Color Brightness", style = RnoteType.rowTitle, color = colors.text)
                        Text(text = "Invert the brightness of the background and pattern colors", style = RnoteType.rowSubtitle, color = colors.textDim)
                    }
                    RnoteButton(
                        text = "Invert",
                        onClick = { onDocument(document.inverted()) },
                        kind = RnoteButtonKind.Pill,
                        enabled = hasDoc,
                        testTag = "invert-colors",
                    )
                }
            }
        }
    }

    // The colour dialog opens over this dialog and feeds the picked colour back.
    val target = picking
    if (target != null && document != null && colorPicker != null) {
        colorPicker(
            { color ->
                picking = null
                onDocument(
                    when (target) {
                        "border" -> document.copy(borderColor = color)
                        "page" -> document.copy(backgroundColor = color.copy(a = 1f))
                        else -> document.copy(patternColor = color)
                    },
                )
            },
            { picking = null },
        )
    }
}

@Composable
private fun NumberEntry(
    value: Double,
    onValue: (Double) -> Unit,
    min: Double,
    max: Double,
    digits: Int,
    enabled: Boolean,
    label: String,
    testTag: String,
) {
    val shown = formatNumber(value, digits)
    var text by remember(shown) { mutableStateOf(shown) }
    SmallField(
        value = text,
        onValueChange = { next ->
            text = next.filter { it.isDigit() || it == '.' }
            text.toDoubleOrNull()?.let { onValue(it.coerceIn(min, max)) }
        },
        onCommit = {
            val n = text.trim().toDoubleOrNull()
            if (n == null) text = shown else {
                val v = n.coerceIn(min, max)
                onValue(v)
                text = formatNumber(v, digits)
            }
        },
        enabled = enabled,
        contentDescription = label,
        testTag = testTag,
        width = 88,
    )
}

private fun formatNumber(v: Double, digits: Int): String {
    val p = Math.pow(10.0, digits.toDouble())
    val r = Math.round(v * p) / p
    return if (digits == 0) r.toLong().toString() else r.toString()
}

@Composable
private fun ColorSwatch(
    color: RnoteColor,
    description: String,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(shape)
            .background(color.copy(a = 1f).toCompose())
            .border(1.dp, colors.swatchBorder, shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .border(2.dp, colors.swatchInner, shape)
                .then(if (!enabled) Modifier.background(Color.Transparent) else Modifier),
        )
    }
}

/** A dropdown of a group row, the list in a dialog of its own with a check at the chosen item. */
@Composable
private fun Choice(
    options: List<String>,
    labels: Map<String, String>,
    selected: String,
    onSelect: (String) -> Unit,
    enabled: Boolean,
    label: String,
    testTag: String,
) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(8.dp)
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .height(RnoteDimens.tap)
            .widthIn(min = 120.dp, max = 200.dp)
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, if (expanded) colors.accent else colors.border, shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                role = Role.DropdownList,
                onClick = { expanded = true },
            )
            .semantics { contentDescription = "$label: ${labels[selected] ?: selected}" }
            .testTag(testTag)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = labels[selected] ?: selected,
            style = RnoteType.input,
            color = colors.text,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        RnoteIcon(name = "chevronDown", size = 16.dp, tint = colors.text)
    }
    if (expanded) {
        Dialog(onDismissRequest = { expanded = false }) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(RnoteDimens.radiusPopover))
                    .background(colors.popoverBg)
                    .border(1.dp, colors.borderSoft, RoundedCornerShape(RnoteDimens.radiusPopover))
                    .padding(6.dp),
            ) {
                options.forEach { id ->
                    RnoteMenuItemRow(
                        label = labels[id] ?: id,
                        onClick = {
                            expanded = false
                            onSelect(id)
                        },
                        checked = id == selected,
                        testTag = "$testTag-$id",
                    )
                }
            }
        }
    }
}

