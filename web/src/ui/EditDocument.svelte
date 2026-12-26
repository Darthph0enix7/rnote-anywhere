<script lang="ts">
  // The Page Format and Document groups of the settings panel, after desktop Rnote
  // (crates/rnote-ui/data/ui/settingspanel.ui, settingspanel/mod.rs).
  //
  // Changes to the page format (size, orientation, dpi) are only applied to the note with Apply,
  // and Revert throws them away, as on desktop. Everything in the Document group acts at once.
  import { untrack } from 'svelte';
  import { ui, setPref, toast } from './state.svelte';
  import { PRESETS, detectPreset, orientationOf, type FormatPreset } from './pages';
  import type { Color, DocumentConfig, Layout, Pattern } from '../editor/background';
  import { clampNumber } from './pens';
  import { solidHex } from './palette';
  import Icon from './Icon.svelte';
  import ColorDialog from './ColorDialog.svelte';
  import Dropdown, { type DropdownOption } from './settings/Dropdown.svelte';
  import SpinRow from './settings/SpinRow.svelte';
  import UnitEntry from './settings/UnitEntry.svelte';
  import { MM_IN_INCH, roundPx, type MeasureUnit } from './settings/measure';
  import { applyDocumentPreset, documentPresetOf, formatPresetOf, isFormatPreset, type FormatPresetData } from './settings/presets';

  interface Props {
    mode: 'page' | 'document';
  }
  let { mode }: Props = $props();

  const doc = $derived(ui.document.v);
  const hasDoc = $derived(doc !== null);

  function change(fn: (d: DocumentConfig) => void): void {
    ui.onDocumentChange?.(fn);
  }

  // ---- Page Format ----------------------------------------------------------

  const FORMAT_OPTIONS: DropdownOption[] = [...PRESETS.map((p) => ({ id: p.id as string, label: p.label }))];

  // The format being edited. It is applied to the note with Apply.
  let widthPx = $state(1123);
  let heightPx = $state(1587);
  let dpi = $state(96);
  let presetId = $state<FormatPreset>('custom');
  let unitW = $state<MeasureUnit>('px');
  let unitH = $state<MeasureUnit>('px');
  const orientation = $derived<'portrait' | 'landscape'>(widthPx <= heightPx ? 'portrait' : 'landscape');

  // Take the format of the note when it changed from outside (another note, undo, a restore)
  let lastFormat = '';
  $effect(() => {
    const f = doc?.format;
    if (!f) return;
    const key = f.width + ',' + f.height + ',' + f.dpi;
    untrack(() => {
      if (key === lastFormat) return;
      lastFormat = key;
      widthPx = f.width;
      heightPx = f.height;
      dpi = f.dpi;
      presetId = detectPreset(f.width, f.height, f.dpi);
    });
  });

  function choosePreset(id: string): void {
    const next = id as FormatPreset;
    presetId = next;
    const info = PRESETS.find((p) => p.id === next);
    if (!info || !info.mm) return;
    // Presets are set in millimetres in the unit entries, as desktop does. The pixels keep the
    // exact size, so that the millimetres stay whole when the dpi changes.
    const w = (info.mm[0] / MM_IN_INCH) * dpi;
    const h = (info.mm[1] / MM_IN_INCH) * dpi;
    widthPx = orientation === 'portrait' ? w : h;
    heightPx = orientation === 'portrait' ? h : w;
    unitW = 'mm';
    unitH = 'mm';
  }

  function setOrientation(next: 'portrait' | 'landscape'): void {
    if (orientation === next) return;
    const w = widthPx;
    widthPx = heightPx;
    heightPx = w;
  }

  function onWidthPx(px: number): void {
    widthPx = roundPx(px);
    updatePreset();
  }
  function onHeightPx(px: number): void {
    heightPx = roundPx(px);
    updatePreset();
  }
  function updatePreset(): void {
    // A size that no longer fits the chosen format becomes Custom
    presetId = detectPreset(widthPx, heightPx, dpi);
  }
  function onDpi(value: number): void {
    dpi = clampNumber(Math.round(value), 1, 5000);
    updatePreset();
  }

  function applyFormat(): void {
    if (!doc) return;
    const next = { width: widthPx, height: heightPx, dpi };
    lastFormat = next.width + ',' + next.height + ',' + next.dpi;
    change((d) => {
      d.format.width = next.width;
      d.format.height = next.height;
      d.format.dpi = next.dpi;
      d.format.orientation = orientationOf(next.width, next.height);
    });
  }

  function revertFormat(): void {
    if (!doc) return;
    widthPx = doc.format.width;
    heightPx = doc.format.height;
    dpi = doc.format.dpi;
    // Desktop reverts the format choice to Custom; the size stays that of the note
    presetId = 'custom';
  }

  function saveFormatPreset(): void {
    if (!doc) return;
    setPref('formatPreset', formatPresetOf(doc));
    toast('The page format was saved as the preset for new notes.');
  }

  function restoreFormatPreset(): void {
    const stored = ui.prefs.v.formatPreset;
    if (!stored) {
      toast('There is no page format preset yet.');
      return;
    }
    const preset = stored as unknown as FormatPresetData;
    if (!isFormatPreset(preset)) return;
    widthPx = preset.width;
    heightPx = preset.height;
    dpi = preset.dpi;
    presetId = detectPreset(preset.width, preset.height, preset.dpi);
    lastFormat = preset.width + ',' + preset.height + ',' + preset.dpi;
    change((d) => {
      d.format.width = preset.width;
      d.format.height = preset.height;
      d.format.dpi = preset.dpi;
      d.format.orientation = orientationOf(preset.width, preset.height);
    });
    toast('The page format preset was restored.');
  }

  // ---- Document ---------------------------------------------------------------

  const LAYOUT_OPTIONS: DropdownOption[] = [
    { id: 'fixed_size', label: 'Fixed Size' },
    { id: 'continuous_vertical', label: 'Continuous Vertical' },
    { id: 'semi_infinite', label: 'Semi Infinite' },
    { id: 'infinite', label: 'Infinite' },
  ];

  const PATTERN_OPTIONS: DropdownOption[] = [
    { id: 'none', label: 'None' },
    { id: 'lines', label: 'Lines' },
    { id: 'grid', label: 'Grid' },
    { id: 'dots', label: 'Dots' },
    { id: 'isometric_grid', label: 'Isometric Grid' },
    { id: 'isometric_dots', label: 'Isometric Dots' },
  ];

  const pattern = $derived<Pattern>(doc?.background.pattern ?? 'dots');
  // Like desktop: no pattern disables width and height; lines disables width; the isometric
  // patterns also disable width; grid and dots enable both.
  const widthEnabled = $derived(pattern === 'grid' || pattern === 'dots');
  const heightEnabled = $derived(pattern !== 'none');
  const thicknessEnabled = $derived(pattern !== 'none');

  function setLayout(layout: string): void {
    change((d) => { d.layout = layout as Layout; });
  }
  function setPattern(next: string): void {
    change((d) => { d.background.pattern = next as Pattern; });
  }
  function setShowBorders(on: boolean): void { change((d) => { d.format.show_borders = on; }); }
  function setShowOrigin(on: boolean): void { change((d) => { d.format.show_origin_indicator = on; }); }
  function setPatternSize(index: 0 | 1, px: number): void {
    change((d) => {
      const size: [number, number] = [d.background.pattern_size[0], d.background.pattern_size[1]];
      size[index] = roundPx(clampNumber(px, 1, 128));
      d.background.pattern_size = size;
    });
  }
  function setPatternThickness(value: number): void {
    change((d) => { d.background.pattern_width = clampNumber(value, 0.25, 4); });
  }
  function invertColors(): void {
    change((d) => {
      const inv = (c: Color) => ({ r: 1 - c.r, g: 1 - c.g, b: 1 - c.b, a: c.a });
      d.background.color = inv(d.background.color);
      d.background.pattern_color = inv(d.background.pattern_color);
      d.format.border_color = inv(d.format.border_color);
      if (d.background.color.a === 0 && d.format.border_color.a === 0) d.background.color = { r: 1, g: 1, b: 1, a: 1 };
    });
  }

  // Colours, chosen in the colour dialog of the app
  let picking = $state<'border' | 'page' | 'pattern' | null>(null);
  const PICK_TITLE = { border: 'Format Border Color', page: 'Background Color', pattern: 'Pattern Color' } as const;

  function colorOf(which: 'border' | 'page' | 'pattern'): Color {
    if (!doc) return { r: 1, g: 1, b: 1, a: 1 };
    if (which === 'border') return doc.format.border_color;
    if (which === 'page') return doc.background.color;
    return doc.background.pattern_color;
  }

  function setColor(which: 'border' | 'page' | 'pattern', color: Color): void {
    picking = null;
    change((d) => {
      if (which === 'border') d.format.border_color = { ...color, a: color.a };
      else if (which === 'page') d.background.color = { r: color.r, g: color.g, b: color.b, a: 1 };
      else d.background.pattern_color = { ...color };
    });
  }

  function swatch(color: Color): string {
    return 'background: ' + solidHex(color);
  }

  function saveDocPreset(): void {
    if (!doc) return;
    setPref('documentPreset', documentPresetOf(doc) as unknown as Record<string, unknown>);
    toast('The document look was saved as the preset for new notes.');
  }
  function restoreDocPreset(): void {
    const preset = ui.prefs.v.documentPreset;
    if (!preset) {
      toast('There is no document look preset yet.');
      return;
    }
    change((d) => applyDocumentPreset(d, preset as unknown as import('./settings/presets').DocumentPresetData));
    toast('The document look preset was restored.');
  }
</script>

{#if mode === 'page'}
  <section class="group" data-testid="page-format-group">
    <div class="group-head">
      <h2 class="group-title">Page Format</h2>
      <button class="icon-btn" type="button" aria-label="Save as Preset" title="Save as Preset" data-testid="format-save-preset" onclick={saveFormatPreset} disabled={!hasDoc}>
        <Icon name="save" size={18} />
      </button>
      <button class="icon-btn" type="button" aria-label="Restore From Preset" title="Restore From Preset" data-testid="format-restore-preset" onclick={restoreFormatPreset} disabled={!hasDoc || !isFormatPreset(ui.prefs.v.formatPreset)}>
        <Icon name="restore" size={18} />
      </button>
    </div>
    <div class="boxed" data-testid="page-format-panel">
      <div class="boxed-row">
        <span class="texts"><span class="title">Format</span><span class="subtitle">Choose a format</span></span>
        <Dropdown value={presetId} options={FORMAT_OPTIONS} onChange={choosePreset} label="Format" testid="format-select" disabled={!hasDoc} />
      </div>
      <div class="boxed-row">
        <span class="texts"><span class="title">Orientation</span><span class="subtitle">Set the format orientation</span></span>
        <div class="linked" role="group" aria-label="Orientation">
          <button class="pill" type="button" aria-pressed={orientation === 'portrait'} data-testid="orientation-portrait" disabled={!hasDoc} onclick={() => setOrientation('portrait')}>Portrait</button>
          <button class="pill" type="button" aria-pressed={orientation === 'landscape'} data-testid="orientation-landscape" disabled={!hasDoc} onclick={() => setOrientation('landscape')}>Landscape</button>
        </div>
      </div>
      <div class="boxed-row">
        <span class="texts"><span class="title">Width</span><span class="subtitle">Set the format width</span></span>
        <UnitEntry valuePx={widthPx} dpi={dpi} minPx={1} maxPx={30000} bind:unit={unitW} label="Width" testid="format-width" disabled={!hasDoc || presetId !== 'custom'} onChangePx={onWidthPx} />
      </div>
      <div class="boxed-row">
        <span class="texts"><span class="title">Height</span><span class="subtitle">Set the format height</span></span>
        <UnitEntry valuePx={heightPx} dpi={dpi} minPx={1} maxPx={30000} bind:unit={unitH} label="Height" testid="format-height" disabled={!hasDoc || presetId !== 'custom'} onChangePx={onHeightPx} />
      </div>
      <div class="boxed-row">
        <span class="texts"><span class="title">Dpi</span><span class="subtitle">Set the Dpi (dots per inch). Defaults to 96.</span></span>
        <SpinRow value={dpi} min={1} max={5000} step={1} digits={0} label="Dpi" testid="format-dpi" disabled={!hasDoc} onChange={onDpi} />
      </div>
      <div class="boxed-row apply-row">
        <button class="pill" type="button" data-testid="format-revert" disabled={!hasDoc} onclick={revertFormat}>Revert</button>
        <span class="apply-gap"></span>
        <button class="pill suggested" type="button" data-testid="format-apply" disabled={!hasDoc} onclick={applyFormat}>Apply</button>
      </div>
    </div>
  </section>
{:else}
  <section class="group" data-testid="document-group">
    <div class="group-head">
      <h2 class="group-title">Document</h2>
      <button class="icon-btn" type="button" aria-label="Save as Preset" title="Save as Preset" data-testid="doc-save-preset" onclick={saveDocPreset} disabled={!hasDoc}>
        <Icon name="save" size={18} />
      </button>
      <button class="icon-btn" type="button" aria-label="Restore From Preset" title="Restore From Preset" data-testid="doc-restore-preset" onclick={restoreDocPreset} disabled={!hasDoc || !ui.prefs.v.documentPreset}>
        <Icon name="restore" size={18} />
      </button>
    </div>
    <div class="boxed" data-testid="document-panel">
      <div class="boxed-row">
        <span class="texts"><span class="title">Document Layout</span><span class="subtitle">Set the document layout</span></span>
        <Dropdown value={doc?.layout ?? 'infinite'} options={LAYOUT_OPTIONS} onChange={setLayout} label="Document Layout" testid="layout-select" disabled={!hasDoc} />
      </div>
      <label class="boxed-row">
        <span class="texts"><span class="title">Show Format Borders</span><span class="subtitle">Set whether the format borders are shown</span></span>
        <input class="switch" type="checkbox" role="switch" checked={doc?.format.show_borders ?? true} disabled={!hasDoc} data-testid="show-borders" onchange={(e) => setShowBorders((e.currentTarget as HTMLInputElement).checked)} />
      </label>
      <div class="boxed-row">
        <span class="texts"><span class="title">Format Border Color</span><span class="subtitle">Set the format border color</span></span>
        <button class="swatch" type="button" aria-label="Format Border Color" title="Format Border Color" data-testid="border-color" disabled={!hasDoc || !doc?.format.show_borders} style={swatch(colorOf('border'))} onclick={() => (picking = 'border')}></button>
      </div>
      <div class="boxed-row">
        <span class="texts"><span class="title">Color</span><span class="subtitle">Set the background color</span></span>
        <button class="swatch" type="button" aria-label="Background Color" title="Background Color" data-testid="bg-color" disabled={!hasDoc} style={swatch(colorOf('page'))} onclick={() => (picking = 'page')}></button>
      </div>
      <div class="boxed-row">
        <span class="texts"><span class="title">Pattern</span><span class="subtitle">Choose a background pattern</span></span>
        <Dropdown value={pattern} options={PATTERN_OPTIONS} onChange={setPattern} label="Pattern" testid="pattern-select" disabled={!hasDoc} />
      </div>
      <div class="boxed-row">
        <span class="texts"><span class="title">Pattern Color</span><span class="subtitle">Set the background pattern color</span></span>
        <button class="swatch" type="button" aria-label="Pattern Color" title="Pattern Color" data-testid="pattern-color" disabled={!hasDoc} style={swatch(colorOf('pattern'))} onclick={() => (picking = 'pattern')}></button>
      </div>
      <div class="boxed-row">
        <span class="texts"><span class="title">Pattern Width</span><span class="subtitle">Set the background pattern width</span></span>
        <UnitEntry valuePx={doc?.background.pattern_size[0] ?? 32} dpi={doc?.format.dpi ?? 96} minPx={1} maxPx={128} label="Pattern Width" testid="pattern-size-w" disabled={!hasDoc || !widthEnabled} onChangePx={(px) => setPatternSize(0, px)} />
      </div>
      <div class="boxed-row">
        <span class="texts"><span class="title">Pattern Height</span><span class="subtitle">Set the background pattern height</span></span>
        <UnitEntry valuePx={doc?.background.pattern_size[1] ?? 32} dpi={doc?.format.dpi ?? 96} minPx={1} maxPx={128} label="Pattern Height" testid="pattern-height" disabled={!hasDoc || !heightEnabled} onChangePx={(px) => setPatternSize(1, px)} />
      </div>
      <div class="boxed-row">
        <span class="texts"><span class="title">Pattern Thickness</span><span class="subtitle">Set the thickness of the pattern lines and dots</span></span>
        <SpinRow value={doc?.background.pattern_width ?? 1} min={0.25} max={4} step={0.25} digits={2} label="Pattern Thickness" testid="pattern-width" disabled={!hasDoc || !thicknessEnabled} onChange={setPatternThickness} />
      </div>
      <label class="boxed-row">
        <span class="texts"><span class="title">Show Origin Indicator</span><span class="subtitle">Set whether the document origin indicator is shown</span></span>
        <input class="switch" type="checkbox" role="switch" checked={doc?.format.show_origin_indicator ?? true} disabled={!hasDoc} data-testid="show-origin" onchange={(e) => setShowOrigin((e.currentTarget as HTMLInputElement).checked)} />
      </label>
      <div class="boxed-row">
        <span class="texts"><span class="title">Invert Color Brightness</span><span class="subtitle">Invert the brightness of the background and pattern colors</span></span>
        <button class="pill" type="button" data-testid="invert-colors" disabled={!hasDoc} onclick={invertColors}>Invert</button>
      </div>
    </div>
  </section>
{/if}

{#if picking}
  <ColorDialog
    title={PICK_TITLE[picking]}
    color={colorOf(picking)}
    alpha={picking !== 'page'}
    onSelect={(color) => setColor(picking!, color)}
    onCancel={() => (picking = null)}
  />
{/if}

<style>
  .icon-btn { display: inline-grid; place-items: center; width: var(--control-height); height: var(--control-height); padding: 0; border: 0; border-radius: 50%; background: transparent; color: var(--text); cursor: pointer; transition: background var(--fast) var(--ease); }
  .icon-btn:hover:not(:disabled) { background: var(--hover); }
  .icon-btn:disabled { opacity: 0.4; cursor: default; }
  .icon-btn:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
  .boxed-row > :global(.dd), .boxed-row > :global(.unit), .boxed-row > :global(.spin), .boxed-row > .pill, .boxed-row > .linked, .boxed-row > .swatch { margin-left: auto; }
  .linked > .pill { border-radius: 0; min-width: 5.4em; font-weight: 600; }
  .linked { border-radius: var(--radius-control); }
  .apply-row { justify-content: space-between; }
  .apply-gap { flex: 1 1 auto; }
  .apply-row > .pill { margin-left: 0; }
  .apply-row > .pill.suggested { margin-left: auto; }
  .swatch { flex: 0 0 auto; width: 42px; height: 42px; padding: 0; border: 1px solid var(--swatch-border); border-radius: 10px; box-shadow: inset 0 0 0 2px var(--swatch-inner); cursor: pointer; margin-left: auto; }
  .swatch:disabled { opacity: 0.45; cursor: default; }
  .swatch:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
  @media (prefers-reduced-motion: reduce) { .icon-btn { transition: none; } }
</style>
