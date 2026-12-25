// The app as a whole: every tool with real mouse and keyboard input, files and shortcuts. What was
// drawn is checked in the saved file. Settings and panels are covered by panels.spec.ts, notebooks
// and tabs by notes.spec.ts.

import { expect, test, type BrowserContext, type Page } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { gunzipSync } from 'node:zlib';

const EXAMPLE = fileURLToPath(new URL('../../docs/legacy-web/examples/example.rnote', import.meta.url));

const id = (page: Page, name: string) => page.locator(`[data-testid="${name}"]`);
const stage = (page: Page) => page.locator('[data-active="true"] [data-testid="stage"]');

async function start(context: BrowserContext): Promise<{ page: Page; problems: string[] }> {
  const page = await context.newPage();
  const problems: string[] = [];
  page.on('pageerror', (e) => problems.push(e.message));
  page.on('console', (m) => {
    if (m.type() === 'error') problems.push(m.text());
  });
  // Playwright only notices file dialogs some time after the first listener was added
  page.on('filechooser', () => {});
  // Native file dialogs can not be controlled, so use what browsers without them get
  await page.addInitScript(() => {
    for (const name of ['showOpenFilePicker', 'showSaveFilePicker']) Reflect.deleteProperty(window, name);
  });
  await page.goto('/');
  await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
  await expect(id(page, 'busy')).toHaveCount(0);
  return { page, problems };
}

/** A position in the middle of the page, away from all bars. */
async function at(page: Page, dx = 0, dy = 0): Promise<[number, number]> {
  const box = (await stage(page).boundingBox())!;
  return [box.x + box.width * 0.5 + dx, box.y + box.height * 0.45 + dy];
}

async function drag(page: Page, from: [number, number], to: [number, number]): Promise<void> {
  await page.mouse.move(...(await at(page, ...from)));
  await page.mouse.down();
  await page.mouse.move(...(await at(page, ...to)), { steps: 8 });
  await page.mouse.up();
}

type Stroke = Record<string, Record<string, unknown>>;

/** Save as a file and return the strokes in it. */
async function savedStrokes(page: Page): Promise<Stroke[]> {
  await page.keyboard.press('Control+Shift+S');
  await id(page, 'save-name').fill('test');
  const [download] = await Promise.all([page.waitForEvent('download'), id(page, 'save-computer').click()]);
  await expect(page.locator('[data-dialog="save-dialog"]')).toHaveCount(0);
  const file = JSON.parse(gunzipSync(readFileSync(await download.path())).toString()) as {
    data: { engine_snapshot: { stroke_components: { value: Stroke | null }[] } };
  };
  return file.data.engine_snapshot.stroke_components.flatMap(({ value }) => (value ? [value] : []));
}

const kinds = (strokes: Stroke[]) => strokes.map((s) => Object.keys(s)[0]).sort();

async function openFile(page: Page, name: string, buffer: Buffer): Promise<void> {
  const [chooser] = await Promise.all([page.waitForEvent('filechooser'), page.keyboard.press('Control+o')]);
  await chooser.setFiles({ name, mimeType: 'application/octet-stream', buffer });
}

test('starts without errors, and the number keys choose the tools', async ({ context }) => {
  const { page, problems } = await start(context);
  for (const [i, tool] of ['brush', 'shaper', 'typewriter', 'eraser', 'selector', 'tools'].entries()) {
    await page.keyboard.press(`Control+${i + 1}`);
    await expect(id(page, `tool-${tool}`)).toHaveAttribute('aria-checked', 'true');
  }
  // The number pad, with the key that browsers report while Num Lock is on
  await page.evaluate(() => window.dispatchEvent(new KeyboardEvent('keydown', { key: '2', code: 'Numpad2', ctrlKey: true, bubbles: true })));
  await expect(id(page, 'tool-shaper')).toHaveAttribute('aria-checked', 'true');
  expect(problems).toEqual([]);
});

test('draws, builds shapes and types, and all of it is in the saved file', async ({ context }) => {
  const { page, problems } = await start(context);
  await drag(page, [-120, -60], [-20, -40]);
  await id(page, 'tool-shaper').click();
  await drag(page, [20, -60], [100, 0]);
  await id(page, 'tool-typewriter').click();
  await page.mouse.click(...(await at(page, -100, 60)));
  await page.keyboard.type('Hi there, b and e');
  const strokes = await savedStrokes(page);
  expect(kinds(strokes)).toEqual(['brushstroke', 'shapestroke', 'textstroke']);
  expect(strokes.find((s) => s['textstroke'])!['textstroke']!['text']).toBe('Hi there, b and e');
  await expect(id(page, 'unsaved-dot')).toHaveCount(0);
  await expect(id(page, 'doc-title')).toContainText('test');
  expect(problems).toEqual([]);
});

test('an emoji is inserted where the user types, and typing goes on', async ({ context }) => {
  const { page, problems } = await start(context);
  await id(page, 'tool-typewriter').click();
  await page.mouse.click(...(await at(page, -60, 0)));
  await page.keyboard.type('ab');
  await id(page, 'emoji-button').click();
  await id(page, 'emoji-search').fill('rocket');
  await page.locator('[data-emoji="\u{1F680}"]').click();
  await expect(id(page, 'settings-pop-emoji')).toHaveCount(0);
  await page.keyboard.type('cd');
  const [text] = await savedStrokes(page);
  expect(text!['textstroke']!['text']).toBe('ab\u{1F680}cd');
  expect(problems).toEqual([]);
});

test('the buttons of the selector act on the selection', async ({ context }) => {
  const { page } = await start(context);
  await drag(page, [-100, -40], [0, -40]);
  await drag(page, [-100, 0], [0, 0]);
  await id(page, 'tool-selector').click();
  await id(page, 'selector-select-all').click();
  await id(page, 'selector-duplicate').click();
  expect(await savedStrokes(page)).toHaveLength(4);
  await id(page, 'selector-deselect-all').click();
  await id(page, 'selector-delete').click();
  expect(await savedStrokes(page)).toHaveLength(4);
  await id(page, 'selector-select-all').click();
  await id(page, 'selector-invert-color').click();
  const colors = (await savedStrokes(page)).map((s) => JSON.stringify(s['brushstroke']!['style']).match(/"stroke_color":\{[^}]*\}/)![0]);
  expect(colors.every((c) => /"r":1(\.0)?[,}]/.test(c)), colors.join()).toBe(true);
  await id(page, 'selector-delete').click();
  expect(await savedStrokes(page)).toHaveLength(0);
});

test('undo, redo, select all, copy, paste and delete work with the keyboard', async ({ context }) => {
  const { page } = await start(context);
  await drag(page, [-100, -40], [0, -40]);
  await drag(page, [-100, 0], [0, 0]);
  await page.keyboard.press('Control+z');
  await page.keyboard.press('Control+z');
  await expect(id(page, 'undo')).toBeDisabled();
  await page.keyboard.press('Control+Shift+Z');
  await page.keyboard.press('Control+y');
  await expect(id(page, 'redo')).toBeDisabled();
  await page.keyboard.press('Control+a');
  await expect(id(page, 'tool-selector')).toHaveAttribute('aria-checked', 'true');
  await page.keyboard.press('Control+c');
  await page.keyboard.press('Control+v');
  expect(await savedStrokes(page)).toHaveLength(4);
  // The pasted strokes are selected now
  await page.keyboard.press('Delete');
  expect(await savedStrokes(page)).toHaveLength(2);
});

test('the eraser removes only what it touches', async ({ context }) => {
  const { page } = await start(context);
  await drag(page, [-100, -60], [60, -60]);
  await drag(page, [-100, 40], [60, 40]);
  await id(page, 'tool-eraser').click();
  await drag(page, [-20, -90], [-20, -30]);
  expect(await savedStrokes(page)).toHaveLength(1);
});

test('the pressure of a pen ends up in the file', async ({ context }) => {
  const { page } = await start(context);
  const [x, y] = await at(page, -80, 0);
  await stage(page).evaluate((el, [x, y]) => {
    const send = (type: string, dx: number, pressure: number, buttons: number) =>
      el.dispatchEvent(
        new PointerEvent(type, {
          pointerId: 5, pointerType: 'pen', clientX: x! + dx, clientY: y!, pressure, buttons,
          button: type === 'pointermove' ? -1 : 0, bubbles: true, cancelable: true,
        }),
      );
    send('pointerdown', 0, 0.2, 1);
    for (let i = 1; i <= 20; i++) send('pointermove', i * 6, 0.2 + i * 0.03, 1);
    send('pointerup', 120, 0, 0);
  }, [x, y]);
  const [stroke] = await savedStrokes(page);
  const pressures = [...JSON.stringify(stroke!['brushstroke']!['path']).matchAll(/"pressure":([\d.]+)/g)].map((m) => Number(m[1]));
  expect(Math.min(...pressures)).toBeLessThan(0.3);
  expect(Math.max(...pressures)).toBeGreaterThan(0.6);
});

test('a damaged file shows a message and leaves the open note alone', async ({ context }) => {
  const { page } = await start(context);
  await drag(page, [-60, 0], [60, 0]);
  await openFile(page, 'broken.rnote', Buffer.from('not an rnote file'));
  await expect(page.getByText('broken.rnote could not be opened')).toBeVisible();
  await expect(id(page, 'tab-view')).toHaveCount(1);
  expect(await savedStrokes(page)).toHaveLength(1);
});

test('a real document opens and is saved completely', async ({ context }) => {
  const { page, problems } = await start(context);
  await openFile(page, 'example.rnote', readFileSync(EXAMPLE));
  await expect(id(page, 'doc-title')).toContainText('example');
  const strokes = await savedStrokes(page);
  expect(strokes).toHaveLength(572);
  expect(strokes.filter((s) => s['bitmapimage'])).toHaveLength(3);
  expect(problems).toEqual([]);
});

test('focus mode hides the bars, and drawing goes on', async ({ context }) => {
  const { page } = await start(context);
  await id(page, 'focus-toggle').click();
  await expect(id(page, 'toolbar')).toHaveCount(0);
  await expect(id(page, 'colorbar')).toHaveCount(0);
  await drag(page, [-60, 0], [60, 0]);
  await id(page, 'focus-exit').click();
  await expect(id(page, 'toolbar')).toBeVisible();
  await expect(id(page, 'undo')).toBeEnabled();
});
