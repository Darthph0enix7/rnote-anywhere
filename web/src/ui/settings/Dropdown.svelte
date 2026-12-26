<script lang="ts">
  // A drop down like the ones of desktop Rnote: a button that opens a list of choices in a card
  // above the rest of the page. One component for every choice of the settings.
  //
  // Keyboard: Enter, Space, Down and Up open it; inside the list the arrow keys and Home and End
  // move, typing a letter jumps, Enter and Space choose, Escape closes. Touch: the items are 44 px
  // tall and a finger picks one.
  import { tick } from 'svelte';
  import Icon from '../Icon.svelte';

  export interface DropdownOption {
    id: string;
    label: string;
    /** The desktop icon shown beside the label and alone when `iconOnly` is set. */
    icon?: string;
  }

  interface Props {
    value: string;
    options: DropdownOption[];
    onChange: (id: string) => void;
    /** Accessible name of the control, usually the title of its row. */
    label: string;
    /** Name of the hidden native `<select>` that mirrors the choices, for forms and scripts. */
    testid?: string;
    disabled?: boolean;
    /** Shows only the icon of the chosen option in the button, like the tool of a shortcut row. */
    iconOnly?: boolean;
    /** A filled button, like the mode of a shortcut row. */
    filled?: boolean;
    class?: string;
  }

  let { value, options, onChange, label, testid, disabled = false, iconOnly = false, filled = false, class: className = '' }: Props = $props();

  let open = $state(false);
  let above = $state(false);
  let active = $state(0);
  let trigger = $state<HTMLButtonElement | null>(null);
  let menu = $state<HTMLUListElement | null>(null);
  let shim = $state<HTMLSelectElement | null>(null);
  let wrapping = $state<HTMLDivElement | null>(null);
  const uid = $props.id();
  const listId = tooltipId(uid);

  function tooltipId(id: string): string {
    return 'dd-' + id;
  }

  const current = $derived(options.find((o) => o.id === value) ?? options[0]);
  const activeId = $derived(open && options[active] ? listId + '-opt-' + options[active]!.id : undefined);

  // The native select follows the value, so that one can read it back
  $effect(() => {
    if (shim && shim.value !== value) shim.value = value;
  });

  async function show(startId: string): Promise<void> {
    if (disabled) return;
    active = Math.max(0, options.findIndex((o) => o.id === startId));
    const rect = trigger?.getBoundingClientRect();
    // More room above than below: open upwards, so the list never runs out of the window
    if (rect) {
      const below = window.innerHeight - rect.bottom;
      const aboveRoom = rect.top;
      above = below < 240 && aboveRoom > below;
    }
    open = true;
    await tick();
    menu?.focus({ preventScroll: true });
    menu?.scrollIntoView({ block: 'nearest' });
  }

  function close(refocus: boolean): void {
    if (!open) return;
    open = false;
    if (refocus) trigger?.focus({ preventScroll: true });
  }

  function toggle(): void {
    if (open) close(true);
    else void show(value);
  }

  function choose(id: string): void {
    close(true);
    if (id !== value) onChange(id);
  }

  function onTriggerKey(e: KeyboardEvent): void {
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      void show(value);
    }
  }

  let typed = '';
  let typedAt = 0;

  function onMenuKey(e: KeyboardEvent): void {
    const count = options.length;
    if (e.key === 'ArrowDown' || e.key === 'ArrowRight') {
      e.preventDefault();
      active = (active + 1) % count;
      scrollActive();
    } else if (e.key === 'ArrowUp' || e.key === 'ArrowLeft') {
      e.preventDefault();
      active = (active - 1 + count) % count;
      scrollActive();
    } else if (e.key === 'Home') {
      e.preventDefault();
      active = 0;
      scrollActive();
    } else if (e.key === 'End') {
      e.preventDefault();
      active = count - 1;
      scrollActive();
    } else if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      if (options[active]) choose(options[active]!.id);
    } else if (e.key === 'Escape') {
      e.preventDefault();
      e.stopPropagation();
      close(true);
    } else if (e.key === 'Tab') {
      close(false);
    } else if (e.key.length === 1 && !e.ctrlKey && !e.metaKey && !e.altKey) {
      const now = performance.now();
      typed = now - typedAt > 600 ? e.key.toLowerCase() : typed + e.key.toLowerCase();
      typedAt = now;
      const hit = options.findIndex((o) => o.label.toLowerCase().startsWith(typed));
      if (hit >= 0) {
        active = hit;
        scrollActive();
      }
    }
  }

  async function scrollActive(): Promise<void> {
    await tick();
    const el = menu?.querySelector('[data-active="true"]') as HTMLElement | null;
    el?.scrollIntoView({ block: 'nearest' });
  }

  function onWindowPointer(e: PointerEvent): void {
    if (!open) return;
    if (wrapping && !wrapping.contains(e.target as Node)) close(false);
  }
</script>

<svelte:window onpointerdowncapture={onWindowPointer} />

<div class={['dd', className, { filled, 'icon-only': iconOnly, open }]} bind:this={wrapping} data-open={open}>
  <button
    class="dd-trigger"
    type="button"
    aria-haspopup="listbox"
    aria-expanded={open}
    aria-controls={open ? listId : undefined}
    aria-label={label}
    title={iconOnly ? current?.label : undefined}
    {disabled}
    data-testid={testid ? testid + '-button' : undefined}
    bind:this={trigger}
    onclick={toggle}
    onkeydown={onTriggerKey}
  >
    {#if iconOnly}
      {#if current?.icon}<Icon name={current.icon} size={20} />{/if}
      <Icon name="chevronDown" size={14} />
    {:else}
      <span class="dd-value">{current?.label ?? ''}</span>
      <Icon name="chevronDown" size={16} />
    {/if}
  </button>

  {#if open}
    <!-- svelte-ignore a11y_interactive_supports_focus -->
    <ul
      class="dd-menu pop-in"
      class:above
      id={listId}
      role="listbox"
      aria-label={label}
      aria-activedescendant={activeId}
      tabindex="-1"
      data-testid={testid ? testid + '-menu' : undefined}
      bind:this={menu}
      onkeydown={onMenuKey}
    >
      {#each options as option, i (option.id)}
        <!-- svelte-ignore a11y_click_events_have_key_events -->
        <li
          class="dd-item"
          class:selected={option.id === value}
          class:active={i === active}
          role="option"
          aria-selected={option.id === value}
          id={listId + '-opt-' + option.id}
          data-active={i === active}
          data-testid={testid ? testid + '-option-' + option.id : undefined}
          onpointerenter={() => (active = i)}
          onclick={() => choose(option.id)}
        >
          {#if option.icon}<span class="dd-icon"><Icon name={option.icon} size={20} /></span>{/if}
          <span class="dd-label">{option.label}</span>
          {#if option.id === value}<span class="dd-check"><Icon name="check" size={16} /></span>{/if}
        </li>
      {/each}
    </ul>
  {/if}

  <!-- The native select that mirrors the choices. It is invisible, takes no space and cannot be
       reached, but scripts and tests can still set its value or read it. -->
  <select class="dd-shim" aria-hidden="true" tabindex="-1" {disabled} data-testid={testid} bind:this={shim} onchange={(e) => choose((e.currentTarget as HTMLSelectElement).value)}>
    {#each options as option (option.id)}
      <option value={option.id}>{option.label}</option>
    {/each}
  </select>
</div>

<style>
  .dd { position: relative; display: inline-flex; flex: 0 0 auto; max-width: 100%; }
  .dd-trigger {
    display: inline-flex;
    align-items: center;
    justify-content: flex-end;
    gap: 6px;
    min-width: 0;
    max-width: 100%;
    min-height: var(--control-height);
    padding: 3px 10px 3px 12px;
    border: 0;
    border-radius: var(--radius-control);
    background: var(--button-bg);
    color: var(--text);
    font: inherit;
    font-size: 0.9rem;
    cursor: pointer;
    transition: background var(--fast) var(--ease);
  }
  .dd-trigger:hover:not(:disabled) { background: var(--button-hover); }
  .dd-trigger:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
  .dd-trigger:disabled { opacity: 0.5; cursor: default; }
  .dd-value { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .dd.icon-only .dd-trigger { padding: 3px 8px; }
  .dd.filled .dd-trigger { min-width: 7.6em; background: var(--card-bg); box-shadow: inset 0 0 0 1px var(--border-soft); justify-content: space-between; }
  .dd.filled .dd-trigger:hover:not(:disabled) { background: var(--button-bg); }
  .dd.open .dd-trigger { box-shadow: inset 0 0 0 2px var(--accent-line); }
  .dd.filled.open .dd-trigger { box-shadow: inset 0 0 0 2px var(--accent-line); }

  .dd-menu {
    position: absolute;
    top: calc(100% + 6px);
    right: 0;
    z-index: var(--z-menu);
    min-width: 100%;
    width: max-content;
    max-width: min(320px, 80vw);
    max-height: min(320px, 60vh);
    margin: 0;
    padding: 6px;
    overflow: auto;
    overscroll-behavior: contain;
    border-radius: var(--radius-popover);
    background: var(--popover-bg);
    box-shadow: var(--shadow-2), 0 0 0 1px var(--border-soft);
    list-style: none;
    outline: none;
  }
  .dd-menu.above { top: auto; bottom: calc(100% + 6px); }
  .dd-item {
    display: flex;
    align-items: center;
    gap: 10px;
    min-height: var(--control-height);
    padding: 5px 10px;
    border-radius: 9px;
    color: var(--text);
    font-size: 0.9rem;
    cursor: pointer;
    white-space: nowrap;
  }
  .dd-item.active { background: var(--hover); }
  .dd-item.selected { font-weight: 700; }
  .dd-icon { display: inline-flex; color: var(--text-dim); }
  .dd-label { flex: 1 1 auto; min-width: 0; overflow: hidden; text-overflow: ellipsis; }
  .dd-check { display: inline-flex; color: var(--accent-strong); }

  /* Invisible but not display:none, so that its value can still be read and set by scripts. */
  .dd-shim {
    position: absolute;
    left: 0;
    top: 0;
    width: 1px;
    height: 1px;
    margin: 0;
    padding: 0;
    border: 0;
    clip-path: inset(50%);
    pointer-events: none;
    font-size: 1px;
  }

  @media (hover: none) and (pointer: coarse) {
    .dd-item { min-height: var(--tap); }
  }
  @media (prefers-reduced-motion: reduce) {
    .dd-trigger { transition: none; }
    .dd-menu { animation: none; }
  }
</style>
