import type { Document } from '@/types/engine';
import { drawBackground, drawDocumentBorders } from './BackgroundRenderer';
import { renderStrokes } from './StrokeRenderer';
import type { Vec2 } from '@/utils/geometry';

export function renderDocument(
  ctx: CanvasRenderingContext2D,
  doc: Document,
  cameraOffset: Vec2,
  cameraZoom: number,
  canvasW: number,
  canvasH: number,
  opts?: Parameters<typeof renderStrokes>[6],
) {
  ctx.clearRect(0, 0, canvasW, canvasH);

  ctx.fillStyle = '#f6f5f4';
  ctx.fillRect(0, 0, canvasW, canvasH);

  drawBackground(
    ctx,
    doc.config.background,
    doc.x,
    doc.y,
    doc.width,
    doc.height,
    cameraOffset,
    cameraZoom,
    canvasW,
    canvasH,
  );

  drawDocumentBorders(
    ctx,
    doc.config.format.border_color,
    doc.config.format.show_borders,
    doc.config.format.show_origin_indicator,
    doc.x,
    doc.y,
    doc.width,
    doc.height,
    doc.config.format.width,
    doc.config.format.height,
    doc.config.layout,
    cameraOffset,
    cameraZoom,
    canvasW,
    canvasH,
  );

  renderStrokes(ctx, doc, cameraOffset, cameraZoom, canvasW, canvasH, opts);
}
