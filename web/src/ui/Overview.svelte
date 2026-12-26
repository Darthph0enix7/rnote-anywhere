<script lang="ts">
  // The overview of open notes, after the desktop's tab overview
  // (AdwTabOverview in crates/rnote-ui/data/ui/appwindow.ui where it is the
  // content of the window): it covers the whole window, with a header row,
  // large note pictures centred in the window with the title below each, a
  // close button on every card, a search button that turns the title into a
  // search field, and a floating New Tab button at the bottom.
  //
  // Motion (docs/web-v2/MOTION.md): the page shrinks from its place in the
  // window into its card in --overview-time with --overview-ease, while the
  // header and the other cards fade in; closing, or choosing another note,
  // grows the chosen card back to the place of the page. Only transform and
  // opacity move, in the Web Animations API. The pictures are taken by the
  // opening window (App), not here.
  import { onMount, untrack } from 'svelte';
  import type { TabView } from './types';
  import Icon from './Icon.svelte';
  import OverviewCard from './OverviewCard.svelte';
  import { prefersReducedMotion } from './platform';
  import {
    overviewLayout, thumbnailSize, titleHeight, NARROW_W, NARROW_PAD_TOP, PAD_TOP, PAD_SIDE, NARROW_SIDE,
    ROW_GAP, COL_GAP, FLIP_PAD, TITLE_GAP, type OverviewThumb,
  } from './overview-layout';

  interface Props {
    tabs: TabView[];
    activeId: number;
    /** The position of the page area of the active note (CSS px in the window). */
    stage?: { left: number; top: number; width: number; height: number } | null;
    onSelect: (id: number) => void;
    onClose: (id: number) => void;
    onNewTab: () => void;
    onCloseOverview: () => void;
  }
  let { tabs, activeId, stage = null, onSelect, onClose, onNewTab, onCloseOverview }: Props = $props();

  let root = $state<HTMLDivElement | null>(null);
  let grid = $state<HTMLDivElement | null>(null);
  let searchInput = $state<HTMLInputElement | null>(null);

  /** The window size; the layout follows it. */
  let size = $state({ w: typeof innerWidth === 'number' ? innerWidth : 1280, h: typeof innerHeight === 'number' ? innerHeight : 800 });

  let searching = $state(false);
  let query = $state('');
  /** Notes that were just closed, kept in the grid (fading away) until the tab time is over. */
  let leavingCards = $state.raw<TabView[]>([]);

  const shown = $derived.by(() => {
    const q = query.trim().toLowerCase();
    const base = !q ? tabs : tabs.filter((t) => t.title.toLowerCase().includes(q) || (t.fileName ?? '').toLowerCase().includes(q));
    // Cards being closed stay where they are (the others move to their places, the card fades)
    const extra = leavingCards.filter((t) => !tabs.some((o) => o.id === t.id) && (!q || t.title.toLowerCase().includes(q) || (t.fileName ?? '').toLowerCase().includes(q)));
    return extra.length === 0 ? base : [...base, ...extra];
  });

  const narrow = $derived(size.w < NARROW_W);
  const layout = $derived(overviewLayout(size.w, size.h, shown.length));
  const count = $derived(tabs.length);
  const titleText = $derived(count === 1 ? '1 Tab' : `${count} Tabs`);

  /** Once the overview has begun closing or choosing, other clicks are swallowed until App removes it. */
  let gone = $state(false);
  /** The running opening animation of the active card, so that closing can reverse it. */
  let intro: Animation | null = null;
  let closingTimer: ReturnType<typeof setTimeout> | undefined;

  const reduced = () => prefersReducedMotion();
  /** A motion value of app.css (--overview-time and --overview-ease) in ms, with a fallback. */
  function motionMs(name: string, fallback: number): number {
    if (typeof document === 'undefined') return fallback;
    const v = getComputedStyle(document.documentElement).getPropertyValue(name).trim();
    const n = parseFloat(v);
    return Number.isFinite(n) ? (v.endsWith('ms') ? n : n * 1000) : fallback;
  }

  /** The picture box of a card (without the flip padding), in the window. */
  function cardRect(el: Element | null | undefined): DOMRect | null {
    if (!el) return null;
    const flip = el.querySelector<HTMLElement>('.ov-flip');
    if (!flip) return null;
    const r = flip.getBoundingClientRect();
    return new DOMRect(r.left + FLIP_PAD, r.top + FLIP_PAD, r.width - 2 * FLIP_PAD, r.height - 2 * FLIP_PAD);
  }
  const activeCard = () => grid?.querySelector('[data-active="true"]') ?? null;
  /** Where the page will be once the overview is gone. */
  function pageRect(): DOMRect | null {
    if (stage) return new DOMRect(stage.left, stage.top, stage.width, stage.height);
    const el = document.querySelector('[data-active="true"] [data-testid="stage"]');
    return el ? el.getBoundingClientRect() : null;
  }
  const center = (r: DOMRect) => ({ x: r.left + r.width / 2, y: r.top + r.height / 2 });

  function enter(): void {
    const card = activeCard() as HTMLElement | null;
    const page = pageRect();
    intro?.cancel();
    intro = null;
    if (!card || !page || reduced() || typeof card.animate !== 'function') return;
    const from = cardRect(card);
    if (!from || from.width <= 0 || from.height <= 0) return;
    const a = center(from);
    const b = center(page);
    const sx = page.width / from.width;
    const sy = page.height / from.height;
    // The flip box holds the picture, its border and the close button, so all three shrink together
    const target = (card.querySelector<HTMLElement>('.ov-flip') ?? card) as HTMLElement;
    const anim = target.animate(
      [
        { transform: `translate(${b.x - a.x}px, ${b.y - a.y}px) scale(${sx}, ${sy})` },
        { transform: 'none' },
      ],
      { duration: motionMs('--overview-time', 400), easing: 'cubic-bezier(0.25, 0.1, 0.25, 1)', fill: 'both' },
    );
    intro = anim;
    anim.finished.then(() => { if (intro === anim) intro = null; }, () => { if (intro === anim) intro = null; });
  }

  /**
   * Grows the chosen card (or, with no card, the page) back to the place of the
   * page, then tells App; the header and the other cards fade away meanwhile.
   */
  function finish(card: Element | null, after: () => void): void {
    if (gone) return;
    gone = true;
    const page = pageRect();
    const from = cardRect(card);
    if (reduced() || !card || !page || !from || typeof card.animate !== 'function' || from.width <= 0 || from.height <= 0 || page.width <= 0 || page.height <= 0) {
      if (reduced()) { after(); return; }
      // No page to grow into (for example a card that is no longer shown): the overview fades away in the tab time
      const t = motionMs('--tab-time', 200);
      const anim = root?.animate([{ opacity: 1 }, { opacity: 0 }], { duration: t, easing: 'ease', fill: 'both' });
      if (!anim) { after(); return; }
      anim.finished.then(after, after);
      clearTimeout(closingTimer);
      closingTimer = setTimeout(after, t + 90);
      return;
    }
    intro?.cancel();
    intro = null;
    const time = motionMs('--overview-time', 400);
    const a = center(from);
    const b = center(page);
    const sx = page.width / from.width;
    const sy = page.height / from.height;
    const anim = card.animate(
      [
        { transform: 'none' },
        { transform: `translate(${b.x - a.x}px, ${b.y - a.y}px) scale(${sx}, ${sy})` },
      ],
      { duration: time, easing: 'cubic-bezier(0.25, 0.1, 0.25, 1)', fill: 'both' },
    );
    anim.finished.then(after, after);
    // App removes the overview when the page is back in its card: just in case
    clearTimeout(closingTimer);
    closingTimer = setTimeout(after, time + 90);
    const t = motionMs('--tab-time', 200);
    const fadeOpts: KeyframeAnimationOptions = { duration: t, delay: Math.max(0, time - t), easing: 'ease', fill: 'backwards' };
    const fade = (el: Element | null | undefined) => el?.animate([{ opacity: 1 }, { opacity: 0 }], fadeOpts);
    for (const other of grid?.querySelectorAll('.ov-card:not([data-active="true"])') ?? []) fade(other);
    fade(root?.querySelector('.ov-head'));
    fade(root?.querySelector('.ov-new'));
  }

  /** A card is clicked: its note becomes the active one and its card grows to the page. */
  function choose(id: number, card: Element | null, main: HTMLElement | null): void {
    if (gone) return;
    if (id !== activeId) onSelect(id);
    // The focus goes to the page area when the overview is gone
    if (main) returnFocus = main;
    finish(card, onCloseOverview);
  }

  function closeOverview(): void {
    if (gone) return;
    finish(activeCard(), onCloseOverview);
  }

  function newTab(): void {
    if (gone) return;
    gone = true;
    clearTimeout(closingTimer);
    intro?.cancel();
    intro = null;
    if (reduced()) {
      onNewTab();
      onCloseOverview();
      return;
    }
    // The overview fades into the new note, after the note was added so that the page is in place
    const time = motionMs('--overview-time', 400);
    const anim = root?.animate([{ opacity: 1 }, { opacity: 0 }], { duration: time, easing: 'cubic-bezier(0.25, 0.1, 0.25, 1)', fill: 'both' });
    let done = false;
    const after = () => {
      if (done) return;
      done = true;
      onCloseOverview();
    };
    onNewTab();
    if (!anim) { after(); return; }
    anim.finished.then(after, after);
    closingTimer = setTimeout(after, time + 90);
  }


  function closeCard(id: number): void {
    if (gone) return;
    const t = reduced() ? 0 : motionMs('--tab-time', 200);
    const tab = tabs.find((x) => x.id === id);
    if (t > 0 && tab) {
      cardRefs.get(id)?.leave();
      leavingCards = [...leavingCards.filter((x) => x.id !== id), tab];
      clearTimeout(leavingTimers.get(id));
      leavingTimers.set(id, setTimeout(() => {
        leavingCards = leavingCards.filter((x) => x.id !== id);
        leavingTimers.delete(id);
      }, t + 20));
    }
    onClose(id);
  }

  function toggleSearch(): void {
    searching = !searching;
    query = '';
    if (searching) queueMicrotask(() => searchInput?.focus({ preventScroll: true }));
    else queueMicrotask(() => root?.querySelector<HTMLElement>('.ov-search-toggle')?.focus({ preventScroll: true }));
  }

  /** What had the focus when the overview opened; it gets the focus back when the overview goes. */
  let returnFocus: HTMLElement | null = null;

  /** Tab and Shift+Tab keep the focus inside the overview. */
  function focusables(): HTMLElement[] {
    if (!root) return [];
    return [...root.querySelectorAll<HTMLElement>('button:not(:disabled), input:not(:disabled), [href], [tabindex]:not([tabindex="-1"])')].filter(
      (el) => el.offsetParent !== null || el === document.activeElement,
    );
  }
  function onKeyDown(e: KeyboardEvent): void {
    if (e.key === 'Tab' && root) {
      const all = focusables();
      if (all.length === 0) return;
      const first = all[0]!;
      const last = all[all.length - 1]!;
      const active = document.activeElement as HTMLElement | null;
      if (e.shiftKey && (active === first || !root.contains(active))) {
        e.preventDefault();
        last.focus();
      } else if (!e.shiftKey && (active === last || !root.contains(active))) {
        e.preventDefault();
        first.focus();
      }
      return;
    }
    if (e.key === 'Escape') {
      e.preventDefault();
      e.stopPropagation();
      if (searching) {
        toggleSearch();
        return;
      }
      closeOverview();
    }
  }
  /** The focus left the overview (for example by a click on a covered area): it is taken back. */
  function onFocusOut(e: FocusEvent): void {
    if (gone || !root) return;
    const next = e.relatedTarget as Node | null;
    if (next && root.contains(next)) return;
    const target = root.querySelector<HTMLElement>('[data-overview-autofocus]') ?? focusables()[0] ?? root;
    target?.focus({ preventScroll: true });
  }

  // ---- Pictures of the notes ---------------------------------------------------------------------
  //
  // A picture is the page canvas of a note's view at the pixel size of the
  // card at the device resolution (thumbnailSize), cropped by the card from
  // the top left. Hidden views (the notes that are not active) keep their
  // pixels, so every note can be pictured directly: the active note first,
  // right away (it is the card the opening grows out of), the others one per
  // frame so that the opening stays smooth with many notes.

  /** The pictures of the cards of this opening, by note id. */
  let shownThumbs = $state.raw(new Map<number, OverviewThumb>());
  /** Timers of the cards that are being closed (one per note) and the cards themselves, for their closing animations. */
  const leavingTimers = new Map<number, ReturnType<typeof setTimeout>>();
  const cardRefs = new Map<number, { element(): HTMLDivElement | null; leave(): void }>();
  /** The notes waiting for their picture of this opening. */
  let queue: number[] = [];
  let scheduled = false;
  /** The card size the pictures were taken for: a change (the window, a note closed or added) takes them again. */
  let pictureSize = '';
  /** True one frame after the mount: the layout has settled (the first pass may be off by a scrollbar). */
  let settled = false;

  /** Takes the picture of a note at the card's pixel size; false when its view has nothing to show yet. */
  function take(id: number): boolean {
    const tab = tabs.find((t) => t.id === id);
    const editor = tab?.editor ?? null;
    if (!editor) return false;
    const el = document.querySelector<HTMLElement>(`[data-testid="tab-view"][data-tab="${id}"]`);
    if (!el) return false;
    const host = el.querySelector<HTMLElement>('[data-testid="stage"]');
    const w = host?.clientWidth ?? el.clientWidth;
    const h = host?.clientHeight ?? el.clientHeight;
    if (w <= 0 || h <= 0) return false;
    const px = thumbnailSize(layout.cardW, layout.cardH, devicePixelRatio || 1, tabs.length);
    try {
      const canvas = editor.thumbnail(px.w, px.h);
      const next = new Map(shownThumbs);
      next.set(id, { canvas, w, h });
      shownThumbs = next;
      return true;
    } catch {
      // A note that is being closed has nothing to show
      return false;
    }
  }

  function pump(): void {
    scheduled = false;
    if (gone) { queue = []; return; }
    const id = queue.shift();
    if (id !== undefined) take(id);
    if (queue.length > 0) {
      scheduled = true;
      requestAnimationFrame(pump);
    }
  }

  /** Queues the pictures of all notes of the current list, the active note first; the active one is taken at once. */
  function takeAll(): void {
    if (gone) return;
    queue = [activeId, ...tabs.map((t) => t.id).filter((id) => id !== activeId)];
    scheduled = false;
    // The active note right away (the first frame of the opening shows it), the rest over the following frames
    const at = queue.indexOf(activeId);
    if (at !== -1) {
      queue.splice(at, 1);
      take(activeId);
    }
    if (queue.length > 0) {
      scheduled = true;
      requestAnimationFrame(pump);
    }
  }

  // One frame after the mount the layout has settled (the first pass may be off by a scrollbar): picture every note
  let settleFrame = 0;
  $effect(() => {
    if (settled) return;
    settleFrame = requestAnimationFrame(() => {
      settled = true;
      if (gone) return;
      takeAll();
    });
  });

  // The window changed, or a note closed or was added, or the active note changed (a note chosen, a note added):
  // the cards have a new size or the notes moved, so the pictures are taken again (the active one at once).
  const cardSig = $derived(`${layout.cardW}x${layout.cardH}|${tabs.length}|${tabs.map((t) => t.id).join(',')}`);
  $effect(() => {
    const sig = cardSig;
    if (!settled || sig === pictureSize) return;
    pictureSize = sig;
    untrack(takeAll);
  });

  // A note whose editor became ready while the overview is open (it was still opening)
  $effect(() => {
    const ready = tabs.filter((t) => t.editor !== null).map((t) => t.id).join(',');
    if (!settled || !ready) return;
    untrack(() => {
      for (const t of tabs) {
        if (t.editor && !shownThumbs.has(t.id) && !queue.includes(t.id)) queue.push(t.id);
      }
      if (queue.length > 0 && !scheduled) {
        scheduled = true;
        requestAnimationFrame(pump);
      }
    });
  });

  $effect(() => () => {
    cancelAnimationFrame(settleFrame);
    queue = [];
    scheduled = false;
    for (const timer of leavingTimers.values()) clearTimeout(timer);
    leavingTimers.clear();
  });

  // ---- Opening ---------------------------------------------------------------------------------

  onMount(() => {
    const measure = () => (size = { w: innerWidth, h: innerHeight });
    measure();
    window.addEventListener('resize', measure);
    // The header and the cards fade in while the active card grows out of the page
    if (!reduced()) {
      const t = motionMs('--overview-time', 400);
      const ease = 'cubic-bezier(0.25, 0.1, 0.25, 1)';
      root?.querySelector('.ov-head')?.animate([{ opacity: 0 }, { opacity: 1 }], { duration: t, easing: ease, fill: 'backwards' });
      for (const o of grid?.querySelectorAll('.ov-card:not([data-active="true"])') ?? []) {
        o.animate([{ opacity: 0 }, { opacity: 1 }], { duration: t * 0.7, delay: t * 0.15, easing: ease, fill: 'backwards' });
      }
      root?.querySelector('.ov-new')?.animate([{ opacity: 0 }, { opacity: 1 }], { duration: t * 0.7, delay: t * 0.15, easing: ease, fill: 'backwards' });
    }
    // The page is in its card's place in the window from the very first frame
    queueMicrotask(() => enter());
    returnFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const first = grid?.querySelector<HTMLElement>('[data-overview-autofocus]') ?? root;
    first?.focus({ preventScroll: true });
    return () => {
      window.removeEventListener('resize', measure);
      clearTimeout(closingTimer);
      intro?.cancel();
      // The focus comes back to where it was, now that the rest of the window is no longer inert
      queueMicrotask(() => {
        if (returnFocus && returnFocus.isConnected && !returnFocus.closest('[inert]')) returnFocus.focus({ preventScroll: true });
      });
    };
  });

  /** Where the text of the page picture should land after the shrink, so that it stays sharp: the picture box of the card. */
  const headPad = $derived(narrow ? NARROW_PAD_TOP : PAD_TOP);
  const rootStyle = $derived(
    `--card-w:${layout.cardW}px;--card-h:${layout.cardH}px;--cols:${layout.cols};--title-h:${titleHeight(layout.cardW, narrow)}px;` +
      `--pad-top:${headPad}px;--pad-side:${narrow ? NARROW_SIDE : PAD_SIDE}px;--row-gap:${ROW_GAP}px;--col-gap:${COL_GAP}px;--flip-pad:${FLIP_PAD}px;--title-gap:${TITLE_GAP}px;`,
  );
</script>

<div
  class="overview"
  class:closing={gone}
  role="dialog"
  aria-label="Tab Overview"
  aria-modal="true"
  data-testid="overview"
  tabindex="-1"
  bind:this={root}
  onkeydown={onKeyDown}
  onfocusout={onFocusOut}
  style={rootStyle}
>
  <header class="ov-head" data-testid="overview-head">
    <div class="ov-start">
      <button
        class="icon-btn ov-search-toggle"
        class:on={searching}
        type="button"
        aria-label={searching ? 'Close search' : 'Search tabs'}
        title={searching ? 'Close search' : 'Search tabs'}
        aria-pressed={searching}
        data-testid="overview-search-toggle"
        onclick={toggleSearch}
      >
        <Icon name="search" size={18} />
      </button>
    </div>
    <div class="ov-title-area">
      {#if searching}
        <div class="ov-search">
          <input
            class="ov-search-input"
            type="search"
            placeholder="Search tabs"
            aria-label="Search tabs"
            data-testid="overview-search"
            bind:this={searchInput}
            bind:value={query}
          />
        </div>
      {:else}
        <h2 class="ov-count" data-testid="overview-count">{titleText}</h2>
      {/if}
    </div>
    <div class="ov-end">
      <button class="icon-btn ov-close-overview" type="button" aria-label="Close Tab Overview" title="Close Tab Overview" data-testid="overview-close" onclick={closeOverview}>
        <Icon name="close" size={20} />
      </button>
    </div>
  </header>

  <div class="ov-scroll">
    <div class="ov-grid" bind:this={grid} role="list" aria-label="Tabs" class:fill={shown.length <= layout.cols}>
      {#each shown as tab (tab.id)}
        <OverviewCard
          {tab}
          active={tab.id === activeId}
          thumb={shownThumbs.get(tab.id)}
          cardW={layout.cardW}
          cardH={layout.cardH}
          closing={gone}
          onChoose={choose}
          onClose={closeCard}
          init={(c) => {
            cardRefs.set(tab.id, c);
            return () => cardRefs.delete(tab.id);
          }}
        />
      {/each}
      {#if shown.length === 0}
        <p class="ov-empty">No tab matches “{query}”.</p>
      {/if}
    </div>
  </div>

  <button class="ov-new" type="button" aria-label="New Tab" data-testid="overview-new" onclick={newTab}>
    <Icon name="tab-new" size={18} />
    <span>New Tab</span>
  </button>
</div>

<style>
  .overview {
    position: fixed;
    inset: 0;
    z-index: 50;
    display: flex;
    flex-direction: column;
    background: var(--app-bg);
    color: var(--text);
    outline: none;
    overflow: hidden;
    touch-action: manipulation;
  }
  .overview * { touch-action: manipulation; }

  /* The header row, as tall as the window header */
  .ov-head {
    flex: 0 0 var(--header-height, 47px);
    height: var(--header-height, 47px);
    display: grid;
    grid-template-columns: 1fr minmax(0, 1fr) 1fr;
    align-items: center;
    gap: 8px;
    padding: 0 8px;
  }
  .ov-start { justify-self: start; display: flex; }
  .ov-end { justify-self: end; display: flex; }
  .ov-title-area { display: flex; justify-content: center; min-width: 0; width: 100%; max-width: 460px; }
  .ov-count {
    margin: 0;
    font-size: 1.1rem;
    font-weight: 700;
    line-height: 1.2;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .ov-search {
    flex: 1 1 auto;
    display: flex;
    align-items: center;
    min-width: 0;
    min-height: 34px;
    padding: 0 12px;
    border-radius: 999px;
    background: var(--surface);
    box-shadow: 0 0 0 1px var(--border-soft);
  }
  .ov-search-input {
    flex: 1 1 auto;
    min-width: 0;
    min-height: 30px;
    border: 0;
    background: transparent;
    outline: none;
    color: var(--text);
    font: inherit;
    font-size: 0.92rem;
  }

  /* The scrolling area; the grid is centred as a group */
  .ov-scroll {
    flex: 1 1 auto;
    min-height: 0;
    overflow-x: hidden;
    overflow-y: auto;
    overscroll-behavior: contain;
    display: flex;
    flex-direction: column;
    padding: calc(var(--pad-top) + var(--flip-pad)) var(--pad-side) 84px;
  }
  .ov-grid {
    display: grid;
    grid-template-columns: repeat(var(--cols), var(--card-w));
    column-gap: var(--col-gap);
    row-gap: var(--row-gap);
    justify-content: center;
    align-items: start;
    margin: 0 auto;
    width: max-content;
    max-width: 100%;
  }
  /* A grid that fits the window sits in its middle */
  .ov-grid.fill { margin-top: auto; margin-bottom: auto; }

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
  /* The picture of the notes, cropped from the top left, filling the card */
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
  .ov-empty { grid-column: 1 / -1; margin: 24px 0; text-align: center; color: var(--text-dim); }

  /* The floating New Tab button at the bottom centre, above the scrolling grid */
  .ov-new {
    position: absolute;
    left: 50%;
    bottom: 22px;
    transform: translateX(-50%);
    z-index: 5;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    gap: 8px;
    min-width: 139px;
    min-height: 43px;
    padding: 0 18px;
    border: 0;
    border-radius: 999px;
    background: var(--accent);
    color: #fff;
    font-weight: 700;
    font-size: 0.92rem;
    white-space: nowrap;
    cursor: pointer;
    box-shadow: 0 2px 6px rgb(0 0 0 / 22%), 0 1px 2px rgb(0 0 0 / 14%);
    transition: background 120ms ease;
  }
  .ov-new:hover { background: var(--accent-strong); }
  .ov-new:active { filter: brightness(0.9); }
  .ov-new :global(.icon) { flex: 0 0 auto; }

  @media (hover: none) and (pointer: coarse) {
    .ov-close { width: 32px; height: 32px; }
    .ov-new { min-height: 47px; }
  }
  @media (prefers-reduced-motion: reduce) {
    .ov-thumb, .ov-close, .ov-new { transition: none; }
  }
</style>
