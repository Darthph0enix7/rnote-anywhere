// BrushStroke renderer: draws variable-width pen paths onto Canvas2D.
// Matches Rnote's Smooth/Trough/Textured rendering via compose_lines_variable_width.
//
// Algorithm (for Smooth style — the primary style in example.rnote):
//   1. Flatten bezier segments into line sub-segments (2-5 per bezier)
//   2. Compute pressure-curved width at each sample point
//   3. Build a closed contour (left edge → caps → right edge reversed)
//   4. Fill with stroke_color

import type { PenPath, Segment, Element, PressureCurve } from '@/types/rnote';
import type { Vec2 } from '@/utils/geometry';
import rough from 'roughjs';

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

function evalQuadBez(p0: Vec2, p1: Vec2, p2: Vec2, t: number): Vec2 {
  const u = 1 - t;
  return {
    x: u * u * p0.x + 2 * u * t * p1.x + t * t * p2.x,
    y: u * u * p0.y + 2 * u * t * p1.y + t * t * p2.y,
  };
}

function evalCubicBez(p0: Vec2, p1: Vec2, p2: Vec2, p3: Vec2, t: number): Vec2 {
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
  const chord = v2dist(p0, p2);
  const d1 = v2dist(p0, p1) + v2dist(p1, p2);
  return (2 * chord + d1) / 3;
}

function cubicBezLength(p0: Vec2, p1: Vec2, p2: Vec2, p3: Vec2): number {
  const chord = v2dist(p0, p3);
  const d1 = v2dist(p0, p1) + v2dist(p1, p2) + v2dist(p2, p3);
  return (2 * chord + d1) / 3;
}

// ── Sub-segment count ──────────────────────────────────────────────────────

const MAX_HITBOX_DIAGONAL = 10;
const MAX_SUBSEGMENTS = 7;

function subsegmentCount(arcLen: number, maxSegments: number = MAX_SUBSEGMENTS, maxHit: number = MAX_HITBOX_DIAGONAL): number {
  if (arcLen < maxHit * maxSegments) {
    return Math.max(1, Math.ceil(arcLen / maxHit));
  }
  return maxSegments;
}

// ── Pressure curve ─────────────────────────────────────────────────────────

function pressureCurveApply(baseWidth: number, pressure: number, curve: PressureCurve): number {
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
  opts?: { maxSubsegments?: number; maxHitbox?: number },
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
      const n = Math.max(2, subsegmentCount(arcLen, opts?.maxSubsegments, opts?.maxHitbox));
      for (let i = 1; i <= n; i++) {
        const t = i / n;
        const pt = evalQuadBez(pos(prevElem.pos), cp, endPos, t);
        const w = lerp(prevWidth, endWidth, t);
        samples.push({ pos: pt, width: w });
      }
    } else if (tag === 'cubbezto') {
      const d = segData as unknown as { cp1: [number, number]; cp2: [number, number] };
      const cp1 = pos(d.cp1);
      const cp2 = pos(d.cp2);
      const arcLen = cubicBezLength(pos(prevElem.pos), cp1, cp2, endPos);
      const n = Math.max(2, subsegmentCount(arcLen, opts?.maxSubsegments, opts?.maxHitbox));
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

// ── Build contour + fill ───────────────────────────────────────────────────

function drawVariableWidthPath(
  ctx: CanvasRenderingContext2D,
  samples: SamplePoint[],
  lineCap: 'rounded' | 'straight' = 'rounded',
) {
  const n = samples.length;
  if (n < 2) return;

  const left: Vec2[] = [];
  const right: Vec2[] = [];

  for (let i = 0; i < n; i++) {
    let dir: Vec2;
    if (i === 0) {
      dir = v2normalize(v2sub(samples[1].pos, samples[0].pos));
    } else if (i === n - 1) {
      dir = v2normalize(v2sub(samples[n - 1].pos, samples[n - 2].pos));
    } else {
      const prev = v2sub(samples[i].pos, samples[i - 1].pos);
      const next = v2sub(samples[i + 1].pos, samples[i].pos);
      dir = v2normalize(v2add(prev, next));
      if (v2dist(dir, { x: 0, y: 0 }) < 1e-6) dir = v2normalize(next);
    }
    const perp = v2perpendicular(dir);
    const halfW = Math.max(0.1, samples[i].width / 2);
    left.push(v2add(samples[i].pos, v2scale(perp, halfW)));
    right.push(v2sub(samples[i].pos, v2scale(perp, halfW)));
  }

  ctx.beginPath();

  ctx.moveTo(right[0].x, right[0].y);
  const startDirAngle = Math.atan2(samples[1].pos.y - samples[0].pos.y, samples[1].pos.x - samples[0].pos.x);
  if (lineCap === 'rounded') {
    ctx.arc(samples[0].pos.x, samples[0].pos.y, Math.max(0.1, samples[0].width / 2), startDirAngle + Math.PI / 2, startDirAngle - Math.PI / 2, false);
  } else {
    ctx.lineTo(left[0].x, left[0].y);
  }

  for (let i = 1; i < n; i++) ctx.lineTo(left[i].x, left[i].y);

  const endDirAngle = Math.atan2(samples[n - 1].pos.y - samples[n - 2].pos.y, samples[n - 1].pos.x - samples[n - 2].pos.x);
  if (lineCap === 'rounded') {
    ctx.arc(samples[n - 1].pos.x, samples[n - 1].pos.y, Math.max(0.1, samples[n - 1].width / 2), endDirAngle - Math.PI / 2, endDirAngle + Math.PI / 2, false);
  } else {
    ctx.lineTo(right[n - 1].x, right[n - 1].y);
  }

  for (let i = n - 1; i >= 0; i--) ctx.lineTo(right[i].x, right[i].y);
  ctx.closePath();
}

function isConstantPressure(path: PenPath, eps = 1e-3): boolean {
  if (!path?.start) return true;
  if (Math.abs(path.start.pressure - 1.0) > eps) return false;
  for (const seg of path.segments) {
    const tag = Object.keys(seg)[0];
    const segData = seg[tag as keyof Segment] as Record<string, unknown> | undefined;
    const end = segData?.end as Element | undefined;
    if (!end) continue;
    if (Math.abs(end.pressure - 1.0) > eps) return false;
  }
  return true;
}

function strokePenPath(ctx: CanvasRenderingContext2D, path: PenPath) {
  ctx.beginPath();
  ctx.moveTo(path.start.pos[0], path.start.pos[1]);
  for (const seg of path.segments) {
    if ('lineto' in seg) {
      const end = seg.lineto.end.pos;
      ctx.lineTo(end[0], end[1]);
    } else if ('cubbezto' in seg) {
      const bz = seg.cubbezto;
      ctx.bezierCurveTo(bz.cp1[0], bz.cp1[1], bz.cp2[0], bz.cp2[1], bz.end.pos[0], bz.end.pos[1]);
    } else if ('quadbezto' in seg) {
      const bz = seg.quadbezto;
      ctx.quadraticCurveTo(bz.cp[0], bz.cp[1], bz.end.pos[0], bz.end.pos[1]);
    }
  }
}

// ── Textured brush rendering ───────────────────────────────────────────────

/** Mulberry32: fast 32-bit seeded PRNG. */
function mulberry32(seed: number): () => number {
  let s = seed | 0;
  return () => {
    s = (s + 0x6d2b79f5) | 0;
    let t = Math.imul(s ^ (s >>> 15), 1 | s);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/** Advance a seed deterministically (matching Rust's seed_advance). */
function seedAdvance(seed: number): number {
  const rng = mulberry32(seed);
  return (rng() * 4294967296) >>> 0;
}

function drawTexturedPath(
  ctx: CanvasRenderingContext2D,
  path: PenPath,
  opts: {
    stroke_width: number;
    stroke_color: { r: number; g: number; b: number; a: number };
    seed?: number;
    density?: number;
    distribution?: string;
    pressure_curve?: PressureCurve;
  },
) {
  if (!path || !path.segments) return;

  const density = opts.density ?? 5;
  const distr = opts.distribution ?? 'Uniform';
  const pcurve = opts.pressure_curve ?? 'linear';
  let seed = opts.seed ?? Math.floor(Math.random() * 4294967296);
  const rng = mulberry32(seed);

  const samples = flattenPenPath(path, opts.stroke_width, pcurve);
  if (samples.length < 2) return;

  const colorStr = `rgba(${Math.round(opts.stroke_color.r * 255)},${Math.round(opts.stroke_color.g * 255)},${Math.round(opts.stroke_color.b * 255)},${opts.stroke_color.a})`;
  ctx.fillStyle = colorStr;

  const baseRx = 1.2 * (1 + opts.stroke_width * 0.1);
  const baseRy = 0.3 * (1 + opts.stroke_width * 0.1);

  for (let i = 0; i < samples.length - 1; i++) {
    const a = samples[i];
    const b = samples[i + 1];
    const dx = b.pos.x - a.pos.x;
    const dy = b.pos.y - a.pos.y;
    const segLen = Math.sqrt(dx * dx + dy * dy);
    if (segLen < 0.01) continue;

    const segDir = { x: dx / segLen, y: dy / segLen };
    const perp = { x: -segDir.y, y: segDir.x };
    const segAngle = Math.atan2(segDir.y, segDir.x);
    const avgW = (a.width + b.width) / 2;

    const area = avgW * segLen;
    const nDots = Math.max(1, Math.round(area * 0.1 * density));

    const halfW = avgW / 2;

    for (let d = 0; d < nDots; d++) {
      const xOffset = (rng() * 2 - 1) * halfW;
      let yFrac: number;
      switch (distr) {
        case 'Normal': {
          const u1 = Math.max(0.0001, rng());
          const z = Math.sqrt(-2 * Math.log(u1)) * Math.cos(2 * Math.PI * rng());
          yFrac = 0.5 + z / 6;
          break;
        }
        case 'Exponential': {
          const sign = rng() > 0.5 ? 1 : -1;
          yFrac = 0.5 + sign * 0.5 * (-Math.log(Math.max(0.0001, rng())));
          break;
        }
        case 'ReverseExponential': {
          const sign = rng() > 0.5 ? 1 : -1;
          yFrac = 0.5 + sign * 0.5 * (1 + Math.log(Math.max(0.0001, rng())));
          break;
        }
        default:
          yFrac = rng();
      }
      yFrac = Math.max(0, Math.min(1, yFrac));

      const dotPos = {
        x: a.pos.x + segDir.x * yFrac * segLen + perp.x * xOffset,
        y: a.pos.y + segDir.y * yFrac * segLen + perp.y * xOffset,
      };
      const rx = baseRx * (0.8 + rng() * 0.45);
      const ry = baseRy * (0.8 + rng() * 0.45);
      const rot = segAngle + (rng() * 2 - 1) * Math.PI / 8;

      ctx.save();
      ctx.translate(dotPos.x, dotPos.y);
      ctx.rotate(rot);
      ctx.beginPath();
      ctx.ellipse(0, 0, rx, ry, 0, 0, Math.PI * 2);
      ctx.fill();
      ctx.restore();

      seed = seedAdvance(seed);
    }
  }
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
    const strokeColor = smoothOpts.stroke_color;
    if (!isVisibleColor(strokeColor)) return;

    const strokeWidth = smoothOpts.stroke_width ?? 2;
    const constantWidth = smoothOpts.pressure_curve === 'const' || isConstantPressure(data.path);
    if (constantWidth) {
      ctx.strokeStyle = `rgba(${Math.round(strokeColor.r * 255)},${Math.round(strokeColor.g * 255)},${Math.round(strokeColor.b * 255)},${strokeColor.a})`;
      ctx.lineWidth = strokeWidth;
      ctx.lineCap = smoothOpts.line_cap === 'straight' ? 'butt' : 'round';
      ctx.lineJoin = 'round';
      strokePenPath(ctx, data.path);
      ctx.stroke();
      return;
    }

    const quality = strokeWidth > 8 ? { maxSubsegments: 6, maxHitbox: 10 } : undefined;
    const samples = flattenPenPath(data.path, strokeWidth, smoothOpts.pressure_curve ?? 'linear', quality);
    if (samples.length < 2) return;

    drawVariableWidthPath(ctx, samples, smoothOpts.line_cap === 'straight' ? 'straight' : 'rounded');

    ctx.fillStyle = `rgba(${Math.round(strokeColor.r * 255)},${Math.round(strokeColor.g * 255)},${Math.round(strokeColor.b * 255)},${strokeColor.a})`;
    ctx.fill();
    return;
  }

  // ── Rough style ──────────────────────────────────────────────────────
  const roughOpts = data.style.rough;
  if (roughOpts) {
    const c = roughOpts.stroke_color;
    if (!isVisibleColor(c)) return;
    const w = roughOpts.stroke_width ?? 2.4;

    const samples = flattenPenPath(data.path, w, 'linear');
    if (samples.length < 2) return;

    const points: [number, number][] = samples.map((s) => [s.pos.x, s.pos.y]);
    const gen = rough.generator({
      options: {
        roughness: 1,
        bowing: 1,
        strokeWidth: w,
        seed: roughOpts.seed,
        disableMultiStroke: true,
        disableMultiStrokeFill: true,
      },
    });
    const drawable = gen.curve(points, { stroke: `rgba(${Math.round(c.r * 255)},${Math.round(c.g * 255)},${Math.round(c.b * 255)},${c.a})` });
    const svgPaths = gen.toPaths(drawable) as Array<{ d: string; stroke?: string; strokeWidth?: number }>;

    for (const p of svgPaths) {
      const path2d = new Path2D(p.d);
      if (p.stroke) {
        ctx.strokeStyle = p.stroke;
        ctx.lineWidth = p.strokeWidth ?? 1;
        ctx.stroke(path2d);
      }
    }
    return;
  }

  // ── Textured style ───────────────────────────────────────────────────
  const texturedOpts = data.style.textured;
  if (texturedOpts) {
    if (!texturedOpts.stroke_color || !isVisibleColor(texturedOpts.stroke_color)) return;
    drawTexturedPath(ctx, data.path, {
      stroke_width: texturedOpts.stroke_width ?? 6,
      stroke_color: texturedOpts.stroke_color,
      seed: texturedOpts.seed,
      density: texturedOpts.density,
      distribution: texturedOpts.distribution,
      pressure_curve: texturedOpts.pressure_curve,
    });
    return;
  }
}
