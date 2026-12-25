<script lang="ts">
  // The colour bar at the top centre, after desktop Rnote's colour picker:
  // the stroke pad and the fill pad next to each other at the left, a
  // separator, the nine palette colours as rounded squares, then the colour
  // dialog button and the colour name. All nine colours stay reachable on a phone.
  import { tick } from 'svelte';
  import { ui, setActivePad, setActiveColor, setPalette, toast } from './state.svelte';
  import { cssRgba, solidHex, alphaPercent, alpha255, sameColor, colorName, PALETTE_DEFAULTS, cloneColor } from './palette';
  import type { Color } from '../editor/background';
  import Icon from './Icon.svelte';

  interface Props {
    onColorChanged: (which: 'stroke' | 'fill', color: Color) => void;
  }

  let { onColorChanged }: Props = $props();
  let pickerOpen = $state(false);
  let customColor = $state<Color>({ r: 0, g: 0, b: 0, a: 1 });

  const palette = $derived(ui.palette.v);
  const active = $derived(ui.palette.v.active === 'stroke' ? ui.palette.v.stroke : ui.palette.v.fill);
  const activeName = $derived(colorName(active));

  function padTitle(which: 'stroke' | 'fill'): string {
    const c = which === 'stroke' ? ui.palette.v.stroke : ui.palette.v.fill;
    return (which === 'stroke' ? 'Stroke Color' : 'Fill Color') + ': ' + colorName(c);
  }

  function pad(which: 'stroke' | 'fill'): void {
    setActivePad(which);
    pickerOpen = false;
  }

  function choose(index: number): void {
    const c = palette.colors[index]!.color;
    setActiveColor(c);
    onColorChanged(ui.palette.v.active, c);
    pickerOpen = false;
  }

  function onCustomColor(e: Event): void {
    const value = e.currentTarget as HTMLInputElement;
    const parsed = /^#?([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i.exec(value.value.trim());
    if (!parsed) return;
    const next: Color = {
      r: parseInt(parsed[1]!, 16) / 255,
      g: parseInt(parsed[2]!, 16) / 255,
      b: parseInt(parsed[3]!, 16) / 255,
      a: customColor.a ?? 1,
    };
    customColor = next;
    setActiveColor(next);
    onColorChanged(ui.palette.v.active, next);
  }

  function onAlpha(e: Event): void {
    const percent = Number((e.currentTarget as HTMLInputElement).value);
    const next: Color = { ...customColor, a: alpha255(percent) / 255 };
    customColor = next;
    setActiveColor(next);
    onColorChanged(ui.palette.v.active, next);
  }

  function openPicker(): void {
    customColor = { ...active };
    pickerOpen = !pickerOpen;
  }

  // Escape closes the popover before the editor or the app sees the key; a
  // pointer down elsewhere closes it as well.
  $effect(() => {
    if (typeof window === 'undefined' || !pickerOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key !== 'Escape') return;
      e.preventDefault();
      e.stopPropagation();
      pickerOpen = false;
    };
    const onDown = (e: PointerEvent) => {
      const target = e.target as Element | null;
      if (target?.closest('[data-testid="color-popover"]') || target?.closest('[data-testid="color-custom"]')) return;
      pickerOpen = false;
    };
    window.addEventListener('keydown', onKey, true);
    let added = false;
    void tick().then(() => { if (!added) { added = true; window.addEventListener('pointerdown', onDown, true); } });
    return () => {
      window.removeEventListener('keydown', onKey, true);
      if (added) window.removeEventListener('pointerdown', onDown, true);
    };
  });

  function resetPalette(): void {
    setPalette({
      ...ui.palette.v,
      colors: PALETTE_DEFAULTS.map((d) => ({ name: d.name, color: cloneColor(d.color) })),
    });
    toast('The colours are back to the default set.');
  }
</script>

<div class="colorbar floating chrome" class:open={pickerOpen} role="toolbar" aria-label="Colours" data-testid="colorbar">
  <div class="cb-pads">
    <button
      class="pad pad-stroke"
      class:active={palette.active === 'stroke'}
      type="button"
      aria-label="Stroke Color"
      aria-pressed={palette.active === 'stroke'}
      title={padTitle('stroke')}
      data-testid="pad-stroke"
      onclick={() => pad('stroke')}
    >
      <span class="pad-chip" style="--swatch: {cssRgba(palette.stroke)}"></span>
    </button>
    <button
      class="pad pad-fill"
      class:active={palette.active === 'fill'}
      type="button"
      aria-label="Fill Color"
      aria-pressed={palette.active === 'fill'}
      title={padTitle('fill')}
      data-testid="pad-fill"
      onclick={() => pad('fill')}
    >
      <span class="pad-chip" style="--swatch: {cssRgba(palette.fill)}"></span>
    </button>
  </div>
  <span class="cb-sep" aria-hidden="true"></span>
  <div class="swatches" role="group" aria-label="Palette">
    {#each palette.colors as c, index (c.name)}
      <button
        class="swatch"
        class:transparent={c.color.a === 0}
        class:selected={sameColor(active, c.color)}
        type="button"
        style="--swatch: {cssRgba(c.color)}"
        aria-label="{c.name} colour"
        aria-pressed={sameColor(active, c.color)}
        title={c.name}
        data-testid="palette-{c.name.toLowerCase().replace(' ', '-')}"
        onclick={() => choose(index)}
      ></button>
    {/each}
  </div>
  <button
    class="cb-picker"
    class:on={pickerOpen}
    type="button"
    aria-label="Custom colour: {activeName}"
    aria-expanded={pickerOpen}
    title="{palette.active === 'stroke' ? 'Stroke' : 'Fill'}: {activeName}. Click for a custom colour."
    data-testid="color-custom"
    onclick={openPicker}
  >
    <span class="cb-picker-chip" style="--swatch: {cssRgba(active)}"></span>
    <Icon name="palette" size={14} />
  </button>

  {#if pickerOpen}
    <div class="color-popover" data-popover data-testid="color-popover" role="dialog" aria-label="Pick a colour">
      <div class="cp-head">
        <span class="cp-title">{palette.active === 'stroke' ? 'Stroke Color' : 'Fill Color'}</span>
        <button class="icon-btn cp-done" type="button" aria-label="Done" onclick={() => (pickerOpen = false)}>
          <Icon name="check" size={16} />
        </button>
      </div>
      <div class="cp-row">
        <label class="cp-label" for="cp-color">Colour</label>
        <input id="cp-color" class="color-input" type="color" value={solidHex(customColor)} data-testid="color-input" oninput={onCustomColor} />
      </div>
      <div class="cp-row">
        <label class="cp-label" for="cp-alpha">Opacity <span data-testid="alpha-value">{alphaPercent(customColor)}%</span></label>
        <input
          id="cp-alpha"
          class="range"
          type="range"
          min="0"
          max="100"
          step="1"
          value={alphaPercent(customColor)}
          data-testid="color-alpha"
          oninput={onAlpha}
        />
      </div>
      <div class="cp-row cp-preview-row">
        <span class="cp-preview" style="--swatch: {cssRgba(customColor)}" aria-hidden="true"></span>
        <span class="cp-hex">{solidHex(customColor)}</span>
        <button class="text-btn" type="button" onclick={resetPalette} title="Bring back the nine default colours">Reset palette</button>
      </div>
    </div>
  {/if}
</div>

<style>
  .colorbar {
    position: absolute;
    top: 8px;
    left: 50%;
    transform: translateX(-50%);
    z-index: var(--z-floating);
    display: flex;
    align-items: center;
    gap: 6px;
    padding: 5px 8px;
    border-radius: 999px;
    background: var(--bar-bg);
    color: var(--text);
    box-shadow: var(--shadow-1);
    border: 1px solid var(--border-soft);
    backdrop-filter: blur(14px);
  }
  .cb-pads { display: flex; align-items: center; gap: 2px; }
  .pad {
    position: relative;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 32px;
    height: 32px;
    min-width: 32px;
    min-height: 32px;
    border-radius: 9px;
    border: 1.5px solid var(--border);
    background: var(--bar-bg);
    cursor: pointer;
    padding: 3px;
  }
  .pad-chip {
    display: block;
    width: 100%;
    height: 100%;
    border-radius: 50%;
    background: var(--swatch);
    box-shadow: inset 0 0 0 1px var(--swatch-inner);
  }
  .pad-fill .pad-chip { border-radius: 4px; }
  .pad.active { border-color: var(--accent); box-shadow: 0 0 0 2px var(--accent-soft); }
  .cb-sep { width: 1px; height: 22px; background: var(--border); margin: 0 1px; }
  .swatches {
    display: flex;
    align-items: center;
    gap: 4px;
    padding: 0 2px;
  }
  .swatch {
    width: 24px;
    height: 24px;
    min-width: 24px;
    min-height: 24px;
    border-radius: 6px;
    border: 1px solid var(--swatch-border);
    background: var(--swatch);
    cursor: pointer;
    padding: 0;
    box-shadow: inset 0 0 0 1px var(--swatch-inner);
    transition: transform 120ms ease;
  }
  .swatch.transparent {
    background-image:
      linear-gradient(45deg, #b9bcc2 25%, transparent 25%, transparent 75%, #b9bcc2 75%),
      linear-gradient(45deg, #b9bcc2 25%, transparent 25%, transparent 75%, #b9bcc2 75%);
    background-size: 8px 8px;
    background-position: 0 0, 4px 4px;
    background-color: #fff;
    position: relative;
    overflow: hidden;
  }
  .swatch.transparent::after {
    content: '';
    position: absolute;
    inset: 0;
    background: linear-gradient(to right, transparent 45%, #d14444 45%, #d14444 55%, transparent 55%);
    transform: rotate(-45deg);
  }
  .swatch.selected { box-shadow: 0 0 0 2px var(--bar-bg), 0 0 0 4px var(--accent); }
  .swatch:hover { transform: scale(1.1); }
  .cb-picker {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    gap: 3px;
    min-width: 34px;
    height: 30px;
    padding: 0 6px;
    border: 0;
    border-radius: 9px;
    background: transparent;
    color: var(--text);
    cursor: pointer;
  }
  .cb-picker:hover { background: var(--hover); }
  .cb-picker.on { background: var(--accent-soft); color: var(--accent-strong); }
  .cb-picker-chip {
    display: block;
    width: 14px;
    height: 14px;
    border-radius: 4px;
    background: var(--swatch);
    border: 1px solid var(--swatch-border);
  }
  /* The popover belongs to the bar and shares its stacking context. While it
     is open the bar itself rises above the settings and tool bars, so the
     popover is never painted underneath them. */
  .colorbar.open { z-index: var(--z-menu); }
  .color-popover {
    position: absolute;
    top: calc(100% + 8px);
    right: 0;
    width: 280px;
    max-height: calc(100dvh - 80px);
    overflow: auto;
    overscroll-behavior: contain;
    padding: 14px;
    border-radius: 14px;
    background: var(--surface);
    color: var(--text);
    box-shadow: var(--shadow-2);
    border: 1px solid var(--border);
    display: flex;
    flex-direction: column;
    gap: 12px;
  }
  .cp-head { display: flex; align-items: center; justify-content: space-between; }
  .cp-title { font-weight: 700; }
  .cp-done { min-width: 32px; min-height: 32px; }
  .cp-row { display: flex; align-items: center; gap: 10px; }
  .cp-label { flex: 0 0 96px; font-size: 0.86rem; color: var(--text-dim); }
  .cp-row .range { flex: 1; }
  .cp-preview { width: 28px; height: 28px; border-radius: 8px; background: var(--swatch); border: 1px solid var(--border); box-shadow: inset 0 0 0 1px var(--swatch-inner); }
  .cp-hex { font-family: ui-monospace, 'SF Mono', Menlo, Consolas, monospace; font-size: 0.8rem; color: var(--text-dim); flex: 1; }
  @media (max-width: 720px) {
    .colorbar { top: 8px; gap: 3px; padding: 4px 5px; max-width: calc(100vw - 8px); }
    .swatch { width: 22px; height: 22px; min-width: 22px; min-height: 22px; }
    .pad { width: 30px; height: 30px; min-width: 30px; min-height: 30px; }
    .color-popover { right: auto; left: 50%; transform: translateX(-50%); width: min(280px, calc(100vw - 16px)); max-height: calc(100dvh - 120px); }
  }
  @media (max-width: 420px) {
    .colorbar { gap: 2px; padding: 4px 4px; }
    .swatches { gap: 3px; }
    .swatch { width: 22px; height: 22px; min-width: 22px; min-height: 22px; border-radius: 5px; }
    .pad { width: 28px; height: 28px; min-width: 28px; min-height: 28px; padding: 2px; }
    .cb-picker { min-width: 30px; padding: 0 4px; }
    .cb-picker > :global(svg) { display: none; }
  }
</style>
