import type { Vec2 } from '@/utils/geometry';
import type { Shape } from '@/types/rnote';
import { snapToConstraints, constrainDelta, type ConstraintConfig } from '@/engine/constraints';

export interface ShaperBuilder {
  /** Constrain and update current position. Returns the new current. */
  move(current: Vec2, start: Vec2, constraints: ConstraintConfig): Vec2;
  /** Produce the shape(s) for preview. */
  build(start: Vec2, current: Vec2): Shape;
  /** If the builder emits multiple strokes, return them here (called on commit). */
  buildAll?(start: Vec2, current: Vec2): Shape[];
  /** Guide lines and indicators shown during construction. */
  getIndicators?(): { lines: Array<{ start: Vec2; end: Vec2 }>; dots: Vec2[] };
  /** If false, pointerup transitions to next phase instead of committing. */
  wantsCommit?: boolean;
  /** If true, pointerdown commits immediately (Grid phase 2). Otherwise drag-to-commit. */
  commitOnClick?: boolean;
  /** Called on pointerup when wantsCommit is false, to advance phase. */
  onPhaseComplete?(start: Vec2, current: Vec2): void;
  /** True when the shape is fully placed and we are just adjusting handles. */
  isEditing?(): boolean;
  /** Return handle index if pos hits a control point, else null. */
  hitTest?(pos: Vec2, zoom: number): number | null;
  /** Set which handle is being dragged. */
  setDragHandle?(index: number): void;
}

export class LineBuilder implements ShaperBuilder {
  move(current: Vec2, start: Vec2, constraints: ConstraintConfig): Vec2 {
    return snapToConstraints(current, start, constraints);
  }

  build(start: Vec2, current: Vec2): Shape {
    return {
      line: {
        start: [start.x, start.y],
        end: [current.x, current.y],
      },
    };
  }
}

export class ArrowBuilder implements ShaperBuilder {
  move(current: Vec2, start: Vec2, constraints: ConstraintConfig): Vec2 {
    return snapToConstraints(current, start, constraints);
  }

  build(start: Vec2, current: Vec2): Shape {
    return {
      arrow: {
        start: [start.x, start.y],
        tip: [current.x, current.y],
      },
    };
  }
}

export class RectangleBuilder implements ShaperBuilder {
  move(current: Vec2, start: Vec2, constraints: ConstraintConfig): Vec2 {
    return snapToConstraints(current, start, constraints);
  }

  build(start: Vec2, current: Vec2): Shape {
    const cx = (start.x + current.x) / 2;
    const cy = (start.y + current.y) / 2;
    const hx = Math.abs(current.x - start.x) / 2;
    const hy = Math.abs(current.y - start.y) / 2;
    return {
      rect: {
        cuboid: { half_extents: [hx, hy] },
        transform: { affine: [1, 0, 0, 0, 1, 0, cx, cy, 1] },
      },
    };
  }
}

/** Grid — two-phase: first drag defines cell, mouse position sets rows/cols, second click commits. */
export class GridBuilder implements ShaperBuilder {
  private _phase: 1 | 2 = 1;
  private cellOrigin: Vec2 = { x: 0, y: 0 };
  private cellHx = 0;
  private cellHy = 0;

  get phase(): 1 | 2 { return this._phase; }
  wantsCommit = false;
  commitOnClick = false;

  move(current: Vec2, start: Vec2, constraints: ConstraintConfig): Vec2 {
    if (this._phase === 2) {
      return snapToConstraints(current, this.cellOrigin, constraints);
    }
    return snapToConstraints(current, start, constraints);
  }

  build(start: Vec2, current: Vec2): Shape {
    if (this._phase === 1) {
      const cx = (start.x + current.x) / 2;
      const cy = (start.y + current.y) / 2;
      const hx = Math.abs(current.x - start.x) / 2;
      const hy = Math.abs(current.y - start.y) / 2;
      return {
        rect: {
          cuboid: { half_extents: [hx, hy] },
          transform: { affine: [1, 0, 0, 0, 1, 0, cx, cy, 1] },
        },
      };
    }

    const ox = this.cellOrigin.x;
    const oy = this.cellOrigin.y;
    const hx = this.cellHx;
    const hy = this.cellHy;
    if (hx < 0.5 || hy < 0.5) {
      return { rect: { cuboid: { half_extents: [hx, hy] }, transform: { affine: [1, 0, 0, 0, 1, 0, ox, oy, 1] } } };
    }

    const dx = current.x - ox;
    const dy = current.y - oy;
    const cols = Math.max(1, Math.ceil(Math.abs(dx) / (hx * 2)));
    const rows = Math.max(1, Math.ceil(Math.abs(dy) / (hy * 2)));

    return {
      grid: {
        cell_half_extents: [hx, hy],
        rows,
        cols,
        col_sign: (dx < 0 ? -1 : 1) as 1 | -1,
        row_sign: (dy < 0 ? -1 : 1) as 1 | -1,
        transform: { affine: [1, 0, 0, 0, 1, 0, ox, oy, 1] },
      },
    };
  }

  onPhaseComplete(start: Vec2, current: Vec2): void {
    const sx = Math.min(start.x, current.x);
    const sy = Math.min(start.y, current.y);
    const hx = Math.abs(current.x - start.x) / 2;
    const hy = Math.abs(current.y - start.y) / 2;
    this.cellOrigin = { x: sx + hx, y: sy + hy };
    this.cellHx = hx;
    this.cellHy = hy;
    this._phase = 2;
    this.commitOnClick = true;
  }
}

// ── Coordinate system builders (emit multiple Line shapes) ──────────────────

function makeLine(start: Vec2, end: Vec2): Shape {
  return { line: { start: [start.x, start.y], end: [end.x, end.y] } };
}

/** 2D coordinate system: 4 axes (up/down/left/right) from click-drag. */
export class CoordSystem2DBuilder implements ShaperBuilder {
  private tipY: Vec2;
  private tipX = { x: 0, y: 0 };

  constructor(origin: Vec2) { this.tipY = { x: origin.x, y: origin.y }; }

  move(current: Vec2, _start: Vec2, constraints: ConstraintConfig): Vec2 {
    const delta = { x: current.x - this.tipY.x, y: current.y - this.tipY.y };
    const cd = constrainDelta(delta, constraints);
    this.tipX = { x: this.tipY.x + cd.x, y: this.tipY.y + cd.y };
    return this.tipX;
  }

  build(_start: Vec2, _current: Vec2): Shape {
    const cx = this.tipY.x;
    const cy = this.tipX.y;
    return makeLine({ x: cx, y: cy }, this.tipX);
  }

  buildAll(): Shape[] {
    const cx = this.tipY.x;
    const cy = this.tipX.y;
    return [
      makeLine({ x: cx, y: cy }, this.tipY),                                        // up
      makeLine({ x: cx, y: cy }, { x: cx, y: 2 * cy - this.tipY.y }),               // down
      makeLine({ x: cx, y: cy }, this.tipX),                                        // right
      makeLine({ x: cx, y: cy }, { x: 2 * cx - this.tipX.x, y: cy }),               // left
    ];
  }
}

/** 3D coordinate system: 6 axes (classic isometric projection). */
export class CoordSystem3DBuilder implements ShaperBuilder {
  private tipZ: Vec2;
  private tipY = { x: 0, y: 0 };

  constructor(origin: Vec2) { this.tipZ = { x: origin.x, y: origin.y }; }

  move(current: Vec2, _start: Vec2, constraints: ConstraintConfig): Vec2 {
    const delta = { x: current.x - this.tipZ.x, y: current.y - this.tipZ.y };
    const cd = constrainDelta(delta, constraints);
    this.tipY = { x: this.tipZ.x + cd.x, y: this.tipZ.y + cd.y };
    return this.tipY;
  }

  build(_start: Vec2, _current: Vec2): Shape {
    const cx = this.tipZ.x;
    const cy = this.tipY.y;
    return makeLine({ x: cx, y: cy }, this.tipY);
  }

  buildAll(): Shape[] {
    const cx = this.tipZ.x;
    const cy = this.tipY.y;
    const dz = Math.sqrt((cx - this.tipZ.x) ** 2 + (cy - this.tipZ.y) ** 2);
    const dy = Math.sqrt((cx - this.tipY.x) ** 2 + (cy - this.tipY.y) ** 2);
    const tx = (dz + dy) / 4;

    return [
      makeLine({ x: cx, y: cy }, this.tipZ),                                        // +Z (up)
      makeLine({ x: cx, y: cy }, { x: cx, y: 2 * cy - this.tipZ.y }),               // -Z (down)
      makeLine({ x: cx, y: cy }, this.tipY),                                        // +Y (right)
      makeLine({ x: cx, y: cy }, { x: 2 * cx - this.tipY.x, y: cy }),               // -Y (left)
      makeLine({ x: cx, y: cy }, { x: cx - tx, y: cy + tx }),                       // +X (forward-diagonal)
      makeLine({ x: cx, y: cy }, { x: cx + tx, y: cy - tx }),                       // -X (backward-diagonal)
    ];
  }
}

/** Single-quadrant 2D coordinate system: 2 axes (+X,+Y only). */
export class QuadrantCoordSystem2DBuilder implements ShaperBuilder {
  private tipY: Vec2;
  private tipX = { x: 0, y: 0 };

  constructor(origin: Vec2) { this.tipY = { x: origin.x, y: origin.y }; }

  move(current: Vec2, _start: Vec2, constraints: ConstraintConfig): Vec2 {
    const delta = { x: current.x - this.tipY.x, y: current.y - this.tipY.y };
    const cd = constrainDelta(delta, constraints);
    this.tipX = { x: this.tipY.x + cd.x, y: this.tipY.y + cd.y };
    return this.tipX;
  }

  build(_start: Vec2, _current: Vec2): Shape {
    const cx = this.tipY.x;
    const cy = this.tipX.y;
    return makeLine({ x: cx, y: cy }, this.tipX);
  }

  buildAll(): Shape[] {
    const cx = this.tipY.x;
    const cy = this.tipX.y;
    return [
      makeLine({ x: cx, y: cy }, this.tipY),   // +Y
      makeLine({ x: cx, y: cy }, this.tipX),    // +X
    ];
  }
}

// ── Bezier curve builders (multi-click) ──────────────────────────────────────

/** Quadratic bezier: 3 phases. Phase 1 sets cp. Phase 2 sets end. Phase 3 is Edit mode. */
export class QuadBezBuilder implements ShaperBuilder {
  private _phase = 1;
  private start: Vec2;
  private cp: Vec2;
  private end: Vec2;
  private activeHandle = -1;

  constructor(origin: Vec2) {
    this.start = { ...origin };
    this.cp = { ...origin };
    this.end = { ...origin };
  }

  get phase() { return this._phase; }
  wantsCommit = false;

  isEditing() { return this._phase === 3; }

  hitTest(pos: Vec2, zoom: number): number | null {
    const r = 10 / zoom;
    const distSq = (a: Vec2, b: Vec2) => (a.x - b.x) ** 2 + (a.y - b.y) ** 2;
    if (distSq(pos, this.start) < r * r) return 0;
    if (distSq(pos, this.cp) < r * r) return 1;
    if (distSq(pos, this.end) < r * r) return 2;
    return null;
  }

  setDragHandle(index: number) { this.activeHandle = index; }

  move(current: Vec2, start: Vec2, constraints: ConstraintConfig): Vec2 {
    const ref = this._phase === 1 ? this.start : this.cp;
    const cd = constrainDelta({ x: current.x - ref.x, y: current.y - ref.y }, constraints);
    const snapped = { x: ref.x + cd.x, y: ref.y + cd.y };

    if (this._phase === 1) {
      this.cp = snapped;
    } else if (this._phase === 2) {
      this.end = snapped;
    } else if (this._phase === 3 && this.activeHandle !== -1) {
      // In edit mode, start drag is not useful since we set it to docPos. 
      // We just use absolute snapped. (We pass docPos to move, so snapped = docPos)
      const ecd = constrainDelta({ x: current.x - start.x, y: current.y - start.y }, constraints);
      const esnapped = { x: start.x + ecd.x, y: start.y + ecd.y };
      
      if (this.activeHandle === 0) this.start = esnapped;
      if (this.activeHandle === 1) this.cp = esnapped;
      if (this.activeHandle === 2) this.end = esnapped;
      return esnapped;
    }
    return snapped;
  }

  build(_start: Vec2, _current: Vec2): Shape {
    if (this._phase === 1) return makeLine(this.start, this.cp);
    return { quadbez: { start: [this.start.x, this.start.y], cp: [this.cp.x, this.cp.y], end: [this.end.x, this.end.y] } };
  }

  onPhaseComplete(_start: Vec2, _current: Vec2): void {
    if (this._phase === 1) {
      const dist = Math.sqrt((this.start.x - this.cp.x) ** 2 + (this.start.y - this.cp.y) ** 2);
      if (dist < 2) return;
      this._phase = 2;
      this.end = { x: this.cp.x, y: this.cp.y };
    } else if (this._phase === 2) {
      const dist = Math.sqrt((this.cp.x - this.end.x) ** 2 + (this.cp.y - this.end.y) ** 2);
      if (dist < 2) return;
      this._phase = 3;
    } else if (this._phase === 3) {
      this.activeHandle = -1;
    }
  }

  getIndicators(): { lines: Array<{ start: Vec2; end: Vec2 }>; dots: Vec2[] } {
    if (this._phase === 1) {
      return { lines: [{ start: this.start, end: this.cp }], dots: [this.start, this.cp] };
    }
    return {
      lines: [{ start: this.start, end: this.cp }],
      dots: [this.start, this.cp, this.end],
    };
  }
}

/** Cubic bezier: 4 phases. Phase 1 sets cp1. Phase 2 sets cp2. Phase 3 sets end. Phase 4 is Edit mode. */
export class CubBezBuilder implements ShaperBuilder {
  private _phase = 1;
  private start: Vec2;
  private cp1: Vec2;
  private cp2: Vec2;
  private end: Vec2;
  private activeHandle = -1;

  constructor(origin: Vec2) {
    this.start = { ...origin };
    this.cp1 = { ...origin };
    this.cp2 = { ...origin };
    this.end = { ...origin };
  }

  get phase() { return this._phase; }
  wantsCommit = false;

  isEditing() { return this._phase === 4; }

  hitTest(pos: Vec2, zoom: number): number | null {
    const r = 10 / zoom;
    const distSq = (a: Vec2, b: Vec2) => (a.x - b.x) ** 2 + (a.y - b.y) ** 2;
    if (distSq(pos, this.start) < r * r) return 0;
    if (distSq(pos, this.cp1) < r * r) return 1;
    if (distSq(pos, this.cp2) < r * r) return 2;
    if (distSq(pos, this.end) < r * r) return 3;
    return null;
  }

  setDragHandle(index: number) { this.activeHandle = index; }

  move(current: Vec2, start: Vec2, constraints: ConstraintConfig): Vec2 {
    const ref = this._phase === 1 ? this.start : this._phase === 2 ? this.cp1 : this.cp2;
    const cd = constrainDelta({ x: current.x - ref.x, y: current.y - ref.y }, constraints);
    const snapped = { x: ref.x + cd.x, y: ref.y + cd.y };

    if (this._phase === 1) {
      this.cp1 = snapped;
    } else if (this._phase === 2) {
      this.cp2 = snapped;
    } else if (this._phase === 3) {
      this.end = snapped;
    } else if (this._phase === 4 && this.activeHandle !== -1) {
      const ecd = constrainDelta({ x: current.x - start.x, y: current.y - start.y }, constraints);
      const esnapped = { x: start.x + ecd.x, y: start.y + ecd.y };
      
      if (this.activeHandle === 0) this.start = esnapped;
      if (this.activeHandle === 1) this.cp1 = esnapped;
      if (this.activeHandle === 2) this.cp2 = esnapped;
      if (this.activeHandle === 3) this.end = esnapped;
      return esnapped;
    }
    return snapped;
  }

  build(_start: Vec2, _current: Vec2): Shape {
    if (this._phase === 1) return makeLine(this.start, this.cp1);
    if (this._phase === 2) {
      return { cubbez: { start: [this.start.x, this.start.y], cp1: [this.cp1.x, this.cp1.y], cp2: [this.cp2.x, this.cp2.y], end: [this.cp2.x, this.cp2.y] } };
    }
    return { cubbez: { start: [this.start.x, this.start.y], cp1: [this.cp1.x, this.cp1.y], cp2: [this.cp2.x, this.cp2.y], end: [this.end.x, this.end.y] } };
  }

  onPhaseComplete(_start: Vec2, _current: Vec2): void {
    if (this._phase === 1) {
      const dist = Math.sqrt((this.start.x - this.cp1.x) ** 2 + (this.start.y - this.cp1.y) ** 2);
      if (dist < 2) return;
      this._phase = 2;
      this.cp2 = { x: this.cp1.x, y: this.cp1.y };
    } else if (this._phase === 2) {
      const dist = Math.sqrt((this.cp1.x - this.cp2.x) ** 2 + (this.cp1.y - this.cp2.y) ** 2);
      if (dist < 2) return;
      this._phase = 3;
      this.end = { x: this.cp2.x, y: this.cp2.y };
    } else if (this._phase === 3) {
      const dist = Math.sqrt((this.cp2.x - this.end.x) ** 2 + (this.cp2.y - this.end.y) ** 2);
      if (dist < 2) return;
      this._phase = 4;
    } else if (this._phase === 4) {
      this.activeHandle = -1;
    }
  }

  getIndicators(): { lines: Array<{ start: Vec2; end: Vec2 }>; dots: Vec2[] } {
    if (this._phase === 1) {
      return { lines: [{ start: this.start, end: this.cp1 }], dots: [this.start, this.cp1] };
    }
    if (this._phase === 2) {
      return {
        lines: [{ start: this.start, end: this.cp1 }, { start: this.cp1, end: this.cp2 }],
        dots: [this.start, this.cp1, this.cp2],
      };
    }
    return {
      lines: [{ start: this.start, end: this.cp1 }, { start: this.end, end: this.cp2 }],
      dots: [this.start, this.cp1, this.cp2, this.end],
    };
  }
}

// ── Ellipse builders ─────────────────────────────────────────────────────────

/**
 * Standard ellipse — click and drag from center, or click center + click radius.
 *
 * Mirrors the Rust EllipseBuilder: center = click point, radii = abs(current - start).
 *
 * A drag from the first click commits immediately. A click without moving
 * advances to a second phase where a second click sets the radius and commits.
 */
export class EllipseBuilder implements ShaperBuilder {
  private _phase: 1 | 2 = 1;
  private center: Vec2;
  private lastStart: Vec2 | null = null;
  private lastCursor: Vec2 | null = null;

  constructor(origin: Vec2) {
    this.center = { ...origin };
  }

  wantsCommit = false;

  move(current: Vec2, _start: Vec2, constraints: ConstraintConfig): Vec2 {
    const cd = constrainDelta({ x: current.x - this.center.x, y: current.y - this.center.y }, constraints);
    const radius = { x: this.center.x + cd.x, y: this.center.y + cd.y };
    this.lastStart = { ...this.center };
    this.lastCursor = { ...radius };
    return radius;
  }

  build(_start: Vec2, current: Vec2): Shape {
    this.lastStart = { ...this.center };
    this.lastCursor = { ...current };
    const rx = Math.abs(current.x - this.center.x);
    const ry = Math.abs(current.y - this.center.y);
    return {
      ellipse: {
        radii: [rx, ry],
        transform: { affine: [1, 0, 0, 0, 1, 0, this.center.x, this.center.y, 1] },
      },
    };
  }

  onPhaseComplete(_start: Vec2, _current: Vec2): void {
    // Phase 1: if the user dragged, commit (the re-check below commits).
    // If the user just clicked, advance to phase 2 for a second click.
    if (this._phase === 1) {
      const dx = Math.abs((this.lastCursor?.x ?? this.center.x) - this.center.x);
      const dy = Math.abs((this.lastCursor?.y ?? this.center.y) - this.center.y);
      if (dx > 0.5 || dy > 0.5) {
        this.wantsCommit = true;
      } else {
        this._phase = 2;
      }
    } else {
      this.wantsCommit = true;
    }
  }

  getIndicators(): { lines: Array<{ start: Vec2; end: Vec2 }>; dots: Vec2[] } {
    if (!this.lastStart || !this.lastCursor) return { lines: [], dots: [] };
    return { lines: [], dots: [this.lastStart, this.lastCursor] };
  }
}

/**
 * Foci ellipse — click-or-drag for each of the 3 points.
 *
 *   Phase 1 (f1): click places the first focus. Drag tracks the cursor but
 *                 doesn't move f1.  On pointerup → phase 2.
 *   Phase 2 (f2): click places the second focus instantly; drag tracks the
 *                 cursor (the line from f1 to f2 is drawn live).
 *                 On pointerup → phase 3.
 *   Phase 3 (point): click commits the ellipse immediately (no edit mode,
 *                 no live preview — same as the Rust app). Drag shows the
 *                 live ellipse preview and on release commits the shape
 *                 (no edit mode).  Both flows go through the same pointerup
 *                 handler.
 *
 * There is intentionally no post-commit edit mode.
 */
export class FociEllipseBuilder implements ShaperBuilder {
  private _phase: 1 | 2 | 3 = 1;
  private f1: Vec2;
  private f2: Vec2;
  private point: Vec2;

  constructor(origin: Vec2) {
    this.f1 = { ...origin };
    this.f2 = { ...origin };
    this.point = { ...origin };
  }

  get phase() { return this._phase; }
  wantsCommit = false;

  move(current: Vec2, _start: Vec2, constraints: ConstraintConfig): Vec2 {
    if (this._phase === 1) return current;
    if (this._phase === 2) {
      const cd = constrainDelta({ x: current.x - this.f1.x, y: current.y - this.f1.y }, constraints);
      this.f2 = { x: this.f1.x + cd.x, y: this.f1.y + cd.y };
      return this.f2;
    }
    const cd = constrainDelta({ x: current.x - this.f1.x, y: current.y - this.f1.y }, constraints);
    this.point = { x: this.f1.x + cd.x, y: this.f1.y + cd.y };
    return this.point;
  }

  build(_start: Vec2, _current: Vec2): Shape {
    if (this._phase === 1) {
      return { ellipse: { radii: [0.001, 0.001], transform: { affine: [1, 0, 0, 0, 1, 0, this.f1.x, this.f1.y, 1] } } };
    }
    if (this._phase === 2) {
      return { line: { start: [this.f1.x, this.f1.y], end: [this.f2.x, this.f2.y] } };
    }
    return this.computeEllipseShape(this.f1, this.f2, this.point);
  }

  onPhaseComplete(_start: Vec2, _current: Vec2): void {
    if (this._phase === 1) {
      this._phase = 2;
      this.f2 = { ...this.f1 };
    } else if (this._phase === 2) {
      const d = Math.hypot(this.f2.x - this.f1.x, this.f2.y - this.f1.y);
      if (d < 2) return;
      this._phase = 3;
      this.point = { ...this.f2 };
    } else {
      const d1 = Math.hypot(this.point.x - this.f1.x, this.point.y - this.f1.y);
      const d2 = Math.hypot(this.point.x - this.f2.x, this.point.y - this.f2.y);
      const fociDist = Math.hypot(this.f2.x - this.f1.x, this.f2.y - this.f1.y);
      if (d1 + d2 <= fociDist + 2) return;
      this.wantsCommit = true;
    }
  }

  getIndicators(): { lines: Array<{ start: Vec2; end: Vec2 }>; dots: Vec2[] } {
    if (this._phase === 1) return { lines: [], dots: [this.f1] };
    if (this._phase === 2) return { lines: [], dots: [this.f1, this.f2] };
    return {
      lines: [{ start: this.f1, end: this.point }, { start: this.f2, end: this.point }],
      dots: [this.f1, this.f2, this.point],
    };
  }

  private computeEllipseShape(f1: Vec2, f2: Vec2, point: Vec2): Shape {
    const fociDist = Math.hypot(f2.x - f1.x, f2.y - f1.y);
    if (fociDist < 0.001) {
      return { ellipse: { radii: [1, 1], transform: { affine: [1, 0, 0, 0, 1, 0, f1.x, f1.y, 1] } } };
    }
    const d1 = Math.hypot(point.x - f1.x, point.y - f1.y);
    const d2 = Math.hypot(point.x - f2.x, point.y - f2.y);
    const sum = d1 + d2;
    const d = fociDist * 0.5;
    let semimajor = sum * 0.5;
    let semiminor = Math.sqrt(Math.max(0, semimajor * semimajor - d * d));
    if (semimajor < 0.001) semimajor = 1;
    if (semiminor < 0.001) semiminor = 1;
    const cx = (f1.x + f2.x) * 0.5;
    const cy = (f1.y + f2.y) * 0.5;
    const angle = Math.atan2(f2.y - f1.y, f2.x - f1.x);
    const c = Math.cos(angle);
    const s = Math.sin(angle);
    return { ellipse: { radii: [semimajor, semiminor], transform: { affine: [c, -s, 0, s, c, 0, cx, cy, 1] } } };
  }
}
