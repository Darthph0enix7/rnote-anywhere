<script lang="ts">
  // The colour bar at the top centre, after desktop Rnote's colour picker
  // (crates/rnote-ui/data/ui/colorpicker.ui): the stroke pad and the fill pad
  // next to each other at the left, a separator, the nine palette colours as
  // rounded squares, then the colour dialog button. All nine colours stay
  // reachable on a phone.
  //
  // The last button opens the colour dialog for the active stroke or fill
  // colour, as the desktop does (crates/rnote-ui/src/colorpicker/mod.rs:494-524).
  // On the desktop the colour chosen in the dialog also goes into the palette
  // slot that is currently "active" (set_color_active_setter, mod.rs:526-548):
  // here a right click (or long press) on a palette swatch makes it the
  // active slot until another pad or swatch is picked, and "Reset" in its menu
  // brings back the desktop's nine default colours.
  import { setActivePad, setActiveColor, setPalette, setPaletteColor, toast, ui } from './state.svelte';
  import { cssRgba, colorName, PALETTE_DEFAULTS, cloneColor, sameColor } from './palette';
  import type { Color } from '../editor/background';
  import ColorIcon from './ColorIcon.svelte';
  import ColorDialog from './ColorDialog.svelte';

  interface Props {
    onColorChanged: (which: 'stroke' | 'fill', color: Color) => void;
  }

  let { onColorChanged }: Props = $props();
  /** The palette swatch index the colour dialog writes into, or null for the pads only. */
  let setterSlot = $state<number | null>(null);
  /** Index of the swatch whose menu is open, if any. */
  let menu = $state<number | null>(null);
  let dialog = $state(false);

  const palette = $derived(ui.palette.v);
  const active = $derived(ui.palette.v.active === 'stroke' ? ui.palette.v.stroke : ui.palette.v.fill);

  /** Black or white, whichever is readable on the colour. */
  function onColor(c: Color): string {
    if (c.a < 0.5) return 'var(--text)';
    return 0.299 * c.r + 0.587 * c.g + 0.114 * c.b > 0.5 ? '#000' : '#fff';
  }

  function padTitle(which: 'stroke' | 'fill'): string {
    const c = which === 'stroke' ? ui.palette.v.stroke : ui.palette.v.fill;
    return (which === 'stroke' ? 'Stroke Color' : 'Fill Color') + ': ' + colorName(c);
  }

  function pad(which: 'stroke' | 'fill'): void {
    setActivePad(which);
    setterSlot = null;
    menu = null;
  }

  function choose(index: number): void {
    const c = palette.colors[index]!.color;
    setActiveColor(c);
    onColorChanged(ui.palette.v.active, c);
    setterSlot = index;
    menu = null;
  }

  function resetPalette(): void {
    setPalette({
      ...ui.palette.v,
      colors: PALETTE_DEFAULTS.map((d) => ({ name: d.name, color: cloneColor(d.color) })),
    });
    setterSlot = null;
    menu = null;
    toast('The colours are back to the default set.');
  }

  function slotMenu(index: number): void {
    menu = menu === index ? null : index;
  }

  // Like the desktop: the dialog starts with the active pad's colour, and the
  // chosen colour goes into the active pad and into the active palette slot.
  function selectColor(color: Color): void {
    dialog = false;
    const which = ui.palette.v.active;
    setActiveColor(color);
    onColorChanged(which, color);
    if (setterSlot !== null) setPaletteColor(setterSlot, color);
  }

  // Escape closes the slot menu before the editor sees the key; a pointer down elsewhere closes it too.
  $effect(() => {
    if (typeof window === 'undefined' || menu === null) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key !== 'Escape') return;
      e.preventDefault();
      e.stopPropagation();
      menu = null;
    };
    const onDown = (e: PointerEvent) => {
      const target = e.target as Element | null;
      if (target?.closest('[data-testid="palette-menu"]') || target?.closest('[data-palette-slot]')) return;
      menu = null;
    };
    window.addEventListener('keydown', onKey, true);
    window.addEventListener('pointerdown', onDown, true);
    return () => {
      window.removeEventListener('keydown', onKey, true);
      window.removeEventListener('pointerdown', onDown, true);
    };
  });

  // A long press on a swatch opens its menu, as on a touch screen.
  let pressTimer: ReturnType<typeof setTimeout> | undefined;
  let pressFired = false;
  function pressStart(e: PointerEvent, index: number): void {
    if (e.pointerType === 'mouse') return;
    pressFired = false;
    clearTimeout(pressTimer);
    pressTimer = setTimeout(() => { pressFired = true; menu = index; }, 450);
  }
  function pressEnd(): void { clearTimeout(pressTimer); pressTimer = undefined; }
  function swatchClick(e: MouseEvent, index: number): void {
    if (pressFired) { e.preventDefault(); pressFired = false; return; }
    choose(index);
  }
</script>

<div class="colorbar floating chrome" role="toolbar" aria-label="Colours" data-testid="colorbar">
  <div class="cb-pads">
    <button
      class="pad pad-stroke"
      class:active={palette.active === 'stroke'}
      type="button"
      aria-label="Stroke Color"
      aria-pressed={palette.active === 'stroke'}
      title={padTitle('stroke')}
      data-testid="pad-stroke"
      style="--swatch: {cssRgba(palette.stroke)}; --on-swatch: {onColor(palette.stroke)}"
      onclick={() => pad('stroke')}
    >
      <ColorIcon name="stroke-color" />
    </button>
    <button
      class="pad pad-fill"
      class:active={palette.active === 'fill'}
      type="button"
      aria-label="Fill Color"
      aria-pressed={palette.active === 'fill'}
      title={padTitle('fill')}
      data-testid="pad-fill"
      style="--swatch: {cssRgba(palette.fill)}; --on-swatch: {onColor(palette.fill)}"
      onclick={() => pad('fill')}
    >
      <ColorIcon name="fill-color" />
    </button>
  </div>
  <span class="cb-sep" aria-hidden="true"></span>
  <div class="swatches" role="group" aria-label="Palette">
    {#each palette.colors as c, index (c.name)}
      <button
        class="swatch"
        class:selected={sameColor(active, c.color)}
        class:setter={setterSlot === index}
        type="button"
        style="--swatch: {cssRgba(c.color)}; --on-swatch: {onColor(c.color)}"
        aria-label="{c.name} colour"
        aria-pressed={sameColor(active, c.color)}
        aria-haspopup={menu === index ? 'menu' : undefined}
        title={c.name}
        data-palette-slot={index}
        data-testid="palette-{c.name.toLowerCase().replace(' ', '-')}"
        onpointerdown={(e) => pressStart(e, index)}
        onpointerup={pressEnd}
        onpointerleave={pressEnd}
        onpointercancel={pressEnd}
        oncontextmenu={(e) => { e.preventDefault(); slotMenu(index); }}
        onclick={(e) => swatchClick(e, index)}
      ></button>
    {/each}
  </div>
  <button
    class="cb-picker"
    class:on={dialog}
    type="button"
    aria-label="Custom colour: {colorName(active)}"
    aria-haspopup="dialog"
    aria-expanded={dialog}
    title="{palette.active === 'stroke' ? 'Stroke' : 'Fill'}: {colorName(active)}. Click for a custom colour."
    data-testid="color-custom"
    onclick={() => { dialog = true; menu = null; }}
  >
    <ColorIcon name="preferences-color" />
  </button>

  {#if menu !== null}
    <div class="palette-menu" data-popover data-testid="palette-menu" role="menu" aria-label="Palette colour {menu + 1}">
      <button class="menu-row" type="button" role="menuitem" data-testid="palette-menu-reset" onclick={resetPalette}>Reset palette</button>
    </div>
  {/if}

  {#if dialog}
    <ColorDialog
      color={active}
      onSelect={(c) => selectColor(c)}
      onCancel={() => (dialog = false)}
    />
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
    padding: 5px 6px;
    border-radius: 14px;
    background: var(--bar-bg);
    color: var(--text);
    box-shadow: var(--shadow-1);
    border: 1px solid var(--border-soft);
    backdrop-filter: blur(14px);
  }
  .cb-pads { display: flex; align-items: center; gap: 3px; }
  /* Colours lie on a checkerboard, so that transparent ones can be recognised */
  .pad,
  .swatch {
    --size: 32px;
    --check: rgba(128, 128, 128, 0.35);
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: var(--size);
    height: var(--size);
    min-width: var(--size);
    min-height: var(--size);
    padding: 0;
    border: 1px solid var(--swatch-border);
    color: var(--on-swatch);
    background:
      linear-gradient(var(--swatch), var(--swatch)),
      repeating-conic-gradient(var(--check) 0 25%, transparent 0 50%) 0 0 / 16px 16px,
      var(--surface);
    cursor: pointer;
    transition: filter 150ms ease-out, box-shadow 150ms ease-out;
  }
  .pad { border-radius: 5px; }
  .swatch { border-radius: 3px; }
  .pad:hover,
  .swatch:hover { filter: brightness(93%); }
  .pad:active,
  .swatch:active { filter: brightness(86%); }
  .pad.active {
    border-color: var(--accent);
    box-shadow: 0 0 3px 1px var(--accent), inset 0 -3px 0 0 var(--on-swatch);
  }
  .swatch.selected { box-shadow: inset 0 -3px 0 0 var(--on-swatch); }
  /* The slot the colour dialog writes into shows a dot, like a chosen target. */
  .swatch.setter:not(.selected) { box-shadow: inset 0 0 0 2px var(--accent); }
  .cb-sep { width: 1px; height: 28px; background: var(--border); margin: 0 1px; }
  .swatches { display: flex; align-items: center; gap: 6px; }
  .cb-picker {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 34px;
    height: 32px;
    padding: 0;
    border: 0;
    border-radius: 9px;
    background: transparent;
    color: var(--text);
    cursor: pointer;
  }
  .cb-picker:hover { background: var(--hover); }
  .cb-picker.on { background: var(--accent-soft); color: var(--accent-strong); }
  .palette-menu {
    position: absolute;
    top: calc(100% + 8px);
    right: 0;
    min-width: 160px;
    padding: 6px;
    border-radius: 12px;
    background: var(--popover-bg, var(--surface));
    color: var(--text);
    box-shadow: var(--shadow-2);
    border: 1px solid var(--border-soft);
    z-index: var(--z-menu);
  }
  .menu-row {
    display: flex;
    align-items: center;
    width: 100%;
    min-height: 34px;
    padding: 4px 10px;
    border: 0;
    border-radius: 8px;
    background: transparent;
    color: inherit;
    font: inherit;
    text-align: left;
    cursor: pointer;
  }
  .menu-row:hover { background: var(--hover); }
  @media (max-width: 720px) {
    .colorbar { top: 8px; gap: 3px; padding: 4px 5px; max-width: calc(100vw - 8px); }
    .pad,
    .swatch { --size: 28px; }
    .swatches { gap: 4px; }
  }
  @media (max-width: 480px) {
    .colorbar { gap: 3px; padding: 4px 5px; }
    .pad,
    .swatch { --size: 25px; }
    .swatches { gap: 3px; }
    .cb-picker { width: 28px; }
  }
</style>
