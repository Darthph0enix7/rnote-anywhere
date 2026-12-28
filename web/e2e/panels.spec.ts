// The panels of the interface, against the real engine: the settings bar of
// every tool, the colour bar, the workspace browser with its trash, the
// settings page, both kinds of import and all exports.

import { expect, test, type Locator, type Page } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { gzipSync } from 'node:zlib';

const ROOT = fileURLToPath(new URL('../..', import.meta.url));
const PDFS = ROOT + '/engine/crates/ink-pdf/tests/fixtures';
const stage = (page: Page) => page.locator('[data-active="true"] [data-testid="stage"]');
const id = (page: Page, name: string) => page.locator(`[data-testid="${name}"]`);

async function start(page: Page): Promise<string[]> {
  const problems: string[] = [];
  page.on('pageerror', (e) => problems.push(e.message));
  page.on('console', (m) => { if (m.type() === 'error') problems.push(m.text()); });
  await page.goto('/');
  await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
  await expect(id(page, 'busy')).toHaveCount(0);
  await page.waitForFunction(() => (window as unknown as { __rnoteUi?: unknown }).__rnoteUi !== undefined);
  return problems;
}

/** The engine configuration the engine just reported back (note.config = editor.config). */
async function config(page: Page): Promise<Record<string, any>> {
  return page.evaluate(() => {
    const ui = (window as unknown as { __rnoteUi: { config: { v: unknown } } }).__rnoteUi;
    return ui.config.v as Record<string, any>;
  });
}

async function draw(page: Page, dx = 0, dy = 0): Promise<void> {
  const box = (await stage(page).boundingBox())!;
  const x = box.x + box.width * 0.5 + dx;
  const y = box.y + box.height * 0.4 + dy;
  await page.mouse.move(x, y);
  await page.mouse.down();
  await page.mouse.move(x + 90, y + 15, { steps: 6 });
  await page.mouse.up();
  await expect(id(page, 'undo')).toBeEnabled();
}

/** Dark pixels on the canvases of the active note. */
async function ink(page: Page): Promise<number> {
  return page.evaluate(() => {
    const stage = document.querySelector('[data-active="true"] [data-testid="stage"]');
    if (!stage) return 0;
    let inked = 0;
    for (const c of Array.from(stage.querySelectorAll('canvas'))) {
      const ctx = (c as HTMLCanvasElement).getContext('2d');
      const el = c as HTMLCanvasElement;
      if (!ctx || el.width === 0 || el.height === 0) continue;
      const { data } = ctx.getImageData(0, 0, el.width, el.height);
      for (let i = 0; i < data.length; i += 4 * 5) {
        if (data[i]! < 200 || data[i + 1]! < 200 || data[i + 2]! < 200) inked++;
      }
    }
    return inked;
  });
}

/** The sidebar starts closed on narrow windows. */
async function ensureSidebar(page: Page): Promise<void> {
  if ((await id(page, 'sidebar').count()) === 0) await id(page, 'sidebar-toggle').click();
  await expect(id(page, 'sidebar')).toBeVisible();
}

/** On narrow windows the sidebar lies over the page and has its own close button. */
async function closeSidebar(page: Page): Promise<void> {
  if ((await id(page, 'sidebar').count()) === 0) return;
  const close = id(page, 'sidebar-close');
  await ((await close.count()) > 0 ? close : id(page, 'sidebar-toggle')).click();
  await expect(id(page, 'sidebar')).toHaveCount(0);
}

/** Entries of the app menu that lie in a submenu. */
const SUBMENUS: Record<string, string> = {
  'menu-export-doc': 'menu-export', 'menu-export-pages': 'menu-export', 'menu-export-sel': 'menu-export',
  'menu-export-state': 'menu-developer', 'menu-export-config': 'menu-developer', 'menu-visual-debug': 'menu-developer',
};
/** Opens the submenu of an entry in the open app menu. */
async function openSubmenu(page: Page, entry: string): Promise<void> {
  await id(page, SUBMENUS[entry]!).click();
  await expect(id(page, entry)).toBeVisible();
}

async function useTool(page: Page, tool: string): Promise<void> {
  await id(page, `tool-${tool}`).click();
  await expect(id(page, 'settings-bar')).toHaveAttribute('data-tool', tool);
}

/** Opens a popover of the settings bar. */
async function openPop(page: Page, which: 'tool' | 'options' | 'shape' | 'typewriter'): Promise<void> {
  const name = which === 'tool' ? 'settings-tool' : which === 'options' ? 'settings-options' : which === 'shape' ? 'settings-shape' : 'settings-typewriter';
  const pop = which === 'tool' ? 'settings-pop-tool' : which === 'options' ? 'settings-pop-config' : which === 'shape' ? 'settings-pop-shapes' : 'settings-pop-typewriter';
  if ((await id(page, pop).count()) === 0) await id(page, name).click();
  await expect(id(page, pop)).toBeVisible();
}

async function closePop(page: Page): Promise<void> {
  await page.keyboard.press('Escape');
  await expect(page.locator('[data-popover]')).toHaveCount(0);
}

async function setNumber(page: Page, testId: string, value: string): Promise<void> {
  const field = id(page, testId);
  await field.fill(value);
  await field.press('Enter');
}

test.describe('settings bar', () => {
  test('is a narrow bar at the left with the tool, a width stepper and three quick widths', async ({ page }) => {
    const problems = await start(page);
    const bar = (await id(page, 'settings-bar').boundingBox())!;
    const stageBox = (await stage(page).boundingBox())!;
    expect(bar.width).toBeLessThanOrEqual(60);
    expect(bar.x - stageBox.x).toBeLessThan(20);
    expect(await id(page, 'settings-tool').isVisible()).toBe(true);
    expect(await id(page, 'width-plus').isVisible()).toBe(true);
    expect(await id(page, 'width-value').isVisible()).toBe(true);
    expect(await id(page, 'width-minus').isVisible()).toBe(true);
    expect(await page.locator('[data-testid^="width-preset-"]:not([data-testid$="input-"])').count()).toBe(3);
    // No row of zoom controls between header and page.
    await expect(id(page, 'zoom-bar')).toHaveCount(0);
    await expect(id(page, 'zoom-level')).toHaveCount(0);
    const header = (await id(page, 'headerbar').boundingBox())!;
    const zone = (await stage(page).boundingBox())!;
    expect(Math.abs(zone.y - (header.y + header.height))).toBeLessThan(48);
    expect(problems).toEqual([]);
  });

  test('brush: every control writes the engine configuration and reads it back', async ({ page }) => {
    await start(page);
    await useTool(page, 'brush');
    let c = await config(page);
    const solid = c['pens_config'].brush_config.solid_options;
    expect(solid.stroke_width).toBe(2);

    // The width stepper and quick widths.
    await setNumber(page, 'width-value', '7.5');
    c = await config(page);
    expect(c['pens_config'].brush_config.solid_options.stroke_width).toBe(7.5);
    await id(page, 'width-plus').click();
    c = await config(page);
    expect(c['pens_config'].brush_config.solid_options.stroke_width).toBe(7.6);
    await id(page, 'width-minus').click();
    expect((await config(page))['pens_config'].brush_config.solid_options.stroke_width).toBe(7.5);
    await id(page, 'width-preset-0').click();
    c = await config(page);
    expect(c['pens_config'].brush_config.solid_options.stroke_width).toBe(2);
    // A quick width is changed in a small popover, not with window.prompt.
    await id(page, 'width-preset-1').dblclick();
    const edit = id(page, 'width-preset-input-1');
    await expect(edit).toBeVisible();
    await edit.fill('9');
    await edit.press('Enter');
    await expect(edit).toHaveCount(0);
    await expect(id(page, 'width-preset-1')).toHaveAttribute('aria-label', 'Quick width 9 px');
    await id(page, 'width-preset-1').click();
    expect((await config(page))['pens_config'].brush_config.solid_options.stroke_width).toBe(9);

    // The styles and the configuration popover.
    await openPop(page, 'tool');
    await id(page, 'brush-style-marker').click();
    await id(page, 'brush-style-textured').click();
    c = await config(page);
    expect(c['pens_config'].brush_config.style).toBe('textured');
    await closePop(page);
    await openPop(page, 'options');
    await id(page, 'brush-builder-curved').click();
    await id(page, 'brush-curve-select').selectOption('sqrt');
    await id(page, 'brush-texture-select').selectOption('bristles');
    c = await config(page);
    expect(c['pens_config'].brush_config.builder_type).toBe('curved');
    expect(c['pens_config'].brush_config.textured_options.pressure_curve).toBe('sqrt');
    expect(c['pens_config'].brush_config.texture).toBe('bristles');
    await setNumber(page, 'density-range', '12.5');
    c = await config(page);
    expect(c['pens_config'].brush_config.textured_options.density).toBe(12.5);
    await closePop(page);
    await openPop(page, 'tool');
    await id(page, 'brush-style-solid').click();
    await closePop(page);
    await expect(page.locator('[data-popover]')).toHaveCount(0);
  });

  test('shaper: every shape, both styles and all options', async ({ page }) => {
    await start(page);
    await useTool(page, 'shaper');
    await openPop(page, 'shape');
    const shapes = ['line', 'arrow', 'rectangle', 'grid', 'coord_system_2d', 'coord_system_3d', 'quadrant_coord_system_2d', 'ellipse', 'foci_ellipse', 'quadbez', 'cubbez', 'polyline', 'polygon'];
    for (const shape of shapes) {
      await id(page, `shape-${shape}`).click();
      expect((await config(page))['pens_config'].shaper_config.builder_type).toBe(shape);
      await expect(id(page, `shape-${shape}`)).toHaveAttribute('aria-checked', 'true');
    }
    await page.keyboard.press('Escape');
    await setNumber(page, 'width-value', '4.2');
    expect((await config(page))['pens_config'].shaper_config.smooth_options.stroke_width).toBe(4.2);

    await openPop(page, 'options');
    await id(page, 'shaper-cap-select').selectOption('rounded');
    await id(page, 'shaper-line-select').selectOption('dotted');
    let c = await config(page);
    expect(c['pens_config'].shaper_config.smooth_options.line_cap).toBe('rounded');
    expect(c['pens_config'].shaper_config.smooth_options.line_style).toBe('dotted');
    await id(page, 'shaper-cap-select').selectOption('straight');
    c = await config(page);
    expect(c['pens_config'].shaper_config.smooth_options.line_cap).toBe('straight');
    expect(c['pens_config'].shaper_config.smooth_options.line_style).toBe('solid');
    await id(page, 'constraint-three_to_two').check();
    await id(page, 'constraint-golden').check();
    await id(page, 'constraints-enabled').check();
    c = await config(page);
    expect(c['pens_config'].shaper_config.constraints.enabled).toBe(true);
    expect(c['pens_config'].shaper_config.constraints.ratios).toEqual(expect.arrayContaining(['one_to_one', 'three_to_two', 'golden']));
    await id(page, 'highlight-mode').check();
    await setNumber(page, 'highlight-opacity', '70');
    c = await config(page);
    expect(c['pens_config'].shaper_config.highlight_mode).toBe(true);
    expect(c['pens_config'].shaper_config.highlight_opacity).toBe(0.7);
    await closePop(page);

    await openPop(page, 'options');
    await id(page, 'shaper-style-rough').click();
    for (const fill of ['solid', 'hachure', 'zig_zag', 'zig_zag_line', 'crosshatch', 'dots', 'dashed']) {
      await id(page, 'shaper-fill-select').selectOption(fill);
      c = await config(page);
      expect(c['pens_config'].shaper_config.rough_options.fill_style).toBe(fill);
    }
    await setNumber(page, 'hachure-range', '-30');
    c = await config(page);
    expect(c['pens_config'].shaper_config.rough_options.hachure_angle).toBeCloseTo((-30 * Math.PI) / 180, 2);
    await closePop(page);
    await setNumber(page, 'width-value', '3');
    c = await config(page);
    expect(c['pens_config'].shaper_config.rough_options.stroke_width).toBe(3);
    await openPop(page, 'options');
    await id(page, 'shaper-style-smooth').click();
  });

  test('typewriter: font, size, style, alignment and width', async ({ page }) => {
    await start(page);
    await useTool(page, 'typewriter');
    await openPop(page, 'typewriter');
    const fonts = await id(page, 'font-select').locator('option').count();
    expect(fonts).toBeGreaterThan(0);
    await id(page, 'font-select').selectOption('serif');
    expect((await config(page))['pens_config'].typewriter_config.text_style.font_family).toBe('serif');
    await id(page, 'font-input').fill('Noto Emoji');
    await id(page, 'font-input').press('Enter');
    let c = await config(page);
    expect(c['pens_config'].typewriter_config.text_style.font_family).toBe('Noto Emoji');
    await id(page, 'font-input').fill('serif');
    await id(page, 'font-input').press('Enter');
    await setNumber(page, 'font-size-input', '40');
    expect((await config(page))['pens_config'].typewriter_config.text_style.font_size).toBe(40);
    await id(page, 'font-size-up').click();
    expect((await config(page))['pens_config'].typewriter_config.text_style.font_size).toBe(41);
    await id(page, 'font-size-down').click();
    await id(page, 'font-size-preset-32').click();
    expect((await config(page))['pens_config'].typewriter_config.text_style.font_size).toBe(32);
    await id(page, 'text-bold').click();
    await id(page, 'text-italic').click();
    c = await config(page);
    expect(c['pens_config'].typewriter_config.text_style.font_weight).toBe(700);
    expect(c['pens_config'].typewriter_config.text_style.font_style).toBe('italic');
    await id(page, 'text-bold').click();
    await id(page, 'text-italic').click();
    c = await config(page);
    expect(c['pens_config'].typewriter_config.text_style.font_weight).toBe(500);
    expect(c['pens_config'].typewriter_config.text_style.font_style).toBe('regular');
    for (const align of ['center', 'end', 'fill', 'start']) {
      await id(page, `align-${align}`).click();
      expect((await config(page))['pens_config'].typewriter_config.text_style.alignment).toBe(align);
    }
    await setNumber(page, 'text-width-input', '450');
    expect((await config(page))['pens_config'].typewriter_config.text_width).toBe(450);
    // Underline and strikethrough are attributes of the selected text only:
    // they must not write a field into text_style.
    await id(page, 'text-underline').click();
    await id(page, 'text-strikethrough').click();
    c = await config(page);
    expect(c['pens_config'].typewriter_config.text_style).not.toHaveProperty('underline');
    expect(c['pens_config'].typewriter_config.text_style).not.toHaveProperty('strikethrough');
    expect(await id(page, 'text-reset').isVisible()).toBe(true);
    await expect(id(page, 'emoji-button')).toBeVisible();
  });

  test('eraser, selector and tools', async ({ page }) => {
    await start(page);
    await useTool(page, 'eraser');
    await id(page, 'eraser-mode-split_colliding_strokes').click();
    expect((await config(page))['pens_config'].eraser_config.style).toBe('split_colliding_strokes');
    await id(page, 'eraser-mode-trash_colliding_strokes').click();
    await setNumber(page, 'width-value', '25');
    expect((await config(page))['pens_config'].eraser_config.width).toBe(25);
    await id(page, 'width-preset-2').click();
    expect((await config(page))['pens_config'].eraser_config.width).toBe(24);

    await useTool(page, 'selector');
    await id(page, 'selector-style-single').click();
    expect((await config(page))['pens_config'].selector_config.style).toBe('single');
    await id(page, 'selector-style-rectangle').click();
    await id(page, 'selector-lock-aspect').click();
    await expect(id(page, 'selector-lock-aspect')).toHaveAttribute('aria-pressed', 'true');
    expect((await config(page))['pens_config'].selector_config.resize_lock_aspectratio).toBe(true);

    await useTool(page, 'tools');
    await id(page, 'toolstyle-laser').click();
    expect((await config(page))['pens_config'].tools_config.style).toBe('laser');
    await id(page, 'toolstyle-verticalspace').click();
    await openPop(page, 'options');
    await id(page, 'vs-limit-vertical').check();
    await id(page, 'vs-limit-horizontal').check();
    const c = await config(page);
    expect(c['pens_config'].tools_config.verticalspace_tool_config.limit_movement_vertical_borders).toBe(true);
    expect(c['pens_config'].tools_config.verticalspace_tool_config.limit_movement_horizontal_borders).toBe(true);
  });

  test('the bar stays while drawing, and does not touch the colour bar on phones', async ({ page }) => {
    for (const width of [800, 560, 390, 360]) {
      await page.setViewportSize({ width, height: 844 });
      await start(page);
      const box = (await stage(page).boundingBox())!;
      await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
      await page.mouse.down();
      await page.mouse.move(box.x + box.width / 2 + 60, box.y + box.height / 2 + 20, { steps: 4 });
      await page.mouse.up();
      await expect(id(page, 'settings-bar')).toBeVisible();
      const bar = (await id(page, 'settings-bar').boundingBox())!;
      const colors = (await id(page, 'colorbar').boundingBox())!;
      const apart = bar.y >= colors.y + colors.height + 5 || bar.x + bar.width <= colors.x || bar.x >= colors.x + colors.width;
      expect(apart, `${width} px: bars overlap or touch`).toBe(true);
    }
  });

  test('a phone folds the bar into a slim row and keeps all nine colours reachable', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await start(page);
    const bar = (await id(page, 'settings-bar').boundingBox())!;
    expect(bar.width).toBeGreaterThan(300);
    expect(bar.height).toBeLessThanOrEqual(60);
    const swatches = page.locator('[data-testid^="palette-"]');
    expect(await swatches.count()).toBe(9);
    for (let i = 0; i < 9; i += 1) {
      const box = (await swatches.nth(i).boundingBox())!;
      expect(box.x).toBeGreaterThanOrEqual(0);
      expect(box.x + box.width).toBeLessThanOrEqual(390);
      expect(box.width).toBeGreaterThanOrEqual(18);
    }
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
    // A popover stays inside the window.
    await openPop(page, 'tool');
    const pop = (await id(page, 'settings-pop-tool').boundingBox())!;
    expect(pop.x).toBeGreaterThanOrEqual(0);
    expect(pop.x + pop.width).toBeLessThanOrEqual(390);
  });

  test('nothing in the panels can be selected by dragging, except text fields', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await start(page);
    for (const sel of ['[data-testid="headerbar"]', '[data-testid="settings-bar"]', '[data-testid="colorbar"]', '[data-testid="toolbar"]']) {
      const select = await page.locator(sel).first().evaluate((e) => getComputedStyle(e).userSelect);
      expect(select, sel).toBe('none');
    }
    const field = await id(page, 'width-value').evaluate((e) => getComputedStyle(e).userSelect);
    expect(field).toBe('text');
  });
});

test.describe('window layout', () => {
  test('the sidebar is on the left, the side desktop uses, with its toggle in the header', async ({ page }) => {
    await start(page);
    await ensureSidebar(page);
    const sidebar = (await id(page, 'sidebar').boundingBox())!;
    const zone = (await stage(page).boundingBox())!;
    expect(sidebar.x).toBeLessThan(zone.x);
    expect(sidebar.x).toBeLessThan(10);
    const toggle = (await id(page, 'sidebar-toggle').boundingBox())!;
    // Wide windows show the header beside the sidebar, narrow ones below it
    const beside = (await id(page, 'sidebar-close').count()) === 0;
    expect(toggle.x - (beside ? sidebar.x + sidebar.width : 0)).toBeLessThan(60);
    expect((await id(page, 'app-menu-toggle').boundingBox())!.x < sidebar.x + sidebar.width).toBe(beside);
    await closeSidebar(page);
    await id(page, 'sidebar-toggle').click();
    await expect(id(page, 'sidebar')).toBeVisible();
  });

  test('the About dialog credits the pencil sound', async ({ page }) => {
    await start(page);
    await id(page, 'app-menu-toggle').click();
    await id(page, 'menu-about').click();
    const dialog = page.locator('[data-dialog="about-dialog"]');
    await expect(dialog).toContainText('InspectorJ');
    await expect(dialog).toContainText('CC BY 3.0');
    await expect(dialog.locator('a[href="https://freesound.org/people/InspectorJ/sounds/398271/"]')).toHaveCount(1);
    await expect(dialog.locator('a[href="https://creativecommons.org/licenses/by/3.0/"]')).toHaveCount(1);
    await expect(dialog).toContainText('mono');
  });
});

test.describe('colour bar', () => {
  test('pads, separator, nine colours and the picker are in desktop order', async ({ page }) => {
    await start(page);
    const box = async (sel: string) => (await page.locator(sel).boundingBox())!;
    const stroke = await box('[data-testid="pad-stroke"]');
    const fill = await box('[data-testid="pad-fill"]');
    const black = await box('[data-testid="palette-black"]');
    const red = await box('[data-testid="palette-red"]');
    const custom = await box('[data-testid="color-custom"]');
    expect(stroke.x).toBeLessThan(fill.x);
    expect(fill.x + fill.width).toBeLessThan(black.x);
    expect(black.x).toBeLessThan(red.x);
    expect(red.x + red.width).toBeLessThan(custom.x);
    expect(Math.abs(stroke.y - fill.y)).toBeLessThan(2);
    // Rounded squares, not circles.
    const radius = await id(page, 'palette-black').evaluate((e) => getComputedStyle(e).borderRadius);
    expect(parseFloat(radius)).toBeLessThan((await box('[data-testid="palette-black"]')).width / 2);
    // The name is in the tooltip, not printed beside the bar.
    expect(await id(page, 'pad-stroke').getAttribute('title')).toContain('Stroke Color: Black');
    await expect(page.locator('[data-testid="active-color-label"]')).toHaveCount(0);
    // The desktop's default colours.
    const colours = await page.evaluate(() => {
      const ui = (window as unknown as { __rnoteUi: { palette: { v: { colors: { color: { r: number; g: number; b: number; a: number } }[]; stroke: unknown; fill: unknown } } } }).__rnoteUi.palette.v;
      return ui;
    });
    expect(colours.colors).toHaveLength(9);
    expect(colours.colors[3]!.color.r).toBeCloseTo(0.597, 2);
    expect(colours.colors[8]!.color.r).toBeCloseTo(0.644, 2);
  });

  test('a colour goes into every pen, and into the selection while selecting', async ({ page }) => {
    await start(page);
    await draw(page);
    await id(page, 'palette-blue').click();
    let c = await config(page);
    const p = c['pens_config'];
    expect(p.brush_config.solid_options.stroke_color).toMatchObject({ r: 0.597, g: 0.753, b: 0.941 });
    expect(p.shaper_config.smooth_options.stroke_color.r).toBeCloseTo(0.597, 3);
    expect(p.typewriter_config.text_style.color.r).toBeCloseTo(0.597, 3);
    // Fill pad: red goes to the fill colours only.
    await id(page, 'pad-fill').click();
    await expect(id(page, 'pad-fill')).toHaveAttribute('aria-pressed', 'true');
    await id(page, 'palette-red').click();
    c = await config(page);
    expect(c['pens_config'].shaper_config.smooth_options.fill_color.r).toBeCloseTo(0.644, 3);
    expect(c['pens_config'].typewriter_config.text_style.color.r).toBeCloseTo(0.597, 3);
    // Custom colour with transparency: the colour dialog opens from the last button and its editor page mixes the colour.
    await id(page, 'color-custom').click();
    const colorDialog = page.locator('[data-dialog="color-dialog"]');
    await expect(colorDialog).toBeVisible();
    await id(page, 'color-dialog-plus').click();
    await id(page, 'color-dialog-input').fill('#00ff0080');
    await id(page, 'color-dialog-select').click();
    await expect(colorDialog).toHaveCount(0);
    c = await config(page);
    const fillColor = c['pens_config'].shaper_config.smooth_options.fill_color;
    expect(fillColor.g).toBe(1);
    expect(fillColor.a).toBeCloseTo(0.5, 1);

    // With a selection the colour is applied to the selected strokes.
    const box = (await stage(page).boundingBox())!;
    await useTool(page, 'selector');
    await page.mouse.move(box.x + box.width * 0.5 - 80, box.y + box.height * 0.4 - 50);
    await page.mouse.down();
    await page.mouse.move(box.x + box.width * 0.5 + 190, box.y + box.height * 0.4 + 90, { steps: 5 });
    await page.mouse.up();
    await id(page, 'pad-stroke').click();
    await id(page, 'palette-green').click();
    c = await config(page);
    expect(c['pens_config'].shaper_config.smooth_options.stroke_color).toMatchObject({ g: 0.632 });
    // Nothing crashed and the selection is still there: Select All works on it.
    await expect(id(page, 'undo')).toBeEnabled();
  });
});

test.describe('workspace browser', () => {
  test('notes, folders, rename, duplicate, trash and search', async ({ page }) => {
    await start(page);
    await ensureSidebar(page);
    await id(page, 'sidebar-tab-workspace').click();
    await expect(id(page, 'workspace-browser')).toBeVisible();
    // The desktop layout puts the folder actions behind the folder menu button.
    const folderMenu = async () => {
      await id(page, 'folder-menu-toggle').click();
      await expect(id(page, 'workspace-folder-menu')).toBeVisible();
    };
    await folderMenu();
    await id(page, 'new-note').click();
    await expect(id(page, 'file-list')).toContainText('note.rnote');
    await folderMenu();
    await id(page, 'new-folder').click();
    await id(page, 'new-folder-name').fill('Ideas');
    await id(page, 'new-folder-create').click();
    await expect(id(page, 'file-list')).toContainText('Ideas');
    await id(page, 'entry-Ideas').click();
    await expect(id(page, 'folder-path')).toContainText('Ideas');
    await id(page, 'folder-up').click();
    await expect(id(page, 'folder-path')).not.toContainText('Ideas');
    // Rename through the row menu, keeping the name.
    const rowMenu = async (name: string) => {
      await id(page, `entry-menu-${name}`).click();
      await expect(id(page, 'notebook-row-menu')).toBeVisible();
    };
    await rowMenu('note.rnote');
    await id(page, 'entry-rename-note.rnote').click();
    await id(page, 'rename-input').fill('lecture.rnote');
    await id(page, 'rename-apply').click();
    await expect(id(page, 'file-list')).toContainText('lecture.rnote');
    // Duplicate.
    await rowMenu('lecture.rnote');
    await id(page, 'entry-duplicate-lecture.rnote').click();
    await expect(id(page, 'file-list')).toContainText('lecture - 1.rnote');
    // Trash, then back from the trash.
    await rowMenu('lecture - 1.rnote');
    await id(page, 'entry-trash-lecture - 1.rnote').click();
    await expect(id(page, 'file-list')).not.toContainText('lecture - 1.rnote');
    await folderMenu();
    await id(page, 'open-trash').click();
    await expect(id(page, 'trash-list')).toContainText('lecture - 1.rnote');
    await id(page, 'trash-restore').first().click();
    await expect(id(page, 'trash-list')).not.toContainText('lecture - 1.rnote');
    // Delete for good and empty the trash.
    await id(page, 'trash-close').click();
    await rowMenu('lecture - 1.rnote');
    await id(page, 'entry-trash-lecture - 1.rnote').click();
    await expect(id(page, 'file-list')).not.toContainText('lecture - 1.rnote');
    await folderMenu();
    await id(page, 'open-trash').click();
    await id(page, 'trash-delete').first().click();
    await expect(id(page, 'trash-list')).toContainText('The trash is empty');
    await id(page, 'trash-close').click();
    // Search: the toggle in the head opens the field.
    await id(page, 'folder-menu-toggle').click();
    await id(page, 'folder-menu-search').click();
    await id(page, 'workspace-search').fill('lect');
    await expect(id(page, 'search-results')).toContainText('lecture.rnote');
  });

  test('notebooks: add, edit, reorder and remove after a question', async ({ page }) => {
    await start(page);
    await ensureSidebar(page);
    await id(page, 'sidebar-tab-workspace').click();
    await id(page, 'workspace-add').click();
    await id(page, 'workspace-name-input').fill('College');
    // The colour now goes through the shared Colour dialog, as on desktop.
    await id(page, 'workspace-color-button').click();
    await id(page, 'color-dialog-plus').click();
    await id(page, 'color-dialog-input').fill('#e01b24');
    await id(page, 'color-dialog-select').click();
    await id(page, 'workspace-apply').click();
    const book = (name: string) => page.locator(`[data-testid="workspace-list"] [role="option"][aria-label^="${name}"]`);
    await expect(book('College')).toHaveCount(1);
    await id(page, 'workspace-edit').click();
    await id(page, 'workspace-name-input').fill('University');
    await id(page, 'workspace-apply').click();
    await expect(book('University')).toHaveCount(1);
    await id(page, 'workspace-up').click();
    await expect(id(page, 'workspace-list').locator('[role="option"]').first()).toHaveAttribute('aria-label', /University/);
    // Removing asks in a dialog, not window.confirm.
    await id(page, 'workspace-remove').click();
    await expect(page.locator('[data-dialog="remove-workspace-dialog"]')).toBeVisible();
    await expect(id(page, 'remove-workspace-text')).toContainText('University');
    await id(page, 'remove-workspace-confirm').click();
    await expect(book('University')).toHaveCount(0);
  });
});

/** A small Xournal++ file: one page with one pen stroke. */
function xoppFile(): Buffer {
  const xml = '<?xml version="1.0" standalone="no"?>\n<xournal creator="Xournal++ 1.2" fileversion="4">\n<title>t</title>\n' +
    '<page width="600.0" height="800.0">\n<background type="solid" color="#ffffffff" style="lined"/>\n<layer>\n' +
    '<stroke tool="pen" color="black" width="2.0">72 72 144 72 144 144</stroke>\n</layer>\n</page>\n</xournal>';
  return gzipSync(Buffer.from(xml, 'utf8'));
}

test.describe('import and export', () => {
  test('an export of many pages can be cancelled while it runs', async ({ page }) => {
    await start(page);
    await ensureSidebar(page);
    await id(page, 'sidebar-tab-settings').click();
    await id(page, 'layout-select').selectOption('fixed_size');
    await expect(id(page, 'layout-select')).toHaveValue('fixed_size');
    await closeSidebar(page);
    for (let i = 0; i < 12; i += 1) await page.keyboard.press('Control+Shift+A');
    await id(page, 'app-menu-toggle').click();
    await openSubmenu(page, 'menu-export-pages');
    await id(page, 'menu-export-pages').click();
    await expect(page.locator('[data-dialog="export-dialog"]')).toBeVisible();
    await id(page, 'export-format').selectOption('png');
    await id(page, 'export-go').click();
    await expect(id(page, 'export-cancel')).toBeVisible({ timeout: 5000 });
    await id(page, 'export-cancel').click();
    await expect(id(page, 'export-error')).toContainText('cancelled');
    await expect(id(page, 'export-go')).toBeEnabled();
    await expect(id(page, 'export-done')).toHaveCount(0);
  });

  test('a PDF: the password is asked again after a wrong one, and pages are imported', async ({ page }) => {
    const problems = await start(page);
    await id(page, 'app-menu-toggle').click();
    const [chooser] = await Promise.all([page.waitForEvent('filechooser'), id(page, 'menu-import').click()]);
    await chooser.setFiles(PDFS + '/encrypted.pdf');
    await expect(page.locator('[data-dialog="import-pdf-dialog"]')).toBeVisible();
    await expect(id(page, 'pdf-password')).toBeVisible();
    await id(page, 'pdf-password').fill('wrong');
    await id(page, 'pdf-unlock').click();
    await expect(id(page, 'pdf-password-error')).toContainText('not correct');
    await expect(id(page, 'pdf-password')).toBeVisible();
    await id(page, 'pdf-password').fill('rnote');
    await id(page, 'pdf-unlock').click();
    await expect(id(page, 'pdf-import')).toBeEnabled();
    await expect(id(page, 'pdf-pages')).toHaveText('1');
    await expect(id(page, 'pdf-adjust')).toBeVisible();
    await expect(id(page, 'pdf-width')).toBeEnabled();
    await id(page, 'pdf-adjust').check();
    await expect(id(page, 'pdf-width')).toBeDisabled();
    await id(page, 'pdf-adjust').uncheck();
    await id(page, 'pdf-start').fill('1');
    await id(page, 'pdf-import').click();
    await expect(page.locator('[data-dialog="import-pdf-dialog"]')).toHaveCount(0, { timeout: 30000 });
    await expect(id(page, 'toast').last()).toContainText('encrypted.pdf');
    expect(problems).toEqual([]);
  });

  test('a damaged PDF shows a plain message and can be closed', async ({ page }) => {
    await start(page);
    await id(page, 'app-menu-toggle').click();
    const [chooser] = await Promise.all([page.waitForEvent('filechooser'), id(page, 'menu-import').click()]);
    await chooser.setFiles(PDFS + '/random_bytes.pdf');
    await expect(id(page, 'pdf-open-error')).toBeVisible({ timeout: 15000 });
  });

  test('a Xournal++ file opens in the import dialog and replaces the note', async ({ page }) => {
    const problems = await start(page);
    await id(page, 'app-menu-toggle').click();
    const [chooser] = await Promise.all([page.waitForEvent('filechooser'), id(page, 'menu-import').click()]);
    await chooser.setFiles({ name: 'notes.xopp', mimeType: 'application/octet-stream', buffer: xoppFile() });
    await expect(page.locator('[data-dialog="import-xopp-dialog"]')).toBeVisible();
    await expect(id(page, 'xopp-dpi')).toHaveValue('96');
    await id(page, 'xopp-import').click();
    await expect(page.locator('[data-dialog="import-xopp-dialog"]')).toHaveCount(0, { timeout: 30000 });
    // The stroke of the file is on the page now.
    await expect.poll(async () => ink(page), { timeout: 10000 }).toBeGreaterThan(5);
    expect(problems).toEqual([]);
  });

  test('the export dialog offers the options of the transfer interface and downloads', async ({ page }) => {
    const problems = await start(page);
    const downloads: string[] = [];
    page.on('download', (d) => downloads.push(d.suggestedFilename()));
    await draw(page);
    await id(page, 'app-menu-toggle').click();
    await openSubmenu(page, 'menu-export-doc');
    await id(page, 'menu-export-doc').click();
    const dialog = page.locator('[data-dialog="export-dialog"]');
    await expect(dialog).toBeVisible();
    await expect(id(page, 'export-background')).toBeChecked();
    await expect(id(page, 'export-pattern')).toBeChecked();
    await expect(id(page, 'export-printing')).toBeVisible();
    await expect(id(page, 'export-format').locator('option')).toHaveText(['Svg', 'Pdf', 'Xopp']);
    await expect(id(page, 'export-order')).toHaveValue('row_major');
    await expect(id(page, 'export-scale')).toHaveCount(0);
    await id(page, 'export-format').selectOption('svg');
    await id(page, 'export-go').click();
    await expect(id(page, 'export-done')).toBeVisible({ timeout: 30000 });
    await expect(id(page, 'export-go')).toBeEnabled();
    expect(downloads).toHaveLength(1);
    expect(downloads[0]).toMatch(/\.svg$/);

    await page.keyboard.press('Escape');
    await expect(dialog).toHaveCount(0);

    // Pages: bitmap options appear for png and jpeg.
    await id(page, 'app-menu-toggle').click();
    await openSubmenu(page, 'menu-export-pages');
    await id(page, 'menu-export-pages').click();
    await expect(dialog).toBeVisible();
    await expect(id(page, 'export-stem')).toBeVisible();
    await expect(id(page, 'export-format').locator('option')).toHaveText(['Svg', 'Png', 'Jpeg']);
    await expect(id(page, 'export-scale')).toBeVisible();
    await expect(id(page, 'export-scale')).toBeDisabled();
    await expect(id(page, 'export-quality')).toBeDisabled();
    await id(page, 'export-format').selectOption('png');
    await expect(id(page, 'export-scale')).toBeEnabled();
    await expect(id(page, 'export-quality')).toBeDisabled();
    await id(page, 'export-format').selectOption('jpeg');
    await expect(id(page, 'export-quality')).toBeEnabled();
    await id(page, 'export-format').selectOption('png');
    await id(page, 'export-go').click();
    await expect(id(page, 'export-done')).toBeVisible({ timeout: 30000 });
    expect(downloads.some((name) => name.endsWith('- Page 01.png'))).toBe(true);
    await page.keyboard.press('Escape');
    await expect(dialog).toHaveCount(0);

    // Selection: the margin row is there and the export works on a selection.
    const box = (await stage(page).boundingBox())!;
    await useTool(page, 'selector');
    await page.mouse.move(box.x + box.width * 0.5 - 60, box.y + box.height * 0.4 - 50);
    await page.mouse.down();
    await page.mouse.move(box.x + box.width * 0.5 + 180, box.y + box.height * 0.4 + 80, { steps: 4 });
    await page.mouse.up();
    await id(page, 'app-menu-toggle').click();
    await openSubmenu(page, 'menu-export-sel');
    await expect(id(page, 'menu-export-sel')).toBeEnabled();
    await id(page, 'menu-export-sel').click();
    await expect(dialog).toBeVisible();
    await expect(id(page, 'export-margin')).toBeVisible();
    await expect(id(page, 'export-format').locator('option')).toHaveText(['Svg', 'Png', 'Jpeg']);
    await expect(id(page, 'export-order')).toHaveCount(0);
    await id(page, 'export-go').click();
    await expect(id(page, 'export-done')).toBeVisible({ timeout: 30000 });
    expect(downloads.some((name) => name.endsWith('.svg'))).toBe(true);
    expect(problems).toEqual([]);
  });
});

// ---- Window sizes: dialogs, popovers and menus --------------------------------

const SIZES = [
  { name: '1440x900', width: 1440, height: 900 },
  { name: '1280x800', width: 1280, height: 800 },
  { name: '800x1280', width: 800, height: 1280 },
  { name: '390x844', width: 390, height: 844 },
] as const;

interface ItemRect {
  top: number; bottom: number; left: number; right: number; width: number; height: number;
  vw: number; vh: number; scrolls: boolean; hitCenter: boolean;
}

/** Where an element is, whether it stays in the window and whether its middle is on top. */
async function itemRect(page: Page, selector: string): Promise<ItemRect | null> {
  return page.evaluate((sel) => {
    const el = document.querySelector<HTMLElement>(sel);
    if (!el) return null;
    const b = el.getBoundingClientRect();
    const cx = Math.min(Math.max(b.left + b.width / 2, 0), innerWidth - 1);
    const cy = Math.min(Math.max(b.top + b.height / 2, 0), innerHeight - 1);
    const hit = document.elementFromPoint(cx, cy);
    return {
      top: b.top, bottom: b.bottom, left: b.left, right: b.right, width: b.width, height: b.height,
      vw: innerWidth, vh: innerHeight,
      scrolls: el.scrollHeight > el.clientHeight + 1 || el.scrollWidth > el.clientWidth + 1,
      hitCenter: !!hit && (hit === el || el.contains(hit)),
    };
  }, selector);
}

/** A popover or menu stays inside the window and nothing is painted over its middle. */
async function expectInside(page: Page, selector: string, label: string): Promise<ItemRect> {
  const r = await itemRect(page, selector);
  expect(r, `${label} is shown`).not.toBeNull();
  expect(r!.top, `${label} top`).toBeGreaterThanOrEqual(-0.5);
  expect(r!.left, `${label} left`).toBeGreaterThanOrEqual(-0.5);
  expect(r!.right, `${label} right edge inside the window`).toBeLessThanOrEqual(r!.vw + 0.5);
  expect(r!.bottom, `${label} bottom inside the window`).toBeLessThanOrEqual(r!.vh + 0.5);
  expect(r!.hitCenter, `${label} is on top at its middle`).toBe(true);
  return r!;
}

/** Wait until a dialog has finished its opening animation (at most 400 ms; the animations are 200-250 ms). */
async function waitForEnter(dialog: Locator): Promise<void> {
  await dialog.evaluate((el) => Promise.race([
    Promise.all(el.getAnimations({ subtree: false }).filter((a) => a.effect?.getComputedTiming().iterations !== Infinity).map((a) => a.finished.catch(() => undefined))),
    new Promise((r) => setTimeout(r, 400)),
  ]));
}

/** Every dialog: centred, within the window, its title and buttons visible and on top, its body scrolls inside. */
async function expectDialogFits(page: Page, label: string): Promise<void> {
  const dialog = page.locator('[data-testid="dialog"]');
  await expect(dialog, `${label} is open`).toBeVisible();
  // The opening animation moves the card into place (it slides up on a phone):
  // settle it first so the measurements are of where the dialog rests.
  await waitForEnter(dialog);
  const info = await dialog.evaluate((el) => {
    const b = el.getBoundingClientRect();
    const head = el.querySelector('.dialog-head')!.getBoundingClientRect();
    const close = el.querySelector('.dialog-close')?.getBoundingClientRect() ?? null;
    const body = el.querySelector<HTMLElement>('.dialog-body');
    const actions = el.querySelector('.dialog-actions')?.getBoundingClientRect() ?? null;
    const button = el.querySelector<HTMLElement>('.dialog-actions button, .dialog-body button.btn-primary')?.getBoundingClientRect() ?? null;
    const hit = (x: number, y: number) => {
      const h = document.elementFromPoint(x, y);
      return !!h && (h === el || el.contains(h));
    };
    const inWin = (r: DOMRect) => r.top >= -0.5 && r.left >= -0.5 && r.right <= innerWidth + 0.5 && r.bottom <= innerHeight + 0.5;
    const middle = (r: DOMRect) => [r.left + r.width / 2, r.top + r.height / 2] as const;
    return {
      top: b.top, bottom: b.bottom, left: b.left, right: b.right, vw: innerWidth, vh: innerHeight,
      headOk: inWin(head) && hit(...middle(head)),
      // Only short questions have no close button
      closeOk: close ? inWin(close) && hit(...middle(close)) : el.classList.contains('alert-dialog'),
      actionsOk: actions ? inWin(actions) && hit(...middle(actions)) : true,
      buttonOk: button ? inWin(button) && hit(...middle(button)) : true,
      bodyInside: !body || inWin(body.getBoundingClientRect()),
      bodyScrolls: !!body && body.scrollHeight > body.clientHeight + 1,
      bodyOverflow: body ? getComputedStyle(body).overflowY : 'none',
    };
  });
  expect(info.top, `${label} top inside the window`).toBeGreaterThanOrEqual(-0.5);
  expect(info.left, `${label} left inside the window`).toBeGreaterThanOrEqual(-0.5);
  expect(info.right, `${label} right inside the window`).toBeLessThanOrEqual(info.vw + 0.5);
  expect(info.bottom, `${label} bottom inside the window`).toBeLessThanOrEqual(info.vh + 0.5);
  // Centred in the window; on a phone (below 620 px) a dialog is a bottom sheet:
  // full width, sitting on the bottom edge like AdwDialog's bottom sheet.
  expect(Math.abs((info.left + info.right) / 2 - info.vw / 2), `${label} is centred horizontally`).toBeLessThanOrEqual(1.5);
  if (info.vw < 620) {
    expect(info.bottom, `${label} bottom edge of the sheet is the window bottom`).toBeGreaterThanOrEqual(info.vh - 1.5);
    expect(info.left, `${label} sheet starts at the left edge`).toBeLessThanOrEqual(0.5);
    expect(info.right, `${label} sheet ends at the right edge`).toBeGreaterThanOrEqual(info.vw - 0.5);
  } else {
    expect(Math.abs((info.top + info.bottom) / 2 - info.vh / 2), `${label} is centred vertically`).toBeLessThanOrEqual(1.5);
  }
  expect(info.headOk, `${label} title is visible and on top`).toBe(true);
  expect(info.closeOk, `${label} close button is visible and on top`).toBe(true);
  expect(info.actionsOk, `${label} buttons are visible and on top`).toBe(true);
  expect(info.buttonOk, `${label} main button is visible and on top`).toBe(true);
  expect(info.bodyInside, `${label} body is inside the window`).toBe(true);
  expect(info.bodyOverflow, `${label} body scrolls inside`).toMatch(/auto|scroll/);
}

for (const size of SIZES) {
  test.describe(`window ${size.name}`, () => {
    test.use({ viewport: { width: size.width, height: size.height } });

    // The window size is set here, so these run once, not in every project.
    test.beforeEach(({ }, testInfo) => {
      test.skip(testInfo.project.name !== 'desktop-1280x800', 'the viewport is set by the test');
    });

    test('every dialog is centred, fits the window and scrolls inside', async ({ page }) => {
      const problems = await start(page);
      const open = async (menu: 'app' | 'canvas', item: string) => {
        await id(page, `${menu}-menu-toggle`).click();
        if (SUBMENUS[item]) await openSubmenu(page, item);
        await id(page, item).click();
      };
      // Keyboard Shortcuts is the longest dialog.
      await open('app', 'menu-shortcuts');
      await expectDialogFits(page, 'Keyboard Shortcuts');
      // Its body really scrolls: the last group can be scrolled into sight.
      const body = page.locator('[data-testid="dialog"] .dialog-body');
      const lastGroup = page.locator('[data-testid="dialog"] .sc-group').last();
      const before = await lastGroup.boundingBox();
      await body.evaluate((el) => { el.scrollTop = el.scrollHeight; });
      const after = await lastGroup.boundingBox();
      expect(after!.y).toBeLessThan(before!.y);
      const dialogBox = (await page.locator('[data-testid="dialog"]').boundingBox())!;
      expect(after!.y + after!.height).toBeLessThanOrEqual(dialogBox.y + dialogBox.height + 1);
      await page.keyboard.press('Escape');
      await expect(page.locator('[data-testid="dialog"]')).toHaveCount(0);

      await open('app', 'menu-about');
      await expectDialogFits(page, 'About');
      await page.keyboard.press('Escape');

      await open('app', 'menu-export-doc');
      await expectDialogFits(page, 'Export Document');
      await page.keyboard.press('Escape');
      await open('app', 'menu-export-pages');
      await expectDialogFits(page, 'Export Document Pages');
      await page.keyboard.press('Escape');

      await open('canvas', 'cm-clear');
      await expectDialogFits(page, 'Clear Document');
      await page.keyboard.press('Escape');

      await open('app', 'menu-save-as');
      await expectDialogFits(page, 'Save As');
      await page.keyboard.press('Escape');

      await open('app', 'menu-shortcuts');
      await expectDialogFits(page, 'Keyboard Shortcuts again');
      await page.keyboard.press('Escape');
      expect(problems).toEqual([]);
    });

    test('popovers and menus stay inside the window and on top', async ({ page }) => {
      const problems = await start(page);
      // The colour dialog, also where a floating bar overlaps its area.
      await id(page, 'color-custom').click();
      await waitForEnter(page.locator('[data-testid="dialog"][data-dialog="color-dialog"]'));
      const colour = await expectInside(page, '[data-testid="dialog"][data-dialog="color-dialog"]', 'colour dialog');
      const bar = (await id(page, 'settings-bar').boundingBox())!;
      // Nothing of the settings bar is drawn over the dialog: at a point the two share, the dialog wins.
      const overlap = await page.evaluate(({ cx, cy }) => {
        const pop = document.querySelector('[data-testid="dialog"][data-dialog="color-dialog"]')!;
        const sb = document.querySelector('[data-testid="settings-bar"]')!;
        const a = pop.getBoundingClientRect();
        const b = sb.getBoundingClientRect();
        const x0 = Math.max(a.left, b.left) + 6, x1 = Math.min(a.right, b.right) - 6;
        const y0 = Math.max(a.top, b.top) + 6, y1 = Math.min(a.bottom, b.bottom) - 6;
        if (x1 <= x0 || y1 <= y0) return 'no-overlap';
        const hit = document.elementFromPoint((x0 + x1) / 2, (y0 + y1) / 2);
        return !!hit && (pop === hit || pop.contains(hit)) ? 'picker' : 'covered';
      }, { cx: colour.left, cy: colour.top });
      expect(overlap === 'picker' || overlap === 'no-overlap', 'colour dialog is above the settings bar').toBe(true);
      await page.keyboard.press('Escape');
      await expect(page.locator('[data-dialog="color-dialog"]')).toHaveCount(0);

      // The settings bar popovers of every tool; only the ones that exist.
      for (const tool of ['brush', 'shaper', 'typewriter', 'eraser', 'selector', 'tools']) {
        await id(page, `tool-${tool}`).click();
        await expect(id(page, 'settings-bar')).toHaveAttribute('data-tool', tool);
        if (await id(page, 'settings-tool').count()) {
          await id(page, 'settings-tool').click();
          await expectInside(page, '[data-testid="settings-pop-tool"]', `${tool} style popover`);
          await page.keyboard.press('Escape');
          await expect(id(page, 'settings-pop-tool')).toHaveCount(0);
        }
        if (tool === 'shaper') {
          await id(page, 'settings-shape').click();
          await expectInside(page, '[data-testid="settings-pop-shapes"]', 'shape builders');
          await page.keyboard.press('Escape');
        }
        if (tool === 'typewriter') {
          await id(page, 'settings-typewriter').click();
          await expectInside(page, '[data-testid="settings-pop-typewriter"]', 'typewriter font popover');
          await page.keyboard.press('Escape');
        }
        if (await id(page, 'settings-options').count()) {
          await id(page, 'settings-options').click();
          await expectInside(page, '[data-testid="settings-pop-config"]', `${tool} options popover`);
          await page.keyboard.press('Escape');
        }
      }

      // The app menu: it scrolls inside its own height when it is taller than the room.
      await id(page, 'app-menu-toggle').click();
      const menu = await expectInside(page, '[data-testid="app-menu"]', 'app menu');
      const menuInfo = await page.evaluate(() => {
        const el = document.querySelector<HTMLElement>('[data-testid="app-menu"] .menu-scroll')!;
        return { sh: el.scrollHeight, ch: el.clientHeight, overflow: getComputedStyle(el).overflowY };
      });
      expect(menuInfo.overflow).toMatch(/auto|scroll/);
      if (menuInfo.sh > menuInfo.ch + 1) {
        // The last entry is reached by scrolling inside the menu, and stays inside the window.
        await page.locator('[data-testid="menu-about"]').scrollIntoViewIfNeeded();
        const last = (await page.locator('[data-testid="menu-about"]').boundingBox())!;
        expect(last.y + last.height).toBeLessThanOrEqual(menu.vh + 0.5);
        expect(last.y).toBeGreaterThanOrEqual(menu.top - 0.5);
      }
      await page.keyboard.press('Escape');
      await expect(id(page, 'app-menu')).toHaveCount(0);

      // The canvas menu.
      await id(page, 'canvas-menu-toggle').click();
      await expectInside(page, '[data-testid="canvas-menu"]', 'canvas menu');
      await page.keyboard.press('Escape');

      // The tab menu, where the per-tab button is shown.
      await id(page, 'new-tab').click();
      await expect(id(page, 'tabbar')).toBeVisible();
      const tabMenu = page.locator('[data-testid^="tab-menu-"]').first();
      if (await tabMenu.isVisible()) {
        await tabMenu.click();
        await expectInside(page, '[data-testid="tab-menu"]', 'tab menu');
        await page.keyboard.press('Escape');
      }
      expect(problems).toEqual([]);
    });
  });
}

// ---- Nothing empty, labels with room ----------------------------------------------

test.describe('panels with content', () => {
  test('no button or panel without content: typewriter has no style panel, eraser no options panel', async ({ page }) => {
    await start(page);
    await useTool(page, 'typewriter');
    await expect(id(page, 'settings-tool')).toHaveCount(0);
    // Its font popover has content.
    await id(page, 'settings-typewriter').click();
    await expect(id(page, 'settings-pop-typewriter')).toBeVisible();
    await page.keyboard.press('Escape');

    // Eraser: no options button and no options panel.
    await useTool(page, 'eraser');
    await expect(id(page, 'settings-options')).toHaveCount(0);
    await expect(id(page, 'settings-pop-config')).toHaveCount(0);
    await expect(id(page, 'settings-tool')).toHaveCount(0);

    // Every popover that can be opened has at least one control besides its close button.
    for (const tool of ['brush', 'shaper', 'typewriter', 'eraser', 'selector', 'tools']) {
      await useTool(page, tool);
      const popovers: [string, string][] = [];
      if (await id(page, 'settings-tool').count()) popovers.push(['settings-tool', 'settings-pop-tool']);
      if (tool === 'shaper') popovers.push(['settings-shape', 'settings-pop-shapes']);
      if (tool === 'typewriter') popovers.push(['settings-typewriter', 'settings-pop-typewriter']);
      if (await id(page, 'settings-options').count()) popovers.push(['settings-options', 'settings-pop-config']);
      for (const [button, pop] of popovers) {
        await id(page, button).click();
        await expect(id(page, pop)).toBeVisible();
        const controls = await id(page, pop).evaluate((el) => {
          const all = Array.from(el.querySelectorAll('button, input, select'));
          return all.filter((c) => !c.classList.contains('pop-close')).length;
        });
        expect(controls, `${tool}: ${pop} has controls`).toBeGreaterThan(0);
        await page.keyboard.press('Escape');
      }
    }
  });

  test('settings labels are not squeezed by their controls', async ({ page }) => {
    await start(page);
    await ensureSidebar(page);
    await id(page, 'sidebar-tab-settings').click();
    await expect(id(page, 'settings-panel')).toBeVisible();
    const rows = await page.evaluate(() => {
      const out: { name: string; lines: number; textW: number; ctrlW: number }[] = [];
      for (const row of Array.from(document.querySelectorAll('[data-testid="settings-panel"] .boxed-row'))) {
        const name = row.querySelector('.title') as HTMLElement | null;
        if (!name) continue;
        const style = getComputedStyle(name);
        const lh = parseFloat(style.lineHeight) || 19;
        const ctrl = row.querySelector('.switch') as HTMLElement | null;
        out.push({
          name: name.textContent ?? '',
          lines: Math.round(name.getBoundingClientRect().height / lh),
          textW: name.getBoundingClientRect().width,
          ctrlW: ctrl ? ctrl.getBoundingClientRect().width : 0,
        });
      }
      return out;
    });
    expect(rows.length).toBeGreaterThan(10);
    const squeezed = rows.filter((r) => r.lines > 2 || (r.ctrlW > 0 && r.textW < r.ctrlW));
    expect(squeezed, 'no label wraps past two lines or is narrower than its control').toEqual([]);
  });
});

// ---- Canvas menu quick controls (HDR-30, HDR-32) ----------------------------------

test.describe('canvas menu quick controls', () => {
  test('zoom out, the current zoom that resets it, and zoom in', async ({ page }) => {
    await start(page);
    await id(page, 'canvas-menu-toggle').click();
    await expectInside(page, '[data-testid="canvas-menu"]', 'canvas menu');
    await expect(id(page, 'cm-zoom-out')).toHaveAttribute('aria-label', 'Zoom out');
    await expect(id(page, 'cm-zoom-reset')).toHaveAttribute('aria-label', 'Reset Zoom');
    await expect(id(page, 'cm-zoom-in')).toHaveAttribute('aria-label', 'Zoom in');
    await expect(id(page, 'cm-zoom-reset')).toHaveText('100%');
    await expect(id(page, 'cm-zoom-out')).toHaveAttribute('title', 'Zoom out');
    await expect(id(page, 'cm-zoom-in')).toHaveAttribute('title', 'Zoom in');
    await expect(id(page, 'cm-zoom-reset')).toHaveAttribute('title', 'Reset Zoom');

    // One tenth per press, as on desktop. The menu stays open for the next press.
    const value = id(page, 'cm-zoom-reset');
    await id(page, 'cm-zoom-in').click();
    await expect(value).toHaveText('110%');
    await id(page, 'cm-zoom-in').click();
    await expect(value).toHaveText('121%');
    await id(page, 'cm-zoom-out').click();
    await expect(value).toHaveText('110%');
    await value.click();
    await expect(value).toHaveText('100%');
    await page.keyboard.press('Escape');
  });

  test('fixed-size page actions are enabled only in the fixed-size layout', async ({ page }) => {
    const problems = await start(page);
    // A new document has the infinite layout (the engine's default): the page actions are shown disabled.
    await id(page, 'canvas-menu-toggle').click();
    await expect(id(page, 'cm-add-page')).toBeDisabled();
    await expect(id(page, 'cm-remove-page')).toBeDisabled();
    await expect(id(page, 'cm-resize-fit')).toBeDisabled();
    await expect(id(page, 'cm-zoom-in')).toBeEnabled();
    await page.keyboard.press('Escape');
    // The fixed-size layout enables them.
    await ensureSidebar(page);
    await id(page, 'sidebar-tab-settings').click();
    await id(page, 'layout-select').selectOption('fixed_size');
    await expect(id(page, 'layout-select')).toHaveValue('fixed_size');
    await closeSidebar(page);
    await id(page, 'canvas-menu-toggle').click();
    await expect(id(page, 'cm-remove-page')).toHaveAttribute('aria-label', 'Remove Page');
    await expect(id(page, 'cm-add-page')).toHaveAttribute('aria-label', 'Add Page');
    await expect(id(page, 'cm-resize-fit')).toHaveAttribute('aria-label', 'Resize Document to Fit Content');
    await expect(id(page, 'cm-resize-fit')).toHaveAttribute('title', 'Resize Document to Fit Content. Available in Fixed-Size Document Layout.');
    await expect(id(page, 'cm-add-page')).toBeEnabled();
    await expect(id(page, 'cm-remove-page')).toBeEnabled();
    await expect(id(page, 'cm-resize-fit')).toBeEnabled();
    // Changing the layout marked the note as changed; nothing is on the undo stack yet.
    await expect(id(page, 'unsaved-dot')).toHaveCount(1);
    await expect(id(page, 'undo')).toBeDisabled();
    // Add Page adds a page to the document.
    await id(page, 'cm-add-page').click();
    await expect(id(page, 'undo')).toBeDisabled();
    // Remove Page takes the last page away again: the engine records it for undo.
    await id(page, 'cm-remove-page').click();
    await expect(id(page, 'undo')).toBeEnabled();
    // Resize to Fit Content runs in the fixed-size layout; the note is still usable.
    await id(page, 'cm-resize-fit').click();
    await page.keyboard.press('Escape');
    await expect(id(page, 'canvas-menu')).toHaveCount(0);
    await draw(page);
    await expect(id(page, 'undo')).toBeEnabled();

    // In another layout the page actions are shown disabled.
    await ensureSidebar(page);
    await id(page, 'sidebar-tab-settings').click();
    await id(page, 'layout-select').selectOption('semi_infinite');
    await expect(id(page, 'layout-select')).toHaveValue('semi_infinite');
    await closeSidebar(page);
    await id(page, 'canvas-menu-toggle').click();
    await expect(id(page, 'cm-add-page')).toBeDisabled();
    await expect(id(page, 'cm-remove-page')).toBeDisabled();
    await expect(id(page, 'cm-resize-fit')).toBeDisabled();
    // The zoom controls stay usable in every layout.
    await expect(id(page, 'cm-zoom-in')).toBeEnabled();
    await expect(id(page, 'cm-zoom-reset')).toBeEnabled();
    await expect(id(page, 'cm-zoom-out')).toBeEnabled();
    await page.keyboard.press('Escape');
    expect(problems).toEqual([]);
  });
});

// ---- Tabs reorder by drag (TAB-09) -------------------------------------------------

const tabOrder = (page: Page) =>
  page.locator('[data-testid="tabbar"] [role="tab"]').evaluateAll((els) => els.map((e) => (e as HTMLElement).dataset.testid!));

async function makeTabs(page: Page, extra: number): Promise<void> {
  for (let i = 0; i < extra; i += 1) {
    await id(page, 'new-tab').click();
    await expect(id(page, 'tabbar')).toBeVisible();
    // The new note's drawing area is ready before it takes input.
    await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
  }
}

test.describe('tab reorder by drag', () => {
  test('mouse: a drag moves a tab and the others make room; a click still selects', async ({ page }) => {
    const problems = await start(page);
    await makeTabs(page, 2);
    const before = await tabOrder(page);
    expect(before).toHaveLength(3);
    const first = (await page.locator(`[data-testid="${before[0]}"]`).boundingBox())!;
    const last = (await page.locator(`[data-testid="${before[2]}"]`).boundingBox())!;
    await page.mouse.move(first.x + first.width / 2, first.y + first.height / 2);
    await page.mouse.down();
    await page.mouse.move(first.x + first.width / 2 + 20, first.y + first.height / 2, { steps: 3 });
    // The dragged tab is marked and follows the pointer.
    const mark = page.locator('.tab.drag-source');
    await expect(mark).toBeVisible();
    const markBox = (await mark.boundingBox())!;
    expect(markBox.width).toBeGreaterThanOrEqual(2);
    expect(markBox.height).toBeGreaterThan(20);
    await page.mouse.move(last.x + last.width - 4, last.y + last.height / 2, { steps: 8 });
    await page.mouse.up();
    await expect(mark).toHaveCount(0);
    const after = await tabOrder(page);
    expect(after).toEqual([before[1], before[2], before[0]]);
    // The drag did not select the dragged tab; a click still selects.
    await expect(page.locator(`[data-testid="${after[0]}"]`)).toHaveAttribute('aria-selected', 'false');
    await page.locator(`[data-testid="${after[0]}"]`).click();
    await expect(page.locator(`[data-testid="${after[0]}"]`)).toHaveAttribute('aria-selected', 'true');
    // A tap (press and release without moving) selects as well.
    await page.locator(`[data-testid="${after[1]}"]`).click();
    await expect(page.locator(`[data-testid="${after[1]}"]`)).toHaveAttribute('aria-selected', 'true');
    // The menu entries stay for keyboard users and still move the tab.
    await id(page, `tab-menu-${after[1].replace('tab-', '')}`).click();
    await expect(id(page, 'tab-move-left')).toBeVisible();
    await expect(id(page, 'tab-move-right')).toBeVisible();
    await expect(id(page, 'tab-close')).toBeVisible();
    await id(page, 'tab-move-left').click();
    expect(await tabOrder(page)).toEqual([after[1], after[0], after[2]]);
    expect(problems).toEqual([]);
  });

  test('pen: a pen drag reorders tabs', async ({ page, context }) => {
    await start(page);
    await makeTabs(page, 2);
    const before = await tabOrder(page);
    const cdp = await context.newCDPSession(page);
    // Drag the last tab to the front with a pen pointer.
    const last = (await page.locator(`[data-testid="${before[2]}"]`).boundingBox())!;
    const cy = last.y + last.height / 2;
    const pen = (type: 'mousePressed' | 'mouseMoved' | 'mouseReleased', x: number, buttons: number) =>
      cdp.send('Input.dispatchMouseEvent', { type, x, y: cy, button: 'left', clickCount: 1, pointerType: 'pen', buttons });
    await pen('mousePressed', last.x + last.width / 2, 1);
    await pen('mouseMoved', last.x + last.width / 2 - 20, 1);
    await pen('mouseMoved', 20, 1);
    await expect(page.locator('.tab.drag-source')).toBeVisible();
    await pen('mouseReleased', 20, 0);
    await expect(page.locator('.tab.drag-source')).toHaveCount(0);
    expect(await tabOrder(page)).toEqual([before[2], before[0], before[1]]);
  });
});

// A touch project for the drag tests, on its own window size so the tab bar is wide enough.
test.describe('touch tab reorder', () => {
  test.use({ viewport: { width: 800, height: 1280 }, hasTouch: true });

  test.beforeEach(({ }, testInfo) => {
    test.skip(testInfo.project.name !== 'desktop-1280x800', 'the viewport and touch are set by the test');
  });

  test('touch: long press drags a tab; a quick swipe scrolls the bar', async ({ page, context }) => {
    await start(page);
    await makeTabs(page, 6);
    const before = await tabOrder(page);
    const cdp = await context.newCDPSession(page);
    const type = (t: 'touchStart' | 'touchMove' | 'touchEnd', x: number, y: number) =>
      cdp.send('Input.dispatchTouchEvent', { type: t, touchPoints: t === 'touchEnd' ? [] : [{ x, y }] });
    const first = (await page.locator(`[data-testid="${before[0]}"]`).boundingBox())!;
    const cy = first.y + first.height / 2;
    const scrollBefore = await id(page, 'tabbar').evaluate((el) => el.scrollLeft);
    await type('touchStart', first.x + 20, cy);
    for (let i = 1; i <= 10; i += 1) {
      await type('touchMove', first.x + 20 - i * 14, cy);
      await page.waitForTimeout(16);
    }
    await type('touchEnd', 0, 0);
    await page.waitForTimeout(400);
    const scrollAfter = await id(page, 'tabbar').evaluate((el) => el.scrollLeft);
    expect(scrollAfter, 'the tab bar scrolls by touch').toBeGreaterThan(scrollBefore);
    expect(await tabOrder(page)).toEqual(before);
    await id(page, 'tabbar').evaluate((el) => { el.scrollLeft = 0; });
    await page.waitForTimeout(150);
    const b = (await page.locator(`[data-testid="${before[0]}"]`).boundingBox())!;
    // Where the tabs are now; the finger travels to just before the middle of the third tab.
    const tabsNow = await page.locator('[data-testid="tabbar"] .tab').evaluateAll((els) =>
      els.map((e) => { const r = e.getBoundingClientRect(); return { x: r.x, w: r.width }; }),
    );
    const target = tabsNow[2]!;
    await type('touchStart', b.x + b.width / 2, cy);
    await page.waitForTimeout(480);
    await expect(page.locator('.tab.drag-source')).toBeVisible();
    const steps = 8;
    for (let i = 1; i <= steps; i += 1) {
      const x = b.x + b.width / 2 + ((target.x + target.w * 0.4 - (b.x + b.width / 2)) * i) / steps;
      await type('touchMove', x, cy);
      await page.waitForTimeout(16);
    }
    await type('touchEnd', 0, 0);
    await expect(page.locator('.tab.drag-source')).toHaveCount(0);
    // The first tab moved one place to the right.
    expect(await tabOrder(page)).toEqual([before[1], before[0], ...before.slice(2)]);
  });
});

// ---- Export preview with paging (DLG-54, DLG-63, DLG-64) ----------------------------

test.describe('export preview', () => {
  /** Two strokes far apart in a growing page: the export has more than one page. */
  async function multiPage(page: Page): Promise<void> {
    await ensureSidebar(page);
    await id(page, 'sidebar-tab-settings').click();
    await id(page, 'layout-select').selectOption('semi_infinite');
    await expect(id(page, 'layout-select')).toHaveValue('semi_infinite');
    await closeSidebar(page);
    for (let i = 0; i < 16; i += 1) await page.keyboard.press('Control+-');
    const box = (await stage(page).boundingBox())!;
    for (const y of [120, 640]) {
      await page.mouse.move(box.x + box.width / 2 - 60, box.y + y);
      await page.mouse.down();
      await page.mouse.move(box.x + box.width / 2 + 60, box.y + y + 10, { steps: 4 });
      await page.mouse.up();
      await page.waitForTimeout(150);
    }
  }

  test('a preview of the export is drawn; paging with previous, next, a page field and the count', async ({ page }) => {
    const problems = await start(page);
    await multiPage(page);
    await id(page, 'app-menu-toggle').click();
    await openSubmenu(page, 'menu-export-pages');
    await id(page, 'menu-export-pages').click();
    await expect(page.locator('[data-dialog="export-dialog"]')).toBeVisible();
    const image = id(page, 'export-preview-image');
    await expect(image).toBeVisible({ timeout: 20000 });
    expect(await image.getAttribute('src')).toMatch(/^blob:/);
    // The picture has real content and fits the preview area.
    const frame = (await id(page, 'export-preview-frame').boundingBox())!;
    const img = (await image.boundingBox())!;
    expect(img.width).toBeGreaterThan(20);
    expect(img.height).toBeGreaterThan(20);
    expect(img.width).toBeLessThanOrEqual(frame.width + 1);
    expect(img.height).toBeLessThanOrEqual(frame.height + 1);
    const natural = await image.evaluate((el) => ({ w: (el as HTMLImageElement).naturalWidth, h: (el as HTMLImageElement).naturalHeight }));
    expect(natural.w).toBeGreaterThan(0);

    // Paging controls: previous, Page field, count, next.
    await expect(id(page, 'export-preview-controls')).toBeVisible();
    const count = Number((await id(page, 'export-preview-count').textContent())!.trim());
    expect(Number.isInteger(count)).toBe(true);
    expect(count).toBeGreaterThan(1);
    const field = id(page, 'export-preview-page');
    await expect(field).toHaveValue('1');
    await expect(id(page, 'export-preview-page')).toHaveAttribute('aria-label', 'Page');
    await expect(id(page, 'export-preview-count')).toBeDisabled();
    await expect(id(page, 'export-preview-prev')).toBeDisabled();
    await expect(id(page, 'export-preview-next')).toBeEnabled();
    const src1 = await image.getAttribute('src');
    await id(page, 'export-preview-next').click();
    await expect(field).toHaveValue('2');
    await expect(image).toHaveAttribute('src', /blob:/);
    expect(await image.getAttribute('src')).not.toBe(src1);
    await expect(id(page, 'export-preview-prev')).toBeEnabled();
    await id(page, 'export-preview-prev').click();
    await expect(field).toHaveValue('1');
    await expect(id(page, 'export-preview-prev')).toBeDisabled();

    // The field takes a 1-based page number and rejects text it can not read.
    await field.fill(String(count));
    await expect(image).toHaveAttribute('alt', `Page ${count} of ${count}`);
    await expect(id(page, 'export-preview-next')).toBeDisabled();
    await field.fill('99');
    await expect(field).toHaveAttribute('aria-invalid', 'true');
    await expect(field).toHaveClass(/error/);
    // The page did not change for invalid input.
    await expect(image).toHaveAttribute('alt', `Page ${count} of ${count}`);
    await field.fill('abc');
    await expect(field).toHaveAttribute('aria-invalid', 'true');
    // Leaving the field puts the shown page back in it.
    await field.blur();
    await expect(field).toHaveValue(String(count));
    await expect(field).toHaveAttribute('aria-invalid', 'false');
    // A valid number changes the page.
    await field.fill('2');
    await expect(field).toHaveAttribute('aria-invalid', 'false');
    await expect(image).toHaveAttribute('alt', `Page 2 of ${count}`);
    await field.blur();

    // Changing an option redraws the preview after a short pause.
    const src2 = await image.getAttribute('src');
    expect(src2).toBeTruthy();
    await id(page, 'export-background').click();
    await expect(image).not.toHaveAttribute('src', src2!, { timeout: 15000 });
    await expect(image).toHaveAttribute('alt', `Page 2 of ${count}`);
    expect(problems).toEqual([]);
  });

  test('the document and selection dialogs show a preview too; one page has no paging controls', async ({ page }) => {
    const problems = await start(page);
    await draw(page);
    await id(page, 'app-menu-toggle').click();
    await openSubmenu(page, 'menu-export-doc');
    await id(page, 'menu-export-doc').click();
    await expect(id(page, 'export-preview-image')).toBeVisible({ timeout: 20000 });
    await expect(id(page, 'export-preview-controls')).toHaveCount(0);
    await page.keyboard.press('Escape');
    // The dialog stays usable and does not block while the preview is drawn.
    await expect(page.locator('[data-dialog="export-dialog"]')).toHaveCount(0);

    const box = (await stage(page).boundingBox())!;
    await useTool(page, 'selector');
    await page.mouse.move(box.x + box.width * 0.5 - 60, box.y + box.height * 0.4 - 50);
    await page.mouse.down();
    await page.mouse.move(box.x + box.width * 0.5 + 180, box.y + box.height * 0.4 + 80, { steps: 4 });
    await page.mouse.up();
    await id(page, 'app-menu-toggle').click();
    await openSubmenu(page, 'menu-export-sel');
    await expect(id(page, 'menu-export-sel')).toBeEnabled();
    await id(page, 'menu-export-sel').click();
    await expect(id(page, 'export-preview-image')).toBeVisible({ timeout: 20000 });
    await expect(id(page, 'export-preview-controls')).toHaveCount(0);
    expect(problems).toEqual([]);
  });
});

// ---- Developer mode, developer menu, donate (HDR-16, HDR-17, HDR-26, DLG-56, DLG-57) ----

test.describe('developer mode and donate', () => {
  test('the Donate entry opens the desktop address in a new tab', async ({ page, context }) => {
    await start(page);
    await id(page, 'app-menu-toggle').click();
    const donate = id(page, 'menu-donate');
    await expect(donate).toBeVisible();
    await expect(donate).toContainText('Donate');
    const [popup] = await Promise.all([
      context.waitForEvent('page', { timeout: 10000 }),
      donate.click(),
    ]);
    expect(popup.url()).toBe('https://rnote.flxzt.net/donate/');
    await popup.close();
  });

  test('Developer Mode shows the Developer Menu; engine state and config download as JSON', async ({ page }) => {
    const problems = await start(page);
    const downloads: Promise<{ name: string; text: string }>[] = [];
    page.on('download', (d) => {
      downloads.push(d.path().then((path) => ({ name: d.suggestedFilename(), text: readFileSync(path!, 'utf8') })));
    });
    // The developer entries are hidden until Developer Mode is on.
    await id(page, 'app-menu-toggle').click();
    await expect(id(page, 'menu-developer-mode')).toBeVisible();
    await expect(id(page, 'menu-developer-mode')).toHaveAttribute('aria-checked', 'false');
    await expect(id(page, 'menu-developer')).toHaveCount(0);
    await id(page, 'menu-developer-mode').click();
    await id(page, 'app-menu-toggle').click();
    await expect(id(page, 'menu-developer-mode')).toHaveAttribute('aria-checked', 'true');
    await openSubmenu(page, 'menu-export-state');
    await expect(id(page, 'menu-export-config')).toBeVisible();
    // Desktop's entries: Export Engine State, Export Engine Config, Visual Debugging.
    await expect(id(page, 'menu-export-state')).toContainText('Export Engine State');
    await expect(id(page, 'menu-export-config')).toContainText('Export Engine Config');
    await expect(id(page, 'menu-visual-debug')).toBeVisible();

    // Export Engine Config downloads the engine configuration as JSON.
    await id(page, 'menu-export-config').click();
    await expect.poll(() => downloads.length, { timeout: 10000 }).toBe(1);
    const config = await downloads[0]!;
    expect(config.name).toBe('New Document - engine config.json');
    const cfg = JSON.parse(config.text);
    expect(cfg.pens_config).toBeTruthy();
    expect(cfg.pens_config.brush_config.style).toBeTruthy();
    expect(cfg.pen_sounds).toBeDefined();

    // Export Engine State downloads the state as JSON.
    await id(page, 'app-menu-toggle').click();
    await openSubmenu(page, 'menu-export-state');
    await id(page, 'menu-export-state').click();
    await expect.poll(() => downloads.length, { timeout: 10000 }).toBe(2);
    const stateFile = await downloads[1]!;
    expect(stateFile.name).toBe('New Document - engine state.json');
    const state = JSON.parse(stateFile.text);
    expect(state.document).toBeTruthy();
    expect(state.document.format.width).toBeGreaterThan(0);
    expect(state.engine_config).toBeTruthy();
    expect(state.camera.zoom).toBeGreaterThan(0);

    // Visual Debugging toggles through the menu and Ctrl+Shift+V (only in Developer Mode).
    const visual = () => page.evaluate(() => (window as unknown as { __rnoteUi: { visualDebug: { v: boolean } } }).__rnoteUi.visualDebug.v);
    await id(page, 'app-menu-toggle').click();
    await openSubmenu(page, 'menu-visual-debug');
    await id(page, 'menu-visual-debug').click();
    expect(await visual()).toBe(true);
    await page.keyboard.press('Control+Shift+V');
    await expect.poll(visual).toBe(false);
    await page.keyboard.press('Control+Shift+V');
    await expect.poll(visual).toBe(true);

    // Turning Developer Mode off hides the developer entries and turns visual debugging off.
    await id(page, 'app-menu-toggle').click();
    await id(page, 'menu-developer-mode').click();
    await id(page, 'app-menu-toggle').click();
    await expect(id(page, 'menu-developer')).toHaveCount(0);
    expect(await visual()).toBe(false);
    // Ctrl+Shift+V does nothing without Developer Mode.
    await page.keyboard.press('Escape');
    await page.keyboard.press('Control+Shift+V');
    await page.waitForTimeout(200);
    expect(await visual()).toBe(false);
    expect(problems).toEqual([]);
  });
});

// ---- Overview pictures (TAB-07, TAB-08) ----------------------------------------------

test.describe('overview pictures', () => {
  test('every note shows a picture of its page, taken sharp at the card size; an empty note shows its page too', async ({ page }) => {
    const problems = await start(page);
    const shot = async (name: string) => {
      // Each note is open (and so pictured) once: the first note, then the second one.
      await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
      if (name === 'second') await draw(page, 40, 60);
      else await draw(page);
      // Wait until the drawing has reached the page and overlay canvases of the note's view
      await page.waitForFunction(() => document.querySelector('[data-active="true"]')?.getAttribute('data-ready') === 'true');
      await page.waitForTimeout(150);
    };
    await shot('first');
    await makeTabs(page, 1);
    await shot('second');
    await id(page, 'overview-toggle').click();
    await expect(id(page, 'overview')).toBeVisible();
    const cards = await page.locator('[data-testid^="overview-card-"]').count();
    expect(cards).toBe(2);
    // Both cards show a picture: the active one (taken right away) and the one kept from when it was open.
    await expect(page.locator('[data-testid^="overview-thumb-"] canvas')).toHaveCount(2, { timeout: 2000 });
    // The opening animation scales the active card from the page into its card: measure once it has settled
    await page.waitForTimeout(600);
    const sizes = await page.locator('[data-testid^="overview-thumb-"] canvas').evaluateAll((els) =>
      els.map((c) => {
        const canvas = c as HTMLCanvasElement;
        const r = canvas.getBoundingClientRect();
        const card = canvas.closest('.ov-thumb')!.getBoundingClientRect();
        // The picture has drawn something: not all pixels the same.
        const ctx = canvas.getContext('2d')!;
        const { data } = ctx.getImageData(0, 0, Math.min(canvas.width, 60), Math.min(canvas.height, 60));
        const seen = new Set<number>();
        for (let i = 0; i < data.length; i += 4) seen.add((data[i]! << 16) | (data[i + 1]! << 8) | data[i + 2]!);
        // How many pixels per CSS pixel of the card the picture's pixels go to (1 at devicePixelRatio 1)
        const scale = r.width / card.width;
        return { w: canvas.width, h: canvas.height, cw: r.width, ch: r.height, cardW: card.width, cardH: card.height, scale, colours: seen.size };
      }),
    );
    for (const s of sizes) {
      expect(s.w).toBeGreaterThan(10);
      expect(s.h).toBeGreaterThan(10);
      expect(s.colours).toBeGreaterThan(1);
      // Sharp: the picture has at least as many pixels as the card has device pixels, and fills the card (cropped, no inner frame).
      const dpr = await page.evaluate(() => devicePixelRatio);
      const cardPxW = s.cardW * Math.max(1, dpr);
      const cardPxH = s.cardH * Math.max(1, dpr);
      expect(s.w).toBeGreaterThanOrEqual(Math.floor(cardPxW) - 1);
      expect(s.h).toBeGreaterThanOrEqual(Math.floor(cardPxH) - 1);
      expect(s.scale).toBeGreaterThanOrEqual(0.999);
      expect(s.scale).toBeLessThanOrEqual(Math.max(1, dpr) + 0.01);
      expect(s.cw).toBeGreaterThanOrEqual(s.cardW - 1);
      expect(s.ch).toBeGreaterThanOrEqual(s.cardH - 1);
    }
    // A new empty note from the overview is shown as its page too: it becomes the active note and its picture is there at once.
    await id(page, 'overview-new').click();
    await expect(id(page, 'overview')).toHaveCount(0);
    await id(page, 'overview-toggle').click();
    await expect(id(page, 'overview')).toBeVisible();
    expect(await page.locator('[data-testid^="overview-card-"]').count()).toBe(3);
    await expect(page.locator('[data-testid^="overview-thumb-"] canvas')).toHaveCount(3, { timeout: 2000 });
    expect(problems).toEqual([]);
  });
});

// ---- Dragging a note from the notebook onto the page --------------------------------

test.describe('drag from the notebook onto the page', () => {
  test('the entry opens on the page and the list keeps no drop highlight', async ({ page }) => {
    const problems = await start(page);
    const saveAs = async (name: string) => {
      await id(page, 'app-menu-toggle').click();
      await id(page, 'menu-save-as').click();
      const dialog = page.locator('[data-dialog="save-dialog"]');
      await expect(dialog).toBeVisible();
      await id(page, 'save-name').fill(name);
      await id(page, 'save-notebook').click();
      await expect(dialog).toHaveCount(0, { timeout: 10000 });
      await ensureSidebar(page);
      await id(page, 'sidebar-tab-workspace').click();
      // Pick the notebook again so the list shows what was saved.
      await page.locator('[data-testid="workspace-list"] [role="option"][aria-selected="true"]').click();
      await expect(id(page, 'file-list')).toContainText(`${name}.rnote`);
      await closeSidebar(page);
    };
    // Two real notes in the notebook: "drag" and "other".
    await draw(page);
    await saveAs('drag');
    await id(page, 'new-tab').click();
    await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
    await draw(page);
    await saveAs('other');
    // Close "drag" again, so the drop of its entry opens it.
    const tabs = await tabOrder(page);
    await expect(page.locator('[data-testid="tabbar"] [role="tab"]')).toHaveCount(2);
    const dragTab = tabs[0]!;
    await id(page, `tab-close-${dragTab.replace('tab-', '')}`).click();
    await expect(id(page, 'tabbar')).toHaveCount(0);
    await expect(id(page, 'doc-title')).toHaveText('other');
    await ensureSidebar(page);
    await expect(id(page, 'entry-drag.rnote')).toBeVisible();
    await page.waitForTimeout(350);
    const row = (await id(page, 'entry-drag.rnote').boundingBox())!;
    const box = (await stage(page).boundingBox())!;
    // A real mouse drag from the list onto the page.
    await page.mouse.move(row.x + row.width / 2, row.y + row.height / 2);
    await page.mouse.down();
    await page.mouse.move(row.x + row.width / 2 + 12, row.y + row.height / 2, { steps: 3 });
    // Over the page the list is no drop target any more.
    await page.mouse.move(box.x + box.width * 0.6, box.y + box.height * 0.5, { steps: 12 });
    await page.waitForTimeout(150);
    expect(await page.locator('[data-testid="workspace-browser"] .droptarget').count(), 'no highlight while over the page').toBe(0);
    await page.mouse.up();
    // The note was opened on the page: its name is in the header now.
    await expect(id(page, 'doc-title')).toHaveText('drag', { timeout: 10000 });
    await page.waitForTimeout(300);
    // No drop highlight is left behind after the drop.
    expect(await page.locator('[data-testid="workspace-browser"] .droptarget').count(), 'no highlight after the drop').toBe(0);
    // The list still shows the note.
    await expect(id(page, 'file-list')).toContainText('drag.rnote');
    expect(problems).toEqual([]);
  });

  test('a drag that ends outside the list clears the highlight as well', async ({ page }) => {
    await start(page);
    await ensureSidebar(page);
    await id(page, 'sidebar-tab-workspace').click();
    await id(page, 'folder-menu-toggle').click();
    await id(page, 'new-note').click();
    await expect(id(page, 'file-list')).toContainText('note.rnote');
    const row = (await id(page, 'entry-note.rnote').boundingBox())!;
    const list = (await id(page, 'file-list').boundingBox())!;
    await page.mouse.move(row.x + row.width / 2, row.y + row.height / 2);
    await page.mouse.down();
    await page.mouse.move(row.x + row.width / 2 + 12, row.y + row.height / 2, { steps: 3 });
    // Over the list itself it is a drop target.
    await page.mouse.move(list.x + list.width / 2, list.y + 8, { steps: 4 });
    await page.waitForTimeout(100);
    expect(await page.locator('[data-testid="workspace-browser"] .droptarget').count()).toBeGreaterThan(0);
    // Leaving the list clears it before the drop (released on the header, where nothing accepts it).
    const header = (await id(page, 'headerbar').boundingBox())!;
    await page.mouse.move(header.x + header.width / 2, header.y + header.height / 2, { steps: 8 });
    await page.waitForTimeout(100);
    expect(await page.locator('[data-testid="workspace-browser"] .droptarget').count()).toBe(0);
    await page.mouse.up();
    await page.waitForTimeout(300);
    expect(await page.locator('[data-testid="workspace-browser"] .droptarget').count()).toBe(0);
  });
});
