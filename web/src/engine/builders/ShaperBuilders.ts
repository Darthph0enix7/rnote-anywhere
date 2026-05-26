import type { Vec2 } from '@/utils/geometry';
import type { Shape } from '@/types/rnote';
import { snapToConstraints, type ConstraintConfig } from '@/engine/constraints';

export interface ShaperBuilder {
  /** Constrain and update current position. Returns the new current. */
  move(current: Vec2, start: Vec2, constraints: ConstraintConfig): Vec2;
  /** Produce the shape for preview or final commit. */
  build(start: Vec2, current: Vec2): Shape;
  /** If false, pointerup transitions to next phase instead of committing. */
  wantsCommit?: boolean;
  /** Called on pointerup when wantsCommit is false, to advance phase. */
  onPhaseComplete?(start: Vec2, current: Vec2): void;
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
    this.wantsCommit = true;
  }
}
