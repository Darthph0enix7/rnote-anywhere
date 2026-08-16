// Prototype alternative renderers for the textured brush.
// High-performance, artistic, organic painting engines.
// Strictly deterministic per (seed, geometry) with zero-jitter absolute arc-length sampling
// and true Filbert Round Dome vs Flat Chisel Straight Line Caps.

import type { PenPath, PressureCurve, LineCap } from '@/types/rnote';
import type { Vec2 } from '@/utils/geometry';

// ── Types ───────────────────────────────────────────────────────────────────

export type TexturedPrototypeKind =
  | 'dryrake'      // Artistic Dry Rake (Filbert Oil Hybrid — 14 chunky tufts with dry chatter)
  | 'charcoal'     // Chunky Charcoal / Dry Chisel (tangent-aligned bold bristle clump stamp)
  | 'roughbristle' // Heavy Oil Bristles (14 bold wavy ribbons with smooth gradient & filbert caps)
  | 'sumirake'     // Sumi-e / Manga Split-Nib Rake (chisel ribbons with dynamic curve splay)
  | 'hull'         // Noise Hull (contour displacement)
  | 'sprite'       // Legacy sprite dots
  // Legacy aliases for backward compatibility
  | 'bristles'
  | 'drybrush'
  | 'chalk'
  | 'rake'
  | 'corefringe'
  | 'grain';

export interface PrototypeOpts {
  stroke_width: number;
  stroke_color: { r: number; g: number; b: number; a: number };
  seed?: number;
  density?: number;
  distribution?: string;
  pressure_curve?: PressureCurve;
  line_cap?: LineCap;
}

// ── Math & Noise Helpers ─────────────────────────────────────────────────────

interface PPoint {
  pos: Vec2;
  width: number;
  speed: number; // event-density speed proxy (≈ pointer velocity)
}

function sub(a: Vec2, b: Vec2): Vec2 { return { x: a.x - b.x, y: a.y - b.y }; }
function add(a: Vec2, b: Vec2): Vec2 { return { x: a.x + b.x, y: a.y + b.y }; }
function scale(v: Vec2, s: number): Vec2 { return { x: v.x * s, y: v.y * s }; }
function norm(v: Vec2): Vec2 {
  const d = Math.sqrt(v.x * v.x + v.y * v.y);
  return d < 1e-9 ? { x: 1, y: 0 } : { x: v.x / d, y: v.y / d };
}
function perp(v: Vec2): Vec2 { return { x: -v.y, y: v.x }; }
function dist(a: Vec2, b: Vec2): number {
  const dx = a.x - b.x, dy = a.y - b.y;
  return Math.sqrt(dx * dx + dy * dy);
}
function lerp(a: number, b: number, t: number): number { return a + (b - a) * t; }

// Deterministic integer hash → [0, 1)
function hash01(seed: number, i: number): number {
  let h = (seed ^ Math.imul(i + 1, 0x9e3779b9)) >>> 0;
  h = Math.imul(h ^ (h >>> 16), 0x85ebca6b);
  h = Math.imul(h ^ (h >>> 13), 0xc2b2ae35);
  h ^= h >>> 16;
  return (h >>> 0) / 4294967296;
}

// 1D value noise in [-1, 1], smoothstep interpolated
function valueNoise(seed: number, t: number): number {
  const cell = Math.floor(t);
  const f = t - cell;
  const u = f * f * (3 - 2 * f);
  const a = hash01(seed, cell) * 2 - 1;
  const b = hash01(seed, cell + 1) * 2 - 1;
  return a + (b - a) * u;
}

function rgba(c: { r: number; g: number; b: number; a: number }, alphaScale = 1): string {
  return `rgba(${Math.round(c.r * 255)},${Math.round(c.g * 255)},${Math.round(c.b * 255)},${Math.max(0, Math.min(1, c.a * alphaScale))})`;
}

// ── Absolute Arc-Length Resampling (Zero-Jitter Invariant) ──────────────────

export function prepareSamples(
  path: PenPath,
  baseWidth: number,
  curve: PressureCurve,
  arcStep: number,
): PPoint[] {
  interface Flat { pos: Vec2; width: number }

  function bezPts(p0: Vec2, p1: Vec2, p2: Vec2, p3: Vec2, t: number): Vec2 {
    const u = 1 - t;
    return {
      x: u * u * u * p0.x + 3 * u * u * t * p1.x + 3 * u * t * t * p2.x + t * t * t * p3.x,
      y: u * u * u * p0.y + 3 * u * u * t * p1.y + 3 * u * t * t * p2.y + t * t * t * p3.y,
    };
  }

  const curveF = (w: number, p: number): number => {
    const x = Math.max(0, Math.min(1, p));
    switch (curve) {
      case 'linear': return w * x;
      case 'sqrt': return w * Math.sqrt(x);
      case 'cbrt': return w * Math.cbrt(x);
      case 'pow2': return w * x * x;
      case 'pow3': return w * x * x * x;
      case 'const':
      default: return w;
    }
  };

  const flat: Flat[] = [];
  flat.push({ pos: { x: path.start.pos[0], y: path.start.pos[1] }, width: curveF(baseWidth, path.start.pressure) });

  for (const seg of path.segments) {
    if ('lineto' in seg) {
      const e = seg.lineto.end;
      flat.push({ pos: { x: e.pos[0], y: e.pos[1] }, width: curveF(baseWidth, e.pressure) });
    } else if ('cubbezto' in seg) {
      const bz = seg.cubbezto;
      const prev = flat[flat.length - 1].pos;
      const p1 = { x: bz.cp1[0], y: bz.cp1[1] };
      const p2 = { x: bz.cp2[0], y: bz.cp2[1] };
      const p3 = { x: bz.end.pos[0], y: bz.end.pos[1] };
      const chord = dist(prev, p3);
      const approx = dist(prev, p1) + dist(p1, p2) + dist(p2, p3);
      const len = (2 * chord + approx) / 3;
      const n = Math.max(2, Math.min(7, Math.ceil(len / 10)));
      const wStart = flat[flat.length - 1].width;
      const wEnd = curveF(baseWidth, bz.end.pressure);
      for (let i = 1; i <= n; i++) {
        const t = i / n;
        flat.push({ pos: bezPts(prev, p1, p2, p3, t), width: lerp(wStart, wEnd, t) });
      }
    } else if ('quadbezto' in seg) {
      const bz = seg.quadbezto;
      const prev = flat[flat.length - 1].pos;
      const cp = { x: bz.cp[0], y: bz.cp[1] };
      const p2 = { x: bz.end.pos[0], y: bz.end.pos[1] };
      const chord = dist(prev, p2);
      const approx = dist(prev, cp) + dist(cp, p2);
      const len = (2 * chord + approx) / 3;
      const n = Math.max(2, Math.min(7, Math.ceil(len / 10)));
      const wStart = flat[flat.length - 1].width;
      const wEnd = curveF(baseWidth, bz.end.pressure);
      for (let i = 1; i <= n; i++) {
        const t = i / n;
        const u = 1 - t;
        const pt = {
          x: u * u * prev.x + 2 * u * t * cp.x + t * t * p2.x,
          y: u * u * prev.y + 2 * u * t * cp.y + t * t * p2.y,
        };
        flat.push({ pos: pt, width: lerp(wStart, wEnd, t) });
      }
    }
  }

  if (flat.length < 2) return [];

  // Monotonic cumulative arc length array
  const cum: number[] = [0];
  for (let i = 1; i < flat.length; i++) cum.push(cum[i - 1] + dist(flat[i - 1].pos, flat[i].pos));
  const total = cum[flat.length - 1];
  if (total < 1e-6) return [];

  // Speed proxy calculated from raw event spacing
  const spacings: number[] = [];
  for (let i = 1; i < flat.length; i++) spacings.push(Math.max(cum[i] - cum[i - 1], 1e-6));
  const sorted = [...spacings].sort((a, b) => a - b);
  const median = sorted[Math.floor(sorted.length / 2)] || 1;

  // ABSOLUTE arc-length walk: s = 0, step, 2*step, 3*step ...
  const out: PPoint[] = [];
  const step = Math.max(0.5, arcStep);
  let segIdx = 1;

  for (let s = 0; s <= total; s += step) {
    while (segIdx < flat.length - 1 && cum[segIdx] < s) {
      segIdx++;
    }
    const s0 = cum[segIdx - 1];
    const s1 = cum[segIdx];
    const t = s1 > s0 ? (s - s0) / (s1 - s0) : 0;
    const a = flat[segIdx - 1];
    const b = flat[segIdx];
    out.push({
      pos: { x: lerp(a.pos.x, b.pos.x, t), y: lerp(a.pos.y, b.pos.y, t) },
      width: Math.max(0.1, lerp(a.width, b.width, t)),
      speed: Math.max(0.05, Math.min(4, (cum[segIdx] - cum[segIdx - 1]) / median)),
    });
  }

  // Trailing end point guarantee: always capture the stroke tip
  const lastSampleDist = total - (out.length > 0 ? (out.length - 1) * step : 0);
  if (lastSampleDist > 0.4 || out.length < 2) {
    const lastFlat = flat[flat.length - 1];
    out.push({
      pos: { x: lastFlat.pos.x, y: lastFlat.pos.y },
      width: lastFlat.width,
      speed: (cum[cum.length - 1] - cum[cum.length - 2]) / median,
    });
  }

  // Short stroke guard: ensure at least 2 points for downstream direction vectors
  if (out.length === 1 && flat.length >= 2) {
    out.push({
      pos: { x: flat[1].pos.x, y: flat[1].pos.y },
      width: flat[1].width,
      speed: 1,
    });
  }

  return out;
}

// ── Filbert Round Dome vs Flat Chisel Cap Helper ─────────────────────────────

function filbertDomeOffset(u: number, w: number, totalArc: number, isStraight: boolean): number {
  if (isStraight) return 0;
  const effectiveDepth = Math.min(w * 0.5, totalArc / 2.2);
  return (1 - Math.sqrt(Math.max(0, 1 - u * u))) * effectiveDepth;
}

// ── VARIANT 1: Artistic Dry Rake (Filbert Oil Hybrid) ───────────────────────

export function renderDryRake(ctx: CanvasRenderingContext2D, path: PenPath, opts: PrototypeOpts) {
  const w = opts.stroke_width ?? 8;
  const seed = opts.seed ?? 12345;
  const isStraight = opts.line_cap === 'straight';
  const arcStep = Math.max(1.8, w * 0.18);
  const pts = prepareSamples(path, w, opts.pressure_curve ?? 'const', arcStep);
  if (pts.length < 2) return;

  const cumArcs: number[] = [0];
  for (let i = 1; i < pts.length; i++) {
    cumArcs.push(cumArcs[i - 1] + dist(pts[i - 1].pos, pts[i].pos));
  }
  const totalArc = cumArcs[cumArcs.length - 1];

  const tuftOffsets = [
    -0.92, -0.78, -0.62,
    -0.40, -0.22,
    -0.08, 0.05, 0.14,
    0.32, 0.48,
    0.68, 0.82, 0.94,
    0.0,
  ];
  const nTufts = tuftOffsets.length;
  const tuftBaseWidth = Math.max(0.6, (w / nTufts) * 1.85);
  const dryCellSize = Math.max(4, w * 0.45);

  const dirs: Vec2[] = [];
  const perps: Vec2[] = [];
  for (let i = 0; i < pts.length; i++) {
    let d: Vec2;
    if (i === 0) d = norm(sub(pts[1].pos, pts[0].pos));
    else if (i === pts.length - 1) d = norm(sub(pts[i].pos, pts[i - 1].pos));
    else d = norm(add(sub(pts[i].pos, pts[i - 1].pos), sub(pts[i + 1].pos, pts[i].pos)));
    dirs.push(d);
    perps.push(perp(d));
  }

  ctx.lineCap = isStraight ? 'butt' : 'round';
  ctx.lineJoin = 'round';

  const pathCore = new Path2D();
  const pathOuter = new Path2D();

  for (let b = 0; b < nTufts; b++) {
    const u = tuftOffsets[b];
    const isCore = Math.abs(u) < 0.55;
    const targetPath = isCore ? pathCore : pathOuter;

    const dome = filbertDomeOffset(u, w, totalArc, isStraight);
    const sStart = dome;
    const sEnd = Math.max(sStart + 0.1, totalArc - dome);

    const tuftSeed = (seed + b * 2654435761) >>> 0;
    let drawing = false;

    for (let i = 0; i < pts.length; i++) {
      const s = cumArcs[i];
      if (s < sStart && i < pts.length - 1) continue;
      if (s > sEnd && drawing) {
        // Interpolate end point at exact sEnd
        const prevS = i > 0 ? cumArcs[i - 1] : 0;
        const t = s > prevS ? (sEnd - prevS) / (s - prevS) : 0;
        const pInterp = add(pts[i - 1].pos, scale(sub(pts[i].pos, pts[i - 1].pos), t));
        const perpInterp = norm(add(perps[i - 1], scale(sub(perps[i], perps[i - 1]), t)));
        const wInterp = lerp(pts[i - 1].width, pts[i].width, t);
        const pt = add(pInterp, scale(perpInterp, u * (wInterp / 2)));
        targetPath.lineTo(pt.x, pt.y);
        break;
      }

      // Dry-brush skip chatter
      const speedDry = Math.max(0, pts[i].speed - 0.85) * 0.32;
      const dryNoise = hash01(tuftSeed, Math.floor(s / dryCellSize));
      const isDry = dryNoise < (0.05 + speedDry + Math.abs(u) * 0.10);

      if (isDry && i > 0 && i < pts.length - 1 && s > sStart + 2 && s < sEnd - 2) {
        drawing = false;
        continue;
      }

      const wobble = valueNoise(tuftSeed, s / (w * 1.4)) * 0.18 * (1 - Math.abs(u) * 0.2);
      const halfW = (pts[i].width / 2);
      const latOffset = (u + wobble) * halfW;
      const p = add(pts[i].pos, scale(perps[i], latOffset));

      if (!drawing) {
        // If starting after sStart, interpolate exact start point
        if (i > 0 && cumArcs[i - 1] < sStart && s >= sStart) {
          const prevS = cumArcs[i - 1];
          const t = s > prevS ? (sStart - prevS) / (s - prevS) : 0;
          const pInterp = add(pts[i - 1].pos, scale(sub(pts[i].pos, pts[i - 1].pos), t));
          const perpInterp = norm(add(perps[i - 1], scale(sub(perps[i], perps[i - 1]), t)));
          const wInterp = lerp(pts[i - 1].width, pts[i].width, t);
          const pt = add(pInterp, scale(perpInterp, u * (wInterp / 2)));
          targetPath.moveTo(pt.x, pt.y);
        } else {
          targetPath.moveTo(p.x, p.y);
        }
        drawing = true;
      } else {
        targetPath.lineTo(p.x, p.y);
      }
    }
  }

  // Core tufts: rich, saturated stroke
  ctx.strokeStyle = rgba(opts.stroke_color, 0.92);
  ctx.lineWidth = tuftBaseWidth;
  ctx.stroke(pathCore);

  // Outer tufts: feathery dry-brush scratchiness
  ctx.strokeStyle = rgba(opts.stroke_color, 0.60);
  ctx.lineWidth = Math.max(0.45, tuftBaseWidth * 0.8);
  ctx.stroke(pathOuter);

  ctx.lineWidth = 1;
}

// ── VARIANT 2: Chunky Charcoal / Dry Chisel ──────────────────────────────────

const tipStampCache = new Map<string, HTMLCanvasElement>();
const MAX_STAMP_CACHE = 64;

function getOrCreateCharcoalStamp(color: { r: number; g: number; b: number; a: number }, seed: number): HTMLCanvasElement {
  const key = `${Math.round(color.r * 255)},${Math.round(color.g * 255)},${Math.round(color.b * 255)},${color.a}|${seed % 9}`;
  let stamp = tipStampCache.get(key);
  if (stamp) return stamp;

  if (tipStampCache.size >= MAX_STAMP_CACHE) {
    const firstKey = tipStampCache.keys().next().value;
    if (firstKey !== undefined) tipStampCache.delete(firstKey);
  }

  const sz = 128;
  const canvas = document.createElement('canvas');
  canvas.width = sz;
  canvas.height = sz;
  const sctx = canvas.getContext('2d')!;

  const cx = sz / 2;
  const cy = sz / 2;
  const baseR = sz * 0.44;

  const nClumps = 14;
  sctx.fillStyle = rgba(color, 0.96);

  for (let c = 0; c < nClumps; c++) {
    const u = (2 * c) / (nClumps - 1) - 1;
    const jitter = (hash01(seed, c * 5 + 1) * 2 - 1) * 0.12;
    const fx = cx + (u + jitter) * baseR;
    const clumpH = (0.35 + 0.65 * (1 - 0.25 * u * u)) * sz * 0.55;
    const clumpW = 3.5 + hash01(seed, c * 7 + 2) * 5.5;
    const fy = cy - clumpH / 2 + (hash01(seed, c * 11 + 3) * 2 - 1) * 4;

    sctx.fillStyle = rgba(color, 0.65 + 0.35 * hash01(seed, c * 13 + 4));
    sctx.fillRect(fx - clumpW / 2, fy, clumpW, clumpH);
  }

  sctx.globalCompositeOperation = 'destination-out';
  for (let v = 0; v < 22; v++) {
    const vx = cx + (hash01(seed, v * 17 + 101) * 2 - 1) * baseR * 0.85;
    const vy = cy + (hash01(seed, v * 19 + 103) * 2 - 1) * (baseR * 0.35);
    const vr = 2.0 + hash01(seed, v * 23 + 107) * 3.5;
    sctx.beginPath();
    sctx.arc(vx, vy, vr, 0, Math.PI * 2);
    sctx.fill();
  }
  sctx.globalCompositeOperation = 'source-over';

  tipStampCache.set(key, canvas);
  return canvas;
}

export function renderCharcoal(ctx: CanvasRenderingContext2D, path: PenPath, opts: PrototypeOpts) {
  const w = opts.stroke_width ?? 8;
  const seed = opts.seed ?? 12345;
  const stamp = getOrCreateCharcoalStamp(opts.stroke_color, seed);

  const spacing = Math.max(2.2, w * 0.18);
  const pts = prepareSamples(path, w, opts.pressure_curve ?? 'const', spacing);
  if (pts.length < 2) return;

  const sz = 128;
  const halfSz = sz / 2;

  for (let i = 0; i < pts.length; i++) {
    const p = pts[i];
    let tangent: Vec2;
    if (i === 0) tangent = norm(sub(pts[1].pos, pts[0].pos));
    else if (i === pts.length - 1) tangent = norm(sub(pts[i].pos, pts[i - 1].pos));
    else tangent = norm(sub(pts[i + 1].pos, pts[i - 1].pos));

    const angle = Math.atan2(tangent.y, tangent.x);
    const angleJitter = (hash01(seed, i * 7 + 13) * 2 - 1) * 0.07;
    const scaleFactor = (p.width * 1.35) / sz;

    ctx.save();
    ctx.translate(p.pos.x, p.pos.y);
    ctx.rotate(angle + Math.PI / 2 + angleJitter);
    ctx.scale(scaleFactor, scaleFactor);
    ctx.drawImage(stamp, -halfSz, -halfSz);
    ctx.restore();
  }
}

// ── VARIANT 3: Heavy Oil Bristle Ribbons (Winning Flagship Engine) ───────────
// 14 bold vector ribbons with smooth parabolic gradient (0.95 -> 0.86 -> 0.78),
// zero-jitter absolute arc-length sampling, and Filbert Dome vs Flat Chisel Caps.

export function renderRoughBristle(ctx: CanvasRenderingContext2D, path: PenPath, opts: PrototypeOpts) {
  const w = opts.stroke_width ?? 8;
  const seed = opts.seed ?? 12345;
  const isStraight = opts.line_cap === 'straight';
  const arcStep = Math.max(1.8, w * 0.20);
  const pts = prepareSamples(path, w, opts.pressure_curve ?? 'const', arcStep);
  if (pts.length < 2) return;

  const cumArcs: number[] = [0];
  for (let i = 1; i < pts.length; i++) {
    cumArcs.push(cumArcs[i - 1] + dist(pts[i - 1].pos, pts[i].pos));
  }
  const totalArc = cumArcs[cumArcs.length - 1];

  const nRibbons = 14;
  const cellSize = Math.max(4, w * 0.9);

  const dirs: Vec2[] = [];
  const perps: Vec2[] = [];
  for (let i = 0; i < pts.length; i++) {
    let d: Vec2;
    if (i === 0) d = norm(sub(pts[1].pos, pts[0].pos));
    else if (i === pts.length - 1) d = norm(sub(pts[i].pos, pts[i - 1].pos));
    else d = norm(add(sub(pts[i].pos, pts[i - 1].pos), sub(pts[i + 1].pos, pts[i].pos)));
    dirs.push(d);
    perps.push(perp(d));
  }

  ctx.lineCap = isStraight ? 'butt' : 'round';
  ctx.lineJoin = 'round';

  const pathCore = new Path2D();
  const pathMid = new Path2D();
  const pathOuter = new Path2D();

  for (let r = 0; r < nRibbons; r++) {
    const rSeed = (seed + r * 1013) >>> 0;
    const rawU = (2 * r) / (nRibbons - 1) - 1; // [-1, 1]
    const uJitter = (hash01(rSeed, 17) * 2 - 1) * (0.4 / nRibbons);
    const u = Math.max(-1, Math.min(1, rawU + uJitter));
    const absU = Math.abs(u);

    // Filbert dome offsets along arc-length
    const dome = filbertDomeOffset(u, w, totalArc, isStraight);
    const sStart = dome;
    const sEnd = Math.max(sStart + 0.1, totalArc - dome);

    let targetPath: Path2D;
    let isOuter = false;
    if (absU < 0.35) {
      targetPath = pathCore;
    } else if (absU < 0.70) {
      targetPath = pathMid;
    } else {
      targetPath = pathOuter;
      isOuter = true;
    }

    const wobbleScale = 0.20 * (1 + (isOuter ? 0.30 : 0));
    let drawing = false;

    for (let i = 0; i < pts.length; i++) {
      const s = cumArcs[i];
      if (s < sStart && i < pts.length - 1) continue;

      if (s > sEnd && drawing) {
        // Interpolate end point at exact sEnd
        const prevS = i > 0 ? cumArcs[i - 1] : 0;
        const t = s > prevS ? (sEnd - prevS) / (s - prevS) : 0;
        const pInterp = add(pts[i - 1].pos, scale(sub(pts[i].pos, pts[i - 1].pos), t));
        const perpInterp = norm(add(perps[i - 1], scale(sub(perps[i], perps[i - 1]), t)));
        const wInterp = lerp(pts[i - 1].width, pts[i].width, t);
        const pt = add(pInterp, scale(perpInterp, u * (wInterp / 2)));
        targetPath.lineTo(pt.x, pt.y);
        break;
      }

      // Organic edge fray skips on outer ribbons
      if (isOuter) {
        const skip = hash01(rSeed, Math.floor(s / (w * 0.6))) < 0.12;
        if (skip && i > 0 && i < pts.length - 1 && s > sStart + 2 && s < sEnd - 2) {
          drawing = false;
          continue;
        }
      }

      const wobble = valueNoise(rSeed, s / cellSize) * wobbleScale;
      const latOffset = (u + wobble) * (pts[i].width / 2);
      const p = add(pts[i].pos, scale(perps[i], latOffset));

      if (!drawing) {
        // Interpolate exact start point at sStart
        if (i > 0 && cumArcs[i - 1] < sStart && s >= sStart) {
          const prevS = cumArcs[i - 1];
          const t = s > prevS ? (sStart - prevS) / (s - prevS) : 0;
          const pInterp = add(pts[i - 1].pos, scale(sub(pts[i].pos, pts[i - 1].pos), t));
          const perpInterp = norm(add(perps[i - 1], scale(sub(perps[i], perps[i - 1]), t)));
          const wInterp = lerp(pts[i - 1].width, pts[i].width, t);
          const pt = add(pInterp, scale(perpInterp, u * (wInterp / 2)));
          targetPath.moveTo(pt.x, pt.y);
        } else {
          targetPath.moveTo(p.x, p.y);
        }
        drawing = true;
      } else {
        targetPath.lineTo(p.x, p.y);
      }
    }
  }

  const widthOuter = Math.max(0.45, (w / nRibbons) * 1.15);
  const widthMid = Math.max(0.55, (w / nRibbons) * 1.38);
  const widthCore = Math.max(0.65, (w / nRibbons) * 1.62);

  // Render 3 subtle gradient tiers (< 0.12ms total)
  ctx.strokeStyle = rgba(opts.stroke_color, 0.78);
  ctx.lineWidth = widthOuter;
  ctx.stroke(pathOuter);

  ctx.strokeStyle = rgba(opts.stroke_color, 0.86);
  ctx.lineWidth = widthMid;
  ctx.stroke(pathMid);

  ctx.strokeStyle = rgba(opts.stroke_color, 0.95);
  ctx.lineWidth = widthCore;
  ctx.stroke(pathCore);

  ctx.lineWidth = 1;
}

// ── VARIANT 4: Sumi-e / Manga Split-Nib Rake ─────────────────────────────────

export function renderSumiRake(ctx: CanvasRenderingContext2D, path: PenPath, opts: PrototypeOpts) {
  const w = opts.stroke_width ?? 8;
  const seed = opts.seed ?? 12345;
  const isStraight = opts.line_cap === 'straight';
  const arcStep = Math.max(1.8, w * 0.22);
  const pts = prepareSamples(path, w, opts.pressure_curve ?? 'const', arcStep);
  if (pts.length < 2) return;

  const cumArcs: number[] = [0];
  for (let i = 1; i < pts.length; i++) {
    cumArcs.push(cumArcs[i - 1] + dist(pts[i - 1].pos, pts[i].pos));
  }
  const totalArc = cumArcs[cumArcs.length - 1];

  const nBands = 6;
  const bandW = Math.max(0.65, (w / nBands) * 0.78);

  ctx.lineCap = isStraight ? 'butt' : 'round';
  ctx.lineJoin = 'round';
  ctx.strokeStyle = rgba(opts.stroke_color, 0.95);
  ctx.lineWidth = bandW;

  const pathRake = new Path2D();

  for (let r = 0; r < nBands; r++) {
    const u = (2 * r) / (nBands - 1) - 1;
    const dome = filbertDomeOffset(u, w, totalArc, isStraight);
    const sStart = dome;
    const sEnd = Math.max(sStart + 0.1, totalArc - dome);

    let drawing = false;

    for (let i = 0; i < pts.length; i++) {
      const s = cumArcs[i];
      if (s < sStart && i < pts.length - 1) continue;
      if (s > sEnd && drawing) break;

      let dir: Vec2;
      if (i === 0) dir = norm(sub(pts[1].pos, pts[0].pos));
      else if (i === pts.length - 1) dir = norm(sub(pts[i].pos, pts[i - 1].pos));
      else dir = norm(add(sub(pts[i].pos, pts[i - 1].pos), sub(pts[i + 1].pos, pts[i].pos)));
      const n = perp(dir);

      const jitter = valueNoise(seed ^ (r * 73), s / (w * 1.2)) * 0.12;
      const splay = Math.max(0, pts[i].speed - 1) * 0.35;
      const latOffset = (u * (1 + splay) + jitter) * (pts[i].width / 2);
      const p = add(pts[i].pos, scale(n, latOffset));

      if (!drawing) {
        pathRake.moveTo(p.x, p.y);
        drawing = true;
      } else {
        pathRake.lineTo(p.x, p.y);
      }
    }
  }

  ctx.stroke(pathRake);
  ctx.lineWidth = 1;
}

// ── VARIANT 5: Noise Hull (Contour Outline Displacement) ────────────────────

export function renderHull(ctx: CanvasRenderingContext2D, path: PenPath, opts: PrototypeOpts) {
  const w = opts.stroke_width ?? 6;
  const seed = opts.seed ?? 12345;
  const arcStep = Math.max(2, w * 0.35);
  const pts = prepareSamples(path, w, opts.pressure_curve ?? 'const', arcStep);
  if (pts.length < 2) return;

  const cellSize = Math.max(2, w * 0.55);
  const left: Vec2[] = [];
  const right: Vec2[] = [];
  let cumArc = 0;

  for (let i = 0; i < pts.length; i++) {
    const p = pts[i];
    if (i > 0) cumArc += dist(pts[i - 1].pos, p.pos);
    let dir: Vec2;
    if (i === 0) dir = norm(sub(pts[1].pos, pts[0].pos));
    else if (i === pts.length - 1) dir = norm(sub(pts[pts.length - 1].pos, pts[pts.length - 2].pos));
    else dir = norm(add(sub(p.pos, pts[i - 1].pos), sub(pts[i + 1].pos, p.pos)));
    const n = perp(dir);

    const arc = cumArc / cellSize;
    const splay = (p.speed - 1) * 1.2;
    const amp = 0.12 + 0.35 * Math.max(0, Math.min(1, splay));
    const noiseL = valueNoise(seed, arc * 1.0 + 0.5);
    const noiseR = valueNoise(seed, arc * 1.0 - 0.5);
    const halfW = Math.max(0.1, p.width / 2) * (1 + 0.18 * Math.max(0, Math.min(1, splay)));

    left.push(add(p.pos, scale(n, halfW * (1 + noiseL * amp))));
    right.push(sub(p.pos, scale(n, halfW * (1 + noiseR * amp))));
  }

  ctx.beginPath();
  ctx.moveTo(right[0].x, right[0].y);
  for (let i = 1; i < left.length; i++) ctx.lineTo(left[i].x, left[i].y);
  for (let i = right.length - 1; i >= 0; i--) ctx.lineTo(right[i].x, right[i].y);
  ctx.closePath();
  ctx.fillStyle = rgba(opts.stroke_color);
  ctx.fill();
}

// ── Dispatcher ───────────────────────────────────────────────────────────────

export function renderTexturedPrototype(
  ctx: CanvasRenderingContext2D,
  path: PenPath,
  opts: PrototypeOpts,
  kind: TexturedPrototypeKind,
) {
  switch (kind) {
    case 'roughbristle':
    case 'corefringe':
      renderRoughBristle(ctx, path, opts);
      break;
    case 'dryrake':
    case 'bristles':
      renderDryRake(ctx, path, opts);
      break;
    case 'charcoal':
    case 'drybrush':
    case 'grain':
      renderCharcoal(ctx, path, opts);
      break;
    case 'sumirake':
    case 'rake':
    case 'chalk':
      renderSumiRake(ctx, path, opts);
      break;
    case 'hull':
      renderHull(ctx, path, opts);
      break;
    case 'sprite':
    default:
      break;
  }
}
