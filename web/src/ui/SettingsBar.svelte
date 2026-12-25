<script lang="ts">
// The floating pen settings bar. After desktop Rnote's pens sidebar: a narrow
// vertical bar on the left with the current tool as an icon button, a gear
// button, the stroke width as plus / value / minus, and the three quick widths
// as dots of growing size. Styles, shapes and the further options open in
// popovers next to the bar. On a phone the bar folds into a slim row.
import { tick } from 'svelte';
import type { EngineConfig, PressureCurve, ShapeBuilder, BrushStyle } from '../editor/config';
import { ui, setSlotWidth } from './state.svelte';
import {
  BRUSH_STYLES, PRESSURE_CURVES, PATH_MODELS, SHAPE_GROUPS, shapeLabel, LINE_CAPS, LINE_STYLES,
  ROUGH_FILLS, CONSTRAINT_RATIOS, TEXT_ALIGNMENTS, SELECTOR_STYLES, TOOL_STYLES, ERASER_STYLES,
  clampNumber, parseNumber, roundTo, formatNumber, ERASER_WIDTH_MIN, ERASER_WIDTH_MAX,
  STROKE_WIDTH_MIN, STROKE_WIDTH_MAX, DENSITY_MIN, DENSITY_MAX, FONT_SIZE_MIN, FONT_SIZE_MAX,
} from './pens';
import { withConfig, brushOptionsFor, shaperConfig, type ShaperView } from './penconfig';
import { SHAPE_ICON } from './penicons';
import Icon from './Icon.svelte';
import type { TextFormat } from './textformat';

interface Props {
  config: EngineConfig;
  tool: string;
  fonts: string[];
  onChange: (next: EngineConfig) => void;
  /** Text formatting buttons, applied to the selected text when typing. */
  onTextFormat?: (change: TextFormat) => void;
}

let { config, tool, fonts, onChange, onTextFormat }: Props = $props();

/** The open popover: 'tool', 'style', 'shapes', 'config', 'width', or null. */
let pop = $state<string | null>(null);
/** The quick width being edited (a small popover inside the width popover). */
let editPreset = $state<number | null>(null);
let editPresetText = $state('');

const pens = $derived(config.pens_config);
const brush = $derived(pens.brush_config);
const shaper = $derived(shaperConfig(config));
const typewriter = $derived(config.pens_config.typewriter_config);
const style = $derived(typewriter.text_style);
const eraser = $derived(pens.eraser_config);
const selector = $derived(pens.selector_config);
const tools = $derived(pens.tools_config);

$effect(() => {
  // Another pen was picked: close the popovers of the old one.
  void tool;
  pop = null;
  editPreset = null;
});

/** Escape closes the open popover before the editor or the app sees the key. */
$effect(() => {
  if (typeof window === 'undefined') return;
  if (pop === null) return;
  const onKey = (e: KeyboardEvent) => {
    if (e.key !== 'Escape') return;
    e.preventDefault();
    e.stopPropagation();
    if (editPreset !== null) editPreset = null;
    else pop = null;
  };
  window.addEventListener('keydown', onKey, true);
  return () => window.removeEventListener('keydown', onKey, true);
});
// A pointer down outside the bar and its popovers closes them.
$effect(() => {
  if (typeof window === 'undefined') return;
  if (pop === null) return;
  const onDown = (e: PointerEvent) => {
    const t = e.target as Element | null;
    if (t?.closest('[data-testid="settings-bar"]') || t?.closest('[data-popover]')) return;
    editPreset = null;
    pop = null;
  };
  // After the click that opened the popover has been handled.
  let added = false;
  void tick().then(() => { if (!added) { added = true; window.addEventListener('pointerdown', onDown, true); } });
  return () => { if (added) window.removeEventListener('pointerdown', onDown, true); };
});

type WidthKind = 'brush' | 'shaper' | 'eraser';
const widthKind = $derived<WidthKind>(tool === 'shaper' ? 'shaper' : tool === 'eraser' ? 'eraser' : 'brush');

/** The stroke width the current pen draws with. */
const width = $derived.by(() => {
  if (tool === 'shaper') return shaper.style === 'rough' ? shaper.rough_options.stroke_width : shaper.smooth_options.stroke_width;
  if (tool === 'eraser') return eraser.width;
  return brushOptionsFor(config, brush.style).stroke_width;
});
const presets = $derived(ui.slots.v[widthKind]);
const toolTitle = $derived(
  tool === 'brush' ? 'Brush' : tool === 'shaper' ? 'Shaper' : tool === 'typewriter' ? 'Typewriter'
    : tool === 'eraser' ? 'Eraser' : tool === 'selector' ? 'Selector' : 'Tools',
);
const toolIcon = $derived('pen-' + tool);
const hasWidth = $derived(tool === 'brush' || tool === 'shaper' || tool === 'eraser');
/** The tool style popover has choices for these pens only: the typewriter has its own font popover. */
const hasToolStyle = $derived(tool === 'brush' || tool === 'shaper' || tool === 'eraser' || tool === 'selector' || tool === 'tools');
/** The further options hold something besides a sentence for the brush, shaper, selector and tools. */
const hasOptions = $derived(tool === 'brush' || tool === 'shaper' || tool === 'selector' || tool === 'tools');

function update(change: (draft: EngineConfig) => void): void {
  onChange(withConfig(config, change));
}

function toggle(name: string): void {
  pop = pop === name ? null : name;
  editPreset = null;
}

// ---- Width -------------------------------------------------------------
let widthText = $state('');
let widthFocus = $state(false);
$effect(() => {
  const v = formatNumber(width, 1);
  if (!widthFocus) widthText = v;
});

function setWidth(raw: number): void {
  if (widthKind === 'eraser') {
    const w = clampNumber(Math.round(raw), ERASER_WIDTH_MIN, ERASER_WIDTH_MAX);
    widthText = String(w);
    update((d) => { d.pens_config.eraser_config.width = w; });
    return;
  }
  const w = clampNumber(roundTo(raw, 1), STROKE_WIDTH_MIN, STROKE_WIDTH_MAX);
  widthText = formatNumber(w, 1);
  if (widthKind === 'shaper') {
    update((d) => {
      const s = shaperConfig(d);
      if (s.style === 'rough') s.rough_options.stroke_width = w;
      else s.smooth_options.stroke_width = w;
    });
  } else {
    update((d) => {
      const b = d.pens_config.brush_config;
      const key = b.style === 'marker' ? 'marker_options' : b.style === 'solid' ? 'solid_options' : 'textured_options';
      (b[key] as { stroke_width: number }).stroke_width = w;
    });
  }
}

function commitWidth(): void {
  const n = parseNumber(widthText);
  if (n === null) { widthText = formatNumber(width, 1); return; }
  setWidth(n);
  widthFocus = false;
}

/** The step of the plus and minus buttons: 0.5 under 10 px, 1 above (desktop climbs by 0.5). */
function stepWidth(direction: 1 | -1): void {
  const step = widthKind === 'eraser' ? 1 : width < 10 ? 0.5 : 1;
  setWidth(width + direction * step);
}

function startEditPreset(index: number): void {
  editPreset = index;
  editPresetText = String(presets[index] ?? '');
}

function commitEditPreset(index: number): void {
  const n = parseNumber(editPresetText);
  editPreset = null;
  if (n === null) return;
  if (widthKind === 'eraser') setSlotWidth('eraser', index, clampNumber(Math.round(n), ERASER_WIDTH_MIN, ERASER_WIDTH_MAX));
  else setSlotWidth(widthKind, index, clampNumber(roundTo(n, 1), STROKE_WIDTH_MIN, STROKE_WIDTH_MAX));
}

/** Dot diameter of a quick width, growing with the width, from 3 to 18 pixels. */
function dotSize(w: number): number {
  const max = widthKind === 'eraser' ? 40 : 24;
  return Math.round(3 + 15 * Math.min(1, Math.log1p(w) / Math.log1p(max)));
}

// ---- Brush ---------------------------------------------------------------
function setBrushStyle(next: BrushStyle): void {
  update((d) => { d.pens_config.brush_config.style = next; });
}
function setCurve(curve: PressureCurve): void {
  update((d) => {
    const b = d.pens_config.brush_config;
    const key = b.style === 'marker' ? 'marker_options' : b.style === 'solid' ? 'solid_options' : 'textured_options';
    (b[key] as { pressure_curve: PressureCurve }).pressure_curve = curve;
  });
}
function setBuilder(id: EngineConfig['pens_config']['brush_config']['builder_type']): void {
  update((d) => { d.pens_config.brush_config.builder_type = id; });
}
function setTexture(texture: 'dots' | 'bristles'): void {
  update((d) => { d.pens_config.brush_config.texture = texture; });
}
function setDensity(value: number): void {
  update((d) => { d.pens_config.brush_config.textured_options.density = clampNumber(roundTo(value, 1), DENSITY_MIN, DENSITY_MAX); });
}
const brushCurve = $derived(brushOptionsFor(config, brush.style).pressure_curve);

// ---- Shaper --------------------------------------------------------------
function setShape(id: ShapeBuilder): void {
  update((d) => { shaperConfig(d).builder_type = id; });
}
function setShaperStyle(next: 'smooth' | 'rough'): void {
  update((d) => { shaperConfig(d).style = next; });
}
function setLineCap(cap: string): void {
  update((d) => {
    const s = shaperConfig(d).smooth_options;
    s.line_cap = cap as ShaperView['smooth_options']['line_cap'];
    // Choosing a straight cap while the line is dotted turns it solid.
    if (cap === 'straight' && s.line_style === 'dotted') s.line_style = 'solid';
  });
}
function setLineStyle(next: string): void {
  update((d) => {
    const s = shaperConfig(d).smooth_options;
    s.line_style = next;
    // A dotted line needs a round cap to show its dots.
    if (next === 'dotted') s.line_cap = 'rounded';
  });
}
function setFillStyle(next: string): void {
  update((d) => { shaperConfig(d).rough_options.fill_style = next; });
}
function setHachure(value: number): void {
  update((d) => { shaperConfig(d).rough_options.hachure_angle = clampNumber(Math.round(value), -180, 180); });
}
function setHighlightMode(on: boolean): void {
  update((d) => { shaperConfig(d).highlight_mode = on; });
}
function setHighlightOpacity(value: number): void {
  update((d) => { shaperConfig(d).highlight_opacity = clampNumber(value, 0, 100) / 100; });
}
function setConstraints(on: boolean): void {
  update((d) => { shaperConfig(d).constraints.enabled = on; });
}
function toggleRatio(ratio: string): void {
  update((d) => {
    const c = shaperConfig(d).constraints;
    c.ratios = c.ratios.includes(ratio) ? c.ratios.filter((r) => r !== ratio) : [...c.ratios, ratio];
  });
}

// ---- Typewriter ----------------------------------------------------------
let fontText = $state('');
let sizeText = $state('');
let sizeFocus = $state(false);
let twText = $state('');
let twFocus = $state(false);
$effect(() => { fontText = style.font_family; });
$effect(() => { if (!sizeFocus) sizeText = String(style.font_size); });
$effect(() => { if (!twFocus) twText = String(Math.round(typewriter.text_width)); });

function setFont(family: string): void {
  update((d) => { d.pens_config.typewriter_config.text_style.font_family = family; });
  onTextFormat?.({ kind: 'font_family', family });
}
function setFontSize(size: number): void {
  const s = clampNumber(Math.round(size), FONT_SIZE_MIN, FONT_SIZE_MAX);
  sizeText = String(s);
  update((d) => { d.pens_config.typewriter_config.text_style.font_size = s; });
  onTextFormat?.({ kind: 'font_size', size: s });
}
function commitFontSize(): void {
  const n = parseNumber(sizeText);
  if (n === null) { sizeText = String(style.font_size); return; }
  setFontSize(n);
}
function toggleBold(): void {
  const next = style.font_weight >= 600 ? 500 : 700;
  update((d) => { d.pens_config.typewriter_config.text_style.font_weight = next; });
  onTextFormat?.({ kind: 'bold', on: next >= 600 });
}
function toggleItalic(): void {
  const on = style.font_style !== 'italic';
  update((d) => { d.pens_config.typewriter_config.text_style.font_style = on ? 'italic' : 'regular'; });
  onTextFormat?.({ kind: 'italic', on });
}
// Underline and strikethrough are not fields of text_style: they exist only as
// attributes of the selected text, so they go through the text format action.
function toggleUnderline(): void { onTextFormat?.({ kind: 'underline', on: true }); }
function toggleStrike(): void { onTextFormat?.({ kind: 'strikethrough', on: true }); }
function resetAttributes(): void {
  update((d) => {
    const ts = d.pens_config.typewriter_config.text_style;
    ts.font_weight = 500;
    ts.font_style = 'regular';
  });
  onTextFormat?.({ kind: 'reset' });
}
function setAlign(alignment: 'start' | 'center' | 'end' | 'fill'): void {
  update((d) => { d.pens_config.typewriter_config.text_style.alignment = alignment; });
  onTextFormat?.({ kind: 'align', alignment });
}
function setTextWidth(w: number): void {
  update((d) => { d.pens_config.typewriter_config.text_width = clampNumber(Math.round(w), 10, 100000); });
}
function commitTextWidth(): void {
  const n = parseNumber(twText);
  if (n === null) { twText = String(Math.round(typewriter.text_width)); return; }
  twText = String(Math.round(clampNumber(n, 10, 100000)));
  setTextWidth(n);
}
function insertEmoji(): void {
  window.dispatchEvent(new CustomEvent('rnote-open-emoji'));
}

// ---- Eraser ----------------------------------------------------------------
function setEraserStyle(next: 'trash_colliding_strokes' | 'split_colliding_strokes'): void {
  update((d) => { d.pens_config.eraser_config.style = next; });
}

// ---- Selector ----------------------------------------------------------------
function setSelectorStyle(next: 'polygon' | 'rectangle' | 'single' | 'intersectingpath'): void {
  update((d) => { d.pens_config.selector_config.style = next; });
}
function setLockAspect(on: boolean): void {
  update((d) => { d.pens_config.selector_config.resize_lock_aspectratio = on; });
}

// ---- Tools ---------------------------------------------------------------------
function setToolStyle(next: 'verticalspace' | 'offsetcamera' | 'zoom' | 'laser'): void {
  update((d) => { d.pens_config.tools_config.style = next; });
}
function setVerticalLimit(which: 'limit_movement_horizontal_borders' | 'limit_movement_vertical_borders', on: boolean): void {
  update((d) => { d.pens_config.tools_config.verticalspace_tool_config[which] = on; });
}

const canvasFonts = $derived.by(() => {
  const list = [...fonts];
  if (!list.includes(style.font_family)) list.unshift(style.font_family);
  return list;
});

const shapeGroups = $derived(SHAPE_GROUPS);
const brushStyles = $derived(BRUSH_STYLES);
const shapeLabelNow = $derived(shapeLabel(shaper.builder_type));
</script>

<div class="settings-bar floating chrome" class:flipped={ui.prefs.v.leftHanded} role="region" aria-label="{toolTitle} settings" data-testid="settings-bar" data-tool={tool}>
  <!-- Current tool: opens the tool style popover. The typewriter has no
       style choices, so there its button is only the icon, not a panel opener. -->
  {#if hasToolStyle}
    <button
      class="sb-tool"
      class:on={pop === 'tool'}
      type="button"
      aria-label="{toolTitle} style"
      aria-haspopup="dialog"
      aria-expanded={pop === 'tool'}
      title={toolTitle}
      data-testid="settings-tool"
      onclick={() => toggle('tool')}
    >
      <Icon name={toolIcon} size={22} />
    </button>
  {:else}
    <span class="sb-tool sb-tool-static" role="img" aria-label={toolTitle} title={toolTitle} data-testid="settings-tool-static">
      <Icon name={toolIcon} size={22} />
    </span>
  {/if}

  <!-- Shaper: the shape picker -->
  {#if tool === 'shaper'}
    <button
      class="sb-tool sb-shape"
      class:on={pop === 'shapes'}
      type="button"
      aria-label="Shape builder: {shapeLabelNow}"
      aria-haspopup="dialog"
      aria-expanded={pop === 'shapes'}
      title={shapeLabelNow}
      data-testid="settings-shape"
      onclick={() => toggle('shapes')}
    >
      <Icon name={SHAPE_ICON[shaper.builder_type] ?? 'shapebuilder-line'} size={22} />
    </button>
  {/if}

  <!-- Width: plus, value, minus, then the three quick widths as dots -->
  {#if hasWidth}
    <div class="sb-width" role="group" aria-label="Stroke width">
      <button class="sb-icon" type="button" aria-label="Wider" title="Wider" data-testid="width-plus" onclick={() => stepWidth(1)}>
        <Icon name="plus" size={16} />
      </button>
      <input
        class="sb-width-input"
        type="text"
        inputmode="decimal"
        autocomplete="off"
        aria-label="Stroke width in pixels"
        title="Edit Stroke Size"
        data-testid="width-value"
        bind:value={widthText}
        onfocus={() => (widthFocus = true)}
        onblur={() => { widthFocus = false; commitWidth(); }}
        onchange={commitWidth}
        onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); commitWidth(); (e.currentTarget as HTMLInputElement).blur(); } }}
      />
      <button class="sb-icon" type="button" aria-label="Narrower" title="Narrower" data-testid="width-minus" onclick={() => stepWidth(-1)}>
        <Icon name="minus" size={16} />
      </button>
      <div class="sb-dots" role="group" aria-label="Quick widths">
        {#each presets as w, i (i)}
          {#if editPreset === i}
            <input
              class="sb-dot-input"
              type="text"
              inputmode="decimal"
              autocomplete="off"
              aria-label="Quick width {i + 1} in pixels"
              data-testid="width-preset-input-{i}"
              bind:value={editPresetText}
              onblur={() => commitEditPreset(i)}
              onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); commitEditPreset(i); } else if (e.key === 'Escape') { e.preventDefault(); editPreset = null; } }}
            />
          {:else}
            <button
              class="sb-dot"
              class:on={Math.abs(width - w) < 0.05}
              type="button"
              style="--dot: {dotSize(w)}px"
              aria-label="Quick width {w} px"
              aria-pressed={Math.abs(width - w) < 0.05}
              title="{w} px: click to use, double-click or right-click to change"
              data-testid="width-preset-{i}"
              onclick={() => setWidth(w)}
              ondblclick={() => startEditPreset(i)}
              oncontextmenu={(e) => { e.preventDefault(); startEditPreset(i); }}
            ><span class="dot-mark"></span></button>
          {/if}
        {/each}
      </div>
    </div>
  {/if}

  <!-- Further options -->
  {#if hasOptions && tool !== 'typewriter'}
    <button
      class="sb-tool"
      class:on={pop === 'config'}
      type="button"
      aria-label="Further options"
      aria-haspopup="dialog"
      aria-expanded={pop === 'config'}
      title="Options"
      data-testid="settings-options"
      onclick={() => toggle('config')}
    >
      <Icon name="gear" size={20} />
    </button>
  {/if}

  <!-- Popovers, next to the bar -->
  {#if pop === 'tool'}
    <div class="sb-pop" data-popover data-testid="settings-pop-tool" role="dialog" aria-label="{toolTitle} style">
      <div class="pop-head"><h3>{tool === 'shaper' ? 'Shaper Style' : tool === 'eraser' ? 'Eraser Style' : tool === 'brush' ? 'Brush Style' : tool === 'tools' ? 'Tool' : tool === 'selector' ? 'Selector Style' : 'Typewriter'}</h3>
        <button class="sb-icon pop-close" type="button" aria-label="Close" onclick={() => (pop = null)}><Icon name="close" size={16} /></button>
      </div>
      {#if tool === 'brush'}
        <div class="choice-col" role="radiogroup" aria-label="Brush style">
          {#each brushStyles as s (s.id)}
            <button class="choice" class:on={brush.style === s.id} type="button" role="radio" aria-checked={brush.style === s.id} data-testid="brush-style-{s.id}" onclick={() => setBrushStyle(s.id)}>
              <span class="choice-text"><span class="choice-name">{s.label}</span><span class="choice-hint">{s.hint}</span></span>
              <span class="choice-mark">{#if brush.style === s.id}<Icon name="check" size={16} />{/if}</span>
            </button>
          {/each}
        </div>
      {:else if tool === 'shaper'}
        <div class="choice-col" role="radiogroup" aria-label="Shaper style">
          <button class="choice" class:on={shaper.style === 'smooth'} type="button" role="radio" aria-checked={shaper.style === 'smooth'} data-testid="shaper-style-smooth" onclick={() => setShaperStyle('smooth')}>
            <span class="choice-text"><span class="choice-name">Smooth</span></span>
            <span class="choice-mark">{#if shaper.style === 'smooth'}<Icon name="check" size={16} />{/if}</span>
          </button>
          <button class="choice" class:on={shaper.style === 'rough'} type="button" role="radio" aria-checked={shaper.style === 'rough'} data-testid="shaper-style-rough" onclick={() => setShaperStyle('rough')}>
            <span class="choice-text"><span class="choice-name">Rough</span></span>
            <span class="choice-mark">{#if shaper.style === 'rough'}<Icon name="check" size={16} />{/if}</span>
          </button>
        </div>
      {:else if tool === 'eraser'}
        <div class="choice-col" role="radiogroup" aria-label="Eraser style">
          {#each ERASER_STYLES as s (s.id)}
            <button class="choice" class:on={eraser.style === s.id} type="button" role="radio" aria-checked={eraser.style === s.id} data-testid="eraser-mode-{s.id}" onclick={() => setEraserStyle(s.id)}>
              <span class="choice-text"><span class="choice-name">{s.label}</span><span class="choice-hint">{s.hint}</span></span>
              <span class="choice-mark">{#if eraser.style === s.id}<Icon name="check" size={16} />{/if}</span>
            </button>
          {/each}
        </div>
      {:else if tool === 'selector'}
        <div class="choice-col" role="radiogroup" aria-label="Selector style">
          {#each SELECTOR_STYLES as s (s.id)}
            <button class="choice" class:on={selector.style === s.id} type="button" role="radio" aria-checked={selector.style === s.id} data-testid="selector-style-{s.id}" onclick={() => setSelectorStyle(s.id)}>
              <span class="choice-text"><span class="choice-name">{s.label}</span></span>
              <span class="choice-mark">{#if selector.style === s.id}<Icon name="check" size={16} />{/if}</span>
            </button>
          {/each}
        </div>
      {:else if tool === 'tools'}
        <div class="choice-col" role="radiogroup" aria-label="Tool style">
          {#each TOOL_STYLES as s (s.id)}
            <button class="choice" class:on={tools.style === s.id} type="button" role="radio" aria-checked={tools.style === s.id} data-testid="toolstyle-{s.id}" onclick={() => setToolStyle(s.id)}>
              <span class="choice-text"><span class="choice-name">{s.label}</span></span>
              <span class="choice-mark">{#if tools.style === s.id}<Icon name="check" size={16} />{/if}</span>
            </button>
          {/each}
        </div>
      {/if}
    </div>
  {:else if pop === 'shapes'}
    <div class="sb-pop sb-wide" data-popover data-testid="settings-pop-shapes" role="dialog" aria-label="Shape builders">
      <div class="pop-head"><h3>Shape Builders</h3>
        <button class="sb-icon pop-close" type="button" aria-label="Close" onclick={() => (pop = null)}><Icon name="close" size={16} /></button>
      </div>
      {#each shapeGroups as group (group.title)}
        <div class="sub-label">{group.title}</div>
        <div class="shape-grid" role="radiogroup" aria-label={group.title}>
          {#each group.items as item (item.id)}
            <button class="shape-btn" class:on={shaper.builder_type === item.id} type="button" role="radio" aria-checked={shaper.builder_type === item.id} aria-label={item.label} title={item.label} data-testid="shape-{item.id}" onclick={() => setShape(item.id)}>
              <Icon name={SHAPE_ICON[item.id] ?? 'shapebuilder-line'} size={22} />
            </button>
          {/each}
        </div>
      {/each}
    </div>
  {:else if pop === 'config'}
    <div class="sb-pop sb-wide" data-popover data-testid="settings-pop-config" role="dialog" aria-label="{toolTitle} options">
      <div class="pop-head"><h3>{toolTitle} Configuration</h3>
        <button class="sb-icon pop-close" type="button" aria-label="Close" onclick={() => (pop = null)}><Icon name="close" size={16} /></button>
      </div>
      {#if tool === 'brush'}
        <div class="sub-label">Path Modelling</div>
        <div class="choice-col" role="radiogroup" aria-label="Path modelling">
          {#each PATH_MODELS as p (p.id)}
            <button class="choice" class:on={brush.builder_type === p.id} type="button" role="radio" aria-checked={brush.builder_type === p.id} data-testid="brush-builder-{p.id}" onclick={() => setBuilder(p.id)}>
              <span class="choice-text"><span class="choice-name">{p.label}</span><span class="choice-hint">{p.hint}</span></span>
              <span class="choice-mark">{#if brush.builder_type === p.id}<Icon name="check" size={16} />{/if}</span>
            </button>
          {/each}
        </div>
        <div class="sub-label">Pressure Curve</div>
        <div class="chips" role="radiogroup" aria-label="Pressure curve">
          {#each PRESSURE_CURVES as c (c.id)}
            <button class="chip" class:on={brushCurve === c.id} type="button" role="radio" aria-checked={brushCurve === c.id} title={c.hint} data-testid="brush-curve-{c.id}" onclick={() => setCurve(c.id)}>{c.label}</button>
          {/each}
        </div>
        <p class="hint">{PRESSURE_CURVES.find((c) => c.id === brushCurve)?.hint}</p>
        {#if brush.style === 'textured'}
          <div class="sub-label">Texture</div>
          <div class="chips" role="radiogroup" aria-label="Texture">
            <button class="chip" class:on={brush.texture === 'dots'} type="button" role="radio" aria-checked={brush.texture === 'dots'} data-testid="brush-texture-dots" onclick={() => setTexture('dots')}>Dots</button>
            <button class="chip" class:on={brush.texture === 'bristles'} type="button" role="radio" aria-checked={brush.texture === 'bristles'} data-testid="brush-texture-bristles" onclick={() => setTexture('bristles')}>Bristles</button>
          </div>
          <div class="field-row">
            <label class="field-label" for="density">Density <span data-testid="density-value">{roundTo(brush.textured_options.density, 1)}</span></label>
            <input id="density" class="range" type="range" min={DENSITY_MIN} max={DENSITY_MAX} step="0.1" value={brush.textured_options.density} data-testid="density-range" oninput={(e) => setDensity(Number((e.currentTarget as HTMLInputElement).value))} />
          </div>
          <p class="hint">The density is the amount of dots per 10x10 area. It only affects the dots texture.</p>
        {/if}
      {:else if tool === 'shaper'}
        {#if shaper.style === 'smooth'}
          <div class="sub-label">Line Cap</div>
          <div class="chips" role="radiogroup" aria-label="Line cap">
            {#each LINE_CAPS as cap (cap.id)}
              <button class="chip" class:on={shaper.smooth_options.line_cap === cap.id} type="button" role="radio" aria-checked={shaper.smooth_options.line_cap === cap.id} data-testid="shaper-cap-{cap.id}" onclick={() => setLineCap(cap.id)}>{cap.label}</button>
            {/each}
          </div>
          <div class="sub-label">Line Style</div>
          <div class="chips" role="radiogroup" aria-label="Line style">
            {#each LINE_STYLES as st (st.id)}
              <button class="chip" class:on={shaper.smooth_options.line_style === st.id} type="button" role="radio" aria-checked={shaper.smooth_options.line_style === st.id} data-testid="shaper-line-{st.id}" onclick={() => setLineStyle(st.id)}>{st.label}</button>
            {/each}
          </div>
        {:else}
          <div class="sub-label">Fill Style</div>
          <div class="chips" role="radiogroup" aria-label="Fill style">
            {#each ROUGH_FILLS as f (f.id)}
              <button class="chip" class:on={shaper.rough_options.fill_style === f.id} type="button" role="radio" aria-checked={shaper.rough_options.fill_style === f.id} data-testid="shaper-fill-{f.id}" onclick={() => setFillStyle(f.id)}>{f.label}</button>
            {/each}
          </div>
          <div class="field-row">
            <label class="field-label" for="hachure">Hachure Angle <span data-testid="hachure-value">{Math.round(shaper.rough_options.hachure_angle)}°</span></label>
            <input id="hachure" class="range" type="range" min="-180" max="180" step="2" value={Math.round(shaper.rough_options.hachure_angle)} data-testid="hachure-range" oninput={(e) => setHachure(Number((e.currentTarget as HTMLInputElement).value))} />
          </div>
        {/if}
        <label class="switch-row">
          <span class="switch-text"><span class="choice-name">Highlight-Mode</span><span class="choice-hint">Fade active color</span></span>
          <input type="checkbox" role="switch" checked={shaper.highlight_mode} data-testid="highlight-mode" onchange={(e) => setHighlightMode((e.currentTarget as HTMLInputElement).checked)} />
        </label>
        {#if shaper.highlight_mode}
          <div class="field-row">
            <label class="field-label" for="highlight-opacity">Highlight-Opacity <span data-testid="highlight-opacity-value">{Math.round(shaper.highlight_opacity * 100)}%</span></label>
            <input id="highlight-opacity" class="range" type="range" min="0" max="100" step="1" value={Math.round(shaper.highlight_opacity * 100)} data-testid="highlight-opacity" oninput={(e) => setHighlightOpacity(Number((e.currentTarget as HTMLInputElement).value))} />
          </div>
        {/if}
        <div class="sub-label">Constraints</div>
        <label class="switch-row">
          <span class="switch-text"><span class="choice-name">Enabled</span><span class="choice-hint">Hold Ctrl to temporarily enable/disable constraints when this switch is off/on</span></span>
          <input type="checkbox" role="switch" checked={shaper.constraints.enabled} data-testid="constraints-enabled" onchange={(e) => setConstraints((e.currentTarget as HTMLInputElement).checked)} />
        </label>
        <div class="chips" role="group" aria-label="Constraint ratios">
          {#each CONSTRAINT_RATIOS as r (r.id)}
            <button class="chip" class:on={shaper.constraints.ratios.includes(r.id)} type="button" aria-pressed={shaper.constraints.ratios.includes(r.id)} data-testid="constraint-{r.id}" onclick={() => toggleRatio(r.id)}>{r.label}</button>
          {/each}
        </div>
      {:else if tool === 'selector'}
        <label class="switch-row">
          <span class="switch-text"><span class="choice-name">Lock Aspect Ratio While Resizing the Selection</span></span>
          <input type="checkbox" role="switch" checked={selector.resize_lock_aspectratio} data-testid="selector-lock-aspect" onchange={(e) => setLockAspect((e.currentTarget as HTMLInputElement).checked)} />
        </label>
      {:else if tool === 'tools'}
        {#if tools.style === 'verticalspace'}
          <div class="sub-label">Vertical-Space Tool Configuration</div>
          <label class="switch-row">
            <span class="switch-text"><span class="choice-name">Limit movement to Vertical Page Borders</span></span>
            <input type="checkbox" role="switch" checked={tools.verticalspace_tool_config.limit_movement_vertical_borders} data-testid="vs-limit-vertical" onchange={(e) => setVerticalLimit('limit_movement_vertical_borders', (e.currentTarget as HTMLInputElement).checked)} />
          </label>
          <label class="switch-row">
            <span class="switch-text"><span class="choice-name">Limit movement to Horizontal Page Borders</span></span>
            <input type="checkbox" role="switch" checked={tools.verticalspace_tool_config.limit_movement_horizontal_borders} data-testid="vs-limit-horizontal" onchange={(e) => setVerticalLimit('limit_movement_horizontal_borders', (e.currentTarget as HTMLInputElement).checked)} />
          </label>
        {/if}
      {/if}
    </div>
  {/if}

  <!-- Typewriter: the font popover is always reachable on the right, like the ((font) button in desktop's sidebar -->
  {#if tool === 'typewriter'}
    <button
      class="sb-tool"
      class:on={pop === 'type'}
      type="button"
      aria-label="Font and text format"
      aria-haspopup="dialog"
      aria-expanded={pop === 'type'}
      title="Font and text format"
      data-testid="settings-typewriter"
      onclick={() => toggle('type')}
    >
      <Icon name="typewriter" size={20} />
    </button>
    {#if pop === 'type'}
      <div class="sb-pop sb-wide" data-popover data-testid="settings-pop-typewriter" role="dialog" aria-label="Font and text format">
        <div class="pop-head"><h3>Typewriter</h3>
          <button class="sb-icon pop-close" type="button" aria-label="Close" onclick={() => (pop = null)}><Icon name="close" size={16} /></button>
        </div>
        <div class="field-row">
          <label class="field-label" for="tt-font">Font</label>
          <select id="tt-font" class="input" data-testid="font-select" value={style.font_family} onchange={(e) => setFont((e.currentTarget as HTMLSelectElement).value)}>
            {#each canvasFonts as f (f)}
              <option value={f}>{f}</option>
            {/each}
          </select>
        </div>
        <div class="field-row">
          <label class="field-label" for="tt-font-text">Or type a font name</label>
          <input id="tt-font-text" class="input" type="text" autocomplete="off" spellcheck="false" bind:value={fontText} data-testid="font-input" onchange={() => { if (fontText.trim()) setFont(fontText.trim()); }} onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); if (fontText.trim()) setFont(fontText.trim()); } }} />
        </div>
        <div class="field-row">
          <label class="field-label" for="tt-size">Font Size (1 to 512)</label>
          <span class="stepper">
            <button class="sb-icon" type="button" aria-label="Smaller text" data-testid="font-size-down" onclick={() => setFontSize(style.font_size - 1)}><Icon name="minus" size={16} /></button>
            <input id="tt-size" class="input input-num" type="text" inputmode="numeric" autocomplete="off" bind:value={sizeText} data-testid="font-size-input" onfocus={() => (sizeFocus = true)} onblur={() => { sizeFocus = false; commitFontSize(); }} onchange={commitFontSize} onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); commitFontSize(); (e.currentTarget as HTMLInputElement).blur(); } }} />
            <button class="sb-icon" type="button" aria-label="Larger text" data-testid="font-size-up" onclick={() => setFontSize(style.font_size + 1)}><Icon name="plus" size={16} /></button>
          </span>
        </div>
        <div class="preset-row">
          {#each [12, 24, 32, 48, 72] as s (s)}
            <button class="chip" class:on={style.font_size === s} type="button" data-testid="font-size-preset-{s}" onclick={() => setFontSize(s)}>{s}</button>
          {/each}
        </div>
        <div class="format-row" role="group" aria-label="Text style">
          <button class="icon-btn fmt" class:on={style.font_weight >= 600} type="button" aria-label="Bold" aria-pressed={style.font_weight >= 600} title="Bold" data-testid="text-bold" onclick={toggleBold}><Icon name="bold" size={18} /></button>
          <button class="icon-btn fmt" class:on={style.font_style === 'italic'} type="button" aria-label="Italic" aria-pressed={style.font_style === 'italic'} title="Italic" data-testid="text-italic" onclick={toggleItalic}><Icon name="italic" size={18} /></button>
          <button class="icon-btn fmt" type="button" aria-label="Underline" title="Underline (applies to the selected text)" data-testid="text-underline" onclick={toggleUnderline}><Icon name="underline" size={18} /></button>
          <button class="icon-btn fmt" type="button" aria-label="Strikethrough" title="Strikethrough (applies to the selected text)" data-testid="text-strikethrough" onclick={toggleStrike}><Icon name="strikethrough" size={18} /></button>
          <button class="icon-btn fmt" type="button" aria-label="Reset Text Attributes" title="Reset Text Attributes" data-testid="text-reset" onclick={resetAttributes}><Icon name="clearFormat" size={18} /></button>
        </div>
        <div class="format-row" role="radiogroup" aria-label="Text alignment">
          {#each TEXT_ALIGNMENTS as a (a.id)}
            <button class="icon-btn fmt" class:on={style.alignment === a.id} type="button" role="radio" aria-checked={style.alignment === a.id} aria-label={a.label} title={a.label} data-testid="align-{a.id}" onclick={() => setAlign(a.id)}>
              <Icon name={a.id === 'start' ? 'alignLeft' : a.id === 'center' ? 'alignCenter' : a.id === 'end' ? 'alignRight' : 'fill'} size={18} />
            </button>
          {/each}
        </div>
        <div class="field-row">
          <label class="field-label" for="text-width">Text Width</label>
          <input id="text-width" class="input input-num" type="text" inputmode="numeric" autocomplete="off" bind:value={twText} data-testid="text-width-input" onfocus={() => (twFocus = true)} onblur={() => { twFocus = false; commitTextWidth(); }} onchange={commitTextWidth} onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); commitTextWidth(); (e.currentTarget as HTMLInputElement).blur(); } }} />
        </div>
        <div class="field-row">
          <span class="field-label">Emoji</span>
          <button class="btn" type="button" data-testid="emoji-button" title="Opens the emoji picker of your system" onclick={insertEmoji}><Icon name="emoji" size={18} /><span>Emoji…</span></button>
        </div>
      </div>
    {/if}
  {/if}
</div>

<style>
  /* A narrow vertical bar, floating at the left edge below the colour bar. */
  .settings-bar {
    position: absolute;
    top: var(--settings-top, 60px);
    left: 10px;
    z-index: var(--z-floating);
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 4px;
    padding: 6px 5px;
    width: 52px;
    border-radius: 14px;
    background: var(--bar-bg);
    color: var(--text);
    box-shadow: var(--shadow-1);
    border: 1px solid var(--border-soft);
    backdrop-filter: blur(14px);
  }
  .settings-bar.flipped { left: auto; right: 10px; }
  .sb-tool {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 42px;
    height: 42px;
    border: 0;
    border-radius: 10px;
    background: transparent;
    color: var(--text);
    cursor: pointer;
  }
  .sb-tool:hover { background: var(--hover); }
  .sb-tool.on { background: var(--accent-soft); color: var(--accent-strong); }
  .sb-tool-static { cursor: default; }
  .sb-tool-static:hover { background: transparent; }
  .sb-shape { border: 1px solid var(--border); background: var(--surface); }
  .sb-width {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 2px;
    padding: 2px 0 4px;
    border-top: 1px solid var(--border-soft);
    border-bottom: 1px solid var(--border-soft);
    width: 100%;
  }
  .sb-icon {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 34px;
    min-height: 30px;
    padding: 0;
    border: 0;
    border-radius: 8px;
    background: transparent;
    color: var(--text);
    cursor: pointer;
  }
  .sb-icon:hover { background: var(--hover); }
  .sb-width-input {
    width: 44px;
    height: 28px;
    padding: 0 2px;
    border: 1px solid transparent;
    border-radius: 7px;
    background: transparent;
    color: var(--text);
    font: inherit;
    font-size: 0.82rem;
    font-variant-numeric: tabular-nums;
    text-align: center;
  }
  .sb-width-input:hover { border-color: var(--border); }
  .sb-width-input:focus { border-color: var(--accent); outline: none; background: var(--surface); }
  .sb-dots { display: flex; flex-direction: column; align-items: center; gap: 2px; padding-top: 2px; }
  .sb-dot {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 38px;
    height: 26px;
    border: 0;
    border-radius: 7px;
    background: transparent;
    cursor: pointer;
    padding: 0;
  }
  .sb-dot:hover { background: var(--hover); }
  .dot-mark {
    display: block;
    width: var(--dot, 6px);
    height: var(--dot, 6px);
    border-radius: 50%;
    background: currentColor;
    color: var(--text);
  }
  .sb-dot.on { background: var(--accent-soft); }
  .sb-dot.on .dot-mark { background: var(--accent-strong); }
  .sb-dot-input {
    width: 40px;
    height: 26px;
    padding: 0 2px;
    border: 1px solid var(--accent);
    border-radius: 7px;
    background: var(--surface);
    color: var(--text);
    font: inherit;
    font-size: 0.8rem;
    text-align: center;
  }

  /* Popovers next to the bar */
  .sb-pop {
    position: absolute;
    top: 0;
    left: calc(100% + 8px);
    width: 280px;
    max-height: min(70dvh, 560px);
    overflow: auto;
    padding: 10px;
    border-radius: 14px;
    background: var(--surface);
    color: var(--text);
    box-shadow: var(--shadow-2);
    border: 1px solid var(--border);
    display: flex;
    flex-direction: column;
    gap: 6px;
    overscroll-behavior: contain;
  }
  .sb-pop.sb-wide { width: 320px; }
  .flipped .sb-pop { left: auto; right: calc(100% + 8px); }
  .pop-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
  .pop-head h3 { margin: 0; font-size: 0.95rem; font-weight: 700; }
  .sub-label { font-size: 0.7rem; font-weight: 700; letter-spacing: 0.04em; text-transform: uppercase; color: var(--text-dim); margin-top: 4px; }
  .choice {
    display: flex;
    align-items: center;
    gap: 8px;
    width: 100%;
    min-height: 44px;
    padding: 6px 10px;
    border: 1px solid transparent;
    border-radius: 10px;
    background: transparent;
    color: var(--text);
    font: inherit;
    cursor: pointer;
    text-align: left;
  }
  .choice:hover { background: var(--hover); }
  .choice.on { background: var(--accent-soft); border-color: var(--accent-line); }
  .choice-col { display: flex; flex-direction: column; gap: 2px; }
  .choice-text { display: flex; flex-direction: column; gap: 1px; flex: 1; min-width: 0; }
  .choice-name { font-size: 0.86rem; }
  .choice-hint { display: block; font-size: 0.74rem; color: var(--text-dim); }
  .choice-mark { margin-left: auto; color: var(--accent-strong); }
  .chips { display: flex; flex-wrap: wrap; gap: 6px; }
  .chip {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-height: 36px;
    padding: 4px 10px;
    border: 1px solid var(--border);
    border-radius: 9px;
    background: var(--surface-2);
    color: var(--text);
    font: inherit;
    font-size: 0.8rem;
    cursor: pointer;
  }
  .chip.on { background: var(--accent-soft); border-color: var(--accent-line); color: var(--accent-strong); font-weight: 600; }
  .format-row { display: flex; flex-wrap: wrap; gap: 4px; }
  .icon-btn.fmt { min-width: 38px; min-height: 38px; border: 1px solid transparent; border-radius: 9px; background: transparent; color: var(--text); display: inline-flex; align-items: center; justify-content: center; cursor: pointer; }
  .icon-btn.fmt:hover { background: var(--hover); }
  .icon-btn.fmt.on { background: var(--accent-soft); border-color: var(--accent-line); color: var(--accent-strong); }
  .field-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
  .field-label { font-size: 0.8rem; color: var(--text-dim); flex: 1; min-width: 90px; }
  .range { flex: 1; min-width: 80px; accent-color: var(--accent); min-height: 32px; }
  .stepper { display: inline-flex; align-items: center; gap: 4px; }
  .input-num { width: 74px; text-align: center; }
  .preset-row { display: flex; gap: 6px; flex-wrap: wrap; align-items: center; }
  .hint { margin: 0; font-size: 0.76rem; color: var(--text-dim); }
  .shape-grid { display: grid; grid-template-columns: repeat(5, 1fr); gap: 4px; }
  .shape-btn {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 44px;
    min-height: 44px;
    padding: 2px;
    border: 1px solid var(--border);
    border-radius: 9px;
    background: var(--surface-2);
    color: var(--text);
    cursor: pointer;
  }
  .shape-btn.on { background: var(--accent-soft); border-color: var(--accent-line); color: var(--accent-strong); }
  .switch-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    min-height: 44px;
    padding: 2px 4px;
    border-radius: 9px;
  }
  .switch-row:hover { background: var(--hover); }
  .switch-text { display: flex; flex-direction: column; min-width: 0; }
  .switch-row input[type='checkbox'] {
    position: relative;
    width: 40px;
    height: 24px;
    min-width: 40px;
    appearance: none;
    -webkit-appearance: none;
    background: var(--switch-bg);
    border-radius: 999px;
    cursor: pointer;
    flex: 0 0 auto;
    transition: background 120ms ease;
    margin: 0;
  }
  .switch-row input[type='checkbox']::after {
    content: '';
    position: absolute;
    top: 3px;
    left: 3px;
    width: 18px;
    height: 18px;
    border-radius: 50%;
    background: #fff;
    box-shadow: 0 1px 2px rgb(0 0 0 / 0.25);
    transition: transform 140ms ease;
  }
  .switch-row input[type='checkbox']:checked { background: var(--accent); }
  .switch-row input[type='checkbox']:checked::after { transform: translateX(16px); }
  @media (prefers-reduced-motion: reduce) {
    .switch-row input[type='checkbox'], .switch-row input[type='checkbox']::after { transition: none; }
  }
  /* A phone: the bar folds into a slim horizontal row at the top of the page area. */
  @media (max-width: 560px) {
    .settings-bar {
      top: var(--settings-top, 50px);
      left: 6px;
      right: 6px;
      width: auto;
      flex-direction: row;
      align-items: center;
      flex-wrap: wrap;
      padding: 4px 6px;
      gap: 2px;
    }
    .settings-bar.flipped { left: 6px; right: 6px; }
    .sb-tool { width: 40px; height: 40px; }
    .sb-width {
      flex-direction: row;
      border: 0;
      padding: 0;
      width: auto;
      flex: 1 1 auto;
      min-width: 0;
      justify-content: space-around;
    }
    .sb-dots { flex-direction: row; padding-top: 0; }
    .sb-dot { width: 30px; height: 34px; }
    .sb-width-input { width: 40px; }
    .sb-pop {
      left: 0;
      right: 0;
      top: calc(100% + 6px);
      width: auto;
      max-height: 52dvh;
    }
    .flipped .sb-pop { left: 0; right: 0; }
    .sb-pop.sb-wide { width: auto; }
  }
  @media (hover: none) and (pointer: coarse) {
    .chip { min-height: 44px; }
    .icon-btn.fmt { min-width: 44px; min-height: 44px; }
  }
</style>
