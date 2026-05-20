// Stroke type definitions.
// See ../../docs/schema-reference.md for the full JSON schema.

import type {
  Color, Transform, PenPath, Shape, PressureCurve,
  LineStyle, LineCap, FillStyle, TexturedDotsDistribution,
  FontStyle, TextAlignment, Rectangle,
} from './rnote';

// -- Style variants --

export interface SmoothOptions {
  stroke_width: number;
  stroke_color: Color | null;
  fill_color: Color | null;
  pressure_curve: PressureCurve;
  line_style: LineStyle;
  line_cap: LineCap;
}

export interface RoughOptions {
  stroke_color: Color | null;
  stroke_width: number;
  fill_color: Color | null;
  fill_style: FillStyle;
  hachure_angle: number;
  seed: number | null;
}

export interface TexturedOptions {
  seed: number | null;
  stroke_width: number;
  stroke_color: Color | null;
  density: number;
  distribution: TexturedDotsDistribution;
  pressure_curve: PressureCurve;
}

export type Style =
  | { smooth: SmoothOptions }
  | { rough: RoughOptions }
  | { textured: TexturedOptions };

// -- Stroke variants --

export interface BrushStroke {
  path: PenPath;
  style: Style;
}

export interface ShapeStroke {
  shape: Shape;
  style: Style;
}

// -- Text attributes --

export type TextAttribute =
  | { font_family: string }
  | { font_size: number }
  | { font_weight: number }
  | { text_color: Color }
  | { font_style: FontStyle }
  | { underline: boolean }
  | { strikethrough: boolean };

export interface RangedTextAttribute {
  range: { start: number; end: number };
  attribute: TextAttribute;
}

export interface TextStyle {
  font_family: string;
  font_size: number;
  font_weight: number;
  font_style: FontStyle;
  color: Color;
  max_width: number | null;
  alignment: TextAlignment;
  ranged_text_attributes: RangedTextAttribute[];
}

export interface TextStroke {
  text: string;
  transform: Transform;
  text_style: TextStyle;
}

export interface VectorImage {
  svg_data: string;
  intrinsic_size: [number, number];
  rectangle: Rectangle;
}

export type ImageMemoryFormat = 'R8g8b8a8Premultiplied';

export interface Image {
  data: string; // base64-encoded RGBA premultiplied pixel data
  rectangle: Rectangle;
  pixel_width: number;
  pixel_height: number;
  memory_format: ImageMemoryFormat;
}

export interface BitmapImage {
  image: Image;
  rectangle: Rectangle;
}

// -- Stroke union type --

export type Stroke =
  | { brushstroke: BrushStroke }
  | { shapestroke: ShapeStroke }
  | { textstroke: TextStroke }
  | { vectorimage: VectorImage }
  | { bitmapimage: BitmapImage };