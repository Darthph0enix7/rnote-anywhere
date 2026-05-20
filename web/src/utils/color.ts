import type { Color } from '@/types/rnote';

export function colorToRgba(c: Color): string {
  const r = Math.round(c.r * 255);
  const g = Math.round(c.g * 255);
  const b = Math.round(c.b * 255);
  const a = Math.round(c.a * 1000) / 1000;
  return `rgba(${r},${g},${b},${a})`;
}

export function colorToHex(c: Color): string {
  const toHex = (v: number) => Math.round(v * 255).toString(16).padStart(2, '0');
  return `#${toHex(c.r)}${toHex(c.g)}${toHex(c.b)}`;
}

const COLOR_DEFAULTS: Record<string, Color> = {
  BLACK: { r: 0, g: 0, b: 0, a: 1 },
  WHITE: { r: 1, g: 1, b: 1, a: 1 },
  TRANSPARENT: { r: 0, g: 0, b: 0, a: 0 },
  BORDER_DEFAULT: { r: 0.871, g: 0.867, b: 0.855, a: 1 },
  DOT_DEFAULT: { r: 0.8, g: 0.9, b: 1, a: 1 },
};

export { COLOR_DEFAULTS };