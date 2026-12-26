<script lang="ts">
  // The row of open tabs under the header, as on desktop Rnote, with a
  // per-tab menu (Move Left, Move Right, Close) and drag reorder. Hidden when
  // only one empty tab is open.
  //
  // A mouse or pen pointer drags a tab right away. On touch a long press
  // starts the drag, so a quick swipe still scrolls the tab bar. A tap (no
  // movement) selects the tab as before, and the menu entries stay for
  // keyboard users.
  import { tick, untrack } from 'svelte';
  import type { TabView } from './types';
  import { duration, TAB_EASE, TAB_MOVE_MS, TAB_MS, tabEase } from './motion';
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
  /** How far the dragged tab is from its place. */
  let dragX = $state(0);
  let dragWidth = $state(0);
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

  /** The place a pointer at `clientX` wants among the other tabs, which is also the final index of the dragged one. */
  function indexAt(clientX: number, excludeId: number): number {
    if (!bar) return 0;
    // Where the tabs belong, because they are moving to make room
    const x = clientX - bar.getBoundingClientRect().left + bar.scrollLeft;
    const others = tabElements().filter((el) => Number(el.dataset['tabId']) !== excludeId);
    const index = others.findIndex((el) => x <= el.offsetLeft + el.offsetWidth / 2);
    return index < 0 ? others.length : index;
  }

  /** The dragged tab follows the pointer, and the others make room for it. */
  function shift(id: number, index: number): number {
    if (!dragging || dragId === null || dropIndex === null) return 0;
    if (id === dragId) return dragX;
    const from = tabs.findIndex((t) => t.id === dragId);
    if (index > from && index <= dropIndex) return -dragWidth;
    if (index < from && index >= dropIndex) return dragWidth;
    return 0;
  }

  /** Lets the tabs glide from where they are now to their next places. */
  let settling = false;
  function settle(): void {
    const time = duration(TAB_MOVE_MS);
    if (settling || time === 0) return;
    settling = true;
    const before = new Map(tabElements().map((el) => [el, el.getBoundingClientRect().left]));
    void tick().then(() => {
      settling = false;
      for (const [el, left] of before) {
        if (!el.isConnected) continue;
        const x = left - el.getBoundingClientRect().left;
        if (Math.abs(x) >= 1) el.animate([{ transform: `translateX(${x}px)` }, { transform: 'none' }], { duration: time, easing: TAB_EASE });
      }
    });
  }

  let order: number[] = [];
  $effect.pre(() => {
    const ids = tabs.map((t) => t.id);
    untrack(() => {
      const moved = ids.length === order.length && ids.some((id, i) => id !== order[i]) && order.every((id) => ids.includes(id));
      order = ids;
      if (moved) settle();
    });
  });

  /** The bar opens when there is a second tab. */
  const reveal = (_: Element) => ({
    duration: duration(TAB_MS),
    easing: tabEase,
    css: (t: number) => `height: ${t * 40}px; padding-block: ${t * 3}px; opacity: ${t}`,
  });
  /** A tab grows out of nothing, and the others make room. */
  const grow = (_: Element) => ({
    duration: duration(TAB_MS),
    easing: tabEase,
    css: (t: number) => `flex: ${t} 0 ${t * 104}px; min-width: 0; overflow: hidden; opacity: ${t}`,
  });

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
    dropIndex = indexAt(pending.startX, pending.id);
    dragX = 0;
    dragWidth = (tabElements().find((el) => Number(el.dataset['tabId']) === dragId)?.offsetWidth ?? 0) + 2;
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
    if (moved) settle();
    dragId = null;
    dropIndex = null;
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
    dragX = dx;
    dropIndex = indexAt(e.clientX, pending.id);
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
  <div class="tabbar chrome" class:dragging={dragging} bind:this={bar} role="tablist" aria-label="Open notes" data-testid="tabbar" transition:reveal>
    {#each tabs as tab, index (tab.id)}
      {@const x = shift(tab.id, index)}
      <div class="tab" class:active={tab.id === activeId} class:drag-source={dragId === tab.id} role="presentation" data-tab-id={tab.id} style:transform={x === 0 ? undefined : `translateX(${x}px)`} transition:grow>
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
  </div>
{/if}

<style>
  .tabbar {
    position: relative;
    display: flex;
    align-items: stretch;
    gap: 2px;
    height: 40px;
    padding: 3px 6px;
    background: var(--header-bg);
    border-bottom: 1px solid var(--border-soft);
    overflow: auto hidden;
    scrollbar-width: thin;
    flex: 0 0 auto;
  }
  .tab {
    display: flex;
    align-items: center;
    /* A tab keeps enough room for its title and close button; many tabs make
       the bar scroll sideways, as the desktop's tab view does. */
    flex: 1 0 104px;
    max-width: none;
    border-radius: 9px;
    background: transparent;
    transition: background var(--normal) var(--ease);
  }
  .tab:hover { background: var(--hover); }
  .tab.active { background: var(--selected); }
  .tabbar.dragging .tab { transition: transform var(--tab-move-time) var(--ease); }
  .tabbar.dragging .tab.drag-source { z-index: 1; background: var(--surface); box-shadow: var(--shadow-1); transition: none; }
  .tabbar.dragging { cursor: grabbing; }
  .tabbar.dragging .tab-btn { cursor: grabbing; }
  .tab-btn {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    flex: 1;
    gap: 6px;
    min-width: 0;
    height: 34px;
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
  .tab-add:hover { background: var(--hover); color: var(--text); }
  @media (max-width: 560px) {
    .tab-more { display: none; }
  }
</style>
