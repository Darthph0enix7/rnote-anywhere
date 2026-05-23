// Selection visual rendering: dashed rect + corner handles + rotate node.
// Drawn after all strokes, on top of everything.
// Handle sizes are zoom-invariant (~10px screen), matching Rust's RESIZE_NODE_SIZE / total_zoom.

import type { Aabb, Vec2 } from '@/utils/geometry';

const SELECTION_COLOR = 'rgba(41, 98, 255, 0.8)';
const HANDLE_SIZE = 10; // screen pixels
const ROTATE_SIZE = 12; // screen pixels (diameter)

function drawDashedRect(
  ctx: CanvasRenderingContext2D,
  bounds: Aabb,
) {
  const w = bounds.maxs.x - bounds.mins.x;
  const h = bounds.maxs.y - bounds.mins.y;

  ctx.save();
  ctx.strokeStyle = SELECTION_COLOR;
  ctx.lineWidth = 1.5;
  ctx.setLineDash([8, 4]);
  ctx.strokeRect(bounds.mins.x, bounds.mins.y, w, h);
  ctx.setLineDash([]);
  ctx.restore();
}

function drawHandle(
  ctx: CanvasRenderingContext2D,
  center: Vec2,
  size: number,
) {
  const half = size / 2;
  ctx.fillStyle = 'white';
  ctx.fillRect(center.x - half, center.y - half, size, size);
  ctx.strokeStyle = SELECTION_COLOR;
  ctx.lineWidth = 1.5;
  ctx.strokeRect(center.x - half, center.y - half, size, size);
}

function drawRotateHandle(
  ctx: CanvasRenderingContext2D,
  center: Vec2,
  radius: number,
) {
  ctx.beginPath();
  ctx.arc(center.x, center.y, radius, 0, Math.PI * 2);
  ctx.fillStyle = 'white';
  ctx.fill();
  ctx.strokeStyle = SELECTION_COLOR;
  ctx.lineWidth = 1.5;
  ctx.stroke();
}

/**
 * Draw selection indicators: dashed bounding rect, 4 corner resize handles,
 * and 1 rotate handle on the right midpoint.
 * All handle sizes are divided by zoom to stay fixed on screen.
 */
export function drawSelection(
  ctx: CanvasRenderingContext2D,
  bounds: Aabb,
  zoom: number,
) {
  const invZoom = 1 / zoom;
  const hitMargin = 8 * invZoom; // visual indicator of clickable area

  const mx = bounds.mins.x;
  const my = bounds.mins.y;
  const Mx = bounds.maxs.x;
  const My = bounds.maxs.y;

  // Light expanded rect showing clickable hit-test area
  if ((Mx - mx) < hitMargin * 4 || (My - my) < hitMargin * 4) {
    ctx.save();
    ctx.setLineDash([2, 6]);
    ctx.lineWidth = 0.5;
    ctx.strokeStyle = 'rgba(41, 98, 255, 0.25)';
    ctx.strokeRect(mx - hitMargin, my - hitMargin, (Mx - mx) + hitMargin * 2, (My - my) + hitMargin * 2);
    ctx.setLineDash([]);
    ctx.restore();
  }

  // Dashed selection rect (geometric bounds)
  drawDashedRect(ctx, bounds);

  const halfHandle = (HANDLE_SIZE / 2) * invZoom;

  // Four corner handles (drawn slightly outside the bounds)
  drawHandle(ctx, { x: mx - halfHandle, y: my - halfHandle }, HANDLE_SIZE * invZoom);
  drawHandle(ctx, { x: Mx + halfHandle, y: my - halfHandle }, HANDLE_SIZE * invZoom);
  drawHandle(ctx, { x: mx - halfHandle, y: My + halfHandle }, HANDLE_SIZE * invZoom);
  drawHandle(ctx, { x: Mx + halfHandle, y: My + halfHandle }, HANDLE_SIZE * invZoom);

  // Rotate handle: right midpoint, slightly to the right of the top-right handle
  const rotateRadius = (ROTATE_SIZE / 2) * invZoom;
  drawRotateHandle(ctx, {
    x: Mx + halfHandle,
    y: (My + my) / 2,
  }, rotateRadius);
}

/**
 * Draw a lasso / rectangle selection preview (while user is dragging to select).
 * Drawn in document space inside the camera transform.
 */
export function drawLassoPreview(
  ctx: CanvasRenderingContext2D,
  points: Vec2[],
  mode: string,
  _zoom: number,
) {
  if (points.length < 2) return;

  ctx.save();
  ctx.setLineDash([6, 3]);
  ctx.lineWidth = 1.5;
  ctx.strokeStyle = 'rgba(41, 98, 255, 0.6)';

  if (mode === 'rectangle') {
    const a = points[0], b = points[points.length - 1];
    const x = Math.min(a.x, b.x), y = Math.min(a.y, b.y);
    const w = Math.abs(b.x - a.x), h = Math.abs(b.y - a.y);
    ctx.fillStyle = 'rgba(41, 98, 255, 0.05)';
    ctx.fillRect(x, y, w, h);
    ctx.strokeRect(x, y, w, h);
  } else {
    ctx.beginPath();
    ctx.moveTo(points[0].x, points[0].y);
    for (let i = 1; i < points.length; i++) ctx.lineTo(points[i].x, points[i].y);
    if (mode === 'polygon') { ctx.closePath(); ctx.fillStyle = 'rgba(41, 98, 255, 0.05)'; ctx.fill(); }
    ctx.stroke();
  }

  ctx.setLineDash([]);
  ctx.restore();
}
