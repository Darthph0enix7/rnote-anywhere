// Palette, colours and colour names shared by the colour bar and the tools.
import type { Color } from '../editor/background';

export interface Rgba { r: number; g: number; b: number; a: number }

/** A named colour of the nine colour palette: black, white, transparent, blue 1, blue 5, green 5, yellow 4, orange 4, red 5. */
export interface NamedColor {
  name: string;
  color: Color;
}

function solid(r: number, g: number, b: number): Color {
  return { r, g, b, a: 1 };
}

/** The nine default colours of desktop Rnote (crates/rnote-ui/src/colorpicker/mod.rs default_color). */
export const PALETTE_DEFAULTS: NamedColor[] = [
  { name: 'Black', color: solid(0, 0, 0) },
  { name: 'White', color: solid(1, 1, 1) },
  { name: 'Transparent', color: { r: 0, g: 0, b: 0, a: 0 } },
  { name: 'Blue', color: solid(0.597, 0.753, 0.941) },
  { name: 'Dark blue', color: solid(0.101, 0.371, 0.703) },
  { name: 'Green', color: solid(0.148, 0.632, 0.41) },
  { name: 'Yellow', color: solid(0.957, 0.757, 0.066) },
  { name: 'Orange', color: solid(0.898, 0.378, 0) },
  { name: 'Red', color: solid(0.644, 0.113, 0.175) },
];

/** Stroke and fill colour defaults of the desktop color picker: GNOME_DARKS[4] and GNOME_BLUES[1] (colorpicker/mod.rs). */
export const STROKE_COLOR_DEFAULT: Color = { r: 0, g: 0, b: 0, a: 1 };
export const FILL_COLOR_DEFAULT: Color = { r: 0x62 / 255, g: 0xa0 / 255, b: 0xea / 255, a: 1 };

export function cloneColor(c: Color): Color {
  return { r: c.r, g: c.g, b: c.b, a: c.a };
}

export function isColor(c: unknown): c is Color {
  if (!c || typeof c !== 'object') return false;
  const v = c as Record<string, unknown>;
  return ['r', 'g', 'b', 'a'].every((k) => typeof v[k] === 'number' && Number.isFinite(v[k] as number));
}

function to255(v: number): number {
  return Math.round(Math.min(1, Math.max(0, v)) * 255);
}

/** Plain RGBA with 0..255 channels, for the browser colour input. */
export function toRgba(c: Color): Rgba {
  return { r: to255(c.r), g: to255(c.g), b: to255(c.b), a: to255(c.a) };
}

export function fromRgba(v: Rgba): Color {
  return { r: v.r / 255, g: v.g / 255, b: v.b / 255, a: v.a / 255 };
}

export function toHex(c: Color): string {
  const v = toRgba(c);
  const h = (n: number) => n.toString(16).padStart(2, '0');
  return `#${h(v.r)}${h(v.g)}${h(v.b)}`;
}

export function parseHex(text: string): { r: number; g: number; b: number } | null {
  const m = /^#?([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i.exec(text.trim());
  if (!m) return null;
  return { r: parseInt(m[1]!, 16) / 255, g: parseInt(m[2]!, 16) / 255, b: parseInt(m[3]!, 16) / 255 };
}

export function cssRgba(c: Color): string {
  const v = toRgba(c);
  return `rgba(${v.r}, ${v.g}, ${v.b}, ${Math.round(c.a * 100) / 100})`;
}

export function solidHex(c: Color): string {
  return toHex({ ...c, a: 1 });
}

export function alphaPercent(c: Color): number {
  return Math.round(Math.min(1, Math.max(0, c.a)) * 100);
}

export function alpha255(percent: number): number {
  return Math.round((Math.min(100, Math.max(0, percent)) / 100) * 255);
}

export function sameColor(a: Color | null | undefined, b: Color | null | undefined): boolean {
  if (!a || !b) return a === b;
  const x = toRgba(a);
  const y = toRgba(b);
  return x.r === y.r && x.g === y.g && x.b === y.b && Math.abs(x.a - y.a) <= 1;
}

/** The style of a colour pad: a checkerboard shows under partial alpha. */
export function swatchStyle(c: Color): string {
  return `--swatch: ${cssRgba(c)};`;
}

/** A readable name for a colour, with its transparency. */
export function colorName(c: Color): string {
  const a = alphaPercent(c);
  if (a === 0) return 'Transparent';
  const v = toRgba(c);
  const max = Math.max(v.r, v.g, v.b);
  const min = Math.min(v.r, v.g, v.b);
  let hue = 0;
  let sat = 0;
  const val = max / 255;
  const chroma = max - min;
  if (chroma > 0) {
    sat = chroma / max;
    if (max === v.r) hue = ((v.g - v.b) / chroma) % 6;
    else if (max === v.g) hue = (v.b - v.r) / chroma + 2;
    else hue = (v.r - v.g) / chroma + 4;
    hue *= 60;
    if (hue < 0) hue += 360;
  }
  let base: string;
  if (sat < 0.12) {
    if (val > 0.92) base = 'White';
    else if (val < 0.08) base = 'Black';
    else if (val < 0.3) base = 'Dark grey';
    else if (val < 0.7) base = 'Grey';
    else base = 'Light grey';
  } else if (val < 0.3) {
    base = `Dark ${hueName(hue)}`;
  } else if (val > 0.8 && sat < 0.5) {
    base = `Light ${hueName(hue)}`;
  } else {
    base = hueName(hue);
  }
  base = base.charAt(0).toUpperCase() + base.slice(1);
  return a < 100 ? `${base}, ${a}% opaque` : base;
}

function hueName(hue: number): string {
  if (hue < 15 || hue >= 345) return 'red';
  if (hue < 45) return 'orange';
  if (hue < 70) return 'yellow';
  if (hue < 160) return 'green';
  if (hue < 195) return 'teal';
  if (hue < 255) return 'blue';
  if (hue < 290) return 'purple';
  return 'pink';
}
