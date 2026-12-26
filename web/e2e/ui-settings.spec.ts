// The settings page of the sidebar, used with the mouse and the keyboard and checked by the effect.

import { expect, test, type Page } from '@playwright/test';

type Json = Record<string, any>;
const id = (page: Page, name: string) => page.locator(`[data-testid="${name}"]`);

async function openSettings(page: Page): Promise<void> {
  if ((await id(page, 'sidebar').count()) === 0) await id(page, 'sidebar-toggle').click();
  await id(page, 'sidebar-tab-settings').click();
  await expect(id(page, 'settings-panel')).toBeVisible();
}

async function start(page: Page): Promise<string[]> {
  const problems: string[] = [];
  page.on('pageerror', (e) => problems.push(e.message));
  await page.goto('/');
  await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
  await openSettings(page);
  return problems;
}

const read = (page: Page, cell: 'config' | 'prefs' | 'document'): Promise<Json> =>
  page.evaluate((name) => (window as unknown as { __rnoteUi: Json }).__rnoteUi[name].v, cell);

/** Chooses from a list with the mouse. The entry has to be really visible at its place. */
async function choose(page: Page, list: string, option: string): Promise<void> {
  await id(page, `${list}-button`).scrollIntoViewIfNeeded();
  await id(page, `${list}-button`).click();
  const entry = id(page, `${list}-option-${option}`);
  await entry.scrollIntoViewIfNeeded();
  await page.waitForTimeout(200);
  const onTop = await entry.evaluate((el) => {
    const r = el.getBoundingClientRect();
    return el.contains(document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2));
  });
  expect(onTop, `${option} in ${list} is not cut off or covered`).toBe(true);
  await entry.click();
  await expect(id(page, `${list}-menu`)).toHaveCount(0);
}

async function type(page: Page, field: string, value: string): Promise<void> {
  await id(page, field).fill(value);
  await id(page, field).press('Enter');
}

test('has the groups and rows of desktop in their order', async ({ page }) => {
  await start(page);
  const groups = id(page, 'settings-panel').locator('.group-title');
  await expect(groups).toHaveText(['General', 'Page Format', 'Document', 'Button Shortcuts', 'Touch and Pen', 'Appearance']);
  await expect(id(page, 'settings-general').locator('.title')).toHaveText([
    'Autosave', 'Autosave Interval (secs)', 'Show Scrollbars', 'Optimize for E-Paper Displays', 'Inertial Touch Scrolling',
    'Regular Cursor', 'Show Drawing Cursor', 'Drawing Cursor',
  ]);
});

test('general: switches, the interval and the cursors', async ({ page }) => {
  const problems = await start(page);
  await id(page, 'setting-autosave').click();
  await expect(id(page, 'setting-autosave-interval')).toBeDisabled();
  await id(page, 'setting-autosave').click();
  await type(page, 'setting-autosave-interval', '6');
  await id(page, 'setting-autosave-interval-minus').click();
  expect((await read(page, 'prefs'))['autosaveIntervalSecs']).toBe(5);
  await expect(id(page, 'setting-autosave-interval-minus')).toBeDisabled();
  await id(page, 'setting-autosave-interval-plus').click();
  expect((await read(page, 'prefs'))['autosaveIntervalSecs']).toBe(6);

  await id(page, 'setting-epaper').click();
  expect((await read(page, 'config'))['optimize_epd']).toBe(true);
  await id(page, 'setting-inertial').click();
  expect((await read(page, 'prefs'))['inertialScrolling']).toBe(false);

  await id(page, 'setting-regular-cursor').click();
  await expect(page.locator('[data-testid^="setting-regular-cursor-option-"]')).toHaveCount(18);
  await id(page, 'setting-regular-cursor-option-dot-large').click();
  expect((await read(page, 'prefs'))['regularCursor']).toBe('dot-large');
  await id(page, 'setting-show-drawing-cursor').click();
  await expect(id(page, 'setting-drawing-cursor')).toBeDisabled();
  expect(problems).toEqual([]);
});

test('the scrollbars show and move the visible part, and draw nothing', async ({ page }) => {
  await start(page);
  await expect(id(page, 'scrollbars')).toHaveCount(0);
  await id(page, 'setting-show-scrollbars').click();
  await choose(page, 'layout-select', 'fixed_size');
  const close = id(page, 'sidebar-close');
  await ((await close.count()) > 0 ? close : id(page, 'sidebar-toggle')).click();
  await expect(id(page, 'sidebar')).toHaveCount(0);
  for (let i = 0; i < 6; i += 1) await page.keyboard.press('Control++');
  const thumb = id(page, 'scrollbar-vertical-thumb');
  await expect(thumb).toBeVisible();
  const before = (await thumb.boundingBox())!;
  const x = before.x + before.width / 2;
  const y = before.y + before.height / 2;
  const down = (await id(page, 'scrollbar-vertical').boundingBox())!;
  await page.mouse.move(x, y);
  await page.mouse.down();
  await page.mouse.move(x, Math.min(y + 120, down.y + down.height - 4), { steps: 6 });
  await page.mouse.up();
  expect((await thumb.boundingBox())!.y).toBeGreaterThan(before.y + 30);
  await expect(id(page, 'undo')).toBeDisabled();
});

test('page format: only Apply changes the page, and units follow the dpi', async ({ page }) => {
  await start(page);
  const width = async () => (await read(page, 'document'))['format'].width as number;
  const original = await width();
  await choose(page, 'format-select', 'a4');
  await expect(id(page, 'format-width')).toBeDisabled();
  expect(await width()).toBeCloseTo(original, 0);
  await id(page, 'format-revert').click();
  await choose(page, 'format-select', 'a4');
  await id(page, 'format-apply').click();
  expect(await width()).toBeCloseTo((210 / 25.4) * 96, 0);
  await id(page, 'orientation-landscape').click();
  await id(page, 'format-apply').click();
  expect(await width()).toBeCloseTo((297 / 25.4) * 96, 0);
  await type(page, 'format-dpi', '192');
  await id(page, 'format-apply').click();
  expect(await width()).toBeCloseTo((297 / 25.4) * 192, 0);
});

test('presets are restored, and used for new notes that stay unchanged', async ({ page }) => {
  await start(page);
  await choose(page, 'format-select', 'a5');
  await id(page, 'format-apply').click();
  await id(page, 'format-save-preset').click();
  await choose(page, 'pattern-select', 'grid');
  await id(page, 'doc-save-preset').click();
  await choose(page, 'pattern-select', 'lines');
  await id(page, 'doc-restore-preset').click();
  expect((await read(page, 'document'))['background'].pattern).toBe('grid');

  await page.reload();
  await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
  await expect.poll(async () => (await read(page, 'document'))?.['background'].pattern).toBe('grid');
  expect((await read(page, 'document'))['format'].width).toBeCloseTo((148 / 25.4) * 96, 0);
});

test('document: which sizes a pattern uses, and its colours', async ({ page }) => {
  await start(page);
  for (const [pattern, w, h] of [['none', false, false], ['lines', false, true], ['grid', true, true], ['isometric_dots', false, true]] as const) {
    await choose(page, 'pattern-select', pattern);
    expect((await read(page, 'document'))['background'].pattern).toBe(pattern);
    await expect(id(page, 'pattern-size-w'))[w ? 'toBeEnabled' : 'toBeDisabled']();
    await expect(id(page, 'pattern-height'))[h ? 'toBeEnabled' : 'toBeDisabled']();
  }
  await choose(page, 'pattern-select', 'grid');
  await type(page, 'pattern-size-w', '20');
  expect((await read(page, 'document'))['background'].pattern_size[0]).toBeCloseTo(20, 3);
  const color = (await read(page, 'document'))['background'].color;
  await id(page, 'invert-colors').click();
  expect((await read(page, 'document'))['background'].color).not.toEqual(color);
  await id(page, 'bg-color').click();
  await expect(page.locator('[data-dialog="color-dialog"]')).toBeVisible();
  await page.keyboard.press('Escape');
  await id(page, 'show-borders').click();
  expect((await read(page, 'document'))['format'].show_borders).toBe(false);
});

test('button shortcuts: tool, all modes, and the second pen button', async ({ page }) => {
  await start(page);
  const action = async (key: string) => (await read(page, 'config'))['pens_config'].shortcuts[key].change_pen_style;
  await choose(page, 'shortcut-style-drawing_pad_button_1', 'eraser');
  await choose(page, 'shortcut-mode-drawing_pad_button_1', 'disabled');
  expect(await action('drawing_pad_button_1')).toEqual({ style: 'eraser', mode: 'disabled' });
  await expect(id(page, 'shortcut-mode-stylus_secondary_button-button')).toBeDisabled();
  await id(page, 'setting-second-button-moves-page').click();
  expect((await read(page, 'prefs'))['secondButtonMovesPage']).toBe(false);
  await choose(page, 'shortcut-mode-stylus_secondary_button', 'toggle');
  expect((await action('stylus_secondary_button')).mode).toBe('toggle');
});

test('a disabled shortcut does nothing', async ({ page }) => {
  await start(page);
  await choose(page, 'shortcut-mode-keyboard_ctrl_space', 'disabled');
  await page.keyboard.press('Escape');
  const close = id(page, 'sidebar-close');
  await ((await close.count()) > 0 ? close : id(page, 'sidebar-toggle')).click();
  await page.keyboard.press('Control+Space');
  await expect(id(page, 'tool-brush')).toHaveAttribute('aria-checked', 'true');
});

test('our own settings, and the colour scheme with the keyboard', async ({ page }) => {
  await start(page);
  for (const [name, pref] of [['touch-drawing', 'touchDrawing'], ['block-pinch', 'blockPinchZoom'], ['respect-borders', 'respectBorders']] as const) {
    const before = (await read(page, 'prefs'))[pref];
    await id(page, `setting-${name}`).click();
    expect((await read(page, 'prefs'))[pref]).toBe(!before);
  }
  await id(page, 'setting-snap').click();
  await id(page, 'setting-pen-sounds').click();
  const { snap_positions, pen_sounds } = await read(page, 'config');
  expect([snap_positions, pen_sounds]).toEqual([true, true]);
  await id(page, 'setting-theme-button').focus();
  await page.keyboard.press('ArrowDown');
  await page.keyboard.press('End');
  await page.keyboard.press('Enter');
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
  await id(page, 'setting-left-handed').click();
  await expect(id(page, 'sidebar')).toHaveClass(/right/);
});

test('fits narrow and wide sidebars', async ({ page }) => {
  await start(page);
  for (const width of [280, 384, 550]) {
    const over = await id(page, 'settings-panel').evaluate((panel, w) => {
      const el = panel as HTMLElement;
      el.style.width = `${w}px`;
      const right = el.getBoundingClientRect().right;
      return [...el.querySelectorAll('button, input, .title, .subtitle')].filter((e) => e.getBoundingClientRect().right > right).map((e) => e.outerHTML.slice(0, 90));
    }, width);
    expect(over, `${width} px`).toEqual([]);
  }
});
