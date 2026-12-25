<script lang="ts">
  // The Settings page of the sidebar: the general switches of desktop Rnote,
  // the page format, the document look and the button shortcuts. Settings that
  // would do nothing in this version are left out, not shown as working.
  import type { EngineConfig, ShortcutKey, PenStyle } from '../editor/config';
  import { ui, setPref, setTheme } from './state.svelte';
  import { SHORTCUT_KEYS, SHORTCUT_MODES, PEN_STYLES, shortcutFor } from './defaults';
  import { CURSOR_CHOICES } from './platform';
  import { clampNumber, parseNumber } from './pens';
  import { withConfig } from './penconfig';
  import Icon from './Icon.svelte';
  import EditDocument from './EditDocument.svelte';

  interface Props {
    config: EngineConfig | null;
    fonts: string[];
    onChangeConfig: (next: EngineConfig) => void;
  }
  let { config, onChangeConfig }: Props = $props();

  const prefs = $derived(ui.prefs.v);
  let pageOpen = $state(false);
  let docOpen = $state(true);
  let shortcutsOpen = $state(false);
  let generalOpen = $state(true);

  function toggleSection(name: 'general' | 'page' | 'doc' | 'shortcuts'): void {
    if (name === 'general') generalOpen = !generalOpen;
    else if (name === 'page') pageOpen = !pageOpen;
    else if (name === 'doc') docOpen = !docOpen;
    else shortcutsOpen = !shortcutsOpen;
  }

  // ---- General ---------------------------------------------------------------
  let intervalText = $state(String(ui.prefs.v.autosaveIntervalSecs));
  $effect(() => {
    const value = String(ui.prefs.v.autosaveIntervalSecs);
    if (!(document.activeElement as HTMLElement | null)?.dataset?.['field']?.includes('interval')) intervalText = value;
  });

  function commitInterval(): void {
    const n = parseNumber(intervalText);
    if (n === null) { intervalText = String(ui.prefs.v.autosaveIntervalSecs); return; }
    const v = clampNumber(Math.round(n), 5, 9999);
    intervalText = String(v);
    setPref('autosaveIntervalSecs', v);
  }

  /** Settings that live in the engine configuration. */
  function setEngine(change: (draft: EngineConfig) => void): void {
    if (!config) return;
    onChangeConfig(withConfig(config, change));
  }

  /** Cursors are applied by App.svelte from the preferences (cursors.ts). */
  function setCursors(which: 'regularCursor' | 'drawingCursor', id: string): void {
    setPref(which, id);
  }

  function setThemeChoice(value: string): void {
    if (value === 'system' || value === 'light' || value === 'dark') setTheme(value);
  }

  // ---- Shortcuts -------------------------------------------------------------
  function changeShortcut(key: ShortcutKey, style: string, mode: string): void {
    setEngine((d) => {
      d.pens_config.shortcuts[key] = { change_pen_style: { style: style as PenStyle, mode: mode as 'temporary' | 'permanent' | 'toggle' | 'disabled' } };
    });
  }
</script>

<div class="settings-panel" data-testid="settings-panel">
  <section class="sp-sec">
    <button class="sp-head" type="button" aria-expanded={generalOpen} data-testid="settings-general-head" onclick={() => toggleSection('general')}>
      <span class="sp-title">General</span><Icon name={generalOpen ? 'chevronDown' : 'chevronRight'} size={16} />
    </button>
    {#if generalOpen}
      <div class="sp-body">
        <label class="row"><span class="row-text"><span class="row-name">Autosave</span><span class="row-sub">Save notes in the notebook by themselves</span></span>
          <input type="checkbox" role="switch" checked={prefs.autosave} data-testid="setting-autosave" onchange={(e) => setPref('autosave', (e.currentTarget as HTMLInputElement).checked)} /></label>
        <div class="row"><span class="row-text"><span class="row-name">Autosave Interval (secs)</span><span class="row-sub">5 to 9999 seconds</span></span>
          <input class="input input-num" type="text" inputmode="numeric" data-field="interval" data-testid="setting-autosave-interval" disabled={!prefs.autosave} value={intervalText} oninput={(e) => (intervalText = (e.currentTarget as HTMLInputElement).value)} onchange={commitInterval} /></div>
        <label class="row"><span class="row-text"><span class="row-name">Optimize for E-Paper Displays</span><span class="row-sub">Calmer screen updates, fewer animations</span></span>
          <input type="checkbox" role="switch" checked={config?.optimize_epd ?? false} disabled={!config} data-testid="setting-epaper" onchange={(e) => setEngine((d) => { d.optimize_epd = (e.currentTarget as HTMLInputElement).checked; })} /></label>
        <label class="row"><span class="row-text"><span class="row-name">Draw With Touch Input</span><span class="row-sub">A finger draws instead of scrolling the page</span></span>
          <input type="checkbox" role="switch" checked={prefs.touchDrawing} data-testid="setting-touch-drawing" onchange={(e) => setPref('touchDrawing', (e.currentTarget as HTMLInputElement).checked)} /></label>
        <label class="row"><span class="row-text"><span class="row-name">Regular Cursor</span><span class="row-sub">Cursor over the page</span></span>
          <select class="input" value={prefs.regularCursor} data-testid="setting-regular-cursor" onchange={(e) => setCursors('regularCursor', (e.currentTarget as HTMLSelectElement).value)}>
            {#each CURSOR_CHOICES as c (c.id)}<option value={c.id}>{c.label}</option>{/each}
          </select></label>
        <label class="row"><span class="row-text"><span class="row-name">Show Drawing Cursor</span></span>
          <input type="checkbox" role="switch" checked={prefs.showDrawingCursor} data-testid="setting-show-drawing-cursor" onchange={(e) => setPref('showDrawingCursor', (e.currentTarget as HTMLInputElement).checked)} /></label>
        <label class="row"><span class="row-text"><span class="row-name">Drawing Cursor</span><span class="row-sub">Cursor while drawing</span></span>
          <select class="input" value={prefs.drawingCursor} disabled={!prefs.showDrawingCursor} data-testid="setting-drawing-cursor" onchange={(e) => setCursors('drawingCursor', (e.currentTarget as HTMLSelectElement).value)}>
            {#each CURSOR_CHOICES as c (c.id)}<option value={c.id}>{c.label}</option>{/each}
          </select></label>
        <label class="row"><span class="row-text"><span class="row-name">Inertial Touch Scrolling</span></span>
          <input type="checkbox" role="switch" checked={prefs.inertialScrolling} data-testid="setting-inertial" onchange={(e) => setPref('inertialScrolling', (e.currentTarget as HTMLInputElement).checked)} /></label>
        <label class="row"><span class="row-text"><span class="row-name">Block Pinch to Zoom</span></span>
          <input type="checkbox" role="switch" checked={prefs.blockPinchZoom} data-testid="setting-block-pinch" onchange={(e) => setPref('blockPinchZoom', (e.currentTarget as HTMLInputElement).checked)} /></label>
        <label class="row"><span class="row-text"><span class="row-name">Respect Borders When Pasting</span><span class="row-sub">A pasted stroke stays inside the page borders</span></span>
          <input type="checkbox" role="switch" checked={prefs.respectBorders} data-testid="setting-respect-borders" onchange={(e) => setPref('respectBorders', (e.currentTarget as HTMLInputElement).checked)} /></label>
        <label class="row"><span class="row-text"><span class="row-name">Snap Positions</span><span class="row-sub">Snap strokes to the pattern grid</span></span>
          <input type="checkbox" role="switch" checked={config?.snap_positions ?? false} disabled={!config} data-testid="setting-snap" onchange={(e) => setEngine((d) => { d.snap_positions = (e.currentTarget as HTMLInputElement).checked; })} /></label>
        <label class="row"><span class="row-text"><span class="row-name">Pen Sounds</span><span class="row-sub">A soft pencil sound while drawing</span></span>
          <input type="checkbox" role="switch" checked={config?.pen_sounds ?? false} disabled={!config} data-testid="setting-pen-sounds" onchange={(e) => setEngine((d) => { d.pen_sounds = (e.currentTarget as HTMLInputElement).checked; })} /></label>
        <label class="row"><span class="row-text"><span class="row-name">Colour Scheme</span></span>
          <select class="input" value={prefs.theme} data-testid="setting-theme" onchange={(e) => setThemeChoice((e.currentTarget as HTMLSelectElement).value)}>
            <option value="system">Follow the system</option><option value="light">Light</option><option value="dark">Dark</option>
          </select></label>
        <label class="row"><span class="row-text"><span class="row-name">Left-Handed Layout</span><span class="row-sub">Sidebar and tool bars on the other side</span></span>
          <input type="checkbox" role="switch" checked={prefs.leftHanded} data-testid="setting-left-handed" onchange={(e) => setPref('leftHanded', (e.currentTarget as HTMLInputElement).checked)} /></label>
      </div>
    {/if}
  </section>

  <section class="sp-sec">
    <button class="sp-head" type="button" aria-expanded={pageOpen} data-testid="settings-page-head" onclick={() => toggleSection('page')}>
      <span class="sp-title">Page Format</span><Icon name={pageOpen ? 'chevronDown' : 'chevronRight'} size={16} />
    </button>
    {#if pageOpen}
      <EditDocument mode="page" onChangeConfig={onChangeConfig} />
    {/if}
  </section>

  <section class="sp-sec">
    <button class="sp-head" type="button" aria-expanded={docOpen} data-testid="settings-document-head" onclick={() => toggleSection('doc')}>
      <span class="sp-title">Document</span><Icon name={docOpen ? 'chevronDown' : 'chevronRight'} size={16} />
    </button>
    {#if docOpen}
      <EditDocument mode="document" onChangeConfig={onChangeConfig} />
    {/if}
  </section>

  <section class="sp-sec">
    <button class="sp-head" type="button" aria-expanded={shortcutsOpen} data-testid="settings-shortcuts-head" onclick={() => toggleSection('shortcuts')}>
      <span class="sp-title">Button Shortcuts</span><Icon name={shortcutsOpen ? 'chevronDown' : 'chevronRight'} size={16} />
    </button>
    {#if shortcutsOpen}
      <div class="sp-body">
        {#each SHORTCUT_KEYS as row (row.key)}
          {@const action = shortcutFor(config, row.key)}
          <div class="shortcut-row" data-testid="shortcut-{row.key}">
            <span class="row-name">{row.label}</span>
            {#if row.key === 'stylus_secondary_button'}
              <!-- Fixed in web/src/editor/input.ts, see DIVERGENCES.md -->
              <span class="row-sub">Always moves the page</span>
            {:else}
            <div class="shortcut-fields">
              <select class="input" aria-label="{row.label}: tool" value={action.change_pen_style.style} data-testid="shortcut-style-{row.key}" onchange={(e) => changeShortcut(row.key, (e.currentTarget as HTMLSelectElement).value, action.change_pen_style.mode)}>
                {#each PEN_STYLES as p (p.id)}<option value={p.id}>{p.label}</option>{/each}
              </select>
              <select class="input" aria-label="{row.label}: mode" value={action.change_pen_style.mode} data-testid="shortcut-mode-{row.key}" onchange={(e) => changeShortcut(row.key, action.change_pen_style.style, (e.currentTarget as HTMLSelectElement).value)}>
                {#each SHORTCUT_MODES as m (m.id)}<option value={m.id}>{m.label}</option>{/each}
              </select>
            </div>
            {/if}
          </div>
        {/each}
      </div>
    {/if}
  </section>

  <section class="sp-sec">
    <div class="sp-hint">The settings are kept in this browser. Notes in the notebook are stored in this browser too.</div>
  </section>
</div>

<style>
  .settings-panel { padding: 6px 6px 24px; display: flex; flex-direction: column; gap: 4px; }
  .sp-sec { border-radius: 10px; }
  .sp-head { display: flex; align-items: center; gap: 8px; width: 100%; min-height: 44px; padding: 6px 10px; border: 0; border-radius: 10px; background: transparent; color: var(--text); font: inherit; cursor: pointer; text-align: left; }
  .sp-head:hover { background: var(--hover); }
  .sp-title { flex: 1; font-weight: 700; font-size: 0.88rem; }
  .sp-body { padding: 2px 6px 8px; display: flex; flex-direction: column; gap: 2px; }
  .sp-hint { padding: 8px 10px; font-size: 0.76rem; color: var(--text-dim); }
  .row { display: flex; align-items: center; justify-content: space-between; gap: 10px; min-height: 44px; padding: 4px 6px; border-radius: 9px; }
  .row:hover { background: var(--hover); }
  /* The text keeps the room it needs; a control beside it never squeezes a
     label into a stack of short lines. */
  .row-text { display: flex; flex-direction: column; min-width: 0; flex: 1 1 auto; }
  .row-name { font-size: 0.86rem; overflow-wrap: break-word; }
  .row > .input, .row > select.input { flex: 0 0 auto; max-width: 42%; min-width: 0; }
  .row > .input-num { width: 84px; }
  .row-sub { font-size: 0.74rem; color: var(--text-dim); }
  .row input[type='checkbox'] { position: relative; width: 40px; height: 24px; min-width: 40px; appearance: none; -webkit-appearance: none; background: var(--switch-bg); border-radius: 999px; cursor: pointer; flex: 0 0 auto; margin: 0; transition: background 120ms ease; }
  .row input[type='checkbox']::after { content: ''; position: absolute; top: 3px; left: 3px; width: 18px; height: 18px; border-radius: 50%; background: #fff; box-shadow: 0 1px 2px rgb(0 0 0 / 0.25); transition: transform 140ms ease; }
  .row input[type='checkbox']:checked { background: var(--accent); }
  .row input[type='checkbox']:checked::after { transform: translateX(16px); }
  .row input[type='checkbox']:disabled { opacity: 0.45; cursor: default; }
  .shortcut-row { display: flex; flex-direction: column; gap: 4px; padding: 6px 4px; }
  .shortcut-fields { display: flex; gap: 6px; }
  .shortcut-fields :global(.input) { flex: 1; min-width: 0; }
  @media (prefers-reduced-motion: reduce) { .row input[type='checkbox'], .row input[type='checkbox']::after { transition: none; } }
  @media (hover: none) and (pointer: coarse) { .row input[type='checkbox'] { min-width: 44px; height: 28px; } .row input[type='checkbox']::after { width: 22px; height: 22px; } .row input[type='checkbox']:checked::after { transform: translateX(16px); } }
</style>
