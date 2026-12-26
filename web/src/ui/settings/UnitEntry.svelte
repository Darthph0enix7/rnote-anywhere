<script lang="ts">
  // A length with a unit, like the RnUnitEntry of desktop Rnote: the value, minus and plus, and a
  // choice of px, mm and cm. Values are kept in pixels of the document and shown in the chosen
  // unit for the document's dpi, so a page of 210 mm stays 210 mm when the dpi changes.
  import Icon from '../Icon.svelte';
  import Dropdown, { type DropdownOption } from './Dropdown.svelte';
  import { parseNumber } from '../pens';
  import { convertMeasurement, UNITS, UNIT_IDS, type MeasureUnit } from './measure';

  interface Props {
    /** The length in pixels. */
    valuePx: number;
    /** Dots per inch of the document. */
    dpi: number;
    minPx?: number;
    maxPx?: number;
    /** The unit shown; a parent may set it, for example mm for a page format. */
    unit?: MeasureUnit;
    label: string;
    onChangePx: (px: number) => void;
    testid?: string;
    disabled?: boolean;
  }

  let { valuePx, dpi, minPx = 1, maxPx = 100000, unit = $bindable('px'), label, onChangePx, testid, disabled = false }: Props = $props();

  const OPTIONS: DropdownOption[] = UNIT_IDS.map((id) => ({ id, label: UNITS[id].label }));

  let text = $state('');
  let field = $state<HTMLInputElement | null>(null);

  /** The value in the chosen unit, written with its digits. */
  function display(px: number, u: MeasureUnit, d: number): string {
    return convertMeasurement(px, 'px', d, u, d).toFixed(UNITS[u].digits);
  }

  const toPx = (value: number, u: MeasureUnit, d: number): number => convertMeasurement(value, u, d, 'px', d);

  // The field follows the value from outside unless it is being typed in
  $effect(() => {
    const next = display(valuePx, unit, dpi);
    if (document.activeElement !== field) text = next;
  });

  // Another dpi changes the pixels of the same physical length, as desktop keeps the value shown
  let lastDpi = 0;
  $effect(() => {
    const d = dpi;
    if (lastDpi !== 0 && d !== lastDpi) {
      const before = convertMeasurement(valuePx, 'px', lastDpi, unit, lastDpi);
      const px = toPx(before, unit, d);
      if (Math.abs(px - valuePx) > 1e-6) onChangePx(px);
    }
    lastDpi = d;
  });

  // The user picked another unit: the same physical length, written in the new unit
  function setUnit(next: string): void {
    unit = next as MeasureUnit;
    text = display(valuePx, unit, dpi);
  }

  function commit(raw: string): void {
    const n = parseNumber(raw);
    if (n === null) {
      text = display(valuePx, unit, dpi);
      return;
    }
    const px = Math.min(maxPx, Math.max(minPx, toPx(n, unit, dpi)));
    text = display(px, unit, dpi);
    if (px !== valuePx) onChangePx(px);
  }

  function bump(sign: number): void {
    const current = convertMeasurement(valuePx, 'px', dpi, unit, dpi);
    const px = Math.min(maxPx, Math.max(minPx, toPx(current + sign * UNITS[unit].step, unit, dpi)));
    if (px !== valuePx) onChangePx(px);
  }

  function onKey(e: KeyboardEvent): void {
    if (e.key === 'Enter') {
      e.preventDefault();
      commit(text);
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      bump(1);
    } else if (e.key === 'ArrowDown') {
      e.preventDefault();
      bump(-1);
    } else if (e.key === 'Escape') {
      text = display(valuePx, unit, dpi);
      field?.blur();
    }
  }

  const atMin = $derived(valuePx <= minPx + 1e-9);
  const atMax = $derived(valuePx >= maxPx - 1e-9);
</script>

<div class="unit" data-testid={testid ? testid + '-unit' : undefined}>
  <div class="spin">
    <input
      class="input-num"
      type="text"
      inputmode="decimal"
      autocomplete="off"
      aria-label={label + ' (' + UNITS[unit].label.toLowerCase() + ')'}
      {disabled}
      data-testid={testid}
      bind:this={field}
      bind:value={text}
      onkeydown={onKey}
      onblur={() => commit(text)}
      onfocus={(e) => (e.currentTarget as HTMLInputElement).select()}
    />
    <button class="round" type="button" aria-label={'Decrease ' + label} title="Decrease" disabled={disabled || atMin} data-testid={testid ? testid + '-minus' : undefined} onclick={() => bump(-1)}>
      <Icon name="minus" size={16} stroke={2.2} />
    </button>
    <button class="round" type="button" aria-label={'Increase ' + label} title="Increase" disabled={disabled || atMax} data-testid={testid ? testid + '-plus' : undefined} onclick={() => bump(1)}>
      <Icon name="plus" size={16} stroke={2.2} />
    </button>
  </div>
  <Dropdown value={unit} options={OPTIONS} onChange={setUnit} label={label + ': unit'} testid={testid ? testid + '-unit-dropdown' : undefined} {disabled} class="unit-select" />
</div>

<style>
  .unit { display: flex; align-items: center; gap: 6px; flex: 0 0 auto; }
  .spin { gap: 6px; }
  .spin input { min-height: var(--control-height); border-radius: var(--radius-control); background: transparent; color: var(--text); font: inherit; font-size: 0.95rem; text-align: right; font-variant-numeric: tabular-nums; }
  .spin input:hover:not(:disabled) { background: var(--hover); }
  .spin input:focus-visible { outline: 2px solid var(--accent); outline-offset: 1px; }
  .spin input:disabled { opacity: 0.5; }
  .unit :global(.unit-select .dd-trigger) { min-width: 3.6em; padding: 3px 6px 3px 10px; }
  @media (hover: none) and (pointer: coarse) {
    .unit { gap: 6px; }
  }
</style>
