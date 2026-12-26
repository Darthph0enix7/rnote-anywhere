<script lang="ts">
  // The cursor of desktop Rnote: a square button with the picture of the cursor that is in use,
  // opening a grid of all of them (iconpicker.ui: six columns, 240 px high, the name below).
  import { tick } from 'svelte';
  import { CURSOR_CHOICES } from '../platform';

  interface Props {
    value: string;
    onSelect: (id: string) => void;
    /** Accessible name of the control. */
    label: string;
    testid?: string;
    disabled?: boolean;
  }

  let { value, onSelect, label, testid, disabled = false }: Props = $props();

  // The cursor pictures, the same files that the pointer uses (cursors.ts)
  const FILES = import.meta.glob<string>('../cursors/*.svg', { query: '?raw', import: 'default', eager: true });
  const IMAGES: Record<string, string> = {};
  for (const [path, svg] of Object.entries(FILES)) {
    const name = path.replace(/^.*\/|\.svg$/g, '');
    IMAGES[name] = 'data:image/svg+xml,' + encodeURIComponent(svg.trim());
  }

  const COLUMNS = 6;
  let open = $state(false);
  let above = $state(false);
  let active = $state(0);
  let wrapping = $state<HTMLDivElement | null>(null);
  let trigger = $state<HTMLButtonElement | null>(null);
  let grid = $state<HTMLDivElement | null>(null);
  const uid = $props.id();
  const listId = 'cp-' + uid;

  const current = $derived(CURSOR_CHOICES.find((c) => c.id === value) ?? CURSOR_CHOICES[0]!);
  const activeChoice = $derived(CURSOR_CHOICES[active] ?? current);
  const activeId = $derived(open ? listId + '-opt-' + activeChoice.id : undefined);

  async function show(): Promise<void> {
    if (disabled) return;
    active = Math.max(0, CURSOR_CHOICES.findIndex((c) => c.id === value));
    const rect = trigger?.getBoundingClientRect();
    if (rect) {
      const below = window.innerHeight - rect.bottom;
      const aboveRoom = rect.top;
      above = below < 320 && aboveRoom > below;
    }
    open = true;
    await tick();
    grid?.focus({ preventScroll: true });
  }

  function close(refocus: boolean): void {
    if (!open) return;
    open = false;
    if (refocus) trigger?.focus({ preventScroll: true });
  }

  function choose(id: string): void {
    close(true);
    if (id !== value) onSelect(id);
  }

  function onTriggerKey(e: KeyboardEvent): void {
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      void show();
    }
  }

  function onGridKey(e: KeyboardEvent): void {
    const count = CURSOR_CHOICES.length;
    if (e.key === 'ArrowRight') {
      e.preventDefault();
      active = (active + 1) % count;
    } else if (e.key === 'ArrowLeft') {
      e.preventDefault();
      active = (active - 1 + count) % count;
    } else if (e.key === 'ArrowDown') {
      e.preventDefault();
      active = Math.min(count - 1, active + COLUMNS);
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      active = Math.max(0, active - COLUMNS);
    } else if (e.key === 'Home') {
      e.preventDefault();
      active = 0;
    } else if (e.key === 'End') {
      e.preventDefault();
      active = count - 1;
    } else if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      const choice = CURSOR_CHOICES[active];
      if (choice) choose(choice.id);
    } else if (e.key === 'Escape') {
      e.preventDefault();
      e.stopPropagation();
      close(true);
    } else if (e.key === 'Tab') {
      close(false);
    }
  }

  function onWindowPointer(e: PointerEvent): void {
    if (open && wrapping && !wrapping.contains(e.target as Node)) close(false);
  }
</script>

<svelte:window onpointerdowncapture={onWindowPointer} />

<div class="cp" bind:this={wrapping} data-open={open}>
  <button
    class="cp-trigger"
    type="button"
    aria-haspopup="listbox"
    aria-expanded={open}
    aria-controls={open ? listId : undefined}
    aria-label={label}
    title={current.label}
    {disabled}
    data-testid={testid}
    bind:this={trigger}
    onclick={() => (open ? close(true) : void show())}
    onkeydown={onTriggerKey}
  >
    {#if IMAGES[current.id]}<img src={IMAGES[current.id]} alt="" draggable="false" />{/if}
  </button>

  {#if open}
    <!-- svelte-ignore a11y_interactive_supports_focus -->
    <div
      class="cp-menu pop-in"
      class:above
      id={listId}
      role="listbox"
      aria-label={label}
      aria-activedescendant={activeId}
      tabindex="-1"
      bind:this={grid}
      onkeydown={onGridKey}
    >
      <div class="cp-grid">
        {#each CURSOR_CHOICES as choice, i (choice.id)}
          <!-- svelte-ignore a11y_click_events_have_key_events -->
          <div
            class="cp-cell"
            class:selected={choice.id === value}
            class:active={i === active}
            role="option"
            aria-selected={choice.id === value}
            aria-label={choice.label}
            id={listId + '-opt-' + choice.id}
            data-testid={testid ? testid + '-option-' + choice.id : undefined}
            onpointerenter={() => (active = i)}
            onclick={() => choose(choice.id)}
          >
            {#if IMAGES[choice.id]}<img src={IMAGES[choice.id]} alt="" draggable="false" />{/if}
          </div>
        {/each}
      </div>
      <div class="cp-name" aria-hidden="true">{activeChoice.label}</div>
    </div>
  {/if}
</div>

<style>
  .cp { position: relative; display: inline-flex; flex: 0 0 auto; }
  .cp-trigger {
    display: inline-grid;
    place-items: center;
    width: 42px;
    height: 42px;
    padding: 0;
    border: 0;
    border-radius: 10px;
    background: var(--button-bg);
    color: var(--text);
    cursor: pointer;
    transition: background var(--fast) var(--ease);
  }
  .cp-trigger:hover:not(:disabled) { background: var(--button-hover); }
  .cp-trigger:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
  .cp-trigger:disabled { opacity: 0.45; cursor: default; }
  .cp-trigger img { width: 36px; height: 36px; pointer-events: none; }
  .cp[data-open='true'] .cp-trigger { box-shadow: inset 0 0 0 2px var(--accent-line); }

  .cp-menu {
    position: absolute;
    top: calc(100% + 6px);
    right: 0;
    z-index: var(--z-menu);
    width: max-content;
    max-width: min(320px, calc(100vw - 32px));
    padding: 8px;
    border-radius: var(--radius-popover);
    background: var(--popover-bg);
    box-shadow: var(--shadow-2), 0 0 0 1px var(--border-soft);
    outline: none;
  }
  .cp-menu.above { top: auto; bottom: calc(100% + 6px); }
  .cp-grid {
    display: grid;
    grid-template-columns: repeat(6, var(--control-height));
    gap: 2px;
    max-height: 240px;
    overflow: auto;
  }
  .cp-cell {
    display: grid;
    place-items: center;
    width: var(--control-height);
    height: var(--control-height);
    border-radius: 8px;
    cursor: pointer;
  }
  .cp-cell.active { background: var(--hover); }
  .cp-cell.selected { box-shadow: inset 0 0 0 2px var(--accent); background: var(--accent-soft); }
  .cp-cell img { width: var(--control-height); height: var(--control-height); pointer-events: none; }
  .cp-name {
    margin-top: 6px;
    min-height: 1.2em;
    color: var(--text-dim);
    font-size: 0.8rem;
    text-align: center;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
    max-width: 100%;
  }

  @media (hover: none) and (pointer: coarse) {
    .cp-grid { grid-template-columns: repeat(5, var(--tap)); }
    .cp-cell { width: var(--tap); height: var(--tap); }
    .cp-cell img { width: 40px; height: 40px; }
  }
  @media (prefers-reduced-motion: reduce) {
    .cp-trigger { transition: none; }
    .cp-menu { animation: none; }
  }
</style>
