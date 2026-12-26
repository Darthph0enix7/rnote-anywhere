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

/** How many custom colours the chooser keeps, newest first, as GTK's colour dialog does. */
export const CUSTOM_COLORS_MAX = 8;
export const CUSTOM_COLORS_KEY = 'rnote.customcolors';

/** The custom colours the browser remembers between sessions: newest first, at most eight. */
export function loadCustomColors(): Color[] {
  const stored = readJson<unknown>(CUSTOM_COLORS_KEY);
  if (!Array.isArray(stored)) return [];
  const colors = stored.filter((c): c is Color => isColor(c)).map((c) => cloneColor(c));
  return colors.slice(0, CUSTOM_COLORS_MAX);
}

export function saveCustomColors(colors: Color[]): void {
  writeJson(CUSTOM_COLORS_KEY, colors.slice(0, CUSTOM_COLORS_MAX).map((c) => cloneColor(c)));
}

/** Add a colour to the custom colours, newest first, at most eight. */
export function addCustomColor(colors: Color[], color: Color): Color[] {
  const t = toRgba255(color);
  const next = [cloneColor(color), ...colors.filter((c) => !sameRgba255(c, t))];
  return next.slice(0, CUSTOM_COLORS_MAX);
}

/** Add a colour that is not there yet at the end, oldest first, at most eight. */
export function addCustomColorExact(colors: Color[], color: Color): Color[] {
  const t = toRgba255(color);
  if (colors.some((c) => sameRgba255(c, t))) return colors;
  return [...colors, cloneColor(color)].slice(-CUSTOM_COLORS_MAX);
}

function toRgba255(c: Color): string {
  const f = (v: number) => Math.round(Math.min(1, Math.max(0, v)) * 255);
  return `${f(c.r)},${f(c.g)},${f(c.b)},${f(c.a)}`;
}

function sameRgba255(a: Color, b: string): boolean {
  return toRgba255(a) === b;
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
