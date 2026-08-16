// TexturePrototypes — textured brush technique prototypes (v1, 2026-08-16)
// ES module (web/package.json has "type": "module"): browser imports it via
// `<script type="module">`, node tests via `await import()`. Prototype only —
// not wired into the app. Techniques:
//   1. hull        — perturbed-normal vector hull, single fill (recommended)
//   2. bristles    — N jittered sub-paths stroked at low width
//   3. coreFringe  — solid hull + sparse crisp fringe stamps on the edge
//   4. ellipseAtlas— pre-baked rotated ellipse sprites, 1 drawImage per dot
// All use arc-length-parameterized deterministic noise (valueNoise over a
// seeded integer hash) so texture frequency is stable regardless of pointer
// rate — no clumping on slow strokes, no gaps on fast ones.

// ---- deterministic hash / value noise (same seed → same output) ----
export function hashInt(n, seed) {
  let x = (Math.imul(n, 0x9e3779b9) ^ Math.imul(seed + 0x85ebca6b, 0x27d4eb2f)) >>> 0;
  x ^= x >>> 16;
  x = Math.imul(x, 0x7feb352d) >>> 0;
  x ^= x >>> 15;
  x = Math.imul(x, 0x846ca68b) >>> 0;
  x ^= x >>> 16;
  return x / 4294967296;
}
export function valueNoise(x, seed) {
  const i = Math.floor(x);
  const f = x - i;
  const a = hashInt(i, seed);
  const b = hashInt(i + 1, seed);
  return a + (b - a) * (f * f * (3 - 2 * f)); // smoothstep interp
}

// ---- stroke geometry helpers ----
function dist(ax, ay, bx, by) { return Math.hypot(bx - ax, by - ay); }

// arc lengths, speeds (px/frame at 60Hz), smoothed
export function strokeMetrics(pts, times) {
  const n = pts.length;
  const arc = new Float64Array(n);
  const spd = new Float64Array(n);
  arc[0] = 0; spd[0] = 0;
  for (let i = 1; i < n; i++) {
    const d = dist(pts[i][0], pts[i][1], pts[i - 1][0], pts[i - 1][1]);
    arc[i] = arc[i - 1] + d;
    const dt = Math.max(8, times[i] - times[i - 1]); // ms, floored
    spd[i] = (d / dt) * 16.7; // normalized to px/frame
  }
  // EMA smoothing of speeds
  for (let i = 1; i < n; i++) spd[i] = spd[i] * 0.35 + spd[i - 1] * 0.65;
  return { arc, spd };
}

// tangent & normal at point i (central difference)
export function tangentAt(pts, i, n) {
  const a = pts[Math.max(0, i - 1)], b = pts[Math.min(n - 1, i + 1)];
  let tx = b[0] - a[0], ty = b[1] - a[1];
  const l = Math.hypot(tx, ty) || 1;
  return [tx / l, ty / l];
}
export function normalOf(t) { return [-t[1], t[0]]; }

export function splayFactor(spd, i, slow, fast) {
  // slow drawing → tight (wet clump); fast → spread (dry striation)
  const v = spd[i];
  if (v <= slow) return 0.75;
  if (v >= fast) return 1.9;
  return 0.75 + (1.15 * (v - slow)) / (fast - slow);
}

// ---- Technique 1: perturbed-normal vector hull (single fill) ----
// One closed path: left/right edges offset from the centerline, each
// offset distance perturbed by arc-length noise. One ctx.fill() total.
export function hullRender(ctx, pts, times, seed, width) {
  const n = pts.length;
  if (n < 2) return;
  const { arc, spd } = strokeMetrics(pts, times);
  const baseR = width / 2;
  const left = new Array(n), right = new Array(n);
  const rAt = new Array(n);
  const freq = 0.07; // noise features per px of arc length
  const amp = baseR * 0.85; // edge raggedness amplitude

  for (let i = 0; i < n; i++) {
    const t = tangentAt(pts, i, n);
    const nn = normalOf(t);
    const splay = splayFactor(spd, i, 1.5, 10);
    const r = baseR * splay;
    rAt[i] = r;
    const pn = (valueNoise(arc[i] * freq, seed) - 0.5) * 2 * amp;
    const off = r + pn;
    left[i] = [pts[i][0] + nn[0] * off, pts[i][1] + nn[1] * off];
    right[i] = [pts[i][0] - nn[0] * off, pts[i][1] - nn[1] * off];
  }

  // cap front points (approximate semicircle ends)
  const t0 = tangentAt(pts, 0, n), tn = tangentAt(pts, n - 1, n);
  const front0 = [pts[0][0] + t0[0] * rAt[0], pts[0][1] + t0[1] * rAt[0]];
  const frontN = [pts[n - 1][0] + tn[0] * rAt[n - 1], pts[n - 1][1] + tn[1] * rAt[n - 1]];

  ctx.beginPath();
  ctx.moveTo(front0[0], front0[1]);
  ctx.lineTo(left[0][0], left[0][1]);
  for (let i = 1; i < n; i++) ctx.lineTo(left[i][0], left[i][1]);
  ctx.lineTo(frontN[0], frontN[1]);
  for (let i = n - 1; i >= 0; i--) ctx.lineTo(right[i][0], right[i][1]);
  ctx.closePath();
  ctx.fill();
}

// ---- Technique 2: bristle sub-paths ----
// N parallel paths offset laterally with per-bristle jitter; each stroked
// at low width with round caps/joins. Cost = N × normal stroke.
export function bristlesRender(ctx, pts, times, seed, width) {
  const n = pts.length;
  if (n < 2) return;
  const { arc, spd } = strokeMetrics(pts, times);
  const N = 7;
  const avgSpd = spd[n - 1];
  const splay = 0.8 + 0.9 * Math.min(1, avgSpd / 8);
  const baseW = Math.max(0.5, (width / N) * 1.25);
  ctx.lineCap = 'round';
  ctx.lineJoin = 'round';
  for (let b = 0; b < N; b++) {
    const lat = ((b / (N - 1)) - 0.5) * width * splay;
    const trimEnd = b % 3; // frayed tips
    ctx.lineWidth = b === Math.floor(N / 2) ? baseW * 1.35 : baseW;
    ctx.globalAlpha = b === Math.floor(N / 2) ? 1 : 0.85;
    ctx.beginPath();
    let started = false;
    for (let i = 0; i < n - trimEnd; i++) {
      const t = tangentAt(pts, i, n);
      const nn = normalOf(t);
      const jit = (valueNoise(arc[i] * 0.1 + b * 13.7, seed) - 0.5) * 1.6;
      const ox = pts[i][0] + nn[0] * (lat + jit);
      const oy = pts[i][1] + nn[1] * (lat + jit);
      if (!started) { ctx.moveTo(ox, oy); started = true; }
      else ctx.lineTo(ox, oy);
    }
    ctx.stroke();
  }
  ctx.globalAlpha = 1;
}

// ---- Technique 3: solid hull + crisp fringe stamps ----
// Smooth hull fill (no perturbation) + sparse solid square stamps just off
// the edge, gated by deterministic noise. O(perimeter), not O(area).
export function coreFringeRender(ctx, pts, times, seed, width) {
  const n = pts.length;
  if (n < 2) return;
  const { arc, spd } = strokeMetrics(pts, times);
  const baseR = width / 2;
  const left = new Array(n), right = new Array(n), rAt = new Array(n);
  for (let i = 0; i < n; i++) {
    const t = tangentAt(pts, i, n);
    const nn = normalOf(t);
    const splay = splayFactor(spd, i, 1.5, 10);
    const r = baseR * splay;
    rAt[i] = r;
    left[i] = [pts[i][0] + nn[0] * r, pts[i][1] + nn[1] * r];
    right[i] = [pts[i][0] - nn[0] * r, pts[i][1] - nn[1] * r];
  }
  const t0 = tangentAt(pts, 0, n), tn = tangentAt(pts, n - 1, n);
  const front0 = [pts[0][0] + t0[0] * rAt[0], pts[0][1] + t0[1] * rAt[0]];
  const frontN = [pts[n - 1][0] + tn[0] * rAt[n - 1], pts[n - 1][1] + tn[1] * rAt[n - 1]];
  ctx.beginPath();
  ctx.moveTo(front0[0], front0[1]);
  ctx.lineTo(left[0][0], left[0][1]);
  for (let i = 1; i < n; i++) ctx.lineTo(left[i][0], left[i][1]);
  ctx.lineTo(frontN[0], frontN[1]);
  for (let i = n - 1; i >= 0; i--) ctx.lineTo(right[i][0], right[i][1]);
  ctx.closePath();
  ctx.fill();

  // fringe: sparse crisp stamps near the edge, arc-length spaced
  const step = 3;
  const total = arc[n - 1];
  for (let s = 0; s <= total; s += step) {
    const h = valueNoise(s * 0.1, seed);
    if (h > 0.5) continue; // ~50% sparse
    const i = Math.min(n - 1, Math.floor((s / (total || 1)) * (n - 1)));
    const t = tangentAt(pts, i, n);
    const nn = normalOf(t);
    const side = valueNoise(s * 0.1 + 50, seed) > 0.5 ? 1 : -1;
    const off = (0.55 + valueNoise(s * 0.05 + 100, seed) * 0.6) * width;
    const px = pts[i][0] + nn[0] * side * off;
    const py = pts[i][1] + nn[1] * side * off;
    const sz = 1.6 + valueNoise(s * 0.07 + 200, seed) * 2.2;
    ctx.fillRect(px - sz / 2, py - sz / 2, sz, sz);
  }
}

// ---- Technique 4: pre-baked rotated ellipse sprites ----
// K rotation variants baked once; each dot = 1 drawImage (crisp, solid,
// no gradients). Orientation follows the stroke tangent — the "oil-like
// imperfections along the line" look, done efficiently.
const ATLAS_K = 16;
let atlasCache = null;
export function atlas() {
  if (atlasCache) return atlasCache;
  const sprites = [];
  for (let k = 0; k < ATLAS_K; k++) {
    const c = document.createElement('canvas');
    c.width = 16; c.height = 10;
    const g = c.getContext('2d');
    g.fillStyle = '#000';
    const rot = (k / ATLAS_K) * Math.PI * 2;
    g.translate(8, 5);
    g.rotate(rot);
    g.beginPath();
    g.ellipse(0, 0, 5, 2, 0, 0, Math.PI * 2);
    g.fill();
    sprites.push(c);
  }
  atlasCache = sprites;
  return sprites;
}
export function resetAtlas() { atlasCache = null; }
export function ellipseAtlasRender(ctx, pts, times, seed, width) {
  const n = pts.length;
  if (n < 2) return;
  const sprites = atlas();
  const { arc } = strokeMetrics(pts, times);
  const total = arc[n - 1];
  const step = Math.max(2, width * 0.45); // arc-length dot spacing
  const baseW = width * 1.7, baseH = width * 0.85;
  for (let s = 0; s <= total; s += step) {
    const i = Math.min(n - 1, Math.floor((s / (total || 1)) * (n - 1)));
    const t = tangentAt(pts, i, n);
    const ang = Math.atan2(t[1], t[0]);
    const k = ((Math.round((ang / (Math.PI * 2)) * ATLAS_K)) % ATLAS_K + ATLAS_K) % ATLAS_K;
    const sz = 0.7 + valueNoise(s * 0.3, seed) * 0.8;
    const w = baseW * sz, h = baseH * sz;
    ctx.drawImage(sprites[k], pts[i][0] - w / 2, pts[i][1] - h / 2, w, h);
  }
}
