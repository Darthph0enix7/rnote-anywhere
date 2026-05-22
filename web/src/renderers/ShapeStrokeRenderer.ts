// ShapeStroke renderer: draws geometric shapes with Canvas2D.
// Smooth: native Canvas2D paths. Rough: rough.js sketchy paths.

import rough from 'roughjs';
import type { Shape } from '@/types/rnote';

// ── Shape data interfaces ──────────────────────────────────────────────────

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
      hachure_angle?: number;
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

function colorToRgba(c: { r: number; g: number; b: number; a: number }): string {
  return `rgba(${Math.round(c.r * 255)},${Math.round(c.g * 255)},${Math.round(c.b * 255)},${c.a})`;
}

function isVisible(c: { r: number; g: number; b: number; a: number }): boolean {
  return c.a > 0.001;
}

// ── rough.js fillStyle mapping ─────────────────────────────────────────────

function mapFillStyle(rnoteFill: string | undefined): string {
  switch (rnoteFill) {
    case 'Hachure': case 'hachure': return 'hachure';
    case 'Solid': case 'solid': return 'solid';
    case 'ZigZag': case 'zig_zag': return 'zigzag';
    case 'ZigZagLine': case 'zig_zag_line': return 'zigzag-line';
    case 'Crosshatch': case 'crosshatch': return 'cross-hatch';
    case 'Dots': case 'dots': return 'dots';
    case 'Dashed': case 'dashed': return 'dashed';
    default: return 'hachure';
  }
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
    case 'dotted': ctx.setLineDash([2, 4]); break;
    case 'dashed_narrow': ctx.setLineDash([6, 4]); break;
    case 'dashed_equidistant': ctx.setLineDash([8, 8]); break;
    case 'dashed_wide': ctx.setLineDash([12, 6]); break;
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
  if ('line' in shape && shape.line) {
    ctx.moveTo(shape.line.start[0], shape.line.start[1]);
    ctx.lineTo(shape.line.end[0], shape.line.end[1]);
  } else if ('arrow' in shape && shape.arrow) {
    const a = shape.arrow;
    ctx.moveTo(a.start[0], a.start[1]);
    ctx.lineTo(a.tip[0], a.tip[1]);
    const dx = a.tip[0] - a.start[0], dy = a.tip[1] - a.start[1];
    const len = Math.sqrt(dx * dx + dy * dy);
    if (len > 1e-6) {
      const ux = dx / len, uy = dy / len;
      const aLen = 12, aAng = Math.PI / 6;
      const cA = Math.cos(aAng), sA = Math.sin(aAng);
      ctx.moveTo(a.tip[0] - (ux * cA - uy * sA) * aLen, a.tip[1] - (uy * cA + ux * sA) * aLen);
      ctx.lineTo(a.tip[0], a.tip[1]);
      ctx.lineTo(a.tip[0] - (ux * cA + uy * sA) * aLen, a.tip[1] - (uy * cA - ux * sA) * aLen);
    }
  } else if ('rect' in shape && shape.rect) {
    const r = shape.rect;
    const hx = r.cuboid.half_extents[0], hy = r.cuboid.half_extents[1];
    if (r.transform) {
      const a = r.transform.affine;
      ctx.save();
      ctx.transform(a[0], a[3], a[1], a[4], a[6], a[7]);
      ctx.rect(-hx, -hy, hx * 2, hy * 2);
      ctx.restore();
    } else {
      ctx.rect(-hx, -hy, hx * 2, hy * 2);
    }
  } else if ('ellipse' in shape && shape.ellipse) {
    const e = shape.ellipse;
    if (e.transform) {
      const a = e.transform.affine;
      ctx.save();
      ctx.transform(a[0], a[3], a[1], a[4], a[6], a[7]);
      ctx.ellipse(0, 0, e.radii[0], e.radii[1], 0, 0, Math.PI * 2);
      ctx.restore();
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
      for (let i = 1; i < pl.path.length; i++) ctx.lineTo(pl.path[i][0], pl.path[i][1]);
    }
  } else if ('polygon' in shape && shape.polygon) {
    const pg = shape.polygon;
    if (pg.path.length > 0) {
      ctx.moveTo(pg.path[0][0], pg.path[0][1]);
      for (let i = 1; i < pg.path.length; i++) ctx.lineTo(pg.path[i][0], pg.path[i][1]);
      ctx.closePath();
    }
  }

  if (hasFill) { ctx.fillStyle = colorToRgba(opts.fill_color!); ctx.fill(); }
  if (hasStroke) {
    ctx.strokeStyle = colorToRgba(opts.stroke_color);
    ctx.lineWidth = opts.stroke_width;
    applyLineStyle(ctx, opts.line_style);
    applyLineCap(ctx, opts.line_cap);
    ctx.stroke();
  }
}

// ── Rough style via rough.js ───────────────────────────────────────────────

interface RoughOpts {
  stroke_width: number;
  stroke_color: { r: number; g: number; b: number; a: number };
  fill_color?: { r: number; g: number; b: number; a: number };
  fill_style?: string;
  hachure_angle?: number;
  seed?: number;
}

function drawShapeRough(
  ctx: CanvasRenderingContext2D,
  shape: Shape,
  opts: RoughOpts,
) {
  const hasStroke = isVisible(opts.stroke_color) && opts.stroke_width > 0;
  const hasFill = opts.fill_color && isVisible(opts.fill_color);
  if (!hasStroke && !hasFill) return;

  const roughOpts: Record<string, unknown> = {
    strokeWidth: opts.stroke_width,
    roughness: 1,
    bowing: 1,
  };

  if (hasStroke) roughOpts.stroke = colorToRgba(opts.stroke_color);
  if (hasFill) {
    roughOpts.fill = colorToRgba(opts.fill_color!);
    roughOpts.fillStyle = mapFillStyle(opts.fill_style);
    if (opts.hachure_angle != null) roughOpts.hachureAngle = opts.hachure_angle * 180 / Math.PI;
  }
  if (opts.seed != null) roughOpts.seed = opts.seed;

  const gen = rough.generator();

  let drawable;

  if ('line' in shape && shape.line) {
    const l = shape.line;
    drawable = gen.line(l.start[0], l.start[1], l.end[0], l.end[1], roughOpts);
  } else if ('arrow' in shape && shape.arrow) {
    const a = shape.arrow;
    drawable = gen.line(a.start[0], a.start[1], a.tip[0], a.tip[1], roughOpts);
  } else if ('rect' in shape && shape.rect) {
    const r = shape.rect;
    const hx = r.cuboid.half_extents[0], hy = r.cuboid.half_extents[1];
    const cx = r.transform?.affine?.[6] ?? 0, cy = r.transform?.affine?.[7] ?? 0;
    drawable = gen.rectangle(cx - hx, cy - hy, hx * 2, hy * 2, roughOpts);
  } else if ('ellipse' in shape && shape.ellipse) {
    const e = shape.ellipse;
    const rx = e.radii[0], ry = e.radii[1];
    const cx = e.transform?.affine?.[6] ?? 0, cy = e.transform?.affine?.[7] ?? 0;
    drawable = gen.ellipse(cx - rx, cy - ry, rx * 2, ry * 2, roughOpts);
  } else if ('quadbez' in shape && shape.quadbez) {
    const q = shape.quadbez;
    drawable = gen.curve([[q.start[0], q.start[1]], [q.cp[0], q.cp[1]], [q.end[0], q.end[1]]], roughOpts);
  } else if ('cubbez' in shape && shape.cubbez) {
    const c = shape.cubbez;
    drawable = gen.curve([[c.start[0], c.start[1]], [c.cp1[0], c.cp1[1]], [c.cp2[0], c.cp2[1]], [c.end[0], c.end[1]]], roughOpts);
  } else if ('polyline' in shape && shape.polyline) {
    const pl = shape.polyline;
    if (pl.path.length > 0) drawable = gen.linearPath(pl.path, roughOpts);
  } else if ('polygon' in shape && shape.polygon) {
    const pg = shape.polygon;
    if (pg.path.length > 0) drawable = gen.polygon(pg.path, roughOpts);
  }

  if (!drawable) return;

  const svgPaths = gen.toPaths(drawable) as Array<{ d: string; stroke?: string; fill?: string; strokeWidth?: number }>;
  for (const p of svgPaths) {
    const path2d = new Path2D(p.d);
    if (p.fill) {
      ctx.fillStyle = p.fill;
      ctx.fill(path2d);
    }
    if (p.stroke) {
      ctx.strokeStyle = p.stroke;
      ctx.lineWidth = p.strokeWidth ?? 1;
      ctx.stroke(path2d);
    }
  }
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
      fill_style: roughOpts.fill_style,
      hachure_angle: roughOpts.hachure_angle,
      seed: roughOpts.seed,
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
