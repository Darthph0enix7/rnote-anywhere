<script lang="ts">
  import { eraserStore, WIDTH_MIN, WIDTH_MAX } from '@/store/eraserStore';
  import type { EraserStyle } from '@/store/eraserStore';

  let width = $state(eraserStore.getState().width);
  let style = $state<EraserStyle>(eraserStore.getState().style);

  eraserStore.subscribe((s) => {
    width = s.width;
    style = s.style;
  });

  function setStyle(s: EraserStyle) {
    eraserStore.setState({ style: s });
  }

  function setWidth(w: number) {
    const clamped = Math.max(WIDTH_MIN, Math.min(WIDTH_MAX, Math.round(w)));
    eraserStore.setState({ width: clamped });
  }

  function adjust(delta: number) {
    setWidth(width + delta);
  }

  const presets = [4, 12, 24];

  let inputText = $state('');
  $effect(() => { inputText = String(width); });

  function commitWidth() {
    const v = parseFloat(inputText);
    if (!isNaN(v)) setWidth(v);
    else inputText = String(width);
  }
</script>

<div class="eraser-bar">
  <div class="style-toggles">
    <button
      class="toggle"
      class:active={style === 'trash_colliding_strokes'}
      onclick={() => setStyle('trash_colliding_strokes')}
      title="Trash whole strokes"
    >
      <span class="icon">&#x1f5d1;</span> Trash
    </button>
    <button
      class="toggle"
      class:active={style === 'split_colliding_strokes'}
      onclick={() => setStyle('split_colliding_strokes')}
      title="Split strokes"
    >
      <span class="icon">&#x2702;</span> Split
    </button>
  </div>

  <div class="sep"></div>

  <div class="width-section">
    <span class="label">Size</span>
    <div class="width-row">
      <button class="adj" onclick={() => adjust(-1)} title="Decrease">&#x2212;</button>
      <input
        class="width-input"
        type="text"
        bind:value={inputText}
        onkeydown={(e) => { if (e.key === 'Enter') commitWidth(); }}
        onblur={commitWidth}
        size={4}
      />
      <button class="adj" onclick={() => adjust(1)} title="Increase">+</button>
    </div>
    <div class="presets">
      {#each presets as p}
        <button
          class="preset-btn"
          class:active={width === p}
          onclick={() => setWidth(p)}
          title="Set width to {p}"
        >
          {p}
        </button>
      {/each}
    </div>
  </div>
</div>

<style>
  .eraser-bar {
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 4px 10px;
    background: #f5f5f5;
    border-bottom: 1px solid #ddd;
    min-height: 32px;
    font-size: 12px;
  }
  .style-toggles {
    display: flex;
    gap: 0;
    border: 1px solid #ccc;
    border-radius: 4px;
    overflow: hidden;
  }
  .toggle {
    padding: 3px 10px;
    border: none;
    background: white;
    cursor: pointer;
    font-size: 12px;
    color: #555;
    display: flex;
    align-items: center;
    gap: 4px;
  }
  .toggle + .toggle {
    border-left: 1px solid #ccc;
  }
  .toggle:hover { background: #e8e8e8; }
  .toggle.active {
    background: #2962ff;
    color: white;
  }
  .icon { font-size: 13px; }
  .sep { width: 1px; height: 20px; background: #ddd; }

  .width-section {
    display: flex;
    align-items: center;
    gap: 8px;
  }
  .label { color: #888; font-size: 11px; }
  .width-row {
    display: flex;
    align-items: center;
    border: 1px solid #ccc;
    border-radius: 4px;
    overflow: hidden;
  }
  .adj {
    width: 22px;
    height: 22px;
    border: none;
    background: #fafafa;
    cursor: pointer;
    font-size: 14px;
    color: #555;
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 0;
  }
  .adj:hover { background: #e8e8e8; }
  .width-input {
    width: 40px;
    text-align: center;
    border: none;
    font-size: 12px;
    padding: 2px 4px;
    outline: none;
    background: white;
  }
  .presets {
    display: flex;
    gap: 4px;
  }
  .preset-btn {
    padding: 2px 8px;
    border: 1px solid #ccc;
    border-radius: 3px;
    background: white;
    cursor: pointer;
    font-size: 11px;
    color: #555;
  }
  .preset-btn:hover { background: #e8e8e8; }
  .preset-btn.active {
    background: #2962ff;
    color: white;
    border-color: #2962ff;
  }
</style>
