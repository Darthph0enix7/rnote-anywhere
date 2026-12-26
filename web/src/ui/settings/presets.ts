// The page format preset and the document look preset of the settings page: saved from the
// current note, restored into it, and used for new notes, as desktop Rnote does with its
// document-config-preset (crates/rnote-ui/src/settingspanel/mod.rs, appwindow/mod.rs).
import type { Color, DocumentConfig, Layout, Pattern } from '../../editor/background';

/** The part of the page format a preset keeps: width, height and dpi. */
export interface FormatPresetData {
  width: number;
  height: number;
  dpi: number;
}

/** The document look a preset keeps (what Save as Preset of the Document group stores). */
export interface DocumentPresetData {
  layout: Layout;
  background: {
    color: Color;
    pattern: Pattern;
    pattern_size: [number, number];
    pattern_color: Color;
    pattern_width?: number;
  };
  format: {
    border_color: Color;
    show_borders: boolean;
    show_origin_indicator: boolean;
  };
}

const copy = <T>(value: T): T => JSON.parse(JSON.stringify(value)) as T;

export function formatPresetOf(doc: DocumentConfig): FormatPresetData {
  return { width: doc.format.width, height: doc.format.height, dpi: doc.format.dpi };
}

export function documentPresetOf(doc: DocumentConfig): DocumentPresetData {
  return copy({
    layout: doc.layout,
    background: {
      color: doc.background.color,
      pattern: doc.background.pattern,
      pattern_size: doc.background.pattern_size,
      pattern_color: doc.background.pattern_color,
      pattern_width: doc.background.pattern_width ?? 1,
    },
    format: {
      border_color: doc.format.border_color,
      show_borders: doc.format.show_borders,
      show_origin_indicator: doc.format.show_origin_indicator,
    },
  });
}

/** Changes a document to the look of the preset. The page format is left alone. */
export function applyDocumentPreset(doc: DocumentConfig, preset: DocumentPresetData): void {
  doc.layout = preset.layout;
  doc.background.color = { ...preset.background.color };
  doc.background.pattern = preset.background.pattern;
  doc.background.pattern_size = [preset.background.pattern_size[0], preset.background.pattern_size[1]];
  doc.background.pattern_color = { ...preset.background.pattern_color };
  if (typeof preset.background.pattern_width === 'number') doc.background.pattern_width = preset.background.pattern_width;
  doc.format.border_color = { ...preset.format.border_color };
  doc.format.show_borders = preset.format.show_borders;
  doc.format.show_origin_indicator = preset.format.show_origin_indicator;
}

/** Changes the page format of a document to width, height and dpi. */
export function applyFormatPreset(doc: DocumentConfig, preset: FormatPresetData): void {
  doc.format.width = preset.width;
  doc.format.height = preset.height;
  doc.format.dpi = preset.dpi;
  doc.format.orientation = preset.width > preset.height ? 'landscape' : 'portrait';
}

/** Whether the stored value really looks like a format preset. */
export function isFormatPreset(value: unknown): value is FormatPresetData {
  if (!value || typeof value !== 'object') return false;
  const v = value as Record<string, unknown>;
  return typeof v['width'] === 'number' && typeof v['height'] === 'number' && typeof v['dpi'] === 'number' &&
    Number.isFinite(v['width']) && Number.isFinite(v['height']) && Number.isFinite(v['dpi']) &&
    v['width'] > 0 && v['height'] > 0 && v['dpi'] > 0;
}

/** Whether a stored document preset can be used. */
export function isDocumentPreset(value: unknown): value is DocumentPresetData {
  if (!value || typeof value !== 'object') return false;
  const v = value as Record<string, unknown>;
  const bg = v['background'] as Record<string, unknown> | undefined;
  const format = v['format'] as Record<string, unknown> | undefined;
  return typeof v['layout'] === 'string' && !!bg && typeof bg === 'object' && Array.isArray(bg['pattern_size']) &&
    bg['pattern_size'].length === 2 && !!format && typeof format === 'object' &&
    typeof format['show_borders'] === 'boolean' && typeof format['show_origin_indicator'] === 'boolean';
}

/**
 * The document a new note starts with: the defaults of the engine, changed by the document look
 * preset and the page format preset when there are any.
 */
export function newDocumentConfig(
  base: DocumentConfig,
  presets: { formatPreset: FormatPresetData | null; documentPreset: unknown },
): DocumentConfig {
  const doc = copy(base);
  if (isDocumentPreset(presets.documentPreset)) applyDocumentPreset(doc, presets.documentPreset);
  if (isFormatPreset(presets.formatPreset)) applyFormatPreset(doc, presets.formatPreset);
  return doc;
}
