// ShapeStroke renderer: draws geometric shapes with Canvas2D.

import type { Shape, Transform } from '@/types/rnote';

// ── Shape data interfaces (matching deserialized JSON) ─────────────────────

interface ShapeStrokeData {
  shape: Shape;
  style: {
    smooth?: {
      stroke_width: number;
      stroke_color: { r: number; g: number; b: number; a: number };
      fill_color?: { r: number; g: number; b: number; a: number };
      line_style?: string;
      line_cap?: string;
    };
    rough?: {
      stroke_width: number;
      stroke_color: { r: number; g: number; b: number; a: number };
      fill_color?: { r: number; g: number; b: number; a: number };
      fill_style?: string;
      seed?: number;
    };
    textured?: {
      stroke_width: number;
      stroke_color: { r: number; g: number; b: number; a: number };
      seed?: number;
    };
  };
}

// ── Helpers ────────────────────────────────────────────────────────────────

function applyTransform(ctx: CanvasRenderingContext2D, t: Transform): () => void {
  const a = t.affine;
  // transform affine is [m11, m12, m13, m21, m22, m23, m31, m32, m33]
  // ctx.setTransform(a, b, c, d, e, f)
  // where a=m11=scaleX, b=m21=skewY, c=m12=skewX, d=m22=scaleY, e=m31=translateX, f=m32=translateY
  ctx.save();
  ctx.transform(a[0], a[3], a[1], a[4], a[6], a[7]);
  return () => ctx.restore();
}

function colorToRgba(c: { r: number; g: number; b: number; a: number }): string {
  return `rgba(${Math.round(c.r * 255)},${Math.round(c.g * 255)},${Math.round(c.b * 255)},${c.a})`;
}

function isVisible(c: { r: number; g: number; b: number; a: number }): boolean {
  return c.a > 0.001;
}

// ── Smooth style shape rendering ───────────────────────────────────────────

interface SmoothOpts {
  stroke_width: number;
  stroke_color: { r: number; g: number; b: number; a: number };
  fill_color?: { r: number; g: number; b: number; a: number };
  line_style?: string;
  line_cap?: string;
}

function applyLineStyle(ctx: CanvasRenderingContext2D, lineStyle?: string) {
  ctx.setLineDash([]);
  switch (lineStyle) {
    case 'dotted':
      ctx.setLineDash([2, 4]);
      break;
    case 'dashed_narrow':
      ctx.setLineDash([6, 4]);
      break;
    case 'dashed_equidistant':
      ctx.setLineDash([8, 8]);
      break;
    case 'dashed_wide':
      ctx.setLineDash([12, 6]);
      break;
  }
}

function applyLineCap(ctx: CanvasRenderingContext2D, cap?: string) {
  ctx.lineCap = cap === 'rounded' ? 'round' : 'butt';
}

function drawShapeSmooth(
  ctx: CanvasRenderingContext2D,
  shape: Shape,
  opts: SmoothOpts,
) {
  const hasStroke = isVisible(opts.stroke_color) && opts.stroke_width > 0;
  const hasFill = opts.fill_color && isVisible(opts.fill_color);

  if (!hasStroke && !hasFill) return;

  ctx.beginPath();

  // ── Draw shape path ──────────────────────────────────────────────────
  if ('line' in shape && shape.line) {
    ctx.moveTo(shape.line.start[0], shape.line.start[1]);
    ctx.lineTo(shape.line.end[0], shape.line.end[1]);
  } else if ('arrow' in shape && shape.arrow) {
    const a = shape.arrow;
    ctx.moveTo(a.start[0], a.start[1]);
    ctx.lineTo(a.tip[0], a.tip[1]);
    const dx = a.tip[0] - a.start[0];
    const dy = a.tip[1] - a.start[1];
    const len = Math.sqrt(dx * dx + dy * dy);
    if (len > 1e-6) {
      const ux = dx / len;
      const uy = dy / len;
      const arrowLen = 12;
      const arrowAngle = Math.PI / 6;
      const cosA = Math.cos(arrowAngle);
      const sinA = Math.sin(arrowAngle);
      const lx1 = ux * cosA - uy * sinA;
      const ly1 = uy * cosA + ux * sinA;
      const lx2 = ux * cosA + uy * sinA;
      const ly2 = uy * cosA - ux * sinA;
      ctx.moveTo(a.tip[0] - lx1 * arrowLen, a.tip[1] - ly1 * arrowLen);
      ctx.lineTo(a.tip[0], a.tip[1]);
      ctx.lineTo(a.tip[0] - lx2 * arrowLen, a.tip[1] - ly2 * arrowLen);
    }
  } else if ('rect' in shape && shape.rect) {
    const r = shape.rect;
    const hx = r.cuboid.half_extents[0];
    const hy = r.cuboid.half_extents[1];
    if (r.transform) {
      const restore = applyTransform(ctx, r.transform);
      ctx.rect(-hx, -hy, hx * 2, hy * 2);
      restore();
    } else {
      ctx.rect(-hx, -hy, hx * 2, hy * 2);
    }
  } else if ('ellipse' in shape && shape.ellipse) {
    const e = shape.ellipse;
    if (e.transform) {
      const restore = applyTransform(ctx, e.transform);
      ctx.ellipse(0, 0, e.radii[0], e.radii[1], 0, 0, Math.PI * 2);
      restore();
    } else {
      ctx.ellipse(0, 0, e.radii[0], e.radii[1], 0, 0, Math.PI * 2);
    }
  } else if ('quadbez' in shape && shape.quadbez) {
    const q = shape.quadbez;
    ctx.moveTo(q.start[0], q.start[1]);
    ctx.quadraticCurveTo(q.cp[0], q.cp[1], q.end[0], q.end[1]);
  } else if ('cubbez' in shape && shape.cubbez) {
    const c = shape.cubbez;
    ctx.moveTo(c.start[0], c.start[1]);
    ctx.bezierCurveTo(c.cp1[0], c.cp1[1], c.cp2[0], c.cp2[1], c.end[0], c.end[1]);
  } else if ('polyline' in shape && shape.polyline) {
    const pl = shape.polyline;
    if (pl.path.length > 0) {
      ctx.moveTo(pl.path[0][0], pl.path[0][1]);
      for (let i = 1; i < pl.path.length; i++) {
        ctx.lineTo(pl.path[i][0], pl.path[i][1]);
      }
    }
  } else if ('polygon' in shape && shape.polygon) {
    const pg = shape.polygon;
    if (pg.path.length > 0) {
      ctx.moveTo(pg.path[0][0], pg.path[0][1]);
      for (let i = 1; i < pg.path.length; i++) {
        ctx.lineTo(pg.path[i][0], pg.path[i][1]);
      }
      ctx.closePath();
    }
  }

  // ── Fill + stroke ────────────────────────────────────────────────────
  if (hasFill) {
    ctx.fillStyle = colorToRgba(opts.fill_color!);
    ctx.fill();
  }
  if (hasStroke) {
    ctx.strokeStyle = colorToRgba(opts.stroke_color);
    ctx.lineWidth = opts.stroke_width;
    applyLineStyle(ctx, opts.line_style);
    applyLineCap(ctx, opts.line_cap);
    ctx.stroke();
  }
}

// ── Rough style shape rendering (deferred — draws as smooth outline) ───────

interface RoughOpts {
  stroke_width: number;
  stroke_color: { r: number; g: number; b: number; a: number };
  fill_color?: { r: number; g: number; b: number; a: number };
}

function drawShapeRough(
  ctx: CanvasRenderingContext2D,
  shape: Shape,
  opts: RoughOpts,
) {
  drawShapeSmooth(ctx, shape, {
    stroke_width: opts.stroke_width,
    stroke_color: opts.stroke_color,
    fill_color: opts.fill_color,
  });
}

// ── Public API ─────────────────────────────────────────────────────────────

export function renderShapeStroke(
  ctx: CanvasRenderingContext2D,
  data: ShapeStrokeData,
) {
  if (!data.shape || !data.style) return;

  const smoothOpts = data.style.smooth;
  if (smoothOpts) {
    drawShapeSmooth(ctx, data.shape, {
      stroke_width: smoothOpts.stroke_width ?? 2,
      stroke_color: smoothOpts.stroke_color ?? { r: 0, g: 0, b: 0, a: 1 },
      fill_color: smoothOpts.fill_color,
      line_style: smoothOpts.line_style,
      line_cap: smoothOpts.line_cap,
    });
    return;
  }

  const roughOpts = data.style.rough;
  if (roughOpts) {
    drawShapeRough(ctx, data.shape, {
      stroke_width: roughOpts.stroke_width ?? 2.4,
      stroke_color: roughOpts.stroke_color,
      fill_color: roughOpts.fill_color,
    });
    return;
  }

  const texturedOpts = data.style.textured;
  if (texturedOpts) {
    drawShapeSmooth(ctx, data.shape, {
      stroke_width: texturedOpts.stroke_width ?? 6,
      stroke_color: texturedOpts.stroke_color,
    });
    return;
  }
}
