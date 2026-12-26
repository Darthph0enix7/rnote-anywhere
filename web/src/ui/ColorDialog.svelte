<script lang="ts">
  // Choose a colour, after the GNOME colour dialog that desktop Rnote opens
  // from the colour picker (crates/rnote-ui/src/colorpicker/mod.rs:500-520,
  // gtk4::ColorDialog):
  //
  // Page 1: the GNOME palette, nine columns of five shades from light to
  // dark, only the outer corners of a column rounded; below, "Custom" and
  // one row with a + button and up to eight custom colours, kept between
  // sessions newest first. Bottom right Cancel and the blue Select.
  //
  // The editor page opens from +, or with a right click or a long press on a
  // swatch, like GTK's editor: a square for saturation and brightness, a hue
  // slider, an opacity slider over a checkerboard, a hex field with opacity
  // and an eyedropper where the browser has one. `alpha` false hides every
  // mention of opacity.
  import type { Color } from '../editor/background';
  import { untrack } from 'svelte';
  import Dialog from './Dialog.svelte';
  import Icon from './Icon.svelte';
  import {
    GNOME_PALETTE, gnomeColor, rgbToHsv, hsvToRgb, toHexAlpha, parseHexAlpha, sameColor,
    cssRgba, colorName, cloneColor, alphaPercent,
  } from './palette';
  import { loadCustomColors, saveCustomColors, addCustomColor, CUSTOM_COLORS_MAX, addCustomColorExact } from './remembered';

  interface Props {
    title?: string;
    color: Color;
    /** Whether the colour can be translucent. */
    alpha?: boolean;
    onSelect: (color: Color) => void;
    onCancel: () => void;
  }

  let { title = 'Pick a Color', color, alpha = true, onSelect, onCancel }: Props = $props();

  let picked = $state<Color>(untrack(() => normalize({ ...color })));
  let custom = $state<Color[]>(untrack(() => loadCustomColors()));
  /** Custom colours remembered while this dialog is open, newest first; saved when the colour is committed. */
  let pending = $state<Color[]>([]);
  let page = $state<'palette' | 'editor'>('palette');
  /** Where focus should go after the page changes (set by the opener). */
  let focusAfter = $state<string | null>(null);

  function normalize(c: Color): Color {
    const clamp = (v: number) => Math.min(1, Math.max(0, v));
    return { r: clamp(c.r), g: clamp(c.g), b: clamp(c.b), a: alpha ? clamp(c.a) : 1 };
  }

  /** Where the check mark goes: the first swatch equal to the picked colour ("ci-si" or "custom-i"), or null. */
  const selectedKey = $derived.by((): string | null => {
    for (let ci = 0; ci < GNOME_PALETTE.length; ci += 1) {
      const shades = GNOME_PALETTE[ci]!.shades;
      for (let si = 0; si < shades.length; si += 1) {
        if (sameColor(picked, gnomeColor(shades[si]!))) return `${ci}-${si}`;
      }
    }
    for (let i = 0; i < shownCustom.length; i += 1) {
      if (sameColor(picked, shownCustom[i]!)) return `custom-${i}`;
    }
    return null;
  });

  /** The custom row as shown: colours mixed in this visit (pending) first, then the saved ones, at most eight. */
  const shownCustom = $derived(
    [...pending, ...custom]
      .filter((c, i, all) => all.findIndex((o) => sameColor(o, c)) === i)
      .slice(0, CUSTOM_COLORS_MAX),
  );

  let grid = $state<HTMLDivElement | null>(null);
  let hexInput = $state<HTMLInputElement | null>(null);
  let hexText = $state('');
  let hexError = $state(false);

  // Keep the hex text in step with the picked colour, except while the user
  // is typing an incomplete value that is not a colour yet.
  $effect(() => {
    const c = picked;
    const text = alpha ? toHexAlpha(c) : toHexAlpha({ ...c, a: 1 });
    if (document.activeElement !== hexInput || parseHexAlpha(hexText) === null) hexText = text;
  });

  function pickColor(next: Color): void {
    picked = normalize(next);
  }

  /** Black or white, whichever reads better on the colour (GTK checks the luma against 0.7). */
  function onColorText(c: Color): string {
    if (c.a === 0) return 'var(--text)';
    const luma = 0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b;
    return luma < 0.7 ? '#fff' : '#000';
  }

  /** A single click picks the colour into the dialog; Select (or a double click) commits it. */
  function selectSwatch(c: Color): void {
    pickColor(c);
  }

  function commit(remember: boolean): void {
    const value = normalize(cloneColor(picked));
    if (remember) {
      // The editor's Select: the colour becomes the newest custom colour.
      custom = addCustomColor([...pending.filter((c) => !sameColor(c, value)), ...custom], value);
      pending = [];
      saveCustomColors(custom);
    } else if (pending.length > 0) {
      // Colours mixed in this visit in the order they were made (oldest first),
      // then the saved ones; the colour being selected stays where it is.
      let next = custom;
      for (const c of [...pending].reverse()) {
        if (!sameColor(c, value)) next = addCustomColorExact(next, c);
      }
      custom = next;
      pending = [];
      saveCustomColors(custom);
    }
    onSelect(value);
  }

  /** The + button opens the editor on the picked colour; a right click or long press seeds it with the swatch's colour. */
  function openEditor(seed?: Color): void {
    picked = seed ? normalize(seed) : picked;
    page = 'editor';
    focusAfter = 'hue';
  }

  /** Keep the colour mixed in the editor for this visit, so Back does not lose it. */
  function rememberPending(): void {
    if (page !== 'editor') return;
    const value = normalize(cloneColor(picked));
    // A colour just taken from the palette is not a custom colour.
    if (isPaletteColor(value)) return;
    if (custom.some((c) => sameColor(c, value)) || pending.some((c) => sameColor(c, value))) return;
    pending = [...pending, value];
  }

  function isPaletteColor(c: Color): boolean {
    return GNOME_PALETTE.some((col) => col.shades.some((h) => sameColor(c, gnomeColor(h))));
  }

  function backToPalette(): void {
    rememberPending();
    page = 'palette';
    focusAfter = selectedKey ? `gnome-${selectedKey}` : 'gnome-0-0';
  }

  /** Escape in the dialog: the editor page goes back to the palette first, like GTK's editor. */
  function onEscapeFromDialog(): boolean {
    if (page !== 'editor') return false;
    backToPalette();
    return true;
  }

  /** Typing in the hex field: complete values apply at once; a six digit value keeps the opacity chosen in the dialog. */
  function onHexInput(value: string): void {
    hexText = value;
    const t = value.trim();
    const parsed = parseHexAlpha(t);
    if (!parsed) { hexError = t.length >= 3; return; }
    hexError = false;
    const hasAlpha = /^#?([0-9a-f]{4}|[0-9a-f]{8})$/i.test(t);
    picked = normalize({ ...parsed, a: alpha && !hasAlpha ? picked.a : parsed.a });
  }

  function onHexBlur(): void {
    const text = alpha ? toHexAlpha(picked) : toHexAlpha({ ...picked, a: 1 });
    hexText = text;
    hexError = false;
  }

  function onKeyDown(e: KeyboardEvent): void {
    // Escape is handled by the Dialog (escapeHandled -> onEscapeFromDialog).
    if (e.key === 'Enter') {
      // A focused swatch, the + button, a slider or a custom button does its own thing.
      const target = e.target as HTMLElement | null;
      const cell = target?.closest<HTMLElement>('.cd-grid') ? focusedCell() : null;
      if (cell) {
        e.preventDefault();
        e.stopPropagation();
        // The arrow keys move the focus to another cell; Enter picks that cell,
        // also when the native button click (suppressed here) would have.
        const m = /^gnome-(\d+)-(\d+)$/.exec(cell.dataset['swatchId'] ?? '');
        if (m) picked = normalize(gnomeColor(GNOME_PALETTE[Number(m[1])]!.shades[Number(m[2])]!));
        commit(false);
      }
      return;
    }
    if (page === 'palette') {
      const target = e.target as HTMLElement | null;
      if (!target?.closest('.cd-grid')) return;
      const cols = GNOME_PALETTE.length;
      let dc = 0, dr = 0;
      if (e.key === 'ArrowLeft') dc = -1;
      else if (e.key === 'ArrowRight') dc = 1;
      else if (e.key === 'ArrowUp') dr = -1;
      else if (e.key === 'ArrowDown') dr = 1;
      else return;
      const m = /^gnome-(\d+)-(\d+)$/.exec(target.dataset['swatchId'] ?? '');
      if (!m) return;
      e.preventDefault();
      const c = Math.min(cols - 1, Math.max(0, Number(m[1]) + dc));
      const r = Math.min(4, Math.max(0, Number(m[2]) + dr));
      const next = grid?.querySelector<HTMLButtonElement>(`[data-swatch-id="gnome-${c}-${r}"]`);
      if (!next) return;
      // The roving tab stop moves with the focus, like a GTK grid: otherwise a
      // swatch that is no longer the selected one keeps tabindex -1 but is the
      // focused cell, and Tab and screen readers lose the grid position.
      for (const sw of grid?.querySelectorAll<HTMLElement>('.cd-swatch') ?? []) sw.tabIndex = -1;
      next.tabIndex = 0;
      next.focus();
    }
  }

  /** Right click on a swatch opens the editor with that colour, like GTK's palette. */
  function onSwatchMenu(e: MouseEvent, c: Color): void {
    e.preventDefault();
    openEditor(c);
  }

  /** Long press (touch or pen) on a swatch opens the editor, and the click that follows is swallowed. */
  let pressTimer: ReturnType<typeof setTimeout> | undefined;
  let pressFired = false;
  /** Where the press started, so moving off the swatch cancels the long press. */
  let pressAt: { x: number; y: number } | null = null;
  function onPressStart(e: PointerEvent, c: Color): void {
    // A long press is a touch or pen gesture; a held mouse button is not one.
    if (e.pointerType === 'mouse') return;
    pressFired = false;
    pressAt = { x: e.clientX, y: e.clientY };
    clearTimeout(pressTimer);
    pressTimer = setTimeout(() => {
      pressFired = true;
      pressAt = null;
      openEditor(c);
    }, 450);
  }
  function onPressMove(e: PointerEvent): void {
    if (!pressAt || !pressTimer) return;
    if (Math.hypot(e.clientX - pressAt.x, e.clientY - pressAt.y) > 10) {
      clearTimeout(pressTimer);
      pressTimer = undefined;
      pressAt = null;
    }
  }
  function cancelPress(): void {
    clearTimeout(pressTimer);
    pressTimer = undefined;
    pressAt = null;
  }
  function onSwatchClick(e: MouseEvent, c: Color): void {
    if (pressFired) { e.preventDefault(); pressFired = false; return; }
    selectSwatch(c);
    // A double click picks at once.
    if (e.detail >= 2) commit(true);
  }

  /** The palette cell that has focus (or the only tab stop), if any. */
  function focusedCell(): HTMLElement | null {
    if (!grid) return null;
    const active = document.activeElement as HTMLElement | null;
    const inside = active?.closest<HTMLElement>('.cd-swatch');
    if (inside && grid.contains(inside)) return inside;
    return grid.querySelector<HTMLElement>('.cd-swatch[tabindex="0"]');
  }

  // ---- The editor page -----------------------------------------------------

  let hsv = $state({ h: 0, s: 0, v: 0 });
  /** True after the user moved the hue of a grey, so the hue slider stays where they put it. */
  let hueSticky = false;

  // A new picked colour from outside (a hex value, a swatch halfway) updates the square.
  $effect(() => {
    const c = picked;
    untrack(() => {
      const next = rgbToHsv(c);
      // While the user drags the square or the hue slider, the sliders are the source of truth.
      if (dragTarget === 'square' || dragTarget === 'hue') return;
      if (next.s === 0 || next.v === 0) {
        // Grey or black: keep the hue the slider shows, the square is at the left edge.
        if (hsv.s === 0 && hsv.v === next.v) return;
        hsv = { h: hueSticky ? hsv.h : next.h, s: 0, v: next.v };
      } else if (Math.abs(next.h - hsv.h) > 0.001 || Math.abs(next.s - hsv.s) > 0.001 || Math.abs(next.v - hsv.v) > 0.001) {
        hsv = next;
        hueSticky = false;
      }
    });
  });

  function fromHsv(h: number, s: number, v: number): void {
    const rgb = hsvToRgb(h, s, v);
    picked = normalize({ ...picked, r: rgb.r, g: rgb.g, b: rgb.b });
  }

  let square = $state<HTMLDivElement | null>(null);
  let hueSlider = $state<HTMLDivElement | null>(null);
  let dragTarget = $state<'square' | 'hue' | 'alpha' | null>(null);

  function updateSquare(e: PointerEvent): void {
    const el = square;
    if (!el) return;
    const r = el.getBoundingClientRect();
    const x = Math.min(1, Math.max(0, (e.clientX - r.left) / r.width));
    const y = Math.min(1, Math.max(0, (e.clientY - r.top) / r.height));
    hsv = { h: hsv.h, s: x, v: 1 - y };
    fromHsv(hsv.h, hsv.s, hsv.v);
  }
  function squareDown(e: PointerEvent): void {
    (e.currentTarget as HTMLElement).setPointerCapture?.(e.pointerId);
    dragTarget = 'square';
    updateSquare(e);
  }
  function squareMove(e: PointerEvent): void { if (dragTarget === 'square') updateSquare(e); }

  function updateHue(e: PointerEvent): void {
    const el = e.currentTarget as HTMLElement;
    const r = el.getBoundingClientRect();
    const x = Math.min(1, Math.max(0, (e.clientX - r.left) / r.width));
    hueSticky = x > 0 && x < 1;
    hsv = { h: x * 360, s: hsv.s, v: hsv.v };
    fromHsv(hsv.h, hsv.s, hsv.v);
  }
  function hueDown(e: PointerEvent): void {
    (e.currentTarget as HTMLElement).setPointerCapture?.(e.pointerId);
    dragTarget = 'hue';
    updateHue(e);
  }
  function hueMove(e: PointerEvent): void { if (dragTarget === 'hue') updateHue(e); }
  function hueKey(e: KeyboardEvent): void {
    const step = e.shiftKey ? 0.1 : 0.02;
    let next = hueValue;
    if (e.key === 'ArrowRight' || e.key === 'ArrowUp') next = Math.min(1, next + step);
    else if (e.key === 'ArrowLeft' || e.key === 'ArrowDown') next = Math.max(0, next - step);
    else if (e.key === 'Home') next = 0;
    else if (e.key === 'End') next = 1;
    else return;
    e.preventDefault();
    hueSticky = next > 0 && next < 1;
    hsv = { h: next * 360, s: hsv.s, v: hsv.v };
    fromHsv(hsv.h, hsv.s, hsv.v);
  }

  let alphaValue = $state(1);
  $effect(() => { if (dragTarget !== 'alpha') alphaValue = picked.a; });
  function setAlpha(v: number): void {
    picked = { ...picked, a: alpha ? Math.min(1, Math.max(0, v)) : 1 };
  }
  function alphaDown(e: PointerEvent): void {
    (e.currentTarget as HTMLElement).setPointerCapture?.(e.pointerId);
    dragTarget = 'alpha';
    updateAlpha(e);
  }
  function updateAlpha(e: PointerEvent): void {
    const el = e.currentTarget as HTMLElement;
    const r = el.getBoundingClientRect();
    setAlpha(Math.min(1, Math.max(0, (e.clientX - r.left) / r.width)));
  }
  function alphaMove(e: PointerEvent): void { if (dragTarget === 'alpha') updateAlpha(e); }
  function alphaKey(e: KeyboardEvent): void {
    const step = e.shiftKey ? 0.1 : 0.02;
    let next = alphaValue;
    if (e.key === 'ArrowRight' || e.key === 'ArrowUp') next = Math.min(1, next + step);
    else if (e.key === 'ArrowLeft' || e.key === 'ArrowDown') next = Math.max(0, next - step);
    else if (e.key === 'Home') next = 0;
    else if (e.key === 'End') next = 1;
    else return;
    e.preventDefault();
    setAlpha(next);
  }
  function pointerUp(): void { dragTarget = null; }

  const hueValue = $derived(hsv.h / 360);
  const squareStyle = $derived(`--hue: hsl(${hsv.h}, 100%, 50%); --sat: ${hsv.s * 100}%; --val: ${hsv.v * 100}%`);

  /** The browser can pick a colour from the screen (the EyeDropper API of Chrome, Edge, Opera). */
  interface EyeDropperResult { sRGBHex: string }
  interface EyeDropperCtor { new (): { open(): Promise<EyeDropperResult> } }
  const eyeDropper = typeof window !== 'undefined' && 'EyeDropper' in window
      ? (window as unknown as { EyeDropper: EyeDropperCtor }).EyeDropper
      : null;
  async function dropper(): Promise<void> {
    if (!eyeDropper) return;
    try {
      const result = await new eyeDropper().open();
      const parsed = parseHexAlpha(result.sRGBHex);
      if (parsed) pickColor({ ...parsed, a: picked.a });
    } catch {
      // The user cancelled the picker.
    }
  }

  // Focus management between the two pages.
  $effect(() => {
    const where = focusAfter;
    if (!where) return;
    untrack(() => {
      let el: HTMLElement | null = null;
      if (where === 'hue') el = hueSlider;
      else if (where.startsWith('gnome-')) el = grid?.querySelector<HTMLElement>(`[data-swatch-id="${where}"]`) ?? null;
      el?.focus({ preventScroll: true });
      focusAfter = null;
    });
  });

  const pickedHex = $derived(toHexAlpha(alpha ? picked : { ...picked, a: 1 }));
</script>

<Dialog id="color-dialog" {title} size="color" onEscape={onCancel} escapeHandled={() => onEscapeFromDialog()}>
  <div class="cd" onkeydown={onKeyDown}>
    {#if page === 'palette'}
      <div class="cd-grid" role="grid" aria-label="Color palette" bind:this={grid}>
        {#each GNOME_PALETTE as col, ci (col.name)}
          <div class="cd-col" class:first={ci === 0} class:last={ci === GNOME_PALETTE.length - 1} role="row">
            {#each col.shades as hex, si (hex)}
              {@const c = gnomeColor(hex)}
              <button
                class="cd-swatch"
                class:first={si === 0}
                class:last={si === 4}
                class:selected={selectedKey === `${ci}-${si}`}
                type="button"
                role="gridcell"
                tabindex={selectedKey === `${ci}-${si}` || (selectedKey === null && ci === 0 && si === 4) ? 0 : -1}
                data-swatch-id="gnome-{ci}-{si}"
                data-testid="swatch-{ci}-{si}"
                data-autofocus={selectedKey === `${ci}-${si}` || (selectedKey === null && ci === 0 && si === 4) ? '' : undefined}
                data-corner="{ci === 0 && si === 0 ? 'tl' : ''}{ci === GNOME_PALETTE.length - 1 && si === 0 ? ' tr' : ''}{ci === 0 && si === 4 ? ' bl' : ''}{ci === GNOME_PALETTE.length - 1 && si === 4 ? ' br' : ''}"
                style="--swatch: {cssRgba(c)}; --on-swatch: {onColorText(c)}; grid-column: {ci + 1}; grid-row: {si + 1};"
                aria-label="{col.name} {si + 1}"
                aria-pressed={selectedKey === `${ci}-${si}`}
                title="{col.name} {si + 1}"
                onpointerdown={(e) => onPressStart(e, c)}
                onpointermove={onPressMove}
                onpointerup={cancelPress}
                onpointerleave={cancelPress}
                onpointercancel={cancelPress}
                oncontextmenu={(e) => onSwatchMenu(e, c)}
                onclick={(e) => onSwatchClick(e, c)}
              >
                {#if selectedKey === `${ci}-${si}`}
                  <span class="cd-check" aria-hidden="true"><Icon name="check" size={16} /></span>
                {/if}
              </button>
            {/each}
          </div>
        {/each}
      </div>

      <h3 class="cd-custom-title">Custom</h3>
      <div class="cd-custom-row" role="group" aria-label="Custom colors" data-testid="color-dialog-custom-row">
        <button class="cd-plus" type="button" aria-label="Add a custom color" title="Add a custom color" data-testid="color-dialog-plus" onclick={() => openEditor()}>
          <Icon name="plus" size={18} />
        </button>
        {#each shownCustom as c, i (i)}
          <button
            class="cd-custom"
            class:selected={selectedKey === `custom-${i}`}
            type="button"
            style="--swatch: {cssRgba(c)}; --on-swatch: {onColorText(c)}"
            aria-label="Custom color {i + 1}: {colorName(c)}"
            aria-pressed={selectedKey === `custom-${i}`}
            title="Custom color {i + 1}: {colorName(c)}"
            data-testid="custom-{i}"
            onpointerdown={(e) => onPressStart(e, c)}
            onpointermove={onPressMove}
            onpointerup={cancelPress}
            onpointerleave={cancelPress}
            onpointercancel={cancelPress}
            oncontextmenu={(e) => onSwatchMenu(e, c)}
            onclick={(e) => onSwatchClick(e, c)}
          >
            {#if selectedKey === `custom-${i}`}
              <span class="cd-check" aria-hidden="true"><Icon name="check" size={16} /></span>
            {/if}
          </button>
        {/each}
      </div>
    {:else}
      <div class="cd-editor" data-testid="color-dialog-editor">
        <div class="cd-edit-top">
          <div
            class="cd-square"
            bind:this={square}
            role="slider"
            aria-label="Saturation and brightness"
            aria-valuemin="0"
            aria-valuemax="100"
            aria-valuenow={Math.round(hsv.s * 100)}
            aria-valuetext="Saturation {Math.round(hsv.s * 100)}%, brightness {Math.round(hsv.v * 100)}%"
            tabindex="0"
            style={squareStyle}
            data-testid="color-dialog-square"
            onpointerdown={squareDown}
            onpointermove={squareMove}
            onpointerup={pointerUp}
            onpointercancel={pointerUp}
            onkeydown={(e) => {
              const step = e.shiftKey ? 0.1 : 0.02;
              let s = hsv.s, v = hsv.v;
              if (e.key === 'ArrowRight') s = Math.min(1, s + step);
              else if (e.key === 'ArrowLeft') s = Math.max(0, s - step);
              else if (e.key === 'ArrowUp') v = Math.min(1, v + step);
              else if (e.key === 'ArrowDown') v = Math.max(0, v - step);
              else return;
              e.preventDefault();
              hsv = { h: hsv.h, s, v };
              fromHsv(hsv.h, s, v);
            }}
          >
            <span class="cd-square-knob" style="left: {hsv.s * 100}%; top: {(1 - hsv.v) * 100}%" aria-hidden="true"></span>
          </div>
          {#if eyeDropper}
            <button class="cd-dropper" type="button" aria-label="Pick a color from the screen" title="Pick a color from the screen" data-testid="color-dialog-dropper" onclick={() => void dropper()}>
              <Icon name="palette" size={18} />
            </button>
          {/if}
        </div>

        <div class="cd-slider-row">
          <span class="cd-slider-label">Hue</span>
          <div
            class="cd-slider cd-hue"
            role="slider"
            aria-label="Hue"
            aria-valuemin="0"
            aria-valuemax="360"
            aria-valuenow={Math.round(hsv.h)}
            aria-valuetext="{Math.round(hsv.h)}°"
            tabindex="0"
            bind:this={hueSlider}
            data-testid="color-dialog-hue"
            onpointerdown={hueDown}
            onpointermove={hueMove}
            onpointerup={pointerUp}
            onpointercancel={pointerUp}
            onkeydown={hueKey}
          >
            <span class="cd-slider-knob" style="left: {hueValue * 100}%" aria-hidden="true"></span>
          </div>
        </div>

        <div class="cd-slider-row">
          <span class="cd-slider-label">Opacity <span class="cd-alpha-value" data-testid="color-dialog-alpha-value">{alphaPercent(picked)}%</span></span>
          {#if alpha}
            <div
              class="cd-slider cd-alpha"
              role="slider"
              aria-label="Opacity"
              aria-valuemin="0"
              aria-valuemax="100"
              aria-valuenow={alphaPercent(picked)}
              aria-valuetext="{alphaPercent(picked)}%"
              tabindex="0"
              data-testid="color-dialog-alpha"
              style="--opaque: {cssRgba({ ...picked, a: 1 })}"
              onpointerdown={alphaDown}
              onpointermove={alphaMove}
              onpointerup={pointerUp}
              onpointercancel={pointerUp}
              onkeydown={alphaKey}
            >
              <span class="cd-slider-knob" style="left: {alphaValue * 100}%" aria-hidden="true"></span>
            </div>
          {/if}
        </div>

        <div class="cd-hex-row">
          <label class="cd-hex-label" for="cd-hex">Hex</label>
          <input
            id="cd-hex"
            class="input cd-hex"
            class:error={hexError}
            type="text"
            autocomplete="off"
            spellcheck="false"
            placeholder={alpha ? '#rrggbb or #rrggbbaa' : '#rrggbb'}
            aria-invalid={hexError}
            data-testid="color-dialog-input"
            bind:this={hexInput}
            value={hexText}
            oninput={(e) => onHexInput((e.currentTarget as HTMLInputElement).value)}
            onblur={onHexBlur}
            onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); onHexBlur(); } }}
          />
          <span class="cd-preview" style="--swatch: {cssRgba(pickedHex ? picked : { ...picked, a: 1 })}" aria-hidden="true"></span>
          <button class="cd-back text-btn" type="button" aria-label="Back to the palette" data-testid="color-dialog-back" onclick={backToPalette}>Back</button>
        </div>
      </div>
    {/if}
  </div>
  {#snippet actions()}
    <button class="pill" type="button" data-testid="color-dialog-cancel" onclick={onCancel}>Cancel</button>
    <button class="pill suggested" type="button" data-testid="color-dialog-select" onclick={() => commit(page === 'editor')}>Select</button>
  {/snippet}
</Dialog>

<style>
  .cd { display: flex; flex-direction: column; gap: 10px; min-width: 0; }
  /* GTK's colour chooser is 484 px wide with the grid inset 12 px: beats the
     dialog's own 16 px body padding so 9 columns of 48 px swatches fit. */
  :global(.dialog-color .dialog-body) { padding-left: 10px; padding-right: 10px; }

  /* Nine columns, five shades each: 48 x 32 px swatches, 4 px between columns,
     2 px between shades, 4 px outer margin — the GTK colour chooser grid.
     Only the outer corners of the whole grid are rounded. */
  .cd-grid {
    display: grid;
    grid-template-columns: repeat(9, minmax(0, 1fr));
    grid-auto-rows: 32px;
    column-gap: 4px;
    row-gap: 2px;
    width: 100%;
    padding: 4px;
    user-select: none;
  }
  .cd-col { display: contents; }
  .cd-swatch {
    position: relative;
    display: block;
    width: 100%;
    height: 32px;
    min-height: 32px;
    padding: 0;
    border: 0;
    background: var(--swatch);
    cursor: pointer;
    outline-offset: -3px;
  }
  .cd-swatch[data-corner~='tl'] { border-top-left-radius: 10px; }
  .cd-swatch[data-corner~='tr'] { border-top-right-radius: 10px; }
  .cd-swatch[data-corner~='bl'] { border-bottom-left-radius: 10px; }
  .cd-swatch[data-corner~='br'] { border-bottom-right-radius: 10px; }
  .cd-swatch:hover { filter: brightness(0.94); }
  .cd-swatch:active { filter: brightness(0.86); }
  .cd-swatch.selected { box-shadow: inset 0 0 0 2px var(--on-swatch, #fff); }
  .cd-check {
    position: absolute;
    inset: 0;
    display: flex;
    align-items: center;
    justify-content: center;
    color: var(--on-swatch, #fff);
    pointer-events: none;
  }

  .cd-custom-title { margin: 4px 0 0; padding: 0 4px; font-size: 0.9rem; font-weight: 700; }
  /* One row: the + button, then up to eight custom colours; it scrolls
     sideways on a very narrow phone instead of wrapping. */
  .cd-custom-row {
    display: flex;
    flex-wrap: nowrap;
    align-items: center;
    gap: 6px;
    padding: 0 4px 2px;
    overflow-x: auto;
    scrollbar-width: none;
    min-height: 36px;
  }
  .cd-custom-row::-webkit-scrollbar { display: none; }
  .cd-plus {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    flex: 0 0 auto;
    width: 34px;
    height: 34px;
    padding: 0;
    border: 1px solid var(--border);
    border-radius: 9px;
    background: var(--button-bg);
    color: var(--text);
    cursor: pointer;
    transition: background var(--normal) var(--ease);
  }
  .cd-plus:hover { background: var(--button-hover); }
  .cd-custom {
    position: relative;
    flex: 0 0 auto;
    width: 34px;
    height: 34px;
    padding: 0;
    border: 1px solid var(--swatch-border);
    border-radius: 6px;
    background:
      linear-gradient(var(--swatch), var(--swatch)),
      repeating-conic-gradient(rgb(128 128 128 / 35%) 0 25%, transparent 0 50%) 0 0 / 12px 12px,
      var(--surface);
    cursor: pointer;
  }
  .cd-custom:hover { filter: brightness(0.94); }
  .cd-custom.selected { box-shadow: 0 0 0 2px var(--accent); }
  .cd-custom .cd-check { color: var(--on-swatch, #fff); text-shadow: 0 0 2px rgb(0 0 0 / 45%); }

  /* ---- The editor page ---- */
  .cd-editor { display: flex; flex-direction: column; gap: 14px; }
  .cd-edit-top { display: flex; gap: 10px; align-items: stretch; }
  .cd-square {
    position: relative;
    flex: 1 1 auto;
    height: 150px;
    border-radius: 10px;
    background:
      linear-gradient(to top, #000, transparent),
      linear-gradient(to right, #fff, transparent),
      var(--hue, hsl(0, 100%, 50%));
    cursor: crosshair;
    touch-action: none;
    outline-offset: 3px;
  }
  .cd-square-knob {
    position: absolute;
    width: 14px;
    height: 14px;
    margin: -7px 0 0 -7px;
    border-radius: 50%;
    border: 2px solid #fff;
    box-shadow: 0 0 0 1px rgb(0 0 0 / 40%), inset 0 0 0 1px rgb(0 0 0 / 20%);
    pointer-events: none;
  }
  .cd-dropper {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 40px;
    padding: 0;
    border: 1px solid var(--border);
    border-radius: 10px;
    background: transparent;
    color: var(--text);
    cursor: pointer;
  }
  .cd-dropper:hover { background: var(--hover); }

  /* Label and bar in one grid: the bars of both rows start and end at the same
     place, whatever the label says (GTK's GtkColorChooser aligns them the same). */
  .cd-slider-row {
    display: grid;
    grid-template-columns: minmax(0, 1fr);
    gap: 6px;
    padding: 0;
  }
  .cd-slider-label { font-size: 0.82rem; color: var(--text-dim); }
  .cd-alpha-value { color: var(--text); font-variant-numeric: tabular-nums; }
  /* Room for the knob at both ends: the same inset on both bars, so their ends line up */
  .cd-slider {
    position: relative;
    width: auto;
    margin: 0 8px;
    height: 18px;
    border-radius: 9px;
    cursor: pointer;
    touch-action: none;
  }
  .cd-hue {
    background: linear-gradient(to right,
      hsl(0, 100%, 50%), hsl(60, 100%, 50%), hsl(120, 100%, 50%), hsl(180, 100%, 50%),
      hsl(240, 100%, 50%), hsl(300, 100%, 50%), hsl(360, 100%, 50%));
  }
  .cd-alpha {
    background:
      linear-gradient(to right, transparent, var(--opaque, #3584e4)),
      repeating-conic-gradient(rgb(128 128 128 / 35%) 0 25%, transparent 0 50%) 0 0 / 10px 10px,
      var(--surface);
    border: 1px solid var(--swatch-border);
  }
  .cd-slider-knob {
    position: absolute;
    top: 50%;
    width: 16px;
    height: 16px;
    margin: -8px 0 0 -8px;
    border-radius: 50%;
    background: #fff;
    box-shadow: 0 0 0 1px rgb(0 0 0 / 35%), 0 1px 3px rgb(0 0 0 / 30%);
    pointer-events: none;
  }

  .cd-hex-row { display: flex; align-items: center; gap: 8px; }
  .cd-hex-label { font-size: 0.82rem; color: var(--text-dim); flex: 0 0 auto; }
  .cd-hex { flex: 1 1 auto; min-width: 0; font-family: ui-monospace, 'SF Mono', Menlo, Consolas, monospace; font-size: 0.82rem; }
  .cd-hex.error { border-color: var(--danger); box-shadow: 0 0 0 2px var(--danger-soft); }
  .cd-preview { width: 30px; height: 30px; border-radius: 8px; border: 1px solid var(--swatch-border); background: var(--swatch); flex: 0 0 auto; }
  .cd-back { flex: 0 0 auto; }

  /* Fingers need larger targets; nine columns still fit a 360 px phone. */
  @media (hover: none) and (pointer: coarse) {
    .cd-swatch { height: 36px; min-height: 36px; }
    .cd-plus, .cd-custom { width: var(--tap, 44px); height: var(--tap, 44px); }
    .cd-custom-row { min-height: var(--tap, 44px); }
    .cd-dropper { width: var(--tap, 44px); }
    .cd-slider { height: 30px; margin: 0 12px; }
    .cd-slider-knob { width: 24px; height: 24px; margin: -12px 0 0 -12px; }
    .cd-back { min-height: var(--tap, 44px); }
    .cd-square { height: 170px; }
    .cd-hex { min-height: var(--tap, 44px); }
  }
</style>
