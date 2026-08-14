<script lang="ts">
  import { onMount } from 'svelte';
  import { documentStore, rowsFromDoc, colsFromDoc } from '@/store/documentStore';
  import { cameraStore } from '@/store/cameraStore';
  import { colorToHex } from '@/utils/color';
  import { formatSizePx } from '@/engine/camera';
  import type { Layout, PatternStyle, Orientation, Color } from '@/types/rnote';
  import type { DocumentConfig, Document } from '@/types/engine';

  // Reactive store state
  let doc = $state<Document | null>(documentStore.getState().document);
  let panelOpen = $state(true);
  let selectedFormatName = $state('A3');

  const layouts: Layout[] = ['fixed_size', 'continuous_vertical', 'semi_infinite', 'infinite'];
  const patterns: PatternStyle[] = ['none', 'lines', 'grid', 'dots', 'isometric_grid', 'isometric_dots'];
  const formats = ['A6', 'A5', 'A4', 'A3', 'A2', 'UsLetter', 'UsLegal'];
  const orientations: Orientation[] = ['portrait', 'landscape'];

  let unsubDoc: (() => void) | undefined;

  onMount(() => {
    unsubDoc = documentStore.subscribe((state) => {
      doc = state.document;
    });
    return () => {
      unsubDoc?.();
    };
  });

  function getConfig(): DocumentConfig | undefined {
    return doc?.config;
  }

  function hexToColor(hex: string): Color {
    const r = parseInt(hex.slice(1, 3), 16) / 255;
    const g = parseInt(hex.slice(3, 5), 16) / 255;
    const b = parseInt(hex.slice(5, 7), 16) / 255;
    return { r, g, b, a: 1 };
  }

  function updateConfig(partial: Partial<DocumentConfig>) {
    documentStore.getState().updateConfig(partial);
  }

  function setLayout(layout: Layout) {
    const cfg = getConfig();
    if (!cfg) return;

    updateConfig({ layout });

    // fixed_size is always exactly 1 page
    if (layout === 'fixed_size') {
      documentStore.getState().setRows(1);
    }

    // Auto-center for fixed_size and continuous_vertical layouts
    if (layout === 'fixed_size' || layout === 'continuous_vertical') {
      const d = documentStore.getState().document;
      if (d) cameraStore.getState().centerOnDocument(d);
    }
  }

  function setPattern(pattern: PatternStyle) {
    const cfg = getConfig();
    if (!cfg) return;
    updateConfig({
      background: { ...cfg.background, pattern },
    });
  }

  function setBgColor(hex: string) {
    const cfg = getConfig();
    if (!cfg) return;
    updateConfig({
      background: { ...cfg.background, color: hexToColor(hex) },
    });
  }

  function setPatternColor(hex: string) {
    const cfg = getConfig();
    if (!cfg) return;
    updateConfig({
      background: { ...cfg.background, pattern_color: hexToColor(hex) },
    });
  }

  function setBorderColor(hex: string) {
    const cfg = getConfig();
    if (!cfg) return;
    updateConfig({
      format: { ...cfg.format, border_color: hexToColor(hex) },
    });
  }

  function setPatternSize(w: number, h: number) {
    const cfg = getConfig();
    if (!cfg) return;
    updateConfig({
      background: { ...cfg.background, pattern_size: [w, h] as [number, number] },
    });
  }

  function setPatternWidth(v: number) {
    const cfg = getConfig();
    if (!cfg) return;
    updateConfig({
      background: { ...cfg.background, pattern_width: v },
    });
  }

  function setFormat(name: string) {
    selectedFormatName = name;
    const cfg = getConfig();
    if (!cfg) return;
    const [width, height] = formatSizePx(name, cfg.format.orientation);
    // updateConfig recomputes doc bounds via computeDocBounds (preserving
    // the current row/col page count) — no manual setDocument needed.
    updateConfig({
      format: { ...cfg.format, width, height },
    });
    // Re-centre after format change for fixed/continuous layouts
    const d = documentStore.getState().document;
    if (d && (d.config.layout === 'fixed_size' || d.config.layout === 'continuous_vertical')) {
      cameraStore.getState().centerOnDocument(d);
    }
  }

  function setOrientation(orientation: Orientation) {
    const cfg = getConfig();
    if (!cfg) return;
    const [width, height] = formatSizePx(selectedFormatName, orientation);
    updateConfig({
      format: { ...cfg.format, orientation, width, height },
    });
    const d = documentStore.getState().document;
    if (d && (d.config.layout === 'fixed_size' || d.config.layout === 'continuous_vertical')) {
      cameraStore.getState().centerOnDocument(d);
    }
  }

  function setDPI(dpi: number) {
    const cfg = getConfig();
    if (!cfg) return;
    const clampedDpi = Math.max(1, Math.min(5000, dpi));
    updateConfig({
      format: { ...cfg.format, dpi: clampedDpi },
    });
  }

  function setShowBorders(show: boolean) {
    const cfg = getConfig();
    if (!cfg) return;
    updateConfig({
      format: { ...cfg.format, show_borders: show },
    });
  }

  function setShowOrigin(show: boolean) {
    const cfg = getConfig();
    if (!cfg) return;
    updateConfig({
      format: { ...cfg.format, show_origin_indicator: show },
    });
  }

  function handleRows(delta: number) {
    const d = doc;
    if (!d) return;
    const current = rowsFromDoc(d);
    documentStore.getState().setRows(current + delta);
  }

  function handleCols(delta: number) {
    const d = doc;
    if (!d) return;
    const current = colsFromDoc(d);
    documentStore.getState().setCols(current + delta);
  }

  function centerView() {
    const d = doc;
    if (!d) return;
    if (d.config.layout === 'fixed_size' || d.config.layout === 'continuous_vertical') {
      cameraStore.getState().centerOnDocument(d);
    }
  }

  function resetCamera() {
    cameraStore.getState().reset();
  }

  function canRemoveRow(): boolean {
    if (!doc) return false;
    return rowsFromDoc(doc) > 1;
  }

  function canRemoveCol(): boolean {
    if (!doc) return false;
    return colsFromDoc(doc) > 1;
  }

  function showColsControl(): boolean {
    const cfg = getConfig();
    return cfg?.layout === 'semi_infinite' || cfg?.layout === 'infinite';
  }
</script>

<div class="config-panel" class:closed={!panelOpen}>
  <button class="toggle-btn" onclick={() => panelOpen = !panelOpen}>
    {panelOpen ? '◀ Config' : '▶'}
  </button>

  {#if panelOpen}
    <div class="panel-content">
      <h3>Document Settings</h3>

      {#if doc?.config}
        {@const cfg = doc.config}
        {@const rows = rowsFromDoc(doc)}
        {@const cols = colsFromDoc(doc)}

        <div class="field">
          <label for="layout-select">Layout</label>
          <select id="layout-select" value={cfg.layout} onchange={(e) => setLayout(e.currentTarget.value as Layout)}>
            {#each layouts as l}
              <option value={l}>{l.replace('_', ' ')}</option>
            {/each}
          </select>
        </div>

        <div class="field">
          <label for="format-select">Format</label>
          <select id="format-select" value={selectedFormatName} onchange={(e) => setFormat(e.currentTarget.value)}>
            {#each formats as f}
              <option value={f}>{f}</option>
            {/each}
          </select>
        </div>

        <div class="field">
          <label for="orientation-select">Orientation</label>
          <select id="orientation-select" value={cfg.format.orientation} onchange={(e) => setOrientation(e.currentTarget.value as Orientation)}>
            {#each orientations as o}
              <option value={o}>{o}</option>
            {/each}
          </select>
        </div>

        <div class="field">
          <label for="dpi-input">DPI</label>
          <input
            id="dpi-input"
            type="number"
            min="1"
            max="5000"
            value={Math.round(cfg.format.dpi)}
            oninput={(e) => setDPI(Number(e.currentTarget.value))}
            style="width: 100%;"
          />
        </div>

        <div class="field">
          <label for="pattern-select">Pattern</label>
          <select id="pattern-select" value={cfg.background.pattern} onchange={(e) => setPattern(e.currentTarget.value as PatternStyle)}>
            {#each patterns as p}
              <option value={p}>{p.replace('_', ' ')}</option>
            {/each}
          </select>
        </div>

        <div class="field">
          <label for="pattern-w">Pattern Size</label>
          <div class="row">
            <input
              id="pattern-w"
              type="number"
              min="1"
              max="1000"
              value={cfg.background.pattern_size[0]}
              oninput={(e) => setPatternSize(Number(e.currentTarget.value), cfg.background.pattern_size[1])}
              style="width: 60px;"
            />
            <span>×</span>
            <input
              id="pattern-h"
              type="number"
              min="1"
              max="1000"
              value={cfg.background.pattern_size[1]}
              oninput={(e) => setPatternSize(cfg.background.pattern_size[0], Number(e.currentTarget.value))}
              style="width: 60px;"
            />
          </div>
        </div>

        <div class="field">
          <label for="pattern-width">Pattern Width</label>
          <div class="row">
            <input
              id="pattern-width"
              type="range"
              min="0.25"
              max="4"
              step="0.25"
              value={cfg.background.pattern_width ?? 1}
              oninput={(e) => setPatternWidth(Number(e.currentTarget.value))}
              style="flex: 1;"
            />
            <span style="width: 34px; text-align: right;">{(cfg.background.pattern_width ?? 1).toFixed(2)}×</span>
          </div>
        </div>

        <div class="field">
          <label for="bg-color">Background Color</label>
          <input
            id="bg-color"
            type="color"
            value={colorToHex(cfg.background.color)}
            oninput={(e) => setBgColor(e.currentTarget.value)}
          />
        </div>

        <div class="field">
          <label for="pattern-color">Pattern Color</label>
          <input
            id="pattern-color"
            type="color"
            value={colorToHex(cfg.background.pattern_color)}
            oninput={(e) => setPatternColor(e.currentTarget.value)}
          />
        </div>

        <div class="field">
          <label for="border-color">Border Color</label>
          <input
            id="border-color"
            type="color"
            value={colorToHex(cfg.format.border_color)}
            oninput={(e) => setBorderColor(e.currentTarget.value)}
          />
        </div>

        <div class="field row">
          <label for="show-borders">Show Borders</label>
          <input
            id="show-borders"
            type="checkbox"
            checked={cfg.format.show_borders}
            onchange={(e) => setShowBorders(e.currentTarget.checked)}
          />
        </div>

        <div class="field row">
          <label for="show-origin">Show Origin</label>
          <input
            id="show-origin"
            type="checkbox"
            checked={cfg.format.show_origin_indicator}
            onchange={(e) => setShowOrigin(e.currentTarget.checked)}
          />
        </div>

        <div class="field">
          <span class="field-label">Rows</span>
          <div class="page-controls">
            <button class="page-btn" onclick={() => handleRows(-1)} disabled={!canRemoveRow()}>−</button>
            <span class="page-count">{rows}</span>
            <button class="page-btn" onclick={() => handleRows(+1)}>+</button>
          </div>
        </div>

        {#if showColsControl()}
          <div class="field">
            <span class="field-label">Columns</span>
            <div class="page-controls">
              <button class="page-btn" onclick={() => handleCols(-1)} disabled={!canRemoveCol()}>−</button>
              <span class="page-count">{cols}</span>
              <button class="page-btn" onclick={() => handleCols(+1)}>+</button>
            </div>
          </div>
        {/if}

        {#if cfg.layout === 'fixed_size' || cfg.layout === 'continuous_vertical'}
          <div class="field">
            <button class="full-btn" onclick={centerView}>Center View</button>
          </div>
        {/if}

        <div class="field">
          <button class="full-btn" onclick={resetCamera}>Reset Camera</button>
        </div>

        <div class="field info">
          <span>Size: {Math.round(doc.width)}×{Math.round(doc.height)} px @ {Math.round(cfg.format.dpi)} DPI</span>
        </div>
      {:else}
        <p class="hint">Load or create a document to see settings.</p>
      {/if}
    </div>
  {/if}
</div>

<style>
  .config-panel {
    position: relative;
    background: #fafafa;
    border-left: 1px solid #e0e0e0;
    display: flex;
    flex-direction: row;
    min-width: 220px;
    max-width: 260px;
    transition: min-width 0.2s ease;
  }
  .config-panel.closed {
    min-width: 0;
    max-width: 36px;
    border-left: none;
  }
  .toggle-btn {
    writing-mode: vertical-rl;
    text-orientation: mixed;
    padding: 8px 4px;
    background: #f0f0f0;
    border: none;
    border-left: 1px solid #e0e0e0;
    cursor: pointer;
    font-size: 12px;
    font-weight: 600;
    color: #555;
    white-space: nowrap;
    align-self: flex-start;
  }
  .toggle-btn:hover {
    background: #e0e0e0;
  }
  .panel-content {
    padding: 12px;
    overflow-y: auto;
    flex: 1;
    min-width: 200px;
  }
  h3 {
    margin: 0 0 12px 0;
    font-size: 14px;
    font-weight: 600;
    color: #333;
  }
  .field {
    margin-bottom: 10px;
  }
  .field label,
  .field .field-label {
    display: block;
    font-size: 12px;
    color: #666;
    margin-bottom: 3px;
  }
  .field select,
  .field input[type="number"] {
    padding: 3px 6px;
    font-size: 12px;
    border: 1px solid #ccc;
    border-radius: 3px;
    background: white;
    width: 100%;
    box-sizing: border-box;
  }
  .field input[type="color"] {
    width: 100%;
    height: 28px;
    border: 1px solid #ccc;
    border-radius: 3px;
    padding: 2px;
    cursor: pointer;
  }
  .field.row {
    display: flex;
    align-items: center;
    gap: 6px;
  }
  .field.row label {
    flex: 1;
    margin-bottom: 0;
  }
  .page-controls {
    display: flex;
    align-items: center;
    gap: 8px;
  }
  .page-btn {
    width: 28px;
    height: 28px;
    padding: 0;
    font-size: 16px;
    font-weight: 600;
    border: 1px solid #ccc;
    border-radius: 3px;
    background: white;
    cursor: pointer;
    display: flex;
    align-items: center;
    justify-content: center;
  }
  .page-btn:hover:not(:disabled) {
    background: #f0f0f0;
  }
  .page-btn:disabled {
    opacity: 0.4;
    cursor: not-allowed;
  }
  .page-count {
    font-size: 13px;
    font-weight: 600;
    color: #333;
    min-width: 24px;
    text-align: center;
  }
  .full-btn {
    width: 100%;
    padding: 6px;
    font-size: 12px;
    border: 1px solid #ccc;
    border-radius: 3px;
    background: white;
    cursor: pointer;
    margin-top: 4px;
  }
  .full-btn:hover {
    background: #f0f0f0;
  }
  .hint {
    font-size: 12px;
    color: #999;
    font-style: italic;
  }
  .info {
    font-size: 11px;
    color: #888;
    margin-top: 8px;
    padding-top: 8px;
    border-top: 1px solid #e0e0e0;
  }
</style>
