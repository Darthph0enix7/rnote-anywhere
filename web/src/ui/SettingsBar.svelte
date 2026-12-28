<script lang="ts">
// The floating pen settings bar at the left, after desktop Rnote's pens sidebar
// (crates/rnote-ui/data/ui/penssidebar/*.ui): the buttons of every tool sit
// directly in the bar, in the desktop order. Only the lists with their own
// menus stay in popovers: the brush styles, the shape builders, the brush and
// shape configurations, the vertical-space options and the font list.
// On a phone the bar folds into a slim row that scrolls sideways.
import { tick, untrack } from 'svelte';
import type { EngineConfig, PressureCurve, ShapeBuilder, BrushStyle } from '../editor/config';
import { ui, setSlotWidth } from './state.svelte';
import {
  BRUSH_STYLES, PRESSURE_CURVES, PATH_MODELS, SHAPE_GROUPS, shapeLabel, LINE_CAPS, LINE_STYLES, toDegrees, toRadians,
  ROUGH_FILLS, CONSTRAINT_RATIOS, TEXT_ALIGNMENTS, SELECTOR_STYLES, ERASER_STYLES,
  clampNumber, parseNumber, roundTo, ERASER_WIDTH_MIN, ERASER_WIDTH_MAX,
  STROKE_WIDTH_MIN, STROKE_WIDTH_MAX, DENSITY_MIN, DENSITY_MAX, DOTS_DISTRIBUTIONS, FONT_SIZE_MIN, FONT_SIZE_MAX,
  HIGHLIGHT_OPACITY_MIN, HIGHLIGHT_OPACITY_MAX, HACHURE_ANGLE_MIN, HACHURE_ANGLE_MAX,
} from './pens';
import { withConfig, brushOptionsFor, shaperConfig, type ShaperView } from './penconfig';
import { SHAPE_ICON } from './penicons';
import SpinRow from './settings/SpinRow.svelte';
import EmojiPicker from './EmojiPicker.svelte';
import { duration, STACK_EASE, STACK_MS } from './motion';
import Icon from './Icon.svelte';
import type { TextFormat, SelectionAction } from './textformat';

interface Props {
  config: EngineConfig;
  tool: string;
  fonts: string[];
  onChange: (next: EngineConfig) => void;
  /** Text formatting buttons, applied to the selected text when typing. */
  onTextFormat?: (change: TextFormat) => void;
  /** Insert text where the user is typing. */
  onInsertText?: (text: string) => void;
  /** Selection buttons of the selector page. */
  onSelection?: (action: SelectionAction) => void;
}

let { config, tool, fonts, onChange, onTextFormat, onInsertText, onSelection }: Props = $props();

/** The open popover: 'shapes', 'config', 'tool' (brush styles), 'type' (font list), or null. */
let pop = $state<string | null>(null);
/** The quick width being edited (a small input inside the width picker). */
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

// ---- Change of the tool -------------------------------------------------
// The old buttons slide out while the new ones slide in, in the order of the tools
// (penssidebar.ui). What slides out is a copy, so that every button exists only once.
const ORDER = ['brush', 'shaper', 'typewriter', 'eraser', 'selector', 'tools'];
let bar = $state<HTMLDivElement | null>(null);
let page = $state<HTMLDivElement | null>(null);
let shownTool = untrack(() => tool);

$effect.pre(() => {
  const next = tool;
  if (next === shownTool) return;
  const forward = ORDER.indexOf(next) > ORDER.indexOf(shownTool);
  shownTool = next;
  untrack(() => slidePage(forward));
});

function slidePage(forward: boolean): void {
  const time = duration(STACK_MS);
  if (!bar || !page || time === 0) return;
  for (const old of bar.querySelectorAll('.sb-ghost')) old.remove();
  // A quick second change goes on from where the buttons are
  const from = getComputedStyle(page).transform;
  for (const running of page.getAnimations()) running.cancel();
  const ghost = page.cloneNode(true) as HTMLDivElement;
  const values = page.querySelectorAll('input');
  ghost.querySelectorAll('input').forEach((input, i) => (input.value = values[i]!.value));
  for (const el of ghost.querySelectorAll('[data-testid]')) el.removeAttribute('data-testid');
  ghost.classList.add('sb-ghost');
  ghost.inert = true;
  ghost.setAttribute('aria-hidden', 'true');
  bar.append(ghost);
  ghost.scrollTo(page.scrollLeft, page.scrollTop);
  page.scrollTo(0, 0);
  const width = bar.clientWidth * (forward ? 1 : -1);
  const timing = { duration: time, easing: STACK_EASE };
  page.animate([{ transform: `translateX(${width}px)` }, { transform: 'none' }], timing);
  const leaving = ghost.animate([{ transform: from }, { transform: `translateX(${-width}px)` }], { ...timing, fill: 'forwards' });
  leaving.onfinish = () => ghost.remove();
}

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
const hasWidth = $derived(tool === 'brush' || tool === 'shaper' || tool === 'eraser');

function update(change: (draft: EngineConfig) => void): void {
  onChange(withConfig(config, change));
}

function toggle(name: string): void {
  pop = pop === name ? null : name;
  editPreset = null;
}

// ---- Width -------------------------------------------------------------
// Desktop: a spinbutton with one decimal for the brush and the shaper, whole
// pixels for the eraser (strokewidthpicker.ui:24 digits=1; eraserpage.rs:146).
/** The width as the desktop spinbutton shows it: "2.0" for brushes, "24" for the eraser. */
function formatWidth(w: number): string {
  return widthKind === 'eraser' ? String(Math.round(w)) : roundTo(w, 1).toFixed(1);
}
let widthText = $state('');
let widthFocus = $state(false);
$effect(() => {
  const v = formatWidth(width);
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
  widthText = formatWidth(w);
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
  if (n === null) { widthText = formatWidth(width); return; }
  setWidth(n);
  widthFocus = false;
}

/** The step of the plus and minus buttons. Desktop: stroke width picker step increment 0.1 (strokewidthpicker/mod.rs:77), eraser 1.0 (eraserpage.rs:149). */
function stepWidth(direction: 1 | -1): void {
  const step = widthKind === 'eraser' ? 1 : 0.1;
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
function setDistribution(value: (typeof DOTS_DISTRIBUTIONS)[number]['id']): void {
  update((d) => { d.pens_config.brush_config.textured_options.distribution = value; });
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
  update((d) => { shaperConfig(d).rough_options.hachure_angle = toRadians(clampNumber(Math.round(value), -180, 180)); });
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
// Desktop does the same: text_selection_toggle_attribute only acts on a
// selection, so without selected text the buttons do nothing (typewriter/mod.rs:846).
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
  toggle('emoji');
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
/** The small settings button next to the vertical-space toggle: desktop also makes that tool the active one (toolspage.rs:207-215). */
function openVerticalSpaceConfig(): void {
  setToolStyle('verticalspace');
  toggle('config');
}

const canvasFonts = $derived.by(() => {
  const list = [...fonts];
  if (!list.includes(style.font_family)) list.unshift(style.font_family);
  return list;
});

const shapeGroups = $derived(SHAPE_GROUPS);
const brushStyles = $derived(BRUSH_STYLES);
const shapeLabelNow = $derived(shapeLabel(shaper.builder_type));
const brushStyleLabel = $derived(BRUSH_STYLES.find((s) => s.id === brush.style)?.label ?? 'Brush');

// ---- Labels of the desktop configuration panels ---------------------------------
// The labels of the pressure curves as desktop names them (brushpage.ui).
const PRESSURE_CURVE_NAMES: Record<PressureCurve, string> = {
  const: 'Constant',
  linear: 'Linear',
  sqrt: 'Square root',
  cbrt: 'Cubic root',
  pow2: 'Quadratic Parabola',
  pow3: 'Cubic Parabola',
};
const pressureCurveOptions = PRESSURE_CURVES.map((c) => ({ id: c.id, label: PRESSURE_CURVE_NAMES[c.id] }));
// Desktop's subtitles of the path modelling choices (brushpage.ui).
const PATH_MODEL_HINTS: Record<'simple' | 'curved' | 'modeled', string> = {
  simple: 'Produces line segments from the raw input.',
  curved: 'Produces smooth, curved segments.',
  modeled: 'Produces a modeled path with physics based algorithms. Results in the best looking handwriting.',
};
const SHAPER_STYLE_HINTS: Record<'smooth' | 'rough', string> = {
  smooth: 'Draw clean, smooth shapes',
  rough: 'Draw rough, hand-drawn shapes',
};

const distributionOptions = DOTS_DISTRIBUTIONS.map((d) => ({ id: d.id, label: d.label }));
</script>

<!-- Rows of the configuration popovers, after the desktop preference cards:
     a switch row, a combo row (title, subtitle, current value and a chevron),
     and spin rows made of a cell with minus and plus (SpinRow.svelte). -->
{#snippet switchRow(testid: string, title: string, subtitle: string, checked: boolean, onToggle: (on: boolean) => void)}
  <label class="boxed-row">
    <span class="texts">
      <span class="title">{title}</span>
      {#if subtitle}<span class="subtitle">{subtitle}</span>{/if}
    </span>
    <input class="switch" type="checkbox" role="switch" aria-label={title} title={title} {checked} data-testid={testid} onchange={(e) => onToggle((e.currentTarget as HTMLInputElement).checked)} />
  </label>
{/snippet}

{#snippet comboRow(title: string, subtitle: string, value: string, testid: string, label: string, options: { id: string; label: string; testid?: string }[], onChange: (id: string) => void)}
  <label class="boxed-row combo-row">
    <span class="texts"><span class="title">{title}</span><span class="subtitle">{subtitle}</span></span>
    <span class="combo">
      <select class="combo-select" aria-label={label} title={title} data-testid={testid} {value} onchange={(e) => onChange((e.currentTarget as HTMLSelectElement).value)}>
        {#each options as option (option.id)}
          <option value={option.id} data-testid={option.testid}>{option.label}</option>
        {/each}
      </select>
      <span class="combo-caret" aria-hidden="true"><Icon name="chevronDown" size={16} /></span>
    </span>
  </label>
{/snippet}

<div class="sb-anchor" class:flipped={ui.prefs.v.leftHanded}>
  <div class="settings-bar floating chrome" role="region" aria-label="{toolTitle} settings" data-testid="settings-bar" data-tool={tool} bind:this={bar}>
  <div class={['sb-tools', { text: tool === 'typewriter' }]} bind:this={page}>

    <!-- Brush: the style button shows the current style, then the configuration gear and the width picker -->
    {#if tool === 'brush'}
      <button
        class="sb-tool"
        class:on={pop === 'tool'}
        type="button"
        aria-label="Brush Style: {brushStyleLabel}"
        aria-haspopup="dialog"
        aria-expanded={pop === 'tool'}
        title="Brush Style"
        data-testid="settings-tool"
        onclick={() => toggle('tool')}
      >
        <Icon name="pen-brush-style-{brush.style}" size={22} />
      </button>
      <button
        class="sb-tool"
        class:on={pop === 'config'}
        type="button"
        aria-label="Brush Configuration"
        aria-haspopup="dialog"
        aria-expanded={pop === 'config'}
        title="Brush Configuration"
        data-testid="settings-options"
        onclick={() => toggle('config')}
      >
        <Icon name="settings" size={20} />
      </button>
      <div class="sb-sep" aria-hidden="true"></div>
    {/if}

    <!-- Shaper: the shape button shows the current shape, then the configuration gear, a separator, the width picker, a separator -->
    {#if tool === 'shaper'}
      <button
        class="sb-tool"
        class:on={pop === 'shapes'}
        type="button"
        aria-label="Shape Builders: {shapeLabelNow}"
        aria-haspopup="dialog"
        aria-expanded={pop === 'shapes'}
        title="Shape Builders"
        data-testid="settings-shape"
        onclick={() => toggle('shapes')}
      >
        <Icon name={SHAPE_ICON[shaper.builder_type] ?? 'shapebuilder-line'} size={22} />
      </button>
      <button
        class="sb-tool"
        class:on={pop === 'config'}
        type="button"
        aria-label="Shape Configuration"
        aria-haspopup="dialog"
        aria-expanded={pop === 'config'}
        title="Shape Configuration"
        data-testid="settings-options"
        onclick={() => toggle('config')}
      >
        <Icon name="settings" size={20} />
      </button>
      <div class="sb-sep" aria-hidden="true"></div>
    {/if}

    <!-- Eraser: the two eraser styles, a separator, the width picker -->
    {#if tool === 'eraser'}
      <div class="sb-group" role="radiogroup" aria-label="Eraser style">
        {#each ERASER_STYLES as s (s.id)}
          <button
            class="sb-tool"
            class:on={eraser.style === s.id}
            type="button"
            role="radio"
            aria-checked={eraser.style === s.id}
            aria-label={s.label}
            title={s.label}
            data-testid="eraser-mode-{s.id}"
            onclick={() => setEraserStyle(s.id)}
          >
            <Icon name={s.icon} size={22} />
          </button>
        {/each}
      </div>
      <div class="sb-sep" aria-hidden="true"></div>
    {/if}

    <!-- Selector: the four styles, a separator, then the action buttons -->
    {#if tool === 'selector'}
      <div class="sb-group" role="radiogroup" aria-label="Selector style">
        {#each SELECTOR_STYLES as s (s.id)}
          <button
            class="sb-tool"
            class:on={selector.style === s.id}
            type="button"
            role="radio"
            aria-checked={selector.style === s.id}
            aria-label={s.label}
            title={s.label}
            data-testid="selector-style-{s.id}"
            onclick={() => setSelectorStyle(s.id)}
          >
            <Icon name={s.icon} size={22} />
          </button>
        {/each}
      </div>
      <div class="sb-sep" aria-hidden="true"></div>
      <button
        class="sb-tool"
        class:on={selector.resize_lock_aspectratio}
        type="button"
        aria-label="Lock Aspect Ratio While Resizing the Selection"
        aria-pressed={selector.resize_lock_aspectratio}
        title="Lock Aspect Ratio While Resizing the Selection"
        data-testid="selector-lock-aspect"
        onclick={() => setLockAspect(!selector.resize_lock_aspectratio)}
      >
        <Icon name="selection-resize-lock-aspectratio" size={22} />
      </button>
      <button class="sb-tool" type="button" aria-label="Select All Strokes" title="Select All Strokes" data-testid="selector-select-all" onclick={() => onSelection?.('select_all')}>
        <Icon name="selection-select-all" size={22} />
      </button>
      <button class="sb-tool" type="button" aria-label="Deselect All Strokes" title="Deselect All Strokes" data-testid="selector-deselect-all" onclick={() => onSelection?.('deselect_all')}>
        <Icon name="selection-deselect-all" size={22} />
      </button>
      <button class="sb-tool" type="button" aria-label="Invert Color Brightness of All Selected Strokes" title="Invert Color Brightness of All Selected Strokes" data-testid="selector-invert-color" onclick={() => onSelection?.('invert_color')}>
        <Icon name="selection-invert-color" size={22} />
      </button>
      <button class="sb-tool" type="button" aria-label="Duplicate Selection" title="Duplicate Selection" data-testid="selector-duplicate" onclick={() => onSelection?.('duplicate')}>
        <Icon name="selection-duplicate" size={22} />
      </button>
      <button class="sb-tool sb-danger" type="button" aria-label="Delete Selection" title="Delete Selection" data-testid="selector-delete" onclick={() => onSelection?.('delete')}>
        <Icon name="selection-trash" size={22} />
      </button>
    {/if}

    <!-- Tools: the vertical-space toggle with its small settings button, separators, move view, zoom, laser -->
    {#if tool === 'tools'}
      <div class="sb-pair">
        <button
          class="sb-tool"
          class:on={tools.style === 'verticalspace'}
          type="button"
          role="radio"
          aria-checked={tools.style === 'verticalspace'}
          aria-label="Insert Vertical Space"
          title="Insert Vertical Space"
          data-testid="toolstyle-verticalspace"
          onclick={() => setToolStyle('verticalspace')}
        >
          <Icon name="pen-tools-verticalspacetool" size={22} />
        </button>
        <button
          class="sb-tool sb-small"
          class:on={pop === 'config'}
          type="button"
          aria-label="Vertical-Space Tool Configuration"
          aria-haspopup="dialog"
          aria-expanded={pop === 'config'}
          title="Vertical-Space Tool Configuration"
          data-testid="settings-options"
          onclick={openVerticalSpaceConfig}
        >
          <Icon name="settings" size={16} />
        </button>
      </div>
      <div class="sb-sep" aria-hidden="true"></div>
      <button
        class="sb-tool"
        class:on={tools.style === 'offsetcamera'}
        type="button"
        role="radio"
        aria-checked={tools.style === 'offsetcamera'}
        aria-label="Move View"
        title="Move View"
        data-testid="toolstyle-offsetcamera"
        onclick={() => setToolStyle('offsetcamera')}
      >
        <Icon name="pen-tools-offsetcameratool" size={22} />
      </button>
      <div class="sb-sep" aria-hidden="true"></div>
      <button
        class="sb-tool"
        class:on={tools.style === 'zoom'}
        type="button"
        role="radio"
        aria-checked={tools.style === 'zoom'}
        aria-label="Zoom In/Out"
        title="Zoom In/Out"
        data-testid="toolstyle-zoom"
        onclick={() => setToolStyle('zoom')}
      >
        <Icon name="pen-tools-zoomtool" size={22} />
      </button>
      <div class="sb-sep" aria-hidden="true"></div>
      <button
        class="sb-tool"
        class:on={tools.style === 'laser'}
        type="button"
        role="radio"
        aria-checked={tools.style === 'laser'}
        aria-label="Laser"
        title="Laser"
        data-testid="toolstyle-laser"
        onclick={() => setToolStyle('laser')}
      >
        <Icon name="pen-tools-laser" size={22} />
      </button>
    {/if}

    <!-- Width: plus, value, minus in one block, then the three quick widths as dots -->
    {#if hasWidth && tool !== 'typewriter'}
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
                title={formatWidth(w)}
                data-testid="width-preset-{i}"
                onclick={() => setWidth(w)}
                ondblclick={() => startEditPreset(i)}
                oncontextmenu={(e) => { e.preventDefault(); startEditPreset(i); }}
              ><span class="dot-mark"></span></button>
            {/if}
          {/each}
        </div>
      </div>
      {#if tool === 'shaper'}<div class="sb-sep" aria-hidden="true"></div>{/if}
    {/if}

    <!-- Typewriter: the font button opens the font list; the rest is directly in the bar -->
    {#if tool === 'typewriter'}
      <button
        class="sb-tool"
        class:on={pop === 'type'}
        type="button"
        aria-label="Font Chooser"
        aria-haspopup="dialog"
        aria-expanded={pop === 'type'}
        title="Font Chooser"
        data-testid="settings-typewriter"
        onclick={() => toggle('type')}
      >
        <Icon name="pen-typewriter-fontchooser" size={22} />
      </button>
      <div class="sb-sep" aria-hidden="true"></div>
      <div class="sb-spin" role="group" aria-label="Font size">
        <button class="sb-icon" type="button" aria-label="Larger text" title="Larger text" data-testid="font-size-up" onclick={() => setFontSize(style.font_size + 1)}><Icon name="plus" size={14} /></button>
        <input
          class="sb-size-input"
          type="text"
          inputmode="numeric"
          autocomplete="off"
          aria-label="Font size"
          title="Edit Font Size"
          data-testid="font-size-input"
          bind:value={sizeText}
          onfocus={() => (sizeFocus = true)}
          onblur={() => { sizeFocus = false; commitFontSize(); }}
          onchange={commitFontSize}
          onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); commitFontSize(); (e.currentTarget as HTMLInputElement).blur(); } }}
        />
        <button class="sb-icon" type="button" aria-label="Smaller text" title="Smaller text" data-testid="font-size-down" onclick={() => setFontSize(style.font_size - 1)}><Icon name="minus" size={14} /></button>
      </div>
      <div class="sb-sep" aria-hidden="true"></div>
      <button class="sb-tool" type="button" aria-label="Pick And Insert Emoji" title="Pick And Insert Emoji" aria-haspopup="dialog" aria-expanded={pop === 'emoji'} class:on={pop === 'emoji'} data-testid="emoji-button" onclick={insertEmoji}>
        <Icon name="emojichooser" size={22} />
      </button>
      <div class="sb-sep" aria-hidden="true"></div>
      <div class="sb-group" role="group" aria-label="Text style">
        <button class="sb-tool" type="button" aria-label="Reset Text Attributes" title="Reset Text Attributes" data-testid="text-reset" onclick={resetAttributes}><Icon name="reset-state" size={22} /></button>
        <button class="sb-tool" class:on={style.font_weight >= 600} type="button" aria-label="Bold" aria-pressed={style.font_weight >= 600} title="Bold" data-testid="text-bold" onclick={toggleBold}><Icon name="text-bold" size={22} /></button>
        <button class="sb-tool" class:on={style.font_style === 'italic'} type="button" aria-label="Italic" aria-pressed={style.font_style === 'italic'} title="Italic" data-testid="text-italic" onclick={toggleItalic}><Icon name="text-italic" size={22} /></button>
        <button class="sb-tool" type="button" aria-label="Underline" title="Underline" data-testid="text-underline" onclick={toggleUnderline}><Icon name="text-underline" size={22} /></button>
        <button class="sb-tool" type="button" aria-label="Strikethrough" title="Strikethrough" data-testid="text-strikethrough" onclick={toggleStrike}><Icon name="text-strikethrough" size={22} /></button>
      </div>
      <div class="sb-sep" aria-hidden="true"></div>
      <div class="sb-group" role="radiogroup" aria-label="Text alignment">
        {#each TEXT_ALIGNMENTS as a (a.id)}
          <button class="sb-tool" class:on={style.alignment === a.id} type="button" role="radio" aria-checked={style.alignment === a.id} aria-label={a.label} title={a.label} data-testid="align-{a.id}" onclick={() => setAlign(a.id)}>
            <Icon name={a.icon} size={22} />
          </button>
        {/each}
      </div>
    {/if}
  </div>
  </div>

  <!-- Popovers, next to the bar -->
  {#if pop === 'tool' && tool === 'brush'}
    <div class="sb-pop" data-popover data-testid="settings-pop-tool" role="dialog" aria-label="Brush Styles">
      <div class="pop-head"><h3>Brush Styles</h3>
        <button class="sb-icon pop-close" type="button" aria-label="Close" onclick={() => (pop = null)}><Icon name="close" size={16} /></button>
      </div>
      <div class="boxed" role="radiogroup" aria-label="Brush style">
        {#each brushStyles as s (s.id)}
          <button class="boxed-row choice-row" class:on={brush.style === s.id} type="button" role="radio" aria-checked={brush.style === s.id} data-testid="brush-style-{s.id}" onclick={() => setBrushStyle(s.id)}>
            <span class="choice-icon"><Icon name="pen-brush-style-{s.id}" size={22} /></span>
            <span class="texts"><span class="title">{s.label}</span><span class="subtitle">{s.hint}</span></span>
            <span class="choice-mark">{#if brush.style === s.id}<Icon name="check" size={16} />{/if}</span>
          </button>
        {/each}
      </div>
    </div>
  {:else if pop === 'shapes' && tool === 'shaper'}
    <div class="sb-pop sb-wide" data-popover data-testid="settings-pop-shapes" role="dialog" aria-label="Shape Builders">
      <div class="pop-head"><h3>Shape Builders</h3>
        <button class="sb-icon pop-close" type="button" aria-label="Close" onclick={() => (pop = null)}><Icon name="close" size={16} /></button>
      </div>
      {#each shapeGroups as group (group.title)}
        <section class="sb-section">
          <h4 class="section-title">{group.title}</h4>
          <div class="boxed">
            <div class="shape-grid" role="radiogroup" aria-label={group.title}>
              {#each group.items as item (item.id)}
                <button class="shape-btn" class:on={shaper.builder_type === item.id} type="button" role="radio" aria-checked={shaper.builder_type === item.id} aria-label={item.label} title={item.label} data-testid="shape-{item.id}" onclick={() => setShape(item.id)}>
                  <Icon name={SHAPE_ICON[item.id] ?? 'shapebuilder-line'} size={22} />
                </button>
              {/each}
            </div>
          </div>
        </section>
      {/each}
    </div>
  {:else if pop === 'config' && tool === 'brush'}
    <div class="sb-pop sb-wide" data-popover data-testid="settings-pop-config" role="dialog" aria-label="Brush Configuration">
      <div class="pop-head"><h3>Brush Configuration</h3>
        <button class="sb-icon pop-close" type="button" aria-label="Close" onclick={() => (pop = null)}><Icon name="close" size={16} /></button>
      </div>
      <section class="sb-section">
        <h4 class="section-title">Path Modelling</h4>
        <div class="boxed" role="radiogroup" aria-label="Path modelling">
          {#each PATH_MODELS as p (p.id)}
            <button class="boxed-row choice-row" class:on={brush.builder_type === p.id} type="button" role="radio" aria-checked={brush.builder_type === p.id} data-testid="brush-builder-{p.id}" onclick={() => setBuilder(p.id)}>
              <span class="texts"><span class="title">{p.label}</span><span class="subtitle">{PATH_MODEL_HINTS[p.id]}</span></span>
              <span class="choice-mark">{#if brush.builder_type === p.id}<Icon name="check" size={16} />{/if}</span>
            </button>
          {/each}
        </div>
      </section>
      <section class="sb-section">
        <h4 class="section-title">Solid Style</h4>
        <div class="boxed">
          {@render comboRow('Pressure Curve', 'Choose a pressure curve', brushCurve, 'brush-curve-select', 'Pressure Curve', pressureCurveOptions, (id) => setCurve(id as PressureCurve))}
        </div>
      </section>
      {#if brush.style === 'textured'}
        <section class="sb-section">
          <h4 class="section-title">Textured Style</h4>
          <div class="boxed">
            <div class="boxed-row">
              <span class="texts"><span class="title">Density</span><span class="subtitle">The density is the amount of dots per 10x10 area</span></span>
              <span class="spin-host" data-testid="density-value">
                <SpinRow value={brush.textured_options.density} min={DENSITY_MIN} max={DENSITY_MAX} step={0.1} digits={1} label="Density" testid="density-range" onChange={setDensity} />
              </span>
            </div>
            {@render comboRow('Stroke Dots Position Distribution', 'Choose a dots position probability distribution', brush.textured_options.distribution, 'distribution-select', 'Stroke Dots Position Distribution', distributionOptions, (id) => setDistribution(id as (typeof DOTS_DISTRIBUTIONS)[number]['id']))}
            {@render comboRow('Texture', 'Choose the brush texture', brush.texture, 'brush-texture-select', 'Texture', [{ id: 'dots', label: 'Dots', testid: 'brush-texture-dots' }, { id: 'bristles', label: 'Bristles', testid: 'brush-texture-bristles' }], (id) => setTexture(id as 'dots' | 'bristles'))}
          </div>
        </section>
      {/if}
    </div>
  {:else if pop === 'config' && tool === 'shaper'}
    <div class="sb-pop sb-wide" data-popover data-testid="settings-pop-config" role="dialog" aria-label="Shape Configuration">
      <div class="pop-head"><h3>Shape Configuration</h3>
        <button class="sb-icon pop-close" type="button" aria-label="Close" onclick={() => (pop = null)}><Icon name="close" size={16} /></button>
      </div>
      <section class="sb-section">
        <h4 class="section-title">Shaper Style</h4>
        <div class="boxed" role="radiogroup" aria-label="Shaper style">
          <button class="boxed-row choice-row" class:on={shaper.style === 'smooth'} type="button" role="radio" aria-checked={shaper.style === 'smooth'} data-testid="shaper-style-smooth" onclick={() => setShaperStyle('smooth')}>
            <span class="choice-icon"><Icon name="pen-shaper-style-smooth" size={22} /></span>
            <span class="texts"><span class="title">Smooth</span><span class="subtitle">{SHAPER_STYLE_HINTS.smooth}</span></span>
            <span class="choice-mark">{#if shaper.style === 'smooth'}<Icon name="check" size={16} />{/if}</span>
          </button>
          <button class="boxed-row choice-row" class:on={shaper.style === 'rough'} type="button" role="radio" aria-checked={shaper.style === 'rough'} data-testid="shaper-style-rough" onclick={() => setShaperStyle('rough')}>
            <span class="choice-icon"><Icon name="pen-shaper-style-rough" size={22} /></span>
            <span class="texts"><span class="title">Rough</span><span class="subtitle">{SHAPER_STYLE_HINTS.rough}</span></span>
            <span class="choice-mark">{#if shaper.style === 'rough'}<Icon name="check" size={16} />{/if}</span>
          </button>
        </div>
      </section>
      <section class="sb-section">
        <h4 class="section-title">Highlighting</h4>
        <div class="boxed">
          {@render switchRow('highlight-mode', 'Highlight-Mode', 'Fade active color', shaper.highlight_mode, setHighlightMode)}
          <div class="boxed-row">
            <span class="texts"><span class="title">Highlight-Opacity</span><span class="subtitle">Modify the highlight opacity (%)</span></span>
            <span class="spin-host" data-testid="highlight-opacity-value">
              <SpinRow value={Math.round(shaper.highlight_opacity * 100)} min={HIGHLIGHT_OPACITY_MIN} max={HIGHLIGHT_OPACITY_MAX} step={1} digits={0} label="Highlight-Opacity" testid="highlight-opacity" onChange={setHighlightOpacity} />
            </span>
          </div>
        </div>
      </section>
      {#if shaper.style === 'smooth'}
        <section class="sb-section">
          <h4 class="section-title">Smooth Style</h4>
          <div class="boxed">
            {@render comboRow('Line Cap', 'Choose a line cap', shaper.smooth_options.line_cap, 'shaper-cap-select', 'Line Cap', LINE_CAPS.map((c) => ({ id: c.id, label: c.label, testid: `shaper-cap-${c.id}` })), setLineCap)}
            {@render comboRow('Line Style', 'Choose a line style', shaper.smooth_options.line_style, 'shaper-line-select', 'Line Style', LINE_STYLES.map((s) => ({ id: s.id, label: s.label, testid: `shaper-line-${s.id}` })), setLineStyle)}
          </div>
        </section>
      {:else}
        <section class="sb-section">
          <h4 class="section-title">Rough Style</h4>
          <div class="boxed">
            {@render comboRow('Fill Style', 'Choose a fill style', shaper.rough_options.fill_style, 'shaper-fill-select', 'Fill Style', ROUGH_FILLS.map((f) => ({ id: f.id, label: f.label, testid: `shaper-fill-${f.id}` })), setFillStyle)}
            <div class="boxed-row">
              <span class="texts"><span class="title">Hachure Angle</span><span class="subtitle">Set the angle of hachure fills</span></span>
              <span class="spin-host" data-testid="hachure-value">
                <SpinRow value={Math.round(toDegrees(shaper.rough_options.hachure_angle))} min={HACHURE_ANGLE_MIN} max={HACHURE_ANGLE_MAX} step={2} digits={0} label="Hachure Angle" testid="hachure-range" onChange={setHachure} />
              </span>
            </div>
          </div>
        </section>
      {/if}
      <section class="sb-section">
        <h4 class="section-title">Constraints</h4>
        <div class="boxed">
          {@render switchRow('constraints-enabled', 'Enabled', 'Hold Ctrl to temporarily enable/disable constraints when this switch is off/on', shaper.constraints.enabled, setConstraints)}
          {#each CONSTRAINT_RATIOS as r (r.id)}
            <label class="boxed-row ratio-row">
              <span class="texts"><span class="title">{r.label}</span></span>
              <input class="switch" type="checkbox" role="switch" aria-label={r.label} title={r.label} checked={shaper.constraints.ratios.includes(r.id)} data-testid="constraint-{r.id}" onchange={() => toggleRatio(r.id)} />
            </label>
          {/each}
        </div>
      </section>
    </div>
  {:else if pop === 'config' && tool === 'tools'}
    <div class="sb-pop sb-wide" data-popover data-testid="settings-pop-config" role="dialog" aria-label="Vertical-Space Tool Configuration">
      <div class="pop-head"><h3>Vertical-Space Tool Configuration</h3>
        <button class="sb-icon pop-close" type="button" aria-label="Close" onclick={() => (pop = null)}><Icon name="close" size={16} /></button>
      </div>
      <div class="boxed">
        {@render switchRow('vs-limit-vertical', 'Limit movement to Vertical Page Borders', 'Only select elements that are inside or below the page selected, not ones on the left/right', tools.verticalspace_tool_config.limit_movement_vertical_borders, (on) => setVerticalLimit('limit_movement_vertical_borders', on))}
        {@render switchRow('vs-limit-horizontal', 'Limit movement to Horizontal Page Borders', 'Only select elements between the current position and the next horizontal border below', tools.verticalspace_tool_config.limit_movement_horizontal_borders, (on) => setVerticalLimit('limit_movement_horizontal_borders', on))}
      </div>
    </div>
  {:else if pop === 'emoji' && tool === 'typewriter'}
    <div class="sb-pop sb-wide" data-popover data-testid="settings-pop-emoji" role="dialog" aria-label="Emoji">
      <div class="pop-head"><h3>Emoji</h3>
        <button class="sb-icon pop-close" type="button" aria-label="Close" onclick={() => (pop = null)}><Icon name="close" size={16} /></button>
      </div>
      <EmojiPicker onPick={(emoji) => { pop = null; onInsertText?.(emoji); }} />
    </div>
  {:else if pop === 'type' && tool === 'typewriter'}
    <div class="sb-pop sb-wide" data-popover data-testid="settings-pop-typewriter" role="dialog" aria-label="Font and text format">
      <div class="pop-head"><h3>Font</h3>
        <button class="sb-icon pop-close" type="button" aria-label="Close" onclick={() => (pop = null)}><Icon name="close" size={16} /></button>
      </div>
      <div class="boxed">
        {@render comboRow('Font', 'Choose a font', style.font_family, 'font-select', 'Font', canvasFonts.map((f) => ({ id: f, label: f })), setFont)}
        <div class="boxed-row">
          <span class="texts"><span class="title">Or type a font name</span></span>
          <input id="tt-font-text" class="input row-input" type="text" autocomplete="off" spellcheck="false" aria-label="Or type a font name" bind:value={fontText} data-testid="font-input" onchange={() => { if (fontText.trim()) setFont(fontText.trim()); }} onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); if (fontText.trim()) setFont(fontText.trim()); } }} />
        </div>
      </div>
      <section class="sb-section">
        <h4 class="section-title">Font Size</h4>
        <div class="boxed">
          <div class="boxed-row preset-row" role="group" aria-label="Font size presets">
            {#each [12, 24, 32, 48, 72] as s (s)}
              <button class="chip preset-chip" class:on={style.font_size === s} type="button" aria-label="{s} pt" aria-pressed={style.font_size === s} data-testid="font-size-preset-{s}" onclick={() => setFontSize(s)}>{s}</button>
            {/each}
          </div>
        </div>
      </section>
      <section class="sb-section">
        <h4 class="section-title">Text</h4>
        <div class="boxed">
          <div class="boxed-row">
            <span class="texts"><span class="title">Text Width</span></span>
            <input id="text-width" class="input row-input" type="text" inputmode="numeric" autocomplete="off" aria-label="Text Width" bind:value={twText} data-testid="text-width-input" onfocus={() => (twFocus = true)} onblur={() => { twFocus = false; commitTextWidth(); }} onchange={commitTextWidth} onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); commitTextWidth(); (e.currentTarget as HTMLInputElement).blur(); } }} />
          </div>
        </div>
      </section>
    </div>
  {/if}
</div>

<style>
  /* The anchor sits at the left of the drawing area, below the colour bar and above the
     bottom tool bar. The bar scrolls inside it; the popovers are positioned against the
     anchor so the bar's scroll never cuts them off. */
  .sb-anchor {
    position: absolute;
    top: 72px;
    bottom: 72px;
    left: 9px;
    width: 56px;
    z-index: var(--z-floating);
    display: flex;
    flex-direction: column;
    justify-content: center;
  }
  .sb-anchor.flipped { left: auto; right: 9px; }
  .settings-bar {
    position: relative;
    display: flex;
    flex-direction: column;
    width: 100%;
    /* All tools share one height, so the bar does not jump when changing the tool */
    min-height: min(100%, 532px);
    max-height: 100%;
    overflow: hidden;
    border-radius: var(--radius-bar);
    background: var(--bar-bg);
    color: var(--text);
    box-shadow: 0 3px 6px rgb(0 0 6 / 25%);
    border: 1px solid var(--border);
  }
  .sb-tools {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 4px;
    flex: 1 1 auto;
    min-height: 0;
    padding: 6px;
    overflow: hidden auto;
    overscroll-behavior: contain;
    scrollbar-width: thin;
  }
  .settings-bar :global(.sb-ghost) { position: absolute; inset: 0; pointer-events: none; }
  .sb-tool {
    display: inline-flex;
    flex: 0 0 auto;
    align-items: center;
    justify-content: center;
    width: 42px;
    height: 42px;
    border: 0;
    border-radius: 10px;
    background: transparent;
    color: var(--text);
    cursor: pointer;
    transition: background var(--normal) var(--ease);
  }
  .sb-tool:hover { background: var(--hover); }
  .sb-tool.on { background: var(--selected); }
  .sb-tool.sb-danger { color: var(--danger, #c01c28); }
  .sb-tool.sb-small { width: 34px; height: 30px; min-height: 30px; }
  .sb-group { display: flex; flex-direction: column; align-items: center; gap: 2px; }
  .sb-pair { display: flex; flex-direction: column; align-items: center; gap: 2px; }
  .sb-pair .sb-tool:first-child { height: 38px; }
  .sb-sep { width: 100%; height: 1px; flex: 0 0 auto; background: var(--border); margin: 4px 0; }
  .sb-width {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 2px;
    padding: 2px 0 4px;
    width: 100%;
  }
  /* Plus, value and minus look like one block, as on desktop */
  .sb-width > .sb-icon, .sb-width > .sb-width-input, .sb-spin > .sb-icon, .sb-spin > .sb-size-input {
    width: 42px;
    height: 34px;
    border-radius: 0;
    background-color: var(--button-bg);
  }
  .sb-width > .sb-icon:hover, .sb-spin > .sb-icon:hover { background-color: var(--button-hover); }
  .sb-width > .sb-icon:first-child, .sb-spin > .sb-icon:first-child { border-radius: 9px 9px 0 0; }
  .sb-width > .sb-width-input ~ .sb-icon, .sb-spin > .sb-size-input ~ .sb-icon { border-radius: 0 0 9px 9px; }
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
  .sb-width-input, .sb-size-input {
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
  .sb-width-input:hover, .sb-size-input:hover { border-color: var(--border); }
  .sb-width-input:focus, .sb-size-input:focus { border-color: var(--accent); outline: none; background: var(--surface); }
  .sb-spin { display: flex; flex-direction: column; align-items: center; gap: 2px; padding: 2px 0 4px; }
  .sb-dots { display: flex; flex-direction: column; align-items: center; gap: 2px; padding-top: 2px; }
  .sb-dot {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 42px;
    height: 42px;
    border: 0;
    border-radius: 9px;
    transition: background var(--normal) var(--ease);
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
  .sb-dot.on { background: var(--selected); }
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

  /* With the many text buttons, the bar keeps the height it has for the other tools */
  @media (hover: hover) and (min-width: 561px) {
    .text { gap: 3px; }
    .text .sb-tool { height: 34px; }
    .text .sb-group { gap: 0; }
    .text .sb-sep { margin: 0; }
  }

  /* Popovers, next to the anchor */
  .sb-pop {
    animation: pop-in var(--fast) var(--ease);
    position: absolute;
    top: 0;
    left: calc(100% + 8px);
    width: 300px;
    max-height: min(74dvh, 620px);
    overflow: auto;
    padding: 12px;
    border-radius: var(--radius-popover);
    background: var(--surface);
    color: var(--text);
    box-shadow: var(--shadow-2);
    border: 1px solid var(--border);
    display: flex;
    flex-direction: column;
    gap: 12px;
    overscroll-behavior: contain;
  }
  .sb-pop.sb-wide { width: 340px; }
  .flipped .sb-pop { left: auto; right: calc(100% + 8px); }
  .pop-head { position: relative; display: flex; align-items: center; justify-content: center; min-height: 32px; padding: 0 34px; }
  .pop-head h3 { margin: 0; font-size: 1.05rem; font-weight: 700; text-align: center; }
  .pop-close { position: absolute; right: -2px; top: 50%; transform: translateY(-50%); width: 30px; height: 30px; border-radius: 50%; }
  .sb-section { display: flex; flex-direction: column; gap: 6px; }
  .section-title { margin: 0; padding: 0 2px; font-size: 0.8rem; font-weight: 700; color: var(--text-dim); }
  /* Cards and rows come from controls.css (.boxed, .boxed-row, .texts, .title, .subtitle,
     .switch), like the settings panel of desktop Rnote. */
  .sb-pop .boxed-row { gap: 10px; padding: 8px 12px; }
  .choice-row { width: 100%; border: 0; background: transparent; color: var(--text); font: inherit; text-align: left; }
  .choice-row:hover { background: var(--hover); }
  .choice-row.on { background: var(--accent-soft); }
  .choice-row.on:hover { background: var(--accent-soft); }
  .choice-icon { display: inline-flex; align-items: center; justify-content: center; flex: 0 0 auto; width: 24px; color: var(--text); }
  .choice-mark { display: inline-flex; align-items: center; justify-content: flex-end; flex: 0 0 auto; width: 20px; color: var(--accent-strong); }
  .combo-row { cursor: pointer; }
  .combo { position: relative; display: inline-flex; align-items: center; flex: 0 1 auto; max-width: 58%; min-width: 0; }
  .combo-select {
    appearance: none;
    -webkit-appearance: none;
    min-height: var(--control-height);
    max-width: 100%;
    min-width: 0;
    padding: 4px 26px 4px 10px;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--text);
    font: inherit;
    font-size: 0.88rem;
    text-align: right;
    text-align-last: right;
    text-overflow: ellipsis;
    overflow: hidden;
    white-space: nowrap;
    cursor: pointer;
    transition: background var(--fast) var(--ease);
  }
  .combo-select:hover { background: var(--hover); }
  .combo-select:focus-visible { outline: 2px solid var(--accent); outline-offset: 1px; }
  .combo-caret { position: absolute; right: 6px; top: 50%; transform: translateY(-50%); display: inline-flex; align-items: center; color: var(--text-dim); pointer-events: none; }
  .row-input { flex: 0 1 auto; width: 9.5em; max-width: 55%; min-width: 0; min-height: var(--control-height); padding: 4px 10px; text-align: right; }
  .spin-host { display: inline-flex; flex: 0 0 auto; }
  .sb-pop .preset-row { flex-wrap: wrap; gap: 8px; cursor: default; }
  .chip {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 44px;
    min-height: 34px;
    padding: 4px 12px;
    border: 1px solid var(--border);
    border-radius: var(--radius-control);
    background: var(--surface-2);
    color: var(--text);
    font: inherit;
    font-size: 0.85rem;
    cursor: pointer;
    transition: background var(--fast) var(--ease);
  }
  .chip:hover { background: var(--hover); }
  .chip.on { background: var(--accent-soft); border-color: var(--accent-line); font-weight: 600; }
  .shape-grid { display: grid; grid-template-columns: repeat(5, 1fr); gap: 4px; padding: 8px; }
  .shape-btn {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 44px;
    min-height: 44px;
    padding: 2px;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--text);
    cursor: pointer;
    transition: background var(--fast) var(--ease);
  }
  .shape-btn:hover { background: var(--hover); }
  .shape-btn.on { background: var(--accent-soft); }
  .ratio-row { min-height: 44px; }
  @media (prefers-reduced-motion: reduce) {
    .combo-select, .chip, .shape-btn { transition: none; }
  }
  /* A phone: the bar folds into a slim horizontal row below the colour bar and scrolls sideways. */
  @media (max-width: 560px) {
    .sb-anchor {
      top: 58px;
      left: 6px;
      right: 6px;
      bottom: auto;
      width: auto;
      max-width: none;
    }
    .sb-anchor.flipped { left: 6px; right: 6px; }
    .settings-bar { min-height: 0; max-height: none; }
    .sb-tools {
      flex-direction: row;
      flex-wrap: nowrap;
      gap: 2px;
      padding: 4px 6px;
      overflow: auto hidden;
      overscroll-behavior-x: contain;
      -webkit-overflow-scrolling: touch;
    }
    .sb-tool { width: 40px; height: 40px; }
    .sb-tool.sb-small { width: 32px; height: 28px; min-height: 28px; }
    .sb-group, .sb-pair { flex-direction: row; gap: 2px; }
    .sb-pair .sb-tool:first-child { height: 40px; }
    .sb-sep { width: 1px; height: 24px; margin: 0 2px; }
    .sb-width, .sb-spin {
      flex-direction: row;
      align-items: center;
      padding: 0;
      width: auto;
      flex: 0 0 auto;
      gap: 0;
    }
    .sb-dots { flex-direction: row; padding-top: 0; }
    .sb-dot { width: 30px; height: 34px; }
    .sb-width-input, .sb-size-input { width: 40px; }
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
  }
</style>
