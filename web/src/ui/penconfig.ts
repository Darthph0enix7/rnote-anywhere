// Small helpers shared by the panels: copies of the engine configuration and
// the colours of the current pen. Field names are those of the engine's serde
// names (engine/crates/ink-compose/src/style and ink-engine/src/pens/pensconfig).
import type { EngineConfig } from '../editor/config';
import type { BrushStyle, PressureCurve } from '../editor/config';
import type { Color } from '../editor/background';
import { solid } from './defaults';

export type StrokeOptions = {
  stroke_width: number;
  stroke_color: Color | null;
  pressure_curve: PressureCurve;
};

/** Smooth options of a brush: the two extra fields desktop keeps on the same struct. */
export type BrushDrawOptions = StrokeOptions & { fill_color?: Color | null; line_style?: string; line_cap?: string };

export type ShaperSmoothOptions = {
  stroke_width: number;
  stroke_color: Color | null;
  fill_color: Color | null;
  pressure_curve: PressureCurve;
  line_cap: 'straight' | 'rounded';
  line_style: string;
};

export type ShaperRoughOptions = {
  stroke_width: number;
  stroke_color: Color | null;
  fill_color: Color | null;
  fill_style: string;
  hachure_angle: number;
};

export type ShaperView = {
  builder_type: string;
  style: 'smooth' | 'rough';
  smooth_options: ShaperSmoothOptions;
  rough_options: ShaperRoughOptions;
  highlight_mode: boolean;
  highlight_opacity: number;
  constraints: { enabled: boolean; ratios: string[] };
};

export function shaperConfig(config: EngineConfig): ShaperView {
  return config.pens_config.shaper_config as unknown as ShaperView;
}

export function brushOptionsFor(config: EngineConfig, style: BrushStyle): BrushDrawOptions {
  const b = config.pens_config.brush_config;
  const key = style === 'marker' ? 'marker_options' : style === 'solid' ? 'solid_options' : 'textured_options';
  return b[key] as BrushDrawOptions;
}

/** Kept for callers of the first name. */
export const strokeOptionsFor = brushOptionsFor;

/** A copy of the engine configuration with one field replaced, the rest kept. */
export function withConfig(config: EngineConfig, change: (draft: EngineConfig) => void): EngineConfig {
  const next = JSON.parse(JSON.stringify(config)) as EngineConfig;
  change(next);
  return next;
}

/** The colour currently used by the given pen, or black when it is unset. */
export function penStrokeColor(config: EngineConfig, tool: string): Color {
  const pens = config.pens_config;
  switch (tool) {
    case 'brush':
      return brushOptionsFor(config, pens.brush_config.style).stroke_color ?? solid(0, 0, 0);
    case 'shaper': {
      const s = shaperConfig(config);
      return (s.style === 'rough' ? s.rough_options.stroke_color : s.smooth_options.stroke_color) ?? solid(0, 0, 0);
    }
    case 'typewriter':
      return pens.typewriter_config.text_style.color ?? solid(0, 0, 0);
    default:
      return solid(0, 0, 0);
  }
}

/** The fill colour of the shaper; transparent when nothing is filled. Desktop keeps it as UA: Color(0,0,0,0). */
export function penFillColor(config: EngineConfig): Color {
  const s = shaperConfig(config);
  return (s.style === 'rough' ? s.rough_options.fill_color : s.smooth_options.fill_color) ?? solid(0, 0, 0, 0);
}

/** Whether the tool shows a stroke colour pad. Desktop: brush, shaper, typewriter. */
export function toolUsesStrokeColor(tool: string): boolean {
  return ['brush', 'shaper', 'typewriter'].includes(tool);
}

/** Whether the tool shows a fill colour pad. Desktop: brush and shaper (the selector has none). */
export function toolUsesFillColor(tool: string): boolean {
  return tool === 'brush' || tool === 'shaper';
}
