<script lang="ts">
  // The row of open tabs under the header, as on desktop Rnote, with a
  // per-tab menu (Move Left, Move Right, Close) and drag reorder. Hidden when
  // only one empty tab is open.
  //
  // A mouse or pen pointer drags a tab right away. On touch a long press
  // starts the drag, so a quick swipe still scrolls the tab bar. A tap (no
  // movement) selects the tab as before, and the menu entries stay for
  // keyboard users.
  import type { TabView } from './types';
  import Icon from './Icon.svelte';

  interface Props {
    tabs: TabView[];
    activeId: number;
    onSelect: (id: number) => void;
    onClose: (id: number) => void;
    onMenu: (id: number, anchor: HTMLElement) => void;
    onNewTab: () => void;
    /** The tab was dragged to another place; `toIndex` is its new index. */
    onDragMove?: (id: number, toIndex: number) => void;
  }

  let { tabs, activeId, onSelect, onClose, onMenu, onNewTab, onDragMove }: Props = $props();

  /** How far the pointer moves before a mouse or pen drag starts. */
  const DRAG_START_PX = 6;
  /** How long a finger rests on a tab before dragging starts; a quicker move scrolls the bar. */
  const TOUCH_HOLD_MS = 380;

  let bar = $state<HTMLDivElement | null>(null);
  let dragId = $state<number | null>(null);
  /** The index among the tabs where the dragged tab will land (its final index). */
  let dropIndex = $state<number | null>(null);
  /** Pixels from the left edge of the bar where the insertion mark is drawn. */
  let markX = $state<number | null>(null);
  /** True while a drag is in progress. */
  let dragging = $state(false);
  /** True once the pointer moved far enough to count as a drag, not a tap. */
  let dragMoved = false;
  /** Set at the end of a drag so the click that follows does not select the tab. */
  let suppressClick = false;

  interface Pending {
    id: number;
    pointerId: number;
    pointerType: string;
    startX: number;
    startY: number;
    timer: ReturnType<typeof setTimeout> | null;
    /** Mouse and pen are active at once; a finger becomes active after the hold. */
    active: boolean;
  }
  let pending: Pending | null = null;

  /** Tab elements in order. */
  function tabElements(): HTMLElement[] {
    return bar ? Array.from(bar.querySelectorAll<HTMLElement>('.tab')) : [];
  }

  /** The index a pointer at `clientX` over the tab strip wants, counting the dragged tab in its old place. */
  function indexAt(clientX: number, excludeId: number): number {
    const remaining = tabElements().filter((el) => Number(el.dataset['tabId']) !== excludeId);
    let index = 0;
    for (const el of remaining) {
      const r = el.getBoundingClientRect();
      if (clientX > r.left + r.width / 2) index += 1;
      else break;
    }
    // `index` is a place among the other tabs, which is also the final index of the dragged tab.
    return index;
  }

  /** The x where the insertion mark is drawn: the left edge of the tab at `index`, or the right edge of the last. */
  function markFor(index: number, excludeId: number): number {
    if (!bar) return 0;
    const els = tabElements().filter((el) => Number(el.dataset['tabId']) !== excludeId);
    const barRect = bar.getBoundingClientRect();
    if (index >= els.length) {
      const last = els[els.length - 1];
      if (!last) return 0;
      return last.getBoundingClientRect().right - barRect.left + bar.scrollLeft + 1;
    }
    return els[index]!.getBoundingClientRect().left - barRect.left + bar.scrollLeft - 1;
  }

  function listen(on: boolean): void {
    const fn = on ? window.addEventListener : window.removeEventListener;
    fn('pointermove', onPointerMove as EventListener, { passive: false } as AddEventListenerOptions);
    fn('pointerup', onPointerUp as EventListener);
    fn('pointercancel', onPointerCancel as EventListener);
  }

  function beginDrag(): void {
    if (!pending) return;
    pending.active = true;
    dragMoved = false;
    dragId = pending.id;
    const index = indexAt(pending.startX, pending.id);
    dropIndex = index;
    markX = markFor(index, pending.id);
    dragging = true;
  }

  function clearPending(): void {
    if (pending && pending.timer !== null) clearTimeout(pending.timer);
    pending = null;
    listen(false);
  }

  function endDrag(commit: boolean): void {
    const id = dragId;
    const to = dropIndex;
    const moved = dragMoved;
    const from = tabs.findIndex((t) => t.id === id);
    dragId = null;
    dropIndex = null;
    markX = null;
    dragging = false;
    dragMoved = false;
    clearPending();
    if (moved) suppressClick = true;
    if (!commit || !moved || id === null || to === null || from < 0) return;
    if (to !== from) onDragMove?.(id, to);
  }

  function onPointerDown(e: PointerEvent, id: number): void {
    if (e.pointerType === 'mouse' && e.button !== 0) return;
    // The close and menu buttons keep their own clicks.
    if ((e.target as HTMLElement | null)?.closest('.tab-close, .tab-more')) return;
    clearPending();
    dragId = null;
    dropIndex = null;
    markX = null;
    dragging = false;
    dragMoved = false;
    suppressClick = false;
    const touch = e.pointerType === 'touch';
    pending = {
      id, pointerId: e.pointerId, pointerType: e.pointerType,
      startX: e.clientX, startY: e.clientY,
      timer: touch ? setTimeout(() => { if (pending && !pending.active) beginDrag(); }, TOUCH_HOLD_MS) : null,
      active: !touch,
    };
    try { (e.target as HTMLElement | null)?.closest('.tab-btn')?.setPointerCapture(e.pointerId); } catch { /* not always */ }
    listen(true);
  }

  function onPointerMove(e: PointerEvent): void {
    if (!pending || e.pointerId !== pending.pointerId) return;
    const dx = e.clientX - pending.startX;
    const dy = e.clientY - pending.startY;
    if (!pending.active) {
      // A finger that moves before the hold time is scrolling the bar.
      if (Math.hypot(dx, dy) > DRAG_START_PX) clearPending();
      return;
    }
    if (!dragging) {
      if (Math.hypot(dx, dy) < DRAG_START_PX) return;
      beginDrag();
    }
    if (pending.pointerType === 'touch') e.preventDefault();
    dragMoved = true;
    const index = indexAt(e.clientX, pending.id);
    dropIndex = index;
    markX = markFor(index, pending.id);
  }

  function onPointerUp(e: PointerEvent): void {
    if (!pending || e.pointerId !== pending.pointerId) return;
    endDrag(pending.active && dragMoved && dragId !== null);
  }

  function onPointerCancel(e: PointerEvent): void {
    if (!pending || e.pointerId !== pending.pointerId) return;
    endDrag(false);
  }

  // While a touch drag is running the browser must not scroll the tab bar.
  $effect(() => {
    const node = bar;
    if (!node) return;
    const blockScroll = (e: TouchEvent) => { if (dragging) e.preventDefault(); };
    node.addEventListener('touchmove', blockScroll, { passive: false });
    return () => node.removeEventListener('touchmove', blockScroll);
  });

  function selectTab(id: number): void {
    // A drag ends with a click on the tab it started on; that must not select it.
    if (suppressClick) { suppressClick = false; return; }
    onSelect(id);
  }

  $effect(() => {
    // A tab that was closed or removed while dragging ends the drag.
    if (dragId !== null && !tabs.some((t) => t.id === dragId)) endDrag(false);
  });
</script>

{#if tabs.length > 1}
  <div class="tabbar chrome" class:dragging={dragging} bind:this={bar} role="tablist" aria-label="Open notes" data-testid="tabbar">
    {#each tabs as tab (tab.id)}
      <div class="tab" class:active={tab.id === activeId} class:drag-source={dragId === tab.id} role="presentation" data-tab-id={tab.id}>
        <button
          class="tab-btn"
          type="button"
          role="tab"
          aria-selected={tab.id === activeId}
          title={tab.title}
          data-testid="tab-{tab.id}"
          onpointerdown={(e) => onPointerDown(e, tab.id)}
          onclick={() => selectTab(tab.id)}
        >
          {#if tab.dirty}<span class="tab-dot" aria-label="Unsaved changes"></span>{/if}
          <span class="tab-title">{tab.title}</span>
        </button>
        <button
          class="tab-close"
          type="button"
          aria-label="Close {tab.title}"
          title="Close ({tab.id === activeId ? 'Ctrl+W' : ''})"
          data-testid="tab-close-{tab.id}"
          onclick={(e) => { e.stopPropagation(); onClose(tab.id); }}
        >
          <Icon name="close" size={14} />
        </button>
        <button
          class="tab-more"
          type="button"
          aria-label="Tab menu for {tab.title}"
          aria-haspopup="menu"
          data-testid="tab-menu-{tab.id}"
          onclick={(e) => onMenu(tab.id, e.currentTarget as HTMLElement)}
        >
          <Icon name="dots" size={14} />
        </button>
      </div>
    {/each}
    <button class="tab-add" type="button" aria-label="New tab" title="New tab" data-testid="tab-add" onclick={onNewTab}>
      <Icon name="plus" size={16} />
    </button>
    {#if dragging && markX !== null}
      <div class="tab-mark" aria-hidden="true" data-testid="tab-drop-mark" style="left: {markX}px"></div>
    {/if}
  </div>
{/if}

<style>
  .tabbar {
    position: relative;
    display: flex;
    align-items: stretch;
    gap: 2px;
    height: 40px;
    padding: 4px 8px 0;
    background: var(--header-bg);
    border-bottom: 1px solid var(--border-soft);
    overflow-x: auto;
    scrollbar-width: thin;
    flex: 0 0 auto;
  }
  .tab {
    display: flex;
    align-items: center;
    /* A tab keeps enough room for its title and close button; many tabs make
       the bar scroll sideways, as the desktop's tab view does. */
    flex: 0 0 auto;
    min-width: 104px;
    max-width: 240px;
    border-radius: 10px 10px 0 0;
    background: transparent;
  }
  .tab.active { background: var(--surface); box-shadow: 0 -1px 0 var(--border-soft), 1px 0 0 var(--border-soft), -1px 0 0 var(--border-soft); }
  .tab.drag-source { opacity: 0.45; }
  .tabbar.dragging { cursor: grabbing; }
  .tabbar.dragging .tab-btn { cursor: grabbing; }
  .tab-btn {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    min-width: 0;
    height: 36px;
    padding: 0 4px 0 12px;
    border: 0;
    background: transparent;
    color: var(--text-dim);
    font: inherit;
    font-size: 0.84rem;
    cursor: pointer;
    touch-action: pan-x;
  }
  .tab.active .tab-btn { color: var(--text); font-weight: 600; }
  .tab-title { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .tab-dot { width: 7px; height: 7px; border-radius: 50%; background: var(--accent-strong); flex: 0 0 auto; }
  .tab-close, .tab-more {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 28px;
    height: 28px;
    min-width: 28px;
    padding: 0;
    border: 0;
    border-radius: 50%;
    background: transparent;
    color: var(--text-dim);
    cursor: pointer;
    flex: 0 0 auto;
  }
  .tab-close:hover, .tab-more:hover { background: var(--hover); color: var(--text); }
  .tab-add {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 32px;
    height: 32px;
    margin-top: 3px;
    border: 0;
    border-radius: 8px;
    background: transparent;
    color: var(--text-dim);
    cursor: pointer;
  }
  /* The insertion mark: a thin accent bar in the gap where the tab would land. */
  .tab-mark {
    position: absolute;
    top: 4px;
    bottom: 1px;
    width: 3px;
    margin-left: -1px;
    border-radius: 2px;
    background: var(--accent);
    pointer-events: none;
    z-index: 2;
  }
  .tab-add:hover { background: var(--hover); color: var(--text); }
  @media (max-width: 560px) {
    .tab { max-width: 170px; }
    .tab-more { display: none; }
  }
</style>
