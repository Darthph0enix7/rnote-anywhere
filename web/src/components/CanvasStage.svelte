<script lang="ts">
  import { onMount } from 'svelte';
  import { documentStore, defaultDocument, getMergedStrokes } from '@/store/documentStore';
  import { cameraStore } from '@/store/cameraStore';
  import { selectionStore } from '@/store/selectionStore';
  import { hitTest } from '@/engine/hitTest';
  import { renderDocument } from '@/renderers/Renderer';
  import type { Document } from '@/types/engine';
  import type { Aabb, Vec2 } from '@/utils/geometry';

  let canvasEl: HTMLCanvasElement;
  let ctx: CanvasRenderingContext2D | null = null;
  let animFrameId: number = 0;
  let cssW = 800;
  let cssH = 600;
  let dpr = 1;

  // ── Drag state ───────────────────────────────────────────────────────────
  let isDragging = false;
  let dragButton = 0;
  let lastMousePos = { x: 0, y: 0 };
  let dragged = false;
  const CLICK_THRESHOLD = 3;

  // ── Selection state: points for lasso modes ───────────────────────────────
  let selStart: Vec2 | null = null;
  let selPoints: Vec2[] = [];

  function getDoc(): Document {
    return documentStore.getState().document ?? defaultDocument;
  }

  function draw() {
    if (!ctx) return;
    const doc = getDoc();
    const cam = cameraStore.getState();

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
    ctx.restore();

    // Draw lasso/rectangle preview on top (in screen space, dpr-scaled)
    const mode = selectionStore.getState().selectionMode;
    if (mode && mode !== 'none' && mode !== 'single' && selPoints.length >= 2) {
      ctx.save();
      ctx.scale(dpr, dpr);
      drawLassoPreview(ctx, selPoints, mode, cam);
      ctx.restore();
    }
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

  // ── Selection math for rectangle / polygon / intersecting-path ────────────

  function pointInPolygon(p: Vec2, polygon: Vec2[]): boolean {
    let inside = false;
    for (let i = 0, j = polygon.length - 1; i < polygon.length; j = i++) {
      const xi = polygon[i].x, yi = polygon[i].y;
      const xj = polygon[j].x, yj = polygon[j].y;
      if ((yi > p.y) !== (yj > p.y) && p.x < ((xj - xi) * (p.y - yi)) / (yj - yi) + xi) {
        inside = !inside;
      }
    }
    return inside;
  }

  function aabbInPolygon(bounds: Aabb, polygon: Vec2[]): boolean {
    // All 4 corners must be inside the polygon
    const corners: Vec2[] = [
      { x: bounds.mins.x, y: bounds.mins.y },
      { x: bounds.maxs.x, y: bounds.mins.y },
      { x: bounds.maxs.x, y: bounds.maxs.y },
      { x: bounds.mins.x, y: bounds.maxs.y },
    ];
    return corners.every((c) => pointInPolygon(c, polygon));
  }

  function segmentIntersectsAabb(
    a: Vec2, b: Vec2, mins: Vec2, maxs: Vec2,
  ): boolean {
    // Cohen-Sutherland line clipping against axis-aligned rectangle
    const INSIDE = 0, LEFT = 1, RIGHT = 2, BOTTOM = 4, TOP = 8;
    function code(p: Vec2): number {
      let c = INSIDE;
      if (p.x < mins.x) c |= LEFT;
      else if (p.x > maxs.x) c |= RIGHT;
      if (p.y < mins.y) c |= TOP;
      else if (p.y > maxs.y) c |= BOTTOM;
      return c;
    }
    let p1 = a, p2 = b;
    let c1 = code(p1), c2 = code(p2);
    while (true) {
      if ((c1 | c2) === 0) return true;
      if ((c1 & c2) !== 0) return false;
      const c = c1 !== 0 ? c1 : c2;
      let x = 0, y = 0;
      if (c & TOP) { x = p1.x + (p2.x - p1.x) * (mins.y - p1.y) / (p2.y - p1.y); y = mins.y; }
      else if (c & BOTTOM) { x = p1.x + (p2.x - p1.x) * (maxs.y - p1.y) / (p2.y - p1.y); y = maxs.y; }
      else if (c & RIGHT) { y = p1.y + (p2.y - p1.y) * (maxs.x - p1.x) / (p2.x - p1.x); x = maxs.x; }
      else if (c & LEFT) { y = p1.y + (p2.y - p1.y) * (mins.x - p1.x) / (p2.x - p1.x); x = mins.x; }
      if (c === c1) { p1 = { x, y }; c1 = code(p1); }
      else { p2 = { x, y }; c2 = code(p2); }
    }
  }

  function pathIntersectsAabb(path: Vec2[], bounds: Aabb): boolean {
    for (let i = 0; i < path.length - 1; i++) {
      if (segmentIntersectsAabb(path[i], path[i + 1], bounds.mins, bounds.maxs)) {
        return true;
      }
    }
    return false;
  }

  // ── Lasso / rectangle preview drawing (screen-space, dpr applied) ─────────

  function docToScreen(doc: Vec2): Vec2 {
    const cam = cameraStore.getState();
    return { x: doc.x * cam.zoom - cam.offset.x, y: doc.y * cam.zoom - cam.offset.y };
  }

  function drawLassoPreview(
    ctx2d: CanvasRenderingContext2D,
    points: Vec2[],
    mode: string,
    _cam: { offset: Vec2; zoom: number },
  ) {
    if (points.length < 2) return;

    ctx2d.setLineDash([6, 3]);
    ctx2d.lineWidth = 1.5;
    ctx2d.strokeStyle = 'rgba(41, 98, 255, 0.6)';

    if (mode === 'rectangle') {
      const screenA = docToScreen(points[0]);
      const screenB = docToScreen(points[points.length - 1]);
      const x = Math.min(screenA.x, screenB.x);
      const y = Math.min(screenA.y, screenB.y);
      const w = Math.abs(screenB.x - screenA.x);
      const h = Math.abs(screenB.y - screenA.y);
      ctx2d.fillStyle = 'rgba(41, 98, 255, 0.05)';
      ctx2d.fillRect(x, y, w, h);
      ctx2d.strokeRect(x, y, w, h);
    } else {
      const screenPts = points.map(docToScreen);
      ctx2d.beginPath();
      ctx2d.moveTo(screenPts[0].x, screenPts[0].y);
      for (let i = 1; i < screenPts.length; i++) {
        ctx2d.lineTo(screenPts[i].x, screenPts[i].y);
      }
      if (mode === 'polygon') {
        ctx2d.closePath();
        ctx2d.fillStyle = 'rgba(41, 98, 255, 0.05)';
        ctx2d.fill();
      }
      ctx2d.stroke();
    }

    ctx2d.setLineDash([]);
  }

  // ── Apply selection after lasso/rectangle ─────────────────────────────────

  function applySelectionFromRect(selMins: Vec2, selMaxs: Vec2, merge: boolean) {
    const strokes = getMergedStrokes();
    const selectionRect: Aabb = {
      mins: { x: Math.min(selMins.x, selMaxs.x), y: Math.min(selMins.y, selMaxs.y) },
      maxs: { x: Math.max(selMins.x, selMaxs.x), y: Math.max(selMins.y, selMaxs.y) },
    };

    const contained: number[] = [];
    for (const s of strokes) {
      const b = s.bounds;
      if (
        b.mins.x >= selectionRect.mins.x && b.maxs.x <= selectionRect.maxs.x &&
        b.mins.y >= selectionRect.mins.y && b.maxs.y <= selectionRect.maxs.y
      ) {
        contained.push(s.index);
      }
    }

    if (merge) {
      const existing = new Set(selectionStore.getState().selectedKeys);
      for (const k of contained) existing.add(k);
      selectionStore.getState().selectMultiple([...existing]);
    } else if (contained.length > 0) {
      selectionStore.getState().selectMultiple(contained);
    } else {
      selectionStore.getState().clear();
    }
  }

  function applySelectionFromLasso(points: Vec2[], intersect: boolean, merge: boolean) {
    if (points.length < 3) {
      if (!merge) selectionStore.getState().clear();
      return;
    }

    const strokes = getMergedStrokes();
    const selected: number[] = [];

    for (const s of strokes) {
      if (intersect) {
        if (pathIntersectsAabb(points, s.bounds)) {
          selected.push(s.index);
        }
      } else {
        if (aabbInPolygon(s.bounds, points)) {
          selected.push(s.index);
        }
      }
    }

    if (merge) {
      const existing = new Set(selectionStore.getState().selectedKeys);
      for (const k of selected) existing.add(k);
      selectionStore.getState().selectMultiple([...existing]);
    } else if (selected.length > 0) {
      selectionStore.getState().selectMultiple(selected);
    } else {
      selectionStore.getState().clear();
    }
  }

  // ── Mouse handlers ────────────────────────────────────────────────────────

  function onMouseDown(e: MouseEvent) {
    const screenPos = canvasScreenPos(e);
    const state = selectionStore.getState();
    const docPos = docFromScreen(screenPos);

    if (e.button === 0) {
      // Left click — depends on selection mode
      if (state.selectionMode !== 'none' && state.selectionMode !== undefined) {
        isDragging = true;
        dragButton = 0;
        dragged = false;
        lastMousePos = { x: e.clientX, y: e.clientY };
        selStart = docPos;
        selPoints = [docPos];
      } else {
        isDragging = true;
        dragButton = 0;
        dragged = false;
        lastMousePos = { x: e.clientX, y: e.clientY };
      }
    } else if (e.button === 1) {
      // Middle click → always pan
      isDragging = true;
      dragButton = 1;
      dragged = false;
      lastMousePos = { x: e.clientX, y: e.clientY };
    }
  }

  function onMouseMove(e: MouseEvent) {
    if (!isDragging) return;

    const dx = e.clientX - lastMousePos.x;
    const dy = e.clientY - lastMousePos.y;
    lastMousePos = { x: e.clientX, y: e.clientY };

    if (Math.abs(dx) >= CLICK_THRESHOLD || Math.abs(dy) >= CLICK_THRESHOLD) {
      dragged = true;
    }

    if (dragButton === 1 || (dragButton === 0 && selectionStore.getState().selectionMode === 'none')) {
      // Pan
      if (dragged) {
        cameraStore.getState().panBy({ x: -dx, y: -dy }, getDoc());
        scheduleRedraw();
      }
    } else if (dragButton === 0) {
      // Selection mode active — track path points
      const docPos = docFromScreen(canvasScreenPos(e));
      const mode = selectionStore.getState().selectionMode;
      if (mode === 'rectangle') {
        selPoints = [selStart!, docPos];
      } else {
        selPoints.push(docPos);
      }
      scheduleRedraw();
    }
  }

  function onMouseUp(e: MouseEvent) {
    if (!isDragging) return;
    isDragging = false;

    if (dragButton === 1 || selectionStore.getState().selectionMode === 'none') {
      if (!dragged && dragButton === 0) {
        // Click in viewer mode → hit test
        const pos = canvasScreenPos(e);
        const cam = cameraStore.getState();
        const strokes = getMergedStrokes();
        const hit = hitTest(pos, strokes, { x: cam.offset.x, y: cam.offset.y }, cam.zoom);
        if (hit !== null) {
          if (e.shiftKey) {
            selectionStore.getState().toggle(hit);
          } else {
            selectionStore.getState().select(hit);
          }
        } else {
          selectionStore.getState().clear();
        }
        scheduleRedraw();
      }
    } else {
      // Selection mode — apply
      const mode = selectionStore.getState().selectionMode;
      if (mode === 'rectangle' && selPoints.length >= 2) {
        applySelectionFromRect(selPoints[0], selPoints[selPoints.length - 1], e.shiftKey);
      } else if (mode === 'polygon') {
        applySelectionFromLasso(selPoints, false, e.shiftKey);
      } else if (mode === 'intersectingpath') {
        applySelectionFromLasso(selPoints, true, e.shiftKey);
      } else if (mode === 'single') {
        // Single mode: click to pick (even if dragged a little)
        const pos = canvasScreenPos(e);
        const cam = cameraStore.getState();
        const strokes = getMergedStrokes();
        const hit = hitTest(pos, strokes, { x: cam.offset.x, y: cam.offset.y }, cam.zoom);
        if (hit !== null) {
          if (e.shiftKey) selectionStore.getState().toggle(hit);
          else selectionStore.getState().select(hit);
        } else {
          selectionStore.getState().clear();
        }
      }
      selStart = null;
      selPoints = [];
      scheduleRedraw();
    }
  }

  function onContextMenu(e: MouseEvent) {
    e.preventDefault();
  }

  function onKeyDown(e: KeyboardEvent) {
    if (e.key === 'Escape') {
      selectionStore.getState().clear();
      selStart = null;
      selPoints = [];
      scheduleRedraw();
    }
  }

  function docFromScreen(screen: Vec2): Vec2 {
    const cam = cameraStore.getState();
    return { x: (screen.x + cam.offset.x) / cam.zoom, y: (screen.y + cam.offset.y) / cam.zoom };
  }

  function onWheel(e: WheelEvent) {
    if (e.ctrlKey) {
      e.preventDefault();
      const pos = canvasScreenPos(e as unknown as MouseEvent);
      const factor = e.deltaY > 0 ? 0.9 : 1.1;
      const cam = cameraStore.getState();
      const newZoom = cam.zoom * factor;
      cameraStore.getState().zoomTo(newZoom, pos, getDoc());
      scheduleRedraw();
    } else {
      e.preventDefault();
      const dx = e.deltaX;
      const dy = e.deltaY;
      cameraStore.getState().panBy({ x: dx, y: dy }, getDoc());
      scheduleRedraw();
    }
  }

  function onTouchStart(e: TouchEvent) {
    if (e.touches.length === 1) {
      isDragging = true;
      dragButton = 0;
      dragged = false;
      lastMousePos = { x: e.touches[0].clientX, y: e.touches[0].clientY };
    }
  }

  function onTouchMove(e: TouchEvent) {
    if (!isDragging || e.touches.length !== 1) return;
    e.preventDefault();
    const dx = e.touches[0].clientX - lastMousePos.x;
    const dy = e.touches[0].clientY - lastMousePos.y;
    lastMousePos = { x: e.touches[0].clientX, y: e.touches[0].clientY };

    if (Math.abs(dx) >= CLICK_THRESHOLD || Math.abs(dy) >= CLICK_THRESHOLD) {
      dragged = true;
    }
    if (dragged) {
      cameraStore.getState().panBy({ x: -dx, y: -dy }, getDoc());
      scheduleRedraw();
    }
  }

  function onTouchEnd() {
    isDragging = false;
    if (!dragged) {
      selectionStore.getState().clear();
      scheduleRedraw();
    }
  }

  onMount(() => {
    if (!canvasEl) return;
    ctx = canvasEl.getContext('2d');
    handleResize();
    window.addEventListener('resize', handleResize);

    const unsubDoc = documentStore.subscribe(() => scheduleRedraw());
    const unsubCam = cameraStore.subscribe(() => scheduleRedraw());
    const unsubSel = selectionStore.subscribe(() => scheduleRedraw());

    return () => {
      window.removeEventListener('resize', handleResize);
      cancelAnimationFrame(animFrameId);
      unsubDoc();
      unsubCam();
      unsubSel();
    };
  });
</script>

<div class="canvas-container" style="width: 100%; height: 100%; position: relative; overflow: hidden;">
  <canvas
    bind:this={canvasEl}
    tabindex="0"
    style="width: 100%; height: 100%; display: block; cursor: grab; outline: none;"
    onmousedown={onMouseDown}
    onmousemove={onMouseMove}
    onmouseup={onMouseUp}
    onmouseleave={onMouseUp}
    onwheel={onWheel}
    oncontextmenu={onContextMenu}
    onkeydown={onKeyDown}
    ontouchstart={onTouchStart}
    ontouchmove={onTouchMove}
    ontouchend={onTouchEnd}
  ></canvas>
</div>
