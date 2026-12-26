<script lang="ts">
  // A number with a round minus and plus button, after the rows of desktop Rnote:
  // the value, then minus, then plus. Minus is dimmed at the lowest value, plus at the highest.
  import Icon from '../Icon.svelte';
  import { parseNumber } from '../pens';

  interface Props {
    value: number;
    min: number;
    max: number;
    /** How much minus and plus change the value. */
    step?: number;
    /** Digits kept after the point. */
    digits?: number;
    /** The row title, for the names of the buttons. */
    label: string;
    onChange: (value: number) => void;
    testid?: string;
    disabled?: boolean;
  }

  let { value, min, max, step = 1, digits = 0, label, onChange, testid, disabled = false }: Props = $props();

  let text = $state('');
  let field = $state<HTMLInputElement | null>(null);

  const rounded = (v: number): number => {
    const p = 10 ** digits;
    return Math.round(v * p) / p;
  };
  const shown = (v: number): string => String(rounded(v));

  // Show the value from outside unless it is being typed
  $effect(() => {
    const next = shown(value);
    if (document.activeElement !== field) text = next;
  });

  function commit(raw: string): void {
    const n = parseNumber(raw);
    if (n === null) {
      text = shown(value);
      return;
    }
    const v = rounded(Math.min(max, Math.max(min, n)));
    text = shown(v);
    if (v !== value) onChange(v);
  }

  function bump(delta: number): void {
    const v = rounded(Math.min(max, Math.max(min, value + delta)));
    if (v !== value) onChange(v);
  }

  function onKey(e: KeyboardEvent): void {
    if (e.key === 'Enter') {
      e.preventDefault();
      commit(text);
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      bump(step);
    } else if (e.key === 'ArrowDown') {
      e.preventDefault();
      bump(-step);
    } else if (e.key === 'Escape') {
      text = shown(value);
      field?.blur();
    }
  }
</script>

<div class="spin" data-testid={testid ? testid + '-spin' : undefined}>
  <input
    class="input-num"
    type="text"
    inputmode="decimal"
    autocomplete="off"
    aria-label={label}
    {disabled}
    data-testid={testid}
    bind:this={field}
    bind:value={text}
    onkeydown={onKey}
    onblur={() => commit(text)}
    onfocus={(e) => (e.currentTarget as HTMLInputElement).select()}
  />
  <button class="round" type="button" aria-label={'Decrease ' + label} title="Decrease" disabled={disabled || value <= min} data-testid={testid ? testid + '-minus' : undefined} onclick={() => bump(-step)}>
    <Icon name="minus" size={16} stroke={2.2} />
  </button>
  <button class="round" type="button" aria-label={'Increase ' + label} title="Increase" disabled={disabled || value >= max} data-testid={testid ? testid + '-plus' : undefined} onclick={() => bump(step)}>
    <Icon name="plus" size={16} stroke={2.2} />
  </button>
</div>

<style>
  .spin { gap: 8px; }
  .spin input { min-height: var(--control-height); border-radius: var(--radius-control); background: transparent; color: var(--text); font: inherit; font-size: 0.95rem; text-align: right; font-variant-numeric: tabular-nums; }
  .spin input:hover:not(:disabled) { background: var(--hover); }
  .spin input:focus-visible { outline: 2px solid var(--accent); outline-offset: 1px; }
  .spin input:disabled { opacity: 0.5; }
</style>
