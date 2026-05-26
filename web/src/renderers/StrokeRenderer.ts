// Stroke rendering orchestrator.
// Dispatches to per-type renderers and handles the camera transform + culling.

import type { Document } from '@/types/engine';
import type { Vec2 } from '@/utils/geometry';
import { getMergedStrokes } from '@/store/documentStore';
import { filterVisibleStrokes } from '@/engine/strokes';
import { renderBrushStroke, type BrushStrokeData } from './BrushStrokeRenderer';
import { renderShapeStroke, renderShapeStrokeRough } from './ShapeStrokeRenderer';
import { renderTextStroke } from './TextStrokeRenderer';
import { renderBitmapImage } from './BitmapImageRenderer';
import { renderVectorImage } from './VectorImageRenderer';
import { selectionStore } from '@/store/selectionStore';
import { drawSelection, drawLassoPreview } from './SelectionRenderer';

export function renderStrokes(
  ctx: CanvasRenderingContext2D,
  _doc: Document,
  cameraOffset: Vec2,
  cameraZoom: number,
  canvasW: number,
  canvasH: number,
  opts?: { skipStrokeKey?: number; activeBrushStroke?: BrushStrokeData; showSelection?: boolean },
) {
  const strokes = getMergedStrokes();
  const activeBrushStroke = opts?.activeBrushStroke;
  const showSelection = opts?.showSelection !== false;
  if (strokes.length === 0 && !activeBrushStroke) return;

  const viewportMinsX = cameraOffset.x / cameraZoom;
  const viewportMinsY = cameraOffset.y / cameraZoom;
  const viewportMaxsX = (cameraOffset.x + canvasW) / cameraZoom;
  const viewportMaxsY = (cameraOffset.y + canvasH) / cameraZoom;

  const visible = filterVisibleStrokes(strokes, { x: viewportMinsX, y: viewportMinsY }, { x: viewportMaxsX, y: viewportMaxsY });

  ctx.save();
  ctx.translate(-cameraOffset.x, -cameraOffset.y);
  ctx.scale(cameraZoom, cameraZoom);

  for (const stroke of visible) {
    if (opts?.skipStrokeKey != null && stroke.index === opts.skipStrokeKey) continue;
    const data = stroke.data;

    try {
      if (data.brushstroke) {
        renderBrushStroke(ctx, data.brushstroke as unknown as Parameters<typeof renderBrushStroke>[1]);
      } else if (data.shapestroke) {
        const ss = data.shapestroke as Record<string, unknown>;
        const shape = ss.shape as Parameters<typeof renderShapeStroke>[1] | undefined;
        const style = ss.style as Record<string, unknown> | undefined;
        if (shape && style?.smooth) {
          const smooth = style.smooth as Record<string, unknown>;
          renderShapeStroke(ctx, shape, {
            strokeWidth: (smooth.stroke_width as number) ?? 2,
            strokeColor: (smooth.stroke_color as { r: number; g: number; b: number; a: number }) ?? { r: 0, g: 0, b: 0, a: 1 },
            fillColor: (smooth.fill_color as { r: number; g: number; b: number; a: number }) ?? { r: 1, g: 1, b: 1, a: 0 },
            lineStyle: (smooth.line_style as import('@/types/rnote').LineStyle) ?? 'solid',
            lineCap: (smooth.line_cap as import('@/types/rnote').LineCap) ?? 'straight',
          });
        } else if (shape && style?.rough) {
          const rough = style.rough as Record<string, unknown>;
          renderShapeStrokeRough(ctx, shape, {
            strokeWidth: (rough.stroke_width as number) ?? 2.4,
            strokeColor: (rough.stroke_color as { r: number; g: number; b: number; a: number }) ?? { r: 0, g: 0, b: 0, a: 1 },
            fillColor: (rough.fill_color as { r: number; g: number; b: number; a: number }) ?? { r: 1, g: 1, b: 1, a: 0 },
            fillStyle: (rough.fill_style as import('@/types/rnote').FillStyle) ?? 'hachure',
            hachureAngle: (rough.hachure_angle as number) ?? -41,
            seed: (rough.seed as number | undefined),
          });
        }
      } else if (data.textstroke) {
        renderTextStroke(ctx, data.textstroke as unknown as Parameters<typeof renderTextStroke>[1]);
      } else if (data.bitmapimage) {
        renderBitmapImage(ctx, stroke.index, data.bitmapimage as unknown as Parameters<typeof renderBitmapImage>[2]);
      } else if (data.vectorimage) {
        renderVectorImage(ctx, stroke.index, data.vectorimage as unknown as Parameters<typeof renderVectorImage>[2]);
      }
    } catch {
      // Silently skip malformed strokes
    }
  }

  if (activeBrushStroke) {
    try {
      renderBrushStroke(ctx, activeBrushStroke);
    } catch {
      // Silently skip malformed stroke
    }
  }

  if (showSelection) {
    const selBounds = selectionStore.getState().bounds;
    const previewPts = selectionStore.getState().previewPoints;
    const previewMode = selectionStore.getState().previewMode;

    if (previewPts && previewPts.length >= 2 && previewMode) {
      drawLassoPreview(ctx, previewPts, previewMode, cameraZoom);
    }

    if (selBounds) {
      drawSelection(ctx, selBounds, cameraZoom);
    }
  }

  ctx.restore();
}
