import type { Background, PatternStyle, Color } from '@/types/rnote';
import { colorToRgba } from '@/utils/color';
import type { Vec2 } from '@/utils/geometry';
import { SQRT_THREE } from '@/utils/geometry';

const LINE_WIDTH = 0.5;
const DOTS_WIDTH = 1.5;
const HEXAGON_HEIGHT = 2.0;

function patternTileWidth(pattern: PatternStyle, patternSize: Vec2): number {
  if (pattern === 'isometric_grid' || pattern === 'isometric_dots') {
    return patternSize.y * SQRT_THREE;
  }
  return patternSize.x;
}

function patternTileHeight(pattern: PatternStyle, patternSize: Vec2): number {
  if (pattern === 'none') return 128;
  if (pattern === 'lines') return patternSize.y;
  if (pattern === 'isometric_grid' || pattern === 'isometric_dots') return patternSize.y;
  return patternSize.y;
}

export function backgroundTileSize(bg: Background): Vec2 {
  const ps: Vec2 = { x: bg.pattern_size[0], y: bg.pattern_size[1] };
  const px = patternTileWidth(bg.pattern, ps);
  const py = patternTileHeight(bg.pattern, ps);

  const tileMax = 128;
  const fx = tileMax / px;
  const fy = tileMax / py;
  const tw = fx > 1 ? Math.floor(fx) * px : px;
  const th = fy > 1 ? Math.floor(fy) * py : py;
  return { x: tw, y: th };
}

export function createPatternTile(bg: Background): HTMLCanvasElement | null {
  if (bg.pattern === 'none') return null;

  const ps: Vec2 = { x: bg.pattern_size[0], y: bg.pattern_size[1] };
  const tile = backgroundTileSize(bg);
  const canvas = document.createElement('canvas');
  const ctx = canvas.getContext('2d');
  if (!ctx) return null;

  canvas.width = Math.max(1, Math.ceil(tile.x));
  canvas.height = Math.max(1, Math.ceil(tile.y));

  ctx.fillStyle = colorToRgba(bg.color);
  ctx.fillRect(0, 0, canvas.width, canvas.height);

  const pColor = colorToRgba(bg.pattern_color);

  switch (bg.pattern) {
    case 'lines':
      drawLinesPattern(ctx, canvas.width, ps.y, pColor);
      break;
    case 'grid':
      drawGridPattern(ctx, canvas.width, canvas.height, ps, pColor);
      break;
    case 'dots':
      drawDotsPattern(ctx, ps, pColor);
      break;
    case 'isometric_grid':
      drawIsoGridPattern(ctx, ps.y, pColor);
      break;
    case 'isometric_dots':
      drawIsoDotsPattern(ctx, ps.y, pColor);
      break;
  }

  return canvas;
}

function drawLinesPattern(ctx: CanvasRenderingContext2D, _w: number, spacing: number, color: string) {
  ctx.strokeStyle = color;
  ctx.lineWidth = LINE_WIDTH;
  ctx.beginPath();
  ctx.moveTo(0, spacing / 2);
  ctx.lineTo(ctx.canvas.width, spacing / 2);
  ctx.stroke();
}

function drawGridPattern(ctx: CanvasRenderingContext2D, w: number, h: number, ps: Vec2, color: string) {
  ctx.strokeStyle = color;
  ctx.lineWidth = LINE_WIDTH;

  ctx.beginPath();
  ctx.moveTo(0, ps.y / 2);
  ctx.lineTo(w, ps.y / 2);
  ctx.stroke();

  ctx.beginPath();
  ctx.moveTo(ps.x / 2, 0);
  ctx.lineTo(ps.x / 2, h);
  ctx.stroke();
}

function drawDotsPattern(ctx: CanvasRenderingContext2D, _ps: Vec2, color: string) {
  ctx.fillStyle = color;
  const r = DOTS_WIDTH / 2 * 1.5;
  ctx.beginPath();
  ctx.arc(0, 0, r, 0, Math.PI * 2);
  ctx.fill();
}

function drawIsoGridPattern(ctx: CanvasRenderingContext2D, spacing: number, color: string) {
  const colWidth = spacing * SQRT_THREE;
  ctx.strokeStyle = color;
  ctx.lineWidth = LINE_WIDTH;

  ctx.beginPath();
  ctx.moveTo(LINE_WIDTH / 2, 0);
  ctx.lineTo(LINE_WIDTH / 2 + colWidth, spacing);
  ctx.stroke();

  ctx.beginPath();
  ctx.moveTo(LINE_WIDTH / 2 + colWidth, 0);
  ctx.lineTo(LINE_WIDTH / 2, spacing);
  ctx.stroke();

  ctx.beginPath();
  ctx.moveTo(LINE_WIDTH / 2 + colWidth * 0.5, 0);
  ctx.lineTo(LINE_WIDTH / 2 + colWidth * 0.5, spacing);
  ctx.stroke();

  ctx.beginPath();
  ctx.moveTo(LINE_WIDTH / 2, 0);
  ctx.lineTo(LINE_WIDTH / 2, spacing);
  ctx.stroke();
}

function drawIsoDotsPattern(ctx: CanvasRenderingContext2D, spacing: number, color: string) {
  const colWidth = spacing * SQRT_THREE;
  const hexW = (SQRT_THREE / 4) * HEXAGON_HEIGHT;

  ctx.fillStyle = color;
  ctx.beginPath();
  ctx.arc(colWidth * 0.5, 0, hexW, 0, Math.PI * 2);
  ctx.fill();

  ctx.beginPath();
  ctx.arc(0, spacing * 0.5, hexW, 0, Math.PI * 2);
  ctx.fill();
}

export function drawBackground(
  ctx: CanvasRenderingContext2D,
  bg: Background,
  docX: number,
  docY: number,
  docW: number,
  docH: number,
  cameraOffset: Vec2,
  cameraZoom: number,
) {
  ctx.save();
  ctx.setTransform(cameraZoom, 0, 0, cameraZoom, -cameraOffset.x, -cameraOffset.y);

  ctx.fillStyle = colorToRgba(bg.color);
  ctx.fillRect(docX, docY, docW, docH);

  if (bg.pattern !== 'none') {
    const tileCanvas = createPatternTile(bg);
    if (tileCanvas) {
      const pattern = ctx.createPattern(tileCanvas, 'repeat');
      if (pattern) {
        ctx.fillStyle = pattern;
        ctx.fillRect(docX, docY, docW, docH);
      }
    }
  }

  ctx.restore();
}

export function drawDocumentBorders(
  ctx: CanvasRenderingContext2D,
  borderColor: Color,
  showBorders: boolean,
  showOriginIndicator: boolean,
  docX: number,
  docY: number,
  docW: number,
  docH: number,
  formatWidth: number,
  formatHeight: number,
  layout: string,
  cameraOffset: Vec2,
  cameraZoom: number,
) {
  ctx.save();
  ctx.setTransform(cameraZoom, 0, 0, cameraZoom, -cameraOffset.x, -cameraOffset.y);

  if (showBorders) {
    ctx.strokeStyle = colorToRgba(borderColor);
    ctx.lineWidth = 1 / cameraZoom;
    ctx.strokeRect(docX, docY, docW, docH);

    if (layout === 'fixed_size' || layout === 'continuous_vertical') {
      const pageW = Math.min(formatWidth, docW);
      const numPages = Math.max(1, Math.ceil(docH / formatHeight));
      for (let i = 1; i < numPages; i++) {
        const y = docY + i * formatHeight;
        if (y < docY + docH) {
          ctx.beginPath();
          ctx.moveTo(docX, y);
          ctx.lineTo(docX + pageW, y);
          ctx.stroke();
        }
      }
    }
  }

  if (showOriginIndicator) {
    const crossSize = 10 / cameraZoom;
    ctx.strokeStyle = 'rgba(100, 100, 200, 0.5)';
    ctx.lineWidth = 1.5 / cameraZoom;
    ctx.beginPath();
    ctx.moveTo(-crossSize, 0);
    ctx.lineTo(crossSize, 0);
    ctx.moveTo(0, -crossSize);
    ctx.lineTo(0, crossSize);
    ctx.stroke();
  }

  ctx.restore();
}