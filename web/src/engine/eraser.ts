import { aabbFromCenterHalfExtents, aabbIntersects } from '@/utils/geometry';
import type { Aabb } from '@/utils/geometry';
import type { PenPath, Segment, Element } from '@/types/rnote';
import type { SlotMapEntry, StrokeData, ChronoComponent } from '@/types/engine';

// ── Eraser AABB ────────────────────────────────────────────────────────────

export function eraserAabb(cx: number, cy: number, width: number): Aabb {
  const h = width * 0.5;
  return aabbFromCenterHalfExtents({ x: cx, y: cy }, { x: h, y: h });
}

// ── Helpers ────────────────────────────────────────────────────────────────

function loosened(a: Aabb, amount: number): Aabb {
  return {
    mins: { x: a.mins.x - amount, y: a.mins.y - amount },
    maxs: { x: a.maxs.x + amount, y: a.maxs.y + amount },
  };
}

function segEnd(seg: Segment): Element {
  const tag = Object.keys(seg)[0];
  return (seg[tag as keyof Segment] as { end: Element }).end;
}

function segEndPos(seg: Segment): [number, number] {
  return segEnd(seg).pos;
}

function segmentAabb(start: [number, number], seg: Segment): Aabb {
  if ('lineto' in seg) {
    const [ex, ey] = seg.lineto.end.pos;
    const xMin = Math.min(start[0], ex), xMax = Math.max(start[0], ex);
    const yMin = Math.min(start[1], ey), yMax = Math.max(start[1], ey);
    return { mins: { x: xMin, y: yMin }, maxs: { x: xMax, y: yMax } };
  } else if ('quadbezto' in seg) {
    const q = seg.quadbezto;
    const xs = [start[0], q.cp[0], q.end.pos[0]];
    const ys = [start[1], q.cp[1], q.end.pos[1]];
    return { mins: { x: Math.min(...xs), y: Math.min(...ys) }, maxs: { x: Math.max(...xs), y: Math.max(...ys) } };
  } else {
    const c = seg.cubbezto;
    const xs = [start[0], c.cp1[0], c.cp2[0], c.end.pos[0]];
    const ys = [start[1], c.cp1[1], c.cp2[1], c.end.pos[1]];
    return { mins: { x: Math.min(...xs), y: Math.min(...ys) }, maxs: { x: Math.max(...xs), y: Math.max(...ys) } };
  }
}

// ── Path hittest ───────────────────────────────────────────────────────────

/**
 * Returns sorted indices of segments whose AABB (loosened) intersects the eraser.
 */
export function hittestPathSegments(
  path: PenPath,
  eraser: Aabb,
  loosenedAmount: number,
): number[] {
  const hits: number[] = [];
  let prevPos: [number, number] = path.start.pos;

  for (let i = 0; i < path.segments.length; i++) {
    const seg = path.segments[i];
    const aabb = segmentAabb(prevPos, seg);
    if (aabbIntersects(loosened(aabb, loosenedAmount), eraser)) {
      hits.push(i);
    }
    prevPos = segEndPos(seg);
  }

  return hits;
}

// ── Stroke bounds & hitboxes (for trash mode) ──────────────────────────────

function strokeBounds(data: StrokeData): Aabb | null {
  if (data.brushstroke) {
    const bs = data.brushstroke as Record<string, unknown>;
    const path = bs.path as PenPath | undefined;
    if (!path) return null;
    return penPathBounds(path);
  }
  if (data.shapestroke) {
    const ss = data.shapestroke as Record<string, unknown>;
    const shape = ss.shape as Record<string, unknown> | undefined;
    if (!shape) return null;
    return shapeBounds(shape);
  }
  return null;
}

function penPathBounds(path: PenPath): Aabb {
  let xMin = Infinity, yMin = Infinity, xMax = -Infinity, yMax = -Infinity;
  const add = (x: number, y: number) => { if (x < xMin) xMin = x; if (y < yMin) yMin = y; if (x > xMax) xMax = x; if (y > yMax) yMax = y; };
  add(path.start.pos[0], path.start.pos[1]);
  for (const seg of path.segments) {
    if ('lineto' in seg) { add(seg.lineto.end.pos[0], seg.lineto.end.pos[1]); }
    else if ('quadbezto' in seg) {
      add(seg.quadbezto.cp[0], seg.quadbezto.cp[1]);
      add(seg.quadbezto.end.pos[0], seg.quadbezto.end.pos[1]);
    } else {
      add(seg.cubbezto.cp1[0], seg.cubbezto.cp1[1]);
      add(seg.cubbezto.cp2[0], seg.cubbezto.cp2[1]);
      add(seg.cubbezto.end.pos[0], seg.cubbezto.end.pos[1]);
    }
  }
  return { mins: { x: xMin, y: yMin }, maxs: { x: xMax, y: yMax } };
}

function shapeBounds(shape: Record<string, unknown>): Aabb {
  if ('line' in shape) {
    const l = shape.line as { start: [number, number]; end: [number, number] };
    return { mins: { x: Math.min(l.start[0], l.end[0]), y: Math.min(l.start[1], l.end[1]) }, maxs: { x: Math.max(l.start[0], l.end[0]), y: Math.max(l.start[1], l.end[1]) } };
  }
  if ('arrow' in shape) {
    const a = shape.arrow as { start: [number, number]; tip: [number, number] };
    return { mins: { x: Math.min(a.start[0], a.tip[0]), y: Math.min(a.start[1], a.tip[1]) }, maxs: { x: Math.max(a.start[0], a.tip[0]), y: Math.max(a.start[1], a.tip[1]) } };
  }
  if ('rect' in shape) {
    const r = shape.rect as { cuboid: { half_extents: [number, number] }; transform: { affine: number[] } };
    const cx = r.transform.affine[6], cy = r.transform.affine[7];
    const hx = r.cuboid.half_extents[0], hy = r.cuboid.half_extents[1];
    return { mins: { x: cx - hx, y: cy - hy }, maxs: { x: cx + hx, y: cy + hy } };
  }
  if ('ellipse' in shape) {
    const e = shape.ellipse as { radii: [number, number]; transform: { affine: number[] } };
    const cx = e.transform.affine[6], cy = e.transform.affine[7];
    const rx = e.radii[0], ry = e.radii[1];
    return { mins: { x: cx - rx, y: cy - ry }, maxs: { x: cx + rx, y: cy + ry } };
  }
  if ('grid' in shape) {
    const g = shape.grid as { cell_half_extents: [number, number]; rows: number; cols: number; col_sign?: number; row_sign?: number; transform: { affine: number[] } };
    const aff = g.transform.affine;
    const hx = g.cell_half_extents[0], hy = g.cell_half_extents[1];
    const cSign = g.col_sign ?? 1;
    const rSign = g.row_sign ?? 1;
    const ox = aff[6], oy = aff[7];
    const left = (cSign > 0) ? -hx : -hx - (g.cols - 1) * hx * 2;
    const top = (rSign > 0) ? -hy : -hy - (g.rows - 1) * hy * 2;
    const w = g.cols * hx * 2, h = g.rows * hy * 2;
    const minX = ox + left, minY = oy + top;
    return { mins: { x: minX, y: minY }, maxs: { x: minX + w, y: minY + h } };
  }
  if ('quadbez' in shape) {
    const q = shape.quadbez as { start: [number, number]; cp: [number, number]; end: [number, number] };
    return { mins: { x: Math.min(q.start[0], q.cp[0], q.end[0]), y: Math.min(q.start[1], q.cp[1], q.end[1]) }, maxs: { x: Math.max(q.start[0], q.cp[0], q.end[0]), y: Math.max(q.start[1], q.cp[1], q.end[1]) } };
  }
  if ('cubbez' in shape) {
    const c = shape.cubbez as { start: [number, number]; cp1: [number, number]; cp2: [number, number]; end: [number, number] };
    return { mins: { x: Math.min(c.start[0], c.cp1[0], c.cp2[0], c.end[0]), y: Math.min(c.start[1], c.cp1[1], c.cp2[1], c.end[1]) }, maxs: { x: Math.max(c.start[0], c.cp1[0], c.cp2[0], c.end[0]), y: Math.max(c.start[1], c.cp1[1], c.cp2[1], c.end[1]) } };
  }
  if ('polyline' in shape) {
    const pl = shape.polyline as { path: [number, number][] };
    let xMin = Infinity, yMin = Infinity, xMax = -Infinity, yMax = -Infinity;
    for (const p of pl.path) { if (p[0] < xMin) xMin = p[0]; if (p[1] < yMin) yMin = p[1]; if (p[0] > xMax) xMax = p[0]; if (p[1] > yMax) yMax = p[1]; }
    return { mins: { x: xMin, y: yMin }, maxs: { x: xMax, y: yMax } };
  }
  if ('polygon' in shape) {
    const pg = shape.polygon as { path: [number, number][] };
    let xMin = Infinity, yMin = Infinity, xMax = -Infinity, yMax = -Infinity;
    for (const p of pg.path) { if (p[0] < xMin) xMin = p[0]; if (p[1] < yMin) yMin = p[1]; if (p[0] > xMax) xMax = p[0]; if (p[1] > yMax) yMax = p[1]; }
    return { mins: { x: xMin, y: yMin }, maxs: { x: xMax, y: yMax } };
  }
  return { mins: { x: 0, y: 0 }, maxs: { x: 0, y: 0 } };
}

function segmentHitboxes(path: PenPath): Aabb[] {
  const hitboxes: Aabb[] = [];
  let prevPos: [number, number] = path.start.pos;
  for (const seg of path.segments) {
    hitboxes.push(segmentAabb(prevPos, seg));
    prevPos = segEndPos(seg);
  }
  return hitboxes;
}

// ── Trash mode ─────────────────────────────────────────────────────────────

/**
 * Returns new stroke_components array with colliding brush/shape strokes set to null.
 * Avoids full array copy if nothing is trashed.
 */
export function trashCollidingStrokes(
  eraser: Aabb,
  comps: SlotMapEntry<StrokeData>[],
  viewport?: Aabb,
): SlotMapEntry<StrokeData>[] {
  let changed = false;
  let out = comps;

  for (let i = 0; i < comps.length; i++) {
    const slot = comps[i];
    if (!slot.value) continue;
    const data = slot.value;

    if (!data.brushstroke && !data.shapestroke) continue;

    const bounds = strokeBounds(data);
    if (!bounds) continue;
    if (!aabbIntersects(eraser, bounds)) continue;
    if (viewport && !aabbIntersects(viewport, bounds)) continue;

    let trashed = false;
    if (data.brushstroke) {
      const bs = data.brushstroke as Record<string, unknown>;
      const path = bs.path as PenPath | undefined;
      if (path) {
        for (const hb of segmentHitboxes(path)) {
          if (aabbIntersects(hb, eraser)) { trashed = true; break; }
        }
      }
    } else {
      trashed = true;
    }

    if (trashed) {
      if (!changed) { out = [...comps]; changed = true; }
      out[i] = { ...slot, value: null };
    }
  }

  return out;
}

// ── Split mode ─────────────────────────────────────────────────────────────

export interface SplitResult {
  stroke_components: SlotMapEntry<StrokeData>[];
  chrono_components: SlotMapEntry<ChronoComponent>[];
  chrono_counter: number;
}

/**
 * Split colliding brush strokes into fragments. Shape strokes are trashed whole.
 */
export function splitCollidingStrokes(
  eraser: Aabb,
  comps: SlotMapEntry<StrokeData>[],
  chronos: SlotMapEntry<ChronoComponent>[],
  counter: number,
  viewport?: Aabb,
): SplitResult {
  let outComps: SlotMapEntry<StrokeData>[] = comps;
  let outChronos: SlotMapEntry<ChronoComponent>[] = chronos;
  let nextCounter = counter;
  let compsChanged = false;
  let chronosChanged = false;

  for (let i = 0; i < comps.length; i++) {
    const slot = comps[i];
    if (!slot.value) continue;
    const data = slot.value;

    if (data.brushstroke) {
      const bs = data.brushstroke as Record<string, unknown>;
      const path = bs.path as PenPath | undefined;
      const style = bs.style as Record<string, unknown> | undefined;
      if (!path || !style) continue;

      let strokeWidth: number | undefined;
      const styleObj = style as Record<string, unknown>;
      if (styleObj.smooth && typeof (styleObj.smooth as Record<string, unknown>).stroke_width === 'number') {
        strokeWidth = (styleObj.smooth as Record<string, unknown>).stroke_width as number;
      } else if (styleObj.textured && typeof (styleObj.textured as Record<string, unknown>).stroke_width === 'number') {
        strokeWidth = (styleObj.textured as Record<string, unknown>).stroke_width as number;
      } else if (styleObj.rough && typeof (styleObj.rough as Record<string, unknown>).stroke_width === 'number') {
        strokeWidth = (styleObj.rough as Record<string, unknown>).stroke_width as number;
      } else if (typeof (styleObj.stroke_width as number | undefined) === 'number') {
        strokeWidth = styleObj.stroke_width as number;
      }
      const width = strokeWidth ?? 2;
      if (!aabbIntersects(eraser, penPathBounds(path))) continue;
      if (viewport && !aabbIntersects(viewport, penPathBounds(path))) continue;

      const hits = hittestPathSegments(path, eraser, width * 0.5);
      if (hits.length === 0) continue;

      // Lazy-copy arrays on first modification in this call
      if (!compsChanged) { outComps = [...comps]; compsChanged = true; }
      if (!chronosChanged) { outChronos = [...chronos]; chronosChanged = true; }

      // Only deep-clone when we actually need to split
      const clonedBs = deepClone(bs);
      const clonedPath = clonedBs.path as PenPath;

      const newStrokes: Array<{
        path: PenPath; layer: import('@/types/rnote').StrokeLayer;
      }> = [];

      // Gap between consecutive hit indices
      let prev = hits[0];
      for (let h = 1; h < hits.length; h++) {
        const slice = clonedPath.segments.slice(prev, hits[h]);
        if (slice.length > 1) {
          const first = slice[0];
          newStrokes.push({
            path: { start: { pos: [...segEndPos(first)], pressure: segEnd(first).pressure }, segments: slice.slice(1) },
            layer: (chronos[i]?.value as ChronoComponent)?.layer ?? { user_layer: 0 },
          });
        }
        prev = hits[h];
      }

      // Tail after last hit
      const tailSlice = clonedPath.segments.slice(prev);
      if (tailSlice.length > 1) {
        const first = tailSlice[0];
        newStrokes.push({
          path: { start: { pos: [...segEndPos(first)], pressure: segEnd(first).pressure }, segments: tailSlice.slice(1) },
          layer: (chronos[i]?.value as ChronoComponent)?.layer ?? { user_layer: 0 },
        });
      }

      // Part before first hit stays as original
      const firstSplit = clonedPath.segments.slice(0, hits[0]);
      if (firstSplit.length > 0) {
        clonedPath.segments = firstSplit;
        outComps[i] = { ...outComps[i], value: { ...outComps[i].value, brushstroke: clonedBs } };
      } else {
        outComps[i] = { ...outComps[i], value: null };
      }

      // Insert new strokes
      for (const ns of newStrokes) {
        nextCounter += 1;
        outComps.push({
          value: { brushstroke: { ...clonedBs, path: ns.path } },
          version: 0,
        });
        outChronos.push({
          value: { t: nextCounter, layer: ns.layer },
          version: 0,
        });
      }

    } else if (data.shapestroke) {
      const bounds = strokeBounds(data);
      if (bounds && aabbIntersects(eraser, bounds)) {
        if (viewport && !aabbIntersects(viewport, bounds)) continue;
        if (!compsChanged) { outComps = [...comps]; compsChanged = true; }
        outComps[i] = { ...outComps[i], value: null };
      }
    }
  }

  return {
    stroke_components: outComps,
    chrono_components: outChronos,
    chrono_counter: nextCounter,
  };
}

// ── Utils ──────────────────────────────────────────────────────────────────

function deepClone<T>(obj: T): T {
  return structuredClone(obj);
}
