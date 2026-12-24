// Compares pages drawn by the web app with pages exported by upstream rnote-cli.
// Started by run.sh, which prepares the reference images and the web server.
//
// A pixel counts as wrong only if neither image has a similar colour within one pixel of it.
// Different antialiasing is therefore ignored, missing or misplaced content is not.

import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';

const [base, root, refDir, outDir, ...files] = process.argv.slice(2);
const { chromium } = createRequire(path.join(root, 'web/package.json'))('@playwright/test');
const noPattern = process.env.NO_PATTERN === '1';
const SCALE = 1.8; // rnote-cli's default for page images

const browser = await chromium.launch();
let worst = 0;
for (const file of files) {
  const stem = path.basename(file, '.rnote');
  const refs = fs
    .readdirSync(refDir)
    .filter((n) => n.startsWith(`${stem} - page `) && n.endsWith('.png'))
    .sort((a, b) => a.localeCompare(b, undefined, { numeric: true }));
  const page = await browser.newPage({ deviceScaleFactor: SCALE });
  page.on('pageerror', (e) => console.log('  page error:', e.message));
  await page.route('**/harness', (r) =>
    r.fulfill({
      contentType: 'text/html',
      body: '<!doctype html><body style="margin:0"><div id="h" style="position:fixed;inset:0"></div>',
    }),
  );
  await page.route('**/doc.rnote', (r) => r.fulfill({ body: fs.readFileSync(path.join(root, file)) }));
  await page.route('**/ref/*', (r) => {
    const name = decodeURIComponent(r.request().url().split('/ref/')[1]);
    return r.fulfill({ contentType: 'image/png', body: fs.readFileSync(path.join(refDir, name)) });
  });
  await page.goto(`${base}/harness`);
  const idle = async () => {
    for (let i = 0; i < 2; i++) {
      await page.waitForFunction(() => window.ed.idle, null, { timeout: 60000 });
      await page.waitForTimeout(250);
    }
  };
  const format = await page.evaluate(async (noPattern) => {
    const { Editor } = await import('/src/editor/editor.ts');
    window.ed = await Editor.create(document.getElementById('h'));
    window.ed.load(new Uint8Array(await (await fetch('/doc.rnote')).arrayBuffer()));
    // Exports have no page borders
    const config = window.ed.documentConfig;
    config.format.show_borders = false;
    if (noPattern) config.background.pattern = 'none';
    window.ed.documentConfig = config;
    return config.format;
  }, noPattern);
  await page.setViewportSize({ width: Math.round(format.width), height: Math.round(format.height) });
  await page.evaluate(() => window.ed.zoomTo(1, 0, 0));
  await idle();

  // Exports are numbered by content, so find the page that fits each reference best
  const results = new Map();
  for (let row = 0; row < 12; row++) {
    for (let col = 0; col < 6; col++) {
      const placed = await page.evaluate(
        ([x, y]) => {
          const view = () => window.ed.engine.view();
          window.ed.panBy(x - view()[0], y - view()[1]);
          return Math.abs(view()[0] - x) < 1 && Math.abs(view()[1] - y) < 1;
        },
        [col * format.width, row * format.height],
      );
      if (!placed) continue;
      await idle();
      const scores = await page.evaluate(async (refs) => {
        const ours = document.querySelector('#h canvas');
        const { width: w, height: h } = ours;
        const read = (source) => {
          const c = new OffscreenCanvas(w, h);
          const ctx = c.getContext('2d', { willReadFrequently: true });
          ctx.fillStyle = '#fff';
          ctx.fillRect(0, 0, w, h);
          ctx.drawImage(source, 0, 0);
          return ctx.getImageData(0, 0, w, h).data;
        };
        const a = read(ours);
        const near = (p, q, i, limit) =>
          Math.abs(p[i] - q[i]) <= limit && Math.abs(p[i + 1] - q[i + 1]) <= limit && Math.abs(p[i + 2] - q[i + 2]) <= limit;
        const found = (p, q, x, y, i) => {
          for (let dy = -1; dy <= 1; dy++) {
            for (let dx = -1; dx <= 1; dx++) {
              const j = ((y + dy) * w + x + dx) * 4;
              if (Math.abs(p[i] - q[j]) <= 48 && Math.abs(p[i + 1] - q[j + 1]) <= 48 && Math.abs(p[i + 2] - q[j + 2]) <= 48) return true;
            }
          }
          return false;
        };
        window.refs ??= new Map();
        const out = [];
        for (const name of refs) {
          if (!window.refs.has(name)) {
            const image = await createImageBitmap(await (await fetch('/ref/' + encodeURIComponent(name))).blob());
            window.refs.set(name, { data: read(image), size: [image.width, image.height] });
          }
          const { data: b, size } = window.refs.get(name);
          let wrong = 0;
          const box = [w, h, 0, 0];
          for (let y = 1; y < h - 1; y++) {
            for (let x = 1; x < w - 1; x++) {
              const i = (y * w + x) * 4;
              if (near(a, b, i, 48) || (found(a, b, x, y, i) && found(b, a, x, y, i))) continue;
              wrong++;
              box[0] = Math.min(box[0], x);
              box[1] = Math.min(box[1], y);
              box[2] = Math.max(box[2], x);
              box[3] = Math.max(box[3], y);
            }
          }
          out.push({ name, wrong, box, size, ours: [w, h] });
        }
        return out;
      }, refs);
      const png = await page.evaluate(() => document.querySelector('#h canvas').toDataURL('image/png').split(',')[1]);
      for (const s of scores) {
        if (s.wrong < (results.get(s.name)?.wrong ?? Infinity)) results.set(s.name, { ...s, at: [col, row], png });
      }
    }
  }
  console.log(`${stem}: ${refs.length} reference pages`);
  for (const name of refs) {
    const r = results.get(name);
    if (!r) {
      console.log(`  ${name}: no matching page`);
      worst = 1;
      continue;
    }
    const share = r.wrong / (r.ours[0] * r.ours[1]);
    worst = Math.max(worst, share);
    fs.writeFileSync(path.join(outDir, name), Buffer.from(r.png, 'base64'));
    console.log(
      `  ${name}: column ${r.at[0]} row ${r.at[1]}, wrong pixels ${r.wrong} (${(share * 100).toFixed(4)} %)` +
        (r.wrong ? `, inside ${r.box.join(' ')}` : '') +
        (r.size.join() === r.ours.join() ? '' : `, SIZE ${r.ours} instead of ${r.size}`),
    );
  }
  await page.close();
}
await browser.close();
console.log(`worst page: ${(worst * 100).toFixed(4)} % wrong pixels`);
