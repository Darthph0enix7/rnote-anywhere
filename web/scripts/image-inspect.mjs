// Dev helper: analyse the saved probe screenshots without an image viewer.
// For each screenshot it reports, per vertical band, the fraction of dark
// (text/ink) pixels, plus the darkest and lightest luminance, so blank areas
// and unreadable panels show up as anomalies. It also checks PNG dimensions.
import { readFileSync } from 'node:fs';
import { chromium } from '@playwright/test';

const files = process.argv.slice(2);
if (files.length === 0) {
  console.error('usage: node scripts/image-inspect.mjs <png>...');
  process.exit(1);
}

const browser = await chromium.launch();
const page = await browser.newPage();
for (const file of files) {
  const b64 = readFileSync(file).toString('base64');
  const stats = await page.evaluate(async (b64) => {
    const bytes = Uint8Array.from(atob(b64), (c) => c.charCodeAt(0));
    const bmp = await createImageBitmap(new Blob([bytes], { type: 'image/png' }));
    const c = new OffscreenCanvas(bmp.width, bmp.height);
    const ctx = c.getContext('2d');
    ctx.drawImage(bmp, 0, 0);
    const { data } = ctx.getImageData(0, 0, bmp.width, bmp.height);
    const bands = 24;
    const bandH = Math.ceil(bmp.height / bands);
    const out = [];
    for (let b = 0; b < bands; b++) {
      let dark = 0;
      let total = 0;
      let minL = 255;
      let maxL = 0;
      let edgeDark = 0;
      for (let y = b * bandH; y < Math.min(bmp.height, (b + 1) * bandH); y++) {
        for (let x = 0; x < bmp.width; x++) {
          const i = (y * bmp.width + x) * 4;
          const lum = 0.299 * data[i] + 0.587 * data[i + 1] + 0.114 * data[i + 2];
          total++;
          if (lum < 128) dark++;
          if (lum < minL) minL = lum;
          if (lum > maxL) maxL = lum;
          if (x < 8 || x > bmp.width - 9) {
            if (lum < 128) edgeDark++;
          }
        }
      }
      out.push({ y: b * bandH, darkFrac: dark / total, minLum: minL, maxLum: maxL, edgeDark });
    }
    return { width: bmp.width, height: bmp.height, bands: out };
  }, b64);
  console.log(`\n${file}: ${stats.width}x${stats.height}`);
  for (const b of stats.bands) {
    const bar = '#'.repeat(Math.round(b.darkFrac * 40));
    console.log(
      `  y=${String(b.y).padStart(5)} dark=${(b.darkFrac * 100).toFixed(1).padStart(5)}% minLum=${String(b.minLum).padStart(5)} maxLum=${String(b.maxLum).padStart(3)} edgeDark=${b.edgeDark} ${bar}`,
    );
  }
}
await browser.close();
