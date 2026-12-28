// Screenshots of the interface panels: the main view, the popover of every
// tool, the sidebar pages and the dialogs, at four sizes in light and dark.
// Run from web/:  node e2e/screenshots-panels.mjs
// It serves the build itself on its own port (never 8231 or 8232).
import { createServer } from 'node:http';
import { createReadStream, existsSync, mkdirSync, statSync } from 'node:fs';
import { extname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';

const ROOT = fileURLToPath(new URL('../..', import.meta.url));
const DIST = process.env.SCREENSHOT_DIST ?? resolve(ROOT, 'engine/target/check/ui-build');
const OUT = process.env.SCREENSHOT_OUT ?? resolve(ROOT, 'engine/target/check/ui');
const PORT = 8398;
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css', '.wasm': 'application/wasm', '.json': 'application/json', '.png': 'image/png', '.svg': 'image/svg+xml', '.ttf': 'font/ttf' };
const server = createServer((req, res) => {
  const url = (req.url ?? '/').split('?')[0];
  let file = join(DIST, url === '/' ? 'index.html' : url);
  if (!existsSync(file) || statSync(file).isDirectory()) file = join(DIST, 'index.html');
  res.setHeader('Content-Type', TYPES[extname(file)] ?? 'application/octet-stream');
  createReadStream(file).pipe(res);
});
await new Promise((resolve) => server.listen(PORT, '127.0.0.1', resolve));

const SIZES = [
  { name: '1440x900', width: 1440, height: 900 },
  { name: '1280x800', width: 1280, height: 800 },
  { name: '800x1280', width: 800, height: 1280 },
  { name: '390x844', width: 390, height: 844 },
];
const SCHEMES = ['light', 'dark'];
mkdirSync(OUT, { recursive: true });

const browser = await chromium.launch();
const logs = [];
for (const size of SIZES) {
  for (const scheme of SCHEMES) {
    const context = await browser.newContext({ viewport: { width: size.width, height: size.height }, colorScheme: scheme, acceptDownloads: true });
    const page = await context.newPage();
    page.on('console', (m) => { if (m.type() === 'error') logs.push(`${size.name} ${scheme}: ${m.text()}`); });
    page.on('pageerror', (e) => logs.push(`${size.name} ${scheme}: ${e.message}`));
    await page.goto(`http://127.0.0.1:${PORT}/`);
    await page.waitForSelector('[data-active="true"][data-ready="true"]', { timeout: 30000 });
    await page.waitForTimeout(400);
    const prefix = `${size.name}-${scheme}`;
    const shot = (name) => page.screenshot({ path: join(OUT, `${prefix}-${name}.png`) });
    const id = (n) => page.locator(`[data-testid="${n}"]`);
    // Some ink so the page is not empty.
    const stage = page.locator('[data-active="true"] [data-testid="stage"]');
    const b = await stage.boundingBox();
    for (const [dx, dy] of [[0.3, 0.3], [0.3, 0.5]]) {
      await page.mouse.move(b.x + b.width * dx, b.y + b.height * dy);
      await page.mouse.down();
      await page.mouse.move(b.x + b.width * dx + 120, b.y + b.height * dy + 30, { steps: 5 });
      await page.mouse.up();
    }
    await page.waitForTimeout(200);
    await shot('main');

    // Each tool and its popovers. A tool without a style popover (the typewriter) has no such button.
    for (const tool of ['brush', 'shaper', 'typewriter', 'eraser', 'selector', 'tools']) {
      await id(`tool-${tool}`).click();
      await page.waitForTimeout(150);
      if (await id('settings-tool').count()) {
        await id('settings-tool').click();
        await page.waitForTimeout(150);
        await shot(`tool-${tool}-style`);
        await page.keyboard.press('Escape');
      }
      if (tool === 'shaper') {
        await id('settings-shape').click();
        await page.waitForTimeout(150);
        await shot('tool-shaper-shapes');
        await page.keyboard.press('Escape');
      }
      if (tool === 'typewriter') {
        await id('settings-typewriter').click();
        await page.waitForTimeout(150);
        await shot('tool-typewriter-font');
        await page.keyboard.press('Escape');
      }
      if (await id('settings-options').count()) {
        await id('settings-options').click();
        await page.waitForTimeout(150);
        await shot(`tool-${tool}-options`);
        await page.keyboard.press('Escape');
      }
    }
    // Quick width editor.
    await id('tool-brush').click();
    await id('width-preset-1').dblclick();
    await page.waitForTimeout(100);
    await shot('width-preset-edit');
    await page.keyboard.press('Escape');

    // Colour picker.
    await id('color-custom').click();
    await page.waitForTimeout(150);
    await shot('colour-picker');
    await page.keyboard.press('Escape');

    // Sidebar pages. On a narrow window the sidebar starts closed.
    if ((await id('sidebar').count()) === 0) {
      await id('sidebar-toggle').click();
      await page.waitForTimeout(250);
    }
    await id('sidebar-tab-workspace').click();
    await page.waitForTimeout(250);
    await shot('sidebar-workspace');
    await id('open-trash').click();
    await page.waitForTimeout(200);
    await shot('sidebar-workspace-trash');
    await id('open-trash').click();
    await id('sidebar-tab-settings').click();
    await page.waitForTimeout(200);
    await shot('sidebar-settings');
    await id('settings-shortcuts-head').click();
    await page.waitForTimeout(150);
    await shot('sidebar-settings-shortcuts');
    await id('settings-shortcuts-head').click();

    // Menus and dialogs.
    await id('app-menu-toggle').click();
    await page.waitForTimeout(150);
    await shot('menu-app');
    await page.keyboard.press('Escape');
    await id('canvas-menu-toggle').click();
    await page.waitForTimeout(150);
    await shot('menu-canvas');
    await page.keyboard.press('Escape');
    // Developer Mode on: the Developer Menu appears in the app menu.
    await id('app-menu-toggle').click();
    await page.waitForTimeout(150);
    await id('menu-developer-mode').click();
    await id('app-menu-toggle').click();
    await page.waitForTimeout(150);
    await shot('menu-app-developer');
    await page.keyboard.press('Escape');
    await id('app-menu-toggle').click();
    await page.waitForTimeout(150);
    await id('menu-developer-mode').click();
    await page.keyboard.press('Escape');
    for (const [menu, name] of [['menu-export-doc', 'dialog-export-document'], ['menu-export-pages', 'dialog-export-pages']]) {
      await id('app-menu-toggle').click();
      await id(menu).click();
      // The preview is drawn in a worker; give it a moment to appear.
      await id('export-preview-image').waitFor({ timeout: 15000 }).catch(() => {});
      await page.waitForTimeout(400);
      await shot(name);
      await page.keyboard.press('Escape');
    }
    // The overview of the open notes, with its pictures (Ctrl+Shift+O works at every size).
    await page.keyboard.press('Control+Shift+O');
    await page.waitForTimeout(500);
    await shot('overview');
    await page.keyboard.press('Escape');
    await id('app-menu-toggle').click();
    await id('menu-shortcuts').click();
    await page.waitForTimeout(200);
    await shot('dialog-shortcuts');
    await page.keyboard.press('Escape');
    await id('app-menu-toggle').click();
    await id('menu-about').click();
    await page.waitForTimeout(200);
    await shot('dialog-about');
    await page.keyboard.press('Escape');

    // Import dialogs with real files.
    for (const [file, name] of [['encrypted.pdf', 'dialog-import-pdf-password'], ['text.pdf', 'dialog-import-pdf']]) {
      await id('app-menu-toggle').click();
      const [chooser] = await Promise.all([page.waitForEvent('filechooser'), id('menu-import').click()]);
      await chooser.setFiles(resolve(ROOT, 'engine/crates/ink-pdf/tests/fixtures', file));
      await page.waitForSelector('[data-dialog="import-pdf-dialog"]', { timeout: 15000 });
      await page.waitForTimeout(500);
      await shot(name);
      await page.keyboard.press('Escape');
      await page.waitForTimeout(150);
    }
    await context.close();
  }
}
await browser.close();
server.close();
console.log(logs.length ? logs.join('\n') : 'no console errors');
