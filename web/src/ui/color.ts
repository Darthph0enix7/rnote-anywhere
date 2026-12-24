// Colour helpers for the interface. The engine stores colours as r, g, b, a
// each in 0..1 (see editor/background.ts); the <input type="color"> element
// only knows #rrggbb and alpha is kept separately.

import type { Color } from '../editor/background';

export interface Rgba {
  r: number;
  g: number;
  b: number;
  /** 0..255, so that the colour input can be written back without drift. */
  a: number;
}

export function toRgba(c: Color): Rgba {
  const byte = (v: number) => Math.round(Math.min(Math.max(v, 0), 1) * 255);
  return { r: byte(c.r), g: byte(c.g), b: byte(c.b), a: byte(c.a) };
}

export function fromRgba(c: Rgba): Color {
  const round = (v: number) => Math.round((Math.min(Math.max(v, 0), 255) / 255) * 1000) / 1000;
  return {
    r: round(c.r),
    g: round(c.g),
    b: round(c.b),
    a: Math.round((Math.min(Math.max(c.a, 0), 255) / 255) * 1000) / 1000,
  };
}

export function hex(c: Rgba): string {
  const h = (v: number) => Math.round(Math.min(Math.max(v, 0), 255)).toString(16).padStart(2, '0');
  return `#${h(c.r)}${h(c.g)}${h(c.b)}`;
}

export function parseHex(text: string): { r: number; g: number; b: number } | null {
  const m = /^#?([0-9a-f]{6})$/i.exec(text.trim());
  if (!m) return null;
  const n = parseInt(m[1]!, 16);
  return { r: (n >> 16) & 255, g: (n >> 8) & 255, b: n & 255 };
}

export function cssRgb(c: Rgba): string {
  return `rgb(${Math.round(c.r)}, ${Math.round(c.g)}, ${Math.round(c.b)})`;
}

export function cssRgba(c: Rgba): string {
  return `rgba(${Math.round(c.r)}, ${Math.round(c.g)}, ${Math.round(c.b)}, ${(Math.max(0, Math.min(255, c.a)) / 255).toFixed(3)})`;
}

/** Loose match: the engine rounds colour channels to 3 decimals. */
export function sameColor(a: Color, b: Color): boolean {
  return Math.abs(a.r - b.r) < 0.01 && Math.abs(a.g - b.g) < 0.01 && Math.abs(a.b - b.b) < 0.01 && Math.abs(a.a - b.a) < 0.02;
}

export interface Swatch {
  name: string;
  color: Color;
}

/** Nine quick colours: the desktop palette plus two extra inks. */
export const SWATCHES: Swatch[] = [
  { name: 'Black', color: { r: 0, g: 0, b: 0, a: 1 } },
  { name: 'White', color: { r: 1, g: 1, b: 1, a: 1 } },
  { name: 'Transparent', color: { r: 0, g: 0, b: 0, a: 0 } },
  { name: 'Blue', color: { r: 26 / 255, g: 95 / 255, b: 180 / 255, a: 1 } },
  { name: 'Sky blue', color: { r: 98 / 255, g: 160 / 255, b: 234 / 255, a: 1 } },
  { name: 'Green', color: { r: 38 / 255, g: 162 / 255, b: 105 / 255, a: 1 } },
  { name: 'Yellow', color: { r: 244 / 255, g: 193 / 255, b: 17 / 255, a: 1 } },
  { name: 'Orange', color: { r: 229 / 255, g: 96 / 255, b: 0, a: 1 } },
  { name: 'Red', color: { r: 164 / 255, g: 29 / 255, b: 45 / 255, a: 1 } },
  { name: 'Purple', color: { r: 145 / 255, g: 65 / 255, b: 172 / 255, a: 1 } },
];
