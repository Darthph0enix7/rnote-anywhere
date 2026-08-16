// Prototype alternative renderers for the textured brush.
// A/B-testing prototypes — all take the same (ctx, path, opts) contract as the
// sprite renderer and draw in doc space (ctx already camera-transformed).
// Deterministic per (seed, geometry): same stroke → same result every render.

import type { PenPath, PressureCurve } from '@/types/rnote';
import type { Vec2 } from '@/utils/geometry';

// ── Types ───────────────────────────────────────────────────────────────────

export type TexturedPrototypeKind = 'sprite' | 'hull' | 'bristles' | 'corefringe' | 'grain';

export interface PrototypeOpts {
  stroke_width: number;
  stroke_color: { r: number; g: number; b: number; a: number };
  seed?: number;
  density?: number;
  distribution?: string;
  pressure_curve?: PressureCurve;
}

// ── Small math helpers (local copies; avoid cross-module coupling) ─────────

interface PPoint {
  pos: Vec2;
  width: number;
  speed: number; // event-density speed proxy (≈ pointer speed, time-uniform events)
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

// Deterministic integer hash → [0,1)
function hash01(seed: number, i: number): number {
  let h = (seed ^ Math.imul(i + 1, 0x9e3779b9)) >>> 0;
  h = Math.imul(h ^ (h >>> 16), 0x85ebca6b);
  h = Math.imul(h ^ (h >>> 13), 0xc2b2ae35);
  h ^= h >>> 16;
  return (h >>> 0) / 4294967296;
}

// 1D value noise in [-1,1], cell = 1.0, smoothstep-interpolated → smooth organic edge
function valueNoise(seed: number, t: number): number {
  const cell = Math.floor(t);
  const f = t - cell;
  const u = f * f * (3 - 2 * f);
  const a = hash01(seed, cell) * 2 - 1;
  const b = hash01(seed, cell + 1) * 2 - 1;
  return a + (b - a) * u;
}

function rgba(c: { r: number; g: number; b: number; a: number }, alphaScale = 1): string {
  return `rgba(${Math.round(c.r * 255)},${Math.round(c.g * 255)},${Math.round(c.b * 255)},${c.a * alphaScale})`;
}

// ── Common pipeline: flatten → speed → arc-length resample ─────────────────
//
// The prototype renderers need points at uniform ARC LENGTH (not event
// density) so the texture frequency is independent of drawing speed.
// Speed is estimated from event-density sample spacing (≈ pointer speed).

export function prepareSamples(
  path: PenPath,
  baseWidth: number,
  curve: PressureCurve,
  arcStep: number,
): PPoint[] {
  // flattenPenPath lives in BrushStrokeRenderer; we re-implement a minimal
  // flatten here so prototypes stay self-contained and never touch the
  // sprite machinery. lineto-only plus bezier eval.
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

  // cumulative arc length
  const cum: number[] = [0];
  for (let i = 1; i < flat.length; i++) cum.push(cum[i - 1] + dist(flat[i - 1].pos, flat[i].pos));
  const total = cum[flat.length - 1];
  if (total < 1e-6) return [];

  // speed proxy: local event spacing, normalized by median
  const spacings: number[] = [];
  for (let i = 1; i < flat.length; i++) spacings.push(Math.max(cum[i] - cum[i - 1], 1e-6));
  const sorted = [...spacings].sort((a, b) => a - b);
  const median = sorted[Math.floor(sorted.length / 2)] || 1;

  // resample at uniform arc step
  const out: PPoint[] = [];
  const nPts = Math.max(2, Math.floor(total / arcStep) + 1);
  for (let k = 0; k < nPts; k++) {
    const s = Math.min(total, (k * total) / (nPts - 1));
    // find segment
    let i = 1;
    while (i < flat.length - 1 && cum[i] < s) i++;
    const s0 = cum[i - 1], s1 = cum[i];
    const t = s1 > s0 ? (s - s0) / (s1 - s0) : 0;
    const a = flat[i - 1], b = flat[i];
    out.push({
      pos: { x: lerp(a.pos.x, b.pos.x, t), y: lerp(a.pos.y, b.pos.y, t) },
      width: Math.max(0.1, lerp(a.width, b.width, t)),
      speed: Math.max(0.05, Math.min(4, (cum[i] - cum[i - 1]) / median)),
    });
  }
  return out;
}

// ── Prototype A: perturbed-normal hull ──────────────────────────────────────
// Single closed contour; normal offsets perturbed by arc-length value noise,
// amplitude modulated by velocity (splay). One fill() per stroke.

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
    const splay = (p.speed - 1) * 1.2; // fast → rougher/wider
    const amp = 0.12 + 0.35 * Math.max(0, Math.min(1, splay));
    const noiseL = valueNoise(seed, arc * 1.0 + 0.5);
    const noiseR = valueNoise(seed, arc * 1.0 - 0.5);
    const halfW = Math.max(0.1, p.width / 2) * (1 + 0.18 * Math.max(0, Math.min(1, splay)));

    left.push(add(p.pos, scale(n, halfW * (1 + noiseL * amp))));
    right.push(sub(p.pos, scale(n, halfW * (1 + noiseR * amp))));
  }

  ctx.beginPath();
  ctx.moveTo(right[0].x, right[0].y);
  // flat-ish caps with slight noise taper
  const startDir = norm(sub(pts[1].pos, pts[0].pos));
  const startPerp = perp(startDir);
  const capR = Math.max(0.1, pts[0].width / 2);
  const capArc = Math.atan2(startPerp.y, startPerp.x);
  ctx.arc(pts[0].pos.x, pts[0].pos.y, capR, capArc + Math.PI / 2, capArc - Math.PI / 2, false);
  for (let i = 1; i < left.length; i++) ctx.lineTo(left[i].x, left[i].y);
  const endDir = norm(sub(pts[pts.length - 1].pos, pts[pts.length - 2].pos));
  const endPerp = perp(endDir);
  const capArc2 = Math.atan2(endPerp.y, endPerp.x);
  ctx.arc(pts[pts.length - 1].pos.x, pts[pts.length - 1].pos.y, Math.max(0.1, pts[pts.length - 1].width / 2), capArc2 - Math.PI / 2, capArc2 + Math.PI / 2, false);
  for (let i = right.length - 1; i >= 0; i--) ctx.lineTo(right[i].x, right[i].y);
  ctx.closePath();
  ctx.fillStyle = rgba(opts.stroke_color);
  ctx.fill();
}

// ── Prototype B: bristles ───────────────────────────────────────────────────
// N parallel sub-paths, each with a fixed lateral offset + arc-length wobble,
// stroked at small width. Reads as bundled fibers. N stroke() calls.

export function renderBristles(ctx: CanvasRenderingContext2D, path: PenPath, opts: PrototypeOpts) {
  const w = opts.stroke_width ?? 6;
  const seed = opts.seed ?? 12345;
  const arcStep = Math.max(2, w * 0.3);
  const pts = prepareSamples(path, w, opts.pressure_curve ?? 'const', arcStep);
  if (pts.length < 2) return;

  const nBristles = 7;
  const cellSize = Math.max(2, w * 0.8);

  // precompute per-point dir/perp
  const dirs: Vec2[] = [];
  for (let i = 0; i < pts.length; i++) {
    if (i === 0) dirs.push(norm(sub(pts[1].pos, pts[0].pos)));
    else if (i === pts.length - 1) dirs.push(norm(sub(pts[i].pos, pts[i - 1].pos)));
    else dirs.push(norm(add(sub(pts[i].pos, pts[i - 1].pos), sub(pts[i + 1].pos, pts[i].pos))));
  }

  ctx.lineCap = 'round';
  ctx.lineJoin = 'round';

  for (let b = 0; b < nBristles; b++) {
    const latOffset = (hash01(seed, b * 3 + 11) * 2 - 1) * 0.65; // fixed per bristle
    const bw = Math.max(0.35, (w / (nBristles * 0.8)) * (0.6 + 0.7 * hash01(seed, b * 7 + 3)));
    ctx.beginPath();
    let cumArc = 0;
    for (let i = 0; i < pts.length; i++) {
      if (i > 0) cumArc += dist(pts[i - 1].pos, pts[i].pos);
      const wobble = valueNoise(seed, cumArc / cellSize + b * 0.173) * 0.3;
      const splay = Math.max(0, Math.min(1, (pts[i].speed - 1) * 0.8));
      const off = (latOffset + wobble) * (pts[i].width / 2) * (1 + 0.35 * splay);
      const p = add(pts[i].pos, scale(perp(dirs[i]), off));
      if (i === 0) ctx.moveTo(p.x, p.y);
      else ctx.lineTo(p.x, p.y);
    }
    ctx.strokeStyle = rgba(opts.stroke_color, 0.85);
    ctx.lineWidth = bw;
    ctx.stroke();
  }
  ctx.lineWidth = 1;
}

// ── Prototype C: solid core + sparse edge fringe ────────────────────────────
// A smooth hull fill (wet core) + short ink spurs jutting from the edge at
// arc-length intervals. 2-3 canvas ops total. O(perimeter) fringe.

export function renderCoreFringe(ctx: CanvasRenderingContext2D, path: PenPath, opts: PrototypeOpts) {
  const w = opts.stroke_width ?? 6;
  const seed = opts.seed ?? 12345;
  const arcStep = Math.max(2, w * 0.35);
  const pts = prepareSamples(path, w, opts.pressure_curve ?? 'const', arcStep);
  if (pts.length < 2) return;

  // core: smooth variable-width hull
  const left: Vec2[] = [];
  const right: Vec2[] = [];
  for (let i = 0; i < pts.length; i++) {
    let dir: Vec2;
    if (i === 0) dir = norm(sub(pts[1].pos, pts[0].pos));
    else if (i === pts.length - 1) dir = norm(sub(pts[i].pos, pts[i - 1].pos));
    else dir = norm(add(sub(pts[i].pos, pts[i - 1].pos), sub(pts[i + 1].pos, pts[i].pos)));
    const n = perp(dir);
    const halfW = Math.max(0.1, pts[i].width / 2);
    left.push(add(pts[i].pos, scale(n, halfW)));
    right.push(sub(pts[i].pos, scale(n, halfW)));
  }

  ctx.beginPath();
  ctx.moveTo(right[0].x, right[0].y);
  for (let i = 1; i < left.length; i++) ctx.lineTo(left[i].x, left[i].y);
  for (let i = right.length - 1; i >= 0; i--) ctx.lineTo(right[i].x, right[i].y);
  ctx.closePath();
  ctx.fillStyle = rgba(opts.stroke_color, 0.88);
  ctx.fill();

  // fringe: one path of short spur segments along the edge
  const spurStep = Math.max(6, w * 0.9);
  ctx.beginPath();
  let nextSpur = spurStep;
  let cumArc = 0;
  for (let i = 0; i < pts.length; i++) {
    if (i > 0) cumArc += dist(pts[i - 1].pos, pts[i].pos);
    if (cumArc < nextSpur) continue;
    nextSpur = cumArc + spurStep;

    const dir = i === 0 ? norm(sub(pts[1].pos, pts[0].pos))
      : i === pts.length - 1 ? norm(sub(pts[i].pos, pts[i - 1].pos))
      : norm(add(sub(pts[i].pos, pts[i - 1].pos), sub(pts[i + 1].pos, pts[i].pos)));
    const n = perp(dir);
    const halfW = Math.max(0.1, pts[i].width / 2);
    const side = hash01(seed, i) > 0.5 ? 1 : -1;
    const jitter = (hash01(seed, i * 5 + 1) * 2 - 1) * 0.5;
    const spurLen = w * (0.25 + 0.5 * hash01(seed, i * 3 + 2)) * (1 + 0.4 * Math.max(0, pts[i].speed - 1));
    const dirJ = norm(add(n, scale(dir, jitter)));
    const start = add(pts[i].pos, scale(n, halfW * side));
    const end = add(start, scale(dirJ, spurLen));
    ctx.moveTo(start.x, start.y);
    ctx.lineTo(end.x, end.y);
  }
  ctx.strokeStyle = rgba(opts.stroke_color, 0.9);
  ctx.lineWidth = Math.max(0.6, w * 0.12);
  ctx.lineCap = 'round';
  ctx.stroke();
  ctx.lineWidth = 1;
}

// ── Prototype D: hull + grain pattern fill ──────────────────────────────────
// Same perturbed hull, then a seeded speckle pattern fills the hull interior
// (paper-tooth look). Grain tile cached per (seed,color).

const grainTileCache = new Map<string, HTMLCanvasElement>();
const GRAIN_TILE_CACHE_MAX = 300;

function grainTile(seed: number, c: { r: number; g: number; b: number; a: number }): HTMLCanvasElement {
  const key = `${seed}|${c.r}|${c.g}|${c.b}`;
  const cached = grainTileCache.get(key);
  if (cached) return cached;
  if (grainTileCache.size >= GRAIN_TILE_CACHE_MAX) {
    // prototype guard: each stroke has a unique seed → bound the cache
    const firstKey = grainTileCache.keys().next().value;
    if (firstKey !== undefined) grainTileCache.delete(firstKey);
  }

  const size = 96;
  const tile = document.createElement('canvas');
  tile.width = size;
  tile.height = size;
  const tctx = tile.getContext('2d')!;
  const n = 900;
  for (let i = 0; i < n; i++) {
    const x = hash01(seed, i * 2 + 41) * size;
    const y = hash01(seed, i * 2 + 43) * size;
    const a = hash01(seed, i * 2 + 47) * 0.28;
    const r = 0.3 + hash01(seed, i * 2 + 53) * 0.8;
    tctx.fillStyle = `rgba(${Math.round(c.r * 255)},${Math.round(c.g * 255)},${Math.round(c.b * 255)},${a})`;
    tctx.beginPath();
    tctx.arc(x, y, r, 0, Math.PI * 2);
    tctx.fill();
  }
  grainTileCache.set(key, tile);
  return tile;
}

export function renderGrain(ctx: CanvasRenderingContext2D, path: PenPath, opts: PrototypeOpts) {
  const w = opts.stroke_width ?? 6;
  const seed = opts.seed ?? 12345;
  const arcStep = Math.max(2, w * 0.4);
  const pts = prepareSamples(path, w, opts.pressure_curve ?? 'const', arcStep);
  if (pts.length < 2) return;

  // build hull path once (Path2D reused for fill + pattern fill)
  const hull = new Path2D();
  const left: Vec2[] = [];
  const right: Vec2[] = [];
  let cumArc = 0;
  const cellSize = Math.max(2, w * 0.6);

  for (let i = 0; i < pts.length; i++) {
    const p = pts[i];
    if (i > 0) cumArc += dist(pts[i - 1].pos, p.pos);
    let dir: Vec2;
    if (i === 0) dir = norm(sub(pts[1].pos, pts[0].pos));
    else if (i === pts.length - 1) dir = norm(sub(pts[i].pos, pts[i - 1].pos));
    else dir = norm(add(sub(p.pos, pts[i - 1].pos), sub(pts[i + 1].pos, p.pos)));
    const n = perp(dir);
    const amp = 0.1 + 0.3 * Math.max(0, Math.min(1, (p.speed - 1) * 1.2));
    const halfW = Math.max(0.1, p.width / 2);
    const noiseL = valueNoise(seed, (cumArc / cellSize) + 0.5);
    const noiseR = valueNoise(seed, (cumArc / cellSize) - 0.5);
    left.push(add(p.pos, scale(n, halfW * (1 + noiseL * amp))));
    right.push(sub(p.pos, scale(n, halfW * (1 + noiseR * amp))));
  }

  hull.moveTo(right[0].x, right[0].y);
  for (let i = 1; i < left.length; i++) hull.lineTo(left[i].x, left[i].y);
  for (let i = right.length - 1; i >= 0; i--) hull.lineTo(right[i].x, right[i].y);
  hull.closePath();

  ctx.fillStyle = rgba(opts.stroke_color, 0.92);
  ctx.fill(hull);

  const tile = grainTile(seed, opts.stroke_color);
  const pattern = ctx.createPattern(tile, 'repeat');
  if (pattern) {
    ctx.fillStyle = pattern;
    ctx.fill(hull);
  }
}

// ── Dispatcher ──────────────────────────────────────────────────────────────

export function renderTexturedPrototype(
  ctx: CanvasRenderingContext2D,
  path: PenPath,
  opts: PrototypeOpts,
  kind: TexturedPrototypeKind,
) {
  switch (kind) {
    case 'hull': renderHull(ctx, path, opts); break;
    case 'bristles': renderBristles(ctx, path, opts); break;
    case 'corefringe': renderCoreFringe(ctx, path, opts); break;
    case 'grain': renderGrain(ctx, path, opts); break;
    case 'sprite':
    default: break; // handled by the sprite renderer in BrushStrokeRenderer
  }
}
