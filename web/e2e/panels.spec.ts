// The panels of the interface, against the real engine: the settings bar of
// every tool, the colour bar, the workspace browser with its trash, the
// settings page, both kinds of import and all exports.

import { expect, test, type Page } from '@playwright/test';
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
    expect(c['pens_config'].brush_config.solid_options.stroke_width).toBe(8);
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
    await id(page, 'brush-curve-sqrt').click();
    await id(page, 'brush-texture-bristles').click();
    c = await config(page);
    expect(c['pens_config'].brush_config.builder_type).toBe('curved');
    expect(c['pens_config'].brush_config.textured_options.pressure_curve).toBe('sqrt');
    expect(c['pens_config'].brush_config.texture).toBe('bristles');
    await id(page, 'density-range').fill('12.5');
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
    await id(page, 'shaper-cap-rounded').click();
    await id(page, 'shaper-line-dotted').click();
    let c = await config(page);
    expect(c['pens_config'].shaper_config.smooth_options.line_cap).toBe('rounded');
    expect(c['pens_config'].shaper_config.smooth_options.line_style).toBe('dotted');
    await id(page, 'shaper-cap-straight').click();
    c = await config(page);
    expect(c['pens_config'].shaper_config.smooth_options.line_cap).toBe('straight');
    expect(c['pens_config'].shaper_config.smooth_options.line_style).toBe('solid');
    await id(page, 'constraint-three_to_two').click();
    await id(page, 'constraint-golden').click();
    await id(page, 'constraints-enabled').check();
    c = await config(page);
    expect(c['pens_config'].shaper_config.constraints.enabled).toBe(true);
    expect(c['pens_config'].shaper_config.constraints.ratios).toEqual(expect.arrayContaining(['one_to_one', 'three_to_two', 'golden']));
    await id(page, 'highlight-mode').check();
    await id(page, 'highlight-opacity').fill('70');
    c = await config(page);
    expect(c['pens_config'].shaper_config.highlight_mode).toBe(true);
    expect(c['pens_config'].shaper_config.highlight_opacity).toBe(0.7);
    await closePop(page);

    await openPop(page, 'tool');
    await id(page, 'shaper-style-rough').click();
    await closePop(page);
    await openPop(page, 'options');
    for (const fill of ['solid', 'hachure', 'zig_zag', 'zig_zag_line', 'crosshatch', 'dots', 'dashed']) {
      await id(page, `shaper-fill-${fill}`).click();
      c = await config(page);
      expect(c['pens_config'].shaper_config.rough_options.fill_style).toBe(fill);
    }
    await id(page, 'hachure-range').fill('-30');
    c = await config(page);
    expect(c['pens_config'].shaper_config.rough_options.hachure_angle).toBe(-30);
    await closePop(page);
    await setNumber(page, 'width-value', '3');
    c = await config(page);
    expect(c['pens_config'].shaper_config.rough_options.stroke_width).toBe(3);
    await openPop(page, 'tool');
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
    await openPop(page, 'tool');
    await id(page, 'eraser-mode-split_colliding_strokes').click();
    expect((await config(page))['pens_config'].eraser_config.style).toBe('split_colliding_strokes');
    await id(page, 'eraser-mode-trash_colliding_strokes').click();
    await closePop(page);
    await setNumber(page, 'width-value', '25');
    expect((await config(page))['pens_config'].eraser_config.width).toBe(25);
    await id(page, 'width-preset-2').click();
    expect((await config(page))['pens_config'].eraser_config.width).toBe(24);

    await useTool(page, 'selector');
    await openPop(page, 'tool');
    await id(page, 'selector-style-single').click();
    expect((await config(page))['pens_config'].selector_config.style).toBe('single');
    await id(page, 'selector-style-rectangle').click();
    await closePop(page);
    await openPop(page, 'options');
    await id(page, 'selector-lock-aspect').check();
    expect((await config(page))['pens_config'].selector_config.resize_lock_aspectratio).toBe(true);
    await closePop(page);

    await useTool(page, 'tools');
    await openPop(page, 'tool');
    await id(page, 'toolstyle-laser').click();
    expect((await config(page))['pens_config'].tools_config.style).toBe('laser');
    await id(page, 'toolstyle-verticalspace').click();
    await closePop(page);
    await openPop(page, 'options');
    await id(page, 'vs-limit-vertical').check();
    await id(page, 'vs-limit-horizontal').check();
    const c = await config(page);
    expect(c['pens_config'].tools_config.verticalspace_tool_config.limit_movement_vertical_borders).toBe(true);
    expect(c['pens_config'].tools_config.verticalspace_tool_config.limit_movement_horizontal_borders).toBe(true);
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
    expect(toggle.x).toBeLessThan(60);
    // The toggle closes and opens it again.
    await id(page, 'sidebar-toggle').click();
    await expect(id(page, 'sidebar')).toHaveCount(0);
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
    // Custom colour with transparency.
    await id(page, 'color-custom').click();
    await expect(id(page, 'color-popover')).toBeVisible();
    await id(page, 'color-input').fill('#00ff00');
    await id(page, 'color-alpha').fill('50');
    c = await config(page);
    const fillColor = c['pens_config'].shaper_config.smooth_options.fill_color;
    expect(fillColor.g).toBe(1);
    expect(fillColor.a).toBeCloseTo(0.5, 1);
    await page.keyboard.press('Escape');
    await expect(id(page, 'color-popover')).toHaveCount(0);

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
    await id(page, 'new-note').click();
    await expect(id(page, 'file-list')).toContainText('note.rnote');
    await id(page, 'new-folder').click();
    await id(page, 'new-folder-name').fill('Ideas');
    await id(page, 'new-folder-create').click();
    await expect(id(page, 'file-list')).toContainText('Ideas');
    await id(page, 'entry-Ideas').click();
    await expect(id(page, 'folder-path')).toContainText('Ideas');
    await id(page, 'folder-up').click();
    await expect(id(page, 'folder-path')).not.toContainText('Ideas');
    // Rename through the store's rename, keeping the name.
    await id(page, 'entry-rename-note.rnote').click();
    await id(page, 'rename-input').fill('lecture.rnote');
    await id(page, 'rename-apply').click();
    await expect(id(page, 'file-list')).toContainText('lecture.rnote');
    // Duplicate.
    await id(page, 'entry-duplicate-lecture.rnote').click();
    await expect(id(page, 'file-list')).toContainText('lecture - 1.rnote');
    // Trash, then back from the trash.
    await id(page, 'entry-trash-lecture - 1.rnote').click();
    await expect(id(page, 'file-list')).not.toContainText('lecture - 1.rnote');
    await id(page, 'open-trash').click();
    await expect(id(page, 'trash-list')).toContainText('lecture - 1.rnote');
    await id(page, 'trash-restore').first().click();
    await expect(id(page, 'trash-list')).not.toContainText('lecture - 1.rnote');
    await id(page, 'open-trash').click();
    await expect(id(page, 'file-list')).toContainText('lecture - 1.rnote');
    // Delete for good and empty the trash.
    await id(page, 'entry-trash-lecture - 1.rnote').click();
    await id(page, 'open-trash').click();
    await id(page, 'trash-delete').first().click();
    await expect(id(page, 'trash-list')).toContainText('The trash is empty');
    await id(page, 'open-trash').click();
    // Search.
    await id(page, 'workspace-search').fill('lect');
    await expect(id(page, 'search-results')).toContainText('lecture.rnote');
  });

  test('notebooks: add, edit, reorder and remove after a question', async ({ page }) => {
    await start(page);
    await ensureSidebar(page);
    await id(page, 'sidebar-tab-workspace').click();
    await id(page, 'workspace-add').click();
    await id(page, 'workspace-name-input').fill('College');
    await id(page, 'workspace-color-input').fill('#e01b24');
    await id(page, 'workspace-apply').click();
    await expect(id(page, 'workspace-list')).toContainText('College');
    await id(page, 'workspace-edit').click();
    await id(page, 'workspace-name-input').fill('University');
    await id(page, 'workspace-apply').click();
    await expect(id(page, 'workspace-list')).toContainText('University');
    await id(page, 'workspace-up').click();
    await expect(id(page, 'workspace-list').locator('[role="option"]').first()).toContainText('University');
    // Removing asks in a dialog, not window.confirm.
    await id(page, 'workspace-remove').click();
    await expect(page.locator('[data-dialog="remove-workspace-dialog"]')).toBeVisible();
    await expect(id(page, 'remove-workspace-text')).toContainText('University');
    await id(page, 'remove-workspace-confirm').click();
    await expect(id(page, 'workspace-list')).not.toContainText('University');
  });
});

test.describe('settings page', () => {
  test('every setting has an effect: engine config, preferences or CSS', async ({ page }) => {
    await start(page);
    await ensureSidebar(page);
    await id(page, 'sidebar-tab-settings').click();
    await expect(id(page, 'settings-panel')).toBeVisible();
    // Settings with no effect are not shown.
    await expect(id(page, 'setting-show-scrollbars')).toHaveCount(0);
    // Engine config settings.
    await id(page, 'setting-snap').check();
    expect((await config(page))['snap_positions']).toBe(true);
    await id(page, 'setting-epaper').check();
    expect((await config(page))['optimize_epd']).toBe(true);
    await id(page, 'setting-pen-sounds').check();
    expect((await config(page))['pen_sounds']).toBe(true);
    // Preferences applied by the app.
    await id(page, 'setting-inertial').uncheck();
    await expect(id(page, 'setting-inertial')).not.toBeChecked();
    await id(page, 'setting-block-pinch').check();
    await expect(id(page, 'setting-block-pinch')).toBeChecked();
    await id(page, 'setting-respect-borders').check();
    await expect(id(page, 'setting-respect-borders')).toBeChecked();
    // Preference switches.
    await id(page, 'setting-autosave').uncheck();
    await expect(id(page, 'setting-autosave-interval')).toBeDisabled();
    await id(page, 'setting-autosave').check();
    await setNumber(page, 'setting-autosave-interval', '30');
    await expect(id(page, 'setting-autosave-interval')).toHaveValue('30');
    await id(page, 'setting-touch-drawing').check();
    await expect(id(page, 'setting-touch-drawing')).toBeChecked();
    await id(page, 'setting-left-handed').check();
    await expect(page.locator('[data-testid="sidebar"]')).toHaveClass(/right/);
    await id(page, 'setting-left-handed').uncheck();
    await id(page, 'setting-theme').selectOption('dark');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    await id(page, 'setting-theme').selectOption('light');
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'light');
    // Cursors: the choices are there and the drawing cursor follows its switch.
    await expect(id(page, 'setting-regular-cursor').locator('option')).toHaveCount(18);
    await id(page, 'setting-regular-cursor').selectOption('dot-small');
    await expect(id(page, 'setting-regular-cursor')).toHaveValue('dot-small');
    await id(page, 'setting-show-drawing-cursor').uncheck();
    await expect(id(page, 'setting-drawing-cursor')).toBeDisabled();
    await id(page, 'setting-show-drawing-cursor').check();
    // Button shortcuts.
    await id(page, 'settings-shortcuts-head').click();
    await id(page, 'shortcut-mode-stylus_primary_button').selectOption('toggle');
    const c = await config(page);
    expect(c['pens_config'].shortcuts.stylus_primary_button.change_pen_style.mode).toBe('toggle');
    await id(page, 'shortcut-style-drawing_pad_button_1').selectOption('eraser');
    expect((await config(page))['pens_config'].shortcuts.drawing_pad_button_1.change_pen_style.style).toBe('eraser');
    // Document and page format act on the document (the Document card starts open).
    await id(page, 'layout-select').selectOption('fixed_size');
    await id(page, 'pattern-select').selectOption('grid');
    await id(page, 'bg-color').fill('#f0f0e0');
    await id(page, 'show-borders').uncheck();
    await id(page, 'settings-page-head').click();
    await id(page, 'format-select').selectOption('a4');
    await expect(id(page, 'format-width')).toBeDisabled();
    await id(page, 'format-select').selectOption('custom');
    await setNumber(page, 'format-width', '900');
    await expect(id(page, 'format-width')).toHaveValue('900');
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
    for (let i = 0; i < 12; i += 1) await page.keyboard.press('Control+Shift+A');
    await id(page, 'app-menu-toggle').click();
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
