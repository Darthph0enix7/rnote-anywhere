import type { Vec2 } from '@/utils/geometry';
import type { Shape } from '@/types/rnote';
import { snapToConstraints, type ConstraintConfig } from '@/engine/constraints';

export interface ShaperBuilder {
  /** Constrain and update current position. Returns the new current. */
  move(current: Vec2, start: Vec2, constraints: ConstraintConfig): Vec2;
  /** Produce the final shape using final current position. */
  build(start: Vec2, current: Vec2): Shape;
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
