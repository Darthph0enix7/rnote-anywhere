// Dev helper: start `vite preview` on a private port (8232, never 8231 where
// the permanent preview server serves web/dist to the user), open probe.html at
// two viewport sizes, draw some synthetic pen strokes, take full-page
// screenshots, and stop the server. Not used by the app; run manually with
// `node scripts/screenshot.mjs`.
import { spawn } from 'node:child_process';
import { mkdirSync } from 'node:fs';
import { chromium } from '@playwright/test';

const PORT = 8232;
const OUT_DIR = new URL('../screenshots/', import.meta.url).pathname;
mkdirSync(OUT_DIR, { recursive: true });

const rootDir = new URL('..', import.meta.url).pathname;
const viteBin = new URL('../node_modules/vite/bin/vite.js', import.meta.url).pathname;
// Spawn vite directly (not through npx) so SIGTERM reaches the server itself.
// `--mode e2e`: Vite 8's command lock refuses a second `vite preview` for the
// same project (the permanent 8231 server is one); a distinct mode starts its
// own preview server on 8232 without touching 8231.
const server = spawn(process.execPath, [viteBin, 'preview', '--host', '127.0.0.1', '--port', String(PORT), '--strictPort', '--mode', 'e2e'], {
  cwd: rootDir,
  stdio: 'ignore',
  env: process.env,
});

async function waitForServer(url, timeoutMs = 20000) {
  const start = Date.now();
  while (Date.now() - start < timeoutMs) {
    try {
      const res = await fetch(url);
      if (res.ok) return;
    } catch {
      /* not up yet */
    }
    await new Promise((r) => setTimeout(r, 200));
  }
  throw new Error('preview server did not start');
}

/** Draw a few synthetic pen strokes on the currently listened-to pointer source. */
async function drawStrokes(page) {
  await page.evaluate(() => {
    const el = document.querySelector('#probe-canvas');
    if (!el) throw new Error('no #probe-canvas');
    const probe = window.__rnoteProbe;
    const source = probe?.pointerSource ? probe.pointerSource() : 'pointermove';
    const rect = el.getBoundingClientRect();
    const base = {
      pointerId: 7,
      pointerType: 'pen',
      isPrimary: true,
      bubbles: true,
      cancelable: true,
      composed: true,
      view: window,
      width: 2,
      height: 2,
    };
    const make = (type, x, y, pressure, buttons, button) =>
      new PointerEvent(type, { ...base, clientX: x, clientY: y, pressure, buttons, button, tiltX: 10, tiltY: -5, twist: 30 });
    const stroke = (y0, length) => {
      const x0 = rect.left + rect.width * 0.15;
      el.dispatchEvent(make(source, x0, y0, 0, 0, -1));
      el.dispatchEvent(make('pointerdown', x0, y0, 0.35, 1, 0));
      const steps = 40;
      for (let i = 1; i <= steps; i++) {
        const t = i / steps;
        el.dispatchEvent(make(source, x0 + rect.width * length * t, y0 + Math.sin(t * Math.PI) * rect.height * 0.12, 0.35 + 0.5 * Math.sin(t * Math.PI), 1, 0));
      }
      el.dispatchEvent(make('pointerup', x0 + rect.width * length, y0, 0.05, 0, 0));
    };
    stroke(rect.top + rect.height * 0.35, 0.55);
    stroke(rect.top + rect.height * 0.55, 0.6);
    stroke(rect.top + rect.height * 0.72, 0.45);
  });
}

try {
  await waitForServer(`http://127.0.0.1:${PORT}/probe.html`);
  const browser = await chromium.launch();
  for (const [name, width, height] of [
    ['probe-1280x800', 1280, 800],
    ['probe-800x1280', 800, 1280],
  ]) {
    const context = await browser.newContext({ viewport: { width, height }, deviceScaleFactor: 1 });
    const page = await context.newPage();
    const errors = [];
    page.on('pageerror', (e) => errors.push(e.message));
    page.on('console', (m) => m.type() === 'error' && errors.push(m.text()));
    await page.goto(`http://127.0.0.1:${PORT}/probe.html`, { waitUntil: 'networkidle' });
    // Wait for the async capability probes (refresh rate, OPFS, worker) to finish.
    await page.waitForTimeout(1200);
    await drawStrokes(page);
    await page.waitForTimeout(200);
    await page.screenshot({ path: `${OUT_DIR}${name}.png`, fullPage: true });
    console.log(`saved ${name}.png errors=${errors.length}`, errors.join(' | '));
    await context.close();
  }
  await browser.close();
} finally {
  server.kill('SIGTERM');
  await new Promise((resolve) => {
    server.once('exit', resolve);
    setTimeout(resolve, 3000);
  });
}
