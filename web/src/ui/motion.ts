// Motion shared by the interface. The values are those of desktop, see docs/web-v2/MOTION.md.

import { prefersReducedMotion } from './platform';

export const SIDEBAR_MS = 300;
export const STACK_MS = 300;
export const TAB_MS = 200;
export const OVERVIEW_MS = 400;
export const TAB_MOVE_MS = 250;
export const STACK_EASE = 'cubic-bezier(0.215, 0.61, 0.355, 1)';
export const TAB_EASE = 'cubic-bezier(0.25, 0.1, 0.25, 1)';

/** No motion for people who asked their system for that. */
export const duration = (ms: number): number => (prefersReducedMotion() ? 0 : ms);

/** The spring of the sidebar: damping ratio 1, mass 0.5, stiffness 500. */
export function spring(t: number): number {
  const x = Math.sqrt(500 / 0.5) * (SIDEBAR_MS / 1000) * t;
  return t >= 1 ? 1 : 1 - (1 + x) * Math.exp(-x);
}

/** TAB_EASE as a function. */
export function tabEase(t: number): number {
  if (t <= 0 || t >= 1) return Math.min(1, Math.max(0, t));
  const at = (a: number, b: number, s: number) => 3 * a * s * (1 - s) ** 2 + 3 * b * s * s * (1 - s) + s ** 3;
  let [low, high] = [0, 1];
  for (let i = 0; i < 20; i += 1) {
    const mid = (low + high) / 2;
    if (at(0.25, 0.25, mid) < t) low = mid;
    else high = mid;
  }
  return at(0.1, 1, low);
}
