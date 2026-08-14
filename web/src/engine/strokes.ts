// Stroke extraction, sorting, and bounds computation.
// Consumes the raw stroke_components / chrono_components from an EngineSnapshot.

import type { SlotMapEntry, StrokeData, ChronoComponent } from '@/types/engine';
import type { StrokeLayer, PenPath, Segment, Shape } from '@/types/rnote';
import type { Aabb, Vec2 } from '@/utils/geometry';
import { imageStore } from '@/store/imageStore';

// ── Merged stroke ready for rendering ──────────────────────────────────────

export interface MergedStroke {
  /** Index into the SlotMap array (= stroke key). */
  index: number;
  /** The tagged stroke data: { brushstroke: {...} } etc. */
  data: StrokeData;
  /** Chronological ordering counter. */
  t: number;
  /** Z-layer. */
  layer: StrokeLayer;
  /** Pre-computed document-space bounding box. */
  bounds: Aabb;
}

// ── Layer priority (lower = drawn first / behind) ──────────────────────────

const LAYER_PRIORITY: Record<string, number> = {
  document: 0,
  image: 1,
  highlighter: 2,
};

function layerPriority(layer: StrokeLayer): number {
  if (typeof layer === 'string') {
    return LAYER_PRIORITY[layer] ?? 3;
  }
  return (layer as { user_layer?: number }).user_layer != null
    ? 3 + (layer as { user_layer: number }).user_layer
    : 3;
}

// ── Merge & sort ───────────────────────────────────────────────────────────

/**
 * Merge stroke_components and chrono_components into a z-ordered list.
 * Returns strokes sorted bottom-to-top (draw first → draw last).
 */
export function mergeAndSortStrokes(
  strokeComponents: SlotMapEntry<StrokeData>[],
  chronoComponents: SlotMapEntry<ChronoComponent>[],
): MergedStroke[] {
  const merged: MergedStroke[] = [];

  for (let i = 0; i < strokeComponents.length; i++) {
    const slot = strokeComponents[i];
    const chrono = i < chronoComponents.length ? chronoComponents[i] : null;

    if (!slot.value) continue;
    if (!chrono?.value) continue;

    const bounds = computeStrokeBounds(slot.value);

    merged.push({
      index: i,
      data: slot.value,
      t: chrono.value.t,
      layer: chrono.value.layer,
      bounds,
    });
  }

  // Sort: layer priority ascending, then t ascending (bottom → top)
  merged.sort((a, b) => {
    const la = layerPriority(a.layer);
    const lb = layerPriority(b.layer);
    if (la !== lb) return la - lb;
    return a.t - b.t;
  });

  return merged;
}

// ── Bounds computation ─────────────────────────────────────────────────────

/** Minimum bounding box width/height to avoid zero-sized boxes. */
const MIN_BOUNDS_SIZE = 8.0;

function ensureBounds(bounds: Aabb): Aabb {
  const w = bounds.maxs.x - bounds.mins.x;
  const h = bounds.maxs.y - bounds.mins.y;
  if (w < MIN_BOUNDS_SIZE) {
    const cx = (bounds.mins.x + bounds.maxs.x) / 2;
    bounds = { ...bounds, mins: { ...bounds.mins, x: cx - MIN_BOUNDS_SIZE / 2 }, maxs: { ...bounds.maxs, x: cx + MIN_BOUNDS_SIZE / 2 } };
  }
  if (h < MIN_BOUNDS_SIZE) {
    const cy = (bounds.mins.y + bounds.maxs.y) / 2;
    bounds = { ...bounds, mins: { ...bounds.mins, y: cy - MIN_BOUNDS_SIZE / 2 }, maxs: { ...bounds.maxs, y: cy + MIN_BOUNDS_SIZE / 2 } };
  }
  return bounds;
}

/** AABB of an axis-aligned rect after applying a full 3×3 affine. */
function affineRectBounds(aff: number[], hx: number, hy: number): Aabb {
  const a0 = aff[0]!, a1 = aff[1]!, a3 = aff[3]!, a4 = aff[4]!, cx = aff[6]!, cy = aff[7]!;
  const corners = [
    { x: a0 * -hx + a1 * -hy + cx, y: a3 * -hx + a4 * -hy + cy },
    { x: a0 *  hx + a1 * -hy + cx, y: a3 *  hx + a4 * -hy + cy },
    { x: a0 *  hx + a1 *  hy + cx, y: a3 *  hx + a4 *  hy + cy },
    { x: a0 * -hx + a1 *  hy + cx, y: a3 * -hx + a4 *  hy + cy },
  ];
  let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
  for (const c of corners) {
    if (c.x < minX) minX = c.x; if (c.y < minY) minY = c.y;
    if (c.x > maxX) maxX = c.x; if (c.y > maxY) maxY = c.y;
  }
  return ensureBounds({ mins: { x: minX, y: minY }, maxs: { x: maxX, y: maxY } });
}

export function penPathBounds(path: PenPath): Aabb {
  let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;

  const add = (x: number, y: number) => {
    if (x < minX) minX = x;
    if (y < minY) minY = y;
    if (x > maxX) maxX = x;
    if (y > maxY) maxY = y;
  };

  add(path.start.pos[0], path.start.pos[1]);

  for (const seg of path.segments) {
    const tag = Object.keys(seg)[0];
    const s = seg[tag as keyof Segment] as { end: { pos: [number, number]; pressure: number } };

    add(s.end.pos[0], s.end.pos[1]);

    if (tag === 'quadbezto') {
      const q = seg as { quadbezto: { cp: [number, number]; end: { pos: [number, number] } } };
      add(q.quadbezto.cp[0], q.quadbezto.cp[1]);
    } else if (tag === 'cubbezto') {
      const c = seg as { cubbezto: { cp1: [number, number]; cp2: [number, number]; end: { pos: [number, number] } } };
      add(c.cubbezto.cp1[0], c.cubbezto.cp1[1]);
      add(c.cubbezto.cp2[0], c.cubbezto.cp2[1]);
    }
  }

  return ensureBounds({
    mins: { x: minX, y: minY },
    maxs: { x: maxX, y: maxY },
  });
}

function shapeBounds(shape: Shape): Aabb {
  // Try each shape tag
  if ('line' in shape) {
    const l = shape.line;
    return ensureBounds({
      mins: { x: Math.min(l.start[0], l.end[0]), y: Math.min(l.start[1], l.end[1]) },
      maxs: { x: Math.max(l.start[0], l.end[0]), y: Math.max(l.start[1], l.end[1]) },
    });
  }
  if ('arrow' in shape) {
    const a = shape.arrow;
    return ensureBounds({
      mins: { x: Math.min(a.start[0], a.tip[0]), y: Math.min(a.start[1], a.tip[1]) },
      maxs: { x: Math.max(a.start[0], a.tip[0]), y: Math.max(a.start[1], a.tip[1]) },
    });
  }
  if ('rect' in shape) {
    const r = shape.rect;
    const hx = r.cuboid.half_extents[0];
    const hy = r.cuboid.half_extents[1];
    return affineRectBounds(r.transform.affine, hx, hy);
  }
  if ('ellipse' in shape) {
    const e = shape.ellipse;
    const aff = e.transform.affine;
    const rx = Math.abs(e.radii[0]);
    const ry = Math.abs(e.radii[1]);
    const cx = aff[6], cy = aff[7];
    // Tight AABB of a rotated ellipse: the x-extremum of the transform
    // (aff[0]*rx*cos(t) + aff[1]*ry*sin(t)) is at t where the derivative
    // vanishes, giving the half-width sqrt((aff[0]*rx)^2 + (aff[1]*ry)^2).
    // Similarly for the y-extremum.
    const halfW = Math.sqrt((aff[0] * rx) ** 2 + (aff[1] * ry) ** 2);
    const halfH = Math.sqrt((aff[3] * rx) ** 2 + (aff[4] * ry) ** 2);
    return ensureBounds({
      mins: { x: cx - halfW, y: cy - halfH },
      maxs: { x: cx + halfW, y: cy + halfH },
    });
  }
  if ('grid' in shape) {
    const g = shape.grid;
    const aff = g.transform.affine;
    const hx = g.cell_half_extents[0];
    const hy = g.cell_half_extents[1];
    const cSign = g.col_sign ?? 1;
    const rSign = g.row_sign ?? 1;
    const localW = g.cols * hx * 2;
    const localH = g.rows * hy * 2;
    const left = (cSign > 0) ? -hx : -hx - (g.cols - 1) * hx * 2;
    const top = (rSign > 0) ? -hy : -hy - (g.rows - 1) * hy * 2;
    const corners = [
      { x: aff[0] * left + aff[1] * top + aff[6], y: aff[3] * left + aff[4] * top + aff[7] },
      { x: aff[0] * (left + localW) + aff[1] * top + aff[6], y: aff[3] * (left + localW) + aff[4] * top + aff[7] },
      { x: aff[0] * (left + localW) + aff[1] * (top + localH) + aff[6], y: aff[3] * (left + localW) + aff[4] * (top + localH) + aff[7] },
      { x: aff[0] * left + aff[1] * (top + localH) + aff[6], y: aff[3] * left + aff[4] * (top + localH) + aff[7] },
    ];
    let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
    for (const c of corners) {
      if (c.x < minX) minX = c.x; if (c.y < minY) minY = c.y;
      if (c.x > maxX) maxX = c.x; if (c.y > maxY) maxY = c.y;
    }
    return ensureBounds({ mins: { x: minX, y: minY }, maxs: { x: maxX, y: maxY } });
  }
  if ('quadbez' in shape) {
    const q = shape.quadbez;
    return ensureBounds({
      mins: { x: Math.min(q.start[0], q.cp[0], q.end[0]), y: Math.min(q.start[1], q.cp[1], q.end[1]) },
      maxs: { x: Math.max(q.start[0], q.cp[0], q.end[0]), y: Math.max(q.start[1], q.cp[1], q.end[1]) },
    });
  }
  if ('cubbez' in shape) {
    const c = shape.cubbez;
    return ensureBounds({
      mins: { x: Math.min(c.start[0], c.cp1[0], c.cp2[0], c.end[0]), y: Math.min(c.start[1], c.cp1[1], c.cp2[1], c.end[1]) },
      maxs: { x: Math.max(c.start[0], c.cp1[0], c.cp2[0], c.end[0]), y: Math.max(c.start[1], c.cp1[1], c.cp2[1], c.end[1]) },
    });
  }
  if ('polyline' in shape) {
    const pl = shape.polyline;
    let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
    for (const p of pl.path) {
      if (p[0] < minX) minX = p[0]; if (p[1] < minY) minY = p[1];
      if (p[0] > maxX) maxX = p[0]; if (p[1] > maxY) maxY = p[1];
    }
    return ensureBounds({ mins: { x: minX, y: minY }, maxs: { x: maxX, y: maxY } });
  }
  if ('polygon' in shape) {
    const pg = shape.polygon;
    let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
    for (const p of pg.path) {
      if (p[0] < minX) minX = p[0]; if (p[1] < minY) minY = p[1];
      if (p[0] > maxX) maxX = p[0]; if (p[1] > maxY) maxY = p[1];
    }
    return ensureBounds({ mins: { x: minX, y: minY }, maxs: { x: maxX, y: maxY } });
  }
  return ensureBounds({ mins: { x: 0, y: 0 }, maxs: { x: 0, y: 0 } });
}

export function computeStrokeBounds(data: StrokeData): Aabb {
  if (data.brushstroke) {
    const bs = data.brushstroke as Record<string, unknown>;
    const path = bs.path as PenPath | undefined;
    if (!path) return { mins: { x: 0, y: 0 }, maxs: { x: 0, y: 0 } };
    return penPathBounds(path);
  }
  if (data.shapestroke) {
    const ss = data.shapestroke as Record<string, unknown>;
    const shape = ss.shape as Shape | undefined;
    if (!shape) return { mins: { x: 0, y: 0 }, maxs: { x: 0, y: 0 } };
    return shapeBounds(shape);
  }
  if (data.textstroke) {
    const ts = data.textstroke as Record<string, unknown>;
    const trans = ts.transform as Record<string, unknown> | undefined;
    const aff = trans?.affine as number[] | undefined;
    if (aff) return affineRectBounds(aff, 100, 20);
    return ensureBounds({ mins: { x: 0, y: 0 }, maxs: { x: 200, y: 40 } });
  }
  if (data.bitmapimage) {
    const bi = data.bitmapimage as Record<string, unknown>;
    const rect = bi.rectangle as Record<string, unknown> | undefined;
    const trans = rect?.transform as Record<string, unknown> | undefined;
    const aff = trans?.affine as number[] | undefined;
    const cub = rect?.cuboid as Record<string, unknown> | undefined;
    const he = cub?.half_extents as number[] | undefined;
    let hx: number = (he?.[0] as number | undefined) ?? 0;
    let hy: number = (he?.[1] as number | undefined) ?? 0;
    if (hx < 0.5 || hy < 0.5) {
      const ref = bi._imgRef as string | undefined;
      if (ref) {
        const bmp = imageStore.getBitmap(ref);
        if (bmp) { if (hx < 0.5) hx = bmp.pixel_width / 2; if (hy < 0.5) hy = bmp.pixel_height / 2; }
      } else {
        const img = bi.image as Record<string, unknown> | undefined;
        if (img) { if (hx < 0.5) hx = ((img.pixel_width as number) ?? 0) / 2; if (hy < 0.5) hy = ((img.pixel_height as number) ?? 0) / 2; }
      }
    }
    if (aff && hx > 0 && hy > 0) return affineRectBounds(aff, hx, hy);
    return ensureBounds({
      mins: { x: (aff?.[6] as number ?? 0) - hx, y: (aff?.[7] as number ?? 0) - hy },
      maxs: { x: (aff?.[6] as number ?? 0) + hx, y: (aff?.[7] as number ?? 0) + hy },
    });
  }
  if (data.vectorimage) {
    const vi = data.vectorimage as Record<string, unknown>;
    const rect = vi.rectangle as Record<string, unknown> | undefined;
    const trans = rect?.transform as Record<string, unknown> | undefined;
    const aff = trans?.affine as number[] | undefined;
    const cub = rect?.cuboid as Record<string, unknown> | undefined;
    const he = cub?.half_extents as number[] | undefined;
    let hx: number = (he?.[0] as number | undefined) ?? 0;
    let hy: number = (he?.[1] as number | undefined) ?? 0;
    if (hx < 0.5 || hy < 0.5) {
      const ref = vi._imgRef as string | undefined;
      if (ref) {
        const vec = imageStore.getVector(ref);
        if (vec) { if (hx < 0.5) hx = vec.intrinsic_size[0] / 2; if (hy < 0.5) hy = vec.intrinsic_size[1] / 2; }
      } else {
        const isz = vi.intrinsic_size as number[] | undefined;
        if (isz) { if (hx < 0.5) hx = (isz[0] ?? 0) / 2; if (hy < 0.5) hy = (isz[1] ?? 0) / 2; }
      }
    }
    if (aff && hx > 0 && hy > 0) return affineRectBounds(aff, hx, hy);
    return ensureBounds({
      mins: { x: (aff?.[6] as number ?? 0) - hx, y: (aff?.[7] as number ?? 0) - hy },
      maxs: { x: (aff?.[6] as number ?? 0) + hx, y: (aff?.[7] as number ?? 0) + hy },
    });
  }
  return { mins: { x: 0, y: 0 }, maxs: { x: 0, y: 0 } };
}

// ── Viewport culling ───────────────────────────────────────────────────────

/**
 * Filter strokes whose bounding box intersects the visible viewport rect.
 * @param strokes Sorted merged strokes.
 * @param viewportMins Top-left of viewport in document space.
 * @param viewportMaxs Bottom-right of viewport in document space.
 */
export function filterVisibleStrokes(
  strokes: MergedStroke[],
  viewportMins: Vec2,
  viewportMaxs: Vec2,
): MergedStroke[] {
  // Expand viewport by generous margin to include stroke edges outside geometric bounds
  const margin = 50;
  const vmx = viewportMins.x - margin;
  const vmy = viewportMins.y - margin;
  const vMx = viewportMaxs.x + margin;
  const vMy = viewportMaxs.y + margin;
  return strokes.filter((s) =>
    s.bounds.maxs.x >= vmx &&
    s.bounds.mins.x <= vMx &&
    s.bounds.maxs.y >= vmy &&
    s.bounds.mins.y <= vMy,
  );
}
