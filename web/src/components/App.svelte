<script lang="ts">
  import { onMount } from 'svelte';
  import CanvasStage from './CanvasStage.svelte';
  import ConfigPanel from './ConfigPanel.svelte';
  import { documentStore, defaultDocument } from '@/store/documentStore';
  import { cameraStore } from '@/store/cameraStore';
  import { selectionStore } from '@/store/selectionStore';
  import type { SelectionMode } from '@/store/selectionStore';

  let error = $state<string | null>(null);
  let selMode = $state<SelectionMode>(selectionStore.getState().selectionMode);

  const modes: { key: SelectionMode; label: string }[] = [
    { key: 'none', label: 'View' },
    { key: 'single', label: 'Single' },
    { key: 'rectangle', label: 'Rect' },
    { key: 'polygon', label: 'Lasso' },
    { key: 'intersectingpath', label: 'Intersect' },
  ];

  onMount(async () => {
    const params = new URLSearchParams(window.location.search);
    const fileUrl = params.get('file');
    if (fileUrl) {
      try {
        await documentStore.getState().loadFromUrl(fileUrl);
      } catch (err) {
        error = err instanceof Error ? err.message : String(err);
      }
    }

    selectionStore.subscribe((s) => { selMode = s.selectionMode; });
  });

  function setLoaded() {
    const state = documentStore.getState();
    error = state.error;
  }

  async function handleFileOpen() {
    const input = document.createElement('input');
    input.type = 'file';
    input.accept = '.rnote';
    input.onchange = async () => {
      const file = input.files?.[0];
      if (file) {
        await documentStore.getState().loadFromFile(file);
        setLoaded();
      }
    };
    input.click();
  }

  function handleReset() {
    documentStore.getState().reset();
    error = null;
  }

  function handleUseDefault() {
    documentStore.getState().setDocument(defaultDocument);
    const d = documentStore.getState().document;
    error = null;
    if (d && (d.config.layout === 'fixed_size' || d.config.layout === 'continuous_vertical')) {
      cameraStore.getState().centerOnDocument(d);
    }
  }
</script>

<div class="app-container">
  <div class="toolbar">
    <span class="app-title">Rnote Viewer</span>
    <div class="toolbar-actions">
      <button onclick={handleFileOpen}>Open .rnote</button>
      <button onclick={handleUseDefault}>Default Doc</button>
      <button onclick={handleReset}>Reset</button>
    </div>
  </div>

  <div class="selector-bar">
    {#each modes as m}
        <button
          class="mode-btn"
          class:active={selMode === m.key}
          onclick={() => selectionStore.getState().setMode(m.key)}
        >
          {m.label}
        </button>
      {/each}
  </div>
  {#if error}
    <div class="error-banner">{error}</div>
  {/if}
  <div class="main-area">
    <div class="canvas-wrapper">
      <CanvasStage />
    </div>
    <ConfigPanel />
  </div>
</div>

<style>
  .app-container {
    display: flex;
    flex-direction: column;
    width: 100%;
    height: 100%;
    font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
  }
  .toolbar {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 4px 12px;
    background: #fafafa;
    border-bottom: 1px solid #e0e0e0;
    min-height: 40px;
    z-index: 10;
  }
  .app-title {
    font-weight: 600;
    font-size: 14px;
    color: #333;
  }
  .toolbar-actions {
    display: flex;
    gap: 8px;
  }
  .toolbar-actions button {
    padding: 4px 12px;
    font-size: 13px;
    border: 1px solid #ccc;
    border-radius: 4px;
    background: white;
    cursor: pointer;
  }
  .toolbar-actions button:hover {
    background: #f0f0f0;
  }
  .main-area {
    display: flex;
    flex: 1;
    overflow: hidden;
  }
  .canvas-wrapper {
    flex: 1;
    overflow: hidden;
  }
  .error-banner {
    background: #ffebee;
    color: #c62828;
    font-size: 13px;
    padding: 6px 12px;
    border-bottom: 1px solid #ef9a9a;
  }
  .selector-bar {
    display: flex;
    gap: 4px;
    padding: 2px 8px;
    background: #f5f5f5;
    border-bottom: 1px solid #ddd;
    min-height: 28px;
    align-items: center;
  }
  .mode-btn {
    padding: 2px 10px;
    font-size: 11px;
    border: 1px solid #ccc;
    border-radius: 3px;
    background: white;
    cursor: pointer;
    color: #555;
  }
  .mode-btn:hover {
    background: #e8e8e8;
  }
  .mode-btn.active {
    background: #2962ff;
    color: white;
    border-color: #2962ff;
  }
</style>