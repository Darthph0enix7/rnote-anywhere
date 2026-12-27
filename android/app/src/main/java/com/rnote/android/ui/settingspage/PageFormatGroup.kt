package com.rnote.android.ui.settingspage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType
import com.rnote.android.ui.components.RnoteDropdown
import com.rnote.android.ui.components.RnoteOption
import com.rnote.android.ui.components.RnoteSegmented
import com.rnote.android.ui.components.SegmentOption
import com.rnote.android.ui.components.rememberRnoteAnchor
import com.rnote.android.ui.components.rnoteAnchor
import com.rnote.android.ui.theme.LocalRnoteColors

/**
 * The Page Format group, after `EditDocument.svelte` with `mode="page"`. Changes are kept in a
 * draft until Apply, and Revert throws them away, as on desktop. [document] is the document of
 * the open note.
 */
@Composable
internal fun PageFormatGroup(
    document: DocumentConfigEditor,
    windowSize: IntSize,
    onDocument: (DocumentConfigEditor) -> Unit,
    onSavePreset: () -> Unit,
    onRestorePreset: () -> Unit,
    canRestore: Boolean,
    modifier: Modifier = Modifier,
    hasDoc: Boolean = true,
) {
    val colors = LocalRnoteColors.current
    // The format of the note, when it changed from outside (another note, undo, a restore)
    val noteKey = document.width to document.height to document.dpi
    var widthPx by remember(noteKey) { mutableStateOf(document.width) }
    var heightPx by remember(noteKey) { mutableStateOf(document.height) }
    var dpi by remember(noteKey) { mutableStateOf(document.dpi) }
    var presetId by remember(noteKey) { mutableStateOf(detectFormatPreset(document.width, document.height, document.dpi)) }
    var unitW by remember { mutableStateOf(MeasureUnit.PX) }
    var unitH by remember { mutableStateOf(MeasureUnit.PX) }
    val portrait = isPortrait(widthPx, heightPx)
    // A typed number in Width, Height or Dpi is taken by Apply and thrown away by Revert
    val pendingW = remember { PendingCommit() }
    val pendingH = remember { PendingCommit() }
    val pendingDpi = remember { PendingCommit() }

    fun updatePreset() {
        presetId = detectFormatPreset(widthPx, heightPx, dpi)
    }
    fun choosePreset(id: String) {
        presetId = id
        val info = FormatPresets.firstOrNull { it.id == id } ?: return
        val mm = info.mm ?: return
        // Presets are set in millimetres, as desktop does: the pixels keep the exact size
        val w = mm[0] / MeasureUnit.MM_IN_INCH * dpi
        val h = mm[1] / MeasureUnit.MM_IN_INCH * dpi
        widthPx = if (portrait) w else h
        heightPx = if (portrait) h else w
        unitW = MeasureUnit.MM
        unitH = MeasureUnit.MM
    }
    fun setOrientation(portraitNext: Boolean) {
        if (portrait == portraitNext) return
        val w = widthPx
        widthPx = heightPx
        heightPx = w
    }
    /** The same length in pixels of [to] dpi, in the unit the field shows. */
    fun sameLength(px: Double, unit: MeasureUnit, from: Double, to: Double): Double {
        if (from <= 0 || to <= 0 || from == to) return px
        val shown = MeasureUnit.convert(px, MeasureUnit.PX, from, unit, from)
        return roundPx(MeasureUnit.convert(shown, unit, to, MeasureUnit.PX, to))
    }
    /** Another dpi keeps the length shown: a page of 210 mm stays 210 mm at the new dpi. */
    fun setDpi(next: Double) {
        val d = next.coerceIn(MIN_DPI, MAX_DPI)
        if (d != dpi) {
            widthPx = sameLength(widthPx, unitW, dpi, d)
            heightPx = sameLength(heightPx, unitH, dpi, d)
        }
        dpi = d
        updatePreset()
    }
    val anchor = rememberRnoteAnchor()
    val formatWidth = rememberDropdownWidth(FormatPresets.map { RnoteOption(it.id, it.label) }, RnoteType.input)
    SettingsGroup(
        title = "Page Format",
        testTag = "page-format-group",
        modifier = modifier,
        actions = {
            GroupIconButton("save", "Save as Preset", onSavePreset, enabled = hasDoc, testTag = "format-save-preset")
            GroupIconButton("restore", "Restore From Preset", onRestorePreset, enabled = hasDoc && canRestore, testTag = "format-restore-preset")
        },
    ) {
        ControlRow("Format", "Choose a format", enabled = hasDoc) {
            RnoteDropdown(
                options = FormatPresets.map { RnoteOption(it.id, it.label) },
                selected = presetId,
                onSelect = ::choosePreset,
                anchor = anchor,
                windowSize = windowSize,
                label = "Format",
                enabled = hasDoc,
                modifier = Modifier.width(formatWidth).rnoteAnchor(anchor),
                testTag = "format-select",
                menuTestTag = "format-select-menu",
            )
        }
        RowLine()
        ControlRow("Orientation", "Set the format orientation", enabled = hasDoc) {
            RnoteSegmented(
                options = listOf(SegmentOption("portrait", "Portrait"), SegmentOption("landscape", "Landscape")),
                selected = if (portrait) setOf("portrait") else setOf("landscape"),
                onSelect = { setOrientation(it == "portrait") },
                modifier = Modifier.width(168.dp),
                pill = false,
                activeColor = colors.text.copy(alpha = 0.30f),
                enabled = hasDoc,
                testTagPrefix = "orientation",
            )
        }
        RowLine()
        ControlRow("Width", "Set the format width", enabled = hasDoc) {
            UnitEntry(
                valuePx = widthPx, dpi = dpi, minPx = MIN_FORMAT_SIZE, maxPx = MAX_FORMAT_SIZE,
                label = "Width", unit = unitW, onUnit = { unitW = it },
                onChangePx = {
                    widthPx = roundPx(it)
                    updatePreset()
                },
                enabled = hasDoc && presetId == "custom",
                testTag = "format-width",
                windowSize = windowSize,
                pending = pendingW,
                followDpi = false,
            )
        }
        RowLine()
        ControlRow("Height", "Set the format height", enabled = hasDoc) {
            UnitEntry(
                valuePx = heightPx, dpi = dpi, minPx = MIN_FORMAT_SIZE, maxPx = MAX_FORMAT_SIZE,
                label = "Height", unit = unitH, onUnit = { unitH = it },
                onChangePx = {
                    heightPx = roundPx(it)
                    updatePreset()
                },
                enabled = hasDoc && presetId == "custom",
                testTag = "format-height",
                windowSize = windowSize,
                pending = pendingH,
                followDpi = false,
            )
        }
        RowLine()
        ControlRow("Dpi", "Set the Dpi (dots per inch). Defaults to 96.", enabled = hasDoc) {
            SpinRow(
                value = dpi, min = MIN_DPI, max = MAX_DPI, step = 1.0, digits = 0,
                label = "Dpi",
                onChange = { setDpi(it) },
                enabled = hasDoc,
                testTag = "format-dpi",
                pending = pendingDpi,
            )
        }
        RowLine()
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SettingsPill("Revert", {
                widthPx = document.width
                heightPx = document.height
                dpi = document.dpi
                // Desktop reverts the format choice to Custom; the size stays that of the note
                presetId = "custom"
                pendingW.clear()
                pendingH.clear()
                pendingDpi.clear()
            }, enabled = hasDoc, testTag = "format-revert")
            SettingsPill("Apply", {
                pendingW.now()
                pendingH.now()
                pendingDpi.now()
                onDocument(DocumentConfigEditor(document.json).withFormatSize(roundPx(widthPx), roundPx(heightPx), dpi))
            }, enabled = hasDoc, suggested = true, testTag = "format-apply")
        }
    }
}

/**
 * The Document group, after `EditDocument.svelte` with `mode="document"`. Everything here
 * changes the open note as soon as it is chosen, as on desktop.
 */
@Composable
internal fun DocumentGroup(
    document: DocumentConfigEditor,
    windowSize: IntSize,
    onDocument: (DocumentConfigEditor) -> Unit,
    onPicking: (ColorTarget) -> Unit,
    onSavePreset: () -> Unit,
    onRestorePreset: () -> Unit,
    canRestore: Boolean,
    modifier: Modifier = Modifier,
    hasDoc: Boolean = true,
) {
    val colors = LocalRnoteColors.current
    val pattern = document.pattern
    var patternUnitW by remember { mutableStateOf(MeasureUnit.PX) }
    var patternUnitH by remember { mutableStateOf(MeasureUnit.PX) }
    val anchorLayout = rememberRnoteAnchor()
    val anchorPattern = rememberRnoteAnchor()
    val layoutWidth = rememberDropdownWidth(LayoutOptions.map { RnoteOption(it.first, it.second) }, RnoteType.input)
    val patternWidth = rememberDropdownWidth(PatternOptions.map { RnoteOption(it.first, it.second) }, RnoteType.input)
    val dpi = document.dpi
    SettingsGroup(
        title = "Document",
        testTag = "document-group",
        modifier = modifier,
        actions = {
            GroupIconButton("save", "Save as Preset", onSavePreset, enabled = hasDoc, testTag = "doc-save-preset")
            GroupIconButton("restore", "Restore From Preset", onRestorePreset, enabled = hasDoc && canRestore, testTag = "doc-restore-preset")
        },
    ) {
        ControlRow("Document Layout", "Set the document layout", enabled = hasDoc) {
            RnoteDropdown(
                options = LayoutOptions.map { RnoteOption(it.first, it.second) },
                selected = document.layout,
                onSelect = { onDocument(document.withLayout(it)) },
                anchor = anchorLayout,
                windowSize = windowSize,
                label = "Document Layout",
                enabled = hasDoc,
                modifier = Modifier.width(layoutWidth).rnoteAnchor(anchorLayout),
                testTag = "layout-select",
                menuTestTag = "layout-select-menu",
            )
        }
        RowLine()
        SettingsSwitchRow(
            title = "Show Format Borders",
            subtitle = "Set whether the format borders are shown",
            checked = document.showBorders,
            onCheckedChange = { onDocument(document.withShowBorders(it)) },
            enabled = hasDoc,
            testTag = "show-borders",
        )
        RowLine()
        ControlRow("Format Border Color", "Set the format border color", enabled = hasDoc && document.showBorders) {
            ColorSwatchButton(
                color = document.borderColor,
                onClick = { onPicking(ColorTarget.BORDER) },
                contentDescription = "Format Border Color",
                enabled = hasDoc && document.showBorders,
                testTag = "border-color",
            )
        }
        RowLine()
        ControlRow("Color", "Set the background color", enabled = hasDoc) {
            ColorSwatchButton(
                color = document.backgroundColor,
                onClick = { onPicking(ColorTarget.PAGE) },
                contentDescription = "Background Color",
                enabled = hasDoc,
                testTag = "bg-color",
            )
        }
        RowLine()
        ControlRow("Pattern", "Choose a background pattern", enabled = hasDoc) {
            RnoteDropdown(
                options = PatternOptions.map { RnoteOption(it.first, it.second) },
                selected = pattern,
                onSelect = { onDocument(document.withPattern(it)) },
                anchor = anchorPattern,
                windowSize = windowSize,
                label = "Pattern",
                enabled = hasDoc,
                modifier = Modifier.width(patternWidth).rnoteAnchor(anchorPattern),
                testTag = "pattern-select",
                menuTestTag = "pattern-select-menu",
            )
        }
        RowLine()
        ControlRow("Pattern Color", "Set the background pattern color", enabled = hasDoc) {
            ColorSwatchButton(
                color = document.patternColor,
                onClick = { onPicking(ColorTarget.PATTERN) },
                contentDescription = "Pattern Color",
                enabled = hasDoc,
                testTag = "pattern-color",
            )
        }
        RowLine()
        ControlRow("Pattern Width", "Set the background pattern width", enabled = hasDoc && patternHasWidth(pattern)) {
            UnitEntry(
                valuePx = document.patternSize[0], dpi = dpi, minPx = 1.0, maxPx = 128.0,
                label = "Pattern Width", unit = patternUnitW, onUnit = { patternUnitW = it },
                onChangePx = { onDocument(document.withPatternSize(0, clampPatternSize(it))) },
                enabled = hasDoc && patternHasWidth(pattern),
                testTag = "pattern-size-w",
                windowSize = windowSize,
            )
        }
        RowLine()
        ControlRow("Pattern Height", "Set the background pattern height", enabled = hasDoc && patternHasHeight(pattern)) {
            UnitEntry(
                valuePx = document.patternSize[1], dpi = dpi, minPx = 1.0, maxPx = 128.0,
                label = "Pattern Height", unit = patternUnitH, onUnit = { patternUnitH = it },
                onChangePx = { onDocument(document.withPatternSize(1, clampPatternSize(it))) },
                enabled = hasDoc && patternHasHeight(pattern),
                testTag = "pattern-height",
                windowSize = windowSize,
            )
        }
        RowLine()
        ControlRow("Pattern Thickness", "Set the thickness of the pattern lines and dots", enabled = hasDoc && patternHasThickness(pattern)) {
            SpinRow(
                value = document.patternWidth, min = 0.25, max = 4.0, step = 0.25, digits = 2,
                label = "Pattern Thickness",
                onChange = { onDocument(document.withPatternWidth(clampPatternWidth(it))) },
                enabled = hasDoc && patternHasThickness(pattern),
                testTag = "pattern-width",
            )
        }
        RowLine()
        SettingsSwitchRow(
            title = "Show Origin Indicator",
            subtitle = "Set whether the document origin indicator is shown",
            checked = document.showOriginIndicator,
            onCheckedChange = { onDocument(document.withShowOriginIndicator(it)) },
            enabled = hasDoc,
            testTag = "show-origin",
        )
        RowLine()
        ControlRow("Invert Color Brightness", "Invert the brightness of the background and pattern colors", enabled = hasDoc) {
            SettingsPill("Invert", { onDocument(document.inverted()) }, enabled = hasDoc, testTag = "invert-colors")
        }
    }
}
