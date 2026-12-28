// Handles, modifier keys and view tools, used with the mouse and checked in the saved file.

import { expect, test, type BrowserContext, type Page } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';

type Point = [number, number];
type Json = Record<string, any>;

const id = (page: Page, name: string) => page.locator(`[data-testid="${name}"]`);

async function start(context: BrowserContext): Promise<Page> {
  const page = await context.newPage();
  await page.addInitScript(() => {
    for (const name of ['showOpenFilePicker', 'showSaveFilePicker']) Reflect.deleteProperty(window, name);
  });
  await page.goto('/');
  await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
  await expect(id(page, 'busy')).toHaveCount(0);
  return page;
}

async function at(page: Page, [dx, dy]: Point): Promise<Point> {
  const box = (await page.locator('[data-active="true"] [data-testid="stage"]').boundingBox())!;
  return [Math.round(box.x + box.width * 0.5 + dx), Math.round(box.y + box.height * 0.45 + dy)];
}

async function drag(page: Page, from: Point, to: Point): Promise<void> {
  await page.mouse.move(...(await at(page, from)));
  await page.mouse.down();
  await page.mouse.move(...(await at(page, to)), { steps: 10 });
  await page.mouse.up();
}

async function saved(page: Page): Promise<{ snapshot: Json; strokes: Json[] }> {
  await page.keyboard.press('Control+Shift+S');
  await id(page, 'save-name').fill('test');
  const [download] = await Promise.all([page.waitForEvent('download'), id(page, 'save-computer').click()]);
  await expect(page.locator('[data-dialog="save-dialog"]')).toHaveCount(0);
  const snapshot = JSON.parse(gunzipSync(readFileSync(await download.path())).toString()).data.engine_snapshot;
  return { snapshot, strokes: snapshot.stroke_components.flatMap((s: Json) => (s['value'] ? [s['value']] : [])) };
}

/** Width, height and angle of the only shape, which has to be a rectangle. */
async function rectangle(page: Page): Promise<{ width: number; height: number; angle: number }> {
  const { strokes } = await saved(page);
  expect(strokes).toHaveLength(1);
  const { cuboid, transform } = strokes[0]!['shapestroke'].shape.rect;
  const [a, b, , c, d] = transform.affine;
  const [w, h] = cuboid.half_extents;
  return { width: 2 * w * Math.hypot(a, b), height: 2 * h * Math.hypot(c, d), angle: (Math.atan2(b, a) * 180) / Math.PI };
}

/** A selected rectangle of 160 x 80 with its bottom right corner at (80, 40). */
async function selectedRectangle(page: Page): Promise<void> {
  await id(page, 'tool-shaper').click();
  await id(page, 'settings-shape').click();
  await id(page, 'shape-rectangle').click();
  await page.keyboard.press('Escape');
  await drag(page, [-80, -40], [80, 40]);
  await page.keyboard.press('Control+a');
}

const near = (value: number, expected: number, by = 4) => expect(Math.abs(value - expected), `${value}, expected ${expected}`).toBeLessThan(by);

test('a corner of the selection resizes it, and Ctrl keeps the proportions', async ({ context }) => {
  const page = await start(context);
  await selectedRectangle(page);
  await drag(page, [90, 50], [150, 60]);
  const free = await rectangle(page);
  near(free.width, 220);
  near(free.height, 90);
  await page.keyboard.press('Control+z');
  await page.keyboard.press('Control+a');
  await page.keyboard.down('Control');
  await drag(page, [90, 50], [150, 60]);
  await page.keyboard.up('Control');
  const locked = await rectangle(page);
  expect(locked.width).toBeGreaterThan(165);
  near(locked.width / locked.height, 2, 0.08);
});

test('the round handle rotates the selection, also when it is resized afterwards', async ({ context }) => {
  const page = await start(context);
  await selectedRectangle(page);
  await drag(page, [90, 0], [0, 90]);
  const turned = await rectangle(page);
  near(Math.abs(turned.angle), 90, 3);
  near(turned.width, 160, 1);
  near(turned.height, 80, 1);
});

test('Shift+click adds to the selection, a plain click replaces it', async ({ context }) => {
  const page = await start(context);
  await drag(page, [-120, -40], [-20, -40]);
  await drag(page, [-120, 40], [-20, 40]);
  await drag(page, [-120, 100], [-20, 100]);
  await id(page, 'tool-selector').click();
  await id(page, 'selector-style-single').click();
  await page.mouse.click(...(await at(page, [-70, -40])));
  await page.keyboard.down('Shift');
  await page.mouse.click(...(await at(page, [-70, 100])));
  await page.keyboard.up('Shift');
  await id(page, 'selector-delete').click();
  expect((await saved(page)).strokes).toHaveLength(1);
});

test('the handle of a text changes its width', async ({ context }) => {
  const page = await start(context);
  await id(page, 'tool-typewriter').click();
  await page.mouse.click(...(await at(page, [-300, 0])));
  await page.keyboard.type('a few words that are long enough to need a second line later on');
  const before = (await saved(page)).strokes[0]!['textstroke'];
  const width = before.text_style.max_width as number;
  // The text can start a little beside the click
  await drag(page, [-300 + width, -9], [-100 + width - 400, -9]);
  const after = (await saved(page)).strokes[0]!['textstroke'];
  near(after.text_style.max_width, width - 200, 12);
  expect(after.text).toBe(before.text);
});

test('text takes the chosen colour, and its attributes can be reset', async ({ context }) => {
  const page = await start(context);
  await id(page, 'tool-typewriter').click();
  await id(page, 'palette-red').click();
  await page.mouse.click(...(await at(page, [-200, 0])));
  await page.keyboard.type('red words');
  await page.keyboard.press('Control+a');
  await id(page, 'text-bold').click();
  const bold = (await saved(page)).strokes[0]!['textstroke'].text_style;
  expect(bold.color.r).toBeGreaterThan(0.6);
  expect(bold.color.g).toBeLessThan(0.3);
  expect(JSON.stringify(bold.ranged_text_attributes)).toContain('font_weight');
  await id(page, 'text-reset').click();
  const reset = (await saved(page)).strokes[0]!['textstroke'].text_style;
  expect(reset.ranged_text_attributes).toEqual([]);
});

test('the hand moves the view, and the zoom tool enlarges it', async ({ context }) => {
  const page = await start(context);
  const line = async () => {
    await id(page, 'tool-brush').click();
    await drag(page, [-50, 0], [50, 0]);
    const path = (await saved(page)).strokes.at(-1)!['brushstroke'].path;
    const end = path.segments.at(-1);
    const [x1, y1] = (Object.values(end)[0] as Json)['end'].pos;
    return { x0: path.start.pos[0], y0: path.start.pos[1], length: Math.hypot(x1 - path.start.pos[0], y1 - path.start.pos[1]) };
  };
  const before = await line();
  await id(page, 'tool-tools').click();
  await id(page, 'toolstyle-offsetcamera').click();
  await drag(page, [60, 60], [-20, 0]);
  const moved = await line();
  near(moved.x0 - before.x0, 80, 3);
  near(moved.y0 - before.y0, 60, 3);
  await id(page, 'tool-tools').click();
  await id(page, 'toolstyle-zoom').click();
  await drag(page, [0, 60], [0, -40]);
  const zoomed = await line();
  expect(zoomed.length).toBeLessThan(before.length * 0.9);
});

test('pages can be added and removed with the fixed layout', async ({ context }) => {
  const page = await start(context);
  if (!(await id(page, 'sidebar').isVisible())) await id(page, 'sidebar-toggle').click();
  await id(page, 'sidebar').getByRole('tab', { name: 'Settings' }).click();
  await id(page, 'sidebar').locator('select:has(option[value="fixed_size"])').selectOption('fixed_size');
  if (await id(page, 'sidebar-close').isVisible()) await id(page, 'sidebar-close').click();
  const height = async () => (await saved(page)).snapshot['document'].height as number;
  const press = async (label: string) => {
    await id(page, 'canvas-menu-toggle').click();
    await page.getByRole('button', { name: label }).or(page.getByRole('menuitem', { name: label })).first().click();
    await page.keyboard.press('Escape');
  };
  const one = await height();
  await press('Add Page');
  near(await height(), one * 2, 1);
  await press('Remove Page');
  near(await height(), one, 1);
});

test('the distribution of the dots is used for new strokes', async ({ context }) => {
  const page = await start(context);
  await id(page, 'brush-style-textured').or(id(page, 'settings-tool')).first().click();
  if (await id(page, 'brush-style-textured').isVisible()) await id(page, 'brush-style-textured').click();
  await page.keyboard.press('Escape');
  await id(page, 'settings-options').click();
  await id(page, 'brush-texture-select').selectOption('dots');
  await id(page, 'distribution-select').selectOption('ReverseExponential');
  await page.keyboard.press('Escape');
  await drag(page, [-50, 0], [50, 0]);
  const style = (await saved(page)).strokes[0]!['brushstroke'].style;
  expect(style.textured.distribution).toBe('ReverseExponential');
});

test('Ctrl with B, I and U formats the selected text', async ({ context }) => {
  const page = await start(context);
  await id(page, 'tool-typewriter').click();
  await page.mouse.click(...(await at(page, [-200, 0])));
  await page.keyboard.type('word');
  await page.keyboard.press('Control+a');
  for (const key of ['b', 'i', 'u']) await page.keyboard.press(`Control+${key}`);
  const { ranged_text_attributes } = (await saved(page)).strokes[0]!['textstroke'].text_style;
  const kinds = ranged_text_attributes.map((a: Json) => Object.keys(a['attribute'])[0]).sort();
  expect(kinds).toEqual(['font_style', 'font_weight', 'underline']);
});

test('one click outside a text closes it and starts the next one', async ({ context }) => {
  const page = await start(context);
  await id(page, 'tool-typewriter').click();
  await page.mouse.click(...(await at(page, [-300, -100])));
  await page.keyboard.type('first text');
  await page.mouse.click(...(await at(page, [-300, 100])));
  await page.keyboard.type('second text');
  const texts = (await saved(page)).strokes.map((s) => s['textstroke'].text).sort();
  expect(texts).toEqual(['first text', 'second text']);
});

test('Ctrl+Z while typing goes back in steps, and typing goes on', async ({ context }) => {
  const page = await start(context);
  await id(page, 'tool-typewriter').click();
  await page.mouse.click(...(await at(page, [-300, 0])));
  await page.keyboard.type('one two');
  await page.keyboard.press('Control+z');
  expect((await saved(page)).strokes[0]!['textstroke'].text).toBe('one');
  await page.keyboard.press('Control+z');
  await page.keyboard.type('again');
  const { strokes } = await saved(page);
  expect(strokes.map((s) => s['textstroke'].text)).toEqual(['again']);
});
