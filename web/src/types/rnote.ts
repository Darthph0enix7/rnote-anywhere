// Rnote deserialized type definitions.
// These types mirror the JSON schema documented in ../../docs/schema-reference.md
// Every field name and structure MUST match exactly what the Rust engine serializes.

// -- Color --

export interface Color {
  r: number;
  g: number;
  b: number;
  a: number;
}

// -- Transform --
// Serialized as flat 3x3 affine matrix in row-major order:
// [m11, m12, m13, m21, m22, m23, m31, m32, m33]
// Translation: [1, 0, 0, 0, 1, 0, tx, ty, 1]

export interface Transform {
  affine: [number, number, number, number, number, number, number, number, number];
}

// -- Element (pen input point) --

export interface Element {
  pos: [number, number];
  pressure: number;
}

// -- Segment (pen path segment) --

export type Segment =
  | { lineto: { end: Element } }
  | { quadbezto: { cp: [number, number]; end: Element } }
  | { cubbezto: { cp1: [number, number]; cp2: [number, number]; end: Element } };

// -- PenPath --

export interface PenPath {
  start: Element;
  segments: Segment[];
}

// -- Shapes --

export interface Line {
  start: [number, number];
  end: [number, number];
}

export interface Arrow {
  start: [number, number];
  tip: [number, number];
}

export interface Rectangle {
  cuboid: { half_extents: [number, number] };
  transform: Transform;
}

export interface Grid {
  cell_half_extents: [number, number];
  rows: number;
  cols: number;
  col_sign?: 1 | -1;
  row_sign?: 1 | -1;
  transform: Transform;
}

export interface Ellipse {
  radii: [number, number];
  transform: Transform;
}

export interface QuadraticBezier {
  start: [number, number];
  cp: [number, number];
  end: [number, number];
}

export interface CubicBezier {
  start: [number, number];
  cp1: [number, number];
  cp2: [number, number];
  end: [number, number];
}

export interface Polyline {
  path: [number, number][];
}

export interface Polygon {
  path: [number, number][];
}

export type Shape =
  | { line: Line }
  | { arrow: Arrow }
  | { rect: Rectangle }
  | { grid: Grid }
  | { ellipse: Ellipse }
  | { quadbez: QuadraticBezier }
  | { cubbez: CubicBezier }
  | { polyline: Polyline }
  | { polygon: Polygon };

// -- Enums --

export type PressureCurve = 'const' | 'linear' | 'sqrt' | 'cbrt' | 'pow2' | 'pow3';
export type LineStyle = 'solid' | 'dotted' | 'dashed_narrow' | 'dashed_equidistant' | 'dashed_wide';
export type LineCap = 'straight' | 'rounded';
export type FillStyle = 'solid' | 'hachure' | 'zig_zag' | 'zig_zag_line' | 'crosshatch' | 'dots' | 'dashed';
export type TexturedDotsDistribution = 'Uniform' | 'Normal' | 'Exponential' | 'ReverseExponential';
export type FontStyle = 'regular' | 'italic';
export type TextAlignment = 'start' | 'center' | 'end' | 'fill';

export type PatternStyle = 'none' | 'lines' | 'grid' | 'dots' | 'isometric_grid' | 'isometric_dots';
export type Layout = 'fixed_size' | 'continuous_vertical' | 'semi_infinite' | 'infinite';
export type Orientation = 'portrait' | 'landscape';
export type StrokeLayer = { user_layer: number } | 'highlighter' | 'image' | 'document';

// -- Background --

export interface Background {
  color: Color;
  pattern: PatternStyle;
  pattern_size: [number, number];
  pattern_color: Color;
  /**
   * Web-port extension (not in the Rust schema): multiplier for pattern line
   * thickness and dot size. Default 1.0 = exact original look. Absent in
   * files saved by the Rust app → treated as 1.0.
   */
  pattern_width?: number;
}