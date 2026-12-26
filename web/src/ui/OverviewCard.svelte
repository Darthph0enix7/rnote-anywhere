<script lang="ts">
  // One card of the tab overview: the picture of a note, its close button and
  // its title. Kept apart so that each card puts its picture in place when it
  // arrives or changes, and plays the tab animations (it fades and shrinks
  // when a note is closed, the other cards move to their new places).
  import { onMount, untrack } from 'svelte';
  import Icon from './Icon.svelte';
  import type { TabView } from './types';
  import { thumbnailSize, type OverviewThumb } from './overview-layout';
  import { prefersReducedMotion } from './platform';

  interface Props {
    tab: TabView;
    active: boolean;
    thumb?: OverviewThumb;
    /** The pixel size of the card (the picture is taken for it; a picture of another size is scaled once). */
    cardW?: number;
    cardH?: number;
    /** The overview is closing or a note is chosen: the cards that are not the active one fade away in --tab-time. */
    closing: boolean;
    onChoose: (id: number, card: Element | null, main: HTMLElement | null) => void;
    onClose: (id: number) => void;
    /** Gives the overview the card's component (for its close and choose animations); returns the cleanup. */
    init?: (card: { element(): HTMLDivElement | null; leave(): void }) => () => void;
  }
  let { tab, active, thumb, cardW = 0, cardH = 0, closing, onChoose, onClose, init }: Props = $props();
  // When the overview is closing, the cards that are not the active one fade away in --tab-time
  $effect(() => {
    if (!closing || active) return;
    const el = card;
    if (!el || prefersReducedMotion() || typeof el.animate !== 'function') return;
    const t = motionMs('--tab-time', 200);
    el.animate([{ opacity: 1 }, { opacity: 0 }], { duration: t, easing: 'cubic-bezier(0.25, 0.1, 0.25, 1)', fill: 'both' });
  });

  let pic = $state<HTMLSpanElement | null>(null);
  let main = $state<HTMLButtonElement | null>(null);
  let card = $state<HTMLDivElement | null>(null);

  /** The picture to show: the canvas, and where and how large its page area shows inside the card (crop from the top left). */
  const shown = $derived.by(() => {
    const base = thumb?.canvas ?? null;
    const w = Math.max(1, cardW);
    const h = Math.max(1, cardH);
    if (!base || !thumb) return null;
    const want = thumbnailSize(w, h, devicePixelRatio || 1, 1);
    // A kept picture from another opening is redrawn at the pixel size of the card (a cheap scale, once)
    let canvas: HTMLCanvasElement = base;
    if (base.width !== want.w || base.height !== want.h) {
      canvas = document.createElement('canvas');
      canvas.width = want.w;
      canvas.height = want.h;
      const ctx = canvas.getContext('2d');
      if (ctx) {
        ctx.imageSmoothingQuality = 'high';
        ctx.drawImage(base, 0, 0, want.w, want.h);
      } else canvas = base;
    }
    const s = Math.max(w / Math.max(1, thumb.w), h / Math.max(1, thumb.h));
    const style = `left:${Math.round((w - thumb.w * s) / 2)}px;top:${Math.round((h - thumb.h * s) / 2)}px;width:${Math.round(thumb.w * s)}px;height:${Math.round(thumb.h * s)}px`;
    return { canvas, style };
  });

  // The picture element follows `shown`: put in place before the browser paints, so the first frame has it
  $effect.pre(() => {
    const node = pic;
    const t = shown;
    if (!node) return;
    node.replaceChildren();
    if (t) {
      t.canvas.classList.add('ov-thumb-canvas');
      node.append(t.canvas);
      node.setAttribute('style', t.style);
    }
  });

  /** The card element, for the overview's own close animations. */
  export function element(): HTMLDivElement | null {
    return card;
  }

  /** A motion value of app.css in ms, with a fallback. */
  function motionMs(name: string, fallback: number): number {
    const raw = getComputedStyle(document.documentElement).getPropertyValue(name).trim();
    const n = parseFloat(raw);
    return Number.isFinite(n) ? (raw.endsWith('ms') ? n : n * 1000) : fallback;
  }

  // ---- Motion (docs/web-v2/MOTION.md): the tab animations of AdwTabGrid ---------------------------------
  //
  // A note closed in the overview: its card fades and shrinks in --tab-time
  // (it carries class "leaving" for that while it is still in the grid). The
  // other cards slide to their new places in --tab-move-time, and a card
  // that is chosen fades away while the chosen one grows back to the page
  // (Overview).

  /** Where the card was before the notes were reordered, so that a moved card slides to its new place. */
  let lastPos = { x: 0, y: 0 };
  let known = false;
  onMount(() => {
    const r = card?.getBoundingClientRect();
    if (r && r.width > 0) { lastPos = { x: r.left, y: r.top }; known = true; }
    return init?.({ element, leave });
  });

  // A new position (a note was closed above this one, or it moved) is animated in --tab-move-time
  $effect(() => {
    const el = card;
    if (!el) return;
    untrack(() => {
      const r = el.getBoundingClientRect();
      if (r.width <= 0 || r.height <= 0) return;
      if (!known) { lastPos = { x: r.left, y: r.top }; known = true; return; }
      const dx = lastPos.x - r.left;
      const dy = lastPos.y - r.top;
      lastPos = { x: r.left, y: r.top };
      if ((Math.abs(dx) > 0.5 || Math.abs(dy) > 0.5) && !prefersReducedMotion() && typeof el.animate === 'function') {
        el.animate([{ transform: `translate(${dx}px, ${dy}px)` }, { transform: 'none' }], { duration: motionMs('--tab-move-time', 250), easing: 'cubic-bezier(0.25, 0.1, 0.25, 1)' });
      }
    });
  });

  /** The card is being removed (its note closed): it shrinks and fades in --tab-time. */
  export function leave(): void {
    const el = card;
    if (!el || prefersReducedMotion() || typeof el.animate !== 'function') return;
    const t = motionMs('--tab-time', 200);
    const flip = el.querySelector<HTMLElement>('.ov-flip');
    flip?.animate([{ transform: 'scale(1)' }, { transform: 'scale(0.6)' }], { duration: t, easing: 'cubic-bezier(0.25, 0.1, 0.25, 1)', fill: 'backwards' });
    el.animate([{ opacity: 1 }, { opacity: 0 }], { duration: t, easing: 'cubic-bezier(0.25, 0.1, 0.25, 1)', fill: 'backwards' });
  }
</script>

<div
  class="ov-card"
  class:active
  role="listitem"
  data-testid="overview-card-{tab.id}"
  data-active={active}
  bind:this={card}
>
  <div class="ov-flip">
    <button
      class="ov-main"
      type="button"
      aria-label="{tab.title}{tab.dirty ? ', unsaved changes' : ''}"
      aria-current={active ? 'page' : undefined}
      data-overview-autofocus={active ? '' : undefined}
      bind:this={main}
      onclick={() => onChoose(tab.id, card, main)}
    >
      <span class="ov-thumb" data-testid="overview-thumb-{tab.id}">
        <span class="ov-pic" bind:this={pic}></span>
        <span class="ov-sheen" aria-hidden="true"></span>
      </span>
    </button>
    <button class="ov-close" type="button" aria-label="Close {tab.title}" title="Close {tab.title}" data-testid="overview-close-{tab.id}" onclick={(e) => { e.stopPropagation(); onClose(tab.id); }}>
      <Icon name="close" size={15} />
    </button>
  </div>
  <div class="ov-title" data-testid="overview-title-{tab.id}" title={tab.title}>
    {#if tab.dirty}<span class="ov-dot" title="Unsaved changes" aria-hidden="true"></span>{/if}
    <span class="ov-title-text">{tab.title}</span>
  </div>
</div>

<style>
  .ov-card {
    position: relative;
    display: flex;
    flex-direction: column;
    align-items: stretch;
    width: var(--card-w);
    gap: var(--title-gap);
    color: var(--text);
  }
  /* The flip box holds the picture and the close button, padded so that the
     active card can grow into the page without being cut by the grid. */
  .ov-flip {
    position: relative;
    margin: calc(-1 * var(--flip-pad));
    padding: var(--flip-pad);
    width: calc(var(--card-w) + 2 * var(--flip-pad));
    transform-origin: center center;
    will-change: transform;
  }
  .ov-main {
    display: block;
    width: var(--card-w);
    height: var(--card-h);
    padding: 0;
    border: 0;
    border-radius: 11px;
    background: transparent;
    color: inherit;
    font: inherit;
    cursor: pointer;
    text-align: center;
    position: relative;
  }
  .ov-main:focus-visible { outline-offset: 2px; border-radius: 11px; }
  /* The picture of the note, cropped from the top left, filling the card */
  .ov-thumb {
    position: relative;
    display: block;
    width: var(--card-w);
    height: var(--card-h);
    border-radius: 11px;
    overflow: hidden;
    background: var(--view-bg, var(--surface));
    box-shadow: 0 0 0 1px var(--border), 0 1px 3px rgb(0 0 0 / 12%);
    transition: box-shadow 120ms ease;
    pointer-events: none;
  }
  .ov-card.active .ov-thumb { box-shadow: 0 0 0 2px var(--accent), 0 2px 6px rgb(0 0 0 / 16%); }
  .ov-main:hover .ov-thumb { box-shadow: 0 0 0 1px var(--border), 0 3px 10px rgb(0 0 0 / 18%); }
  .ov-card.active .ov-main:hover .ov-thumb { box-shadow: 0 0 0 2px var(--accent), 0 3px 10px rgb(0 0 0 / 20%); }
  .ov-pic {
    position: absolute;
    top: 0;
    left: 0;
    width: 100%;
    height: 100%;
    display: block;
  }
  .ov-pic :global(.ov-thumb-canvas) {
    position: absolute;
    display: block;
    max-width: none;
    max-height: none;
    background: var(--view-bg, #fff);
  }
  .ov-sheen {
    position: absolute;
    inset: 0;
    border-radius: 11px;
    box-shadow: inset 0 0 0 1px rgb(0 0 0 / 6%);
    pointer-events: none;
  }

  /* The X in a round dark circle at the top right of the picture, always visible */
  .ov-close {
    position: absolute;
    top: calc(var(--flip-pad) + 8px);
    right: calc(var(--flip-pad) + 8px);
    z-index: 2;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 26px;
    height: 26px;
    padding: 0;
    border: 0;
    border-radius: 50%;
    background: rgb(0 0 0 / 58%);
    color: #fff;
    cursor: pointer;
    transition: background 120ms ease;
  }
  .ov-close:hover { background: rgb(0 0 0 / 78%); }

  .ov-title {
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 6px;
    height: var(--title-h);
    min-width: 0;
    padding: 0 4px;
    font-weight: 700;
    font-size: 0.92rem;
    line-height: var(--title-h);
    max-width: 100%;
  }
  .ov-title-text { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; min-width: 0; }
  .ov-dot { flex: 0 0 auto; width: 8px; height: 8px; border-radius: 50%; background: var(--accent-strong); }

  @media (hover: none) and (pointer: coarse) {
    .ov-close { width: 32px; height: 32px; }
  }
  @media (prefers-reduced-motion: reduce) {
    .ov-thumb, .ov-close { transition: none; }
  }
</style>
