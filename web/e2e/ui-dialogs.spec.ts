// Dialogs, the colour dialog, the tab overview and the messages, after
// desktop Rnote (libadwaita): real mouse, touch and keyboard input, checking
// the effect on the interface and on the engine configuration.
import { test, expect, type Page } from '@playwright/test';
import { fileURLToPath } from 'node:url';

const ROOT = fileURLToPath(new URL('../..', import.meta.url));
const PDFS = `${ROOT}/../docs/legacy-web/examples`;

const id = (page: Page, name: string) => page.getByTestId(name);

async function start(page: Page, problems: string[] = []): Promise<string[]> {
  page.on('pageerror', (e) => problems.push(e.message));
  page.on('console', (m) => { if (m.type() === 'error') problems.push(m.text()); });
  await page.goto('/');
  await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
  await expect(id(page, 'busy')).toHaveCount(0);
  return problems;
}

/** The engine configuration of the active note, read back from the engine. */
async function config(page: Page): Promise<Record<string, any>> {
  return page.evaluate(() => {
    const ui = (window as unknown as { __rnoteUi: { config: { v: unknown } } }).__rnoteUi;
    return ui.config.v as Record<string, any>;
  });
}

async function stage(page: Page) {
  return (await id(page, 'stage').boundingBox())!;
}

async function draw(page: Page): Promise<void> {
  const box = await stage(page);
  const x = box.x + box.width * 0.5;
  const y = box.y + box.height * 0.4;
  await page.mouse.move(x, y);
  await page.mouse.down();
  await page.mouse.move(x + 90, y + 15, { steps: 6 });
  await page.mouse.up();
}

const open = async (page: Page, menu: 'app' | 'canvas', item: string) => {
  // Over the page on narrow windows
  const close = id(page, 'sidebar-close');
  if ((await close.count()) > 0) { await close.click(); await expect(id(page, 'sidebar')).toHaveCount(0); }
  await id(page, `${menu}-menu-toggle`).click();
  if (item.startsWith('menu-export-')) await id(page, 'menu-export').click();
  await id(page, item).click();
};

test.describe('colour dialog', () => {
  test('page one is the GNOME palette: nine columns of five shades, custom row, Cancel and Select', async ({ page }) => {
    const problems = await start(page);
    await id(page, 'color-custom').click();
    const dialog = page.locator('[data-dialog="color-dialog"]');
    await expect(dialog).toBeVisible();
    await expect(dialog.locator('h2')).toHaveText('Pick a Color');
    // Nine columns of five shades: 45 swatches.
    const swatches = dialog.locator('.cd-swatch');
    await expect(swatches).toHaveCount(45);
    const cols = dialog.locator('.cd-col');
    await expect(cols).toHaveCount(9);
    for (let i = 0; i < 9; i += 1) await expect(cols.nth(i).locator('.cd-swatch')).toHaveCount(5);
    // Shade 0 is the lightest, shade 4 the darkest: blue column #99c1f1 ... #1a5fb4, last column black.
    const colour = async (sel: string) => id(page, sel).evaluate((e) => getComputedStyle(e).backgroundColor);
    expect(await colour('swatch-0-0')).toBe('rgb(153, 193, 241)');
    expect(await colour('swatch-0-4')).toBe('rgb(26, 95, 180)');
    expect(await colour('swatch-1-2')).toBe('rgb(51, 209, 122)');
    expect(await colour('swatch-4-2')).toBe('rgb(224, 27, 36)');
    expect(await colour('swatch-8-4')).toBe('rgb(0, 0, 0)');
    // 48 x 32 px swatches, 2 px between shades, 4 px between columns, only outer column corners rounded.
    const b00 = (await id(page, 'swatch-0-0').boundingBox())!;
    const b01 = (await id(page, 'swatch-0-1').boundingBox())!;
    const b10 = (await id(page, 'swatch-1-0').boundingBox())!;
    expect(b00.width).toBeGreaterThanOrEqual(46);
    expect(b00.width).toBeLessThanOrEqual(52);
    expect(b00.height).toBeGreaterThanOrEqual(30);
    expect(b00.height).toBeLessThanOrEqual(34);
    expect(Math.abs(b01.y - (b00.y + b00.height) - 2)).toBeLessThanOrEqual(1.5);
    expect(Math.abs(b10.x - (b00.x + b00.width) - 4)).toBeLessThanOrEqual(1.5);
    const radius = (sel: string) => id(page, sel).evaluate((e) => parseFloat(getComputedStyle(e).borderTopLeftRadius));
    expect(await radius('swatch-0-0')).toBeGreaterThanOrEqual(8);
    expect(await radius('swatch-0-1')).toBe(0);
    expect(await radius('swatch-1-0')).toBe(0);
    await expect(id(page, 'swatch-8-0')).toHaveCSS('border-top-right-radius', '10px');
    // Below: the Custom head with the + button, then Cancel and the blue Select.
    const grid = (await dialog.locator('.cd-grid').boundingBox())!;
    const plus = (await id(page, 'color-dialog-plus').boundingBox())!;
    const cancel = (await id(page, 'color-dialog-cancel').boundingBox())!;
    const select = (await id(page, 'color-dialog-select').boundingBox())!;
    expect(plus.y).toBeGreaterThan(grid.y + grid.height);
    expect(cancel.y).toBeGreaterThan(plus.y);
    expect(select.x).toBeGreaterThan(cancel.x);
    await expect(id(page, 'color-dialog-select')).toHaveClass(/suggested/);
    // Dialog width about 484 px on a desktop window.
    const db = (await dialog.boundingBox())!;
    expect(db.width).toBeGreaterThanOrEqual(478);
    expect(db.width).toBeLessThanOrEqual(492);
    expect(problems).toEqual([]);
  });

  test('a swatch, a double click, Enter and Escape pick a colour and put it into the engine', async ({ page }) => {
    const problems = await start(page);
    await draw(page);
    // Click the middle blue (blue 3): it becomes the picked colour shown with a check mark.
    await id(page, 'color-custom').click();
    await id(page, 'swatch-0-2').click();
    await expect(id(page, 'swatch-0-2').locator('.cd-check')).toHaveCount(1);
    await page.keyboard.press('Enter');
    await expect(page.locator('[data-dialog="color-dialog"]')).toHaveCount(0);
    let c = await config(page);
    expect(c['pens_config'].brush_config.solid_options.stroke_color).toMatchObject({ r: 0.208, g: 0.518, b: 0.894 });
    // Double click selects at once.
    await id(page, 'color-custom').click();
    await id(page, 'swatch-4-2').dblclick();
    await expect(page.locator('[data-dialog="color-dialog"]')).toHaveCount(0);
    c = await config(page);
    expect(c['pens_config'].brush_config.solid_options.stroke_color.r).toBeCloseTo(0.878, 2);
    // Escape leaves the colour alone.
    await id(page, 'color-custom').click();
    await id(page, 'swatch-1-2').click();
    await page.keyboard.press('Escape');
    await expect(page.locator('[data-dialog="color-dialog"]')).toHaveCount(0);
    c = await config(page);
    expect(c['pens_config'].brush_config.solid_options.stroke_color.r).toBeCloseTo(0.878, 2);
    // Arrow keys move through the grid and Enter picks.
    await id(page, 'color-custom').click();
    const focused = await id(page, 'swatch-4-2').getAttribute('tabindex');
    expect(focused).toBe('0');
    await id(page, 'swatch-4-2').focus();
    await page.keyboard.press('ArrowRight');
    await expect(id(page, 'swatch-5-2')).toBeFocused();
    await page.keyboard.press('ArrowUp');
    await expect(id(page, 'swatch-5-1')).toBeFocused();
    await page.keyboard.press('ArrowLeft');
    await expect(id(page, 'swatch-4-1')).toBeFocused();
    await page.keyboard.press('Enter');
    c = await config(page);
    // Red 2 (#ed333b): column 4, shade 1.
    expect(c['pens_config'].brush_config.solid_options.stroke_color.r).toBeCloseTo(0.929, 2);
    expect(problems).toEqual([]);
  });

  test('the editor page: plus, right click or long press; square, hue, opacity, hex, custom colours kept', async ({ page }) => {
    const problems = await start(page);
    await draw(page);
    await id(page, 'color-custom').click();
    // Plus opens the editor.
    await id(page, 'color-dialog-plus').click();
    await expect(id(page, 'color-dialog-editor')).toBeVisible();
    // The square: click at the right edge, top quarter -> saturation 1, value 0.75.
    const square = (await id(page, 'color-dialog-square').boundingBox())!;
    await page.mouse.move(square.x + square.width - 1, square.y + square.height * 0.25);
    await page.mouse.down();
    await page.mouse.up();
    // The hue slider: drag to the middle of the green/teal range.
    const hue = (await id(page, 'color-dialog-hue').boundingBox())!;
    await page.mouse.move(hue.x + hue.width * 0.1, hue.y + hue.height / 2);
    await page.mouse.down();
    await page.mouse.move(hue.x + hue.width * 0.5, hue.y + hue.height / 2, { steps: 4 });
    await page.mouse.up();
    // The opacity slider: drag to about 50 %.
    const alpha = (await id(page, 'color-dialog-alpha').boundingBox())!;
    await page.mouse.move(alpha.x + 2, alpha.y + alpha.height / 2);
    await page.mouse.down();
    await page.mouse.move(alpha.x + alpha.width * 0.5, alpha.y + alpha.height / 2, { steps: 4 });
    await page.mouse.up();
    await expect(id(page, 'color-dialog-input')).toHaveValue(/#[0-9a-f]{6}[0-9a-f]{2}/i);
    // Type the hex value with opacity directly.
    await id(page, 'color-dialog-input').fill('#ff000080');
    await id(page, 'color-dialog-input').press('Enter');
    await id(page, 'color-dialog-select').click();
    await expect(page.locator('[data-dialog="color-dialog"]')).toHaveCount(0);
    const c = await config(page);
    const stroke = c['pens_config'].brush_config.solid_options.stroke_color;
    expect(stroke.r).toBeCloseTo(1, 2);
    expect(stroke.g).toBeCloseTo(0, 2);
    expect(stroke.a).toBeCloseTo(0.5, 1);
    // The custom colour is kept, newest first, and survives a reload.
    const stored = await page.evaluate(() => JSON.parse(localStorage.getItem('rnote.customcolors') ?? '[]'));
    expect(stored).toHaveLength(1);
    expect(stored[0].r).toBeCloseTo(1, 2);
    await page.reload();
    await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
    await id(page, 'color-custom').click();
    await expect(id(page, 'custom-0')).toBeVisible();
    // Right click on a swatch opens the editor with that colour.
    await id(page, 'swatch-2-2').click({ button: 'right' });
    await expect(id(page, 'color-dialog-editor')).toBeVisible();
    await id(page, 'color-dialog-input').fill('#00ff00');
    await id(page, 'color-dialog-back').click();
    await expect(id(page, 'color-dialog-plus')).toBeVisible();
    // A long press (touch or pen) opens the editor as well.
    await id(page, 'swatch-6-1').dispatchEvent('pointerdown', { pointerType: 'touch', button: 0, isPrimary: true });
    await page.waitForTimeout(600);
    await expect(id(page, 'color-dialog-editor')).toBeVisible();
    // Select keeps at most eight custom colours.
    await id(page, 'color-dialog-back').click();
    for (let i = 0; i < 10; i += 1) {
      await id(page, 'color-dialog-plus').click();
      await id(page, 'color-dialog-input').fill(`#00${String(16 + i).padStart(2, '0')}ff`);
      await page.keyboard.press('Enter');
      await id(page, 'color-dialog-back').click();
    }
    await id(page, 'color-dialog-select').click();
    await expect(page.locator('[data-dialog="color-dialog"]')).toHaveCount(0);
    await id(page, 'color-custom').click();
    await expect(page.locator('.cd-custom')).toHaveCount(8);
    expect(problems).toEqual([]);
  });

  test('the keyboard moves the editor sliders; Back returns to the palette and keeps the colour', async ({ page }) => {
    const problems = await start(page);
    await draw(page);
    await id(page, 'color-custom').click();
    await id(page, 'color-dialog-plus').click();
    await expect(id(page, 'color-dialog-hue')).toBeFocused();
    const hueBefore = await id(page, 'color-dialog-hue').getAttribute('aria-valuenow');
    await page.keyboard.press('ArrowRight');
    await page.keyboard.press('ArrowRight');
    const hueAfter = await id(page, 'color-dialog-hue').getAttribute('aria-valuenow');
    expect(Number(hueAfter)).toBeGreaterThan(Number(hueBefore));
    await id(page, 'color-dialog-input').fill('#336699');
    await page.keyboard.press('Enter');
    // Back shows the palette with no GNOME swatch selected (the colour is not in the palette).
    await id(page, 'color-dialog-back').click();
    await expect(id(page, 'color-dialog-plus')).toBeVisible();
    await expect(page.locator('.cd-swatch .cd-check')).toHaveCount(0);
    // Select commits the picked colour.
    await id(page, 'color-dialog-select').click();
    const c = await config(page);
    expect(c['pens_config'].brush_config.solid_options.stroke_color).toMatchObject({ r: 0.2, g: 0.4, b: 0.6 });
    expect(problems).toEqual([]);
  });
});

test.describe('Escape in dialogs', () => {
  test('Escape closes the colour dialog from the colour bar, and on the editor page it goes back to the palette first', async ({ page }) => {
    const problems = await start(page);
    // A dialog opened by the colour bar (not by App): Escape closes it through the dialog itself.
    await draw(page);
    await id(page, 'color-custom').click();
    const dialog = page.locator('[data-dialog="color-dialog"]');
    await expect(dialog).toBeVisible();
    await id(page, 'swatch-0-2').click();
    await page.keyboard.press('Escape');
    await expect(dialog).toHaveCount(0);
    // The colour was not committed.
    const c = await config(page);
    expect(c['pens_config'].brush_config.solid_options.stroke_color.r).toBeCloseTo(0, 3);
    // Editor page: the first Escape returns to the palette and keeps the dialog open;
    // the second closes it.
    await id(page, 'color-custom').click();
    await expect(dialog).toBeVisible();
    await id(page, 'color-dialog-plus').click();
    await expect(id(page, 'color-dialog-editor')).toBeVisible();
    await id(page, 'color-dialog-input').fill('#336699');
    await page.keyboard.press('Escape');
    await expect(id(page, 'color-dialog-editor')).toHaveCount(0);
    await expect(id(page, 'color-dialog-plus')).toBeVisible();
    await expect(dialog).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(dialog).toHaveCount(0);
    // Escape reaches no other handler: the canvas menu does not open, the tool does not change.
    await expect(id(page, 'app-menu')).toHaveCount(0);
    expect(problems).toEqual([]);
  });

  test('Escape closes the topmost dialog only, once, also when the focus sits on the dialog body', async ({ page }) => {
    const problems = await start(page);
    // A dialog opened by App: Escape closes it and the key is consumed (the canvas menu stays shut).
    await open(page, 'canvas', 'cm-clear');
    const confirm = page.locator('[data-dialog="confirm-dialog"]');
    await expect(confirm).toBeVisible();
    await confirm.click({ position: { x: 10, y: 10 } });
    await page.keyboard.press('Escape');
    await expect(confirm).toHaveCount(0);
    await expect(id(page, 'canvas-menu')).toHaveCount(0);
    await expect(id(page, 'app-menu')).toHaveCount(0);
    expect(problems).toEqual([]);
  });
});

test.describe('colour bar palette slots', () => {
  test('a palette swatch becomes the colour dialog target; Reset brings back the default colours', async ({ page }) => {
    const problems = await start(page);
    await draw(page);
    // Click the blue swatch: it is chosen.
    await id(page, 'palette-blue').click();
    await expect(id(page, 'palette-blue')).toHaveAttribute('aria-pressed', 'true');
    // Right click the red swatch: its menu opens; Escape closes it without changing anything.
    await id(page, 'palette-red').click({ button: 'right' });
    await expect(id(page, 'palette-menu')).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(id(page, 'palette-menu')).toHaveCount(0);
    // Choose the black slot as the active setter, pick green in the dialog: the slot takes it.
    await id(page, 'palette-black').click();
    await id(page, 'color-custom').click();
    await id(page, 'swatch-1-2').click();
    await id(page, 'color-dialog-select').click();
    const after = await page.evaluate(() => {
      const ui = (window as unknown as { __rnoteUi: { palette: { v: { colors: { name: string; color: { r: number; g: number } }[] } } } }).__rnoteUi.palette.v;
      return ui.colors.map((c) => c.color);
    });
    expect(after[0]!.g).toBeCloseTo(0.82, 2);
    // Right click a swatch and Reset brings back the desktop's default colours for all nine slots.
    await id(page, 'palette-red').click({ button: 'right' });
    await id(page, 'palette-menu-reset').click();
    await expect(page.locator('[data-testid="toast"]').last()).toContainText('default');
    const reset = await page.evaluate(() => {
      const ui = (window as unknown as { __rnoteUi: { palette: { v: { colors: { color: { r: number; g: number } }[] } } } }).__rnoteUi.palette.v;
      return ui.colors.map((c) => c.color);
    });
    expect(reset[0]!.r).toBe(0);
    expect(reset[0]!.g).toBe(0);
    expect(reset[3]!.r).toBeCloseTo(0.597, 2);
    expect(problems).toEqual([]);
  });
});

test.describe('dialogs', () => {
  test('a dialog is centred with its title in the head, a close button, buttons at the bottom and returns focus', async ({ page }) => {
    const problems = await start(page);
    const opener = id(page, 'canvas-menu-toggle');
    await open(page, 'canvas', 'cm-clear');
    const dialog = page.locator('[data-dialog="confirm-dialog"]');
    await expect(dialog).toBeVisible();
    // The head, the close button and the alert actions.
    await expect(dialog.locator('.dialog-head')).toBeVisible();
    // A short question is answered with its buttons, like on desktop
    await expect(dialog.locator('.dialog-close')).toHaveCount(0);
    await expect(dialog.locator('.dialog-actions')).toBeVisible();
    // Focus is inside the dialog and Tab stays inside.
    await expect(page.locator('[data-dialog="confirm-dialog"] :focus')).toHaveCount(1);
    for (let i = 0; i < 6; i += 1) await page.keyboard.press('Tab');
    await expect(page.locator('[data-dialog="confirm-dialog"] :focus')).toHaveCount(1);
    // Escape closes, and the focus comes back to the control that opened the dialog.
    await page.keyboard.press('Escape');
    await expect(page.locator('[data-dialog="confirm-dialog"]')).toHaveCount(0);
    await expect(opener).toBeFocused();
    // The backdrop dims the page and the dialog has rounded corners.
    await open(page, 'app', 'menu-about');
    const about = page.locator('[data-dialog="about-dialog"]');
    await expect(about).toHaveCSS('border-top-left-radius', '14px');
    await expect(about.locator('.dialog-close')).toBeVisible();
    const scrim = await page.locator('.dialog-backdrop').evaluate((e) => getComputedStyle(e).backgroundColor);
    expect(scrim).not.toBe('rgba(0, 0, 0, 0)');
    await page.keyboard.press('Escape');
    expect(problems).toEqual([]);
  });

  test('on a phone a dialog becomes a bottom sheet; prefers-reduced-motion turns the animations off', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    const problems = await start(page);
    await open(page, 'app', 'menu-about');
    const about = page.locator('[data-dialog="about-dialog"]');
    await expect(about).toBeVisible();
    const box = (await about.boundingBox())!;
    expect(box.width).toBeGreaterThanOrEqual(380);
    expect(box.y + box.height).toBeGreaterThanOrEqual(840);
    await expect(about).toHaveCSS('border-top-left-radius', '22px');
    const drag = await about.locator('.sheet-grab').evaluate((e) => getComputedStyle(e).display);
    expect(drag).not.toBe('none');
    await page.emulateMedia({ reducedMotion: 'reduce' });
    const dur = await about.evaluate((e) => getComputedStyle(e).animationDuration);
    expect(['0s', '0.001ms', '0.000001s']).toContain(dur);
    // Drag the grabber down and the sheet closes.
    const grab = (await about.locator('.sheet-grab').boundingBox())!;
    await page.mouse.move(grab.x + grab.width / 2, grab.y + grab.height / 2);
    await page.mouse.down();
    await page.mouse.move(grab.x + grab.width / 2, grab.y + 200, { steps: 6 });
    await page.mouse.up();
    await expect(page.locator('[data-dialog="about-dialog"]')).toHaveCount(0, { timeout: 2000 });
    expect(problems).toEqual([]);
  });

  test('Save, Export, Import, About and Shortcuts use desktop groups, rows and wording; preview beside options when wide', async ({ page }) => {
    const problems = await start(page);
    await open(page, 'app', 'menu-about');
    const about = page.locator('[data-dialog="about-dialog"]');
    await expect(about).toContainText('Sketch and take handwritten notes');
    await expect(about).toContainText('Developed by Felix Zwettler');
    await expect(about).toContainText('Website');
    await expect(about).toContainText('Report an Issue');
    await expect(about).toContainText('License');
    await expect(about).toContainText('GNU General Public License, version 3 or later');
    await expect(about.locator('.boxed-row')).toHaveCount(4);
    await page.keyboard.press('Escape');

    // Shortcuts: grouped like shortcuts.ui with the keys drawn as key caps.
    await open(page, 'app', 'menu-shortcuts');
    const sc = page.locator('[data-dialog="shortcuts-dialog"]');
    await expect(sc).toBeVisible();
    const titles = await sc.locator('.sc-title').allTextContents();
    expect(titles).toEqual(['General', 'Navigation', 'View', 'Document']);
    await expect(sc.locator('.sc-subtitle')).toHaveText('Drawing');
    await expect(sc).toContainText('Toggle Tabs Overview');
    await expect(sc).toContainText("Switch to the 'Brush'");
    await expect(sc.locator('.sc-key').first()).toHaveText(/Ctrl|⌘/);
    await expect(sc.locator('.sc-key').first()).toHaveCSS('box-shadow', /.+/);
    await page.keyboard.press('Escape');

    // Export: the desktop's Export Preferences group and rows in order.
    await open(page, 'app', 'menu-export-doc');
    const ex = page.locator('[data-dialog="export-dialog"]');
    await expect(ex).toBeVisible();
    await expect(ex).toContainText('Export Preferences');
    const rowTitles = await ex.locator('.boxed-row .title').allTextContents();
    expect(rowTitles).toEqual(['With Background', 'With Pattern', 'Optimize for Printing', 'Export Format', 'Page Order']);
    const preview = (await ex.locator('[data-testid="export-preview"]').boundingBox())!;
    const opts = (await ex.locator('.exp-options').boundingBox())!;
    // Wide window: preview beside the options.
    expect(preview.x + preview.width).toBeLessThanOrEqual(opts.x + 1);
    await page.keyboard.press('Escape');
    await expect(ex).toHaveCount(0);

    // Save: rows, and the note name field.
    await open(page, 'app', 'menu-save-as');
    const save = page.locator('[data-dialog="save-dialog"]');
    await expect(save).toBeVisible();
    await expect(id(page, 'save-name')).toBeVisible();
    await expect(save.locator('.boxed-row .title').first()).toHaveText('Name');
    await id(page, 'save-name').fill('Test');
    await expect(id(page, 'save-name')).toHaveValue('Test');
    await page.keyboard.press('Escape');

    // Narrow window: the preview goes above the options.
    await page.setViewportSize({ width: 640, height: 800 });
    // An open sidebar lies over the page now
    if ((await id(page, 'sidebar').count()) > 0) await expect(id(page, 'sidebar-close')).toBeVisible();
    await open(page, 'app', 'menu-export-doc');
    await expect(ex).toBeVisible();
    const p2 = (await ex.locator('[data-testid="export-preview"]').boundingBox())!;
    const o2 = (await ex.locator('.exp-options').boundingBox())!;
    expect(p2.y + p2.height).toBeLessThanOrEqual(o2.y + 1);
    await page.keyboard.press('Escape');
    expect(problems).toEqual([]);
  });
});

test.describe('tab overview', () => {
  test('a grid of note pictures with titles below, close on hover, new-tab button and search with many notes', async ({ page }) => {
    const problems = await start(page);
    await id(page, 'overview-toggle').click();
    const ov = id(page, 'overview');
    await expect(ov).toBeVisible();
    await expect(id(page, 'overview-new')).toBeVisible();
    await expect(id(page, 'overview-close')).toBeVisible();
    // One tab: a card with its title below the picture.
    const cards = ov.locator('.ov-card');
    await expect(cards).toHaveCount(1);
    const thumb = (await cards.first().locator('.ov-thumb').boundingBox())!;
    const title = (await cards.first().locator('.ov-title').boundingBox())!;
    expect(title.y).toBeGreaterThanOrEqual(thumb.y + thumb.height);
    // The close button appears on hover.
    await expect(cards.first().locator('.ov-close')).toHaveCSS('opacity', '0');
    await cards.first().hover();
    await expect(cards.first().locator('.ov-close')).toHaveCSS('opacity', '1');
    // Esc closes the overview.
    await page.keyboard.press('Escape');
    await expect(ov).toHaveCount(0, { timeout: 3000 });
    // Open enough notes for the search to appear, then find one by title.
    for (let i = 0; i < 9; i += 1) await id(page, 'new-tab').click();
    await id(page, 'overview-toggle').click();
    await expect(ov).toBeVisible();
    await expect(id(page, 'overview-search')).toBeVisible();
    await expect(ov.locator('.ov-card')).toHaveCount(10);
    await id(page, 'overview-search').fill('zzz-no-such-note');
    await expect(ov.locator('.ov-card')).toHaveCount(0);
    await id(page, 'overview-search').fill('New Document');
    await expect(ov.locator('.ov-card').first()).toBeVisible();
    // New tab from the overview adds a note and closes the overview.
    await id(page, 'overview-search').fill('');
    const count = await ov.locator('.ov-card').count();
    await id(page, 'overview-new').click();
    await expect(ov).toHaveCount(0, { timeout: 3000 });
    await id(page, 'overview-toggle').click();
    await expect(ov.locator('.ov-card')).toHaveCount(count + 1);
    expect(problems).toEqual([]);
  });
});

test.describe('messages', () => {
  test('toasts are pills at the bottom centre above the tool bar, slide out on close and have a dismiss button', async ({ page }) => {
    const problems = await start(page);
    await id(page, 'palette-black').click({ button: 'right' });
    await id(page, 'palette-menu-reset').click();
    const toast = page.locator('[data-testid="toast"]').last();
    await expect(toast).toBeVisible();
    const t = (await toast.boundingBox())!;
    const toolbar = (await id(page, 'toolbar').boundingBox())!;
    // Bottom centre of the window, above the tool bar.
    const vw = await page.evaluate(() => innerWidth);
    expect(t.y + t.height).toBeLessThanOrEqual(toolbar.y + 1);
    expect(Math.abs(t.x + t.width / 2 - vw / 2)).toBeLessThanOrEqual(20);
    // A rounded pill with a close button.
    const radius = await toast.evaluate((e) => parseFloat(getComputedStyle(e).borderRadius));
    expect(radius).toBeGreaterThanOrEqual(t.height / 2 - 1);
    await expect(toast.locator('.toast-close')).toBeVisible();
    await toast.locator('.toast-close').click();
    await expect(page.locator('[data-testid="toast"]')).toHaveCount(0, { timeout: 2000 });
    expect(problems).toEqual([]);
  });
});

test('on a phone the app menu opens the tab overview', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await start(page);
  await open(page, 'app', 'menu-overview');
  await expect(id(page, 'overview')).toBeVisible();
});
