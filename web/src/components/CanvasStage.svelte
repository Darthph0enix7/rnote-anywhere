<script lang="ts">
  import { onMount } from 'svelte';
  import { documentStore, defaultDocument } from '@/store/documentStore';
  import { cameraStore } from '@/store/cameraStore';
  import { renderDocument } from '@/renderers/Renderer';
  import type { Document } from '@/types/engine';

  let canvasEl: HTMLCanvasElement;
  let ctx: CanvasRenderingContext2D | null = null;
  let animFrameId: number = 0;

  let isDragging = false;
  let lastMousePos = { x: 0, y: 0 };

  function getDoc(): Document {
    return documentStore.getState().document ?? defaultDocument;
  }

  function draw() {
    if (!ctx) return;
    const doc = getDoc();
    const cam = cameraStore.getState();
    renderDocument(
      ctx,
      doc,
      { x: cam.offset.x, y: cam.offset.y },
      cam.zoom,
      canvasEl.width,
      canvasEl.height,
    );
  }

  function scheduleRedraw() {
    cancelAnimationFrame(animFrameId);
    animFrameId = requestAnimationFrame(draw);
  }

  function handleResize() {
    if (!canvasEl) return;
    const container = canvasEl.parentElement;
    if (!container) return;
    canvasEl.width = container.clientWidth;
    canvasEl.height = container.clientHeight;
    cameraStore.getState().resizeTo(canvasEl.width, canvasEl.height);
    // Re-center fixed/continuous layouts after resize
    const d = getDoc();
    if (d.config.layout === 'fixed_size' || d.config.layout === 'continuous_vertical') {
      cameraStore.getState().centerOnDocument(d);
    }
    scheduleRedraw();
  }

  function onMouseDown(e: MouseEvent) {
    if (e.button === 0) {
      isDragging = true;
      lastMousePos = { x: e.clientX, y: e.clientY };
    }
  }

  function onMouseMove(e: MouseEvent) {
    if (!isDragging) return;
    const dx = e.clientX - lastMousePos.x;
    const dy = e.clientY - lastMousePos.y;
    lastMousePos = { x: e.clientX, y: e.clientY };
    cameraStore.getState().panBy({ x: -dx, y: -dy }, getDoc());
    scheduleRedraw();
  }

  function onMouseUp() {
    isDragging = false;
  }

  function onWheel(e: WheelEvent) {
    e.preventDefault();
    const rect = canvasEl.getBoundingClientRect();
    const mouseX = e.clientX - rect.left;
    const mouseY = e.clientY - rect.top;
    const factor = e.deltaY > 0 ? 0.9 : 1.1;
    const cam = cameraStore.getState();
    const newZoom = cam.zoom * factor;
    cameraStore.getState().zoomTo(newZoom, { x: mouseX, y: mouseY }, getDoc());
    scheduleRedraw();
  }

  function onTouchStart(e: TouchEvent) {
    if (e.touches.length === 1) {
      isDragging = true;
      lastMousePos = { x: e.touches[0].clientX, y: e.touches[0].clientY };
    }
  }

  function onTouchMove(e: TouchEvent) {
    if (!isDragging || e.touches.length !== 1) return;
    e.preventDefault();
    const dx = e.touches[0].clientX - lastMousePos.x;
    const dy = e.touches[0].clientY - lastMousePos.y;
    lastMousePos = { x: e.touches[0].clientX, y: e.touches[0].clientY };
    cameraStore.getState().panBy({ x: -dx, y: -dy }, getDoc());
    scheduleRedraw();
  }

  function onTouchEnd() {
    isDragging = false;
  }

  onMount(() => {
    if (!canvasEl) return;
    ctx = canvasEl.getContext('2d');
    handleResize();
    window.addEventListener('resize', handleResize);

    // Re-render when document config changes (e.g., from ConfigPanel)
    const unsubDoc = documentStore.subscribe((state) => {
      scheduleRedraw();
      // Auto-center for fixed_size and continuous_vertical layouts
      const d = state.document;
      if (d && (d.config.layout === 'fixed_size' || d.config.layout === 'continuous_vertical')) {
        cameraStore.getState().centerOnDocument(d);
      }
    });

    // Re-render when camera changes (e.g., center view, reset, zoom)
    const unsubCam = cameraStore.subscribe(() => {
      scheduleRedraw();
    });

    return () => {
      window.removeEventListener('resize', handleResize);
      cancelAnimationFrame(animFrameId);
      unsubDoc();
      unsubCam();
    };
  });

  let { width = 800, height = 600 }: { width?: number; height?: number } = $props();
</script>

<div class="canvas-container" style="width: 100%; height: 100%; position: relative; overflow: hidden;">
  <canvas
    bind:this={canvasEl}
    {width}
    {height}
    style="width: 100%; height: 100%; display: block; cursor: grab;"
    onmousedown={onMouseDown}
    onmousemove={onMouseMove}
    onmouseup={onMouseUp}
    onmouseleave={onMouseUp}
    onwheel={onWheel}
    ontouchstart={onTouchStart}
    ontouchmove={onTouchMove}
    ontouchend={onTouchEnd}
  ></canvas>
</div>