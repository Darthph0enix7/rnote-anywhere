import type { Background, Color } from '@/types/rnote';
import { colorToRgba } from '@/utils/color';

// Rust DOTS_WIDTH = 1.5 (dot diameter in doc units). The web previously
// misused this value as a radius, doubling the dot size to 3.0, and
// compensated for zoom by growing the radius (`max(1.5, 1.5/zoom)`) which
// made dots merge into a solid fill when zoomed out. Rust draws a fixed
// doc-space dot with NO zoom compensation — the pattern scales with the
// document. Match that: radius = DOTS_WIDTH / 2.
const DOTS_WIDTH = 1.5;
const DOTS_RADIUS = DOTS_WIDTH * 0.5; // 0.75 doc units
const SQRT_THREE = 1.7320508075688772;

function visibleDocArea(
  cameraOffset: { x: number; y: number },
  cameraZoom: number,
  canvasW: number,
  canvasH: number,
): { minX: number; minY: number; maxX: number; maxY: number } {
  return {
    minX: cameraOffset.x / cameraZoom,
    minY: cameraOffset.y / cameraZoom,
    maxX: (cameraOffset.x + canvasW) / cameraZoom,
    maxY: (cameraOffset.y + canvasH) / cameraZoom,
  };
}

function drawLinesPattern(
  ctx: CanvasRenderingContext2D,
  docX: number,
  docY: number,
  docW: number,
  docH: number,
  visMinX: number,
  visMinY: number,
  visMaxX: number,
  visMaxY: number,
  ps: [number, number],
  color: string,
  lineW: number,
) {
  if (ps[1] <= 0) return;
  ctx.strokeStyle = color;
  ctx.lineWidth = lineW;
  ctx.beginPath();
  const firstY = docY + Math.ceil((visMinY - docY) / ps[1]) * ps[1];
  const lastY = Math.min(visMaxY, docY + docH);
  for (let y = firstY; y <= lastY; y += ps[1]) {
    ctx.moveTo(Math.max(docX, visMinX), y);
    ctx.lineTo(Math.min(docX + docW, visMaxX), y);
  }
  ctx.stroke();
}

function drawGridPattern(
  ctx: CanvasRenderingContext2D,
  docX: number,
  docY: number,
  docW: number,
  docH: number,
  visMinX: number,
  visMinY: number,
  visMaxX: number,
  visMaxY: number,
  ps: [number, number],
  color: string,
  lineW: number,
) {
  if (ps[0] <= 0 || ps[1] <= 0) return;
  ctx.strokeStyle = color;
  ctx.lineWidth = lineW;
  ctx.beginPath();
  {
    const firstY = docY + Math.ceil((visMinY - docY) / ps[1]) * ps[1];
    const lastY = Math.min(visMaxY, docY + docH);
    for (let y = firstY; y <= lastY; y += ps[1]) {
      ctx.moveTo(Math.max(docX, visMinX), y);
      ctx.lineTo(Math.min(docX + docW, visMaxX), y);
    }
  }
  {
    const firstX = docX + Math.ceil((visMinX - docX) / ps[0]) * ps[0];
    const lastX = Math.min(visMaxX, docX + docW);
    for (let x = firstX; x <= lastX; x += ps[0]) {
      ctx.moveTo(x, Math.max(docY, visMinY));
      ctx.lineTo(x, Math.min(docY + docH, visMaxY));
    }
  }
  ctx.stroke();
}

function drawDotsPattern(
  ctx: CanvasRenderingContext2D,
  docX: number,
  docY: number,
  docW: number,
  docH: number,
  visMinX: number,
  visMinY: number,
  visMaxX: number,
  visMaxY: number,
  ps: [number, number],
  color: string,
  r: number,
) {
  if (ps[0] <= 0 || ps[1] <= 0) return;
  ctx.fillStyle = color;
  const firstX = docX + Math.ceil((visMinX - docX) / ps[0]) * ps[0];
  const lastX = Math.min(visMaxX, docX + docW);
  const firstY = docY + Math.ceil((visMinY - docY) / ps[1]) * ps[1];
  const lastY = Math.min(visMaxY, docY + docH);
  for (let x = firstX; x <= lastX; x += ps[0]) {
    for (let y = firstY; y <= lastY; y += ps[1]) {
      ctx.beginPath();
      ctx.arc(x, y, r, 0, Math.PI * 2);
      ctx.fill();
    }
  }
}

function drawIsoGridPattern(
  ctx: CanvasRenderingContext2D,
  docX: number,
  docY: number,
  clipMinX: number,
  clipMinY: number,
  clipMaxX: number,
  clipMaxY: number,
  spacing: number,
  color: string,
  lineW: number,
) {
  // Rust gen_iso_grid_pattern: a tile of width `spacing * sqrt(3)` and height
  // `spacing` containing two diagonal lines (slopes ±1/sqrt(3)) and two
  // vertical lines (at x and x + width/2). Tiled, this is the classic
  // isometric/triangular grid: verticals every colW/2 and two continuous
  // diagonal families. There are NO horizontal lines.
  if (spacing <= 0) return;
  const colW = spacing * SQRT_THREE;
  ctx.strokeStyle = color;
  ctx.lineWidth = lineW;
  ctx.beginPath();

  // 1. Vertical family: x = docX + k * (colW / 2)
  const firstK = Math.ceil((clipMinX - docX) / (colW * 0.5));
  const lastK = Math.floor((clipMaxX - docX) / (colW * 0.5));
  for (let k = firstK; k <= lastK; k++) {
    const x = docX + k * colW * 0.5;
    ctx.moveTo(x, clipMinY);
    ctx.lineTo(x, clipMaxY);
  }

  // 2. Diagonal family D1 (slope +1/sqrt(3)):
  //    (x - docX) - sqrt(3) * (y - docY) = k * colW
  //    Project the visible AABB corners onto that axis to bound k so the
  //    lines keep appearing no matter how far the view is scrolled.
  const uMin = (clipMinX - docX) - SQRT_THREE * (clipMaxY - docY);
  const uMax = (clipMaxX - docX) - SQRT_THREE * (clipMinY - docY);
  const firstK1 = Math.floor(uMin / colW);
  const lastK1 = Math.ceil(uMax / colW);
  for (let k = firstK1; k <= lastK1; k++) {
    const yStart = Math.max(clipMinY, docY + (clipMinX - docX - k * colW) / SQRT_THREE);
    const yEnd = Math.min(clipMaxY, docY + (clipMaxX - docX - k * colW) / SQRT_THREE);
    if (yStart < yEnd) {
      const xStart = docX + k * colW + SQRT_THREE * (yStart - docY);
      const xEnd = docX + k * colW + SQRT_THREE * (yEnd - docY);
      ctx.moveTo(xStart, yStart);
      ctx.lineTo(xEnd, yEnd);
    }
  }

  // 3. Diagonal family D2 (slope -1/sqrt(3)):
  //    (x - docX) + sqrt(3) * (y - docY) = k * colW
  const vMin = (clipMinX - docX) + SQRT_THREE * (clipMinY - docY);
  const vMax = (clipMaxX - docX) + SQRT_THREE * (clipMaxY - docY);
  const firstK2 = Math.floor(vMin / colW);
  const lastK2 = Math.ceil(vMax / colW);
  for (let k = firstK2; k <= lastK2; k++) {
    const yStart = Math.max(clipMinY, docY + (k * colW - (clipMaxX - docX)) / SQRT_THREE);
    const yEnd = Math.min(clipMaxY, docY + (k * colW - (clipMinX - docX)) / SQRT_THREE);
    if (yStart < yEnd) {
      const xStart = docX + k * colW - SQRT_THREE * (yStart - docY);
      const xEnd = docX + k * colW - SQRT_THREE * (yEnd - docY);
      ctx.moveTo(xStart, yStart);
      ctx.lineTo(xEnd, yEnd);
    }
  }

  ctx.stroke();
}

function drawIsoDotsPattern(
  ctx: CanvasRenderingContext2D,
  docX: number,
  docY: number,
  docW: number,
  docH: number,
  visMinX: number,
  visMinY: number,
  visMaxX: number,
  visMaxY: number,
  spacing: number,
  color: string,
  r: number,
) {
  if (spacing <= 0) return;
  const colW = spacing * SQRT_THREE;
  ctx.fillStyle = color;

  const firstRow = Math.floor((visMinY - docY) / (spacing * 0.5)) - 1;
  const lastRow = Math.ceil((visMaxY - docY) / (spacing * 0.5)) + 1;

  for (let row = firstRow; row <= lastRow; row++) {
    const y = docY + row * spacing * 0.5;
    if (y < visMinY - spacing || y > visMaxY + spacing) continue;
    const xOff = (row % 2 === 0) ? 0 : colW * 0.5;
    const firstCol = Math.floor((visMinX - docX - xOff) / colW) - 1;
    const lastCol = Math.ceil((visMaxX - docX - xOff) / colW) + 1;
    for (let col = firstCol; col <= lastCol; col++) {
      const x = docX + xOff + col * colW;
      if (x < visMinX - colW || x > visMaxX + colW) continue;
      if (x < docX || x > docX + docW || y < docY || y > docY + docH) continue;
      ctx.beginPath();
      ctx.arc(x, y, r, 0, Math.PI * 2);
      ctx.fill();
    }
  }
}

export function drawBackground(
  ctx: CanvasRenderingContext2D,
  bg: Background,
  docX: number,
  docY: number,
  docW: number,
  docH: number,
  cameraOffset: { x: number; y: number },
  cameraZoom: number,
  canvasW: number,
  canvasH: number,
) {
  // Minimum zoom to render patterns (avoid sub-pixel artifacts)
  const minPatternZoom = 0.15;

  ctx.save();
  ctx.translate(-cameraOffset.x, -cameraOffset.y);
  ctx.scale(cameraZoom, cameraZoom);

  // Solid fill
  ctx.fillStyle = colorToRgba(bg.color);
  ctx.fillRect(docX, docY, docW, docH);

  if (bg.pattern !== 'none' && cameraZoom >= minPatternZoom) {
    const vis = visibleDocArea(cameraOffset, cameraZoom, canvasW, canvasH);
    const clipMinX = Math.max(docX, vis.minX);
    const clipMinY = Math.max(docY, vis.minY);
    const clipMaxX = Math.min(docX + docW, vis.maxX);
    const clipMaxY = Math.min(docY + docH, vis.maxY);

    if (clipMinX < clipMaxX && clipMinY < clipMaxY) {
      const ps = bg.pattern_size;
      const pColor = colorToRgba(bg.pattern_color);
      // Web extension: pattern_width multiplies line thickness / dot size
      // (default 1.0 = original look).
      const pw = bg.pattern_width ?? 1;
      const lineW = pw / cameraZoom;
      const dotR = DOTS_RADIUS * pw;

      switch (bg.pattern) {
        case 'lines':
          drawLinesPattern(ctx, docX, docY, docW, docH, clipMinX, clipMinY, clipMaxX, clipMaxY, ps, pColor, lineW);
          break;
        case 'grid':
          drawGridPattern(ctx, docX, docY, docW, docH, clipMinX, clipMinY, clipMaxX, clipMaxY, ps, pColor, lineW);
          break;
        case 'dots':
          drawDotsPattern(ctx, docX, docY, docW, docH, clipMinX, clipMinY, clipMaxX, clipMaxY, ps, pColor, dotR);
          break;
        case 'isometric_grid':
          drawIsoGridPattern(ctx, docX, docY, clipMinX, clipMinY, clipMaxX, clipMaxY, ps[1], pColor, lineW);
          break;
        case 'isometric_dots':
          drawIsoDotsPattern(ctx, docX, docY, docW, docH, clipMinX, clipMinY, clipMaxX, clipMaxY, ps[1], pColor, dotR);
          break;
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
  _layout: string,
  cameraOffset: { x: number; y: number },
  cameraZoom: number,
  canvasW: number,
  canvasH: number,
) {
  ctx.save();
  ctx.translate(-cameraOffset.x, -cameraOffset.y);
  ctx.scale(cameraZoom, cameraZoom);

  const vis = visibleDocArea(cameraOffset, cameraZoom, canvasW, canvasH);
  const lineW = 1 / cameraZoom;

  if (showBorders) {
    ctx.strokeStyle = colorToRgba(borderColor);
    ctx.lineWidth = lineW;

    // Outer document rectangle
    ctx.strokeRect(docX, docY, docW, docH);

    // Horizontal page separators
    if (formatHeight > 0) {
      const firstRow = Math.max(1, Math.ceil((vis.minY - docY) / formatHeight));
      const lastRow = Math.floor((vis.maxY - docY) / formatHeight);
      ctx.beginPath();
      for (let i = firstRow; i <= lastRow; i++) {
        const y = docY + i * formatHeight;
        if (y >= docY + docH - 0.01) continue;
        ctx.moveTo(Math.max(docX, vis.minX), y);
        ctx.lineTo(Math.min(docX + docW, vis.maxX), y);
      }
      ctx.stroke();
    }

    // Vertical page separators
    if (formatWidth > 0) {
      const firstCol = Math.max(1, Math.ceil((vis.minX - docX) / formatWidth));
      const lastCol = Math.floor((vis.maxX - docX) / formatWidth);
      // Only draw interior vertical lines if document is wider than one page
      if (docW > formatWidth * 1.01) {
        ctx.beginPath();
        for (let i = firstCol; i <= lastCol; i++) {
          const x = docX + i * formatWidth;
          if (x >= docX + docW - 0.01) continue;
          ctx.moveTo(x, Math.max(docY, vis.minY));
          ctx.lineTo(x, Math.min(docY + docH, vis.maxY));
        }
        ctx.stroke();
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