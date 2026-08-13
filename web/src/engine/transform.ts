// Stroke transformation: translate / scale / rotate for all stroke types.
// Mutates the raw JSON stroke data in place.
// Matches Rust's Transformable trait implementations.

import type { StrokeData } from '@/types/engine';

// ── Helpers ────────────────────────────────────────────────────────────────

function rotatePoint(x: number, y: number, cx: number, cy: number, angle: number): [number, number] {
  const cos = Math.cos(angle);
  const sin = Math.sin(angle);
  const dx = x - cx;
  const dy = y - cy;
  return [cx + dx * cos - dy * sin, cy + dx * sin + dy * cos];
}

function composeRotationAffine(aff: number[], angle: number, cx: number, cy: number): void {
  const cos = Math.cos(angle);
  const sin = Math.sin(angle);
  const a0 = aff[0], a1 = aff[1], a3 = aff[3], a4 = aff[4];
  const a6 = aff[6], a7 = aff[7];
  const Rx = cx * (1 - cos) + cy * sin;
  const Ry = cy * (1 - cos) - cx * sin;

  // Column-vector matrix: R_full(θ)·M_old, where R_full rotates around (cx,cy)
  aff[0] = a0 * cos - a3 * sin;
  aff[1] = a1 * cos - a4 * sin;
  aff[3] = a0 * sin + a3 * cos;
  aff[4] = a1 * sin + a4 * cos;
  aff[6] = a6 * cos - a7 * sin + Rx;
  aff[7] = a6 * sin + a7 * cos + Ry;
}

// ── Per-stroke-type translators ─────────────────────────────────────────────

function translateBrushStroke(bs: Record<string, unknown>, dx: number, dy: number): void {
  const path = bs.path as Record<string, unknown> | undefined;
  if (!path) return;

  const start = path.start as Record<string, unknown> | undefined;
  if (start?.pos && Array.isArray(start.pos)) {
    start.pos[0] += dx;
    start.pos[1] += dy;
  }

  const segments = path.segments as Record<string, unknown>[] | undefined;
  if (!segments) return;

  for (const seg of segments) {
    const tag = Object.keys(seg)[0];
    const s = seg[tag] as Record<string, unknown> | undefined;
    if (!s) continue;

    const end = s.end as Record<string, unknown> | undefined;
    if (end?.pos && Array.isArray(end.pos)) {
      end.pos[0] += dx;
      end.pos[1] += dy;
    }
    if (s.cp && Array.isArray(s.cp)) { s.cp[0] += dx; s.cp[1] += dy; }
    if (s.cp1 && Array.isArray(s.cp1)) { s.cp1[0] += dx; s.cp1[1] += dy; }
    if (s.cp2 && Array.isArray(s.cp2)) { s.cp2[0] += dx; s.cp2[1] += dy; }
  }
}

function translateShapeStroke(ss: Record<string, unknown>, dx: number, dy: number): void {
  const shape = ss.shape as Record<string, unknown> | undefined;
  if (!shape) return;

  const tag = Object.keys(shape).find((k) => k !== 'affine' && k !== 'cuboid' && k !== 'half_extents' && k !== 'cell_half_extents' && k !== 'radii' && k !== 'transform' && k !== 'rows' && k !== 'cols');
  if (!tag) return;

  if (tag === 'line') {
    const l = shape.line as Record<string, unknown> | undefined;
    if (l?.start && Array.isArray(l.start)) { l.start[0] += dx; l.start[1] += dy; }
    if (l?.end && Array.isArray(l.end)) { l.end[0] += dx; l.end[1] += dy; }
  } else if (tag === 'arrow') {
    const a = shape.arrow as Record<string, unknown> | undefined;
    if (a?.start && Array.isArray(a.start)) { a.start[0] += dx; a.start[1] += dy; }
    if (a?.tip && Array.isArray(a.tip)) { a.tip[0] += dx; a.tip[1] += dy; }
  } else if (tag === 'rect' || tag === 'ellipse') {
    const s = shape[tag] as Record<string, unknown> | undefined;
    const t = s?.transform as Record<string, unknown> | undefined;
    const aff = t?.affine as number[] | undefined;
    if (aff) { aff[6] = (aff[6] || 0) + dx; aff[7] = (aff[7] || 0) + dy; }
  } else if (tag === 'grid') {
    const g = shape.grid as Record<string, unknown> | undefined;
    const t = g?.transform as Record<string, unknown> | undefined;
    const aff = t?.affine as number[] | undefined;
    if (aff) { aff[6] = (aff[6] || 0) + dx; aff[7] = (aff[7] || 0) + dy; }
  } else if (tag === 'quadbez') {
    const q = shape.quadbez as Record<string, unknown> | undefined;
    if (q?.start && Array.isArray(q.start)) { q.start[0] += dx; q.start[1] += dy; }
    if (q?.cp && Array.isArray(q.cp)) { q.cp[0] += dx; q.cp[1] += dy; }
    if (q?.end && Array.isArray(q.end)) { q.end[0] += dx; q.end[1] += dy; }
  } else if (tag === 'cubbez') {
    const c = shape.cubbez as Record<string, unknown> | undefined;
    if (c?.start && Array.isArray(c.start)) { c.start[0] += dx; c.start[1] += dy; }
    if (c?.cp1 && Array.isArray(c.cp1)) { c.cp1[0] += dx; c.cp1[1] += dy; }
    if (c?.cp2 && Array.isArray(c.cp2)) { c.cp2[0] += dx; c.cp2[1] += dy; }
    if (c?.end && Array.isArray(c.end)) { c.end[0] += dx; c.end[1] += dy; }
  } else if (tag === 'polyline' || tag === 'polygon') {
    const pl = shape[tag] as Record<string, unknown> | undefined;
    const path = pl?.path as number[][] | undefined;
    if (path) {
      for (const pt of path) { pt[0] += dx; pt[1] += dy; }
    }
  }
}

function translateTextStroke(ts: Record<string, unknown>, dx: number, dy: number): void {
  const t = ts.transform as Record<string, unknown> | undefined;
  const aff = t?.affine as number[] | undefined;
  if (aff) { aff[6] = (aff[6] || 0) + dx; aff[7] = (aff[7] || 0) + dy; }
}

function translateImageStroke(s: Record<string, unknown>, dx: number, dy: number): void {
  const rect = s.rectangle as Record<string, unknown> | undefined;
  const t = rect?.transform as Record<string, unknown> | undefined;
  const aff = t?.affine as number[] | undefined;
  if (aff) { aff[6] = (aff[6] || 0) + dx; aff[7] = (aff[7] || 0) + dy; }
}

// ── Per-stroke-type scalers ─────────────────────────────────────────────────

function scaleBrushStroke(bs: Record<string, unknown>, sx: number, sy: number, pivotX: number, pivotY: number): void {
  const path = bs.path as Record<string, unknown> | undefined;
  if (!path) return;

  const start = path.start as Record<string, unknown> | undefined;
  if (start?.pos && Array.isArray(start.pos)) {
    const [x, y] = start.pos as number[];
    start.pos[0] = pivotX + (x - pivotX) * sx;
    start.pos[1] = pivotY + (y - pivotY) * sy;
  }

  const segments = path.segments as Record<string, unknown>[] | undefined;
  if (!segments) return;

  for (const seg of segments) {
    const tag = Object.keys(seg)[0];
    const s = seg[tag] as Record<string, unknown> | undefined;
    if (!s) continue;

    const end = s.end as Record<string, unknown> | undefined;
    if (end?.pos && Array.isArray(end.pos)) {
      const [x, y] = end.pos as number[];
      end.pos[0] = pivotX + (x - pivotX) * sx;
      end.pos[1] = pivotY + (y - pivotY) * sy;
    }
    if (s.cp && Array.isArray(s.cp)) { const [x, y] = s.cp as number[]; s.cp[0] = pivotX + (x - pivotX) * sx; s.cp[1] = pivotY + (y - pivotY) * sy; }
    if (s.cp1 && Array.isArray(s.cp1)) { const [x, y] = s.cp1 as number[]; s.cp1[0] = pivotX + (x - pivotX) * sx; s.cp1[1] = pivotY + (y - pivotY) * sy; }
    if (s.cp2 && Array.isArray(s.cp2)) { const [x, y] = s.cp2 as number[]; s.cp2[0] = pivotX + (x - pivotX) * sx; s.cp2[1] = pivotY + (y - pivotY) * sy; }
  }
}

function scaleShapeStroke(ss: Record<string, unknown>, sx: number, sy: number, pivotX: number, pivotY: number): void {
  const shape = ss.shape as Record<string, unknown> | undefined;
  if (!shape) return;

  const tag = Object.keys(shape).find((k) => k !== 'affine' && k !== 'cuboid' && k !== 'half_extents' && k !== 'cell_half_extents' && k !== 'radii' && k !== 'transform' && k !== 'rows' && k !== 'cols');
  if (!tag) return;

  if (tag === 'line') {
    const l = shape.line as Record<string, unknown> | undefined;
    if (l?.start && Array.isArray(l.start)) { const [x, y] = l.start as number[]; l.start[0] = pivotX + (x - pivotX) * sx; l.start[1] = pivotY + (y - pivotY) * sy; }
    if (l?.end && Array.isArray(l.end)) { const [x, y] = l.end as number[]; l.end[0] = pivotX + (x - pivotX) * sx; l.end[1] = pivotY + (y - pivotY) * sy; }
  } else if (tag === 'arrow') {
    const a = shape.arrow as Record<string, unknown> | undefined;
    if (a?.start && Array.isArray(a.start)) { const [x, y] = a.start as number[]; a.start[0] = pivotX + (x - pivotX) * sx; a.start[1] = pivotY + (y - pivotY) * sy; }
    if (a?.tip && Array.isArray(a.tip)) { const [x, y] = a.tip as number[]; a.tip[0] = pivotX + (x - pivotX) * sx; a.tip[1] = pivotY + (y - pivotY) * sy; }
  } else if (tag === 'rect') {
    const r = shape.rect as unknown as Record<string, unknown> | undefined;
    const aff = (r as any)?.transform?.affine as number[] | undefined;
    const he = (r as any)?.cuboid?.half_extents as number[] | undefined;
    if (aff && he) {
      // The resize handler passes an AABB-corner pivot, which is correct
      // only for axis-aligned shapes.  After rotation the AABB corners are
      // *not* the rectangle's actual corners, so we map the AABB anchor
      // back to the closest *actual* local corner and use its world-space
      // position as the real anchor.
      const hx = he[0], hy = he[1];
      const lc: [number, number][] = [[-hx, -hy], [hx, -hy], [-hx, hy], [hx, hy]];
      const wc = lc.map(([lx, ly]) => ({
        x: aff[0] * lx + aff[1] * ly + aff[6],
        y: aff[3] * lx + aff[4] * ly + aff[7],
      }));
      let bestD = Infinity, bestI = 0;
      for (let i = 0; i < 4; i++) {
        const d = (wc[i].x - pivotX) ** 2 + (wc[i].y - pivotY) ** 2;
        if (d < bestD) { bestD = d; bestI = i; }
      }
      // Use the closest actual-corner world position as the anchor
      const rpX = wc[bestI].x, rpY = wc[bestI].y;

      he[0] *= sx; he[1] *= sy;
      aff[6] = rpX + ((aff[6] || 0) - rpX) * sx;
      aff[7] = rpY + ((aff[7] || 0) - rpY) * sy;
    }
  } else if (tag === 'ellipse') {
  } else if (tag === 'ellipse') {
    const e = shape.ellipse as unknown as Record<string, unknown> | undefined;
    const aff = (e as any)?.transform?.affine as number[] | undefined;
    if (aff) {
      aff[6] = pivotX + ((aff[6] || 0) - pivotX) * sx;
      aff[7] = pivotY + ((aff[7] || 0) - pivotY) * sy;
    }
    const radii = e?.radii as number[] | undefined;
    if (radii) { radii[0] *= sx; radii[1] *= sy; }
  } else if (tag === 'grid') {
    const g = shape.grid as unknown as Record<string, unknown> | undefined;
    const aff = (g as any)?.transform?.affine as number[] | undefined;
    const he = (g as any)?.cell_half_extents as number[] | undefined;
    if (aff && he) {
      const hx = he[0], hy = he[1];
      const lc: [number, number][] = [[-hx, -hy], [hx, -hy], [-hx, hy], [hx, hy]];
      const wc = lc.map(([lx, ly]) => ({
        x: aff[0] * lx + aff[1] * ly + aff[6],
        y: aff[3] * lx + aff[4] * ly + aff[7],
      }));
      let bestD = Infinity, bestI = 0;
      for (let i = 0; i < 4; i++) {
        const d = (wc[i].x - pivotX) ** 2 + (wc[i].y - pivotY) ** 2;
        if (d < bestD) { bestD = d; bestI = i; }
      }
      const rpX = wc[bestI].x, rpY = wc[bestI].y;

      he[0] *= sx; he[1] *= sy;
      aff[6] = rpX + ((aff[6] || 0) - rpX) * sx;
      aff[7] = rpY + ((aff[7] || 0) - rpY) * sy;
    }
  } else if (tag === 'quadbez') {
    const q = shape.quadbez as Record<string, unknown> | undefined;
    if (q?.start && Array.isArray(q.start)) { const [x, y] = q.start as number[]; q.start[0] = pivotX + (x - pivotX) * sx; q.start[1] = pivotY + (y - pivotY) * sy; }
    if (q?.cp && Array.isArray(q.cp)) { const [x, y] = q.cp as number[]; q.cp[0] = pivotX + (x - pivotX) * sx; q.cp[1] = pivotY + (y - pivotY) * sy; }
    if (q?.end && Array.isArray(q.end)) { const [x, y] = q.end as number[]; q.end[0] = pivotX + (x - pivotX) * sx; q.end[1] = pivotY + (y - pivotY) * sy; }
  } else if (tag === 'cubbez') {
    const c = shape.cubbez as Record<string, unknown> | undefined;
    if (c?.start && Array.isArray(c.start)) { const [x, y] = c.start as number[]; c.start[0] = pivotX + (x - pivotX) * sx; c.start[1] = pivotY + (y - pivotY) * sy; }
    if (c?.cp1 && Array.isArray(c.cp1)) { const [x, y] = c.cp1 as number[]; c.cp1[0] = pivotX + (x - pivotX) * sx; c.cp1[1] = pivotY + (y - pivotY) * sy; }
    if (c?.cp2 && Array.isArray(c.cp2)) { const [x, y] = c.cp2 as number[]; c.cp2[0] = pivotX + (x - pivotX) * sx; c.cp2[1] = pivotY + (y - pivotY) * sy; }
    if (c?.end && Array.isArray(c.end)) { const [x, y] = c.end as number[]; c.end[0] = pivotX + (x - pivotX) * sx; c.end[1] = pivotY + (y - pivotY) * sy; }
  } else if (tag === 'polyline' || tag === 'polygon') {
    const pl = shape[tag] as Record<string, unknown> | undefined;
    const path = pl?.path as number[][] | undefined;
    if (path) {
      for (const pt of path) {
        pt[0] = pivotX + (pt[0] - pivotX) * sx;
        pt[1] = pivotY + (pt[1] - pivotY) * sy;
      }
    }
  }
}

function scaleImageStroke(s: Record<string, unknown>, sx: number, sy: number, pivotX: number, pivotY: number): void {
  const rect = (s as any).rectangle as Record<string, unknown> | undefined;
  const aff = (rect as any)?.transform?.affine as number[] | undefined;
  if (aff) {
    aff[6] = pivotX + ((aff[6] || 0) - pivotX) * sx;
    aff[7] = pivotY + ((aff[7] || 0) - pivotY) * sy;
  }
  let he = (rect as any)?.cuboid?.half_extents as number[] | undefined;
  // Fallback to intrinsic_size / pixel_dimensions if half_extents is 0/missing
  if (!he || (he[0] < 0.5 && he[1] < 0.5)) {
    he = ((s as any).intrinsic_size as number[] | undefined)
      ?? ((s as any).image ? ((s as any).image.pixel_width as number | undefined) : undefined) as any;
    if (he && Array.isArray(he) && he.length >= 2) {
      he = [he[0] / 2, he[1] / 2];
    } else {
      he = undefined;
    }
  }
  if (he) { he[0] *= sx; he[1] *= sy; }
}

function scaleTextStroke(ts: Record<string, unknown>, sx: number, sy: number, pivotX: number, pivotY: number): void {
  const aff = (ts.transform as Record<string, unknown> | undefined)?.affine as number[] | undefined;
  if (aff) {
    aff[6] = pivotX + ((aff[6] || 0) - pivotX) * sx;
    aff[7] = pivotY + ((aff[7] || 0) - pivotY) * sy;
  }
}

// ── Per-stroke-type rotators ────────────────────────────────────────────────

function rotateBrushStroke(bs: Record<string, unknown>, angle: number, cx: number, cy: number): void {
  const path = bs.path as Record<string, unknown> | undefined;
  if (!path) return;

  const start = path.start as Record<string, unknown> | undefined;
  if (start?.pos && Array.isArray(start.pos)) {
    const [nx, ny] = rotatePoint(start.pos[0], start.pos[1], cx, cy, angle);
    start.pos[0] = nx; start.pos[1] = ny;
  }

  const segments = path.segments as Record<string, unknown>[] | undefined;
  if (!segments) return;

  for (const seg of segments) {
    const tag = Object.keys(seg)[0];
    const s = seg[tag] as Record<string, unknown> | undefined;
    if (!s) continue;

    const end = s.end as Record<string, unknown> | undefined;
    if (end?.pos && Array.isArray(end.pos)) {
      const [nx, ny] = rotatePoint(end.pos[0], end.pos[1], cx, cy, angle);
      end.pos[0] = nx; end.pos[1] = ny;
    }
    if (s.cp && Array.isArray(s.cp)) { const [nx, ny] = rotatePoint(s.cp[0], s.cp[1], cx, cy, angle); s.cp[0] = nx; s.cp[1] = ny; }
    if (s.cp1 && Array.isArray(s.cp1)) { const [nx, ny] = rotatePoint(s.cp1[0], s.cp1[1], cx, cy, angle); s.cp1[0] = nx; s.cp1[1] = ny; }
    if (s.cp2 && Array.isArray(s.cp2)) { const [nx, ny] = rotatePoint(s.cp2[0], s.cp2[1], cx, cy, angle); s.cp2[0] = nx; s.cp2[1] = ny; }
  }
}

function rotateShapeStroke(ss: Record<string, unknown>, angle: number, cx: number, cy: number): void {
  const shape = ss.shape as Record<string, unknown> | undefined;
  if (!shape) return;

  const tag = Object.keys(shape).find((k) => k !== 'affine' && k !== 'cuboid' && k !== 'half_extents' && k !== 'cell_half_extents' && k !== 'radii' && k !== 'transform' && k !== 'rows' && k !== 'cols');
  if (!tag) return;

  if (tag === 'line') {
    const l = shape.line as Record<string, unknown> | undefined;
    if (l?.start && Array.isArray(l.start)) { const [nx, ny] = rotatePoint(l.start[0], l.start[1], cx, cy, angle); l.start[0] = nx; l.start[1] = ny; }
    if (l?.end && Array.isArray(l.end)) { const [nx, ny] = rotatePoint(l.end[0], l.end[1], cx, cy, angle); l.end[0] = nx; l.end[1] = ny; }
  } else if (tag === 'arrow') {
    const a = shape.arrow as Record<string, unknown> | undefined;
    if (a?.start && Array.isArray(a.start)) { const [nx, ny] = rotatePoint(a.start[0], a.start[1], cx, cy, angle); a.start[0] = nx; a.start[1] = ny; }
    if (a?.tip && Array.isArray(a.tip)) { const [nx, ny] = rotatePoint(a.tip[0], a.tip[1], cx, cy, angle); a.tip[0] = nx; a.tip[1] = ny; }
  } else if (tag === 'rect') {
    const aff = ((shape.rect as any)?.transform?.affine) as number[] | undefined;
    if (aff) composeRotationAffine(aff, angle, cx, cy);
  } else if (tag === 'ellipse') {
    const aff = ((shape.ellipse as any)?.transform?.affine) as number[] | undefined;
    if (aff) composeRotationAffine(aff, angle, cx, cy);
  } else if (tag === 'grid') {
    const aff = ((shape.grid as any)?.transform?.affine) as number[] | undefined;
    if (aff) composeRotationAffine(aff, angle, cx, cy);
  } else if (tag === 'quadbez') {
    const q = shape.quadbez as Record<string, unknown> | undefined;
    if (q?.start && Array.isArray(q.start)) { const [nx, ny] = rotatePoint(q.start[0], q.start[1], cx, cy, angle); q.start[0] = nx; q.start[1] = ny; }
    if (q?.cp && Array.isArray(q.cp)) { const [nx, ny] = rotatePoint(q.cp[0], q.cp[1], cx, cy, angle); q.cp[0] = nx; q.cp[1] = ny; }
    if (q?.end && Array.isArray(q.end)) { const [nx, ny] = rotatePoint(q.end[0], q.end[1], cx, cy, angle); q.end[0] = nx; q.end[1] = ny; }
  } else if (tag === 'cubbez') {
    const c = shape.cubbez as Record<string, unknown> | undefined;
    if (c?.start && Array.isArray(c.start)) { const [nx, ny] = rotatePoint(c.start[0], c.start[1], cx, cy, angle); c.start[0] = nx; c.start[1] = ny; }
    if (c?.cp1 && Array.isArray(c.cp1)) { const [nx, ny] = rotatePoint(c.cp1[0], c.cp1[1], cx, cy, angle); c.cp1[0] = nx; c.cp1[1] = ny; }
    if (c?.cp2 && Array.isArray(c.cp2)) { const [nx, ny] = rotatePoint(c.cp2[0], c.cp2[1], cx, cy, angle); c.cp2[0] = nx; c.cp2[1] = ny; }
    if (c?.end && Array.isArray(c.end)) { const [nx, ny] = rotatePoint(c.end[0], c.end[1], cx, cy, angle); c.end[0] = nx; c.end[1] = ny; }
  } else if (tag === 'polyline' || tag === 'polygon') {
    const pl = shape[tag] as Record<string, unknown> | undefined;
    const path = pl?.path as number[][] | undefined;
    if (path) {
      for (const pt of path) {
        const [nx, ny] = rotatePoint(pt[0], pt[1], cx, cy, angle);
        pt[0] = nx; pt[1] = ny;
      }
    }
  }
}

function rotateTextStroke(ts: Record<string, unknown>, angle: number, cx: number, cy: number): void {
  const aff = (ts.transform as Record<string, unknown> | undefined)?.affine as number[] | undefined;
  if (aff) composeRotationAffine(aff, angle, cx, cy);
}

function rotateImageStroke(s: Record<string, unknown>, angle: number, cx: number, cy: number): void {
  const aff = ((s as any).rectangle?.transform?.affine) as number[] | undefined;
  if (aff) composeRotationAffine(aff, angle, cx, cy);
}

// ── Dispatch ────────────────────────────────────────────────────────────────

function getStrokeTag(data: StrokeData): string {
  if (data.brushstroke) return 'brushstroke';
  if (data.shapestroke) return 'shapestroke';
  if (data.textstroke) return 'textstroke';
  if (data.bitmapimage) return 'bitmapimage';
  if (data.vectorimage) return 'vectorimage';
  return '';
}

function getStrokeObj(data: StrokeData, tag: string): Record<string, unknown> {
  return (data as Record<string, unknown>)[tag] as Record<string, unknown> ?? {};
}

export function translateStroke(data: StrokeData, dx: number, dy: number): void {
  const tag = getStrokeTag(data);
  if (!tag) return;
  const obj = getStrokeObj(data, tag);

  switch (tag) {
    case 'brushstroke': translateBrushStroke(obj, dx, dy); break;
    case 'shapestroke': translateShapeStroke(obj, dx, dy); break;
    case 'textstroke': translateTextStroke(obj, dx, dy); break;
    case 'bitmapimage': case 'vectorimage': translateImageStroke(obj, dx, dy); break;
  }
}

export function scaleStroke(data: StrokeData, sx: number, sy: number, pivotX: number, pivotY: number): void {
  const tag = getStrokeTag(data);
  if (!tag) return;
  const obj = getStrokeObj(data, tag);

  switch (tag) {
    case 'brushstroke': scaleBrushStroke(obj, sx, sy, pivotX, pivotY); break;
    case 'shapestroke': scaleShapeStroke(obj, sx, sy, pivotX, pivotY); break;
    case 'textstroke': scaleTextStroke(obj, sx, sy, pivotX, pivotY); break;
    case 'bitmapimage': case 'vectorimage': scaleImageStroke(obj, sx, sy, pivotX, pivotY); break;
  }
}

export function rotateStroke(data: StrokeData, angle: number, cx: number, cy: number): void {
  const tag = getStrokeTag(data);
  if (!tag) return;
  const obj = getStrokeObj(data, tag);

  switch (tag) {
    case 'brushstroke': rotateBrushStroke(obj, angle, cx, cy); break;
    case 'shapestroke': rotateShapeStroke(obj, angle, cx, cy); break;
    case 'textstroke': rotateTextStroke(obj, angle, cx, cy); break;
    case 'bitmapimage': case 'vectorimage': rotateImageStroke(obj, angle, cx, cy); break;
  }
}
