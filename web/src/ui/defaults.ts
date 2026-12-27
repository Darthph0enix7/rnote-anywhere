// The pen configuration the desktop stores in its settings, rebuilt with the
// same defaults when the browser has none yet.
import type { BrushConfig, EngineConfig, EraserConfig, SelectorConfig, ShaperConfig, ShortcutAction, ShortcutKey, TextStyle, ToolsConfig } from '../editor/config';
import { KEYS, readJson, writeJson } from './storage';

export function solid(r: number, g: number, b: number, a = 1) {
  return { r, g, b, a };
}

export function defaultBrushConfig(): BrushConfig {
  return {
    // The engine's default pen path model is "modeled" (builders/mod.rs: PenPathBuilderType).
    builder_type: 'modeled',
    style: 'solid',
    marker_options: { stroke_width: 12, stroke_color: solid(0, 0, 0), pressure_curve: 'const' },
    solid_options: { stroke_width: 2, stroke_color: solid(0, 0, 0), pressure_curve: 'linear' },
    textured_options: { stroke_width: 6, stroke_color: solid(0, 0, 0), pressure_curve: 'linear', density: 5, distribution: 'Normal' },
    texture: 'dots',
  };
}

/** The shaper defaults of the engine (engine/crates/ink-engine/src/pens/pensconfig/shaperconfig.rs, ink-compose/src/style/{smooth,rough}). */
export function defaultShaperConfig(): ShaperConfig {
  return {
    builder_type: 'line',
    style: 'smooth',
    smooth_options: {
      stroke_width: 2,
      stroke_color: solid(0, 0, 0),
      fill_color: null,
      pressure_curve: 'linear',
      line_cap: 'straight',
      line_style: 'solid',
    },
    rough_options: {
      stroke_width: 2.4,
      stroke_color: solid(0, 0, 0),
      fill_color: null,
      fill_style: 'hachure',
      hachure_angle: -0.716,
    },
    highlight_mode: false,
    highlight_opacity: 0.45,
    constraints: { enabled: false, ratios: ['one_to_one', 'horizontal', 'vertical'] },
  };
}

export function defaultTextStyle(): TextStyle {
  return { font_family: 'serif', font_size: 32, font_weight: 500, font_style: 'regular', color: solid(0, 0, 0), alignment: 'start' };
}

export function defaultEraserConfig(): EraserConfig {
  return { width: 12, style: 'trash_colliding_strokes' };
}

export function defaultSelectorConfig(): SelectorConfig {
  return { style: 'rectangle', resize_lock_aspectratio: false };
}

export function defaultToolsConfig(): ToolsConfig {
  return {
    style: 'verticalspace',
    verticalspace_tool_config: { limit_movement_horizontal_borders: false, limit_movement_vertical_borders: false },
  };
}

/** Defaults of the nine button shortcuts (crates/rnote-engine/src/pens/shortcuts.rs). */
export const SHORTCUT_DEFAULTS: Record<ShortcutKey, ShortcutAction> = {
  stylus_primary_button: { change_pen_style: { style: 'eraser', mode: 'temporary' } },
  stylus_secondary_button: { change_pen_style: { style: 'selector', mode: 'temporary' } },
  mouse_secondary_button: { change_pen_style: { style: 'shaper', mode: 'temporary' } },
  touch_two_finger_long_press: { change_pen_style: { style: 'eraser', mode: 'toggle' } },
  keyboard_ctrl_space: { change_pen_style: { style: 'tools', mode: 'toggle' } },
  drawing_pad_button_0: { change_pen_style: { style: 'brush', mode: 'permanent' } },
  drawing_pad_button_1: { change_pen_style: { style: 'shaper', mode: 'permanent' } },
  drawing_pad_button_2: { change_pen_style: { style: 'typewriter', mode: 'permanent' } },
  drawing_pad_button_3: { change_pen_style: { style: 'eraser', mode: 'permanent' } },
};

export const SHORTCUT_KEYS: { key: ShortcutKey; label: string }[] = [
  { key: 'stylus_primary_button', label: 'Stylus Primary Button Action' },
  { key: 'stylus_secondary_button', label: 'Stylus Secondary Button Action' },
  { key: 'mouse_secondary_button', label: 'Mouse Secondary Button Action' },
  { key: 'touch_two_finger_long_press', label: 'Touch Two-Finger Long-Press Action' },
  { key: 'keyboard_ctrl_space', label: 'Keyboard Ctrl-Space Action' },
  { key: 'drawing_pad_button_0', label: 'Drawing Pad Button 1 Action' },
  { key: 'drawing_pad_button_1', label: 'Drawing Pad Button 2 Action' },
  { key: 'drawing_pad_button_2', label: 'Drawing Pad Button 3 Action' },
  { key: 'drawing_pad_button_3', label: 'Drawing Pad Button 4 Action' },
];

export const PEN_STYLES: { id: 'brush' | 'shaper' | 'typewriter' | 'eraser' | 'selector' | 'tools'; label: string }[] = [
  { id: 'brush', label: 'Brush' },
  { id: 'shaper', label: 'Shaper' },
  { id: 'typewriter', label: 'Typewriter' },
  { id: 'eraser', label: 'Eraser' },
  { id: 'selector', label: 'Selector' },
  { id: 'tools', label: 'Tools' },
];

export const SHORTCUT_MODES: { id: 'temporary' | 'permanent' | 'toggle' | 'disabled'; label: string }[] = [
  { id: 'temporary', label: 'Temporary' },
  { id: 'permanent', label: 'Permanent' },
  { id: 'toggle', label: 'Toggle' },
  { id: 'disabled', label: 'Disabled' },
];

export function shortcutFor(config: Partial<EngineConfig> | null | undefined, key: ShortcutKey): ShortcutAction {
  const got = config?.pens_config?.shortcuts?.[key];
  if (got && got.change_pen_style && got.change_pen_style.style && got.change_pen_style.mode) return got;
  return SHORTCUT_DEFAULTS[key];
}

export function loadPenSettings(): Record<string, unknown> | null {
  const stored = readJson<Record<string, unknown>>(KEYS.pens);
  return stored && typeof stored === 'object' ? stored : null;
}

export function savePenSettings(engine: EngineConfig): void {
  writeJson(KEYS.pens, engine);
}

/** A merge that keeps every unknown field of `base` and takes what `over` has. */
export function mergeDeep<T>(base: T, over: unknown): T {
  if (!over || typeof over !== 'object' || Array.isArray(over)) return base;
  if (!base || typeof base !== 'object' || Array.isArray(base)) return over as T;
  const out: Record<string, unknown> = { ...(base as Record<string, unknown>) };
  for (const [k, v] of Object.entries(over as Record<string, unknown>)) {
    out[k] = mergeDeep(out[k], v);
  }
  return out as T;
}
