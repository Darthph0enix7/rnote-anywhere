// Captures the main interface states at the three target sizes, in light and
// dark, against a production build. Run from web/:  node e2e/screenshots.mjs
// It serves the build itself on a free port; never point it at port 8231.

import { createServer } from 'node:http';
import { createReadStream, existsSync, mkdirSync, statSync } from 'node:fs';
import { extname, join } from 'node:path';
import { chromium } from 'playwright';

const DIST = process.env.SCREENSHOT_DIST ?? 'dist';
const OUT = process.env.SCREENSHOT_OUT ?? '../docs/web-v2/screenshots';
const PORT = 8399;

const TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript',
  '.css': 'text/css',
  '.wasm': 'application/wasm',
  '.json': 'application/json',
  '.png': 'image/png',
  '.svg': 'image/svg+xml',
};

const server = createServer((req, res) => {
  const url = (req.url ?? '/').split('?')[0];
  let file = join(DIST, url === '/' ? 'index.html' : url);
  if (!existsSync(file) || statSync(file).isDirectory()) file = join(DIST, 'index.html');
  res.setHeader('Content-Type', TYPES[extname(file)] ?? 'application/octet-stream');
  createReadStream(file).pipe(res);
});
await new Promise((resolve) => server.listen(PORT, '127.0.0.1', resolve));

const SIZES = [
  { name: '1280x800', width: 1280, height: 800, touch: false },
  { name: '800x1280', width: 800, height: 1280, touch: false },
  { name: '390x844', width: 390, height: 844, touch: true },
];
const SCHEMES = ['light', 'dark'];

mkdirSync(OUT, { recursive: true });

/** A synthetic pen stroke in CSS pixels from the stage's top-left corner. */
async function penStroke(page, x0, y0, x1, y1, bend = 18) {
  await page.evaluate(
    ({ from, to, bend }) => {
      const el = document.querySelector('[data-testid="stage"]');
      const rect = el.getBoundingClientRect();
      const x0 = rect.left + from.x;
      const y0 = rect.top + from.y;
      const x1 = rect.left + to.x;
      const y1 = rect.top + to.y;
      const mk = (t, x, y, p, b) =>
        new PointerEvent(t, {
          pointerId: 11,
          pointerType: 'pen',
          isPrimary: true,
          bubbles: true,
          cancelable: true,
          composed: true,
          clientX: x,
          clientY: y,
          pressure: p,
          buttons: b,
          button: 0,
        });
      el.dispatchEvent(mk('pointerdown', x0, y0, 0.6, 1));
      for (let i = 1; i <= 24; i++) {
        const t = i / 24;
        el.dispatchEvent(
          mk('pointermove', x0 + (x1 - x0) * t, y0 + (y1 - y0) * t + Math.sin(t * Math.PI) * bend, 0.6, 1),
        );
      }
      el.dispatchEvent(mk('pointerup', x1, y1, 0, 0));
    },
    { from: { x: x0, y: y0 }, to: { x: x1, y: y1 }, bend },
  );
}

const browser = await chromium.launch();
for (const size of SIZES) {
  for (const scheme of SCHEMES) {
    const context = await browser.newContext({
      viewport: { width: size.width, height: size.height },
      colorScheme: scheme,
      hasTouch: size.touch,
      isMobile: size.touch,
      deviceScaleFactor: size.touch ? 2 : 1,
    });
    const page = await context.newPage();
    await page.goto(`http://127.0.0.1:${PORT}/`, { waitUntil: 'networkidle' });
    await page.waitForTimeout(1200);
    const shot = (state) => page.screenshot({ path: `${OUT}/${size.name}-${scheme}-${state}.png` });
    await page.locator('[data-testid="tool-brush"]').click();
    await page.waitForTimeout(200);
    await penStroke(page, 260, 240, 560, 290, 22);
    await penStroke(page, 280, 330, 520, 370, -14);
    await page.waitForTimeout(500);
    await page.keyboard.press('Escape');
    await shot('main');
    await page.locator('[data-testid="tool-brush"]').click();
    await page.waitForTimeout(300);
    await shot('brush-panel');
    await page.locator('[data-testid="brush-style-textured"]').click();
    await page.waitForTimeout(250);
    await shot('brush-textured');
    await page.locator('[data-testid="tool-shaper"]').click();
    await page.waitForTimeout(250);
    await shot('shaper');
    await page.locator('[data-testid="sidebar-tab-workspace"]').click();
    await page.waitForTimeout(400);
    await shot('workspace');
    await page.locator('[data-testid="sidebar-tab-settings"]').click();
    await page.waitForTimeout(400);
    await shot('settings');
    await page.locator('[data-testid="app-menu-toggle"]').click();
    await page.waitForTimeout(250);
    await shot('app-menu');
    await page.keyboard.press('Escape');
    await page.waitForTimeout(150);
    await page.locator('[data-testid="tool-eraser"]').click();
    await page.waitForTimeout(300);
    await shot('eraser-panel');
    await page.locator('[data-testid="overview-toggle"]').click();
    await page.waitForTimeout(250);
    await shot('overview');
    await page.keyboard.press('Escape');
    await page.waitForTimeout(150);

    await context.close();
  }
}
await browser.close();
server.close();
console.log(`screenshots written to ${OUT}`);
