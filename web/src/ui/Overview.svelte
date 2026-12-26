<script lang="ts">
  // All open notes as pictures, like AdwTabOverview on desktop. The page shrinks from its place in
  // the window into its card, and the chosen card grows back to it. The window below stays as it is.
  import { onMount, tick, untrack } from 'svelte';
  import { flip } from 'svelte/animate';
  import { scale } from 'svelte/transition';
  import type { TabView } from './types';
  import Icon from './Icon.svelte';
  import { duration, OVERVIEW_MS, TAB_EASE, TAB_MS, tabEase } from './motion';
  import { BOTTOM, GAP, overviewLayout, PAD_TOP } from './overview-layout';

  interface Props {
    tabs: TabView[];
    activeId: number;
    onSelect: (id: number) => void;
    onClose: (id: number) => void;
    onNewTab: () => void;
    /** The overview starts to close, or opens again before it was gone. */
    onLeaving: (leaving: boolean) => void;
    onGone: () => void;
  }
  let { tabs, activeId, onSelect, onClose, onNewTab, onLeaving, onGone }: Props = $props();

  const RADIUS = 11;
  /** All pictures together have at most this many pixels, which is 32 MB. */
  const MAX_PIXELS = 8_000_000;

  let root: HTMLDivElement;
  let body: HTMLDivElement;
  let field = $state<HTMLInputElement | null>(null);

  /** The page area of the notes. It is the same for all of them. */
  const pageBox = () => document.querySelector('.editor-view[data-active="true"] [data-testid="stage"]')?.getBoundingClientRect() ?? null;
  const measure = () => {
    const page = pageBox();
    return { w: innerWidth, h: innerHeight, pageW: page?.width || innerWidth, pageH: page?.height || innerHeight };
  };
  let size = $state.raw(measure());

  let searching = $state(false);
  let query = $state('');
  const shown = $derived.by(() => {
    const q = query.trim().toLowerCase();
    return q ? tabs.filter((t) => t.title.toLowerCase().includes(q)) : tabs;
  });
  const layout = $derived(overviewLayout(size.w, size.h, size.pageW / size.pageH, shown.length));

  // Pictures

  let pictures = $state.raw(new Map<number, HTMLCanvasElement>());
  let queue: number[] = [];
  let frame = 0;

  function take(id: number): void {
    const editor = tabs.find((t) => t.id === id)?.editor;
    if (!editor) return;
    const { pageW, pageH } = size;
    const cover = Math.max(layout.cardW / pageW, layout.cardH / pageH) * devicePixelRatio;
    const limit = Math.sqrt(MAX_PIXELS / tabs.length / (pageW * pageH));
    const factor = Math.min(cover, limit);
    pictures = new Map(pictures).set(id, editor.thumbnail(pageW * factor, pageH * factor));
  }
  /** One picture per frame, so that nothing stutters. */
  function takeNext(): void {
    const id = queue.shift();
    if (id !== undefined) take(id);
    frame = queue.length > 0 ? requestAnimationFrame(takeNext) : 0;
  }
  let takenFor = '';
  $effect(() => {
    const now = `${layout.cardW},${layout.cardH},${size.pageW},${size.pageH}`;
    const ready = tabs.filter((t) => t.editor).map((t) => t.id);
    return untrack(() => {
      const again = now !== takenFor;
      const first = takenFor === '';
      takenFor = now;
      queue = ready.filter((id) => again || !pictures.has(id));
      if (first && queue.includes(activeId)) {
        take(activeId);
        queue = queue.filter((id) => id !== activeId);
      }
      // Not while the cards are moving to their new places
      const timer = setTimeout(() => { if (!frame) frame = requestAnimationFrame(takeNext); }, first ? 0 : TAB_MS + 50);
      return () => clearTimeout(timer);
    });
  });
  function picture(node: HTMLElement, canvas: HTMLCanvasElement | undefined) {
    const update = (next: HTMLCanvasElement | undefined) => node.replaceChildren(...(next ? [next] : []));
    update(canvas);
    return { update };
  }

  // Zoom between the page and a card

  let zoom: HTMLCanvasElement | null = null;
  let zoomId = $state(0);
  let leaving = $state(false);
  let gone = false;

  function endZoom(): void {
    zoom?.remove();
    zoom = null;
    zoomId = 0;
  }

  /** Turns around where it is if it is already moving. */
  function fly(id: number, toPage: boolean, done: () => void): void {
    const time = duration(OVERVIEW_MS);
    if (time === 0) {
      endZoom();
      done();
      return;
    }
    const timing: KeyframeAnimationOptions = { duration: time, easing: TAB_EASE, fill: 'both' };
    let from: Keyframe | null = null;
    let opacity = toPage ? '1' : '0';
    if (zoom && zoomId === id) {
      const now = getComputedStyle(zoom);
      from = { transform: now.transform, clipPath: now.clipPath };
      opacity = now.opacity;
      for (const running of zoom.getAnimations()) running.cancel();
    } else endZoom();

    const page = pageBox();
    const card = root.querySelector(`[data-testid="overview-thumb-${id}"]`)?.getBoundingClientRect();
    const editor = tabs.find((t) => t.id === id)?.editor;
    if (page && page.width > 0 && page.height > 0 && card && editor) {
      if (!zoom) {
        zoom = editor.thumbnail(page.width * devicePixelRatio, page.height * devicePixelRatio);
        zoom.className = 'ov-zoom';
        zoom.style.width = `${page.width}px`;
        zoom.style.height = `${page.height}px`;
        root.append(zoom);
        zoomId = id;
      }
      const s = Math.max(card.width / page.width, card.height / page.height);
      const atPage = { transform: `translate(${page.left}px, ${page.top}px) scale(1)`, clipPath: 'inset(0px 0px 0px 0px round 0px)' };
      const atCard = {
        transform: `translate(${card.left}px, ${card.top}px) scale(${s})`,
        clipPath: `inset(0px ${page.width - card.width / s}px ${page.height - card.height / s}px 0px round ${RADIUS / s}px)`,
      };
      zoom.animate([from ?? (toPage ? atCard : atPage), toPage ? atPage : atCard], timing);
      // The picture has no tool bars, so they would be gone or back in a single frame
      zoom.animate([{ opacity }, { opacity: toPage ? 0 : 1 }], { duration: time / 4, delay: toPage ? (time * 3) / 4 : 0, fill: 'both' });
    }
    fade(toPage, timing, done);
  }

  function fade(out: boolean, timing: KeyframeAnimationOptions, done: () => void): void {
    const running = body.getAnimations();
    const opacity = running.length > 0 ? getComputedStyle(body).opacity : out ? 1 : 0;
    for (const animation of running) animation.cancel();
    const animation = body.animate([{ opacity }, { opacity: out ? 0 : 1 }], timing);
    animation.finished.then(
      () => {
        if (gone) return;
        if (!out) animation.cancel();
        done();
      },
      () => undefined,
    );
  }

  function setLeaving(next: boolean): void {
    leaving = next;
    onLeaving(next);
  }
  function open(): void {
    root.querySelector(`[data-testid="overview-card-${activeId}"]`)?.scrollIntoView({ block: 'nearest' });
    fly(activeId, false, endZoom);
  }
  function close(): void {
    if (leaving) return;
    setLeaving(true);
    fly(activeId, true, onGone);
  }
  async function choose(id: number): Promise<void> {
    if (leaving) return;
    setLeaving(true);
    if (id !== activeId) onSelect(id);
    await tick();
    fly(id, true, onGone);
  }
  function newTab(): void {
    if (leaving) return;
    setLeaving(true);
    onNewTab();
    endZoom();
    const time = duration(TAB_MS);
    if (time === 0) onGone();
    else fade(true, { duration: time, easing: TAB_EASE, fill: 'both' }, onGone);
  }
  function closeCard(id: number): void {
    // Its button is about to go, and the keyboard would be lost with it
    root.focus({ preventScroll: true });
    onClose(id);
  }

  async function setSearch(on: boolean): Promise<void> {
    searching = on;
    query = '';
    await tick();
    (on ? field : root)?.focus({ preventScroll: true });
  }

  export function toggle(): void {
    if (leaving) {
      setLeaving(false);
      open();
    } else close();
  }
  export function escape(): void {
    if (searching) void setSearch(false);
    else close();
  }

  function onKeyDown(e: KeyboardEvent): void {
    if (e.key === 'Escape') {
      e.preventDefault();
      e.stopPropagation();
      escape();
    } else if (e.key === 'Tab') {
      const all = [...root.querySelectorAll<HTMLElement>('button, input')];
      const at = document.activeElement;
      const end = e.shiftKey ? at === root || at === all[0] : at === all.at(-1);
      if (!end) return;
      e.preventDefault();
      (e.shiftKey ? all.at(-1) : all[0])?.focus();
    }
  }

  onMount(() => {
    const before = document.activeElement;
    root.focus({ preventScroll: true });
    open();
    let resized = 0;
    const onResize = () => {
      cancelAnimationFrame(resized);
      resized = requestAnimationFrame(() => (size = measure()));
    };
    addEventListener('resize', onResize);
    return () => {
      gone = true;
      removeEventListener('resize', onResize);
      cancelAnimationFrame(resized);
      cancelAnimationFrame(frame);
      const lost = document.activeElement === document.body || root.contains(document.activeElement);
      if (lost && before instanceof HTMLElement) {
        queueMicrotask(() => { if (before.isConnected && !before.closest('[inert]')) before.focus({ preventScroll: true }); });
      }
    };
  });
</script>

<!-- svelte-ignore a11y_no_noninteractive_element_interactions -->
<div
  class={['overview', { leaving }]}
  role="dialog"
  aria-label="Tab Overview"
  aria-modal="true"
  data-testid="overview"
  tabindex="-1"
  bind:this={root}
  onkeydown={onKeyDown}
  style="--card-w: {layout.cardW}px; --card-h: {layout.cardH}px; --radius: {RADIUS}px"
>
  <div class="ov-body" bind:this={body}>
    <header class="ov-head">
      <button
        class={['icon-btn', { on: searching }]}
        type="button"
        aria-label="Search tabs"
        title="Search tabs"
        aria-pressed={searching}
        data-testid="overview-search-toggle"
        onclick={() => void setSearch(!searching)}
      ><Icon name="search" size={18} /></button>
      {#if searching}
        <input class="input ov-search" type="search" placeholder="Search tabs" aria-label="Search tabs" data-testid="overview-search" bind:this={field} bind:value={query} />
      {:else}
        <h2 data-testid="overview-count">{tabs.length === 1 ? '1 Tab' : `${tabs.length} Tabs`}</h2>
      {/if}
      <button class="icon-btn" type="button" aria-label="Close Tab Overview" title="Close Tab Overview" data-testid="overview-close" onclick={close}><Icon name="close" size={18} /></button>
    </header>

    <div class="ov-scroll" style="padding: {PAD_TOP}px 0 {BOTTOM}px">
      <div class="ov-grid" role="list" aria-label="Tabs" style="gap: {GAP}px; grid-template-columns: repeat({layout.cols}, var(--card-w))">
        {#each shown as tab (tab.id)}
          <div
            class={['ov-card', { zooming: tab.id === zoomId }]}
            role="listitem"
            data-testid="overview-card-{tab.id}"
            data-active={tab.id === activeId}
            animate:flip={{ duration: duration(TAB_MS), easing: tabEase }}
            out:scale={{ duration: duration(TAB_MS), easing: tabEase, start: 0.6 }}
          >
            <button
              class="ov-main"
              type="button"
              aria-label={tab.title + (tab.dirty ? ', unsaved changes' : '')}
              aria-current={tab.id === activeId ? 'page' : undefined}
              onclick={() => void choose(tab.id)}
            >
              <span class="ov-thumb" data-testid="overview-thumb-{tab.id}" use:picture={pictures.get(tab.id)}></span>
              <span class="ov-title" data-testid="overview-title-{tab.id}" title={tab.title}>
                {#if tab.dirty}<span class="ov-dot" title="Unsaved changes"></span>{/if}
                <span class="ov-name">{tab.title}</span>
              </span>
            </button>
            <button class="ov-close" type="button" aria-label="Close {tab.title}" title="Close" data-testid="overview-close-{tab.id}" onclick={() => closeCard(tab.id)}><Icon name="close" size={14} /></button>
          </div>
        {/each}
      </div>
      {#if shown.length === 0}<p class="ov-empty">No tabs found.</p>{/if}
    </div>

    <button class="ov-new" type="button" data-testid="overview-new" onclick={newTab}><Icon name="tab-new" size={18} /> New Tab</button>
  </div>
</div>

<style>
  .overview { position: fixed; inset: 0; z-index: 50; overflow: hidden; outline: none; }
  /* The page below can be used at once */
  .overview.leaving { pointer-events: none; }
  .overview :global(.ov-zoom) {
    position: absolute; top: 0; left: 0; transform-origin: 0 0; will-change: transform; pointer-events: none;
  }
  .ov-body { position: absolute; inset: 0; display: flex; flex-direction: column; background: var(--app-bg); color: var(--text); }

  .ov-head {
    flex: 0 0 var(--header-height); display: grid; grid-template-columns: 1fr minmax(0, 420px) 1fr; align-items: center; gap: 8px; padding: 0 8px;
  }
  .ov-head > :first-child { justify-self: start; }
  .ov-head > :last-child { justify-self: end; }
  .ov-head h2 { margin: 0; font-size: 1rem; font-weight: 700; text-align: center; }
  .ov-search { width: 100%; min-width: 0; }

  .ov-scroll { flex: 1 1 auto; min-height: 0; overflow: hidden auto; overscroll-behavior: contain; }
  .ov-grid { position: relative; display: grid; justify-content: center; }
  .ov-empty { margin: 40px 0; text-align: center; color: var(--text-dim); }

  .ov-card { position: relative; width: var(--card-w); }
  .ov-main {
    display: block; width: 100%; padding: 0; border: 0; border-radius: var(--radius); background: none; color: inherit; font: inherit; cursor: pointer;
  }
  .ov-thumb {
    display: block; height: var(--card-h); overflow: hidden; border-radius: var(--radius); background: var(--desk);
    box-shadow: 0 0 0 1px var(--border), var(--shadow-1); transition: box-shadow var(--normal) var(--ease);
  }
  .ov-thumb :global(canvas) { display: block; width: 100%; height: 100%; object-fit: cover; object-position: 0 0; }
  .ov-card[data-active='true'] .ov-thumb { box-shadow: 0 0 0 2px var(--accent), var(--shadow-1); }
  .ov-main:hover .ov-thumb { box-shadow: 0 0 0 2px var(--accent-line), var(--shadow-1); }
  /* Its picture is on the way */
  .ov-card.zooming .ov-thumb :global(canvas) { visibility: hidden; }
  .ov-card.zooming .ov-close { opacity: 0; }

  .ov-title { display: flex; align-items: center; justify-content: center; gap: 6px; height: 28px; padding: 0 4px; font-size: 0.92rem; }
  .ov-name { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .ov-dot { flex: 0 0 auto; width: 8px; height: 8px; border-radius: 50%; background: var(--accent-strong); }

  .ov-close {
    position: absolute; top: 6px; right: 6px; display: grid; place-items: center; width: 24px; height: 24px; padding: 0; border: 0; border-radius: 50%;
    background: rgb(40 40 44 / 85%); color: #ffffff; cursor: pointer; transition: background var(--normal) var(--ease), opacity var(--fast) var(--ease);
  }
  .ov-close:hover { background: rgb(80 80 86 / 95%); }
  .ov-close:focus-visible { outline: 2px solid var(--accent-line); outline-offset: 1px; }

  .ov-new {
    position: absolute; left: 50%; bottom: 18px; transform: translateX(-50%); display: flex; align-items: center; justify-content: center; gap: 6px;
    min-width: 139px; height: 43px; padding: 0 18px; border: 0; border-radius: 22px; background: var(--accent); color: #ffffff;
    font: inherit; font-size: 0.94rem; font-weight: 700; cursor: pointer; box-shadow: var(--shadow-1); transition: filter var(--normal) var(--ease);
  }
  .ov-new:hover { filter: brightness(1.1); }
  .ov-new:active { filter: brightness(0.9); }

  @media (hover: none) and (pointer: coarse) {
    .ov-close { width: 34px; height: 34px; }
  }
</style>
