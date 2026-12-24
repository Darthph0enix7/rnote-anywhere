// Canvas2D tile drawing shared by the main thread and the tile worker.
// Draws synthetic variable-width strokes as filled paths.

import type { SyntheticStroke } from './strokes';

/** Minimal structural type for a 2D context, so this works with OffscreenCanvas too. */
export type Ctx2D = Pick<
  CanvasRenderingContext2D,
  | 'save'
  | 'restore'
  | 'beginPath'
  | 'moveTo'
  | 'lineTo'
  | 'quadraticCurveTo'
  | 'closePath'
  | 'fill'
  | 'arc'
  | 'clearRect'
  | 'getImageData'
  | 'fillStyle'
  | 'globalAlpha'
>;

/**
 * Draw one stroke as a single filled variable-width polygon: the outline is
 * the left edge going forward, then the right edge going backward, rounded
 * with quadratic midpoint smoothing; ends are capped with arcs.
 */
export function drawVariableWidthStroke(ctx: Ctx2D, stroke: SyntheticStroke, color: string): void {
  const pts = stroke.samples;
  if (pts.length === 0) return;

  ctx.fillStyle = color;

  if (pts.length === 1) {
    const p = pts[0]!;
    ctx.beginPath();
    ctx.arc(p.x, p.y, Math.max(0.25, p.w / 2), 0, Math.PI * 2);
    ctx.closePath();
    ctx.fill();
    return;
  }

  // Build left and right offset points perpendicular to the local tangent.
  const left: Array<{ x: number; y: number }> = [];
  const right: Array<{ x: number; y: number }> = [];
  for (let i = 0; i < pts.length; i++) {
    const prev = pts[Math.max(0, i - 1)]!;
    const next = pts[Math.min(pts.length - 1, i + 1)]!;
    let dx = next.x - prev.x;
    let dy = next.y - prev.y;
    const len = Math.hypot(dx, dy) || 1;
    dx /= len;
    dy /= len;
    const hw = Math.max(0.125, pts[i]!.w / 2);
    const nx = -dy;
    const ny = dx;
    left.push({ x: pts[i]!.x + nx * hw, y: pts[i]!.y + ny * hw });
    right.push({ x: pts[i]!.x - nx * hw, y: pts[i]!.y - ny * hw });
  }

  ctx.beginPath();
  // Left edge forward, smoothed with quadratic curves through midpoints.
  ctx.moveTo(left[0]!.x, left[0]!.y);
  for (let i = 1; i < left.length - 1; i++) {
    const midX = (left[i]!.x + left[i + 1]!.x) / 2;
    const midY = (left[i]!.y + left[i + 1]!.y) / 2;
    ctx.quadraticCurveTo(left[i]!.x, left[i]!.y, midX, midY);
  }
  ctx.lineTo(left[left.length - 1]!.x, left[left.length - 1]!.y);

  // Round cap at the end.
  const end = pts[pts.length - 1]!;
  const endR = Math.max(0.125, end.w / 2);
  ctx.arc(end.x, end.y, endR, 0, Math.PI * 2);

  // Right edge backward.
  ctx.lineTo(right[right.length - 1]!.x, right[right.length - 1]!.y);
  for (let i = right.length - 2; i >= 1; i--) {
    const midX = (right[i]!.x + right[i - 1]!.x) / 2;
    const midY = (right[i]!.y + right[i - 1]!.y) / 2;
    ctx.quadraticCurveTo(right[i]!.x, right[i]!.y, midX, midY);
  }
  ctx.lineTo(right[0]!.x, right[0]!.y);

  // Round cap at the start.
  const start = pts[0]!;
  const startR = Math.max(0.125, start.w / 2);
  ctx.arc(start.x, start.y, startR, 0, Math.PI * 2);

  ctx.closePath();
  ctx.fill();
}

/** Clear a tile and draw all of its strokes in one pass. */
export function drawTile(
  ctx: Ctx2D,
  size: number,
  strokes: readonly SyntheticStroke[],
  color = '#1d232a',
): void {
  ctx.clearRect(0, 0, size, size);
  ctx.save();
  for (const stroke of strokes) {
    drawVariableWidthStroke(ctx, stroke, color);
  }
  ctx.restore();
}
