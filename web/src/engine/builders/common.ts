import type { Segment } from '@/types/rnote';
import type { Element } from '@/types/rnote';

export type { Segment };
export type { Element };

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
}
