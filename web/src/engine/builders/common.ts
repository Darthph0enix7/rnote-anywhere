import type { Segment, PenPath } from '@/types/rnote';

export type { Segment };

export interface Element {
  pos: [number, number];
  pressure: number;
}

export function lerp(a: number, b: number, t: number): number {
  return a + (b - a) * t;
}

export function applyPressureCurve(width: number, pressure: number, curve: string): number {
  switch (curve) {
    case 'const': return width;
    case 'linear': return width * pressure;
    case 'sqrt': return width * Math.sqrt(pressure);
    case 'cbrt': return width * Math.cbrt(pressure);
    case 'pow2': return width * pressure * pressure;
    case 'pow3': return width * pressure * pressure * pressure;
    default: return width * pressure;
  }
}

export function makeElement(x: number, y: number, pressure: number): Element {
  return { pos: [x, y], pressure };
}

export interface BuilderResult {
  segments: Segment[];
  finished: boolean;
}

export interface PathBuilder {
  start(element: Element): void;
  addElement(element: Element, isUp: boolean): BuilderResult;
  cancel(): void;
  /** Returns the full in-progress path (start + segments) for live preview. */
  getPreviewPath(): PenPath | null;
}
