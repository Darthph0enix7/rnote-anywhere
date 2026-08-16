<script lang="ts">
  import { brushStore, WIDTH_MIN, WIDTH_MAX, DENSITY_MIN, DENSITY_MAX, currentWidth, currentColor, currentPressureCurve } from '@/store/brushStore';
  import type { BrushStyleKind, BuilderType, BrushConfig } from '@/store/brushStore';
  import type { Color, PressureCurve, TexturedDotsDistribution, LineCap } from '@/types/rnote';

  let cfg = $state<BrushConfig>(brushStore.getState());
  brushStore.subscribe(s => { cfg = s; });

  function setStyle(s: BrushStyleKind) { brushStore.setState({ brushStyle: s }); }
  function setBuilder(b: BuilderType) { brushStore.setState({ builderType: b }); }

  function lineCapFor(c: BrushConfig): LineCap {
    if (c.brushStyle === 'marker') return c.markerLineCap;
    if (c.brushStyle === 'solid') return c.solidLineCap;
    return c.texturedLineCap;
  }

  function setLineCap(cap: LineCap) {
    if (cfg.brushStyle === 'marker') brushStore.setState({ markerLineCap: cap });
    else if (cfg.brushStyle === 'solid') brushStore.setState({ solidLineCap: cap });
    else brushStore.setState({ texturedLineCap: cap });
  }

  function setWidth(w: number) {
    const v = Math.max(WIDTH_MIN, Math.min(WIDTH_MAX, w));
    switch (cfg.brushStyle) {
      case 'marker': brushStore.setState({ markerWidth: v }); break;
      case 'solid': brushStore.setState({ solidWidth: v }); break;
      case 'textured': brushStore.setState({ texturedWidth: v }); break;
    }
  }

  function setColor(c: Color) {
    switch (cfg.brushStyle) {
      case 'marker': brushStore.setState({ markerColor: c }); break;
      case 'solid': brushStore.setState({ solidColor: c }); break;
      case 'textured': brushStore.setState({ texturedColor: c }); break;
    }
  }

  function setPressureCurve(pc: PressureCurve) {
    switch (cfg.brushStyle) {
      case 'marker': brushStore.setState({ markerPressureCurve: pc }); break;
      case 'solid': brushStore.setState({ solidPressureCurve: pc }); break;
      case 'textured': brushStore.setState({ texturedPressureCurve: pc }); break;
    }
  }

  function setDensity(d: number) { brushStore.setState({ texturedDensity: Math.max(DENSITY_MIN, Math.min(DENSITY_MAX, d)) }); }
  function setDistribution(d: TexturedDotsDistribution) { brushStore.setState({ texturedDistribution: d }); }

  const w = $derived(currentWidth(cfg));
  const clr = $derived(currentColor(cfg));
  const pc = $derived(currentPressureCurve(cfg));

  let showConfig = $state(false);

  const curves: { key: PressureCurve; label: string }[] = [
    { key: 'const', label: 'Constant' },
    { key: 'linear', label: 'Linear' },
    { key: 'sqrt', label: 'Square Root' },
    { key: 'cbrt', label: 'Cubic Root' },
    { key: 'pow2', label: 'Quad Parabola' },
    { key: 'pow3', label: 'Cubic Parabola' },
  ];

  const dists: { key: TexturedDotsDistribution; label: string }[] = [
    { key: 'Uniform', label: 'Uniform' },
    { key: 'Normal', label: 'Normal' },
    { key: 'Exponential', label: 'Exponential' },
    { key: 'ReverseExponential', label: 'Rev Exponential' },
  ];

  function colorToHex(c: Color): string {
    const r = Math.round(c.r * 255);
    const g = Math.round(c.g * 255);
    const b = Math.round(c.b * 255);
    return `#${r.toString(16).padStart(2,'0')}${g.toString(16).padStart(2,'0')}${b.toString(16).padStart(2,'0')}`;
  }

  function hexToColor(hex: string): Color {
    const r = parseInt(hex.slice(1,3), 16) / 255;
    const g = parseInt(hex.slice(3,5), 16) / 255;
    const b = parseInt(hex.slice(5,7), 16) / 255;
    return { r, g, b, a: clr.a };
  }

  function setAlpha(a: number) {
    const v = Math.max(0, Math.min(1, a));
    switch (cfg.brushStyle) {
      case 'marker': brushStore.setState({ markerColor: { ...cfg.markerColor, a: v } }); break;
      case 'solid': brushStore.setState({ solidColor: { ...cfg.solidColor, a: v } }); break;
      case 'textured': brushStore.setState({ texturedColor: { ...cfg.texturedColor, a: v } }); break;
    }
  }

  const presets = [2, 8, 16];
  const colorPresets: Color[] = [
    { r: 0, g: 0, b: 0, a: 1 },
    { r: 1, g: 1, b: 1, a: 1 },
    { r: 1, g: 0, b: 0, a: 1 },
    { r: 0, g: 0.5, b: 1, a: 1 },
    { r: 0, g: 0.7, b: 0.3, a: 1 },
    { r: 1, g: 0.8, b: 0, a: 1 },
    { r: 0.6, g: 0, b: 0.8, a: 1 },
    { r: 0, g: 0.6, b: 0.6, a: 1 },
  ];
</script>

<div class="brush-bar">
  <!-- Style selector -->
  <div class="style-toggles">
    <button class="toggle" class:active={cfg.brushStyle === 'marker'} onclick={() => setStyle('marker')}>Marker</button>
    <button class="toggle" class:active={cfg.brushStyle === 'solid'} onclick={() => setStyle('solid')}>Solid</button>
    <button class="toggle" class:active={cfg.brushStyle === 'textured'} onclick={() => setStyle('textured')}>Textured</button>
  </div>

  <div class="sep"></div>

  <!-- Config popover -->
  <div class="config-wrap">
    <button class="cfg-btn" class:active={showConfig} onclick={() => showConfig = !showConfig} title="Brush Configuration">⚙</button>
    {#if showConfig}
      <div class="config-popover">
        <div class="cfg-section">
          <div class="cfg-title">Path Modeling</div>
          <div class="cfg-row">
            {#each (['simple','curved','modeled'] as BuilderType[]) as b}
              <button class="cfg-toggle" class:active={cfg.builderType === b} onclick={() => setBuilder(b)}>
                {b === 'simple' ? 'Simple' : b === 'curved' ? 'Curved' : 'Modeled'}
              </button>
            {/each}
          </div>
        </div>

        {#if cfg.brushStyle === 'solid' || cfg.brushStyle === 'marker'}
          <div class="cfg-section">
            <div class="cfg-title">Pressure Curve</div>
            <select class="cfg-select" value={pc} onchange={e => setPressureCurve((e.target as HTMLSelectElement).value as PressureCurve)}>
              {#each curves as c}
                {#if cfg.brushStyle === 'solid' || c.key === 'const'}
                  <option value={c.key}>{c.label}</option>
                {/if}
              {/each}
            </select>
          </div>
          <div class="cfg-section">
            <div class="cfg-title">Line Cap</div>
            <div class="cfg-row">
              {#each (['rounded', 'straight'] as LineCap[]) as cap}
                <button class="cfg-toggle" class:active={lineCapFor(cfg) === cap} onclick={() => setLineCap(cap)}>
                  {cap === 'rounded' ? 'Rounded' : 'Straight'}
                </button>
              {/each}
            </div>
          </div>
        {/if}

        {#if cfg.brushStyle === 'textured'}
          <div class="cfg-section">
            <div class="cfg-title">Textured Brush Style</div>
            <select class="cfg-select" value={cfg.texturedPrototype}
              onchange={e => brushStore.setState({ texturedPrototype: (e.target as HTMLSelectElement).value as BrushConfig['texturedPrototype'] })}>
              <option value="roughbristle">Heavy Oil Bristles</option>
              <option value="dryrake">Artistic Dry Rake (Filbert Oil)</option>
              <option value="charcoal">Chunky Charcoal / Dry Chisel</option>
              <option value="sumirake">Sumi / Manga Split-Nib</option>
              <option value="hull">Noise Hull (Contour)</option>
              <option value="sprite">Legacy Sprite Dots</option>
            </select>
          </div>
          <div class="cfg-section">
            <div class="cfg-title">Line Cap</div>
            <div class="cfg-row">
              {#each (['rounded', 'straight'] as LineCap[]) as cap}
                <button class="cfg-toggle" class:active={lineCapFor(cfg) === cap} onclick={() => setLineCap(cap)}>
                  {cap === 'rounded' ? 'Rounded' : 'Straight'}
                </button>
              {/each}
            </div>
          </div>
          <div class="cfg-section">
            <div class="cfg-title">Density (dots/10×10)</div>
            <input type="number" class="cfg-num" value={cfg.texturedDensity} step="0.1" min={DENSITY_MIN} max={DENSITY_MAX}
              oninput={e => setDensity(parseFloat((e.target as HTMLInputElement).value))} />
          </div>
          <div class="cfg-section">
            <div class="cfg-title">Distribution</div>
            <select class="cfg-select" value={cfg.texturedDistribution} onchange={e => setDistribution((e.target as HTMLSelectElement).value as TexturedDotsDistribution)}>
              {#each dists as d}
                <option value={d.key}>{d.label}</option>
              {/each}
            </select>
          </div>
          <div class="cfg-section">
            <div class="cfg-title">Pressure Curve</div>
            <select class="cfg-select" value={pc} onchange={e => setPressureCurve((e.target as HTMLSelectElement).value as PressureCurve)}>
              {#each curves as c}
                <option value={c.key}>{c.label}</option>
              {/each}
            </select>
          </div>
        {/if}

        <div class="cfg-section">
          <div class="cfg-title">Pressure Input</div>
          <div class="cfg-row">
            <label class="cfg-check">
              <input type="checkbox" checked={cfg.pressureEnabled}
                onchange={e => brushStore.setState({ pressureEnabled: (e.target as HTMLInputElement).checked })} />
              Enable pressure
            </label>
          </div>
          {#if cfg.pressureEnabled}
            <div class="cfg-row" style="margin-top:4px">
              <span class="cfg-sub">Sensitivity:</span>
              <input type="range" class="alpha-slider" min="0.1" max="3" step="0.1" value={cfg.pressureSensitivity}
                oninput={e => brushStore.setState({ pressureSensitivity: parseFloat((e.target as HTMLInputElement).value) })} />
              <span class="val">{cfg.pressureSensitivity.toFixed(1)}</span>
            </div>
            <div class="cfg-row" style="margin-top:2px">
              <span class="cfg-sub" style="margin-right:4px">Min:</span>
              <input type="number" class="cfg-num" value={cfg.pressureMin} step="0.01" min="0" max="1"
                oninput={e => brushStore.setState({ pressureMin: parseFloat((e.target as HTMLInputElement).value) })} />
              <span class="cfg-sub" style="margin:0 2px">Max:</span>
              <input type="number" class="cfg-num" value={cfg.pressureMax} step="0.01" min="0" max="1"
                oninput={e => brushStore.setState({ pressureMax: parseFloat((e.target as HTMLInputElement).value) })} />
            </div>
          {/if}
        </div>
      </div>
    {/if}
  </div>

  <div class="sep"></div>

  <!-- Width -->
  <div class="width-section">
    <span class="label">W</span>
    <button class="adj" onclick={() => setWidth(w - 1)}>−</button>
    <span class="val">{w.toFixed(1)}</span>
    <button class="adj" onclick={() => setWidth(w + 1)}>+</button>
    {#each presets as p}
      <button class="preset-btn" class:active={w === p} onclick={() => setWidth(p)}>{p}</button>
    {/each}
  </div>

  <div class="sep"></div>

  <!-- Color -->
  <div class="color-section">
    {#each colorPresets as c}
      <button
        class="color-swatch"
        style="background:{colorToHex(c)};"
        class:active={clr.r === c.r && clr.g === c.g && clr.b === c.b && clr.a === c.a}
        onclick={() => setColor(c)}
        title={colorToHex(c)}
      ></button>
    {/each}
    <input type="color" class="color-input" value={colorToHex(clr)}
      oninput={e => setColor(hexToColor((e.target as HTMLInputElement).value))} title="Custom color" />
  </div>

  <!-- Alpha slider -->
  <div class="alpha-section">
    <span class="label">A</span>
    <input type="range" class="alpha-slider" min="0" max="1" step="0.01" value={clr.a}
      oninput={e => setAlpha(parseFloat((e.target as HTMLInputElement).value))}
      title={`Alpha: ${(clr.a * 100).toFixed(0)}%`} />
    <span class="val">{(clr.a * 100).toFixed(0)}%</span>
  </div>
</div>

<style>
  .brush-bar {
    display: flex;
    align-items: center;
    gap: 6px;
    padding: 4px 10px;
    background: #f5f5f5;
    border-bottom: 1px solid #ddd;
    min-height: 32px;
    font-size: 12px;
  }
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
  .cfg-row { display: flex; gap: 4px; }
  .cfg-toggle { padding: 2px 8px; border: 1px solid #ccc; border-radius: 3px; background: white; cursor: pointer; font-size: 11px; color: #555; }
  .cfg-toggle:hover { background: #e8e8e8; }
  .cfg-toggle.active { background: #2962ff; color: white; border-color: #2962ff; }
  .cfg-select { width: 100%; padding: 2px 4px; font-size: 11px; border: 1px solid #ccc; border-radius: 3px; }
  .cfg-num { width: 60px; padding: 2px 4px; font-size: 11px; border: 1px solid #ccc; border-radius: 3px; }

  .width-section { display: flex; align-items: center; gap: 4px; }
  .label { color: #888; font-size: 10px; }
  .adj { width: 18px; height: 18px; border: 1px solid #ccc; border-radius: 3px; background: #fafafa; cursor: pointer; font-size: 12px; display: flex; align-items: center; justify-content: center; padding: 0; }
  .adj:hover { background: #e8e8e8; }
  .val { font-size: 12px; min-width: 30px; text-align: center; font-weight: 500; }
  .preset-btn { padding: 1px 6px; border: 1px solid #ccc; border-radius: 3px; background: white; cursor: pointer; font-size: 10px; color: #555; }
  .preset-btn:hover { background: #e8e8e8; }
  .preset-btn.active { background: #2962ff; color: white; border-color: #2962ff; }

  .color-section { display: flex; align-items: center; gap: 3px; }
  .color-swatch { width: 20px; height: 20px; border: 2px solid #ddd; border-radius: 3px; cursor: pointer; padding: 0; }
  .color-swatch.active, .color-swatch:hover { border-color: #2962ff; }
  .color-input { width: 22px; height: 20px; border: 1px solid #ccc; border-radius: 3px; cursor: pointer; padding: 0; }

  .alpha-section { display: flex; align-items: center; gap: 3px; margin-right: 4px; }
  .alpha-slider { width: 60px; margin: 0; }
  .cfg-check { font-size: 11px; display: flex; align-items: center; gap: 3px; cursor: pointer; }
  .cfg-sub { font-size: 10px; color: #888; }
</style>
