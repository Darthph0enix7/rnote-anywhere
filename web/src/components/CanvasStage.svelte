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
    lastApplied: Vec2; // absolute scale applied in previous frame
  } | null = null;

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

  // ── Handle hit testing ────────────────────────────────────────────────────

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
    if (e.key === 'Escape') {
      selectionStore.getState().clear();
      selPoints = [];
      selectionStore.getState().setPreview(null, null);
      manip = null;
      scheduleRedraw();
    } else if (e.key === 'Delete' || e.key === 'Backspace') {
      const keys = [...selectionStore.getState().selectedKeys];
      if (keys.length > 0) {
        documentStore.getState().removeStrokes(keys);
        selectionStore.getState().clear();
        scheduleRedraw();
      }
    }
  }

  // ── Mouse handlers ────────────────────────────────────────────────────────

  function onMouseDown(e: MouseEvent) {
    const screenPos = canvasScreenPos(e);
    const docPos = screenToDoc(screenPos);

    if (e.button === 0) {
      const state = selectionStore.getState();
      const selMode = state.selectionMode;

      // Manipulation: handles or bounds interior when selection exists (ALL modes)
      const bounds = state.bounds;
      if (bounds) {
        const handle = hitTestHandle(docPos, bounds, cameraStore.getState().zoom);
        if (handle) {
          manip = {
            type: handle === 'rotate' ? 'rotate' : 'resize',
            handle,
            startDocPos: docPos,
            startBounds: bounds,
            startExtents: { x: bounds.maxs.x - bounds.mins.x, y: bounds.maxs.y - bounds.mins.y },
            lastApplied: { x: 1, y: 1 },
          };
          isDragging = true;
          dragButton = 0;
          return;
        }
        if (docPos.x >= bounds.mins.x && docPos.x <= bounds.maxs.x &&
            docPos.y >= bounds.mins.y && docPos.y <= bounds.maxs.y) {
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

    if (manip) {
      const selKeys = [...selectionStore.getState().selectedKeys];
      if (selKeys.length === 0) { manip = null; return; }
      const docPos = screenToDoc(canvasScreenPos(e));

      if (manip.type === 'translate') {
        const ddx = docPos.x - manip.startDocPos.x;
        const ddy = docPos.y - manip.startDocPos.y;
        if (Math.abs(ddx) > 0.1 || Math.abs(ddy) > 0.1) {
          documentStore.getState().translateStrokes(selKeys, ddx, ddy);
          selectionStore.getState().recomputeBounds();
          manip.startDocPos = docPos;
        }
      } else if (manip.type === 'resize') {
        const pivot = resizePivot(manip.handle, manip.startBounds);
        const delta = { x: docPos.x - manip.startDocPos.x, y: docPos.y - manip.startDocPos.y };
        let offX = delta.x, offY = delta.y;
        switch (manip.handle) {
          case 'tl': offX = -delta.x; offY = -delta.y; break;
          case 'tr': offX = delta.x; offY = -delta.y; break;
          case 'bl': offX = -delta.x; offY = delta.y; break;
        }
        const minW = manip.startExtents.x * 0.05;
        const minH = manip.startExtents.y * 0.05;
        const targetW = Math.max(Math.max(minW, 2), manip.startExtents.x + offX);
        const targetH = Math.max(Math.max(minH, 2), manip.startExtents.y + offY);
        let absSx = manip.startExtents.x > 0.01 ? targetW / manip.startExtents.x : 1;
        let absSy = manip.startExtents.y > 0.01 ? targetH / manip.startExtents.y : 1;
        if (e.shiftKey) { const s = Math.max(absSx, absSy); absSx = absSy = s; }
        // Only apply to strokes when relative change exceeds 1.5%
        const relSx = manip.lastApplied.x > 0.001 ? absSx / manip.lastApplied.x : 1;
        const relSy = manip.lastApplied.y > 0.001 ? absSy / manip.lastApplied.y : 1;
        const threshold = 0.015;
        if (Math.abs(relSx - 1) > threshold || Math.abs(relSy - 1) > threshold) {
          documentStore.getState().scaleStrokes(selKeys, relSx, relSy, pivot.x, pivot.y);
          manip.lastApplied = { x: absSx, y: absSy };
        }
        // Always update selection bounds mathematically
        const sb = manip.startBounds;
        const nb: Aabb = {
          mins: {
            x: pivot.x + (sb.mins.x - pivot.x) * absSx,
            y: pivot.y + (sb.mins.y - pivot.y) * absSy,
          },
          maxs: {
            x: pivot.x + (sb.maxs.x - pivot.x) * absSx,
            y: pivot.y + (sb.maxs.y - pivot.y) * absSy,
          },
        };
        selectionStore.getState().setBounds({
          mins: { x: Math.min(nb.mins.x, nb.maxs.x), y: Math.min(nb.mins.y, nb.maxs.y) },
          maxs: { x: Math.max(nb.mins.x, nb.maxs.x), y: Math.max(nb.mins.y, nb.maxs.y) },
        });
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
      if (dragged) { cameraStore.getState().panBy({ x: -dx, y: -dy }, getDoc()); scheduleRedraw(); }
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

    if (manip) {
      const selKeys = [...selectionStore.getState().selectedKeys];
      if (manip.type === 'resize' && selKeys.length > 0) {
        const pivot = resizePivot(manip.handle, manip.startBounds);
        const curBounds = selectionStore.getState().bounds;
        if (curBounds) {
          const sb = manip.startBounds;
          const finalSx = sb.maxs.x > sb.mins.x + 0.001
            ? (curBounds.maxs.x - curBounds.mins.x) / (sb.maxs.x - sb.mins.x) : 1;
          const finalSy = sb.maxs.y > sb.mins.y + 0.001
            ? (curBounds.maxs.y - curBounds.mins.y) / (sb.maxs.y - sb.mins.y) : 1;
          // Apply exact final scale (correct any accumulated threshold rounding)
          const fixSx = manip.lastApplied.x > 0.001 ? finalSx / manip.lastApplied.x : 1;
          const fixSy = manip.lastApplied.y > 0.001 ? finalSy / manip.lastApplied.y : 1;
          if (Math.abs(fixSx - 1) > 0.001 || Math.abs(fixSy - 1) > 0.001) {
            documentStore.getState().scaleStrokes(selKeys, fixSx, fixSy, pivot.x, pivot.y);
          }
        }
      } else if (manip.type === 'rotate' && selKeys.length > 0) {
        const cx = (manip.startBounds.mins.x + manip.startBounds.maxs.x) / 2;
        const cy = (manip.startBounds.mins.y + manip.startBounds.maxs.y) / 2;
        const docPos = screenToDoc(canvasScreenPos(e));
        const curAngle = Math.atan2(docPos.y - cy, docPos.x - cx);
        const startAngle = Math.atan2(manip.startDocPos.y - cy, manip.startDocPos.x - cx);
        const finalAngle = curAngle - startAngle;
        const fixAngle = finalAngle - manip.lastApplied.x;
        if (Math.abs(fixAngle) > 0.0005) {
          documentStore.getState().rotateStrokes(selKeys, fixAngle, cx, cy);
        }
      }
      selectionStore.getState().recomputeBounds();
      manip = null;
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

  function onWheel(e: WheelEvent) {
    if (e.ctrlKey) {
      e.preventDefault();
      const pos = canvasScreenPos(e as unknown as MouseEvent);
      const factor = e.deltaY > 0 ? 0.9 : 1.1;
      const cam = cameraStore.getState();
      cameraStore.getState().zoomTo(cam.zoom * factor, pos, getDoc());
      scheduleRedraw();
    } else {
      e.preventDefault();
      cameraStore.getState().panBy({ x: e.deltaX, y: e.deltaY }, getDoc());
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
    if (dragged) { cameraStore.getState().panBy({ x: -dx, y: -dy }, getDoc()); scheduleRedraw(); }
  }

  function onTouchEnd() { isDragging = false; if (!dragged) { selectionStore.getState().clear(); scheduleRedraw(); } }

  onMount(() => {
    if (!canvasEl) return;
    ctx = canvasEl.getContext('2d');
    handleResize();
    window.addEventListener('resize', handleResize);
    const unsubDoc = documentStore.subscribe(() => scheduleRedraw());
    const unsubCam = cameraStore.subscribe(() => scheduleRedraw());
    const unsubSel = selectionStore.subscribe(() => scheduleRedraw());
    return () => { window.removeEventListener('resize', handleResize); cancelAnimationFrame(animFrameId); unsubDoc(); unsubCam(); unsubSel(); };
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
    onmouseleave={onMouseUp}
    onwheel={onWheel}
    oncontextmenu={onContextMenu}
    onkeydown={onKeyDown}
    ontouchstart={onTouchStart}
    ontouchmove={onTouchMove}
    ontouchend={onTouchEnd}
  ></canvas>
</div>
