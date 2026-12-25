// Settings of the engine. The names are those of desktop Rnote's settings file.
// Fields that are not listed here must be kept as they are when writing settings back.

import type { Color } from './background';

export type PenStyle = 'brush' | 'shaper' | 'typewriter' | 'eraser' | 'selector' | 'tools';
export type BrushStyle = 'marker' | 'solid' | 'textured';
export type PressureCurve = 'const' | 'linear' | 'sqrt' | 'cbrt' | 'pow2' | 'pow3';

export interface StrokeOptions {
  stroke_width: number;
  stroke_color: Color | null;
  pressure_curve: PressureCurve;
}

/** Where the dots of the textured brush lie across the stroke. */
export type DotsDistribution = 'Uniform' | 'Normal' | 'Exponential' | 'ReverseExponential';

export interface BrushConfig {
  builder_type: 'simple' | 'curved' | 'modeled';
  style: BrushStyle;
  marker_options: StrokeOptions;
  solid_options: StrokeOptions;
  textured_options: StrokeOptions & { density: number; distribution: DotsDistribution };
  /** Look of the textured brush. Density and distribution only affect dots, the texture of desktop Rnote. */
  texture: 'bristles' | 'dots';
}

export type ShapeBuilder =
  | 'arrow' | 'line' | 'rectangle' | 'grid' | 'coord_system_2d' | 'coord_system_3d'
  | 'quadrant_coord_system_2d' | 'ellipse' | 'foci_ellipse' | 'quadbez' | 'cubbez' | 'polyline' | 'polygon';

export interface ShaperConfig {
  builder_type: string;
  style: 'smooth' | 'rough';
  smooth_options: StrokeOptions & { fill_color: Color | null; line_style: string; line_cap: string };
  rough_options: {
    stroke_width: number;
    stroke_color: Color | null;
    fill_color: Color | null;
    fill_style: string;
    hachure_angle: number;
  };
  highlight_mode: boolean;
  highlight_opacity: number;
  constraints: { enabled: boolean; ratios: string[] };
}

export type TextAlignment = 'start' | 'center' | 'end' | 'fill';

export interface TextStyle {
  font_family: string;
  font_size: number;
  font_weight: number;
  font_style: 'regular' | 'italic';
  color: Color;
  alignment: TextAlignment;
}

/** Exactly one of the fields. */
export type TextAttribute =
  | { font_family: string }
  | { font_size: number }
  | { font_weight: number }
  | { text_color: Color }
  | { font_style: 'regular' | 'italic' }
  | { underline: boolean }
  | { strikethrough: boolean };

export interface EraserConfig {
  width: number;
  style: 'trash_colliding_strokes' | 'split_colliding_strokes';
}

export interface SelectorConfig {
  style: 'polygon' | 'rectangle' | 'single' | 'intersectingpath';
  resize_lock_aspectratio: boolean;
}

export interface ToolsConfig {
  style: 'verticalspace' | 'offsetcamera' | 'zoom' | 'laser';
  verticalspace_tool_config: {
    limit_movement_horizontal_borders: boolean;
    limit_movement_vertical_borders: boolean;
  };
}

export type ShortcutKey =
  | 'stylus_primary_button' | 'stylus_secondary_button' | 'mouse_secondary_button'
  | 'touch_two_finger_long_press' | 'keyboard_ctrl_space'
  | 'drawing_pad_button_0' | 'drawing_pad_button_1' | 'drawing_pad_button_2' | 'drawing_pad_button_3';

export interface ShortcutAction {
  change_pen_style: { style: PenStyle; mode: 'temporary' | 'permanent' | 'toggle' | 'disabled' };
}

export interface EngineConfig {
  pens_config: {
    brush_config: BrushConfig;
    shaper_config: ShaperConfig;
    typewriter_config: { text_style: TextStyle; text_width: number };
    eraser_config: EraserConfig;
    selector_config: SelectorConfig;
    tools_config: ToolsConfig;
    shortcuts: Partial<Record<ShortcutKey, ShortcutAction>>;
    pen_mode_pen_style: PenStyle;
    pen_mode_eraser_style: PenStyle;
  };
  pen_sounds: boolean;
  optimize_epd: boolean;
  snap_positions: boolean;
}
