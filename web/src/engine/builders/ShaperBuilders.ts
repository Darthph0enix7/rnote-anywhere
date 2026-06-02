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
