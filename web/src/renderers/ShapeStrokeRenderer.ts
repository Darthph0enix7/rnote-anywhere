import type { Shape, Color, LineStyle, LineCap, FillStyle } from '@/types/rnote';
import rough from 'roughjs';

// ═══ Rough SVG path cache ══════════════════════════════════════════════════════

type RoughPathData = Array<{ d: string; stroke?: string; fill?: string }>;
const pathCache = new Map<string, RoughPathData>();
const PATH_CACHE_MAX = 300;

function pathCacheKey(opts: RoughShapeOptions, x: number, y: number, w: number, h: number): string {
  return `${opts.seed ?? 1}|${x}|${y}|${w}|${h}|${opts.fillStyle}|${opts.hachureAngle.toFixed(1)}|${opts.strokeWidth.toFixed(1)}|${Math.round(opts.strokeColor.r * 255)}_${Math.round(opts.strokeColor.g * 255)}_${Math.round(opts.strokeColor.b * 255)}_${opts.strokeColor.a.toFixed(2)}|${Math.round(opts.fillColor.r * 255)}_${Math.round(opts.fillColor.g * 255)}_${Math.round(opts.fillColor.b * 255)}_${opts.fillColor.a.toFixed(2)}`;
}

// ── Stable dot fill anchored to shape (frozen on draw) ──────────────────────
// Dot positions are relative to the shape origin, so they move and scale with
// the shape like an image texture. Grid cells are 0‑based local indices for
// deterministic hash stability.

function mulberry32(seed: number): () => number {
  let s = seed | 0;
  return () => {
    s = (s + 0x6d2b79f5) | 0;
    let t = Math.imul(s ^ (s >>> 15), 1 | s);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function hash2d(seed: number, x: number, y: number): number {
  let h = (seed + x * 374761393 + y * 668265263) | 0;
  h = Math.imul(h ^ (h >>> 13), 1274126177);
  return (h ^ (h >>> 16)) >>> 0;
}

function drawDotsFill(
  ctx: CanvasRenderingContext2D,
  x: number, y: number, w: number, h: number,
  opts: RoughShapeOptions,
) {
  const gap = Math.max(4, opts.strokeWidth * 4);
  const spacing = gap * 1.1;
  const baseRadius = Math.max(1, opts.strokeWidth * 0.55);
  const radiusJitter = baseRadius * 0.1;
  const maxRadius = baseRadius + radiusJitter;
  const jitterRadius = Math.max(0, (spacing - 2 * maxRadius) * 0.35);

  const firstCol = 0;
  const lastCol = Math.ceil(w / spacing);
  const firstRow = 0;
  const lastRow = Math.ceil(h / spacing);

  ctx.save();
  ctx.beginPath();
  ctx.rect(x, y, w, h);
  ctx.clip();
  ctx.fillStyle = rgba(opts.fillColor);

  for (let col = firstCol; col <= lastCol; col++) {
    for (let row = firstRow; row <= lastRow; row++) {
      const h = hash2d((opts.seed ?? 1) * 2654435761, col, row);
      const rng = mulberry32(h);

      const jitterAngle = rng() * Math.PI * 2;
      const jitterDist = rng() * jitterRadius;
      const cx = x + col * spacing + spacing / 2 + Math.cos(jitterAngle) * jitterDist;
      const cy = y + row * spacing + spacing / 2 + Math.sin(jitterAngle) * jitterDist;
      if (cx < x || cx > x + w || cy < y || cy > y + h) continue;

      const radius = baseRadius + (rng() - 0.5) * 2 * radiusJitter;
      ctx.beginPath();
      ctx.arc(cx, cy, radius, 0, Math.PI * 2);
      ctx.fill();
    }
  }
  ctx.restore();
}

// ── Shared helpers ──────────────────────────────────────────────────────────

function rgba(c: Color): string {
  return `rgba(${Math.round(c.r * 255)},${Math.round(c.g * 255)},${Math.round(c.b * 255)},${c.a})`;
}

function roughFillStyle(style: FillStyle): string {
  switch (style) {
    case 'solid': return 'solid';
    case 'hachure': return 'hachure';
    case 'zig_zag': return 'zigzag';
    case 'zig_zag_line': return 'zigzag-line';
    case 'crosshatch': return 'cross-hatch';
    case 'dots': return 'dots';
    case 'dashed': return 'dashed';
    default: return 'hachure';
  }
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
  if (color.a < 0.002) return;
  ctx.save();
  ctx.strokeStyle = rgba(color);
  ctx.lineWidth = strokeWidth;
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
  if (color.a < 0.002) return;
  const dx = tipX - startX, dy = tipY - startY;
  const shaftLen = Math.sqrt(dx * dx + dy * dy);
  if (shaftLen < 0.01) return;

  const ux = dx / shaftLen, uy = dy / shaftLen;
  const armAngle = Math.PI / 5.5;
  const headLength = Math.max(strokeWidth * 8, 24);
  const cosA = Math.cos(armAngle), sinA = Math.sin(armAngle);

  const revX = -ux, revY = -uy;
  const leftDirX = revX * cosA - revY * sinA;
  const leftDirY = revX * sinA + revY * cosA;
  const rightDirX = revX * cosA + revY * sinA;
  const rightDirY = -revX * sinA + revY * cosA;

  const leftEndX = tipX + leftDirX * headLength;
  const leftEndY = tipY + leftDirY * headLength;
  const rightEndX = tipX + rightDirX * headLength;
  const rightEndY = tipY + rightDirY * headLength;

  drawLine(ctx, startX, startY, tipX, tipY, color, strokeWidth, lineStyle, lineCap);
  drawLine(ctx, tipX, tipY, leftEndX, leftEndY, color, strokeWidth, lineStyle, lineCap);
  drawLine(ctx, tipX, tipY, rightEndX, rightEndY, color, strokeWidth, lineStyle, lineCap);
}

function drawQuadBez(
  ctx: CanvasRenderingContext2D,
  startX: number, startY: number,
  cpX: number, cpY: number,
  endX: number, endY: number,
  strokeColor: Color, strokeWidth: number,
  lineStyle: LineStyle, lineCap: LineCap,
  fillColor?: Color,
) {
  const hasStroke = strokeColor.a > 0.002 && strokeWidth > 0.01;
  const hasFill = fillColor && fillColor.a > 0.002;

  if (!hasStroke && !hasFill) return;
  ctx.save();

  // Fill: closed shape (curve + straight line back to start)
  if (hasFill) {
    ctx.fillStyle = rgba(fillColor!);
    ctx.beginPath();
    ctx.moveTo(startX, startY);
    ctx.quadraticCurveTo(cpX, cpY, endX, endY);
    ctx.closePath();
    ctx.fill();
  }

  // Stroke: open curve only
  if (hasStroke) {
    ctx.strokeStyle = rgba(strokeColor);
    ctx.lineWidth = strokeWidth;
    ctx.lineCap = lineStyle === 'dotted' ? 'round' : (lineCap === 'rounded' ? 'round' : 'butt');
    ctx.lineJoin = 'round';
    ctx.setLineDash(getDashPattern(lineStyle, strokeWidth));
    ctx.beginPath();
    ctx.moveTo(startX, startY);
    ctx.quadraticCurveTo(cpX, cpY, endX, endY);
    ctx.stroke();
  }

  ctx.restore();
}

function drawCubBez(
  ctx: CanvasRenderingContext2D,
  startX: number, startY: number,
  cp1X: number, cp1Y: number,
  cp2X: number, cp2Y: number,
  endX: number, endY: number,
  strokeColor: Color, strokeWidth: number,
  lineStyle: LineStyle, lineCap: LineCap,
  fillColor?: Color,
) {
  const hasStroke = strokeColor.a > 0.002 && strokeWidth > 0.01;
  const hasFill = fillColor && fillColor.a > 0.002;

  if (!hasStroke && !hasFill) return;
  ctx.save();

  if (hasFill) {
    ctx.fillStyle = rgba(fillColor!);
    ctx.beginPath();
    ctx.moveTo(startX, startY);
    ctx.bezierCurveTo(cp1X, cp1Y, cp2X, cp2Y, endX, endY);
    ctx.closePath();
    ctx.fill();
  }

  if (hasStroke) {
    ctx.strokeStyle = rgba(strokeColor);
    ctx.lineWidth = strokeWidth;
    ctx.lineCap = lineStyle === 'dotted' ? 'round' : (lineCap === 'rounded' ? 'round' : 'butt');
    ctx.lineJoin = 'round';
    ctx.setLineDash(getDashPattern(lineStyle, strokeWidth));
    ctx.beginPath();
    ctx.moveTo(startX, startY);
    ctx.bezierCurveTo(cp1X, cp1Y, cp2X, cp2Y, endX, endY);
    ctx.stroke();
  }

  ctx.restore();
}

// ── Smooth ellipse ──────────────────────────────────────────────────────────
// Drawn in local coordinates (centered at origin, radii (rx, ry)). The caller
// applies the affine transform so the local axes map to the world axes.

function drawSmoothEllipse(
  ctx: CanvasRenderingContext2D,
  rx: number, ry: number,
  opts: SmoothShapeOptions,
) {
  if (rx < 0.1 || ry < 0.1) return;
  ctx.save();
  if (opts.fillColor.a > 0.002) {
    ctx.fillStyle = rgba(opts.fillColor);
    ctx.beginPath();
    ctx.ellipse(0, 0, rx, ry, 0, 0, Math.PI * 2);
    ctx.fill();
  }
  if (opts.strokeColor.a > 0.002 && opts.strokeWidth > 0.01) {
    ctx.strokeStyle = rgba(opts.strokeColor);
    ctx.lineWidth = opts.strokeWidth;
    ctx.lineJoin = 'round';
    ctx.setLineDash(getDashPattern(opts.lineStyle, opts.strokeWidth));
    ctx.beginPath();
    ctx.ellipse(0, 0, rx, ry, 0, 0, Math.PI * 2);
    ctx.stroke();
  }
  ctx.restore();
}

function drawSmoothRect(
  ctx: CanvasRenderingContext2D,
  x: number, y: number, w: number, h: number,
  strokeW: number, strokeColor: Color,
  lineStyle: LineStyle, lineCap: LineCap,
  fillColor: Color,
) {
  ctx.save();
  if (fillColor.a > 0.002) {
    ctx.fillStyle = rgba(fillColor);
    ctx.fillRect(x, y, w, h);
  }
  if (strokeColor.a > 0.002 && strokeW > 0.01) {
    ctx.strokeStyle = rgba(strokeColor);
    ctx.lineWidth = strokeW;
    ctx.lineJoin = lineCap === 'rounded' ? 'round' : 'miter';
    ctx.lineCap = lineStyle === 'dotted' ? 'round' : (lineCap === 'rounded' ? 'round' : 'butt');
    ctx.setLineDash(getDashPattern(lineStyle, strokeW));
    ctx.strokeRect(x, y, w, h);
    ctx.setLineDash([]);
  }
  ctx.restore();
}

/** Helper: draw a single cell (used by grid renderer). Avoids redundant save/restore. */
function drawSmoothRectCell(
  ctx: CanvasRenderingContext2D,
  x: number, y: number, w: number, h: number,
  strokeW: number, strokeColor: Color,
  lineStyle: LineStyle, lineCap: LineCap,
  fillColor: Color,
) {
  if (fillColor.a > 0.002) {
    ctx.fillStyle = rgba(fillColor);
    ctx.fillRect(x, y, w, h);
  }
  if (strokeColor.a > 0.002 && strokeW > 0.01) {
    ctx.strokeStyle = rgba(strokeColor);
    ctx.lineWidth = strokeW;
    ctx.lineJoin = lineCap === 'rounded' ? 'round' : 'miter';
    ctx.lineCap = lineStyle === 'dotted' ? 'round' : (lineCap === 'rounded' ? 'round' : 'butt');
    ctx.setLineDash(getDashPattern(lineStyle, strokeW));
    ctx.strokeRect(x, y, w, h);
    ctx.setLineDash([]);
  }
}

/** Helper: draw a single rough cell. */
function drawRoughRectCell(
  ctx: CanvasRenderingContext2D,
  x: number, y: number, w: number, h: number,
  opts: RoughShapeOptions,
) {
  if (w < 0.1 || h < 0.1) return;
  const key = pathCacheKey(opts, x, y, w, h);
  let svgPaths = pathCache.get(key);

  if (!svgPaths) {
    const rc = rough.generator({
      options: {
        roughness: 1, bowing: 1, strokeWidth: opts.strokeWidth, seed: opts.seed ?? 1,
        disableMultiStroke: true, disableMultiStrokeFill: true,
      },
    });
    const drawOpts: Record<string, unknown> = {};
    if (opts.strokeColor.a > 0.002 && opts.strokeWidth > 0.01) {
      drawOpts.stroke = rgba(opts.strokeColor);
      drawOpts.strokeWidth = opts.strokeWidth;
    }
    if (opts.fillColor.a > 0.002) {
      drawOpts.fill = rgba(opts.fillColor);
      drawOpts.fillStyle = roughFillStyle(opts.fillStyle);
      drawOpts.hachureAngle = opts.hachureAngle;
    }
    if (opts.fillStyle === 'dots' && opts.fillColor.a > 0.002) {
      svgPaths = rc.toPaths(
        rc.rectangle(x, y, w, h, { stroke: rgba(opts.strokeColor), strokeWidth: opts.strokeWidth }),
      ) as RoughPathData;
    } else {
      svgPaths = rc.toPaths(rc.rectangle(x, y, w, h, drawOpts)) as RoughPathData;
    }
    if (pathCache.size >= PATH_CACHE_MAX) pathCache.delete(pathCache.keys().next().value!);
    pathCache.set(key, svgPaths);
  }

  ctx.save();
  ctx.beginPath();
  ctx.rect(x, y, w, h);
  ctx.clip();
  for (const p of svgPaths) { if (p.fill) { ctx.fillStyle = p.fill; ctx.fill(new Path2D(p.d)); } }
  if (opts.fillStyle === 'dots' && opts.fillColor.a > 0.002) {
    drawDotsFill(ctx, x, y, w, h, opts);
  }
  for (const p of svgPaths) { if (p.stroke) { ctx.strokeStyle = p.stroke; ctx.lineWidth = opts.strokeWidth * 1.8; ctx.stroke(new Path2D(p.d)); } }
  ctx.restore();
}

// ── Rough ellipse ───────────────────────────────────────────────────────────
// Mirrors the rough-rectangle pattern but with one critical difference:
// rough.js's rc.ellipse() generates paths that extend FAR beyond the smooth
// ellipse boundary (bezier approximation + roughness), so we do NOT clip the
// stroke/outline — only clip the custom dot fill.
//
//   1. Generate / cache rough.js SVG paths
//   2. Draw all paths (fill + stroke) WITHOUT clipping so the rough outline
//      is fully visible
//   3. Clip to smooth ellipse, then draw dots via drawDotsFill
// The local bbox is (-rx, -ry) to (rx, ry); the caller applies the affine.

function drawRoughEllipse(
  ctx: CanvasRenderingContext2D,
  x: number, y: number, rx: number, ry: number,
  opts: RoughShapeOptions,
  isPreview = false,
) {
  if (rx < 0.1 || ry < 0.1) return;
  const w = rx * 2, h = ry * 2;

  // Cache key (prefix 'e|' to avoid collision with rectangle cache)
  const kx = isPreview ? Math.round(x * 2) / 2 : x;
  const ky = isPreview ? Math.round(y * 2) / 2 : y;
  const kw = isPreview ? Math.round(w * 2) / 2 : w;
  const kh = isPreview ? Math.round(h * 2) / 2 : h;
  const key = `e|${pathCacheKey(opts, kx, ky, kw, kh)}`;
  let svgPaths = pathCache.get(key);

  if (!svgPaths) {
    // rc.ellipse(cx, cy, w, h) uses (cx,cy) as the CENTER and (w,h) as
    // full width/height, NOT a bounding-box corner like rc.rectangle does.
    // The caller passes the bbox origin (x,y) = (-rx, -ry), so the center
    // is (x + rx, y + ry) = (0, 0).
    const cx = x + rx, cy = y + ry;
    if (opts.fillStyle === 'dots' && opts.fillColor.a > 0.002) {
      const rc = rough.generator({
        options: {
          roughness: 1, bowing: 1, strokeWidth: opts.strokeWidth, seed: opts.seed ?? 1,
          disableMultiStroke: true, disableMultiStrokeFill: true,
        },
      });
      svgPaths = rc.toPaths(
        rc.ellipse(cx, cy, w, h, { stroke: rgba(opts.strokeColor), strokeWidth: opts.strokeWidth }),
      ) as RoughPathData;
    } else {
      const rc = rough.generator({
        options: {
          roughness: 1, bowing: 1, strokeWidth: opts.strokeWidth, seed: opts.seed ?? 1,
          disableMultiStroke: true, disableMultiStrokeFill: true,
        },
      });
      const drawOpts: Record<string, unknown> = {};
      if (opts.strokeColor.a > 0.002 && opts.strokeWidth > 0.01) {
        drawOpts.stroke = rgba(opts.strokeColor);
        drawOpts.strokeWidth = opts.strokeWidth;
      }
      if (opts.fillColor.a > 0.002) {
        drawOpts.fill = rgba(opts.fillColor);
        drawOpts.fillStyle = roughFillStyle(opts.fillStyle);
        drawOpts.hachureAngle = opts.hachureAngle;
      }
      svgPaths = rc.toPaths(rc.ellipse(cx, cy, w, h, drawOpts)) as RoughPathData;
    }
    if (pathCache.size >= PATH_CACHE_MAX) pathCache.delete(pathCache.keys().next().value!);
    pathCache.set(key, svgPaths);
  }

  // Draw ALL rough.js paths unclipped — the rough outline extends far beyond
  // the smooth ellipse (28-48 px for typical sizes), so a smooth-ellipse clip
  // would destroy the outline and make the ellipse look like meaningless
  // curves. The dot fill (below) is the only thing that needs clipping.
  for (const p of svgPaths) {
    if (p.fill && p.fill !== 'none') {
      ctx.fillStyle = p.fill;
      ctx.fill(new Path2D(p.d));
    }
  }
  for (const p of svgPaths) {
    if (p.stroke && p.stroke !== 'none') {
      ctx.strokeStyle = p.stroke;
      ctx.lineWidth = opts.strokeWidth * 1.8;
      ctx.stroke(new Path2D(p.d));
    }
  }

  // Custom dot fill — clipped to the smooth ellipse so dots don't bleed
  // outside the shape.
  if (opts.fillStyle === 'dots' && opts.fillColor.a > 0.002) {
    ctx.save();
    ctx.beginPath();
    ctx.ellipse(x + rx, y + ry, rx, ry, 0, 0, Math.PI * 2);
    ctx.clip();
    drawDotsFill(ctx, x, y, w, h, opts);
    ctx.restore();
  }
}

// ── Rough rectangle ─────────────────────────────────────────────────────────

function drawRoughRect(
  ctx: CanvasRenderingContext2D,
  x: number, y: number, w: number, h: number,
  opts: RoughShapeOptions,
  isPreview = false,
) {
  if (w < 0.1 || h < 0.1) return;
  ctx.save();
  ctx.beginPath();
  ctx.rect(x, y, w, h);
  ctx.clip();

  const kx = isPreview ? Math.round(x * 2) / 2 : x;
  const ky = isPreview ? Math.round(y * 2) / 2 : y;
  const kw = isPreview ? Math.round(w * 2) / 2 : w;
  const kh = isPreview ? Math.round(h * 2) / 2 : h;
  const key = pathCacheKey(opts, kx, ky, kw, kh);
  let svgPaths = pathCache.get(key);

  if (!svgPaths) {
    if (opts.fillStyle === 'dots' && opts.fillColor.a > 0.002) {
      const rc = rough.generator({
        options: {
          roughness: 1,
          bowing: 1,
          strokeWidth: opts.strokeWidth,
          seed: opts.seed ?? 1,
          disableMultiStroke: true,
          disableMultiStrokeFill: true,
        },
      });
      svgPaths = rc.toPaths(
        rc.rectangle(x, y, w, h, { stroke: rgba(opts.strokeColor), strokeWidth: opts.strokeWidth }),
      ) as RoughPathData;
    } else {
      const rc = rough.generator({
        options: {
          roughness: 1,
          bowing: 1,
          strokeWidth: opts.strokeWidth,
          seed: opts.seed ?? 1,
          disableMultiStroke: true,
          disableMultiStrokeFill: true,
        },
      });
      const drawOpts: Record<string, unknown> = {};
      if (opts.strokeColor.a > 0.002 && opts.strokeWidth > 0.01) {
        drawOpts.stroke = rgba(opts.strokeColor);
        drawOpts.strokeWidth = opts.strokeWidth;
      }
      if (opts.fillColor.a > 0.002) {
        drawOpts.fill = rgba(opts.fillColor);
        drawOpts.fillStyle = roughFillStyle(opts.fillStyle);
        drawOpts.hachureAngle = opts.hachureAngle;
      }
      svgPaths = rc.toPaths(rc.rectangle(x, y, w, h, drawOpts)) as RoughPathData;
    }
    if (pathCache.size >= PATH_CACHE_MAX) pathCache.delete(pathCache.keys().next().value!);
    pathCache.set(key, svgPaths);
  }

  for (const p of svgPaths) { if (p.fill) { ctx.fillStyle = p.fill; ctx.fill(new Path2D(p.d)); } }
  // Dots under the outline
  if (opts.fillStyle === 'dots' && opts.fillColor.a > 0.002) {
    drawDotsFill(ctx, x, y, w, h, opts);
  }
  for (const p of svgPaths) { if (p.stroke) { ctx.strokeStyle = p.stroke; ctx.lineWidth = opts.strokeWidth * 1.8; ctx.stroke(new Path2D(p.d)); } }

  ctx.restore();
}

// ── Exported types ──────────────────────────────────────────────────────────

export interface SmoothShapeOptions {
  strokeWidth: number;
  strokeColor: Color;
  fillColor: Color;
  lineStyle: LineStyle;
  lineCap: LineCap;
}

export interface RoughShapeOptions {
  strokeWidth: number;
  strokeColor: Color;
  fillColor: Color;
  fillStyle: FillStyle;
  hachureAngle: number;
  seed?: number;
}

// ── Public API ──────────────────────────────────────────────────────────────

export function renderShapeStroke(
  ctx: CanvasRenderingContext2D,
  shape: Shape,
  opts: SmoothShapeOptions,
) {
  if ('line' in shape) {
    const l = shape.line;
    drawLine(ctx, l.start[0], l.start[1], l.end[0], l.end[1], opts.strokeColor, opts.strokeWidth, opts.lineStyle, opts.lineCap);
  } else if ('arrow' in shape) {
    const a = shape.arrow;
    drawArrowHead(ctx, a.tip[0], a.tip[1], a.start[0], a.start[1], opts.strokeColor, opts.strokeWidth, opts.lineStyle, opts.lineCap);
  } else if ('rect' in shape) {
    const r = shape.rect;
    const affine = r.transform.affine;
    const hx = r.cuboid.half_extents[0];
    const hy = r.cuboid.half_extents[1];
    ctx.save();
    ctx.transform(affine[0], affine[3], affine[1], affine[4], affine[6], affine[7]);
    drawSmoothRect(ctx, -hx, -hy, hx * 2, hy * 2, opts.strokeWidth, opts.strokeColor, opts.lineStyle, opts.lineCap, opts.fillColor);
    ctx.restore();
  } else if ('grid' in shape) {
    const g = shape.grid;
    const aff = g.transform.affine;
    const hx = g.cell_half_extents[0];
    const hy = g.cell_half_extents[1];
    const w = hx * 2, hh = hy * 2;
    const cSign = g.col_sign ?? 1;
    const rSign = g.row_sign ?? 1;
    ctx.save();
    ctx.transform(aff[0], aff[3], aff[1], aff[4], aff[6], aff[7]);
    for (let r = 0; r < g.rows; r++) {
      for (let c = 0; c < g.cols; c++) {
        const lx = c * cSign * w - hx;
        const ly = r * rSign * hh - hy;
        drawSmoothRectCell(ctx, lx, ly, w, hh,
          opts.strokeWidth, opts.strokeColor, opts.lineStyle, opts.lineCap, opts.fillColor);
      }
    }
    ctx.restore();
  } else if ('quadbez' in shape) {
    const q = shape.quadbez;
    drawQuadBez(ctx, q.start[0], q.start[1], q.cp[0], q.cp[1], q.end[0], q.end[1],
      opts.strokeColor, opts.strokeWidth, opts.lineStyle, opts.lineCap,
      opts.fillColor.a > 0.002 ? opts.fillColor : undefined);
  } else if ('cubbez' in shape) {
    const c = shape.cubbez;
    drawCubBez(ctx, c.start[0], c.start[1], c.cp1[0], c.cp1[1], c.cp2[0], c.cp2[1], c.end[0], c.end[1],
      opts.strokeColor, opts.strokeWidth, opts.lineStyle, opts.lineCap,
      opts.fillColor.a > 0.002 ? opts.fillColor : undefined);
  } else if ('ellipse' in shape) {
    const e = shape.ellipse;
    const aff = e.transform.affine;
    const rx = Math.abs(e.radii[0]);
    const ry = Math.abs(e.radii[1]);
    ctx.save();
    ctx.transform(aff[0], aff[3], aff[1], aff[4], aff[6], aff[7]);
    drawSmoothEllipse(ctx, rx, ry, opts);
    ctx.restore();
  }
}

export function renderShapeStrokeRough(
  ctx: CanvasRenderingContext2D,
  shape: Shape,
  opts: RoughShapeOptions,
  isPreview = false,
) {
  if ('rect' in shape) {
    const r = shape.rect;
    const affine = r.transform.affine;
    const hx = r.cuboid.half_extents[0];
    const hy = r.cuboid.half_extents[1];
    ctx.save();
    ctx.transform(affine[0], affine[3], affine[1], affine[4], affine[6], affine[7]);
    drawRoughRect(ctx, -hx, -hy, hx * 2, hy * 2, opts, isPreview);
    ctx.restore();
  } else if ('grid' in shape) {
    const g = shape.grid;
    const aff = g.transform.affine;
    const hx = g.cell_half_extents[0];
    const hy = g.cell_half_extents[1];
    const w = hx * 2, hh = hy * 2;
    const cSign = g.col_sign ?? 1;
    const rSign = g.row_sign ?? 1;
    ctx.save();
    ctx.transform(aff[0], aff[3], aff[1], aff[4], aff[6], aff[7]);
    for (let r = 0; r < g.rows; r++) {
      for (let c = 0; c < g.cols; c++) {
        const lx = c * cSign * w - hx;
        const ly = r * rSign * hh - hy;
        drawRoughRectCell(ctx, lx, ly, w, hh, opts);
      }
    }
    ctx.restore();
  } else if ('line' in shape) {
    const l = shape.line;
    drawLine(ctx, l.start[0], l.start[1], l.end[0], l.end[1], opts.strokeColor, opts.strokeWidth, 'solid', 'straight');
  } else if ('ellipse' in shape) {
    const e = shape.ellipse;
    const aff = e.transform.affine;
    const rx = Math.abs(e.radii[0]);
    const ry = Math.abs(e.radii[1]);
    ctx.save();
    ctx.transform(aff[0], aff[3], aff[1], aff[4], aff[6], aff[7]);
    drawRoughEllipse(ctx, -rx, -ry, rx, ry, opts, isPreview);
    ctx.restore();
  }
  // quadbez / cubbez / polyline / polygon: no rough rendering (TODO)
}
