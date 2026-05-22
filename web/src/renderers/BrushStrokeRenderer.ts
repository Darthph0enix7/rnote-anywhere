// BrushStroke renderer: draws variable-width pen paths onto Canvas2D.
// Matches Rnote's Smooth/Trough/Textured rendering via compose_lines_variable_width.
//
// Algorithm (for Smooth style — the primary style in example.rnote):
//   1. Flatten bezier segments into line sub-segments (2-5 per bezier)
//   2. Compute pressure-curved width at each sample point
//   3. Build a closed Path2D contour (left edge → caps → right edge reversed)
//   4. Fill with stroke_color

import type { PenPath, Segment, Element, PressureCurve } from '@/types/rnote';
import type { Vec2 } from '@/utils/geometry';

// ── Helpers ────────────────────────────────────────────────────────────────

function pos(p: [number, number]): Vec2 {
  return { x: p[0], y: p[1] };
}

function v2dist(a: Vec2, b: Vec2): number {
  const dx = a.x - b.x;
  const dy = a.y - b.y;
  return Math.sqrt(dx * dx + dy * dy);
}

function v2sub(a: Vec2, b: Vec2): Vec2 {
  return { x: a.x - b.x, y: a.y - b.y };
}

function v2add(a: Vec2, b: Vec2): Vec2 {
  return { x: a.x + b.x, y: a.y + b.y };
}

function v2scale(v: Vec2, s: number): Vec2 {
  return { x: v.x * s, y: v.y * s };
}

function v2normalize(v: Vec2): Vec2 {
  const d = Math.sqrt(v.x * v.x + v.y * v.y);
  if (d < 1e-9) return { x: 1, y: 0 };
  return { x: v.x / d, y: v.y / d };
}

function v2perpendicular(v: Vec2): Vec2 {
  return { x: -v.y, y: v.x };
}

function lerp(a: number, b: number, t: number): number {
  return a + (b - a) * t;
}

// ── Bezier evaluation ──────────────────────────────────────────────────────

function evalQuadBez(
  p0: Vec2, p1: Vec2, p2: Vec2, t: number,
): Vec2 {
  const u = 1 - t;
  return {
    x: u * u * p0.x + 2 * u * t * p1.x + t * t * p2.x,
    y: u * u * p0.y + 2 * u * t * p1.y + t * t * p2.y,
  };
}

function evalCubicBez(
  p0: Vec2, p1: Vec2, p2: Vec2, p3: Vec2, t: number,
): Vec2 {
  const u = 1 - t;
  const u2 = u * u;
  const t2 = t * t;
  return {
    x: u2 * u * p0.x + 3 * u2 * t * p1.x + 3 * u * t2 * p2.x + t2 * t * p3.x,
    y: u2 * u * p0.y + 3 * u2 * t * p1.y + 3 * u * t2 * p2.y + t2 * t * p3.y,
  };
}

// ── Bezier arc length (approximate) ────────────────────────────────────────

function quadBezLength(p0: Vec2, p1: Vec2, p2: Vec2): number {
  // Approximate using chord length + control deviation
  const chord = v2dist(p0, p2);
  const d1 = v2dist(p0, p1) + v2dist(p1, p2);
  return (2 * chord + d1) / 3;
}

function cubicBezLength(
  p0: Vec2, p1: Vec2, p2: Vec2, p3: Vec2,
): number {
  const chord = v2dist(p0, p3);
  const d1 = v2dist(p0, p1) + v2dist(p1, p2) + v2dist(p2, p3);
  return (2 * chord + d1) / 3;
}

// ── Sub-segment count ──────────────────────────────────────────────────────

const MAX_HITBOX_DIAGONAL = 15;
const MAX_SUBSEGMENTS = 5;

function subsegmentCount(arcLen: number): number {
  if (arcLen < MAX_HITBOX_DIAGONAL * MAX_SUBSEGMENTS) {
    return Math.max(1, Math.ceil(arcLen / MAX_HITBOX_DIAGONAL));
  }
  return MAX_SUBSEGMENTS;
}

// ── Pressure curve ─────────────────────────────────────────────────────────

function pressureCurveApply(
  baseWidth: number,
  pressure: number,
  curve: PressureCurve,
): number {
  switch (curve) {
    case 'const': return baseWidth;
    case 'linear': return baseWidth * pressure;
    case 'sqrt': return baseWidth * Math.sqrt(pressure);
    case 'cbrt': return baseWidth * Math.cbrt(pressure);
    case 'pow2': return baseWidth * pressure * pressure;
    case 'pow3': return baseWidth * pressure * pressure * pressure;
    default: return baseWidth * pressure;
  }
}

// ── Sample point ───────────────────────────────────────────────────────────

interface SamplePoint {
  pos: Vec2;
  width: number;
}

// ── Flatten PenPath into sample points with widths ─────────────────────────

function flattenPenPath(
  path: PenPath,
  baseWidth: number,
  pressureCurve: PressureCurve,
): SamplePoint[] {
  const samples: SamplePoint[] = [];

  if (!path || !path.segments) return samples;

  let prevElem: Element = path.start;
  let prevWidth = pressureCurveApply(baseWidth, prevElem.pressure, pressureCurve);

  samples.push({ pos: pos(prevElem.pos), width: prevWidth });

  for (const seg of path.segments) {
    const tag = Object.keys(seg)[0];
    const segData = seg[tag as keyof Segment] as Record<string, unknown>;

    if (!segData || !segData.end) continue;

    const endElem = segData.end as Element;
    const endPos = pos(endElem.pos);
    const endWidth = pressureCurveApply(baseWidth, endElem.pressure, pressureCurve);

    if (tag === 'lineto') {
      samples.push({ pos: endPos, width: endWidth });
    } else if (tag === 'quadbezto') {
      const cp = pos((segData as unknown as { cp: [number, number] }).cp);
      const arcLen = quadBezLength(pos(prevElem.pos), cp, endPos);
      const n = Math.max(2, subsegmentCount(arcLen));

      for (let i = 1; i <= n; i++) {
        const t = i / n;
        const pt = evalQuadBez(pos(prevElem.pos), cp, endPos, t);
        const w = lerp(prevWidth, endWidth, t);
        samples.push({ pos: pt, width: w });
      }
    } else if (tag === 'cubbezto') {
      const d = segData as unknown as {
        cp1: [number, number]; cp2: [number, number];
      };
      const cp1 = pos(d.cp1);
      const cp2 = pos(d.cp2);
      const arcLen = cubicBezLength(pos(prevElem.pos), cp1, cp2, endPos);
      const n = Math.max(2, subsegmentCount(arcLen));

      for (let i = 1; i <= n; i++) {
        const t = i / n;
        const pt = evalCubicBez(pos(prevElem.pos), cp1, cp2, endPos, t);
        const w = lerp(prevWidth, endWidth, t);
        samples.push({ pos: pt, width: w });
      }
    }

    prevElem = endElem;
    prevWidth = endWidth;
  }

  return samples;
}

// ── Build + draw contour ───────────────────────────────────────────────────

function drawVariableWidthPath(
  ctx: CanvasRenderingContext2D,
  samples: SamplePoint[],
) {
  const n = samples.length;
  if (n < 2) return;

  const left: Vec2[] = [];
  const right: Vec2[] = [];

  for (let i = 0; i < n; i++) {
    let dir: Vec2;

    if (n === 1) {
      dir = { x: 1, y: 0 };
    } else if (i === 0) {
      dir = v2normalize(v2sub(samples[1].pos, samples[0].pos));
    } else if (i === n - 1) {
      dir = v2normalize(v2sub(samples[n - 1].pos, samples[n - 2].pos));
    } else {
      // Central difference for smooth directional change
      const prev = v2sub(samples[i].pos, samples[i - 1].pos);
      const next = v2sub(samples[i + 1].pos, samples[i].pos);
      dir = v2normalize(v2add(prev, next));
      // Guard against backtracking (zero-length direction)
      if (v2dist(dir, { x: 0, y: 0 }) < 1e-6) {
        dir = v2normalize(next);
      }
    }

    const perp = v2perpendicular(dir);
    const halfW = Math.max(0.1, samples[i].width / 2);

    left.push(v2add(samples[i].pos, v2scale(perp, halfW)));
    right.push(v2sub(samples[i].pos, v2scale(perp, halfW)));
  }

  // Build path contour: left edge forward, right edge backward
  ctx.beginPath();
  ctx.moveTo(left[0].x, left[0].y);
  for (let i = 1; i < n; i++) {
    ctx.lineTo(left[i].x, left[i].y);
  }
  for (let i = n - 1; i >= 0; i--) {
    ctx.lineTo(right[i].x, right[i].y);
  }
  ctx.closePath();
}

// ── Public API ─────────────────────────────────────────────────────────────

export interface BrushStrokeData {
  path: PenPath;
  style: {
    smooth?: {
      stroke_width: number;
      stroke_color: { r: number; g: number; b: number; a: number };
      fill_color: { r: number; g: number; b: number; a: number };
      pressure_curve: PressureCurve;
      line_style?: string;
      line_cap?: string;
    };
    rough?: {
      stroke_width: number;
      stroke_color: { r: number; g: number; b: number; a: number };
      fill_color?: { r: number; g: number; b: number; a: number };
      fill_style?: string;
      hachure_angle?: number;
      seed?: number;
    };
    textured?: {
      stroke_width: number;
      stroke_color: { r: number; g: number; b: number; a: number };
      seed?: number;
      density?: number;
      distribution?: string;
      pressure_curve?: PressureCurve;
    };
  };
  [key: string]: unknown;
}

interface SmoothOpts {
  stroke_width: number;
  stroke_color: { r: number; g: number; b: number; a: number };
  fill_color?: { r: number; g: number; b: number; a: number };
  pressure_curve?: PressureCurve;
}

function isVisibleColor(c: { r: number; g: number; b: number; a: number }): boolean {
  return c.a > 0.001;
}

export function renderBrushStroke(
  ctx: CanvasRenderingContext2D,
  data: BrushStrokeData,
) {
  if (!data.path || !data.style) return;

  // ── Smooth style ─────────────────────────────────────────────────────
  const smoothOpts = data.style.smooth;
  if (smoothOpts) {
    const opts: SmoothOpts = {
      stroke_width: smoothOpts.stroke_width ?? 2,
      stroke_color: smoothOpts.stroke_color,
      fill_color: smoothOpts.fill_color,
      pressure_curve: smoothOpts.pressure_curve ?? 'linear',
    };

    if (!isVisibleColor(opts.stroke_color) && !(opts.fill_color && isVisibleColor(opts.fill_color))) {
      return;
    }

    const samples = flattenPenPath(data.path, opts.stroke_width, opts.pressure_curve ?? 'linear');
    if (samples.length < 2) return;

    drawVariableWidthPath(ctx, samples);

    // For brush strokes, fill_color is always set (even if a = 1.0, r=g=b=0).
    // The meaningful visible color is stroke_color. Also use the fill if it has visible content.
    const fill = opts.fill_color && isVisibleColor(opts.fill_color)
      ? `rgba(${Math.round(opts.fill_color.r * 255)},${Math.round(opts.fill_color.g * 255)},${Math.round(opts.fill_color.b * 255)},${opts.fill_color.a})`
      : `rgba(${Math.round(opts.stroke_color.r * 255)},${Math.round(opts.stroke_color.g * 255)},${Math.round(opts.stroke_color.b * 255)},${opts.stroke_color.a})`;

    ctx.fillStyle = fill;
    ctx.fill();
    return;
  }

  // ── Rough style (deferred — currently renders as thin smooth outline) ──
  const roughOpts = data.style.rough;
  if (roughOpts) {
    const w = roughOpts.stroke_width ?? 2;
    const c = roughOpts.stroke_color;
    if (!c || !isVisibleColor(c)) return;

    const samples = flattenPenPath(data.path, w, 'linear');
    if (samples.length < 2) return;

    drawVariableWidthPath(ctx, samples);
    ctx.fillStyle = `rgba(${Math.round(c.r * 255)},${Math.round(c.g * 255)},${Math.round(c.b * 255)},${c.a})`;
    ctx.fill();
    return;
  }

  // ── Textured style (deferred) ──
  const texturedOpts = data.style.textured;
  if (texturedOpts) {
    const w = texturedOpts.stroke_width ?? 6;
    const c = texturedOpts.stroke_color;
    if (!c || !isVisibleColor(c)) return;

    const samples = flattenPenPath(data.path, w, texturedOpts.pressure_curve ?? 'linear');
    if (samples.length < 2) return;

    drawVariableWidthPath(ctx, samples);
    ctx.fillStyle = `rgba(${Math.round(c.r * 255)},${Math.round(c.g * 255)},${Math.round(c.b * 255)},${c.a})`;
    ctx.fill();
    return;
  }
}
