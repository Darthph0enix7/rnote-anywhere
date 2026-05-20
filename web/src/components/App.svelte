<script lang="ts">
  import CanvasStage from './CanvasStage.svelte';
  import { useDocumentStore, defaultDocument } from '@/store/documentStore';

  const docStore = useDocumentStore();

  async function handleFileOpen() {
    const input = document.createElement('input');
    input.type = 'file';
    input.accept = '.rnote';
    input.onchange = async () => {
      const file = input.files?.[0];
      if (file) {
        await docStore.loadFromFile(file);
      }
    };
    input.click();
  }

  function handleReset() {
    docStore.reset();
  }

  function handleUseDefault() {
    docStore.setDocument(defaultDocument);
    docStore.setDocument(defaultDocument);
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
  <div class="canvas-wrapper">
    <CanvasStage />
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
  .canvas-wrapper {
    flex: 1;
    overflow: hidden;
  }
</style>