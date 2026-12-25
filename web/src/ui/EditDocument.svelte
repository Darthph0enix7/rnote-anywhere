<script lang="ts">
  // The Page Format and Document cards of the settings panel: width, height,
  // dpi, orientation, presets, layout, page colours, pattern and borders.
  import { ui, toast, setPref } from './state.svelte';
  import type { EngineConfig } from '../editor/config';
  import { PRESETS, presetSize, detectPreset } from './pages';
  import { clampNumber, parseNumber } from './pens';
  import { solidHex, parseHex } from './palette';
  import type { Color } from '../editor/background';

  interface Props {
    mode: 'page' | 'document';
    onChangeConfig: (next: EngineConfig) => void;
  }
  let { mode }: Props = $props();

  const doc = $derived(ui.document.v);
  const hasDoc = $derived(doc !== null);

  let widthText = $state('');
  let heightText = $state('');
  let dpiText = $state('');
  let pwText = $state('');
  let phText = $state('');
  let patWText = $state('');
  let presetId = $state('custom');
  let orientation = $state<'portrait' | 'landscape'>('portrait');

  $effect(() => {
    const d = doc;
    if (!d) return;
    if (document.activeElement?.tagName !== 'INPUT') {
      widthText = String(d.format.width);
      heightText = String(d.format.height);
      dpiText = String(d.format.dpi);
      pwText = String(Math.round(d.background.pattern_size[0]));
      phText = String(Math.round(d.background.pattern_size[1]));
      patWText = String(d.background.pattern_width ?? 1);
    }
    presetId = detectPreset(d.format.width, d.format.height, d.format.dpi);
    orientation = d.format.orientation;
  });

  function change(fn: (d: import('../editor/background').DocumentConfig) => void): void {
    ui.onDocumentChange?.(fn);
  }

  function commitSize(): void {
    if (!doc) return;
    const w = clampNumber(Math.round(parseNumber(widthText) ?? doc.format.width), 1, 30000);
    const h = clampNumber(Math.round(parseNumber(heightText) ?? doc.format.height), 1, 30000);
    widthText = String(w);
    heightText = String(h);
    change((d) => { d.format.width = w; d.format.height = h; });
  }
  function commitDpi(): void {
    if (!doc) return;
    const v = clampNumber(Math.round(parseNumber(dpiText) ?? doc.format.dpi), 1, 5000);
    dpiText = String(v);
    change((d) => { d.format.dpi = v; });
  }
  function choosePreset(id: string): void {
    presetId = id;
    if (id === 'custom') return;
    const [w, h] = presetSize(id as import('./pages').FormatPreset, orientation, doc?.format.dpi ?? 96);
    widthText = String(w);
    heightText = String(h);
    change((d) => { d.format.width = w; d.format.height = h; });
  }
  function setOrientation(next: 'portrait' | 'landscape'): void {
    orientation = next;
    if (!doc) return;
    const w = doc.format.width;
    const h = doc.format.height;
    widthText = String(h);
    heightText = String(w);
    change((d) => { d.format.orientation = next; d.format.width = h; d.format.height = w; });
  }
  function onWidthInput(e: Event): void { widthText = (e.currentTarget as HTMLInputElement).value; }
  function onHeightInput(e: Event): void { heightText = (e.currentTarget as HTMLInputElement).value; }
  function onDpiInput(e: Event): void { dpiText = (e.currentTarget as HTMLInputElement).value; }

  function setColor(which: 'border' | 'page' | 'pattern', hex: string): void {
    const v = parseHex(hex);
    if (!v) return;
    change((d) => {
      if (which === 'border') { d.format.border_color = { ...d.format.border_color, ...v }; }
      else if (which === 'page') { d.background.color = { r: v.r, g: v.g, b: v.b, a: 1 }; }
      else { d.background.pattern_color = { ...d.background.pattern_color, ...v }; }
    });
  }
  function setPattern(pattern: import('../editor/background').Pattern): void {
    change((d) => { d.background.pattern = pattern; });
  }
  function setLayout(layout: import('../editor/background').Layout): void {
    change((d) => { d.layout = layout; });
  }
  function commitPatternSize(): void {
    if (!doc) return;
    const w = clampNumber(Math.round(parseNumber(pwText) ?? doc.background.pattern_size[0]), 1, 128);
    const h = clampNumber(Math.round(parseNumber(phText) ?? doc.background.pattern_size[1]), 1, 128);
    pwText = String(w);
    phText = String(h);
    change((d) => { d.background.pattern_size = [w, h]; });
  }
  function commitPatternWidth(): void {
    if (!doc) return;
    const v = clampNumber(parseNumber(patWText) ?? (doc.background.pattern_width ?? 1), 0.25, 4);
    patWText = String(v);
    change((d) => { d.background.pattern_width = v; });
  }
  function toggleBorders(on: boolean): void { change((d) => { d.format.show_borders = on; }); }
  function toggleOrigin(on: boolean): void { change((d) => { d.format.show_origin_indicator = on; }); }
  function invertColors(): void {
    change((d) => {
      const inv = (c: Color) => ({ r: 1 - c.r, g: 1 - c.g, b: 1 - c.b, a: c.a });
      d.background.color = inv(d.background.color);
      d.background.pattern_color = inv(d.background.pattern_color);
      d.format.border_color = inv(d.format.border_color);
      if (d.background.color.a === 0 && d.format.border_color.a === 0) d.background.color = { r: 1, g: 1, b: 1, a: 1 };
    });
  }
  function saveFormatPreset(): void {
    if (!doc) return;
    setPref('formatPreset', { width: doc.format.width, height: doc.format.height, dpi: doc.format.dpi });
    toast('The page format was remembered as a preset.');
  }
  function restoreFormatPreset(): void {
    const p = ui.prefs.v.formatPreset;
    if (!p) { toast('There is no page preset yet.'); return; }
    widthText = String(p.width); heightText = String(p.height); dpiText = String(p.dpi);
    change((d) => { d.format.width = p.width; d.format.height = p.height; d.format.dpi = p.dpi; });
    toast('The page format preset was applied.');
  }
  function saveDocPreset(): void {
    if (!doc) return;
    setPref('documentPreset', JSON.parse(JSON.stringify({ ...doc, format: { ...doc.format, width: 0, height: 0 } })));
    toast('The page look was remembered as a preset.');
  }
  function restoreDocPreset(): void {
    const p = ui.prefs.v.documentPreset;
    if (!p) { toast('There is no page look preset yet.'); return; }
    change((d) => {
      const src = p as unknown as import('../editor/background').DocumentConfig;
      if (src.background) d.background = { ...d.background, ...src.background };
      if (src.layout) d.layout = src.layout;
      if (src.format) {
        d.format.border_color = src.format.border_color;
        d.format.show_borders = src.format.show_borders;
        d.format.show_origin_indicator = src.format.show_origin_indicator;
      }
    });
  }
  function revert(): void {
    if (!doc) return;
    widthText = String(doc.format.width);
    heightText = String(doc.format.height);
    dpiText = String(doc.format.dpi);
    presetId = detectPreset(doc.format.width, doc.format.height, doc.format.dpi);
  }
</script>

{#if mode === 'page'}
  <div class="sp-body" data-testid="page-format-panel">
    <div class="row-buttons">
      <button class="btn" type="button" data-testid="format-save-preset" onclick={saveFormatPreset} disabled={!hasDoc}>Save as Preset</button>
      <button class="btn" type="button" data-testid="format-restore-preset" onclick={restoreFormatPreset} disabled={!ui.prefs.v.formatPreset}>Restore Preset</button>
    </div>
    <div class="row"><span class="row-name">Format</span>
      <select class="input" value={presetId} data-testid="format-select" onchange={(e) => choosePreset((e.currentTarget as HTMLSelectElement).value)}>
        {#each PRESETS as p (p.id)}<option value={p.id}>{p.label}</option>{/each}
        <option value="custom">Custom</option>
      </select></div>
    <div class="row"><span class="row-name">Orientation</span>
      <div class="seg" role="group" aria-label="Orientation">
        <button class="seg-btn" class:on={orientation === 'portrait'} type="button" data-testid="orientation-portrait" onclick={() => setOrientation('portrait')}>Portrait</button>
        <button class="seg-btn" class:on={orientation === 'landscape'} type="button" data-testid="orientation-landscape" onclick={() => setOrientation('landscape')}>Landscape</button>
      </div></div>
    <div class="row"><span class="row-name">Width (px)</span>
      <input class="input input-num" type="text" inputmode="numeric" data-testid="format-width" disabled={presetId !== 'custom'} value={widthText} oninput={onWidthInput} onchange={commitSize} /></div>
    <div class="row"><span class="row-name">Height (px)</span>
      <input class="input input-num" type="text" inputmode="numeric" data-testid="format-height" disabled={presetId !== 'custom'} value={heightText} oninput={onHeightInput} onchange={commitSize} /></div>
    <div class="row"><span class="row-name">Dpi</span>
      <input class="input input-num" type="text" inputmode="numeric" data-testid="format-dpi" value={dpiText} oninput={onDpiInput} onchange={commitDpi} /></div>
    <div class="row-buttons">
      <button class="btn" type="button" data-testid="format-revert" onclick={revert}>Revert</button>
    </div>
  </div>
{:else}
  <div class="sp-body" data-testid="document-panel">
    {#if !hasDoc}<p class="muted">Open a note to change its page.</p>{/if}
    <div class="row-buttons">
      <button class="btn" type="button" data-testid="doc-save-preset" onclick={saveDocPreset} disabled={!hasDoc}>Save as Preset</button>
      <button class="btn" type="button" data-testid="doc-restore-preset" onclick={restoreDocPreset} disabled={!doc}>Restore Preset</button>
    </div>
    <div class="row"><span class="row-name">Document Layout</span>
      <select class="input" value={doc?.layout ?? 'infinite'} disabled={!hasDoc} data-testid="layout-select" onchange={(e) => setLayout((e.currentTarget as HTMLSelectElement).value as import('../editor/background').Layout)}>
        <option value="fixed_size">Fixed Size</option>
        <option value="continuous_vertical">Continuous Vertical</option>
        <option value="semi_infinite">Semi Infinite</option>
        <option value="infinite">Infinite</option>
      </select></div>
    <label class="row"><span class="row-name">Show Format Borders</span>
      <input type="checkbox" role="switch" checked={doc?.format.show_borders ?? true} data-testid="show-borders" onchange={(e) => toggleBorders((e.currentTarget as HTMLInputElement).checked)} /></label>
    <div class="row"><span class="row-name">Format Border Color</span>
      <input class="color-input" type="color" disabled={!doc || !doc.format.show_borders} value={doc ? solidHex(doc.format.border_color) : '#d5d7db'} data-testid="border-color" oninput={(e) => setColor('border', (e.currentTarget as HTMLInputElement).value)} /></div>
    <div class="row"><span class="row-name">Pattern</span>
      <select class="input" value={doc?.background.pattern ?? 'dots'} disabled={!hasDoc} data-testid="pattern-select" onchange={(e) => setPattern((e.currentTarget as HTMLSelectElement).value as import('../editor/background').Pattern)}>
        <option value="none">None</option><option value="lines">Lines</option><option value="grid">Grid</option>
        <option value="dots">Dots</option><option value="isometric_grid">Isometric Grid</option><option value="isometric_dots">Isometric Dots</option>
      </select></div>
    <div class="row"><span class="row-name">Background Colour</span>
      <input class="color-input" type="color" disabled={!doc} value={doc ? solidHex(doc.background.color) : '#ffffff'} data-testid="bg-color" oninput={(e) => setColor('page', (e.currentTarget as HTMLInputElement).value)} /></div>
    <div class="row"><span class="row-name">Pattern Colour</span>
      <input class="color-input" type="color" disabled={!doc} value={doc ? solidHex(doc.background.pattern_color) : '#ccd9e6'} data-testid="pattern-color" oninput={(e) => setColor('pattern', (e.currentTarget as HTMLInputElement).value)} /></div>
    <div class="row"><span class="row-name">Pattern Thickness</span>
      <input class="input input-num" type="text" inputmode="decimal" disabled={!hasDoc || doc?.background.pattern === 'none'} data-testid="pattern-width" value={patWText} oninput={(e) => (patWText = (e.currentTarget as HTMLInputElement).value)} onchange={commitPatternWidth} /></div>
    <div class="row"><span class="row-name">Pattern Height</span>
      <input class="input input-num" type="text" inputmode="numeric" disabled={!hasDoc || doc?.background.pattern === 'none'} data-testid="pattern-height" value={phText} oninput={(e) => (phText = (e.currentTarget as HTMLInputElement).value)} onchange={commitPatternSize} /></div>
    <div class="row"><span class="row-name">Pattern Width</span>
      <input class="input input-num" type="text" inputmode="numeric" disabled={!hasDoc || !(doc?.background.pattern === 'grid' || doc?.background.pattern === 'dots')} data-testid="pattern-size-w" value={pwText} oninput={(e) => (pwText = (e.currentTarget as HTMLInputElement).value)} onchange={commitPatternSize} /></div>
    <label class="row"><span class="row-name">Show Origin Indicator</span>
      <input type="checkbox" role="switch" checked={doc?.format.show_origin_indicator ?? true} data-testid="show-origin" onchange={(e) => toggleOrigin((e.currentTarget as HTMLInputElement).checked)} /></label>
    <div class="row"><span class="row-name">Invert Color Brightness</span>
      <button class="btn" type="button" data-testid="invert-colors" onclick={invertColors} disabled={!hasDoc}>Invert</button></div>
  </div>
{/if}

<style>
  .sp-body { padding: 2px 6px 8px; display: flex; flex-direction: column; gap: 2px; }
  .row { display: flex; align-items: center; justify-content: space-between; gap: 10px; min-height: 44px; padding: 4px 6px; border-radius: 9px; }
  .row:hover { background: var(--hover); }
  /* Labels keep the room they need; a control beside one takes less than half the row. */
  .row-name { font-size: 0.86rem; flex: 1 1 auto; min-width: 0; overflow-wrap: break-word; }
  .row > .input, .row > select.input { flex: 0 0 auto; max-width: 42%; min-width: 0; }
  .row > .input-num { width: 84px; }
  .row input[type='checkbox'] { position: relative; width: 40px; height: 24px; min-width: 40px; appearance: none; -webkit-appearance: none; background: var(--switch-bg); border-radius: 999px; cursor: pointer; flex: 0 0 auto; margin: 0; }
  .row input[type='checkbox']::after { content: ''; position: absolute; top: 3px; left: 3px; width: 18px; height: 18px; border-radius: 50%; background: #fff; }
  .row input[type='checkbox']:checked { background: var(--accent); }
  .row input[type='checkbox']:checked::after { transform: translateX(16px); }
  .row-buttons { display: flex; flex-wrap: wrap; gap: 6px; padding: 6px 4px; }
  .seg { display: inline-flex; border: 1px solid var(--border); border-radius: 9px; overflow: hidden; }
  .seg-btn { min-height: 36px; padding: 4px 10px; border: 0; background: var(--surface); color: var(--text); font: inherit; font-size: 0.8rem; cursor: pointer; }
  .seg-btn.on { background: var(--accent-soft); color: var(--accent-strong); font-weight: 600; }
  .input-num { width: 84px; text-align: center; }
  @media (hover: none) and (pointer: coarse) { .seg-btn { min-height: 44px; } }
</style>
