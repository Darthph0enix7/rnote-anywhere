<script lang="ts">
  import { onMount } from 'svelte';
  import CanvasStage from './CanvasStage.svelte';
  import ConfigPanel from './ConfigPanel.svelte';
  import EraserBar from './EraserBar.svelte';
  import BrushBar from './BrushBar.svelte';
  import ShaperBar from './ShaperBar.svelte';
  import { documentStore, defaultDocument, reconstructImageStrokes } from '@/store/documentStore';
  import { cameraStore } from '@/store/cameraStore';
  import { selectionStore } from '@/store/selectionStore';
  import type { SelectionMode } from '@/store/selectionStore';
  import { toolStore, type Tool } from '@/store/toolStore';
  import { saveToFile } from '@/formats/rnote/save';

  let error = $state<string | null>(null);
  let selMode = $state<SelectionMode>(selectionStore.getState().selectionMode);
  let currentTool = $state<Tool>(toolStore.getState().current);
  let loading = $state(false);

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
      loading = true;
      try {
        await documentStore.getState().loadFromUrl(fileUrl);
      } catch (err) {
        error = err instanceof Error ? err.message : String(err);
      } finally {
        loading = false;
      }
    }

    selectionStore.subscribe((s) => { selMode = s.selectionMode; });
    toolStore.subscribe((s) => { currentTool = s.current; });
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
        loading = true;
        try {
          await documentStore.getState().loadFromFile(file);
        } catch (err) {
          error = err instanceof Error ? err.message : String(err);
        } finally {
          loading = false;
        }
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

  function handleSave() {
    try {
      saveToFile();
    } catch (err) {
      error = err instanceof Error ? err.message : String(err);
    }
  }

  function handleSaveDebug() {
    try {
      const state = documentStore.getState();
      if (!state.document) return;
      const json = JSON.stringify({
        rnotefile_wrapper: {
          version: '0.14.2',
          data: {
            engine_snapshot: {
              document: state.document,
              camera: state.camera,
              stroke_components: reconstructImageStrokes(state.stroke_components),
              chrono_components: state.chrono_components,
              chrono_counter: state.chrono_counter,
            }
          }
        }
      }, null, 2);
      const blob = new Blob([json], { type: 'application/json' });
      const a = document.createElement('a');
      a.href = URL.createObjectURL(blob);
      a.download = 'debug_save.json';
      a.click();
    } catch (err) {
      error = String(err);
    }
  }

  function handleUndo() {
    documentStore.getState().undo();
    selectionStore.getState().clear();
  }

  function handleRedo() {
    documentStore.getState().redo();
    selectionStore.getState().clear();
  }

  function toggleEraser() {
    const next = currentTool === 'eraser' ? 'select' : 'eraser';
    toolStore.setState({ current: next });
    if (next === 'eraser') selectionStore.getState().clear();
  }

  function toggleBrush() {
    const next = currentTool === 'brush' ? 'select' : 'brush';
    toolStore.setState({ current: next });
    if (next === 'brush') selectionStore.getState().clear();
  }

  function toggleShaper() {
    const next = currentTool === 'shaper' ? 'select' : 'shaper';
    toolStore.setState({ current: next });
    if (next === 'shaper') selectionStore.getState().clear();
  }
</script>

<div class="app-container">
  <div class="toolbar">
    <span class="app-title">Rnote Viewer</span>
    <div class="toolbar-actions">
      <button onclick={handleUndo} title="Undo (Ctrl+Z)">↩</button>
      <button onclick={handleRedo} title="Redo (Ctrl+Shift+Z)">↪</button>
      <button onclick={toggleEraser} class:active={currentTool === 'eraser'} title="Eraser (E)">Eraser</button>
      <button onclick={toggleBrush} class:active={currentTool === 'brush'} title="Brush (B)">Brush</button>
      <button onclick={toggleShaper} class:active={currentTool === 'shaper'} title="Shaper (S)">Shaper</button>
      <button onclick={handleFileOpen}>Open .rnote</button>
      <button onclick={handleSave}>Save</button>
      <button onclick={handleSaveDebug} title="Debug: download raw JSON">JSON</button>
      <button onclick={handleUseDefault}>Default Doc</button>
      <button onclick={handleReset}>Reset</button>
    </div>
  </div>

  {#if currentTool === 'eraser'}
    <EraserBar />
  {:else if currentTool === 'brush'}
    <BrushBar />
  {:else if currentTool === 'shaper'}
    <ShaperBar />
  {:else}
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
  {/if}
  {#if error}
    <div class="error-banner">{error}</div>
  {/if}
  {#if loading}
    <div class="loading-banner">Loading document...</div>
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
  .toolbar-actions button.active {
    background: #2962ff;
    color: white;
    border-color: #2962ff;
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
  .loading-banner {
    background: #e3f2fd;
    color: #1565c0;
    font-size: 13px;
    padding: 6px 12px;
    border-bottom: 1px solid #90caf9;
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