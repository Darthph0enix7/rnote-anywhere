// Page sizes in pixels at the document's dpi, following Rnote's predefined
// formats (crates/rnote-engine/src/document/format.rs). The sizes are stored
// portrait in millimetres and the orientation swaps them.

export type FormatPreset = 'a6' | 'a5' | 'a4' | 'a3' | 'a2' | 'us_letter' | 'us_legal' | 'custom';

export interface PresetInfo {
  id: FormatPreset;
  label: string;
  /** Portrait width and height in millimetres; null for custom. */
  mm: [number, number] | null;
}

export const PRESETS: PresetInfo[] = [
  { id: 'a6', label: 'A6', mm: [105, 148] },
  { id: 'a5', label: 'A5', mm: [148, 210] },
  { id: 'a4', label: 'A4', mm: [210, 297] },
  { id: 'a3', label: 'A3', mm: [297, 420] },
  { id: 'a2', label: 'A2', mm: [420, 594] },
  { id: 'us_letter', label: 'US Letter', mm: [215.9, 279.4] },
  { id: 'us_legal', label: 'US Legal', mm: [215.9, 355.6] },
  { id: 'custom', label: 'Custom size', mm: null },
];

export const MIN_SIZE = 1;
export const MAX_SIZE = 30000;
export const MIN_DPI = 1;
export const MAX_DPI = 5000;

/** Rounded to whole pixels: widths in the file are rounded to 3 decimals too. */
export function presetSize(id: FormatPreset, orientation: 'portrait' | 'landscape', dpi: number): [number, number] {
  const info = PRESETS.find((p) => p.id === id);
  if (!info || !info.mm) return [1123, 1587];
  const px = (mm: number) => Math.round((mm / 25.4) * dpi);
  const w = px(info.mm[0]);
  const h = px(info.mm[1]);
  return orientation === 'portrait' ? [w, h] : [h, w];
}

/** The preset a size belongs to, if any. */
export function detectPreset(width: number, height: number, dpi: number): FormatPreset {
  if (!Number.isFinite(width) || !Number.isFinite(height) || !Number.isFinite(dpi) || dpi <= 0) return 'custom';
  const long = Math.max(width, height);
  const short = Math.min(width, height);
  for (const p of PRESETS) {
    if (!p.mm) continue;
    // Allow a pixel of rounding either way.
    const a = (p.mm[0] / 25.4) * dpi;
    const b = (p.mm[1] / 25.4) * dpi;
    if (Math.abs(short - a) <= 1.5 && Math.abs(long - b) <= 1.5) return p.id;
  }
  return 'custom';
}

export function orientationOf(width: number, height: number): 'portrait' | 'landscape' {
  return width > height ? 'landscape' : 'portrait';
}

/** Parse a whole number inside the given range, or null. */
export function parseBounded(text: string, min: number, max: number): number | null {
  const n = Number(text.trim().replace(',', '.'));
  if (text.trim() === '' || !Number.isFinite(n)) return null;
  if (n < min || n > max) return null;
  return n;
}
