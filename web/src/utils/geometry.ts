export interface Vec2 {
  x: number;
  y: number;
}

export interface Aabb {
  mins: Vec2;
  maxs: Vec2;
}

export function vec2(x: number, y: number): Vec2 {
  return { x, y };
}

export function v2add(a: Vec2, b: Vec2): Vec2 {
  return { x: a.x + b.x, y: a.y + b.y };
}

export function v2sub(a: Vec2, b: Vec2): Vec2 {
  return { x: a.x - b.x, y: a.y - b.y };
}

export function v2scale(v: Vec2, s: number): Vec2 {
  return { x: v.x * s, y: v.y * s };
}

export function v2componentmul(a: Vec2, b: Vec2): Vec2 {
  return { x: a.x * b.x, y: a.y * b.y };
}

export function v2lerp(a: Vec2, b: Vec2, t: number): Vec2 {
  return { x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * t };
}

export function v2magnitude(v: Vec2): number {
  return Math.sqrt(v.x * v.x + v.y * v.y);
}

export function v2zeros(): Vec2 {
  return { x: 0, y: 0 };
}

export function aabbNew(mins: Vec2, maxs: Vec2): Aabb {
  return {
    mins: { x: Math.min(mins.x, maxs.x), y: Math.min(mins.y, maxs.y) },
    maxs: { x: Math.max(mins.x, maxs.x), y: Math.max(mins.y, maxs.y) },
  };
}

export function aabbFromCenterHalfExtents(center: Vec2, half: Vec2): Aabb {
  return {
    mins: { x: center.x - half.x, y: center.y - half.y },
    maxs: { x: center.x + half.x, y: center.y + half.y },
  };
}

export function aabbWidth(a: Aabb): number {
  return a.maxs.x - a.mins.x;
}

export function aabbHeight(a: Aabb): number {
  return a.maxs.y - a.mins.y;
}

export function aabbCenter(a: Aabb): Vec2 {
  return {
    x: (a.mins.x + a.maxs.x) / 2,
    y: (a.mins.y + a.maxs.y) / 2,
  };
}

export function aabbContainsPoint(a: Aabb, p: Vec2): boolean {
  return p.x >= a.mins.x && p.x <= a.maxs.x && p.y >= a.mins.y && p.y <= a.maxs.y;
}

export function aabbIntersects(a: Aabb, b: Aabb): boolean {
  return a.mins.x <= b.maxs.x && a.maxs.x >= b.mins.x && a.mins.y <= b.maxs.y && a.maxs.y >= b.mins.y;
}

export function aabbMerge(a: Aabb, b: Aabb): Aabb {
  return {
    mins: { x: Math.min(a.mins.x, b.mins.x), y: Math.min(a.mins.y, b.mins.y) },
    maxs: { x: Math.max(a.maxs.x, b.maxs.x), y: Math.max(a.maxs.y, b.maxs.y) },
  };
}

export function aabbExtend(a: Aabb, margin: Vec2): Aabb {
  return {
    mins: { x: a.mins.x - margin.x, y: a.mins.y - margin.y },
    maxs: { x: a.maxs.x + margin.x, y: a.maxs.y + margin.y },
  };
}

export const SQRT_THREE = Math.sqrt(3);