// What the user sees between two states: sampled in every frame while something moves.

import { expect, test, type Page } from '@playwright/test';

const id = (page: Page, name: string) => page.locator(`[data-testid="${name}"]`);

async function start(page: Page): Promise<void> {
  await page.goto('/');
  await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
  if ((await id(page, 'sidebar').count()) > 0) {
    const close = id(page, 'sidebar-close');
    await ((await close.count()) > 0 ? close : id(page, 'sidebar-toggle')).click();
    await expect(id(page, 'sidebar')).toHaveCount(0);
  }
  await page.waitForTimeout(400);
}

interface Frame { sidebar: [number, number] | null; stage: [number, number]; canvas: [number, number]; black: boolean; tool: string | null; ghosts: number }

/** Clicks and records every frame that follows. */
function record(page: Page, testId: string, ms = 450): Promise<Frame[]> {
  return page.evaluate(async ([name, time]) => {
    const find = (n: string) => document.querySelector<HTMLElement>(`[data-testid="${n}"]`);
    const box = (el: Element): [number, number] => { const r = el.getBoundingClientRect(); return [r.left, r.right]; };
    const frames: Frame[] = [];
    find(name as string)!.click();
    const end = performance.now() + (time as number);
    while (performance.now() < end) {
      // After the frame was painted. Before that, the drawing area has not followed its new size yet.
      await new Promise((done) => requestAnimationFrame(() => { const c = new MessageChannel(); c.port1.onmessage = done; c.port2.postMessage(0); }));
      const views = [...document.querySelectorAll<HTMLElement>('.editor-view')].filter((v) => getComputedStyle(v).visibility === 'visible' && v.querySelector('canvas'));
      const canvas = views.at(-1)?.querySelector('canvas');
      const sidebar = find('sidebar');
      // A cleared canvas is black. The page is white and the area around it is not black either.
      const pixel = canvas?.getContext('2d')!.getImageData(Math.floor(canvas.width / 3), Math.floor(canvas.height / 2), 1, 1).data;
      frames.push({
        sidebar: sidebar && box(sidebar),
        stage: box(find('stage-wrap')!),
        canvas: canvas ? box(canvas) : [0, 0],
        black: !pixel || pixel[0]! + pixel[1]! + pixel[2]! === 0,
        tool: find('settings-bar')?.dataset['tool'] ?? null,
        ghosts: document.querySelectorAll('.sb-ghost').length,
      });
    }
    return frames;
  }, [testId, ms] as const);
}

function expectNoGap(frames: Frame[]): void {
  expect(frames.length).toBeGreaterThan(5);
  for (const f of frames) {
    expect(f.black, 'the drawing area is never blank').toBe(false);
    expect(f.canvas[0]).toBeLessThanOrEqual(f.stage[0] + 1);
    expect(f.canvas[1]).toBeGreaterThanOrEqual(f.stage[1] - 1);
  }
}

test('next to the page, sidebar and page move together without a gap', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  await start(page);
  for (const step of ['open', 'close']) {
    const frames = await record(page, 'sidebar-toggle');
    expectNoGap(frames);
    for (const f of frames) {
      if (f.sidebar) expect(Math.abs(f.sidebar[1] - f.stage[0]), step).toBeLessThanOrEqual(1);
      expect(f.stage[1]).toBeCloseTo(1440, 0);
    }
    const moving = frames.filter((f) => f.stage[0] > 2 && f.stage[0] < 430);
    expect(moving.length, `${step} has steps in between`).toBeGreaterThan(3);
  }
  // Afterwards the canvas has exactly the size of the view again
  await expect.poll(() => page.evaluate(() => {
    const c = document.querySelector<HTMLCanvasElement>('[data-active="true"] canvas')!;
    return c.width === Math.round(c.parentElement!.clientWidth * devicePixelRatio);
  })).toBe(true);
});

test('over the page, only the sidebar moves', async ({ page }) => {
  await page.setViewportSize({ width: 1100, height: 800 });
  await start(page);
  const frames = await record(page, 'sidebar-toggle');
  expectNoGap(frames);
  for (const f of frames) expect(f.stage).toEqual([0, 1100]);
  expect(frames.at(-1)!.sidebar![0]).toBe(0);
});

test('a change of the tool slides the buttons, and every button exists once', async ({ page }) => {
  await start(page);
  const height = (await id(page, 'settings-bar').boundingBox())!.height;
  const frames = await record(page, 'tool-shaper');
  expect(frames[0]!.ghosts).toBe(1);
  expect(frames.at(-1)!.ghosts).toBe(0);
  await id(page, 'tool-typewriter').click();
  await id(page, 'tool-eraser').click();
  await expect(id(page, 'width-plus')).toHaveCount(1);
  await expect(page.locator('.sb-ghost')).toHaveCount(0);
  await id(page, 'tool-typewriter').click();
  await expect(page.locator('.sb-ghost')).toHaveCount(0);
  expect(Math.abs((await id(page, 'settings-bar').boundingBox())!.height - height)).toBeLessThanOrEqual(6);
});

test('a new tab shows no empty page and keeps the bars', async ({ page }) => {
  await start(page);
  await id(page, 'tool-shaper').click();
  await page.waitForTimeout(400);
  for (let i = 0; i < 2; i += 1) {
    const frames = await record(page, 'new-tab');
    expectNoGap(frames);
    for (const f of frames) expect([f.tool, f.ghosts]).toEqual(['shaper', 0]);
  }
});

test.describe('reduced motion', () => {
  test.use({ contextOptions: { reducedMotion: 'reduce' } });
  test('everything changes at once', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 });
    await start(page);
    const frames = await record(page, 'sidebar-toggle', 120);
    expect(new Set(frames.slice(1).map((f) => f.stage[0])).size).toBe(1);
    expect((await record(page, 'tool-shaper', 80)).every((f) => f.ghosts === 0)).toBe(true);
  });
});
