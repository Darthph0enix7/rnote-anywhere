import { createStore } from 'zustand/vanilla';
import type { Color, LineStyle, LineCap, FillStyle } from '@/types/rnote';

export type ShaperStyle = 'smooth' | 'rough';
export type ShapeBuilderType =
  | 'line'
  | 'arrow'
  | 'rectangle'
  | 'ellipse'
  | 'quadbez'
  | 'cubbez'
  | 'polyline'
  | 'polygon'
  | 'grid'
  | 'coordsystem2d'
  | 'coordsystem3d'
  | 'quadrantcoordsystem2d'
  | 'fociellipse';

export interface ShaperConfig {
  builderType: ShapeBuilderType;
  style: ShaperStyle;

  // Smooth options
  smoothStrokeWidth: number;
  smoothStrokeColor: Color;
  smoothFillColor: Color;
  smoothLineStyle: LineStyle;
  smoothLineCap: LineCap;

  // Rough options
  roughStrokeWidth: number;
  roughStrokeColor: Color;
  roughFillColor: Color;
  roughFillStyle: FillStyle;
  roughHachureAngle: number;

  // Constraints
  constraintsEnabled: boolean;
  constraintOneToOne: boolean;
  constraintThreeToTwo: boolean;
  constraintGolden: boolean;
}

export const WIDTH_MIN = 0.1;
export const WIDTH_MAX = 500;

const BUILDER_LABELS: Record<ShapeBuilderType, string> = {
  line: 'Line',
  arrow: 'Arrow',
  rectangle: 'Rectangle',
  ellipse: 'Ellipse',
  quadbez: 'Quad Bezier',
  cubbez: 'Cubic Bezier',
  polyline: 'Polyline',
  polygon: 'Polygon',
  grid: 'Grid',
  coordsystem2d: 'Coord System 2D',
  coordsystem3d: 'Coord System 3D',
  quadrantcoordsystem2d: 'Quadrant Coord 2D',
  fociellipse: 'Foci Ellipse',
};

export function builderLabel(b: ShapeBuilderType): string {
  return BUILDER_LABELS[b] ?? b;
}

function createShaperStore() {
  return createStore<ShaperConfig>(() => ({
    builderType: 'line',
    style: 'smooth',

    smoothStrokeWidth: 2,
    smoothStrokeColor: { r: 0, g: 0, b: 0, a: 1 },
    smoothFillColor: { r: 1, g: 1, b: 1, a: 0 },
    smoothLineStyle: 'solid',
    smoothLineCap: 'straight',

    roughStrokeWidth: 2.4,
    roughStrokeColor: { r: 0, g: 0, b: 0, a: 1 },
    roughFillColor: { r: 1, g: 1, b: 1, a: 0 },
    roughFillStyle: 'hachure',
    roughHachureAngle: -41,

    constraintsEnabled: false,
    constraintOneToOne: true,
    constraintThreeToTwo: false,
    constraintGolden: false,
  }));
}

export const shaperStore = createShaperStore();
