import { createStore } from 'zustand/vanilla';
import type { Color, PressureCurve, StrokeLayer, TexturedDotsDistribution, LineCap } from '@/types/rnote';

export type BrushStyleKind = 'marker' | 'solid' | 'textured';
export type BuilderType = 'simple' | 'curved' | 'modeled';

export interface BrushConfig {
  brushStyle: BrushStyleKind;
  builderType: BuilderType;

  // Pressure input
  pressureEnabled: boolean;
  pressureMin: number;
  pressureMax: number;
  pressureSensitivity: number;

  // Marker options (wraps SmoothOptions with Const pressure, 12px default)
  markerWidth: number;
  markerColor: Color;
  markerPressureCurve: PressureCurve;
  markerLineCap: LineCap;

  // Solid options (standard SmoothOptions: 2px default, Linear)
  solidWidth: number;
  solidColor: Color;
  solidPressureCurve: PressureCurve;
  solidLineCap: LineCap;

  // Textured options
  texturedWidth: number;
  texturedColor: Color;
  texturedDensity: number;
  texturedDistribution: TexturedDotsDistribution;
  texturedPressureCurve: PressureCurve;
  texturedLineCap: LineCap;
  texturedSeed: number | null;
  /** Prototype renderer selector (web-only, A/B testing the new look) */
  texturedPrototype: 'dryrake' | 'charcoal' | 'roughbristle' | 'sumirake' | 'hull' | 'sprite' | 'bristles' | 'drybrush' | 'chalk' | 'rake';
}

export const WIDTH_MIN = 0.1;
export const WIDTH_MAX = 500;
export const DENSITY_MIN = 0.1;
export const DENSITY_MAX = 100;

function createBrushStore() {
  return createStore<BrushConfig>(() => ({
    brushStyle: 'solid',
    builderType: 'modeled',

    markerWidth: 12,
    markerColor: { r: 0, g: 0, b: 0, a: 0.5 },
    markerPressureCurve: 'const',
    markerLineCap: 'rounded',

    solidWidth: 2,
    solidColor: { r: 0, g: 0, b: 0, a: 1 },
    solidPressureCurve: 'const',
    solidLineCap: 'rounded',

    texturedWidth: 6,
    texturedColor: { r: 0, g: 0, b: 0, a: 1 },
    texturedDensity: 5,
    texturedDistribution: 'Normal',
    texturedPressureCurve: 'linear',
    texturedLineCap: 'rounded',
    texturedPrototype: 'roughbristle',
    pressureEnabled: false,
    pressureMin: 0.2,
    pressureMax: 1.0,
    pressureSensitivity: 1.0,
    texturedSeed: null,
  }));
}

export const brushStore = createBrushStore();

export function currentWidth(c: BrushConfig): number {
  switch (c.brushStyle) {
    case 'marker': return c.markerWidth;
    case 'solid': return c.solidWidth;
    default: return c.texturedWidth;
  }
}

export function currentColor(c: BrushConfig): Color {
  switch (c.brushStyle) {
    case 'marker': return c.markerColor;
    case 'solid': return c.solidColor;
    default: return c.texturedColor;
  }
}

export function currentPressureCurve(c: BrushConfig): PressureCurve {
  switch (c.brushStyle) {
    case 'marker': return c.markerPressureCurve;
    case 'solid': return c.solidPressureCurve;
    default: return c.texturedPressureCurve;
  }
}

export function currentLineCap(c: BrushConfig): LineCap {
  switch (c.brushStyle) {
    case 'marker': return c.markerLineCap;
    case 'solid': return c.solidLineCap;
    default: return c.texturedLineCap;
  }
}

export function currentLayer(c: BrushConfig): StrokeLayer {
  return c.brushStyle === 'marker' ? 'highlighter' : { user_layer: 0 };
}
