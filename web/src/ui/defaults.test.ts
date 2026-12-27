import { describe, expect, it } from 'vitest';
import { SHORTCUT_KEYS, SHORTCUT_DEFAULTS, PEN_STYLES, SHORTCUT_MODES, shortcutFor, defaultBrushConfig, defaultEraserConfig, defaultSelectorConfig, defaultToolsConfig, defaultTextStyle } from './defaults';

describe('the nine button shortcuts', () => {
  it('cover all nine buttons', () => {
    expect(SHORTCUT_KEYS).toHaveLength(9);
    expect(Object.keys(SHORTCUT_DEFAULTS)).toHaveLength(9);
  });
  it('have the desktop defaults', () => {
    expect(SHORTCUT_DEFAULTS.stylus_primary_button.change_pen_style).toEqual({ style: 'eraser', mode: 'temporary' });
    expect(SHORTCUT_DEFAULTS.stylus_secondary_button.change_pen_style).toEqual({ style: 'selector', mode: 'temporary' });
    expect(SHORTCUT_DEFAULTS.mouse_secondary_button.change_pen_style).toEqual({ style: 'shaper', mode: 'temporary' });
    expect(SHORTCUT_DEFAULTS.touch_two_finger_long_press.change_pen_style).toEqual({ style: 'eraser', mode: 'toggle' });
    expect(SHORTCUT_DEFAULTS.keyboard_ctrl_space.change_pen_style).toEqual({ style: 'tools', mode: 'toggle' });
    expect(SHORTCUT_DEFAULTS.drawing_pad_button_0.change_pen_style).toEqual({ style: 'brush', mode: 'permanent' });
  });
  it('uses a stored choice when there is one, else the default', () => {
    const config = { pens_config: { shortcuts: { stylus_primary_button: { change_pen_style: { style: 'brush', mode: 'toggle' } } } } } as never;
    expect(shortcutFor(config, 'stylus_primary_button').change_pen_style.style).toBe('brush');
    expect(shortcutFor(config, 'stylus_secondary_button').change_pen_style.style).toBe('selector');
  });
  it('lists six pens and four modes', () => {
    expect(PEN_STYLES.map((p) => p.label)).toEqual(['Brush', 'Shaper', 'Typewriter', 'Eraser', 'Selector', 'Tools']);
    expect(SHORTCUT_MODES.map((m) => m.label)).toEqual(['Temporary', 'Permanent', 'Toggle', 'Disabled']);
  });
});
describe('pen defaults', () => {
  it('match desktop Rnote', () => {
    const brush = defaultBrushConfig();
    expect(brush.style).toBe('solid');
    expect(brush.builder_type).toBe('modeled');
    expect(brush.solid_options.stroke_width).toBe(2);
    expect(brush.marker_options.stroke_width).toBe(12);
    expect(brush.textured_options.stroke_width).toBe(6);
    expect(brush.textured_options.density).toBe(5);
    expect(brush.solid_options.pressure_curve).toBe('linear');
  });
  it('has the eraser, selector and tools defaults', () => {
    expect(defaultEraserConfig()).toEqual({ width: 12, style: 'trash_colliding_strokes' });
    expect(defaultSelectorConfig()).toEqual({ style: 'rectangle', resize_lock_aspectratio: false });
    expect(defaultToolsConfig().style).toBe('verticalspace');
    expect(defaultTextStyle().font_family).toBe('serif');
    expect(defaultTextStyle().font_size).toBe(32);
  });
});
