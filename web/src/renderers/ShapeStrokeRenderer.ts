import type { Shape, Color, LineStyle, LineCap } from '@/types/rnote';

function rgba(c: Color): string {
  return `rgba(${Math.round(c.r * 255)},${Math.round(c.g * 255)},${Math.round(c.b * 255)},${c.a})`;
}

function getDashPattern(style: LineStyle, strokeWidth: number): number[] {
  const w = Math.max(1, strokeWidth);
  switch (style) {
    case 'solid': return [];
    case 'dotted': return [0, w * 3];
    case 'dashed_narrow': return [w * 2, w * 1.5];
    case 'dashed_equidistant': return [w * 3, w * 3];
    case 'dashed_wide': return [w * 6, w * 3];
    default: return [];
  }
}

function drawLine(
  ctx: CanvasRenderingContext2D,
  x1: number, y1: number, x2: number, y2: number,
  color: Color, strokeWidth: number,
  lineStyle: LineStyle, lineCap: LineCap,
) {
  const alpha = color.a;
  if (alpha < 0.002) return;

  ctx.save();
  ctx.strokeStyle = rgba(color);
  ctx.lineWidth = strokeWidth;
  // Dotted needs round caps to render visible dots
  ctx.lineCap = lineStyle === 'dotted' ? 'round' : (lineCap === 'rounded' ? 'round' : 'butt');
  ctx.lineJoin = 'round';
  ctx.setLineDash(getDashPattern(lineStyle, strokeWidth));
  ctx.beginPath();
  ctx.moveTo(x1, y1);
  ctx.lineTo(x2, y2);
  ctx.stroke();
  ctx.restore();
}

function drawArrowHead(
  ctx: CanvasRenderingContext2D,
  tipX: number, tipY: number,
  startX: number, startY: number,
  color: Color, strokeWidth: number,
  lineStyle: LineStyle, lineCap: LineCap,
) {
  const alpha = color.a;
  if (alpha < 0.002) return;

  const dx = tipX - startX;
  const dy = tipY - startY;
  const shaftLen = Math.sqrt(dx * dx + dy * dy);
  if (shaftLen < 0.01) return;

  const ux = dx / shaftLen;
  const uy = dy / shaftLen;

  const armAngle = Math.PI / 5.5;
  const headLength = Math.max(strokeWidth * 8, 24);
  const cosA = Math.cos(armAngle);
  const sinA = Math.sin(armAngle);

  // Arm directions, rotated ±armAngle from reverse shaft direction
  const revX = -ux, revY = -uy;
  const leftDirX = revX * cosA - revY * sinA;
  const leftDirY = revX * sinA + revY * cosA;
  const rightDirX = revX * cosA + revY * sinA;
  const rightDirY = -revX * sinA + revY * cosA;

  const leftEndX = tipX + leftDirX * headLength;
  const leftEndY = tipY + leftDirY * headLength;
  const rightEndX = tipX + rightDirX * headLength;
  const rightEndY = tipY + rightDirY * headLength;

  // Shaft: start to tip (arms drawn on top, no gap)
  drawLine(ctx, startX, startY, tipX, tipY, color, strokeWidth, lineStyle, lineCap);

  // Arrow head: two styled strokes from tip outward
  drawLine(ctx, tipX, tipY, leftEndX, leftEndY, color, strokeWidth, lineStyle, lineCap);
  drawLine(ctx, tipX, tipY, rightEndX, rightEndY, color, strokeWidth, lineStyle, lineCap);
}

export interface SmoothShapeOptions {
  strokeWidth: number;
  strokeColor: Color;
  lineStyle: LineStyle;
  lineCap: LineCap;
}

export function renderShapeStroke(
  ctx: CanvasRenderingContext2D,
  shape: Shape,
  opts: SmoothShapeOptions,
) {
  if ('line' in shape) {
    const l = shape.line;
    drawLine(ctx, l.start[0], l.start[1], l.end[0], l.end[1],
      opts.strokeColor, opts.strokeWidth, opts.lineStyle, opts.lineCap);
  } else if ('arrow' in shape) {
    const a = shape.arrow;
    drawArrowHead(ctx, a.tip[0], a.tip[1], a.start[0], a.start[1],
      opts.strokeColor, opts.strokeWidth, opts.lineStyle, opts.lineCap);
  }
}
