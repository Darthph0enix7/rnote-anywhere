<script lang="ts">
  import { onMount } from 'svelte';
  import { documentStore, defaultDocument, getMergedStrokes } from '@/store/documentStore';
  import { cameraStore } from '@/store/cameraStore';
  import { selectionStore } from '@/store/selectionStore';
  import { toolStore } from '@/store/toolStore';
  import { eraserStore } from '@/store/eraserStore';
  import { brushStore, currentLayer, currentWidth, currentColor, currentPressureCurve } from '@/store/brushStore';
  import { eraserAabb } from '@/engine/eraser';
  import { SimpleBuilder } from '@/engine/builders/SimpleBuilder';
  import { CurvedBuilder } from '@/engine/builders/CurvedBuilder';
  import { ModeledBuilder } from '@/engine/builders/ModeledBuilder';
  import type { PathBuilder } from '@/engine/builders/common';
  import { makeElement } from '@/engine/builders/common';
  import { hitTest } from '@/engine/hitTest';
  import { renderDocument } from '@/renderers/Renderer';
  import { renderBrushStroke, stampTexturedStroke, type BrushStrokeData } from '@/renderers/BrushStrokeRenderer';
  import { drawBackground, drawDocumentBorders } from '@/renderers/BackgroundRenderer';
  import { renderStrokes } from '@/renderers/StrokeRenderer';
  import { renderShapeStroke, renderShapeStrokeRough, type SmoothShapeOptions, type RoughShapeOptions } from '@/renderers/ShapeStrokeRenderer';
  import type { Document } from '@/types/engine';
  import type { Aabb, Vec2 } from '@/utils/geometry';
  import type { PenPath, StrokeLayer, Element as RnoteElement } from '@/types/rnote';
  import type { Shape } from '@/types/rnote';
  import { shaperStore } from '@/store/shaperStore';
  import { LineBuilder, ArrowBuilder, RectangleBuilder, GridBuilder, CoordSystem2DBuilder, CoordSystem3DBuilder, QuadrantCoordSystem2DBuilder, QuadBezBuilder, CubBezBuilder, EllipseBuilder, FociEllipseBuilder, type ShaperBuilder } from '@/engine/builders/ShaperBuilders';
  import type { ConstraintConfig } from '@/engine/constraints';
  import { snapToConstraints } from '@/engine/constraints';

  let canvasEl: HTMLCanvasElement;
  let ctx: CanvasRenderingContext2D | null = null;
  let animFrameId: number = 0;
  let cssW = 800;
  let cssH = 600;
  let dpr = 1;

  let isDragging = false;
  let dragButton = 0;
  let lastMousePos = { x: 0, y: 0 };
  let dragged = false;
  let cursorStyle = 'crosshair';
  const CLICK_THRESHOLD = 3;

  // ── Manipulation state ────────────────────────────────────────────────────
  let manip: {
    type: 'translate' | 'resize' | 'rotate';
    handle: string;
    startDocPos: Vec2;
    startBounds: Aabb;
    startExtents: Vec2;
    lastApplied: Vec2;
  } | null = null;

  // ── Eraser state ──────────────────────────────────────────────────────────
  let eraserActive = false;
  let eraserPos: Vec2 | null = null;
  let eraserChanged = false; // history recording: only when the eraser actually modified strokes
  let manipChanged = false;  // history recording: only when a manipulation actually applied
  let eraserDown = false;

  // ── Brush state ───────────────────────────────────────────────────────────
  let brushBuilder: PathBuilder | null = null;
  let brushActive = false;
  let brushPath: PenPath | null = null;
  let brushStyle: BrushStrokeData['style'] | null = null;
  let brushLayer: StrokeLayer | null = null;
  let brushPreviewStroke: BrushStrokeData | null = null;
  let brushHasPressure = false;

  // Incremental texture preview: an offscreen canvas that accumulates the
  // in-progress textured stroke's dots (sprite stamps). Each frame only the
  // NEW segments are stamped (O(ΔN)), so fast drawing stays smooth. The
  // canvas is camera-baked: on pan/zoom mid-stroke it is cleared and all
  // segments are replayed with the new transform.
  let texturePreviewCanvas: HTMLCanvasElement | null = null;
  let texturePreviewCtx: CanvasRenderingContext2D | null = null;
  let textureStampedTo = 0;
  let textureCamKey = '';

  // Last pressure from pointer events (for stylus/tablet) - updated in pointer handlers below

  // Cached static rendering for brush performance
  let staticBgCanvas: HTMLCanvasElement | null = null;
  let staticStrokeCanvas: HTMLCanvasElement | null = null;
  let staticBgCtx: CanvasRenderingContext2D | null = null;
  let staticStrokeCtx: CanvasRenderingContext2D | null = null;
  let staticDirty = true;
  let staticW = 0;
  let staticH = 0;

  // ── Shaper state ───────────────────────────────────────────────────────────
  let shaperBuilder: ShaperBuilder | null = null;
  let shaperActive = false;
  let shaperStart: Vec2 | null = null;
  let shaperCurrent: Vec2 | null = null;
  let shaperShape: Shape | null = null;
  let shaperPreviewShapes: Shape[] | null = null;
  let shaperPreviewSeed: number = 1;

  // ── Selection preview (drawn inside renderDocument, under camera transform) ─
  let selPoints: Vec2[] = [];

  const HANDLE_HIT_DIST = 14;

  function getDoc(): Document {
    return documentStore.getState().document ?? defaultDocument;
  }

  function draw() {
    if (!ctx) return;
    const doc = getDoc();
    const cam = cameraStore.getState();

    if (brushActive && brushPreviewStroke) {
      if (!staticBgCanvas) {
        staticBgCanvas = document.createElement('canvas');
        staticBgCtx = staticBgCanvas.getContext('2d');
        staticDirty = true;
      }
      if (!staticStrokeCanvas) {
        staticStrokeCanvas = document.createElement('canvas');
        staticStrokeCtx = staticStrokeCanvas.getContext('2d');
        staticDirty = true;
      }
      if (staticBgCanvas && staticBgCtx && staticStrokeCanvas && staticStrokeCtx) {
        const targetW = canvasEl.width;
        const targetH = canvasEl.height;
        if (staticDirty || staticW !== targetW || staticH !== targetH) {
          staticW = targetW;
          staticH = targetH;
          staticBgCanvas.width = targetW;
          staticBgCanvas.height = targetH;
          staticStrokeCanvas.width = targetW;
          staticStrokeCanvas.height = targetH;

          // Background cache
          staticBgCtx.setTransform(1, 0, 0, 1, 0, 0);
          staticBgCtx.clearRect(0, 0, targetW, targetH);
          staticBgCtx.save();
          staticBgCtx.scale(dpr, dpr);
          drawBackground(
            staticBgCtx,
            doc.config.background,
            doc.x,
            doc.y,
            doc.width,
            doc.height,
            { x: cam.offset.x, y: cam.offset.y },
            cam.zoom,
            cssW,
            cssH,
          );
          drawDocumentBorders(
            staticBgCtx,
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
            { x: cam.offset.x, y: cam.offset.y },
            cam.zoom,
            cssW,
            cssH,
          );
          staticBgCtx.restore();

          // Strokes cache (skip selection overlays)
          staticStrokeCtx.setTransform(1, 0, 0, 1, 0, 0);
          staticStrokeCtx.clearRect(0, 0, targetW, targetH);
          staticStrokeCtx.save();
          staticStrokeCtx.scale(dpr, dpr);
          renderStrokes(
            staticStrokeCtx,
            doc,
            { x: cam.offset.x, y: cam.offset.y },
            cam.zoom,
            cssW,
            cssH,
            { showSelection: false },
          );
          staticStrokeCtx.restore();

          staticDirty = false;
        }

        const isMarkerLayer = brushLayer === 'highlighter';

        // ── Incremental textured preview ──────────────────────────────
        // Accumulate dots for the in-progress textured stroke into an
        // offscreen canvas: only NEW segments are stamped per frame.
        // Camera-baked: if pan/zoom changed mid-stroke, clear + replay all.
        // Only the sprite renderer uses incremental stamping; the prototype
        // renderers redraw the full path cheaply (single fill / few strokes).
        const texturedOpts = brushStyle?.textured;
        const protoKind = (texturedOpts as unknown as { prototype?: string } | undefined)?.prototype ?? 'sprite';
        const useIncremental = protoKind === 'sprite';
        if (texturedOpts && brushPath && !isMarkerLayer && useIncremental) {
          if (!texturePreviewCanvas) {
            texturePreviewCanvas = document.createElement('canvas');
            texturePreviewCtx = texturePreviewCanvas.getContext('2d');
          }
          if (texturePreviewCanvas && texturePreviewCtx) {
            // IMPORTANT: setting canvas.width/height UNCONDITIONALLY clears the
            // bitmap (spec: any assignment resets it). Only resize when the
            // dimensions actually changed, and then replay from segment 0.
            let needsReplay = false;
            if (texturePreviewCanvas.width !== targetW || texturePreviewCanvas.height !== targetH) {
              texturePreviewCanvas.width = targetW;
              texturePreviewCanvas.height = targetH;
              needsReplay = true;
            }
            const camKey = `${cam.zoom.toFixed(6)}|${cam.offset.x.toFixed(3)}|${cam.offset.y.toFixed(3)}|${dpr}`;
            if (needsReplay || camKey !== textureCamKey) {
              // Canvas resized or camera changed → clear and replay from segment 0
              texturePreviewCtx.setTransform(1, 0, 0, 1, 0, 0);
              texturePreviewCtx.clearRect(0, 0, targetW, targetH);
              textureStampedTo = 0;
              textureCamKey = camKey;
            }
            if (textureStampedTo < brushPath.segments.length) {
              texturePreviewCtx.setTransform(
                dpr * cam.zoom, 0, 0, dpr * cam.zoom,
                -cam.offset.x * dpr, -cam.offset.y * dpr,
              );
              stampTexturedStroke(texturePreviewCtx, brushPath, texturedOpts, textureStampedTo);
              textureStampedTo = brushPath.segments.length;
            }
          }
        }

        ctx.setTransform(1, 0, 0, 1, 0, 0);
        ctx.clearRect(0, 0, canvasEl.width, canvasEl.height);
        ctx.fillStyle = '#f6f5f4';
        ctx.fillRect(0, 0, canvasEl.width, canvasEl.height);
        ctx.drawImage(staticBgCanvas, 0, 0);

        if (isMarkerLayer) {
          ctx.save();
          ctx.scale(dpr, dpr);
          ctx.translate(-cam.offset.x, -cam.offset.y);
          ctx.scale(cam.zoom, cam.zoom);
          renderBrushStroke(ctx, brushPreviewStroke);
          ctx.restore();
        }

        ctx.drawImage(staticStrokeCanvas, 0, 0);

        if (!isMarkerLayer) {
          const allowFast = brushPath && brushStyle && brushStyle.smooth && (brushStyle.smooth.pressure_curve === 'const' || !brushHasPressure);
          const protoKind2 = (brushStyle?.textured as unknown as { prototype?: string } | undefined)?.prototype ?? 'sprite';
          if (brushStyle?.textured && protoKind2 === 'sprite' && texturePreviewCanvas) {
            // Textured (sprite): blit the incrementally-accumulated dot canvas
            ctx.drawImage(texturePreviewCanvas, 0, 0);
          } else if (!allowFast) {
            ctx.save();
            ctx.scale(dpr, dpr);
            ctx.translate(-cam.offset.x, -cam.offset.y);
            ctx.scale(cam.zoom, cam.zoom);
            renderBrushStroke(ctx, brushPreviewStroke);
            ctx.restore();
          } else if (brushPath && brushStyle && brushStyle.smooth) {
            const smooth = brushStyle.smooth;
            // Fast path: draw from the PREVIEW path so the modeled prediction
            // tail stays visible (it lives only in brushPreviewStroke).
            const fastPath = brushPreviewStroke?.path ?? brushPath;
            ctx.save();
            ctx.scale(dpr, dpr);
            ctx.translate(-cam.offset.x, -cam.offset.y);
            ctx.scale(cam.zoom, cam.zoom);
            ctx.strokeStyle = `rgba(${Math.round(smooth.stroke_color.r * 255)},${Math.round(smooth.stroke_color.g * 255)},${Math.round(smooth.stroke_color.b * 255)},${smooth.stroke_color.a})`;
            ctx.lineWidth = smooth.stroke_width ?? 2;
            ctx.lineCap = smooth.line_cap === 'straight' ? 'butt' : 'round';
            ctx.lineJoin = 'round';
            ctx.beginPath();
            ctx.moveTo(fastPath.start.pos[0], fastPath.start.pos[1]);
            for (const seg of fastPath.segments) {
              if ('lineto' in seg) {
                const end = seg.lineto.end.pos;
                ctx.lineTo(end[0], end[1]);
              } else if ('cubbezto' in seg) {
                const bz = seg.cubbezto;
                ctx.bezierCurveTo(bz.cp1[0], bz.cp1[1], bz.cp2[0], bz.cp2[1], bz.end.pos[0], bz.end.pos[1]);
              } else if ('quadbezto' in seg) {
                const bz = seg.quadbezto;
                ctx.quadraticCurveTo(bz.cp[0], bz.cp[1], bz.end.pos[0], bz.end.pos[1]);
              }
            }
            ctx.stroke();
            ctx.restore();
          } else {
            ctx.save();
            ctx.scale(dpr, dpr);
            ctx.translate(-cam.offset.x, -cam.offset.y);
            ctx.scale(cam.zoom, cam.zoom);
            renderBrushStroke(ctx, brushPreviewStroke);
            ctx.restore();
          }
        }

        // Draw eraser preview on top
        if (eraserPos && eraserActive) {
          ctx.save();
          ctx.scale(dpr, dpr);
          drawEraserPreview(ctx, eraserPos, cam);
          ctx.restore();
        }
        return;
      }
    }

    ctx.save();
    ctx.scale(dpr, dpr);
    renderDocument(
      ctx,
      doc,
      { x: cam.offset.x, y: cam.offset.y },
      cam.zoom,
      cssW,
      cssH,
    );
    // Draw eraser preview on top
    if (eraserPos && eraserActive) {
      drawEraserPreview(ctx, eraserPos, cam);
    }
    // Draw shaper preview on top
    if (shaperActive && (shaperShape || shaperPreviewShapes)) {
      ctx.save();
      ctx.translate(-cam.offset.x, -cam.offset.y);
      ctx.scale(cam.zoom, cam.zoom);
      const sc = shaperStore.getState();
      const shapes = shaperPreviewShapes ?? (shaperShape ? [shaperShape] : []);
      for (const s of shapes) {
        if (sc.style === 'rough') {
          renderShapeStrokeRough(ctx, s, getRoughOpts(), true);
        } else {
          renderShapeStroke(ctx, s, getSmoothOpts());
        }
      }
      // Bezier indicators (guide lines + position dots)
      if (shaperBuilder?.getIndicators) {
        const ind = shaperBuilder.getIndicators();
        const invZ = 1 / cam.zoom;
        ctx.strokeStyle = 'rgba(41, 98, 255, 0.5)';
        ctx.lineWidth = 1.5 * invZ;
        ctx.setLineDash([4 * invZ, 4 * invZ]);
        for (const line of ind.lines) {
          ctx.beginPath();
          ctx.moveTo(line.start.x, line.start.y);
          ctx.lineTo(line.end.x, line.end.y);
          ctx.stroke();
        }
        ctx.setLineDash([]);
        for (const dot of ind.dots) {
          ctx.fillStyle = 'rgba(41, 98, 255, 0.6)';
          ctx.beginPath();
          ctx.arc(dot.x, dot.y, 4 * invZ, 0, Math.PI * 2);
          ctx.fill();
          ctx.strokeStyle = 'white';
          ctx.lineWidth = 1 * invZ;
          ctx.stroke();
        }
      }
      ctx.restore();
    }
    ctx.restore();
  }

  function scheduleRedraw() {
    cancelAnimationFrame(animFrameId);
    animFrameId = requestAnimationFrame(draw);
  }

  function handleResize() {
    if (!canvasEl) return;
    const container = canvasEl.parentElement;
    if (!container) return;
    dpr = window.devicePixelRatio || 1;
    cssW = container.clientWidth;
    cssH = container.clientHeight;
    canvasEl.width = Math.round(cssW * dpr);
    canvasEl.height = Math.round(cssH * dpr);
    canvasEl.style.width = cssW + 'px';
    canvasEl.style.height = cssH + 'px';
    staticDirty = true;
    cameraStore.getState().resizeTo(cssW, cssH);
    const d = getDoc();
    if (d.config.layout === 'fixed_size' || d.config.layout === 'continuous_vertical') {
      cameraStore.getState().centerOnDocument(d);
    }
    scheduleRedraw();
  }

  function canvasScreenPos(e: MouseEvent): Vec2 {
    const rect = canvasEl.getBoundingClientRect();
    return { x: e.clientX - rect.left, y: e.clientY - rect.top };
  }

  function screenToDoc(screen: Vec2): Vec2 {
    const cam = cameraStore.getState();
    return { x: (screen.x + cam.offset.x) / cam.zoom, y: (screen.y + cam.offset.y) / cam.zoom };
  }

  function v2dist(a: Vec2, b: Vec2): number {
    return Math.sqrt((a.x - b.x) ** 2 + (a.y - b.y) ** 2);
  }

  function mapPressure(rawPressure: number): number {
    const cfg = brushStore.getState();
    if (!cfg.pressureEnabled) return rawPressure;
    const p = Math.max(0, Math.min(1, rawPressure));
    const range = cfg.pressureMax - cfg.pressureMin;
    return Math.max(0, Math.min(1, cfg.pressureMin + p * cfg.pressureSensitivity * range));
  }

  function getConstraintConfig(ctrlHeld: boolean): ConstraintConfig {
    const sc = shaperStore.getState();
    const enabled = sc.constraintsEnabled !== ctrlHeld; // Ctrl inverts
    return {
      enabled,
      oneToOne: sc.constraintOneToOne,
      threeToTwo: sc.constraintThreeToTwo,
      golden: sc.constraintGolden,
    };
  }

  function getSmoothOpts(): SmoothShapeOptions {
    const sc = shaperStore.getState();
    return {
      strokeWidth: sc.smoothStrokeWidth,
      strokeColor: sc.smoothStrokeColor,
      fillColor: sc.smoothFillColor,
      lineStyle: sc.smoothLineStyle,
      lineCap: sc.smoothLineCap,
    };
  }

  function getRoughOpts(): RoughShapeOptions {
    const sc = shaperStore.getState();
    return {
      strokeWidth: sc.roughStrokeWidth,
      strokeColor: sc.roughStrokeColor,
      fillColor: sc.roughFillColor,
      fillStyle: sc.roughFillStyle,
      hachureAngle: sc.roughHachureAngle,
      seed: shaperPreviewSeed,
    };
  }

  function buildStyleData(): Record<string, unknown> {
    const sc = shaperStore.getState();
    if (sc.style === 'rough') {
      return {
        rough: {
          stroke_width: sc.roughStrokeWidth,
          stroke_color: sc.roughStrokeColor,
          fill_color: sc.roughFillColor,
          fill_style: sc.roughFillStyle,
          hachure_angle: sc.roughHachureAngle,
          seed: shaperPreviewSeed,
        },
      };
    }
    return {
      smooth: {
        stroke_width: sc.smoothStrokeWidth,
        stroke_color: sc.smoothStrokeColor,
        fill_color: sc.smoothFillColor,
        pressure_curve: 'const',
        line_style: sc.smoothLineStyle,
        line_cap: sc.smoothLineCap,
      },
    };
  }

  function commitShaper() {
    if (!shaperBuilder || !shaperStart || !shaperCurrent) return;
    const shapes = shaperBuilder.buildAll
      ? shaperBuilder.buildAll(shaperStart, shaperCurrent)
      : [shaperBuilder.build(shaperStart, shaperCurrent)];
    documentStore.getState().recordHistory();
    for (const shape of shapes) {
      const styleData = buildStyleData();
      documentStore.getState().insertStroke(
        { shapestroke: { shape, style: styleData } },
        { user_layer: 0 },
      );
    }
    staticDirty = true;
    shaperBuilder = null;
    shaperActive = false;
    shaperStart = null;
    shaperCurrent = null;
    shaperShape = null;
    shaperPreviewShapes = null;
    shaperPreviewSeed = 1;
  }

  // ── Eraser preview ────────────────────────────────────────────────────────

  function drawEraserPreview(ctx: CanvasRenderingContext2D, docPos: Vec2, cam: { offset: Vec2; zoom: number }) {
    const w = eraserStore.getState().width;
    const hw = w * 0.5;
    const outlineWidth = 2 / cam.zoom;

    ctx.save();
    ctx.translate(-cam.offset.x, -cam.offset.y);
    ctx.scale(cam.zoom, cam.zoom);

    const x = docPos.x - hw, y = docPos.y - hw;

    if (eraserDown) {
      ctx.fillStyle = 'rgba(224, 27, 36, 0.63)';
      ctx.strokeStyle = 'rgba(224, 27, 36, 0.94)';
    } else {
      ctx.fillStyle = 'rgba(224, 27, 36, 0.20)';
      ctx.strokeStyle = 'rgba(224, 27, 36, 0.94)';
    }
    ctx.lineWidth = outlineWidth;
    ctx.fillRect(x, y, w, w);
    ctx.strokeRect(x + outlineWidth * 0.5, y + outlineWidth * 0.5, w - outlineWidth, w - outlineWidth);

    ctx.restore();
  }

  // ── Brush preview ─────────────────────────────────────────────────────────
  // Preview now uses the same renderer as the final stroke (see renderDocument opts)

  // ── Handle hit testing ────────────────────────────────────────────────────

  function startBrushStroke(docPos: Vec2, pressure = 1.0) {
    const cfg = brushStore.getState();
    const mappedP = mapPressure(pressure);
    const element = makeElement(docPos.x, docPos.y, mappedP);
    const width = currentWidth(cfg);
    const color = currentColor(cfg);
    const curve = currentPressureCurve(cfg);
    const layer = currentLayer(cfg);
    const style = cfg.brushStyle;

    // Fresh incremental texture preview state for this stroke
    textureStampedTo = 0;
    textureCamKey = '';
    if (texturePreviewCanvas && texturePreviewCtx) {
      texturePreviewCtx.setTransform(1, 0, 0, 1, 0, 0);
      texturePreviewCtx.clearRect(0, 0, texturePreviewCanvas.width, texturePreviewCanvas.height);
    }

    // Build the brushstroke style object (must match Rnote serialized format)
    let styleWrapper: Record<string, unknown>;
    if (style === 'textured') {
      styleWrapper = {
        textured: {
          stroke_width: width,
          stroke_color: color,
          seed: cfg.texturedSeed ?? Math.floor(Math.random() * Number.MAX_SAFE_INTEGER),
          density: cfg.texturedDensity,
          distribution: cfg.texturedDistribution,
          pressure_curve: curve,
          line_cap: cfg.texturedLineCap,
          // web-only prototype renderer selector (A/B testing)
          prototype: cfg.texturedPrototype,
        },
      };
    } else {
      styleWrapper = {
        smooth: {
          stroke_width: width,
          stroke_color: color,
          pressure_curve: curve,
          line_style: 'solid',
          line_cap: style === 'marker' ? cfg.markerLineCap : cfg.solidLineCap,
        },
      };
    }

    const path: PenPath = { start: element, segments: [] };

    // Create builder
    switch (cfg.builderType) {
      case 'simple': brushBuilder = new SimpleBuilder(); break;
      case 'curved': brushBuilder = new CurvedBuilder(); break;
      default: brushBuilder = new ModeledBuilder();
    }
    brushBuilder.start(element);
    brushActive = true;
    brushPath = path;
    brushStyle = styleWrapper as BrushStrokeData['style'];
    brushLayer = layer;
    brushPreviewStroke = { path, style: brushStyle };
    brushHasPressure = false;
    isDragging = true;
    dragButton = 0;
    scheduleRedraw();
  }

  function startShaper(docPos: Vec2, ctrlHeld: boolean) {
    const sc = shaperStore.getState();
    shaperStart = { x: docPos.x, y: docPos.y };
    shaperCurrent = snapToConstraints(shaperStart, shaperStart, getConstraintConfig(ctrlHeld));

    switch (sc.builderType) {
      case 'line': shaperBuilder = new LineBuilder(); break;
      case 'arrow': shaperBuilder = new ArrowBuilder(); break;
      case 'rectangle': shaperBuilder = new RectangleBuilder(); break;
      case 'ellipse': shaperBuilder = new EllipseBuilder(shaperStart); break;
      case 'fociellipse': shaperBuilder = new FociEllipseBuilder(shaperStart); break;
      case 'grid': shaperBuilder = new GridBuilder(); break;
      case 'coordsystem2d': shaperBuilder = new CoordSystem2DBuilder(shaperStart); break;
      case 'coordsystem3d': shaperBuilder = new CoordSystem3DBuilder(shaperStart); break;
      case 'quadrantcoordsystem2d': shaperBuilder = new QuadrantCoordSystem2DBuilder(shaperStart); break;
      case 'quadbez': shaperBuilder = new QuadBezBuilder(shaperStart); break;
      case 'cubbez': shaperBuilder = new CubBezBuilder(shaperStart); break;
      default: shaperBuilder = new LineBuilder(); // fallback
    }

    shaperActive = true;
    shaperShape = null;
    shaperPreviewShapes = null;
    shaperPreviewSeed = Math.floor(Math.random() * 4294967296);
    isDragging = true;
    dragButton = 0;
    staticDirty = true;
    scheduleRedraw();
  }

  function hitTestHandle(docPos: Vec2, bounds: Aabb, zoom: number): string | null {
    const invZoom = 1 / zoom;
    const halfH = 5 * invZoom;
    const hitDist = HANDLE_HIT_DIST * invZoom;
    const handles: [string, Vec2][] = [
      ['tl', { x: bounds.mins.x - halfH, y: bounds.mins.y - halfH }],
      ['tr', { x: bounds.maxs.x + halfH, y: bounds.mins.y - halfH }],
      ['bl', { x: bounds.mins.x - halfH, y: bounds.maxs.y + halfH }],
      ['br', { x: bounds.maxs.x + halfH, y: bounds.maxs.y + halfH }],
      ['rotate', { x: bounds.maxs.x + halfH, y: (bounds.maxs.y + bounds.mins.y) / 2 }],
    ];
    for (const [name, pos] of handles) {
      if (v2dist(docPos, pos) < hitDist) return name;
    }
    return null;
  }

  function resizePivot(handle: string, bounds: Aabb): Vec2 {
    switch (handle) {
      case 'tl': return { x: bounds.maxs.x, y: bounds.maxs.y };
      case 'tr': return { x: bounds.mins.x, y: bounds.maxs.y };
      case 'bl': return { x: bounds.maxs.x, y: bounds.mins.y };
      case 'br': return { x: bounds.mins.x, y: bounds.mins.y };
      default: return { x: (bounds.mins.x + bounds.maxs.x) / 2, y: (bounds.mins.y + bounds.maxs.y) / 2 };
    }
  }

  // ── Selection math ────────────────────────────────────────────────────────

  function pointInPolygon(p: Vec2, polygon: Vec2[]): boolean {
    let inside = false;
    for (let i = 0, j = polygon.length - 1; i < polygon.length; j = i++) {
      const xi = polygon[i].x, yi = polygon[i].y;
      const xj = polygon[j].x, yj = polygon[j].y;
      if ((yi > p.y) !== (yj > p.y) && p.x < ((xj - xi) * (p.y - yi)) / (yj - yi) + xi) inside = !inside;
    }
    return inside;
  }

  function aabbInPolygon(bounds: Aabb, polygon: Vec2[]): boolean {
    const corners: Vec2[] = [
      { x: bounds.mins.x, y: bounds.mins.y }, { x: bounds.maxs.x, y: bounds.mins.y },
      { x: bounds.maxs.x, y: bounds.maxs.y }, { x: bounds.mins.x, y: bounds.maxs.y },
    ];
    return corners.every((c) => pointInPolygon(c, polygon));
  }

  function segmentIntersectsAabb(a: Vec2, b: Vec2, mins: Vec2, maxs: Vec2): boolean {
    const INSIDE = 0, LEFT = 1, RIGHT = 2, BOTTOM = 4, TOP = 8;
    function code(p: Vec2): number {
      let c = INSIDE;
      if (p.x < mins.x) c |= LEFT; else if (p.x > maxs.x) c |= RIGHT;
      if (p.y < mins.y) c |= TOP; else if (p.y > maxs.y) c |= BOTTOM;
      return c;
    }
    let p1 = a, p2 = b;
    let c1 = code(p1), c2 = code(p2);
    for (let iter = 0; iter < 10; iter++) {
      if ((c1 | c2) === 0) return true;
      if ((c1 & c2) !== 0) return false;
      const c = c1 !== 0 ? c1 : c2;
      let x = 0, y = 0;
      if (c & TOP) { x = p1.x + (p2.x - p1.x) * (mins.y - p1.y) / (p2.y - p1.y); y = mins.y; }
      else if (c & BOTTOM) { x = p1.x + (p2.x - p1.x) * (maxs.y - p1.y) / (p2.y - p1.y); y = maxs.y; }
      else if (c & RIGHT) { y = p1.y + (p2.y - p1.y) * (maxs.x - p1.x) / (p2.x - p1.x); x = maxs.x; }
      else { y = p1.y + (p2.y - p1.y) * (mins.x - p1.x) / (p2.x - p1.x); x = mins.x; }
      if (c === c1) { p1 = { x, y }; c1 = code(p1); }
      else { p2 = { x, y }; c2 = code(p2); }
    }
    return false;
  }

  function pathIntersectsAabb(path: Vec2[], bounds: Aabb): boolean {
    for (let i = 0; i < path.length - 1; i++) {
      if (segmentIntersectsAabb(path[i], path[i + 1], bounds.mins, bounds.maxs)) return true;
    }
    return false;
  }

  function applySelectionFromRect(mins: Vec2, maxs: Vec2, merge: boolean) {
    const strokes = getMergedStrokes();
    const r: Aabb = {
      mins: { x: Math.min(mins.x, maxs.x), y: Math.min(mins.y, maxs.y) },
      maxs: { x: Math.max(mins.x, maxs.x), y: Math.max(mins.y, maxs.y) },
    };
    const contained: number[] = [];
    for (const s of strokes) {
      if (s.bounds.mins.x >= r.mins.x && s.bounds.maxs.x <= r.maxs.x &&
          s.bounds.mins.y >= r.mins.y && s.bounds.maxs.y <= r.maxs.y) contained.push(s.index);
    }
    if (merge) {
      const existing = new Set(selectionStore.getState().selectedKeys);
      for (const k of contained) existing.add(k);
      selectionStore.getState().selectMultiple([...existing]);
    } else if (contained.length > 0) {
      selectionStore.getState().selectMultiple(contained);
    } else { selectionStore.getState().clear(); }
  }

  function applySelectionFromLasso(points: Vec2[], intersect: boolean, merge: boolean) {
    if (points.length < 3) { if (!merge) selectionStore.getState().clear(); return; }
    const strokes = getMergedStrokes();
    const selected: number[] = [];
    for (const s of strokes) {
      if (intersect) { if (pathIntersectsAabb(points, s.bounds)) selected.push(s.index); }
      else { if (aabbInPolygon(s.bounds, points)) selected.push(s.index); }
    }
    if (merge) {
      const existing = new Set(selectionStore.getState().selectedKeys);
      for (const k of selected) existing.add(k);
      selectionStore.getState().selectMultiple([...existing]);
    } else if (selected.length > 0) {
      selectionStore.getState().selectMultiple(selected);
    } else { selectionStore.getState().clear(); }
  }

  // ── Keyboard ──────────────────────────────────────────────────────────────

  function onKeyDown(e: KeyboardEvent) {
    // Tool shortcuts
    if (e.key === 'e' && !e.ctrlKey && !e.metaKey && !e.altKey) {
      toolStore.setState({ current: toolStore.getState().current === 'eraser' ? 'select' : 'eraser' });
      return;
    }
    if (e.key === 'b' && !e.ctrlKey && !e.metaKey && !e.altKey) {
      toolStore.setState({ current: toolStore.getState().current === 'brush' ? 'select' : 'brush' });
      return;
    }
    if (e.key === 's' && !e.ctrlKey && !e.metaKey && !e.altKey) {
      toolStore.setState({ current: toolStore.getState().current === 'shaper' ? 'select' : 'shaper' });
      return;
    }

    if (e.key === 'Escape') {
      selectionStore.getState().clear();
      selPoints = [];
      selectionStore.getState().setPreview(null, null);
      manip = null;
      manipChanged = false;
      // Cancel an in-progress shaper (multi-phase grid/bezier/foci/edit)
      if (shaperActive) {
        shaperBuilder = null;
        shaperActive = false;
        shaperStart = null;
        shaperCurrent = null;
        shaperShape = null;
        shaperPreviewShapes = null;
        staticDirty = true;
      }
      scheduleRedraw();
    } else if (e.key === 'Delete' || e.key === 'Backspace') {
      const keys = [...selectionStore.getState().selectedKeys];
      if (keys.length > 0) {
        documentStore.getState().recordHistory();
        documentStore.getState().removeStrokes(keys);
        selectionStore.getState().clear();
        scheduleRedraw();
      }
    } else if (e.key === 'z' && (e.ctrlKey || e.metaKey)) {
      e.preventDefault();
      if (e.shiftKey) {
        documentStore.getState().redo();
      } else {
        documentStore.getState().undo();
      }
      selectionStore.getState().clear();
      scheduleRedraw();
    }
  }

  // ── Mouse handlers ────────────────────────────────────────────────────────

  function getViewport(): Aabb {
    const cam = cameraStore.getState();
    const minX = cam.offset.x / cam.zoom;
    const minY = cam.offset.y / cam.zoom;
    const maxX = (cam.offset.x + cssW) / cam.zoom;
    const maxY = (cam.offset.y + cssH) / cam.zoom;
    return {
      mins: { x: minX - 100, y: minY - 100 },
      maxs: { x: maxX + 100, y: maxY + 100 },
    };
  }

  function onMouseDown(e: MouseEvent) {
    const screenPos = canvasScreenPos(e);
    const docPos = screenToDoc(screenPos);

    staticDirty = true;

    if (e.button === 0 && toolStore.getState().current === 'eraser') {
      const aabb = eraserAabb(docPos.x, docPos.y, eraserStore.getState().width);
      documentStore.getState().applyEraser(aabb, eraserStore.getState().style, getViewport());
      eraserChanged = false;
      eraserDown = true;
      eraserPos = docPos;
      isDragging = true;
      dragButton = 0;
      scheduleRedraw();
      return;
    }

    if (e.button === 0 && toolStore.getState().current === 'brush') {
      startBrushStroke(docPos, lastPointerPressure);
      return;
    }

    if (e.button === 0 && toolStore.getState().current === 'shaper') {
      // If shaper is active and waiting for click-to-commit (Grid phase 2), finalize
      if (shaperActive && shaperBuilder && shaperStart && shaperBuilder.commitOnClick) {
        shaperCurrent = shaperBuilder.move(docPos, shaperStart, getConstraintConfig(false));
        commitShaper();
        scheduleRedraw();
        return;
      }
      // If shaper is active and in a multi-phase state, start next drag phase
    if (shaperActive && shaperBuilder && shaperStart && dragButton === 0) {
      if (shaperBuilder.isEditing && shaperBuilder.isEditing()) {
          const handle = shaperBuilder.hitTest ? shaperBuilder.hitTest(docPos, cameraStore.getState().zoom) : null;
          if (handle !== null) {
            if (shaperBuilder.setDragHandle) shaperBuilder.setDragHandle(handle);
            shaperStart = docPos;
            isDragging = true;
            dragButton = 0;
            scheduleRedraw();
            return;
          } else {
            // Clicked outside a handle while editing -> Commit the shape
            commitShaper();
            scheduleRedraw();
            return;
          }
        }

        shaperCurrent = shaperBuilder.move(docPos, shaperStart, getConstraintConfig(e.ctrlKey || e.metaKey));
        shaperShape = shaperBuilder.build(shaperStart, shaperCurrent);
        shaperPreviewShapes = shaperBuilder.buildAll ? shaperBuilder.buildAll(shaperStart, shaperCurrent) : null;
        isDragging = true;
        dragButton = 0;
        scheduleRedraw();
        return;
      }
      startShaper(docPos, e.ctrlKey || e.metaKey);
      return;
    }

    if (e.button === 0) {
      const state = selectionStore.getState();
      const selMode = state.selectionMode;

      // Manipulation: handles or bounds interior when selection exists (ALL modes)
      const bounds = state.bounds;
      if (bounds) {
        const handle = hitTestHandle(docPos, bounds, cameraStore.getState().zoom);
    if (handle) {
      const isRotate = handle === 'rotate';
      manipChanged = false;
      manip = {
        type: isRotate ? 'rotate' : 'resize',
        handle,
        startDocPos: docPos,
        startBounds: bounds,
        startExtents: { x: bounds.maxs.x - bounds.mins.x, y: bounds.maxs.y - bounds.mins.y },
        lastApplied: { x: isRotate ? 0 : 1, y: isRotate ? 0 : 1 },
      };
          isDragging = true;
          dragButton = 0;
          return;
        }
        if (docPos.x >= bounds.mins.x && docPos.x <= bounds.maxs.x &&
            docPos.y >= bounds.mins.y && docPos.y <= bounds.maxs.y) {
          manipChanged = false;
          manip = {
            type: 'translate',
            handle: '',
            startDocPos: docPos,
            startBounds: bounds,
            startExtents: { x: 0, y: 0 },
            lastApplied: { x: 1, y: 1 },
          };
          isDragging = true;
          dragButton = 0;
          return;
        }
      }

      // Selection-mode or viewer-mode
      if (selMode !== 'none') {
        isDragging = true; dragButton = 0; dragged = false;
        lastMousePos = { x: e.clientX, y: e.clientY };
        selPoints = [docPos];
        selectionStore.getState().setPreview([docPos], selMode);
      } else {
        isDragging = true; dragButton = 0; dragged = false;
        lastMousePos = { x: e.clientX, y: e.clientY };
      }
    } else if (e.button === 1) {
      isDragging = true; dragButton = 1; dragged = false;
      lastMousePos = { x: e.clientX, y: e.clientY };
    }
  }

  function onMouseMove(e: MouseEvent) {
    const screenPos = canvasScreenPos(e);

    if (!isDragging && toolStore.getState().current === 'eraser') {
      eraserPos = screenToDoc(screenPos);
      eraserActive = true;
      canvasEl.style.cursor = 'none';
      scheduleRedraw();
      return;
    }

    if (!isDragging && toolStore.getState().current === 'brush') {
      canvasEl.style.cursor = 'crosshair';
      return;
    }

    // Phase-2 shaper (grid/bezier): update preview by tracking cursor even when not dragging
    if (!isDragging && shaperActive && shaperBuilder && shaperStart && dragButton === 0) {
      const docPos = screenToDoc(canvasScreenPos(e));
      shaperCurrent = shaperBuilder.move(docPos, shaperStart, getConstraintConfig(false));
      shaperShape = shaperBuilder.build(shaperStart, shaperCurrent);
      shaperPreviewShapes = shaperBuilder.buildAll
        ? shaperBuilder.buildAll(shaperStart, shaperCurrent)
        : null;
      canvasEl.style.cursor = 'crosshair';
      scheduleRedraw();
      return;
    }

    if (!isDragging && toolStore.getState().current === 'shaper') {
      canvasEl.style.cursor = 'crosshair';
      return;
    }

    if (!isDragging) {
      const state = selectionStore.getState();
      const bounds = state.bounds;
      let newCursor = 'crosshair';
      if (bounds) {
        const cam = cameraStore.getState();
        const halfH = 5 / cam.zoom;
        const hitDist = HANDLE_HIT_DIST; // screen pixels
        // Compute handle screen positions directly (same transform chain as rendering)
        const docToScr = (d: Vec2) => ({ x: d.x * cam.zoom - cam.offset.x, y: d.y * cam.zoom - cam.offset.y });
        const tl = docToScr({ x: bounds.mins.x - halfH, y: bounds.mins.y - halfH });
        const tr = docToScr({ x: bounds.maxs.x + halfH, y: bounds.mins.y - halfH });
        const bl = docToScr({ x: bounds.mins.x - halfH, y: bounds.maxs.y + halfH });
        const br = docToScr({ x: bounds.maxs.x + halfH, y: bounds.maxs.y + halfH });
        const ro = docToScr({ x: bounds.maxs.x + halfH, y: (bounds.maxs.y + bounds.mins.y) / 2 });
        if (v2dist(screenPos, ro) < hitDist) newCursor = 'grab';
        else if (v2dist(screenPos, tl) < hitDist || v2dist(screenPos, tr) < hitDist ||
                 v2dist(screenPos, bl) < hitDist || v2dist(screenPos, br) < hitDist) newCursor = 'nwse-resize';
        else {
          const selTL = docToScr({ x: bounds.mins.x, y: bounds.mins.y });
          const selBR = docToScr({ x: bounds.maxs.x, y: bounds.maxs.y });
          if (screenPos.x >= selTL.x && screenPos.x <= selBR.x &&
              screenPos.y >= selTL.y && screenPos.y <= selBR.y) newCursor = 'move';
        }
      }
      if (newCursor !== cursorStyle) {
        cursorStyle = newCursor;
        canvasEl.style.cursor = newCursor;
      }
      return;
    }

    const dx = e.clientX - lastMousePos.x;
    const dy = e.clientY - lastMousePos.y;
    lastMousePos = { x: e.clientX, y: e.clientY };
    if (Math.abs(dx) >= CLICK_THRESHOLD || Math.abs(dy) >= CLICK_THRESHOLD) dragged = true;

    if (eraserDown && toolStore.getState().current === 'eraser') {
      const docPos = screenToDoc(canvasScreenPos(e));
      eraserPos = docPos;
      const aabb = eraserAabb(docPos.x, docPos.y, eraserStore.getState().width);
      if (documentStore.getState().applyEraser(aabb, eraserStore.getState().style, getViewport())) {
        eraserChanged = true;
      }
      staticDirty = true;
      scheduleRedraw();
      return;
    }

    if (brushActive && brushBuilder && brushPath && dragButton === 0) {
      const docPos = screenToDoc(canvasScreenPos(e));
      const el = makeElement(docPos.x, docPos.y, mapPressure(lastPointerPressure));
      if (Math.abs(el.pressure - 1.0) > 0.001) brushHasPressure = true;
      const result = brushBuilder.addElement(el, false);
      if (result.segments.length > 0) {
        brushPath.segments.push(...result.segments);
      }
      if (brushStyle) {
        // Modeled builder: show the predicted tail in the live preview
        // (Rust draw_styled renders buffer + prediction; commit drops it).
        let previewPath = brushPath;
        const predEls = (brushBuilder as unknown as { getPrediction?: () => RnoteElement[] }).getPrediction?.() ?? [];
        if (predEls.length > 0) {
          previewPath = {
            start: brushPath.start,
            segments: [
              ...brushPath.segments,
              ...predEls.map((p) => ({ lineto: { end: p } })),
            ],
          };
        }
        brushPreviewStroke = { path: previewPath, style: brushStyle };
      }
      scheduleRedraw();
      return;
    }

    if (shaperActive && shaperBuilder && shaperStart && dragButton === 0) {
      const docPos = screenToDoc(canvasScreenPos(e));
      shaperCurrent = shaperBuilder.move(docPos, shaperStart, getConstraintConfig(e.ctrlKey || e.metaKey));
      shaperShape = shaperBuilder.build(shaperStart, shaperCurrent);
      shaperPreviewShapes = shaperBuilder.buildAll
        ? shaperBuilder.buildAll(shaperStart, shaperCurrent)
        : null;
      scheduleRedraw();
      return;
    }

    if (manip) {
      const selKeys = [...selectionStore.getState().selectedKeys];
      if (selKeys.length === 0) { manip = null; return; }
      const docPos = screenToDoc(canvasScreenPos(e));

      if (manip.type === 'translate') {
        const ddx = docPos.x - manip.startDocPos.x;
        const ddy = docPos.y - manip.startDocPos.y;
        if (Math.abs(ddx) > 0.1 || Math.abs(ddy) > 0.1) {
          if (documentStore.getState().translateStrokes(selKeys, ddx, ddy)) manipChanged = true;
          selectionStore.getState().recomputeBounds();
          manip.startDocPos = docPos;
          staticDirty = true;
        }
      } else if (manip.type === 'resize') {
        // Rust-matching relative resize (selector/penevents.rs):
        // pivot = opposite corner of start_bounds (fixed for the drag);
        // target = max(startExtents + offset, minExt) with minExt = 2 screen px;
        // scale = target / CURRENT bounds extents, applied every frame
        // (self-correcting — no threshold, no lastApplied, no mouseup fix).
        const pivot = resizePivot(manip.handle, manip.startBounds);
        const delta = { x: docPos.x - manip.startDocPos.x, y: docPos.y - manip.startDocPos.y };
        let offX = delta.x, offY = delta.y;
        switch (manip.handle) {
          case 'tl': offX = -delta.x; offY = -delta.y; break;
          case 'tr': offX = delta.x; offY = -delta.y; break;
          case 'bl': offX = -delta.x; offY = delta.y; break;
        }
        const minExt = 2 / cameraStore.getState().zoom;
        let targetW = Math.max(manip.startExtents.x + offX, minExt);
        let targetH = Math.max(manip.startExtents.y + offY, minExt);
        if (e.shiftKey) {
          // Lock aspect ratio: uniform scale preserving the original ratio.
          const ratio = Math.max(
            targetW / manip.startExtents.x,
            targetH / manip.startExtents.y,
          );
          targetW = manip.startExtents.x * ratio;
          targetH = manip.startExtents.y * ratio;
        }
        const curBounds = selectionStore.getState().bounds ?? manip.startBounds;
        const curW = Math.max(curBounds.maxs.x - curBounds.mins.x, minExt);
        const curH = Math.max(curBounds.maxs.y - curBounds.mins.y, minExt);
        const relSx = targetW / curW;
        const relSy = targetH / curH;
        if (documentStore.getState().scaleStrokes(selKeys, relSx, relSy, pivot.x, pivot.y)) manipChanged = true;
        // Update selection bounds mathematically: curBounds · scale about pivot
        const nb: Aabb = {
          mins: {
            x: pivot.x + (curBounds.mins.x - pivot.x) * relSx,
            y: pivot.y + (curBounds.mins.y - pivot.y) * relSy,
          },
          maxs: {
            x: pivot.x + (curBounds.maxs.x - pivot.x) * relSx,
            y: pivot.y + (curBounds.maxs.y - pivot.y) * relSy,
          },
        };
        selectionStore.getState().setBounds({
          mins: { x: Math.min(nb.mins.x, nb.maxs.x), y: Math.min(nb.mins.y, nb.maxs.y) },
          maxs: { x: Math.max(nb.mins.x, nb.maxs.x), y: Math.max(nb.maxs.y, nb.maxs.y) },
        });
        staticDirty = true;
      } else if (manip.type === 'rotate') {
        const cx = (manip.startBounds.mins.x + manip.startBounds.maxs.x) / 2;
        const cy = (manip.startBounds.mins.y + manip.startBounds.maxs.y) / 2;
        const curAngle = Math.atan2(docPos.y - cy, docPos.x - cx);
        const startAngle = Math.atan2(manip.startDocPos.y - cy, manip.startDocPos.x - cx);
        const angle = curAngle - startAngle;
        // Apply relative rotation from last frame
        const relAngle = angle - manip.lastApplied.x;
        if (Math.abs(relAngle) > 0.002) {
          documentStore.getState().rotateStrokes(selKeys, relAngle, cx, cy);
          manip.lastApplied = { x: angle, y: angle };
          staticDirty = true;
        }
        // Always update bounds mathematically
        const cos = Math.cos(angle), sin = Math.sin(angle);
        const rotatePt = (px: number, py: number) => ({
          x: cx + (px - cx) * cos - (py - cy) * sin,
          y: cy + (px - cx) * sin + (py - cy) * cos,
        });
        const sb = manip.startBounds;
        const corners = [
          rotatePt(sb.mins.x, sb.mins.y),
          rotatePt(sb.maxs.x, sb.mins.y),
          rotatePt(sb.maxs.x, sb.maxs.y),
          rotatePt(sb.mins.x, sb.maxs.y),
        ];
        let nMinX = Infinity, nMinY = Infinity, nMaxX = -Infinity, nMaxY = -Infinity;
        for (const c of corners) {
          if (c.x < nMinX) nMinX = c.x; if (c.y < nMinY) nMinY = c.y;
          if (c.x > nMaxX) nMaxX = c.x; if (c.y > nMaxY) nMaxY = c.y;
        }
        selectionStore.getState().setBounds({ mins: { x: nMinX, y: nMinY }, maxs: { x: nMaxX, y: nMaxY } });
      }
      scheduleRedraw();
    } else if (dragButton === 1 || (dragButton === 0 && selectionStore.getState().selectionMode === 'none')) {
      if (dragged) {
        cameraStore.getState().panBy({ x: -dx, y: -dy }, getDoc());
        staticDirty = true;
        scheduleRedraw();
      }
    } else if (dragButton === 0) {
      const docPos = screenToDoc(canvasScreenPos(e));
      const mode = selectionStore.getState().selectionMode;
      if (mode === 'rectangle') { selPoints = [selPoints[0], docPos]; }
      else { selPoints.push(docPos); }
      selectionStore.getState().setPreview(selPoints, mode);
      scheduleRedraw();
    }
  }

  function onMouseUp(e: MouseEvent) {
    if (!isDragging) return;
    isDragging = false;

    if (eraserDown) {
      const docPos = screenToDoc(canvasScreenPos(e));
      const aabb = eraserAabb(docPos.x, docPos.y, eraserStore.getState().width);
      if (documentStore.getState().applyEraser(aabb, eraserStore.getState().style, getViewport())) {
        eraserChanged = true;
      }
      if (eraserChanged) documentStore.getState().recordHistory();
      eraserChanged = false;
      eraserDown = false;
      staticDirty = true;
      return;
    }

    if (brushActive && brushBuilder && brushPath) {
      const docPos = screenToDoc(canvasScreenPos(e));
      const el = makeElement(docPos.x, docPos.y, mapPressure(lastPointerPressure));
      if (Math.abs(el.pressure - 1.0) > 0.001) brushHasPressure = true;
      const result = brushBuilder.addElement(el, true);
      if (result.segments.length > 0) {
        brushPath.segments.push(...result.segments);
      }
      if (brushPath && brushStyle && brushLayer) {
        documentStore.getState().recordHistory();
        documentStore.getState().insertStroke({ brushstroke: { path: brushPath, style: brushStyle } }, brushLayer);
        staticDirty = true;
      }
      brushBuilder = null;
      brushActive = false;
      brushPath = null;
      brushStyle = null;
      brushLayer = null;
      brushPreviewStroke = null;
      brushHasPressure = false;
      scheduleRedraw();
      return;
    }

    if (shaperActive && shaperBuilder && shaperStart && shaperCurrent) {
      const docPos = screenToDoc(canvasScreenPos(e));
      shaperCurrent = shaperBuilder.move(docPos, shaperStart, getConstraintConfig(e.ctrlKey || e.metaKey));

      // Two-phase support: GridBuilder phase 1 doesn't commit yet.
      // The builder may flip wantsCommit=true inside onPhaseComplete (e.g.
      // FociEllipse clicks its 3rd point with no drag and wants to commit
      // immediately, skipping edit mode). Re-check after the callback.
      if (shaperBuilder.wantsCommit === false && shaperBuilder.onPhaseComplete) {
        shaperBuilder.onPhaseComplete(shaperStart, shaperCurrent);
        if (shaperBuilder.wantsCommit) {
          commitShaper();
        } else {
          shaperShape = shaperBuilder.build(shaperStart, shaperCurrent);
          shaperPreviewShapes = shaperBuilder.buildAll
            ? shaperBuilder.buildAll(shaperStart, shaperCurrent)
            : null;
          staticDirty = true;
          scheduleRedraw();
        }
        return;
      }

      commitShaper();
      scheduleRedraw();
      return;
    }

    if (manip) {
      const selKeys = [...selectionStore.getState().selectedKeys];
      if (manip.type === 'rotate' && selKeys.length > 0) {
        const cx = (manip.startBounds.mins.x + manip.startBounds.maxs.x) / 2;
        const cy = (manip.startBounds.mins.y + manip.startBounds.maxs.y) / 2;
        const docPos = screenToDoc(canvasScreenPos(e));
        const curAngle = Math.atan2(docPos.y - cy, docPos.x - cx);
        const startAngle = Math.atan2(manip.startDocPos.y - cy, manip.startDocPos.x - cx);
        const newAngle = curAngle - startAngle;
        const angleDelta = newAngle - manip.lastApplied.x;
        if (Math.abs(angleDelta) > 0.002) {
          if (documentStore.getState().rotateStrokes(selKeys, angleDelta, cx, cy)) manipChanged = true;
          manip.lastApplied.x = newAngle;
          staticDirty = true;
        }
      }
      // Resize needs no fix pass: the relative per-frame scale (target/current
      // bounds) is self-correcting. Bounds are recomputed from stroke data here.
      if (manipChanged) documentStore.getState().recordHistory();
      manipChanged = false;
      selectionStore.getState().recomputeBounds();
      manip = null;
      staticDirty = true;
      scheduleRedraw();
      return;
    }

    if (dragButton === 1 || selectionStore.getState().selectionMode === 'none') {
      if (!dragged && dragButton === 0) {
        const pos = canvasScreenPos(e);
        const cam = cameraStore.getState();
        const strokes = getMergedStrokes();
        const hit = hitTest(pos, strokes, { x: cam.offset.x, y: cam.offset.y }, cam.zoom);
        if (hit !== null) { e.shiftKey ? selectionStore.getState().toggle(hit) : selectionStore.getState().select(hit); }
        else { selectionStore.getState().clear(); }
        scheduleRedraw();
      }
    } else {
      const mode = selectionStore.getState().selectionMode;
      if (mode === 'rectangle' && selPoints.length >= 2) {
        applySelectionFromRect(selPoints[0], selPoints[selPoints.length - 1], e.shiftKey);
      } else if (mode === 'polygon') {
        applySelectionFromLasso(selPoints, false, e.shiftKey);
      } else if (mode === 'intersectingpath') {
        applySelectionFromLasso(selPoints, true, e.shiftKey);
      } else if (mode === 'single') {
        const pos = canvasScreenPos(e);
        const cam = cameraStore.getState();
        const strokes = getMergedStrokes();
        const hit = hitTest(pos, strokes, { x: cam.offset.x, y: cam.offset.y }, cam.zoom);
        if (hit !== null) { e.shiftKey ? selectionStore.getState().toggle(hit) : selectionStore.getState().select(hit); }
        else { selectionStore.getState().clear(); }
      }
      selPoints = [];
      selectionStore.getState().setPreview(null, null);
      scheduleRedraw();
    }
  }

  function onContextMenu(e: MouseEvent) { e.preventDefault(); }

  function onMouseEnter() {
    if (toolStore.getState().current === 'eraser') {
      eraserActive = true;
      canvasEl.style.cursor = 'none';
    } else if (toolStore.getState().current === 'brush') {
      canvasEl.style.cursor = 'crosshair';
    }
  }

  function onMouseLeave() {
    if (eraserDown) {
      if (eraserChanged) documentStore.getState().recordHistory();
      eraserChanged = false;
      eraserDown = false;
      staticDirty = true;
    }
    if (brushActive && brushBuilder && brushPath) {
      if (brushPath && brushStyle && brushLayer) {
        documentStore.getState().recordHistory();
        documentStore.getState().insertStroke({ brushstroke: { path: brushPath, style: brushStyle } }, brushLayer);
        staticDirty = true;
      }
      brushBuilder = null;
      brushActive = false;
      brushPath = null;
      brushStyle = null;
      brushLayer = null;
      brushPreviewStroke = null;
      brushHasPressure = false;
    }
    if (shaperActive && shaperBuilder && shaperStart && shaperCurrent) {
      commitShaper();
    }
    isDragging = false;
    eraserActive = false;
    canvasEl.style.cursor = 'crosshair';
    scheduleRedraw();
  }

  function onWheel(e: WheelEvent) {
    if (e.ctrlKey) {
      e.preventDefault();
      const pos = canvasScreenPos(e as unknown as MouseEvent);
      const factor = e.deltaY > 0 ? 0.9 : 1.1;
      const cam = cameraStore.getState();
      cameraStore.getState().zoomTo(cam.zoom * factor, pos, getDoc());
      staticDirty = true;
      scheduleRedraw();
    } else {
      e.preventDefault();
      cameraStore.getState().panBy({ x: e.deltaX, y: e.deltaY }, getDoc());
      staticDirty = true;
      scheduleRedraw();
    }
  }

  function onTouchStart(e: TouchEvent) {
    if (e.touches.length === 1) { isDragging = true; dragButton = 0; dragged = false; lastMousePos = { x: e.touches[0].clientX, y: e.touches[0].clientY }; }
  }

  function onTouchMove(e: TouchEvent) {
    if (!isDragging || e.touches.length !== 1) return;
    e.preventDefault();
    const dx = e.touches[0].clientX - lastMousePos.x;
    const dy = e.touches[0].clientY - lastMousePos.y;
    lastMousePos = { x: e.touches[0].clientX, y: e.touches[0].clientY };
    if (Math.abs(dx) >= CLICK_THRESHOLD || Math.abs(dy) >= CLICK_THRESHOLD) dragged = true;
    if (dragged) {
      cameraStore.getState().panBy({ x: -dx, y: -dy }, getDoc());
      staticDirty = true;
      scheduleRedraw();
    }
  }

  function onTouchEnd() { isDragging = false; if (!dragged) { selectionStore.getState().clear(); scheduleRedraw(); } }

  // ── Pointer pressure capture ──────────────────────────────────────────────
  let lastPointerPressure = 1.0;
  function onPointerDown(e: PointerEvent) {
    lastPointerPressure = e.pressure || 1.0;
  }
  function onPointerMove(e: PointerEvent) {
    if (e.pressure > 0) lastPointerPressure = e.pressure;
  }
  function onPointerUp(e: PointerEvent) {
    if (e.pressure > 0) lastPointerPressure = e.pressure;
  }

  onMount(() => {
    if (!canvasEl) return;
    ctx = canvasEl.getContext('2d');
    handleResize();
    window.addEventListener('resize', handleResize);
    const unsubDoc = documentStore.subscribe(() => { staticDirty = true; scheduleRedraw(); });
    const unsubCam = cameraStore.subscribe(() => { staticDirty = true; scheduleRedraw(); });
    const unsubSel = selectionStore.subscribe(() => scheduleRedraw());
    // Re-render committed strokes when the textured prototype renderer changes
    // (A/B testing: switch renderer → all textured strokes redraw in the new style)
    let lastProto = brushStore.getState().texturedPrototype;
    const unsubBrush = brushStore.subscribe((s) => {
      if (s.texturedPrototype !== lastProto) {
        lastProto = s.texturedPrototype;
        staticDirty = true;
        scheduleRedraw();
      }
    });
    const unsubTool = toolStore.subscribe((s) => {
      if (s.current !== 'eraser') {
        eraserActive = false;
        eraserDown = false;
        eraserPos = null;
        canvasEl.style.cursor = 'crosshair';
      }
      // Sync brush stroke color to shaper when switching to shaper
      if (s.current === 'shaper') {
        const bc = brushStore.getState();
        const bcColor = bc.brushStyle === 'marker' ? bc.markerColor
          : bc.brushStyle === 'solid' ? bc.solidColor
          : bc.texturedColor;
        const sc = shaperStore.getState();
        if (sc.style === 'smooth') {
          shaperStore.setState({ smoothStrokeColor: { ...bcColor } });
        } else {
          shaperStore.setState({ roughStrokeColor: { ...bcColor } });
        }
      }
      staticDirty = true;
      scheduleRedraw();
    });
    return () => { window.removeEventListener('resize', handleResize); cancelAnimationFrame(animFrameId); unsubDoc(); unsubCam(); unsubSel(); unsubTool(); unsubBrush(); };
  });
</script>

<div class="canvas-container" style="width: 100%; height: 100%; position: relative; overflow: hidden;">
  <canvas
    bind:this={canvasEl}
    tabindex="0"
    style="display: block; cursor: crosshair; outline: none;"
    onmousedown={onMouseDown}
    onmousemove={onMouseMove}
    onmouseup={onMouseUp}
    onmouseleave={onMouseLeave}
    onmouseenter={onMouseEnter}
    onpointerdown={onPointerDown}
    onpointermove={onPointerMove}
    onpointerup={onPointerUp}
    onwheel={onWheel}
    oncontextmenu={onContextMenu}
    onkeydown={onKeyDown}
    ontouchstart={onTouchStart}
    ontouchmove={onTouchMove}
    ontouchend={onTouchEnd}
  ></canvas>
</div>
