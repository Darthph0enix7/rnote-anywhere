// Stroke extraction, sorting, and bounds computation.
// Consumes the raw stroke_components / chrono_components from an EngineSnapshot.

import type { SlotMapEntry, StrokeData, ChronoComponent } from '@/types/engine';
import type { StrokeLayer, PenPath, Segment, Shape } from '@/types/rnote';
import type { Aabb, Vec2 } from '@/utils/geometry';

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
const MIN_BOUNDS_SIZE = 1.0;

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

function penPathBounds(path: PenPath): Aabb {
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
    const cx = r.transform.affine[6];
    const cy = r.transform.affine[7];
    const hx = r.cuboid.half_extents[0];
    const hy = r.cuboid.half_extents[1];
    return ensureBounds({ mins: { x: cx - hx, y: cy - hy }, maxs: { x: cx + hx, y: cy + hy } });
  }
  if ('ellipse' in shape) {
    const e = shape.ellipse;
    const cx = e.transform.affine[6];
    const cy = e.transform.affine[7];
    const rx = e.radii[0];
    const ry = e.radii[1];
    return ensureBounds({ mins: { x: cx - rx, y: cy - ry }, maxs: { x: cx + rx, y: cy + ry } });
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

function computeStrokeBounds(data: StrokeData): Aabb {
  if (data.brushstroke) {
    const path = data.brushstroke.path;
    if (path) return penPathBounds(path);
    return { mins: { x: 0, y: 0 }, maxs: { x: 0, y: 0 } };
  }
  if (data.shapestroke) {
    return shapeBounds(data.shapestroke.shape);
  }
  if (data.textstroke) {
    // TextStroke: use transform translation as a rough position
    const ts = data.textstroke;
    const x = ts.transform?.affine?.[6] ?? 0;
    const y = ts.transform?.affine?.[7] ?? 0;
    // Rough estimate — text bounds depend on actual font metrics
    return ensureBounds({ mins: { x, y }, maxs: { x: x + 200, y: y + 40 } });
  }
  if (data.bitmapimage) {
    const bi = data.bitmapimage;
    const cx = bi.rectangle.transform?.affine?.[6] ?? 0;
    const cy = bi.rectangle.transform?.affine?.[7] ?? 0;
    const hx = bi.rectangle.cuboid?.half_extents?.[0] ?? 0;
    const hy = bi.rectangle.cuboid?.half_extents?.[1] ?? 0;
    return { mins: { x: cx - hx, y: cy - hy }, maxs: { x: cx + hx, y: cy + hy } };
  }
  if (data.vectorimage) {
    const vi = data.vectorimage;
    const cx = vi.rectangle.transform?.affine?.[6] ?? 0;
    const cy = vi.rectangle.transform?.affine?.[7] ?? 0;
    const hx = vi.rectangle.cuboid?.half_extents?.[0] ?? 0;
    const hy = vi.rectangle.cuboid?.half_extents?.[1] ?? 0;
    return { mins: { x: cx - hx, y: cy - hy }, maxs: { x: cx + hx, y: cy + hy } };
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
  return strokes.filter((s) =>
    s.bounds.maxs.x >= viewportMins.x &&
    s.bounds.mins.x <= viewportMaxs.x &&
    s.bounds.maxs.y >= viewportMins.y &&
    s.bounds.mins.y <= viewportMaxs.y,
  );
}
