<script lang="ts">
  // The scrollbars of the canvas (Show Scrollbars): thin bars over the right and bottom edges of
  // the drawing area. They show which part of the document is in view and move the page when
  // dragged or clicked with a mouse, a pen or a finger. They never draw on the page itself.
  //
  // The editor tells when the view changed (panned, zoomed, resized, a new document); nothing here
  // runs while a stroke is drawn.
  import type { Editor } from '../../editor/editor';

  interface Props {
    editor: Editor | null;
    /** Shown when the preference is on. */
    visible: boolean;
  }
  let { editor, visible }: Props = $props();

  /** How much of an axis is in view, from 0 to 1, and where it sits on the track, from 0 to 1. */
  interface Bar { fraction: number; ratio: number }

  let vertical = $state<Bar>({ fraction: 0, ratio: 0 });
  let horizontal = $state<Bar>({ fraction: 0, ratio: 0 });
  let verticalTrack = $state<HTMLDivElement | null>(null);
  let horizontalTrack = $state<HTMLDivElement | null>(null);
  let verticalHeight = $state(0);
  let horizontalWidth = $state(0);

  /** Document bounds and visible part, both in document coordinates. */
  let bounds = { x: 0, y: 0, width: 0, height: 0 };
  let view = { x: 0, y: 0, width: 0, height: 0 };
  let lastKey = '';

  const MIN_THUMB = 24;

  /** One axis: the fraction in view and where it sits, from the document and the view. */
  function bar(docStart: number, docLength: number, viewStart: number, viewLength: number): Bar {
    if (!(docLength > 0) || !(viewLength > 0) || docLength <= viewLength + 1e-6) return { fraction: 0, ratio: 0 };
    const fraction = viewLength / docLength;
    const hidden = docLength - viewLength;
    const moved = Math.min(hidden, Math.max(0, viewStart - docStart));
    return { fraction, ratio: hidden > 0 ? moved / hidden : 0 };
  }

  function update(): void {
    if (!editor || !visible) return;
    const b = editor.documentBounds;
    const v = editor.viewport;
    const key = [b.x, b.y, b.width, b.height, v.x, v.y, v.width, v.height].join(',');
    if (key === lastKey) return;
    lastKey = key;
    bounds = b;
    view = v;
    vertical = bar(b.y, b.height, v.y, v.height);
    horizontal = bar(b.x, b.width, v.x, v.width);
  }

  // Follow the editor while the scrollbars are shown, and its state while it is created later
  $effect(() => {
    const ed = editor;
    if (!ed || !visible) return;
    lastKey = '';
    update();
    const stopView = ed.onViewChange(update);
    const stopState = ed.subscribe(update);
    return () => {
      stopView();
      stopState();
    };
  });

  /** Length and position of the thumb in pixels of its track. */
  function thumbGeometry(track: number, barValue: Bar): { length: number; start: number } {
    if (barValue.fraction <= 0 || track <= 0) return { length: 0, start: 0 };
    const length = Math.max(MIN_THUMB, Math.min(track, barValue.fraction * track));
    const travel = Math.max(0, track - length);
    return { length: Math.round(length), start: Math.round(barValue.ratio * travel) };
  }

  /** How much of the document one pixel of the track's travel moves. */
  function documentPerPixel(track: number, length: number, docLength: number, viewLength: number): number {
    const travel = Math.max(1, track - length);
    return Math.max(0, docLength - viewLength) / travel;
  }

  function scrollTo(x: number, y: number): void {
    if (!editor) return;
    editor.scrollTo(x, y);
  }

  // Dragging a thumb: the document position and pointer position where the drag started
  let drag: { axis: 'x' | 'y'; pointer: number; start: number; track: number; length: number } | null = null;

  function onThumbDown(axis: 'x' | 'y', e: PointerEvent): void {
    if (!editor) return;
    e.preventDefault();
    e.stopPropagation();
    const track = axis === 'y' ? verticalTrack : horizontalTrack;
    try {
      track?.setPointerCapture(e.pointerId);
    } catch {
      // A synthetic pointer in a test has no capture
    }
    const barValue = axis === 'y' ? vertical : horizontal;
    const size = axis === 'y' ? verticalHeight : horizontalWidth;
    drag = {
      axis,
      pointer: axis === 'y' ? e.clientY : e.clientX,
      start: axis === 'y' ? view.y : view.x,
      track: size,
      length: thumbGeometry(size, barValue).length,
    };
  }

  function onThumbMove(e: PointerEvent): void {
    if (!drag) return;
    const now = drag.axis === 'y' ? e.clientY : e.clientX;
    const dy = now - drag.pointer;
    if (drag.axis === 'y') {
      const per = documentPerPixel(drag.track, drag.length, bounds.height, view.height);
      scrollTo(view.x, drag.start + dy * per);
    } else {
      const per = documentPerPixel(drag.track, drag.length, bounds.width, view.width);
      scrollTo(drag.start + dy * per, view.y);
    }
  }

  function onThumbUp(e: PointerEvent): void {
    if (!drag) return;
    const track = drag.axis === 'y' ? verticalTrack : horizontalTrack;
    try {
      track?.releasePointerCapture(e.pointerId);
    } catch {
      // The pointer is already gone
    }
    drag = null;
  }

  // Clicking the track beside the thumb: centre the view on that point of the document
  function onTrackDown(axis: 'x' | 'y', e: PointerEvent): void {
    if (!editor || e.target !== e.currentTarget) return;
    e.preventDefault();
    const el = e.currentTarget as HTMLElement;
    const rect = el.getBoundingClientRect();
    const size = axis === 'y' ? rect.height : rect.width;
    const barValue = axis === 'y' ? vertical : horizontal;
    const length = thumbGeometry(size, barValue).length;
    const travel = Math.max(1, size - length);
    const pos = axis === 'y' ? e.clientY - rect.top : e.clientX - rect.left;
    const ratio = Math.min(1, Math.max(0, (pos - length / 2) / travel));
    if (axis === 'y') scrollTo(view.x, bounds.y + ratio * Math.max(0, bounds.height - view.height));
    else scrollTo(bounds.x + ratio * Math.max(0, bounds.width - view.width), view.y);
  }

  const vThumb = $derived(thumbGeometry(verticalHeight, vertical));
  const hThumb = $derived(thumbGeometry(horizontalWidth, horizontal));
</script>

{#if visible && editor && (vertical.fraction > 0 || horizontal.fraction > 0)}
  <div class="scrollbars" data-testid="scrollbars" aria-hidden="true">
    {#if vertical.fraction > 0}
      <!-- svelte-ignore a11y_no_static_element_interactions -->
      <div
        class="track vertical"
        bind:this={verticalTrack}
        bind:clientHeight={verticalHeight}
        data-testid="scrollbar-vertical"
        data-ratio={vertical.ratio.toFixed(4)}
        aria-label="Scroll vertically"
        tabindex="-1"
        onpointerdown={(e) => onTrackDown('y', e)}
        onpointermove={onThumbMove}
        onpointerup={onThumbUp}
        onpointercancel={onThumbUp}
      >
        <div class="thumb" style="height: {vThumb.length}px; transform: translateY({vThumb.start}px);" data-testid="scrollbar-vertical-thumb" onpointerdown={(e) => onThumbDown('y', e)}></div>
      </div>
    {/if}
    {#if horizontal.fraction > 0}
      <!-- svelte-ignore a11y_no_static_element_interactions -->
      <div
        class="track horizontal"
        bind:this={horizontalTrack}
        bind:clientWidth={horizontalWidth}
        data-testid="scrollbar-horizontal"
        data-ratio={horizontal.ratio.toFixed(4)}
        aria-label="Scroll horizontally"
        tabindex="-1"
        onpointerdown={(e) => onTrackDown('x', e)}
        onpointermove={onThumbMove}
        onpointerup={onThumbUp}
        onpointercancel={onThumbUp}
      >
        <div class="thumb" style="width: {hThumb.length}px; transform: translateX({hThumb.start}px);" data-testid="scrollbar-horizontal-thumb" onpointerdown={(e) => onThumbDown('x', e)}></div>
      </div>
    {/if}
  </div>
{/if}

<style>
  /* Only the bars themselves take the pointer; the page under the rest is untouched. */
  .scrollbars { position: absolute; inset: 0; pointer-events: none; z-index: 5; }
  .track { position: absolute; pointer-events: auto; touch-action: none; }
  .track.vertical { top: 4px; right: 2px; bottom: 16px; width: 12px; }
  .track.horizontal { left: 4px; bottom: 2px; right: 16px; height: 12px; }
  .thumb {
    position: absolute;
    border-radius: 999px;
    background: var(--border);
    transition: background var(--fast) var(--ease);
  }
  .vertical .thumb { left: 3px; top: 0; width: 6px; }
  .horizontal .thumb { top: 3px; left: 0; height: 6px; }
  .track:hover .thumb, .thumb:hover { background: var(--text-dim); }
  @media (prefers-reduced-motion: reduce) { .thumb { transition: none; } }
  @media (hover: none) and (pointer: coarse) {
    .track.vertical { width: 22px; right: 0; }
    .track.horizontal { height: 22px; bottom: 0; }
    .vertical .thumb { width: 8px; left: 7px; }
    .horizontal .thumb { height: 8px; top: 7px; }
  }
</style>
