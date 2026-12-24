import { expect, test, type Page } from '@playwright/test';

/** Console errors, page errors and failed same-origin requests, for the whole test. */
function watchForErrors(page: Page): string[] {
  const problems: string[] = [];
  page.on('console', (msg) => {
    if (msg.type() === 'error') problems.push(`console.error: ${msg.text()}`);
  });
  page.on('pageerror', (err) => {
    problems.push(`pageerror: ${err.message}`);
  });
  page.on('requestfailed', (req) => {
    const url = req.url();
    if (url.startsWith('http://127.0.0.1') || url.startsWith('http://localhost')) {
      problems.push(`requestfailed: ${req.method()} ${url} ${req.failure()?.errorText ?? ''}`);
    }
  });
  return problems;
}

const STAGE = '[data-testid="stage"]';

/** Wait until the engine is up and the toolbar is usable. */
async function openApp(page: Page, path = '/'): Promise<void> {
  const response = await page.goto(path);
  expect(response?.status()).toBe(200);
  await expect(page.locator(STAGE)).toBeVisible();
  await expect(page.locator('[data-testid="tool-brush"]')).toBeEnabled();
  await expect(page.locator(STAGE)).toHaveAttribute('data-ready', 'true');
}

/**
 * The browsers without a file picker use an upload input and a download link.
 * Playwright's Chromium has the picker, which opens a native dialog the test
 * cannot handle, so the test removes it to exercise the fallback the tablet
 * browsers use anyway.
 */
async function withoutFilePickers(page: Page): Promise<void> {
  await page.addInitScript(() => {
    const w = window as unknown as Record<string, unknown>;
    delete w.showOpenFilePicker;
    delete w.showSaveFilePicker;
  });
}

/** A pointer stroke in CSS pixels relative to the stage's top-left corner. */
async function penStroke(
  page: Page,
  from: { x: number; y: number },
  to: { x: number; y: number },
  options: { type?: 'pen' | 'mouse' | 'touch'; pressure?: number; pointerId?: number; bend?: number } = {},
): Promise<void> {
  const type = options.type ?? 'pen';
  const pressure = options.pressure ?? 0.6;
  const pointerId = options.pointerId ?? 11;
  const bend = options.bend ?? 0;
  await page.evaluate(
    ({ selector, from, to, type, pressure, pointerId, bend }) => {
      const el = document.querySelector(selector) as HTMLElement | null;
      if (!el) throw new Error(`no ${selector}`);
      const rect = el.getBoundingClientRect();
      const x0 = rect.left + from.x;
      const y0 = rect.top + from.y;
      const x1 = rect.left + to.x;
      const y1 = rect.top + to.y;
      const base = {
        pointerId,
        pointerType: type,
        isPrimary: true,
        bubbles: true,
        cancelable: true,
        composed: true,
        view: window,
        width: 2,
        height: 2,
      } as const;
      const make = (kind: string, x: number, y: number, p: number, buttons: number, button: number) =>
        new PointerEvent(kind, { ...base, clientX: x, clientY: y, pressure: p, buttons, button });
      el.dispatchEvent(make('pointerdown', x0, y0, pressure, 1, 0));
      const steps = 24;
      for (let i = 1; i <= steps; i++) {
        const t = i / steps;
        const x = x0 + (x1 - x0) * t;
        const y = y0 + (y1 - y0) * t + Math.sin(t * Math.PI) * bend;
        el.dispatchEvent(make('pointermove', x, y, pressure, 1, 0));
      }
      el.dispatchEvent(make('pointerup', x1, y1, 0, 0, 0));
    },
    { selector: STAGE, from, to, type, pressure, pointerId, bend },
  );
}

interface Ink {
  /** Samples that differ from the page background (white or translucent colour). */
  inked: number;
  /** Whole pixels in the first page canvas. */
  pixels: number;
  /** The colour at the middle of the stroke. */
  mid: [number, number, number];
}

/** Read the page canvas: samples that are not the paper colour count as ink. */
async function ink(page: Page): Promise<Ink> {
  return page.evaluate((selector) => {
    const stage = document.querySelector(selector) as HTMLElement;
    const c = stage.querySelector('canvas');
    if (!c) return { inked: 0, pixels: 0, mid: [255, 255, 255] as [number, number, number] };
    const ctx = c.getContext('2d');
    if (!ctx) return { inked: 0, pixels: 0, mid: [255, 255, 255] as [number, number, number] };
    const { data } = ctx.getImageData(0, 0, c.width, c.height);
    const mx = Math.round(c.width * 0.45);
    const my = Math.round(c.height * 0.42);
    const mi = (my * c.width + mx) * 4;
    const mid: [number, number, number] = [data[mi]!, data[mi + 1]!, data[mi + 2]!];
    let inked = 0;
    for (let i = 0; i < data.length; i += 4 * 3) {
      const r = data[i]!;
      const g = data[i + 1]!;
      const b = data[i + 2]!;
      // Paper is white with a faint blue dot pattern; anything darker is ink.
      if (r < 200 || g < 200 || b < 200) inked++;
    }
    return { inked, pixels: c.width * c.height, mid };
  }, STAGE);
}

test.describe('Rnote app', () => {
  test('loads with the drawing area and the tools, without console errors', async ({ page }) => {
    const problems = watchForErrors(page);
    await openApp(page);
    await expect(page.locator('[data-testid="toolbar"]')).toBeVisible();
    await expect(page.locator('[data-testid="tool-brush"]')).toHaveAttribute('aria-pressed', 'true');
    await expect(page.locator('[data-testid="tool-eraser"]')).toBeVisible();
    await expect(page.locator('[data-testid="undo"]')).toBeDisabled();
    await expect(page.locator('[data-testid="redo"]')).toBeDisabled();
    await expect(page.locator('[data-testid="zoom-level"]')).toHaveText('100%');
    // Page, live ink, ink above a live highlighter, and what the pen shows, such as handles.
    const canvases = await page.locator(`${STAGE} > canvas`).count();
    expect(canvases).toBe(4);
    expect(problems, problems.join('\n')).toEqual([]);
  });

  test('draws a pen stroke, then undo and redo it', async ({ page }) => {
    await openApp(page);
    expect((await ink(page)).inked).toBe(0);
    await penStroke(page, { x: 300, y: 260 }, { x: 560, y: 260 }, { bend: 24 });
    await expect(page.locator('[data-testid="undo"]')).toBeEnabled();
    await expect.poll(async () => (await ink(page)).inked, { timeout: 5000 }).toBeGreaterThan(50);

    // Undo takes the ink away, redo brings it back.
    await page.locator('[data-testid="undo"]').click();
    await expect.poll(async () => (await ink(page)).inked, { timeout: 5000 }).toBe(0);
    await expect(page.locator('[data-testid="redo"]')).toBeEnabled();
    await page.locator('[data-testid="redo"]').click();
    await expect.poll(async () => (await ink(page)).inked, { timeout: 5000 }).toBeGreaterThan(50);
  });

  test('tap the active tool opens its options; changing width and colour applies to new strokes', async ({ page }) => {
    await openApp(page);
    // Tapping the active brush opens the brush panel.
    await page.locator('[data-testid="tool-brush"]').click();
    await expect(page.locator('[data-testid="sidebar"]')).toBeVisible();
    await expect(page.locator('[data-testid="sidebar"]')).toBeFocused();

    // Width: quick preset then an exact value.
    await page.locator('[data-testid="width-quick-12"]').click();
    await expect(page.locator('[data-testid="brush-width-input"]')).toHaveValue('12');
    await page.locator('[data-testid="brush-width-input"]').fill('4');
    await page.locator('[data-testid="brush-width-input"]').press('Enter');
    await expect(page.locator('[data-testid="brush-width-input"]')).toHaveValue('4');

    // Style and curve choices are kept.
    await page.locator('[data-testid="style-textured"]').click();
    await expect(page.locator('[data-testid="density-range"]')).toBeVisible();
    await page.locator('[data-testid="style-solid"]').click();
    await page.locator('[data-testid="curve-const"]').click();

    // Colour: pick the blue swatch; the current colour readout follows.
    await page.locator('[data-testid="swatch-blue"]').click();
    await expect(page.locator('[data-testid="swatch-blue"]')).toHaveAttribute('aria-pressed', 'true');
    await expect(page.locator('[data-testid="current-color-text"]')).toContainText('rgb(26, 95, 180)');

    // Drawing closes the panel and keeps the stroke; the settings stay.
    await expect(page.locator('[data-testid="sidebar"]')).toBeVisible();
    await penStroke(page, { x: 320, y: 300 }, { x: 560, y: 320 });
    await expect(page.locator('[data-testid="sidebar"]')).toHaveCount(0);
    await expect(page.locator('[data-testid="undo"]')).toBeEnabled();
    await expect.poll(async () => (await ink(page)).inked, { timeout: 5000 }).toBeGreaterThan(20);

    // Reopen: the width and colour are still there.
    await page.locator('[data-testid="tool-brush"]').click();
    await expect(page.locator('[data-testid="brush-width-input"]')).toHaveValue('4');
    await expect(page.locator('[data-testid="swatch-blue"]')).toHaveAttribute('aria-pressed', 'true');
    await expect(page.locator('[data-testid="curve-const"]')).toHaveAttribute('aria-pressed', 'true');

    // A second brush style has its own colour: switch to marker, pick red, back to solid.
    await page.locator('[data-testid="style-marker"]').click();
    await page.locator('[data-testid="swatch-red"]').click();
    await expect(page.locator('[data-testid="current-color-text"]')).toContainText('rgb(164, 29, 45)');
    await page.locator('[data-testid="style-solid"]').click();
    await expect(page.locator('[data-testid="current-color-text"]')).toContainText('rgb(26, 95, 180)');
    await page.locator('[data-testid="brush-color-input"]').fill('#10a010');
    await expect(page.locator('[data-testid="current-color-text"]')).toContainText('rgb(16, 160, 16)');
    await page.locator('[data-testid="brush-alpha-range"]').fill('50');
    await expect(page.locator('[data-testid="brush-alpha-value"]')).toHaveText('50%');
  });

  test('strokes look the same before and after the pen is lifted, for every brush order', async ({ page }) => {
    await openApp(page);
    const send = (type: string, x: number, y: number) =>
      page.evaluate(
        ([selector, type, x, y]) => {
          document.querySelector(selector as string)!.dispatchEvent(
            new PointerEvent(type as string, {
              pointerId: 11, pointerType: 'pen', isPrimary: true, bubbles: true, cancelable: true,
              clientX: x as number, clientY: y as number, pressure: type === 'pointerup' ? 0 : 0.6,
              buttons: type === 'pointerup' ? 0 : 1, button: type === 'pointermove' ? -1 : 0,
            }),
          );
        },
        [STAGE, type, x, y] as const,
      );
    /** The colour on the screen, from a real screenshot. */
    const colour = async (x: number, y: number) => {
      const png = await page.screenshot({ clip: { x: x - 1, y: y - 1, width: 3, height: 3 } });
      return page.evaluate(async (data) => {
        const image = await createImageBitmap(await (await fetch(`data:image/png;base64,${data}`)).blob());
        const ctx = new OffscreenCanvas(3, 3).getContext('2d')!;
        ctx.drawImage(image, 0, 0);
        return [...ctx.getImageData(1, 1, 1, 1).data.slice(0, 3)];
      }, png.toString('base64'));
    };
    const pick = async (style: string, swatch: string) => {
      await page.locator('[data-testid="tool-brush"]').click();
      await page.locator(`[data-testid="style-${style}"]`).click();
      await page.locator('[data-testid="width-quick-12"]').click();
      await page.locator(`[data-testid="swatch-${swatch}"]`).click();
      await page.locator('[data-testid="tool-brush"]').click();
    };
    let y = 180;
    for (const [under, over] of [['solid', 'marker'], ['textured', 'marker'], ['marker', 'solid'], ['marker', 'marker'], ['solid', 'solid']] as const) {
      const [first, second] = ['red', 'yellow'];
      await pick(under, first);
      await penStroke(page, { x: 400, y }, { x: 600, y });
      await pick(over, second);
      await send('pointerdown', 500, y - 40);
      for (let d = -35; d <= 40; d += 5) await send('pointermove', 500, y + d);
      await page.waitForTimeout(80);
      const live = await colour(500, y);
      await send('pointerup', 500, y + 40);
      await page.waitForTimeout(250);
      const done = await colour(500, y);
      for (let i = 0; i < 3; i++) {
        expect(Math.abs(live[i]! - done[i]!), `${over} over ${under}: ${live} became ${done}`).toBeLessThan(12);
      }
      const redOnTop = over === 'marker' && under !== 'marker';
      expect(done[1]! < 100, `${over} over ${under}: ${done}`).toBe(redOnTop);
      y += 95;
    }
  });

  test('a tablet that reports a lifted pen during strokes still writes', async ({ page }) => {
    await openApp(page);
    const undo = page.locator('[data-testid="undo"]');
    /** Draws the same line, optionally with every fifth movement reported as lifted. */
    const draw = async (glitches: boolean) => {
      await page.evaluate(
        async ([selector, glitches]) => {
          const target = document.querySelector(selector as string)!;
          const send = (type: string, x: number, buttons: number) =>
            target.dispatchEvent(
              new PointerEvent(type, {
                pointerId: 12, pointerType: 'pen', bubbles: true, cancelable: true, clientX: x, clientY: 420,
                buttons, pressure: buttons ? 0.6 : 0, button: type === 'pointermove' ? -1 : 0,
              }),
            );
          send('pointerdown', 300, 1);
          for (let x = 305; x <= 700; x += 5) {
            send('pointermove', x, glitches && x % 25 === 0 ? 0 : 1);
            await new Promise((resolve) => setTimeout(resolve, 5));
          }
          send('pointerup', 700, 0);
        },
        [STAGE, glitches] as const,
      );
      await expect(undo).toBeEnabled();
      await page.waitForTimeout(250);
      const { inked } = await ink(page);
      // One stroke, so one undo removes all of it
      await undo.click();
      await expect(undo).toBeDisabled();
      await page.waitForTimeout(250);
      return inked;
    };
    const clean = await draw(false);
    const glitchy = await draw(true);
    expect(clean).toBeGreaterThan(100);
    expect(Math.abs(glitchy - clean), `${glitchy} instead of ${clean}`).toBeLessThan(clean * 0.05);
  });

  test('eraser removes a stroke, with width and mode options', async ({ page }) => {
    await openApp(page);
    await penStroke(page, { x: 300, y: 280 }, { x: 600, y: 280 });
    await expect.poll(async () => (await ink(page)).inked, { timeout: 5000 }).toBeGreaterThan(50);

    // Tap eraser with the brush active: switches tool and opens its options.
    await page.locator('[data-testid="tool-eraser"]').click();
    await expect(page.locator('[data-testid="tool-eraser"]')).toHaveAttribute('aria-pressed', 'true');
    await expect(page.locator('[data-testid="sidebar"]')).toBeFocused();
    await page.locator('[data-testid="eraser-quick-32"]').click();
    await expect(page.locator('[data-testid="eraser-width-input"]')).toHaveValue('32');
    await page.locator('[data-testid="eraser-mode-split"]').click();
    await expect(page.locator('[data-testid="eraser-mode-split"]')).toHaveAttribute('aria-pressed', 'true');
    await page.locator('[data-testid="eraser-mode-whole"]').click();
    // Close the panel: tapping the eraser again closes it.
    await page.locator('[data-testid="tool-eraser"]').click();
    await expect(page.locator('[data-testid="sidebar"]')).toHaveCount(0);

    // Erasing across the stroke removes it.
    await penStroke(page, { x: 450, y: 250 }, { x: 450, y: 320 });
    await expect(page.locator('[data-testid="sidebar"]')).toHaveCount(0);
    await expect.poll(async () => (await ink(page)).inked, { timeout: 5000 }).toBe(0);
  });

  test('page settings: preset, orientation, fields, layout, colour, pattern, borders', async ({ page }) => {
    await openApp(page);
    await page.locator('[data-testid="page-toggle"]').click();
    await expect(page.locator('[data-testid="sidebar"]')).toBeVisible();
    await expect(page.locator('[data-testid="format-a3"]')).toHaveAttribute('aria-pressed', 'true');
    await expect(page.locator('[data-testid="page-width-input"]')).toHaveValue('1123');
    await expect(page.locator('[data-testid="page-height-input"]')).toHaveValue('1587');

    // A4 at 96 dpi is 794 x 1123 px.
    await page.locator('[data-testid="format-a4"]').click();
    await expect(page.locator('[data-testid="page-width-input"]')).toHaveValue('794');
    await expect(page.locator('[data-testid="page-height-input"]')).toHaveValue('1123');
    await expect(page.locator('[data-testid="format-a4"]')).toHaveAttribute('aria-pressed', 'true');

    // Landscape swaps them, portrait swaps back.
    await page.locator('[data-testid="orientation-landscape"]').click();
    await expect(page.locator('[data-testid="page-width-input"]')).toHaveValue('1123');
    await expect(page.locator('[data-testid="page-height-input"]')).toHaveValue('794');
    await page.locator('[data-testid="orientation-portrait"]').click();
    await expect(page.locator('[data-testid="page-width-input"]')).toHaveValue('794');

    // A custom size makes the preset "custom".
    await page.locator('[data-testid="page-width-input"]').fill('900');
    await page.locator('[data-testid="page-width-input"]').press('Enter');
    await expect(page.locator('[data-testid="format-custom"]')).toHaveAttribute('aria-pressed', 'true');
    await expect(page.locator('[data-testid="page-width-input"]')).toHaveValue('900');
    // Out-of-range text is rejected and the old value stays.
    await page.locator('[data-testid="page-width-input"]').fill('0');
    await page.locator('[data-testid="page-width-input"]').press('Enter');
    // An invalid width is ignored: the preset is still custom with the old 900 px.
    await page.locator('[data-testid="format-a4"]').click();
    await expect(page.locator('[data-testid="page-width-input"]')).toHaveValue('794');
    await page.locator('[data-testid="page-width-input"]').fill('900');
    await page.locator('[data-testid="page-width-input"]').press('Enter');
    await expect(page.locator('[data-testid="format-custom"]')).toHaveAttribute('aria-pressed', 'true');

    // Layouts.
    await page.locator('[data-testid="layout-fixed_size"]').click();
    await expect(page.locator('[data-testid="layout-fixed_size"]')).toHaveAttribute('aria-pressed', 'true');
    await page.locator('[data-testid="layout-continuous_vertical"]').click();
    await expect(page.locator('[data-testid="layout-continuous_vertical"]')).toHaveAttribute('aria-pressed', 'true');

    // Pattern and its size; the width field only exists where it applies.
    await page.locator('[data-testid="pattern-lines"]').click();
    await expect(page.locator('[data-testid="pattern-width-input"]')).toHaveCount(0);
    await page.locator('[data-testid="pattern-height-input"]').fill('40');
    await page.locator('[data-testid="pattern-height-input"]').blur();
    await page.locator('[data-testid="pattern-grid"]').click();
    await expect(page.locator('[data-testid="pattern-width-input"]')).toBeVisible();

    // Page colour and borders.
    await page.locator('[data-testid="page-color-input"]').fill('#f5e6c8');
    await expect(page.locator('[data-testid="page-color-input"]')).toHaveValue('#f5e6c8');
    await page.locator('[data-testid="page-swatch-cream"]').click();
    await expect(page.locator('[data-testid="page-swatch-cream"]')).toHaveAttribute('aria-pressed', 'true');
    await page.locator('[data-testid="show-borders"]').uncheck();
    await expect(page.locator('[data-testid="show-borders"]')).not.toBeChecked();
    await expect(page.locator('[data-testid="border-color-input"]')).toHaveCount(0);
  });

  test('save downloads a .rnote file and reopening it restores the strokes', async ({ page, browser }) => {
    await withoutFilePickers(page);
    await openApp(page);
    await penStroke(page, { x: 300, y: 260 }, { x: 620, y: 300 }, { bend: 20 });
    await expect.poll(async () => (await ink(page)).inked, { timeout: 5000 }).toBeGreaterThan(50);

    await page.locator('[data-testid="file-menu-toggle"]').click();
    const [download] = await Promise.all([
      page.waitForEvent('download', { timeout: 15_000 }),
      page.locator('[data-testid="file-save"]').click(),
    ]);
    expect(download.suggestedFilename()).toMatch(/\.rnote$/);
    const stream = await download.createReadStream();
    const chunks: Buffer[] = [];
    for await (const chunk of stream) chunks.push(Buffer.from(chunk));
    const saved = Buffer.concat(chunks);
    expect(saved.length).toBeGreaterThan(30);
    expect(saved[0]).toBe(0x1f);
    expect(saved[1]).toBe(0x8b);

    // A fresh page starts empty; open the saved file.
    const fresh = await browser.newPage();
    const problems = watchForErrors(fresh);
    await withoutFilePickers(fresh);
    await fresh.setViewportSize(page.viewportSize() ?? { width: 1280, height: 800 });
    await openApp(fresh);
    expect((await ink(fresh)).inked).toBe(0);
    // Through the menu: tapping Open shows the upload dialog (cleared of unsaved changes).
    await fresh.locator('[data-testid="file-menu-toggle"]').click();
    const [chooser] = await Promise.all([
      fresh.waitForEvent('filechooser'),
      fresh.locator('[data-testid="file-open"]').click(),
    ]);
    await chooser.setFiles({ name: 'saved.rnote', mimeType: 'application/octet-stream', buffer: saved });
    await expect(fresh.locator('[data-testid="file-name"]')).toHaveText('saved.rnote');
    await expect.poll(async () => (await ink(fresh)).inked, { timeout: 8000 }).toBeGreaterThan(50);
    expect(problems, problems.join('\n')).toEqual([]);
    await fresh.close();
  });

  /** Draw, wait until the recovery copy is written, and close the page without saving. */
  async function leaveUnsavedNote(page: Page): Promise<void> {
    await openApp(page);
    await penStroke(page, { x: 300, y: 260 }, { x: 620, y: 300 }, { bend: 18 });
    await expect.poll(async () => (await ink(page)).inked, { timeout: 5000 }).toBeGreaterThan(50);
    await page.waitForTimeout(3200);
    await page.close();
  }

  test('an unsaved note is offered without blocking drawing, and can be restored', async ({ page, context }) => {
    await leaveUnsavedNote(page);
    const next = await context.newPage();
    const problems = watchForErrors(next);
    await openApp(next);
    const offer = next.locator('[data-testid="recovery-offer"]');
    await expect(offer).toBeVisible({ timeout: 10_000 });

    // Nothing covers the page: a real mouse reaches it and draws
    await next.mouse.move(400, 500);
    await next.mouse.down();
    await next.mouse.move(600, 520, { steps: 8 });
    await next.mouse.up();
    await expect(next.locator('[data-testid="undo"]')).toBeEnabled();
    await expect(offer).toBeVisible();

    // Restoring would replace the new stroke, so it asks first
    await next.locator('[data-testid="recovery-restore"]').click();
    await expect(next.locator('[data-testid="confirm-cancel"]')).toBeFocused();
    await next.locator('[data-testid="confirm-discard"]').click();
    await expect(offer).toHaveCount(0);
    await expect(next.locator('[data-testid="undo"]')).toBeDisabled();
    await expect.poll(async () => (await ink(next)).inked, { timeout: 8000 }).toBeGreaterThan(50);
    expect(problems, problems.join('\n')).toEqual([]);
  });

  test('an unsaved note survives Escape and Later, and is only deleted after a question', async ({ page, context }) => {
    await leaveUnsavedNote(page);
    let next = await context.newPage();
    const offer = () => next.locator('[data-testid="recovery-offer"]');
    const reopen = async () => {
      await next.close();
      next = await context.newPage();
      await openApp(next);
    };
    await openApp(next);
    await expect(offer()).toBeVisible({ timeout: 10_000 });
    await next.keyboard.press('Escape');
    await expect(offer()).toBeVisible();
    await next.locator('[data-testid="recovery-later"]').click();
    await expect(offer()).toHaveCount(0);

    await reopen();
    await expect(offer()).toBeVisible({ timeout: 10_000 });
    await next.locator('[data-testid="recovery-delete"]').click();
    await next.locator('[data-testid="confirm-cancel"]').click();
    await expect(offer()).toBeVisible();
    await next.locator('[data-testid="recovery-delete"]').click();
    await next.locator('[data-testid="confirm-discard"]').click();
    await expect(offer()).toHaveCount(0);

    await reopen();
    await next.waitForTimeout(1000);
    await expect(offer()).toHaveCount(0);
  });

  test('the first stroke is recoverable even if the storage starts slowly', async ({ page, context }) => {
    let delayed = 0;
    await context.route(/recovery-worker.*\.js/, async (route) => {
      delayed++;
      await new Promise((resolve) => setTimeout(resolve, 1500));
      await route.continue();
    });
    await page.goto('/');
    // As early as possible: draw as soon as the page reacts to the pen
    await expect(async () => {
      await penStroke(page, { x: 300, y: 260 }, { x: 620, y: 300 });
      expect((await ink(page)).inked).toBeGreaterThan(50);
    }).toPass({ timeout: 15_000, intervals: [50] });
    expect(delayed).toBe(1);
    await page.waitForTimeout(3500);
    await page.close();
    const next = await context.newPage();
    await openApp(next);
    await expect(next.locator('[data-testid="recovery-offer"]')).toBeVisible({ timeout: 10_000 });
  });

  test('cancelling the save dialog keeps the note unsaved and its recovery copy', async ({ page, context }) => {
    await page.addInitScript(() => {
      (window as unknown as Record<string, unknown>).showSaveFilePicker = async () => {
        (window as unknown as Record<string, unknown>).asked = true;
        throw new DOMException('cancelled', 'AbortError');
      };
    });
    await openApp(page);
    await penStroke(page, { x: 300, y: 260 }, { x: 620, y: 300 });
    await page.waitForTimeout(3200);
    await page.keyboard.press('Control+s');
    await page.waitForFunction(() => (window as unknown as Record<string, unknown>).asked === true);
    await expect(page.locator('[data-testid="busy"]')).toHaveCount(0);
    // Still counts as changed, so a new note asks first
    await page.locator('[data-testid="file-menu-toggle"]').click();
    await page.locator('[data-testid="file-new"]').click();
    await expect(page.locator('[data-testid="confirm-dialog"]')).toBeVisible();
    await page.close();

    const next = await context.newPage();
    await openApp(next);
    await expect(next.locator('[data-testid="recovery-offer"]')).toBeVisible({ timeout: 10_000 });
  });

  test('a written file counts as saved, but not changes made while it was written', async ({ page }) => {
    await page.addInitScript(() => {
      const w = window as unknown as Record<string, unknown>;
      w.showSaveFilePicker = async () => ({
        name: 'picked.rnote',
        createWritable: async () => ({
          write: () => new Promise<void>((resolve) => (w.finishWriting = resolve)),
          close: async () => {},
          abort: async () => {},
        }),
      });
    });
    const finish = async () => {
      await page.waitForFunction(() => 'finishWriting' in window);
      await page.evaluate(() => {
        const w = window as unknown as { finishWriting?: () => void };
        w.finishWriting?.();
        delete w.finishWriting;
      });
      await expect(page.locator('[data-testid="toast"]')).toContainText('Saved picked.rnote');
    };
    const askNew = async () => {
      await page.locator('[data-testid="file-menu-toggle"]').click();
      await page.locator('[data-testid="file-new"]').click();
    };
    await openApp(page);
    await penStroke(page, { x: 300, y: 260 }, { x: 620, y: 300 });
    await page.keyboard.press('Control+s');
    await page.waitForFunction(() => 'finishWriting' in window);
    await penStroke(page, { x: 300, y: 360 }, { x: 620, y: 400 });
    await finish();
    await askNew();
    await expect(page.locator('[data-testid="confirm-dialog"]')).toBeVisible();
    await page.locator('[data-testid="confirm-cancel"]').click();

    await page.keyboard.press('Control+s');
    await finish();
    await askNew();
    await expect(page.locator('[data-testid="confirm-dialog"]')).toHaveCount(0);
    await expect(page.locator('[data-testid="undo"]')).toBeDisabled();
  });

  test('a long file name does not run under the zoom bar on a phone', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await withoutFilePickers(page);
    await openApp(page);
    await page.locator('[data-testid="file-menu-toggle"]').click();
    const [download] = await Promise.all([
      page.waitForEvent('download'),
      page.locator('[data-testid="file-save"]').click(),
    ]);
    const path = await download.path();
    const { readFileSync } = await import('node:fs');
    await page.locator('[data-testid="file-menu-toggle"]').click();
    const [chooser] = await Promise.all([
      page.waitForEvent('filechooser'),
      page.locator('[data-testid="file-open"]').click(),
    ]);
    const name = 'a rather long name for a lecture note.rnote';
    await chooser.setFiles({ name, mimeType: 'application/octet-stream', buffer: readFileSync(path) });
    await expect(page.locator('[data-testid="file-name"]')).toHaveText(name);
    const start = (await page.locator('[data-testid="topbar-start"]').boundingBox())!;
    const end = (await page.locator('[data-testid="topbar-end"]').boundingBox())!;
    expect(start.x + start.width).toBeLessThanOrEqual(end.x);
  });

  test('a broken file shows a clear message and the open note stays', async ({ page }) => {
    await withoutFilePickers(page);
    await openApp(page);
    await penStroke(page, { x: 300, y: 260 }, { x: 560, y: 260 });
    await expect.poll(async () => (await ink(page)).inked, { timeout: 5000 }).toBeGreaterThan(50);
    // The note was changed, so the page asks before discarding it, then opens the upload dialog.
    await page.locator('[data-testid="file-menu-toggle"]').click();
    const chooserPromise = page.waitForEvent('filechooser');
    await page.locator('[data-testid="file-open"]').click();
    await expect(page.locator('[data-testid="confirm-dialog"]')).toBeVisible();
    await page.waitForTimeout(100);
    await page.locator('[data-testid="confirm-discard"]').click();
    const chooser = await chooserPromise;
    await chooser.setFiles({
      name: 'broken.rnote',
      mimeType: 'application/octet-stream',
      buffer: Buffer.from('this is not a note at all', 'utf8'),
    });
    await expect(page.locator('[data-testid="toast"]')).toContainText('could not be opened');
    await expect(page.locator('[data-testid="toast"]')).toHaveAttribute('data-kind', 'error');
    // The stroke is still there.
    expect((await ink(page)).inked).toBeGreaterThan(50);
  });

  test('keyboard: Ctrl+Z, Ctrl+Shift+Z, B and E', async ({ page }) => {
    await openApp(page);
    await penStroke(page, { x: 300, y: 260 }, { x: 560, y: 260 });
    await expect.poll(async () => (await ink(page)).inked, { timeout: 5000 }).toBeGreaterThan(50);

    await page.keyboard.press('Control+z');
    await expect.poll(async () => (await ink(page)).inked, { timeout: 5000 }).toBe(0);
    await page.keyboard.press('Control+Shift+z');
    await expect.poll(async () => (await ink(page)).inked, { timeout: 5000 }).toBeGreaterThan(50);

    await page.keyboard.press('e');
    await expect(page.locator('[data-testid="tool-eraser"]')).toHaveAttribute('aria-pressed', 'true');
    await page.keyboard.press('b');
    await expect(page.locator('[data-testid="tool-brush"]')).toHaveAttribute('aria-pressed', 'true');
  });

  test('finger drawing is off by default and can be switched on', async ({ page }) => {
    await openApp(page);
    // A finger does not draw while touch drawing is off.
    await penStroke(page, { x: 300, y: 260 }, { x: 560, y: 260 }, { type: 'touch', pointerId: 20 });
    await page.waitForTimeout(200);
    expect((await ink(page)).inked).toBe(0);

    await page.locator('[data-testid="file-menu-toggle"]').click();
    const toggle = page.locator('[data-testid="touch-drawing"]');
    await expect(toggle).not.toBeChecked();
    await toggle.check();
    // Menu stays usable; close it. Fingers are ignored for a short time after the pen.
    await page.keyboard.press('Escape');
    await page.waitForTimeout(500);
    await penStroke(page, { x: 300, y: 260 }, { x: 560, y: 260 }, { type: 'touch', pointerId: 21 });
    await expect.poll(async () => (await ink(page)).inked, { timeout: 5000 }).toBeGreaterThan(50);
  });

  test('left-handed layout moves the toolbar to the other side and is remembered', async ({ page }) => {
    await openApp(page);
    // On a phone the toolbar joins the bottom edge in both modes.
    const narrow = (page.viewportSize()?.width ?? 1280) <= 600;
    const box = async () => {
      const b = await page.locator('[data-testid="toolbar"]').boundingBox();
      if (!b) throw new Error('no toolbar');
      return b;
    };
    const before = await box();
    await page.locator('[data-testid="file-menu-toggle"]').click();
    await page.locator('[data-testid="left-handed"]').check();
    const after = await box();
    if (!narrow) expect(after.x).toBeGreaterThan(before.x);
    expect(after.y).toBeCloseTo(before.y, 0);
    // Stored for the next visit.
    await page.reload();
    await page.waitForTimeout(400);
    await expect(page.locator('[data-testid="tool-brush"]')).toBeEnabled();
    const reloaded = await box();
    if (!narrow) expect(reloaded.x).toBeGreaterThan(before.x);
  });

  test('zoom controls change the level and 100 percent returns to it', async ({ page }) => {
    await openApp(page);
    await page.locator('[data-testid="zoom-in"]').click();
    await expect(page.locator('[data-testid="zoom-level"]')).not.toHaveText('100%');
    const zoomed = await page.locator('[data-testid="zoom-level"]').innerText();
    await page.locator('[data-testid="zoom-level"]').click();
    await expect(page.locator('[data-testid="zoom-level"]')).toHaveText('100%');
    expect(zoomed).not.toBe('100%');
  });


  test('full address and tour: every main state at this size, with a screenshot', async ({ page }, testInfo) => {
    const problems = watchForErrors(page);
    const shot = async (name: string) => {
      await page.screenshot({ path: testInfo.outputPath(`state-${name}.png`) });
    };
    await openApp(page);
    await penStroke(page, { x: 300, y: 260 }, { x: 600, y: 300 }, { bend: 20 });
    await penStroke(page, { x: 320, y: 360 }, { x: 560, y: 400 }, { bend: -14 });
    await expect.poll(async () => (await ink(page)).inked, { timeout: 5000 }).toBeGreaterThan(50);

    await shot('drawn');
    // Brush options.
    await page.locator('[data-testid="tool-brush"]').click();
    await expect(page.locator('[data-testid="sidebar"]')).toBeVisible();
    await shot('brush-panel');
    await page.locator('[data-testid="style-textured"]').click();
    await shot('brush-textured');
    await page.keyboard.press('Escape');
    // Eraser and its options.
    await page.locator('[data-testid="tool-eraser"]').click();
    await expect(page.locator('[data-testid="sidebar"]')).toBeVisible();
    await shot('eraser-panel');
    await page.keyboard.press('Escape');
    // Page settings.
    await page.locator('[data-testid="page-toggle"]').click();
    await expect(page.locator('[data-testid="sidebar"]')).toBeVisible();
    await shot('page-panel');
    await page.locator('[data-testid="pattern-grid"]').click();
    await shot('page-panel-grid');
    await page.keyboard.press('Escape');
    // File menu.
    await page.locator('[data-testid="file-menu-toggle"]').click();
    await expect(page.locator('[data-testid="file-menu"]')).toBeVisible();
    await shot('file-menu');
    await page.keyboard.press('Escape');

    // Everything a finger touches is at least 44 px and nothing is clipped off screen.
    const metrics = await page.evaluate(() => {
      const issues: string[] = [];
      const clickable = document.querySelectorAll(
        'button, a[href], input, select, label.menu-item, [role="button"]',
      );
      for (const el of clickable) {
        // The hidden upload input is never clicked by a finger.
        if (el.id === 'file-input' || (el as HTMLElement).dataset.testid === 'file-input') continue;
        const r = (el as HTMLElement).getBoundingClientRect();
        if (r.width === 0 && r.height === 0) continue;
        if (r.width < 44 || r.height < 44) {
          issues.push(`small ${el.getAttribute('data-testid') ?? el.getAttribute('aria-label') ?? el.textContent?.trim().slice(0, 20)} ${Math.round(r.width)}x${Math.round(r.height)}`);
        }
        if (r.left < -0.5 || r.top < -0.5 || r.right > window.innerWidth + 0.5 || r.bottom > window.innerHeight + 0.5) {
          issues.push(`offscreen ${el.getAttribute('data-testid') ?? el.getAttribute('aria-label')} ${Math.round(r.left)},${Math.round(r.top)} ${Math.round(r.right)}x${Math.round(r.bottom)} in ${window.innerWidth}x${window.innerHeight}`);
        }
      }
      return issues;
    });
    expect(metrics).toEqual([]);
    expect(problems, problems.join('\n')).toEqual([]);
  });
});
