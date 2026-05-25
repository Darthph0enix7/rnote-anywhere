import type { Vec2 } from '@/utils/geometry';

export interface ConstraintConfig {
  enabled: boolean;
  oneToOne: boolean;
  threeToTwo: boolean;
  golden: boolean;
}

/** Constrain a delta vector. Always allows horizontal + vertical snapping. */
export function constrainDelta(delta: Vec2, cfg: ConstraintConfig): Vec2 {
  if (!cfg.enabled) return delta;

  const candidates: Vec2[] = [];
  const dx = delta.x;
  const dy = delta.y;

  candidates.push({ x: dx, y: 0 }); // Horizontal
  candidates.push({ x: 0, y: dy }); // Vertical

  if (cfg.oneToOne) {
    if (Math.abs(dx) > Math.abs(dy)) {
      candidates.push({ x: dx, y: Math.abs(dx) * Math.sign(dy) });
    } else {
      candidates.push({ x: Math.abs(dy) * Math.sign(dx), y: dy });
    }
  }

  if (cfg.threeToTwo) {
    if (Math.abs(dx) > Math.abs(dy)) {
      candidates.push({ x: dx, y: Math.abs(dx / 1.5) * Math.sign(dy) });
    } else {
      candidates.push({ x: Math.abs(dy / 1.5) * Math.sign(dx), y: dy });
    }
  }

  if (cfg.golden) {
    const G = 1.618;
    if (Math.abs(dx) > Math.abs(dy)) {
      candidates.push({ x: dx, y: Math.abs(dx / G) * Math.sign(dy) });
    } else {
      candidates.push({ x: Math.abs(dy / G) * Math.sign(dx), y: dy });
    }
  }

  let closest = delta;
  let minDist = Infinity;
  for (const c of candidates) {
    const dist = (c.x - delta.x) ** 2 + (c.y - delta.y) ** 2;
    if (dist < minDist) {
      minDist = dist;
      closest = c;
    }
  }
  return closest;
}

/** Snap a position relative to start using constraints. */
export function snapToConstraints(current: Vec2, start: Vec2, cfg: ConstraintConfig): Vec2 {
  const delta = constrainDelta({ x: current.x - start.x, y: current.y - start.y }, cfg);
  return { x: start.x + delta.x, y: start.y + delta.y };
}
