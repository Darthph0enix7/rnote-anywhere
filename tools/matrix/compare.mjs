// Cell-by-cell comparison of the matrix pages drawn by our renderer (ink-export
// PNGs, output/ours) with the pages exported by upstream rnote-cli (output/ref).
//
// Usage (from the repo root, with node):
//   node tools/matrix/compare.mjs [--manifest path] [--ours dir] [--ref dir]
//
// The manifest written by the page_matrix test lists the case of every cell and
// the inner comparison rectangle of the cell in document coordinates. The label
// strip above each cell is left out, so texts (fonts differ between the platforms)
// are compared separately.
//
// A pixel counts as wrong only if neither image has a similar colour within one
// pixel of it (the same rule as tools/compare-pages/compare.mjs): different
// antialiasing is ignored, missing or misplaced content is not.
//
// Writes output/compare.json and prints one line per differing cell, naming the
// combination (case id).

import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const root = path.resolve(here, '../..');
const { chromium } = createRequire(path.join(root, 'web/package.json'))('@playwright/test');

const args = process.argv.slice(2);
const arg = (name, fallback) => {
  const i = args.indexOf(name);
  return i >= 0 ? args[i + 1] : fallback;
};
const outDir = arg('--output', path.join(root, 'engine/matrix/output'));
const manifestPath = arg('--manifest', path.join(outDir, 'manifest.json'));
const oursDir = arg('--ours', path.join(outDir, 'ours'));
const refDir = arg('--ref', path.join(outDir, 'ref'));
const reportPath = arg('--report', path.join(outDir, 'compare.json'));
const SCALE = 1.8;

const manifest = JSON.parse(fs.readFileSync(manifestPath, 'utf8'));
const pageCount = manifest.pages;
const PAGE_H = manifest.page[1];
const refName = (p) => `matrix-pages - page ${String(p + 1).padStart(2, '0')}.png`;
const oursName = (p) => `page ${String(p + 1).padStart(2, '0')}.png`;

// Only pages that have cells matter; exported reference pages are numbered by
// content (pages with strokes), which equals the document page number here
// because every page before the last has cells. Pages without a reference file
// are reported as missing.
const browser = await chromium.launch();
const viewer = await browser.newPage();
await viewer.setContent('<!doctype html><body></body>');

// Decode two PNG files and compare the given cells inside the browser. Each cell
// is { x, y, w, h } in pixels. Returns per-cell wrong counts and bounding boxes.
async function comparePage(oursB64, refB64, cells) {
  return viewer.evaluate(
    async ([oursB64, refB64, cells]) => {
      const decode = async (b64) => {
        const bytes = Uint8Array.from(atob(b64), (c) => c.charCodeAt(0));
        const bitmap = await createImageBitmap(new Blob([bytes], { type: 'image/png' }));
        const c = new OffscreenCanvas(bitmap.width, bitmap.height);
        const ctx = c.getContext('2d', { willReadFrequently: true });
        ctx.fillStyle = '#fff';
        ctx.fillRect(0, 0, c.width, c.height);
        ctx.drawImage(bitmap, 0, 0);
        return { w: bitmap.width, h: bitmap.height, data: ctx.getImageData(0, 0, bitmap.width, bitmap.height).data };
      };
      const a = await decode(oursB64);
      const b = await decode(refB64);
      if (a.w !== b.w || a.h !== b.h) return { size: [a.w, a.h, b.w, b.h] };
      const w = a.w;
      const h = a.h;
      const near = (p, q, i, j, limit) =>
        Math.abs(p[i] - q[j]) <= limit &&
        Math.abs(p[i + 1] - q[j + 1]) <= limit &&
        Math.abs(p[i + 2] - q[j + 2]) <= limit;
      const out = [];
      for (const rect of cells) {
        const X0 = Math.max(1, Math.round(rect.x));
        const Y0 = Math.max(1, Math.round(rect.y));
        const X1 = Math.min(w - 1, Math.round(rect.x + rect.w));
        const Y1 = Math.min(h - 1, Math.round(rect.y + rect.h));
        let wrong = 0;
        let total = 0;
        let box = [w, h, 0, 0];
        for (let y = Y0; y <= Y1; y++) {
          for (let x = X0; x <= X1; x++) {
            total++;
            const i = (y * w + x) * 4;
            if (near(a.data, b.data, i, i, 48)) continue;
            // Each image must have the colour of the other one nearby, not necessarily in the same place
            let ours = false;
            let theirs = false;
            for (let dy = -1; dy <= 1; dy++) {
              for (let dx = -1; dx <= 1; dx++) {
                const j = ((y + dy) * w + x + dx) * 4;
                ours ||= near(a.data, b.data, i, j, 48);
                theirs ||= near(b.data, a.data, i, j, 48);
              }
            }
            if (ours && theirs) continue;
            wrong++;
            box[0] = Math.min(box[0], x);
            box[1] = Math.min(box[1], y);
            box[2] = Math.max(box[2], x);
            box[3] = Math.max(box[3], y);
          }
        }
        out.push({ wrong, total, box: wrong ? box : null });
      }
      return { cells: out };
    },
    [oursB64, refB64, cells],
  );
}

const results = [];
for (let p = 0; p < pageCount; p++) {
  const cells = manifest.cells.filter((c) => c.page === p).map((c) => ({ ...c, engine_status: c.status, status: undefined }));
  if (!cells.length) continue;
  const refFile = path.join(refDir, refName(p));
  const oursFile = path.join(oursDir, oursName(p));
  if (!fs.existsSync(oursFile) || !fs.existsSync(refFile)) {
    for (const c of cells) results.push({ ...c, status: fs.existsSync(oursFile) ? 'missing-ref' : 'missing-ours', wrong: 0 });
    continue;
  }
  const rects = cells.map((c) => {
    const pageY = c.inner[1] - c.page * PAGE_H;
    return { x: c.inner[0] * SCALE, y: pageY * SCALE, w: c.inner[2] * SCALE, h: c.inner[3] * SCALE };
  });
  const res = await comparePage(
    fs.readFileSync(oursFile).toString('base64'),
    fs.readFileSync(refFile).toString('base64'),
    rects,
  );
  if (res.size) {
    for (const c of cells) results.push({ ...c, status: `size ${res.size}` });
    continue;
  }
  for (let i = 0; i < cells.length; i++) results.push({ ...cells[i], ...res.cells[i], status: res.cells[i].wrong === 0 ? 'equal' : 'different' });
  console.log(`page ${p + 1}: ${cells.length} cells`);
}
await browser.close();

const differing = results.filter((r) => r.wrong > 0 || ['missing', 'missing-png', 'size'].includes(r.status));
const total = results.filter((r) => r.status === undefined).length;
const ok = results.filter((r) => r.status === undefined && r.wrong === 0).length;
fs.writeFileSync(reportPath, JSON.stringify({ cells: results }, null, 1));
console.log(`cells compared: ${results.length}, equal: ${ok}, differing/missing: ${differing.length}`);
for (const r of differing) {
  console.log(
    `  page ${r.page + 1} row ${r.row} col ${r.col}: ${r.id}` +
      (r.status ? ` [${r.status}]` : ` wrong ${r.wrong}/${r.total} (${((r.wrong / r.total) * 100).toFixed(2)}%) inside ${r.box}`) +
      (r.known ? `  -- known: ${r.known}` : ''),
  );
}
process.exitCode = 0;
