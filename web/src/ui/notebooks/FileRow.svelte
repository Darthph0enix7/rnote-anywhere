<script lang="ts">
  // One file of the list: the icon, the name shortened in the middle, and the round
  // menu button of the desktop (crates/rnote-ui/data/ui/filerow.ui). The menu opens
  // from the button, with a right click or a long press.
  import type { FolderEntry, } from '../../workspace';
  import { splitForMiddle } from './notebook-model';
  import Icon from '../Icon.svelte';
  import type { IconName } from '../icons';

  interface Props {
    entry: FolderEntry;
    icon: IconName;
    /** True when this note is open in the active tab. */
    open: boolean;
    /** True while something is dragged over this row (a folder). */
    droptarget: boolean;
    onActivate: () => void;
    onMenu: (anchor: { x: number; y: number; left: number; top: number; right: number; bottom: number }) => void;
    onDragStart: (e: DragEvent) => void;
    onDragOver: (e: DragEvent) => void;
    onDragLeave: (e: DragEvent) => void;
    onDrop: (e: DragEvent) => void;
  }
  let { entry, icon, open, droptarget, onActivate, onMenu, onDragStart, onDragOver, onDragLeave, onDrop }: Props = $props();

  const parts = $derived(splitForMiddle(entry.name));
  let wrap = $state<HTMLDivElement | null>(null);
  let pressTimer: ReturnType<typeof setTimeout> | undefined;
  let pressAt: { x: number; y: number } | null = null;
  // A long press opens the menu; the click that would follow on release must
  // not open the note as well.
  let swallowClick = false;

  function onRowClick(e: MouseEvent): void {
    if (swallowClick) {
      swallowClick = false;
      e.preventDefault();
      e.stopPropagation();
      return;
    }
    onActivate();
  }

  function anchorOf(el: HTMLElement): { x: number; y: number; left: number; top: number; right: number; bottom: number } {
    const r = el.getBoundingClientRect();
    return { x: r.right, y: r.bottom, left: r.left, top: r.top, right: r.right, bottom: r.bottom };
  }
  function menuFromButton(e: Event): void {
    e.preventDefault();
    e.stopPropagation();
    onMenu(anchorOf(e.currentTarget as HTMLElement));
  }
  function contextMenu(e: MouseEvent): void {
    e.preventDefault();
    const a = anchorOf(wrap ?? (e.currentTarget as HTMLElement));
    onMenu({ x: e.clientX, y: e.clientY, left: Math.min(a.left, e.clientX), top: Math.min(a.top, e.clientY), right: a.right, bottom: a.bottom });
  }
  function pressDown(e: PointerEvent): void {
    if (e.pointerType === 'mouse' && e.button !== 0) return;
    swallowClick = false;
    pressAt = { x: e.clientX, y: e.clientY };
    clearTimeout(pressTimer);
    pressTimer = setTimeout(() => {
      pressTimer = undefined;
      if (!pressAt || !wrap) return;
      swallowClick = true;
      const a = anchorOf(wrap);
      onMenu({ x: pressAt.x, y: pressAt.y, left: a.left, top: a.top, right: a.right, bottom: a.bottom });
      pressAt = null;
    }, 520);
  }
  function pressMove(e: PointerEvent): void {
    if (!pressAt || !pressTimer) return;
    if (Math.hypot(e.clientX - pressAt.x, e.clientY - pressAt.y) > 10) { clearTimeout(pressTimer); pressTimer = undefined; pressAt = null; }
  }
  function pressUp(): void { clearTimeout(pressTimer); pressTimer = undefined; pressAt = null; }
</script>

<div
  class="file-row"
  class:open
  class:droptarget
  role="listitem"
  bind:this={wrap}
  draggable="true"
  data-testid="entry-row-{entry.name}"
  data-open={open ? 'true' : 'false'}
  ondragstart={onDragStart}
  ondragover={onDragOver}
  ondragleave={onDragLeave}
  ondrop={onDrop}
  oncontextmenu={contextMenu}
  onpointerdown={pressDown}
  onpointermove={pressMove}
  onpointerup={pressUp}
  onpointercancel={pressUp}
  onpointerleave={pressUp}
>
  <button class="row" type="button" data-testid="entry-{entry.name}" aria-current={open ? 'true' : undefined} onclick={onRowClick}>
    <span class="row-ic"><Icon name={icon} size={18} /></span>
    <span class="row-name" title={entry.name}>
      <span class="name-head">{parts.head}</span><span class="name-tail">{parts.tail}</span>
    </span>
  </button>
  <button
    class="round row-menu"
    type="button"
    aria-label="Menu for {entry.name}"
    title="Menu"
    aria-haspopup="menu"
    data-testid="entry-menu-{entry.name}"
    onclick={menuFromButton}
  ><Icon name="misc-menu" size={16} /></button>
</div>

<style>
  .file-row {
    display: flex;
    align-items: center;
    gap: 2px;
    min-height: 44px;
    border-radius: 6px;
    transition: background var(--fast) var(--ease), box-shadow var(--fast) var(--ease);
  }
  .file-row:hover { background: var(--hover); }
  .file-row.open { background: rgb(from var(--accent) r g b / 12%); }
  .file-row.open:hover { background: rgb(from var(--accent) r g b / 18%); }
  .file-row.droptarget { background: var(--accent-soft); outline: 1px dashed var(--accent); }
  .row {
    display: flex;
    align-items: center;
    gap: 12px;
    flex: 1;
    min-width: 0;
    min-height: 44px;
    padding: 0 4px 0 12px;
    border: 0;
    border-radius: 6px;
    background: transparent;
    color: var(--text);
    font: inherit;
    text-align: left;
    cursor: pointer;
  }
  .row:focus-visible { outline: 2px solid var(--accent-line); outline-offset: -2px; }
  .row-ic { display: inline-flex; color: var(--text-dim); flex: 0 0 auto; }
  .row-name {
    display: flex;
    min-width: 0;
    flex: 1 1 auto;
    font-size: 0.9rem;
    white-space: nowrap;
    overflow: hidden;
  }
  .name-head {
    flex: 0 1 auto;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .name-tail {
    flex: 0 0 auto;
    max-width: 60%;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .row-menu { min-width: 32px; min-height: 32px; width: 32px; height: 32px; background: transparent; margin-right: 4px; }
  .row-menu:hover { background: var(--button-bg); }
  @media (hover: none) and (pointer: coarse) {
    .file-row { min-height: 48px; }
    .row { min-height: 48px; }
    .row-menu { width: var(--tap); height: var(--tap); min-width: var(--tap); min-height: var(--tap); }
  }
</style>
