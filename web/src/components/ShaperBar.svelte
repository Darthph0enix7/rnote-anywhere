<script lang="ts">
  import { shaperStore, WIDTH_MIN, WIDTH_MAX, builderLabel } from '@/store/shaperStore';
  import type { ShaperStyle, ShapeBuilderType, ShaperConfig } from '@/store/shaperStore';
  import type { LineStyle, LineCap, FillStyle, Color } from '@/types/rnote';
  import { brushStore } from '@/store/brushStore';

  let cfg = $state<ShaperConfig>(shaperStore.getState());
  shaperStore.subscribe(s => { cfg = s; });

  function setStyle(s: ShaperStyle) { shaperStore.setState({ style: s }); }
  function setBuilder(b: ShapeBuilderType) { shaperStore.setState({ builderType: b }); }

  function setStrokeWidth(w: number) {
    const v = Math.max(WIDTH_MIN, Math.min(WIDTH_MAX, w));
    if (cfg.style === 'smooth') shaperStore.setState({ smoothStrokeWidth: v });
    else shaperStore.setState({ roughStrokeWidth: v });
  }

  const sw = $derived(cfg.style === 'smooth' ? cfg.smoothStrokeWidth : cfg.roughStrokeWidth);
  const sc = $derived(cfg.style === 'smooth' ? cfg.smoothStrokeColor : cfg.roughStrokeColor);
  const fc = $derived(cfg.style === 'smooth' ? cfg.smoothFillColor : cfg.roughFillColor);

  function setStrokeColor(c: Color) {
    if (cfg.style === 'smooth') shaperStore.setState({ smoothStrokeColor: c });
    else shaperStore.setState({ roughStrokeColor: c });
    syncToBrush();
  }
  function setFillColor(c: Color) {
    if (cfg.style === 'smooth') shaperStore.setState({ smoothFillColor: c });
    else shaperStore.setState({ roughFillColor: c });
  }
  function setStrokeAlpha(a: number) {
    const v = Math.max(0, Math.min(1, a));
    if (cfg.style === 'smooth') shaperStore.setState({ smoothStrokeColor: { ...cfg.smoothStrokeColor, a: v } });
    else shaperStore.setState({ roughStrokeColor: { ...cfg.roughStrokeColor, a: v } });
    syncToBrush();
  }
  function setFillAlpha(a: number) {
    const v = Math.max(0, Math.min(1, a));
    if (cfg.style === 'smooth') shaperStore.setState({ smoothFillColor: { ...cfg.smoothFillColor, a: v } });
    else shaperStore.setState({ roughFillColor: { ...cfg.roughFillColor, a: v } });
  }
  function syncToBrush() {
    const bc = brushStore.getState();
    const sc2 = shaperStore.getState();
    const color = sc2.style === 'smooth' ? sc2.smoothStrokeColor : sc2.roughStrokeColor;
    switch (bc.brushStyle) {
      case 'marker': brushStore.setState({ markerColor: { ...color } }); break;
      case 'solid': brushStore.setState({ solidColor: { ...color } }); break;
      case 'textured': brushStore.setState({ texturedColor: { ...color } }); break;
    }
  }

  function colorToHex(c: Color): string {
    const r = Math.round(c.r * 255);
    const g = Math.round(c.g * 255);
    const b = Math.round(c.b * 255);
    return `#${r.toString(16).padStart(2,'0')}${g.toString(16).padStart(2,'0')}${b.toString(16).padStart(2,'0')}`;
  }

  let showConfig = $state(false);
  let showBuilders = $state(false);

  const builders: ShapeBuilderType[] = [
    'line','arrow','rectangle','ellipse','quadbez','cubbez',
    'polyline','polygon','grid','coordsystem2d','coordsystem3d',
    'quadrantcoordsystem2d','fociellipse',
  ];

  const lineCaps: { key: LineCap; label: string }[] = [
    { key: 'straight', label: 'Straight' },
    { key: 'rounded', label: 'Rounded' },
  ];

  const lineStyles: { key: LineStyle; label: string }[] = [
    { key: 'solid', label: 'Solid' },
    { key: 'dotted', label: 'Dotted' },
    { key: 'dashed_narrow', label: 'Dash Narrow' },
    { key: 'dashed_equidistant', label: 'Dash Equidistant' },
    { key: 'dashed_wide', label: 'Dash Wide' },
  ];

  const fillStyles: { key: FillStyle; label: string }[] = [
    { key: 'solid', label: 'Solid' },
    { key: 'hachure', label: 'Hachure' },
    { key: 'zig_zag', label: 'Zig Zag' },
    { key: 'zig_zag_line', label: 'Zig Zag Line' },
    { key: 'crosshatch', label: 'Crosshatch' },
    { key: 'dots', label: 'Dots' },
    { key: 'dashed', label: 'Dashed' },
  ];

  const presets = [2, 8, 16];
</script>

<div class="shaper-bar">
  <!-- Builder picker -->
  <div class="builder-wrap">
    <button class="builder-btn"
      onclick={() => showBuilders = !showBuilders}
      title="Shape Builder: {builderLabel(cfg.builderType)}">
      {builderLabel(cfg.builderType)}
      <span class="arrow">▼</span>
    </button>
    {#if showBuilders}
      <!-- svelte-ignore a11y-click-events-have-key-events -->
      <!-- svelte-ignore a11y-no-static-element-interactions -->
      <div class="builder-popover" role="menu" onclick={() => showBuilders = false} onkeydown={() => {}}>
        {#each builders as b}
          <button class="builder-item" class:active={cfg.builderType === b}
            onclick={() => { setBuilder(b); showBuilders = false; }}>
            {builderLabel(b)}
          </button>
        {/each}
      </div>
    {/if}
  </div>

  <div class="sep"></div>

  <!-- Style toggle -->
  <div class="style-toggles">
    <button class="toggle" class:active={cfg.style === 'smooth'} onclick={() => setStyle('smooth')}>Smooth</button>
    <button class="toggle" class:active={cfg.style === 'rough'} onclick={() => setStyle('rough')}>Rough</button>
  </div>

  <div class="sep"></div>

  <!-- Config popover -->
  <div class="config-wrap">
    <button class="cfg-btn" class:active={showConfig} onclick={() => showConfig = !showConfig} title="Shape Configuration">⚙</button>
    {#if showConfig}
      <!-- svelte-ignore a11y-click-events-have-key-events -->
      <!-- svelte-ignore a11y-no-static-element-interactions -->
      <div class="config-popover" role="dialog" onclick={() => {}} onkeydown={() => {}}>
        {#if cfg.style === 'smooth'}
          <div class="cfg-section">
            <div class="cfg-title">Line Cap</div>
            <div class="cfg-row">
              {#each lineCaps as lc}
                <button class="cfg-toggle" class:active={cfg.smoothLineCap === lc.key}
                  onclick={() => shaperStore.setState({ smoothLineCap: lc.key })}>
                  {lc.label}
                </button>
              {/each}
            </div>
          </div>
          <div class="cfg-section">
            <div class="cfg-title">Line Style</div>
            <select class="cfg-select" value={cfg.smoothLineStyle}
              onchange={e => shaperStore.setState({ smoothLineStyle: (e.target as HTMLSelectElement).value as LineStyle })}>
              {#each lineStyles as ls}
                <option value={ls.key}>{ls.label}</option>
              {/each}
            </select>
          </div>
        {:else}
          <div class="cfg-section">
            <div class="cfg-title">Fill Style</div>
            <select class="cfg-select" value={cfg.roughFillStyle}
              onchange={e => shaperStore.setState({ roughFillStyle: (e.target as HTMLSelectElement).value as FillStyle })}>
              {#each fillStyles as fs}
                <option value={fs.key}>{fs.label}</option>
              {/each}
            </select>
          </div>
          <div class="cfg-section">
            <div class="cfg-title">Hachure Angle</div>
            <div class="cfg-row">
              <input type="range" class="alpha-slider" min="-180" max="180" step="1" value={cfg.roughHachureAngle}
                oninput={e => shaperStore.setState({ roughHachureAngle: parseFloat((e.target as HTMLInputElement).value) })} />
              <span class="val">{cfg.roughHachureAngle}°</span>
            </div>
          </div>
        {/if}

        <div class="cfg-section">
          <div class="cfg-title">Constraints</div>
          <div class="cfg-row">
            <label class="cfg-check">
              <input type="checkbox" checked={cfg.constraintsEnabled}
                onchange={e => shaperStore.setState({ constraintsEnabled: (e.target as HTMLInputElement).checked })} />
              Enable by default
            </label>
          </div>
          <div class="cfg-row" style="margin-top:4px">
            <label class="cfg-check">
              <input type="checkbox" checked={cfg.constraintOneToOne}
                onchange={e => shaperStore.setState({ constraintOneToOne: (e.target as HTMLInputElement).checked })} />
              1:1
            </label>
            <label class="cfg-check">
              <input type="checkbox" checked={cfg.constraintThreeToTwo}
                onchange={e => shaperStore.setState({ constraintThreeToTwo: (e.target as HTMLInputElement).checked })} />
              3:2
            </label>
            <label class="cfg-check">
              <input type="checkbox" checked={cfg.constraintGolden}
                onchange={e => shaperStore.setState({ constraintGolden: (e.target as HTMLInputElement).checked })} />
              Golden
            </label>
          </div>
        </div>
      </div>
    {/if}
  </div>

  <div class="sep"></div>

  <!-- Width -->
  <div class="width-section">
    <span class="label">W</span>
    <button class="adj" onclick={() => setStrokeWidth(sw - 1)}>−</button>
    <span class="val">{sw.toFixed(1)}</span>
    <button class="adj" onclick={() => setStrokeWidth(sw + 1)}>+</button>
    {#each presets as p}
      <button class="preset-btn" class:active={sw === p} onclick={() => setStrokeWidth(p)}>{p}</button>
    {/each}
  </div>

  <div class="sep"></div>

  <!-- Stroke color -->
  <div class="color-group">
    <span class="label">S</span>
    <input type="color" class="color-input" value={colorToHex(sc)}
      oninput={e => setStrokeColor({ ...sc, r: parseInt(((e.target as HTMLInputElement).value).slice(1,3),16)/255, g: parseInt(((e.target as HTMLInputElement).value).slice(3,5),16)/255, b: parseInt(((e.target as HTMLInputElement).value).slice(5,7),16)/255 })}
      title="Stroke color" />
    <span class="label">A</span>
    <input type="range" class="alpha-slider" min="0" max="1" step="0.01" value={sc.a}
      oninput={e => setStrokeAlpha(parseFloat((e.target as HTMLInputElement).value))}
      title={`Stroke alpha: ${(sc.a * 100).toFixed(0)}%`} />
    <span class="val">{(sc.a * 100).toFixed(0)}%</span>
  </div>

  <div class="sep"></div>

  <!-- Fill color -->
  <div class="color-group">
    <span class="label">F</span>
    <input type="color" class="color-input" value={colorToHex(fc)}
      oninput={e => setFillColor({ ...fc, r: parseInt(((e.target as HTMLInputElement).value).slice(1,3),16)/255, g: parseInt(((e.target as HTMLInputElement).value).slice(3,5),16)/255, b: parseInt(((e.target as HTMLInputElement).value).slice(5,7),16)/255 })}
      title="Fill color" />
    <span class="label">A</span>
    <input type="range" class="alpha-slider" min="0" max="1" step="0.01" value={fc.a}
      oninput={e => setFillAlpha(parseFloat((e.target as HTMLInputElement).value))}
      title={`Fill alpha: ${(fc.a * 100).toFixed(0)}%`} />
    <span class="val">{(fc.a * 100).toFixed(0)}%</span>
  </div>
</div>

<style>
  .shaper-bar {
    display: flex;
    align-items: center;
    gap: 6px;
    padding: 4px 10px;
    background: #f5f5f5;
    border-bottom: 1px solid #ddd;
    min-height: 32px;
    font-size: 12px;
  }
  .builder-wrap { position: relative; }
  .builder-btn {
    padding: 3px 8px;
    border: 1px solid #ccc;
    border-radius: 4px;
    background: white;
    cursor: pointer;
    font-size: 12px;
    display: flex;
    align-items: center;
    gap: 4px;
    color: #333;
  }
  .builder-btn:hover { background: #e8e8e8; }
  .arrow { font-size: 8px; color: #888; }
  .builder-popover {
    position: absolute; top: 100%; left: 0; z-index: 110;
    background: white; border: 1px solid #ccc; border-radius: 6px;
    padding: 4px; min-width: 170px; box-shadow: 0 4px 12px rgba(0,0,0,0.15); margin-top: 4px;
    max-height: 300px; overflow-y: auto;
  }
  .builder-item {
    display: block; width: 100%; text-align: left;
    padding: 4px 10px; border: none; border-radius: 3px;
    background: white; cursor: pointer; font-size: 11px; color: #333;
  }
  .builder-item:hover { background: #e8e8e8; }
  .builder-item.active { background: #2962ff; color: white; }

  .style-toggles { display: flex; gap: 0; border: 1px solid #ccc; border-radius: 4px; overflow: hidden; }
  .toggle { padding: 3px 10px; border: none; background: white; cursor: pointer; font-size: 12px; color: #555; }
  .toggle + .toggle { border-left: 1px solid #ccc; }
  .toggle:hover { background: #e8e8e8; }
  .toggle.active { background: #2962ff; color: white; }
  .sep { width: 1px; height: 20px; background: #ddd; }

  .config-wrap { position: relative; }
  .cfg-btn { padding: 2px 6px; border: 1px solid #ccc; border-radius: 4px; background: white; cursor: pointer; font-size: 14px; }
  .cfg-btn.active, .cfg-btn:hover { background: #e8e8e8; }
  .config-popover {
    position: absolute; top: 100%; left: 0; z-index: 100;
    background: white; border: 1px solid #ccc; border-radius: 6px;
    padding: 10px; min-width: 220px; box-shadow: 0 4px 12px rgba(0,0,0,0.15); margin-top: 4px;
  }
  .cfg-section { margin-bottom: 8px; }
  .cfg-section:last-child { margin-bottom: 0; }
  .cfg-title { font-size: 10px; color: #888; margin-bottom: 3px; text-transform: uppercase; font-weight: 600; }
  .cfg-row { display: flex; gap: 4px; align-items: center; flex-wrap: wrap; }
  .cfg-toggle { padding: 2px 8px; border: 1px solid #ccc; border-radius: 3px; background: white; cursor: pointer; font-size: 11px; color: #555; }
  .cfg-toggle:hover { background: #e8e8e8; }
  .cfg-toggle.active { background: #2962ff; color: white; border-color: #2962ff; }
  .cfg-select { width: 100%; padding: 2px 4px; font-size: 11px; border: 1px solid #ccc; border-radius: 3px; }
  .cfg-num { width: 60px; padding: 2px 4px; font-size: 11px; border: 1px solid #ccc; border-radius: 3px; }
  .cfg-check { font-size: 11px; display: flex; align-items: center; gap: 3px; cursor: pointer; }
  .cfg-sub { font-size: 10px; color: #888; }

  .width-section { display: flex; align-items: center; gap: 4px; }
  .label { color: #888; font-size: 10px; }
  .adj { width: 18px; height: 18px; border: 1px solid #ccc; border-radius: 3px; background: #fafafa; cursor: pointer; font-size: 12px; display: flex; align-items: center; justify-content: center; padding: 0; }
  .adj:hover { background: #e8e8e8; }
  .val { font-size: 12px; min-width: 30px; text-align: center; font-weight: 500; }
  .preset-btn { padding: 1px 6px; border: 1px solid #ccc; border-radius: 3px; background: white; cursor: pointer; font-size: 10px; color: #555; }
  .preset-btn:hover { background: #e8e8e8; }
  .preset-btn.active { background: #2962ff; color: white; border-color: #2962ff; }

  .color-group { display: flex; align-items: center; gap: 3px; }
  .color-input { width: 20px; height: 20px; border: 1px solid #ccc; border-radius: 3px; cursor: pointer; padding: 0; }
  .alpha-slider { width: 50px; margin: 0; }
</style>
