import { aabbFromCenterHalfExtents, aabbIntersects } from '@/utils/geometry';
import type { Aabb } from '@/utils/geometry';
import type { PenPath, Segment, Element } from '@/types/rnote';
import type { SlotMapEntry, StrokeData, ChronoComponent } from '@/types/engine';
import { computeStrokeBounds, penPathBounds } from '@/engine/strokes';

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
// Bounds come from strokes.ts computeStrokeBounds (rotation-aware, all 5
// stroke types — matching the selection hit-testing model).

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

    const bounds = computeStrokeBounds(data);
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
      const bounds = computeStrokeBounds(data);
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
