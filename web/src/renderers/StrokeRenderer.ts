// Stroke rendering orchestrator.
// Dispatches to per-type renderers and handles the camera transform + culling.

import type { Document } from '@/types/engine';
import type { Vec2 } from '@/utils/geometry';
import { getMergedStrokes } from '@/store/documentStore';
import { filterVisibleStrokes } from '@/engine/strokes';
import { renderBrushStroke } from './BrushStrokeRenderer';
import { renderShapeStroke } from './ShapeStrokeRenderer';

export function renderStrokes(
  ctx: CanvasRenderingContext2D,
  _doc: Document,
  cameraOffset: Vec2,
  cameraZoom: number,
  canvasW: number,
  canvasH: number,
) {
  const strokes = getMergedStrokes();
  if (strokes.length === 0) return;

  // Compute viewport bounds in document space
  const viewportMinsX = cameraOffset.x / cameraZoom;
  const viewportMinsY = cameraOffset.y / cameraZoom;
  const viewportMaxsX = (cameraOffset.x + canvasW) / cameraZoom;
  const viewportMaxsY = (cameraOffset.y + canvasH) / cameraZoom;

  const visible = filterVisibleStrokes(strokes, { x: viewportMinsX, y: viewportMinsY }, { x: viewportMaxsX, y: viewportMaxsY });

  // Apply camera transform once
  ctx.save();
  ctx.translate(-cameraOffset.x, -cameraOffset.y);
  ctx.scale(cameraZoom, cameraZoom);

  let rendered = 0;

  for (const stroke of visible) {
    const data = stroke.data;

    try {
      if (data.brushstroke) {
        renderBrushStroke(ctx, data.brushstroke as unknown as Parameters<typeof renderBrushStroke>[1]);
        rendered++;
      } else if (data.shapestroke) {
        renderShapeStroke(ctx, data.shapestroke as unknown as Parameters<typeof renderShapeStroke>[1]);
        rendered++;
      } else if (data.textstroke) {
        // TODO: TextStroke rendering — Phase 1.1
      } else if (data.bitmapimage) {
        // TODO: BitmapImage rendering — Phase 1.2
      } else if (data.vectorimage) {
        // TODO: VectorImage rendering — Phase 1.2
      }
    } catch {
      // Silently skip malformed strokes
    }
  }

  ctx.restore();
}
