<script lang="ts">
  // The overview of open notes, after the desktop's tab overview
  // (AdwTabOverview): a grid of note pictures with the title below each,
  // a close button on hover or touch, a + button for a new note, a search
  // field when there are many notes, and an animation from and to the
  // current note. The pictures are taken by the opening window (App), not
  // here, so they are only made when the overview opens or a note changed.
  import type { TabView } from './types';
  import Icon from './Icon.svelte';
  import { prefersReducedMotion } from './platform';

  interface Props {
    tabs: TabView[];
    activeId: number;
    onSelect: (id: number) => void;
    onClose: (id: number) => void;
    onNewTab: () => void;
    onCloseOverview: () => void;
    /** A small canvas of what each note shows, by note id. */
    thumbs?: Map<number, HTMLCanvasElement>;
    /** The page area of the active note, so the overview grows out of it and shrinks back into it. */
    stage?: DOMRect | null;
  }
  let { tabs, activeId, onSelect, onClose, onNewTab, onCloseOverview, thumbs = new Map(), stage = null }: Props = $props();

  /** More notes than fit in one row: search finds one by title. */
  const MANY = 8;
  let query = $state('');
  const shown = $derived.by(() => {
    const q = query.trim().toLowerCase();
    if (!q) return tabs;
    return tabs.filter((t) => t.title.toLowerCase().includes(q) || (t.fileName ?? '').toLowerCase().includes(q));
  });
  const many = $derived(tabs.length > MANY);

  /** The overview is closing: plays the shrink animation first, then tells App. */
  let closing = $state(false);
  let closingTimer: ReturnType<typeof setTimeout> | undefined;

  function settle(fn: () => void): void {
    if (closing) return;
    if (prefersReducedMotion()) { fn(); return; }
    closing = true;
    closingTimer = setTimeout(() => fn(), 180);
  }
  function choose(id: number): void { settle(() => onSelect(id)); }
  function closeOverview(): void { settle(onCloseOverview); }

  let root = $state<HTMLDivElement | null>(null);

  $effect(() => {
    const el = root;
    if (!el) return;
    const first = el.querySelector<HTMLElement>('[data-overview-autofocus]') ?? el;
    first.focus({ preventScroll: true });
    return () => { if (closingTimer !== undefined) { clearTimeout(closingTimer); closingTimer = undefined; } };
  });

  /** Moves the note's picture into the card, and removes the one before. */
  function showThumb(node: HTMLElement, canvas: HTMLCanvasElement | null | undefined) {
    let current: HTMLCanvasElement | null = null;
    const apply = (next: HTMLCanvasElement | null | undefined) => {
      const c = next ?? null;
      if (c === current) return;
      node.replaceChildren();
      current = c;
      if (c) {
        c.classList.add('ov-thumb-canvas');
        node.append(c);
      }
    };
    apply(canvas);
    return { update: apply };
  }

  function onKeyDown(e: KeyboardEvent): void {
    if (e.key === 'Escape') {
      e.preventDefault();
      e.stopPropagation();
      closeOverview();
    }
  }
</script>

<div
  class="overview"
  class:closing
  role="dialog"
  aria-label="Open notes"
  aria-modal="true"
  data-testid="overview"
  tabindex="-1"
  bind:this={root}
  onkeydown={onKeyDown}
  style={stage ? `--from-x: ${stage.left + stage.width / 2}px; --from-y: ${stage.top + stage.height / 2}px; --from-w: ${stage.width}px; --from-h: ${stage.height}px` : undefined}
>
  <div class="ov-head">
    <h2>Open notes</h2>
    {#if many}
      <div class="ov-search">
        <Icon name="search" size={16} />
        <input
          class="ov-search-input"
          type="search"
          placeholder="Search notes"
          aria-label="Search notes"
          data-testid="overview-search"
          bind:value={query}
        />
      </div>
    {/if}
    <button class="icon-btn ov-new-btn" type="button" aria-label="New note" title="New note" data-testid="overview-new" onclick={() => settle(onNewTab)}>
      <Icon name="plus" size={20} />
    </button>
    <button class="icon-btn" type="button" aria-label="Close overview" title="Close overview" data-testid="overview-close" onclick={closeOverview}>
      <Icon name="close" size={20} />
    </button>
  </div>
  {#if many}
    <p class="ov-hint muted">{shown.length} of {tabs.length} notes</p>
  {/if}
  <div class="ov-grid" role="list" aria-label="Notes">
    {#each shown as tab (tab.id)}
      {@const picture = tab.kind === 'empty' ? undefined : thumbs.get(tab.id)}
      <div class="ov-card" class:active={tab.id === activeId} role="listitem" data-testid="overview-card-{tab.id}" data-active={tab.id === activeId}>
        <button
          class="ov-main"
          type="button"
          aria-label="{tab.title}{tab.dirty ? ', unsaved changes' : ''}"
          aria-current={tab.id === activeId ? 'page' : undefined}
          data-overview-autofocus={tab.id === activeId ? '' : undefined}
          onclick={() => choose(tab.id)}
        >
          <span class="ov-thumb" aria-hidden="true">
            {#if picture}
              <span class="ov-pic" data-testid="overview-thumb-{tab.id}" use:showThumb={picture}></span>
            {:else}
              <Icon name={tab.kind === 'empty' ? 'new' : tab.ref ? 'note' : 'file'} size={40} />
            {/if}
          </span>
        </button>
        <div class="ov-meta">
          <span class="ov-title" data-testid="overview-title-{tab.id}">
            {#if tab.dirty}<span class="ov-dot" title="Unsaved changes" aria-hidden="true"></span>{/if}
            {tab.title}
          </span>
          <span class="ov-sub">{tab.ref ? 'In the notebook' : tab.fileName ?? 'Not saved yet'}</span>
        </div>
        <button class="ov-close" type="button" aria-label="Close {tab.title}" title="Close {tab.title}" data-testid="overview-close-{tab.id}" onclick={() => onClose(tab.id)}>
          <Icon name="close" size={16} />
        </button>
      </div>
    {/each}
    {#if shown.length === 0}
      <p class="ov-empty muted">No note matches “{query}”.</p>
    {/if}
  </div>
</div>

<style>
  .overview {
    position: absolute;
    inset: 0;
    z-index: 35;
    background: var(--app-bg);
    display: flex;
    flex-direction: column;
    animation: overview-in 220ms var(--ease-spring) both;
    transition: opacity 180ms var(--ease), transform 180ms var(--ease);
    outline: none;
  }
  .overview.closing { animation: none; opacity: 0; transform: translateY(12px); }
  /* Opacity and a small slide only: a scaling transform changes the measured
     geometry of the cards while it plays, and a slight rise reads the same. */
  @keyframes overview-in {
    from { opacity: 0; transform: translateY(10px); }
  }
  .ov-head { display: flex; align-items: center; gap: 10px; padding: 12px 16px; }
  .ov-head h2 { margin: 0; font-size: 1.05rem; font-weight: 700; white-space: nowrap; }
  .ov-search {
    flex: 1 1 auto;
    display: flex;
    align-items: center;
    gap: 8px;
    min-width: 0;
    max-width: 420px;
    padding: 0 12px;
    min-height: 36px;
    border-radius: 999px;
    background: var(--surface);
    box-shadow: 0 0 0 1px var(--border-soft);
    color: var(--text-dim);
  }
  .ov-search-input {
    flex: 1 1 auto;
    min-width: 0;
    min-height: 32px;
    border: 0;
    background: transparent;
    outline: none;
    color: var(--text);
    font: inherit;
    font-size: 0.9rem;
  }
  .ov-new-btn { margin-left: auto; }
  .ov-hint { margin: -6px 16px 0; font-size: 0.78rem; }
  .ov-grid {
    flex: 1;
    overflow: auto;
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(190px, 1fr));
    gap: 18px 16px;
    padding: 10px 16px 24px;
    align-content: start;
  }
  .ov-card {
    position: relative;
    display: flex;
    flex-direction: column;
    align-items: stretch;
    gap: 8px;
    border-radius: 14px;
    color: var(--text);
  }
  .ov-card.active .ov-thumb { box-shadow: 0 0 0 2px var(--accent), 0 4px 14px rgb(0 0 0 / 14%); }
  .ov-main {
    display: block;
    padding: 0;
    border: 0;
    border-radius: 12px;
    background: transparent;
    color: inherit;
    font: inherit;
    cursor: pointer;
    text-align: center;
  }
  /* The picture is the AdwTabPage thumbnail: a rounded card with a soft shadow. */
  .ov-thumb {
    position: relative;
    display: flex;
    align-items: center;
    justify-content: center;
    width: 100%;
    aspect-ratio: 4 / 3;
    border-radius: 12px;
    background: var(--surface);
    box-shadow: 0 0 0 1px var(--border-soft), 0 2px 8px rgb(0 0 0 / 10%);
    color: var(--text-dim);
    overflow: hidden;
    transition: box-shadow 120ms ease;
  }
  .ov-main:hover .ov-thumb { box-shadow: 0 0 0 1px var(--border), 0 4px 12px rgb(0 0 0 / 16%); }
  .ov-pic { display: inline-flex; align-items: center; justify-content: center; width: 100%; height: 100%; padding: 6px; }
  .ov-pic :global(.ov-thumb-canvas) { display: block; max-width: 100%; max-height: 100%; width: auto; height: auto; object-fit: contain; border-radius: 4px; box-shadow: 0 1px 4px rgb(0 0 0 / 20%); background: #fff; }
  .ov-meta { display: flex; flex-direction: column; align-items: center; gap: 2px; min-width: 0; padding: 2px 4px 0; }
  .ov-title {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    gap: 6px;
    max-width: 100%;
    font-weight: 600;
    font-size: 0.88rem;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .ov-sub { font-size: 0.74rem; color: var(--text-dim); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 100%; }
  .ov-dot { flex: 0 0 auto; width: 8px; height: 8px; border-radius: 50%; background: var(--accent-strong); }
  .ov-close {
    position: absolute;
    top: 6px;
    right: 6px;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 28px;
    height: 28px;
    padding: 0;
    border: 0;
    border-radius: 50%;
    background: var(--surface);
    color: var(--text);
    box-shadow: var(--shadow-1);
    cursor: pointer;
    opacity: 0;
    transition: opacity 120ms ease, background 120ms ease;
  }
  .ov-close:hover { background: var(--hover); }
  /* On hover the close button appears. Keyboard focus must not pin it open:
     the active card's main button is focused when the overview opens, and the
     button would then never hide. A focused .ov-close itself stays visible. */
  .ov-card:hover .ov-close, .ov-close:focus-visible { opacity: 1; }
  .ov-empty { grid-column: 1 / -1; margin: 24px 0; text-align: center; }
  @media (hover: none) and (pointer: coarse) {
    .ov-close { opacity: 1; width: 36px; height: 36px; }
    .ov-main { min-height: 44px; }
  }
  @media (prefers-reduced-motion: reduce) {
    .overview, .overview.closing { animation: none; transition: none; }
  }
</style>
