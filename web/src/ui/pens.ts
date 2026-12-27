// Limits, labels and helpers for the pen settings, taken from desktop Rnote
// (crates/rnote-ui/data/ui/penssidebar/*.ui, crates/rnote-engine/src/pens).
import type { BrushStyle, PressureCurve, ShapeBuilder } from '../editor/config';

export const BRUSH_STYLES: { id: BrushStyle; label: string; hint: string }[] = [
  { id: 'marker', label: 'Marker', hint: 'Mark underneath other strokes' },
  { id: 'solid', label: 'Solid', hint: 'Draw solid color strokes' },
  { id: 'textured', label: 'Textured', hint: 'Draw textured strokes' },
];

export const PRESSURE_CURVES: { id: PressureCurve; label: string; hint: string }[] = [
  { id: 'const', label: 'Constant', hint: 'Same width whatever the pressure' },
  { id: 'linear', label: 'Linear', hint: 'Width follows the pressure' },
  { id: 'sqrt', label: 'Square root', hint: 'Easier to reach full width' },
  { id: 'cbrt', label: 'Cube root', hint: 'Reaches full width very early' },
  { id: 'pow2', label: 'Squared', hint: 'Needs more pressure to be wide' },
  { id: 'pow3', label: 'Cubed', hint: 'Needs much more pressure to be wide' },
];

export const PATH_MODELS: { id: 'simple' | 'curved' | 'modeled'; label: string; hint: string }[] = [
  { id: 'simple', label: 'Simple', hint: 'Produces line segments from the raw input.' },
  { id: 'curved', label: 'Curved', hint: 'Produces smooth, curved segments.' },
  { id: 'modeled', label: 'Modeled', hint: 'Produces a modeled path with physics based algorithms.' },
];

export interface ShapeGroup {
  title: string;
  items: { id: ShapeBuilder; label: string }[];
}

export const SHAPE_GROUPS: ShapeGroup[] = [
  {
    title: 'Miscellaneous',
    items: [
      { id: 'line', label: 'Line' },
      { id: 'arrow', label: 'Arrow' },
      { id: 'rectangle', label: 'Rectangle' },
      { id: 'grid', label: 'Grid' },
    ],
  },
  {
    title: 'Coordinate Systems',
    items: [
      { id: 'coord_system_2d', label: '2D coordinate system' },
      { id: 'coord_system_3d', label: '3D coordinate system' },
      { id: 'quadrant_coord_system_2d', label: '2D single quadrant coordinate system' },
    ],
  },
  {
    title: 'Ellipses',
    items: [
      { id: 'ellipse', label: 'Ellipse' },
      { id: 'foci_ellipse', label: 'Ellipse with foci' },
    ],
  },
  {
    title: 'Curves & Paths',
    items: [
      { id: 'quadbez', label: 'Quadratic bezier curve' },
      { id: 'cubbez', label: 'Cubic bezier curve' },
      { id: 'polyline', label: 'Polyline' },
      { id: 'polygon', label: 'Polygon' },
    ],
  },
];

export const ALL_SHAPES: { id: ShapeBuilder; label: string }[] = SHAPE_GROUPS.flatMap((g) => g.items);

export function shapeLabel(id: string): string {
  return ALL_SHAPES.find((s) => s.id === id)?.label ?? id;
}

/** Line caps of the engine (ink-compose/src/style/smooth: LineCap). */
export const LINE_CAPS: { id: string; label: string }[] = [
  { id: 'straight', label: 'Straight' },
  { id: 'rounded', label: 'Round' },
];

/** Line styles of the engine (ink-compose/src/style/smooth: LineStyle serde names). */
export const LINE_STYLES: { id: string; label: string }[] = [
  { id: 'solid', label: 'Solid' },
  { id: 'dotted', label: 'Dotted' },
  { id: 'dashed_narrow', label: 'Dashed (narrow)' },
  { id: 'dashed_equidistant', label: 'Dashed (equidistant)' },
  { id: 'dashed_wide', label: 'Dashed (wide)' },
];

/** Fill styles of the rough shaper (ink-compose/src/style/rough/roughoptions.rs: FillStyle serde names). */
export const ROUGH_FILLS: { id: string; label: string }[] = [
  { id: 'solid', label: 'Solid' },
  { id: 'hachure', label: 'Hachure' },
  { id: 'zig_zag', label: 'Zig-Zag' },
  { id: 'zig_zag_line', label: 'Zig-Zag Line' },
  { id: 'crosshatch', label: 'Crosshatch' },
  { id: 'dots', label: 'Dots' },
  { id: 'dashed', label: 'Dashed' },
];

/** The constraint ratios of the engine (ink-compose/src/constraints.rs: ConstraintRatio). The ids are the serde names. */
export const CONSTRAINT_RATIOS: { id: string; label: string }[] = [
  { id: 'one_to_one', label: '1:1' },
  { id: 'three_to_two', label: '3:2' },
  { id: 'golden', label: 'Golden Ratio (1:1.618)' },
];

export const TEXT_ALIGNMENTS: { id: 'start' | 'center' | 'end' | 'fill'; label: string; icon: string }[] = [
  { id: 'start', label: 'Align Left', icon: 'text-align-start' },
  { id: 'center', label: 'Align Center', icon: 'text-align-center' },
  { id: 'end', label: 'Align Right', icon: 'text-align-end' },
  { id: 'fill', label: 'Fill', icon: 'text-align-fill' },
];

export const SELECTOR_STYLES: { id: 'polygon' | 'rectangle' | 'single' | 'intersectingpath'; label: string; icon: string }[] = [
  { id: 'polygon', label: 'Select With a Polygon', icon: 'pen-selector-polygon' },
  { id: 'rectangle', label: 'Select With a Rectangle', icon: 'pen-selector-rectangle' },
  { id: 'single', label: 'Select One by One', icon: 'pen-selector-single' },
  { id: 'intersectingpath', label: 'Select Intersecting Path', icon: 'pen-selector-intersectingpath' },
];

export const TOOL_STYLES: { id: 'verticalspace' | 'offsetcamera' | 'zoom' | 'laser'; label: string; icon: string }[] = [
  { id: 'verticalspace', label: 'Insert Vertical Space', icon: 'pen-tools-verticalspacetool' },
  { id: 'offsetcamera', label: 'Move View', icon: 'pen-tools-offsetcameratool' },
  { id: 'zoom', label: 'Zoom In/Out', icon: 'pen-tools-zoomtool' },
  { id: 'laser', label: 'Laser', icon: 'pen-tools-laser' },
];

export const ERASER_STYLES: { id: 'trash_colliding_strokes' | 'split_colliding_strokes'; label: string; hint: string; icon: string }[] = [
  { id: 'trash_colliding_strokes', label: 'Trash Strokes', hint: 'A stroke is removed as soon as the eraser touches it.', icon: 'pen-eraser-trash-colliding-strokes' },
  { id: 'split_colliding_strokes', label: 'Split Strokes', hint: 'The eraser cuts through a stroke and keeps both parts.', icon: 'pen-eraser-split-colliding-strokes' },
];

export const STROKE_WIDTH_MIN = 0.1;
export const STROKE_WIDTH_MAX = 500;
export const ERASER_WIDTH_MIN = 1;
export const ERASER_WIDTH_MAX = 500;
/** In the order and with the names of desktop. */
export const DOTS_DISTRIBUTIONS = [
  { id: 'Uniform', label: 'Uniform' },
  { id: 'Normal', label: 'Normal' },
  { id: 'Exponential', label: 'Exponential' },
  { id: 'ReverseExponential', label: 'Reverse Exponential' },
] as const;
export const DENSITY_MIN = 0.1;
export const DENSITY_MAX = 100;
export const FONT_SIZE_MIN = 1;
export const FONT_SIZE_MAX = 512;
export const HIGHLIGHT_OPACITY_MIN = 0;
export const HIGHLIGHT_OPACITY_MAX = 100;
export const HACHURE_ANGLE_MIN = -180;
export const HACHURE_ANGLE_MAX = 180;

export const WIDTH_PRESETS_DEFAULT = [2, 6, 12];
export const ERASER_PRESETS_DEFAULT = [4, 9, 24];

export function clampNumber(value: number, min: number, max: number): number {
  if (!Number.isFinite(value)) return min;
  return Math.min(max, Math.max(min, value));
}

/** Angles are radians in the configuration and in files, and degrees on screen. */
export function toRadians(degrees: number): number {
  return (degrees * Math.PI) / 180;
}

export function toDegrees(radians: number): number {
  return (radians * 180) / Math.PI;
}

export function roundTo(value: number, digits: number): number {
  const f = Math.pow(10, digits);
  return Math.round(value * f) / f;
}

/** Parse a number typed by the user; returns null when it is not a number. */
export function parseNumber(text: string): number | null {
  const t = text.trim().replace(',', '.');
  if (!/^-?\d*(\.\d+)?$/.test(t) || t === '' || t === '-' || t === '.') return null;
  const n = Number(t);
  return Number.isFinite(n) ? n : null;
}

export function formatNumber(value: number, digits = 1): string {
  return String(roundTo(value, digits));
}
