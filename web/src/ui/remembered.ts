// What the desktop remembers between sessions for the interface: the palette,
// the pen slot widths and the preference switches. Kept in the browser so a
// reload keeps the colours and the tool settings of the last visit.
import { KEYS, readJson, writeJson } from './storage';
import { PALETTE_DEFAULTS, STROKE_COLOR_DEFAULT, FILL_COLOR_DEFAULT, cloneColor, isColor } from './palette';
import { ERASER_PRESETS_DEFAULT, WIDTH_PRESETS_DEFAULT } from './pens';
import type { Color } from '../editor/background';
import type { EngineConfig } from '../editor/config';

export interface PaletteState {
  colors: { name: string; color: Color }[];
  stroke: Color;
  fill: Color;
  active: 'stroke' | 'fill';
}

export interface PenSlots {
  brush: number[];
  shaper: number[];
  eraser: number[];
}

export function loadPalette(): PaletteState {
  const defaults = PALETTE_DEFAULTS.map((c) => ({ name: c.name, color: cloneColor(c.color) }));
  const stored = readJson<{ colors?: unknown; stroke?: unknown; fill?: unknown; active?: unknown }>(KEYS.palette);
  let colors = defaults;
  if (stored && Array.isArray(stored.colors) && stored.colors.length === 9) {
    const given = stored.colors.map((c: unknown) => (c && typeof c === 'object' ? (c as { color?: unknown }).color : undefined));
    if (given.every((c: unknown) => isColor(c))) {
      colors = defaults.map((d, i) => ({ name: d.name, color: cloneColor(given[i] as Color) }));
    }
  }
  return {
    colors,
    stroke: stored && isColor(stored.stroke) ? cloneColor(stored.stroke) : cloneColor(STROKE_COLOR_DEFAULT),
    fill: stored && isColor(stored.fill) ? cloneColor(stored.fill) : cloneColor(FILL_COLOR_DEFAULT),
    active: stored && stored.active === 'fill' ? 'fill' : 'stroke',
  };
}

export function savePalette(palette: PaletteState): void {
  writeJson(KEYS.palette, palette);
}

export function loadSlots(): PenSlots {
  const stored = readJson<Partial<PenSlots>>(KEYS.slots);
  const pick = (value: unknown, fallback: number[]) =>
    Array.isArray(value) && value.length === 3 && value.every((v) => typeof v === 'number' && Number.isFinite(v) && v > 0)
      ? value.map((v) => Math.round(v * 10) / 10)
      : [...fallback];
  return {
    brush: pick(stored?.brush, WIDTH_PRESETS_DEFAULT),
    shaper: pick(stored?.shaper, WIDTH_PRESETS_DEFAULT),
    eraser: pick(stored?.eraser, ERASER_PRESETS_DEFAULT),
  };
}

export function saveSlots(slots: PenSlots): void {
  writeJson(KEYS.slots, slots);
}

/** The pen configuration the desktop keeps in its settings file. */
export function loadPens(): EngineConfig | null {
  const stored = readJson<EngineConfig>(KEYS.pens);
  return stored && typeof stored === 'object' ? stored : null;
}

export function savePens(config: EngineConfig): void {
  writeJson(KEYS.pens, config);
}
