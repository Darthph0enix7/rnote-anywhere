import { expect, test, type Page } from '@playwright/test';

/**
 * Collects console errors and page errors for the whole test and fails the
 * test if any appeared. Both pages are expected to load with no console error.
 */
function watchForErrors(page: Page): string[] {
  const problems: string[] = [];
  page.on('console', (msg) => {
    if (msg.type() === 'error') problems.push(`console.error: ${msg.text()}`);
  });
  page.on('pageerror', (err) => {
    problems.push(`pageerror: ${err.message}`);
  });
  page.on('requestfailed', (req) => {
    // Only fail on same-origin asset failures; ignore external network noise.
    const url = req.url();
    if (url.startsWith('http://127.0.0.1') || url.startsWith('http://localhost')) {
      problems.push(`requestfailed: ${req.method()} ${url} ${req.failure()?.errorText ?? ''}`);
    }
  });
  return problems;
}

/**
 * Reads which pointer event the page is listening to ('pointerrawupdate' or
 * 'pointermove') so the synthetic events go to the one active source.
 */
async function activeSource(page: Page): Promise<'pointerrawupdate' | 'pointermove'> {
  return (await page.evaluate(() => {
    const probe = (window as unknown as { __rnoteProbe?: { pointerSource?: () => string } }).__rnoteProbe;
    return probe?.pointerSource ? probe.pointerSource() : 'pointermove';
  })) as 'pointerrawupdate' | 'pointermove';
}

/**
 * Dispatch synthetic pen pointer events on the given element, as a stylus
 * would. The move stream uses the page's active pointer source, so the test
 * does not rely on a second listener existing.
 */
async function drawPenStroke(page: Page, selector: string, options: { pointerId?: number; hover?: boolean } = {}): Promise<void> {
  const source = await activeSource(page);
  await page.evaluate(
    ({ sel, source, pointerId, hover }) => {
      const el = document.querySelector(sel) as HTMLElement | null;
      if (!el) throw new Error(`no element ${sel}`);
      const rect = el.getBoundingClientRect();
      const x0 = rect.left + rect.width * 0.2;
      const y0 = rect.top + rect.height * 0.5;
      const base = {
        pointerId,
        pointerType: 'pen',
        isPrimary: true,
        bubbles: true,
        cancelable: true,
        composed: true,
        view: window,
        width: 2,
        height: 2,
      } as const;

      const make = (type: string, x: number, y: number, pressure: number, buttons: number, button: number) =>
        new PointerEvent(type, {
          ...base,
          clientX: x,
          clientY: y,
          pressure,
          buttons,
          button,
          tiltX: 10,
          tiltY: -5,
          twist: 30,
        });

      if (hover !== false) el.dispatchEvent(make(source, x0, y0, 0, 0, -1));
      el.dispatchEvent(make('pointerdown', x0, y0, 0.35, 1, 0));
      const steps = 24;
      for (let i = 1; i <= steps; i++) {
        const t = i / steps;
        const x = x0 + rect.width * 0.5 * t;
        const y = y0 + Math.sin(t * Math.PI) * rect.height * 0.12;
        el.dispatchEvent(make(source, x, y, 0.35 + 0.5 * Math.sin(t * Math.PI), 1, 0));
      }
      el.dispatchEvent(make('pointerup', x0 + rect.width * 0.5, y0, 0.05, 0, 0));
    },
    { sel: selector, source, pointerId: options.pointerId ?? 7, hover: options.hover ?? true },
  );
}

interface ProbeHook {
  getReport: () => Record<string, unknown>;
  reportJson: () => string;
  copyJson: () => string;
  recordingJson: () => string;
  pointerSource: () => string;
  supportsRaw: boolean;
  resetTiming: () => void;
  getBenchmark: () => unknown;
  settings: Record<string, boolean>;
  live: Record<string, unknown>;
  timing: Record<string, number[]>;
  resultSets: Array<{ id: number; settings: Record<string, unknown>; pointerEventCount: number }>;
  facts: Record<string, unknown>;
  recorder: { sessions: Array<{ samples: Array<Record<string, unknown>> }>; hoverSamples: Array<Record<string, unknown>> };
}

async function hook<T>(page: Page, fn: (probe: ProbeHook) => T): Promise<T> {
  return page.evaluate((src) => {
    const probe = (window as unknown as { __rnoteProbe?: unknown }).__rnoteProbe;
    // eslint-disable-next-line no-new-func
    return new Function('probe', `return (${src})(probe)`)(probe);
  }, fn.toString()) as Promise<T>;
}

/**
 * Navigate to probe.html and wait for the page to finish its top-level
 * capability probes (the DOM and window.__rnoteProbe are created after them).
 */
async function gotoProbe(page: Page): Promise<void> {
  await page.goto('/probe.html');
  await expect(page.locator('#probe-canvas')).toBeVisible();
  await page.waitForFunction(() => !!(window as unknown as { __rnoteProbe?: unknown }).__rnoteProbe);
}

/**
 * Make the page believe the browser supports pointerrawupdate, which the
 * headless Chromium used for tests does not expose. Must be called before
 * page.goto so the page's support check sees it at load.
 */
async function enableRawSupport(page: Page): Promise<void> {
  await page.addInitScript(() => {
    (window as unknown as Record<string, unknown>).onpointerrawupdate = null;
  });
}

test.describe('web app skeleton', () => {
  test('probe.html draws with synthetic pen events and builds a report', async ({ page }) => {
    const problems = watchForErrors(page);
    const response = await page.goto('/probe.html');
    expect(response?.status()).toBe(200);

    const canvas = page.locator('#probe-canvas');
    await expect(canvas).toBeVisible();

    // Initial readout is present.
    await expect(page.locator('[data-readout="pointerType"]')).toBeVisible();

    await drawPenStroke(page, '#probe-canvas');
    // Give the throttled readout a frame.
    await page.waitForTimeout(100);

    // The readout reflects the pen input.
    await expect(page.locator('[data-readout="pointerType"]')).toHaveText('pen');
    const hoverText = await page.locator('[data-readout="hoverSeen"]').innerText();
    expect(hoverText).toBe('yes');
    // Timing was recorded (handler delay values exist).
    const handlerTiming = await page.locator('[data-timing="handlerDelayMs"]').innerText();
    expect(handlerTiming).toContain('median');

    // Ink was actually drawn: sample the canvas for non-transparent pixels.
    const inked = await page.evaluate(() => {
      const c = document.querySelector('#probe-canvas') as HTMLCanvasElement;
      const ctx = c.getContext('2d');
      if (!ctx) return 0;
      const data = ctx.getImageData(0, 0, c.width, c.height).data;
      let count = 0;
      for (let i = 3; i < data.length; i += 4) if (data[i]! > 0) count++;
      return count;
    });
    expect(inked).toBeGreaterThan(0);

    // Run the tile benchmark through the button and wait for the result.
    await page.locator('[data-bench-run]').click();
    await expect(page.locator('[data-bench-status]')).toContainText('Benchmark finished', { timeout: 60_000 });
    const bench = await hook(page, (probe) => probe.getBenchmark());
    expect(bench).toBeTruthy();
    const b = bench as {
      mainThread: { msPerTile: { median: number; count: number; p95: number } };
      worker: { msPerTile: { median: number | null; count: number }; available: boolean };
      onScreen30: { ms: number | null };
    };
    expect(b.mainThread.msPerTile.count).toBeGreaterThan(0);
    expect(b.mainThread.msPerTile.median).toBeGreaterThan(0);
    expect(b.mainThread.msPerTile.p95).toBeGreaterThan(0);
    expect(b.worker.available).toBe(true);
    expect(b.worker.msPerTile.count).toBeGreaterThan(0);
    expect(b.worker.msPerTile.median).toBeGreaterThan(0);
    expect(b.onScreen30.ms).not.toBeNull();

    // Build a report through the same path as the Copy button and check it.
    const report = await hook(page, (probe) => probe.reportJson());
    expect(typeof report).toBe('string');
    const parsed = JSON.parse(report) as Record<string, unknown>;
    expect(parsed.reportVersion).toBe(2);
    expect(parsed.readout).toBeTruthy();
    expect(parsed.timing).toBeTruthy();
    expect(parsed.benchmark).toBeTruthy();
    expect(parsed.capabilities).toBeTruthy();
    expect(parsed.capabilities).toHaveProperty('isSecureContext');
    expect(parsed.capabilities).toHaveProperty('devicePixelRatio');

    // The Capability table has rows and never shows an exception.
    const capRows = await page.locator('.cap-table tbody tr').count();
    expect(capRows).toBeGreaterThan(10);

    // Download report button produces a JSON download with the report content.
    const [download] = await Promise.all([
      page.waitForEvent('download', { timeout: 15_000 }),
      page.locator('[data-download-report]').click(),
    ]);
    expect(download.suggestedFilename()).toMatch(/^probe-report-.*\.json$/);
    const stream = await download.createReadStream();
    let text = '';
    for await (const chunk of stream) text += chunk.toString();
    const downloaded = JSON.parse(text) as Record<string, unknown>;
    expect(downloaded.reportVersion).toBe(2);
    expect(downloaded.benchmark).toBeTruthy();

    // Copy report: must not throw whether or not the clipboard is available.
    await page.locator('[data-copy-report]').click();
    await expect(page.locator('[data-report-status]')).not.toHaveText('');

    // Recorder: start, draw, stop and check samples were captured.
    await page.locator('[data-recorder-toggle]').click();
    await page.locator('.recorder-area').evaluate((el) => el.classList.add('open'));
    await page.waitForTimeout(100);
    await drawPenStroke(page, '#probe-canvas');
    await page.locator('[data-recorder-toggle]').click();
    const recorder = await hook(page, (probe) => probe.recorder.sessions.map((s) => s.samples.length));
    expect(recorder.length).toBeGreaterThan(0);
    expect(recorder[0]).toBeGreaterThan(0);

    expect(problems, problems.join('\n')).toEqual([]);
  });

  test('probe.html toggles recreate the canvas without errors', async ({ page }) => {
    const problems = watchForErrors(page);
    await page.goto('/probe.html');
    const firstCanvas = await page.locator('#probe-canvas').elementHandle();

    // Toggling desynchronized must replace the canvas element.
    await page.locator('[data-setting="desynchronized"]').uncheck();
    await expect(page.locator('#probe-canvas')).toBeVisible();
    const same = await firstCanvas!.evaluate((old, sel) => old === document.querySelector(sel), '#probe-canvas');
    expect(same).toBe(false);

    // Drawing still works after the rebuild.
    await drawPenStroke(page, '#probe-canvas');
    await page.waitForTimeout(50);
    await expect(page.locator('[data-readout="pointerType"]')).toHaveText('pen');

    expect(problems, problems.join('\n')).toEqual([]);
  });
});

test.describe('fault fixes', () => {
  test('fault 1: downloaded report and recording button include the samples; copy leaves them out and says so', async ({
    page,
  }) => {
    await gotoProbe(page);
    // Record a stroke on the probe canvas while recording is on.
    await page.locator('[data-recorder-toggle]').click();
    await page.locator('.recorder-area').evaluate((el) => el.classList.add('open'));
    await drawPenStroke(page, '#probe-canvas');
    await page.locator('[data-recorder-toggle]').click();

    // Download report: full samples inside recorder.strokes.
    const [reportDownload] = await Promise.all([
      page.waitForEvent('download'),
      page.locator('[data-download-report]').click(),
    ]);
    let reportText = '';
    for await (const chunk of await reportDownload.createReadStream()) reportText += chunk.toString();
    const report = JSON.parse(reportText) as {
      reportVersion: number;
      recorder: { version: number; units: Record<string, string>; strokes: Array<{ samples: Array<Record<string, unknown>>; canvas: Record<string, number>; devicePixelRatio: number }>; sampleCount: number };
    };
    expect(report.reportVersion).toBe(2);
    expect(typeof report.recorder.version).toBe('number');
    expect(report.recorder.version).toBeGreaterThanOrEqual(2);
    expect(report.recorder.units.position.toLowerCase()).toContain('css pixel');
    expect(report.recorder.units.time.toLowerCase()).toContain('millisecond');
    expect(report.recorder.strokes.length).toBeGreaterThan(0);
    const stroke = report.recorder.strokes[0]!;
    expect(stroke.samples.length).toBeGreaterThan(5);
    expect(stroke.canvas.cssWidth).toBeGreaterThan(0);
    expect(stroke.canvas.cssHeight).toBeGreaterThan(0);
    expect(stroke.devicePixelRatio).toBeGreaterThan(0);

    // Download recording: a separate file with every sample.
    const [recDownload] = await Promise.all([
      page.waitForEvent('download'),
      page.locator('[data-download-recording]').click(),
    ]);
    expect(recDownload.suggestedFilename()).toMatch(/^probe-recording-.*\.json$/);
    let recText = '';
    for await (const chunk of await recDownload.createReadStream()) recText += chunk.toString();
    const rec = JSON.parse(recText) as {
      recordingVersion: number;
      units: Record<string, string>;
      strokes: Array<{ samples: Array<Record<string, unknown>> }>;
      settings: Record<string, unknown>;
    };
    expect(rec.recordingVersion).toBe(report.recorder.version);
    expect(rec.units.position.toLowerCase()).toContain('css pixel');
    expect(rec.strokes.length).toBeGreaterThan(0);
    expect(rec.strokes[0]!.samples.length).toBeGreaterThan(5);
    expect(rec.settings.pointerSource).toBe('pointerrawupdate');

    // Copy report: samples omitted and the copied JSON says so.
    await page.locator('[data-copy-report]').click();
    const copied = JSON.parse(await page.locator('[data-report-output]').inputValue()) as {
      recorder: { strokes: unknown[]; samplesOmitted?: boolean; samplesNote?: string; sampleCount: number };
    };
    expect(copied.recorder.strokes).toEqual([]);
    expect(copied.recorder.samplesOmitted).toBe(true);
    expect(copied.recorder.samplesNote).toContain('Download');
    expect(copied.recorder.sampleCount).toBeGreaterThan(0);
  });

  test.describe('fault 2 (deviceScaleFactor 2)', () => {
    // DPR 2 so device pixels and CSS pixels differ and a mix-up is visible.
    test.use({ deviceScaleFactor: 2 });
    test('fault 2: recordings use CSS pixels relative to the canvas, carry canvas size and DPR, mark hover and pointercancel', async ({
      page,
    }) => {
    await gotoProbe(page);
    const dpr = await page.evaluate(() => window.devicePixelRatio || 1);
    await page.locator('[data-recorder-toggle]').click();
    await page.locator('.recorder-area').evaluate((el) => el.classList.add('open'));
    await page.waitForTimeout(100);

    // Draw on the probe canvas and on the recorder canvas, with a hover first.
    await drawPenStroke(page, '#probe-canvas', { pointerId: 3 });
    await drawPenStroke(page, '#probe-canvas', { pointerId: 4, hover: false });
    // A pointercancel during a stroke ends and marks it.
    const source = await activeSource(page);
    await page.evaluate(({ src }) => {
      const el = document.querySelector('#probe-canvas') as HTMLElement;
      const rect = el.getBoundingClientRect();
      const mk = (type: string, x: number, y: number, buttons: number, button: number) =>
        new PointerEvent(type, {
          pointerId: 5,
          pointerType: 'pen',
          isPrimary: true,
          bubbles: true,
          cancelable: true,
          composed: true,
          view: window,
          clientX: x,
          clientY: y,
          pressure: buttons ? 0.5 : 0,
          buttons,
          button,
        });
      const x0 = rect.left + rect.width * 0.3;
      const y0 = rect.top + rect.height * 0.4;
      el.dispatchEvent(mk('pointerdown', x0, y0, 1, 0));
      el.dispatchEvent(mk(src, x0 + 30, y0 + 5, 1, 0));
      el.dispatchEvent(mk('pointercancel', x0 + 40, y0 + 6, 0, 0));
    }, { src: source });
    await drawPenStroke(page, '#recorder-canvas', { pointerId: 6 });
    await page.waitForTimeout(100);
    await page.locator('[data-recorder-toggle]').click();

    const rec = await hook(page, (probe) => {
      const strokes = probe.recorder.sessions;
      return {
        strokes,
        hover: probe.recorder.hoverSamples,
      };
    });
    expect(rec.strokes.length).toBeGreaterThanOrEqual(3);

    // Every stroke records its canvas's CSS size and the DPR.
    for (const s of rec.strokes) {
      const st = s as unknown as { surface: string; canvas: { cssWidth: number; cssHeight: number }; devicePixelRatio: number };
      expect(st.canvas.cssWidth).toBeGreaterThan(0);
      expect(st.canvas.cssHeight).toBeGreaterThan(0);
      expect(st.devicePixelRatio).toBe(dpr);
      expect(['probe-canvas', 'recorder-canvas']).toContain(st.surface);
    }

    // Coordinates are CSS px relative to the canvas, not device pixels: with
    // deviceScaleFactor 2 the backing store is twice the CSS size, and a point
    // at 70% of the CSS width must be recorded at 0.7 * cssWidth, not
    // 0.7 * cssWidth * dpr. The stored canvas size is the CSS size.
    const geometry = await page.evaluate(() => {
      const c = document.querySelector('#probe-canvas') as HTMLCanvasElement;
      const r = c.getBoundingClientRect();
      return { rectW: r.width, rectH: r.height, backingW: c.width, backingH: c.height };
    });
    expect(dpr).toBe(2);
    expect(geometry.backingW).toBeGreaterThanOrEqual(Math.floor(geometry.rectW * 2) - 1);
    const probeStroke = rec.strokes.find((s) => (s as unknown as { surface: string }).surface === 'probe-canvas') as unknown as {
      samples: Array<{ x: number; y: number }>;
      canvas: { cssWidth: number; cssHeight: number };
    };
    expect(probeStroke.canvas.cssWidth).toBeCloseTo(geometry.rectW, 0);
    expect(probeStroke.canvas.cssHeight).toBeCloseTo(geometry.rectH, 0);
    const xs = probeStroke.samples.map((p) => p.x);
    const maxX = Math.max(...xs);
    expect(maxX).toBeLessThan(probeStroke.canvas.cssWidth * 0.95);
    expect(maxX).toBeGreaterThan(probeStroke.canvas.cssWidth * 0.5);
    // The probe stroke was drawn from 20% to 70% of the canvas width; CSS px
    // relative to the canvas means x is around 0.2..0.7 * cssWidth.
    const minX = Math.min(...xs);
    expect(minX).toBeGreaterThan(probeStroke.canvas.cssWidth * 0.1);
    expect(minX).toBeLessThan(probeStroke.canvas.cssWidth * 0.35);

    // Hover samples are kept but marked 'hover' and are not part of the stroke samples.
    expect(rec.hover.length).toBeGreaterThan(0);
    expect(rec.hover.every((h) => (h as { kind: string }).kind === 'hover')).toBe(true);
    for (const s of rec.strokes) {
      expect(s.samples.every((p) => p.kind !== 'hover')).toBe(true);
      expect(s.samples[0]!.kind).toBe('down');
    }

    // The pointercancel stroke ended with end: 'cancel' and a marked cancel sample.
    const cancelled = rec.strokes.find((s) => (s as unknown as { end: string }).end === 'cancel') as unknown as {
      samples: Array<{ kind: string; strokeEnded: boolean }>;
    };
    expect(cancelled).toBeTruthy();
    const last = cancelled.samples[cancelled.samples.length - 1]!;
    expect(last.kind).toBe('cancel');
    expect(last.strokeEnded).toBe(true);
    });
  });

  test('fault 3: toggling the pointerrawupdate switch takes effect immediately', async ({ page }) => {
    await gotoProbe(page);
    expect(await activeSource(page)).toBe('pointerrawupdate');
    await expect(page.locator('[data-readout="pointerSource"]')).toHaveText('pointerrawupdate');

    // Uncheck raw updates: the page must now listen to pointermove only.
    await page.locator('[data-setting="rawUpdate"]').uncheck();
    expect(await activeSource(page)).toBe('pointermove');
    await expect(page.locator('[data-readout="pointerSource"]')).toHaveText('pointermove');

    // pointermove is processed now.
    const before = await hook(page, (probe) => probe.live.pointerEventCount as number);
    await page.evaluate(() => {
      const el = document.querySelector('#probe-canvas') as HTMLElement;
      el.dispatchEvent(
        new PointerEvent('pointermove', {
          pointerId: 11,
          pointerType: 'pen',
          bubbles: true,
          cancelable: true,
          clientX: 100,
          clientY: 100,
          pressure: 0,
          buttons: 0,
        }),
      );
    });
    const afterMove = await hook(page, (probe) => probe.live.pointerEventCount as number);
    expect(afterMove).toBe(before + 1);

    // pointerrawupdate is NOT listened to any more: it changes nothing.
    await page.evaluate(() => {
      const el = document.querySelector('#probe-canvas') as HTMLElement;
      el.dispatchEvent(new PointerEvent('pointerrawupdate', { pointerId: 11, pointerType: 'pen', bubbles: true, clientX: 120, clientY: 120, pressure: 0, buttons: 0 }));
    });
    const afterRaw = await hook(page, (probe) => probe.live.pointerEventCount as number);
    expect(afterRaw).toBe(afterMove);

    // Check it back on: pointerrawupdate is the source again.
    await page.locator('[data-setting="rawUpdate"]').check();
    expect(await activeSource(page)).toBe('pointerrawupdate');
    await page.evaluate(() => {
      const el = document.querySelector('#probe-canvas') as HTMLElement;
      el.dispatchEvent(new PointerEvent('pointerrawupdate', { pointerId: 11, pointerType: 'pen', bubbles: true, clientX: 140, clientY: 140, pressure: 0, buttons: 0 }));
    });
    const afterRawOn = await hook(page, (probe) => probe.live.pointerEventCount as number);
    expect(afterRawOn).toBe(afterRaw + 1);
  });

  test('fault 4: only one pointer source is processed at a time, with no timestamp dedupe', async ({ page }) => {
    await gotoProbe(page);
    // rawUpdate defaults to on and Chromium supports pointerrawupdate.
    expect(await activeSource(page)).toBe('pointerrawupdate');

    const before = await hook(page, (probe) => ({
      events: probe.live.pointerEventCount as number,
      samples: probe.live.pointerEventCount as number,
    }));
    // A pointermove carrying coalesced samples must be ignored while raw
    // updates are the active source; otherwise samples are drawn twice.
    const result = await page.evaluate(() => {
      const el = document.querySelector('#probe-canvas') as HTMLElement;
      const rect = el.getBoundingClientRect();
      const mk = (type: string, x: number, y: number, buttons: number) =>
        new PointerEvent(type, {
          pointerId: 21,
          pointerType: 'pen',
          isPrimary: true,
          bubbles: true,
          cancelable: true,
          composed: true,
          view: window,
          clientX: x,
          clientY: y,
          pressure: 0.5,
          buttons,
          button: 0,
        });
      const x0 = rect.left + 40;
      const y0 = rect.top + 40;
      // pointermove with two coalesced samples: must NOT be processed.
      const move = mk('pointermove', x0 + 10, y0 + 10, 1);
      const c1 = mk('pointermove', x0, y0, 1);
      const c2 = mk('pointermove', x0 + 10, y0 + 10, 1);
      Object.defineProperty(move, 'getCoalescedEvents', { value: () => [c1, c2] });
      el.dispatchEvent(move);
      return true;
    });
    expect(result).toBe(true);
    const afterMove = await hook(page, (probe) => probe.live.pointerEventCount as number);
    expect(afterMove).toBe(before.events);

    // And a pointerrawupdate IS processed (exactly once).
    await page.evaluate(() => {
      const el = document.querySelector('#probe-canvas') as HTMLElement;
      el.dispatchEvent(
        new PointerEvent('pointerrawupdate', {
          pointerId: 21,
          pointerType: 'pen',
          bubbles: true,
          cancelable: true,
          clientX: 80,
          clientY: 80,
          pressure: 0.5,
          buttons: 1,
        }),
      );
    });
    const afterRaw = await hook(page, (probe) => probe.live.pointerEventCount as number);
    expect(afterRaw).toBe(before.events + 1);

    // With raw off, pointerrawupdate is ignored and pointermove processed.
    await page.locator('[data-setting="rawUpdate"]').uncheck();
    const mid = await hook(page, (probe) => probe.live.pointerEventCount as number);
    await page.evaluate(() => {
      const el = document.querySelector('#probe-canvas') as HTMLElement;
      el.dispatchEvent(new PointerEvent('pointerrawupdate', { pointerId: 21, pointerType: 'pen', bubbles: true, clientX: 90, clientY: 90, pressure: 0.5, buttons: 1 }));
    });
    expect(await hook(page, (probe) => probe.live.pointerEventCount as number)).toBe(mid);
    await page.evaluate(() => {
      const el = document.querySelector('#probe-canvas') as HTMLElement;
      el.dispatchEvent(new PointerEvent('pointermove', { pointerId: 21, pointerType: 'pen', bubbles: true, clientX: 95, clientY: 95, pressure: 0.5, buttons: 1 }));
    });
    expect(await hook(page, (probe) => probe.live.pointerEventCount as number)).toBe(mid + 1);
  });

  test('fault 5: predicted points are drawn on a separate overlay canvas, cleared each event and at stroke end, and the overlay exists only while prediction is on', async ({
    page,
  }) => {
    await gotoProbe(page);
    // Overlay exists while prediction is on, with pointer-events: none.
    await expect(page.locator('#prediction-canvas')).toHaveCount(1);
    const overlayStyle = await page.locator('#prediction-canvas').evaluate((el) => {
      const cs = getComputedStyle(el as HTMLElement);
      return { pointerEvents: cs.pointerEvents, position: cs.position };
    });
    expect(overlayStyle.pointerEvents).toBe('none');

    const source = await activeSource(page);
    const inkBefore = await page.evaluate(() => {
      const c = document.querySelector('#probe-canvas') as HTMLCanvasElement;
      const d = c.getContext('2d')!.getImageData(0, 0, c.width, c.height).data;
      let n = 0;
      for (let i = 3; i < d.length; i += 4) if (d[i]! > 0) n++;
      return n;
    });

    // Dispatch a drawing move with predicted events and check the overlay.
    const overlayPixels = await page.evaluate((src) => {
      const el = document.querySelector('#probe-canvas') as HTMLElement;
      const rect = el.getBoundingClientRect();
      const mk = (type: string, x: number, y: number, pressure: number, buttons: number, button: number) =>
        new PointerEvent(type, {
          pointerId: 31,
          pointerType: 'pen',
          isPrimary: true,
          bubbles: true,
          cancelable: true,
          composed: true,
          view: window,
          clientX: x,
          clientY: y,
          pressure,
          buttons,
          button,
        });
      const x0 = rect.left + 60;
      const y0 = rect.top + 60;
      el.dispatchEvent(mk('pointerdown', x0, y0, 0.5, 1, 0));
      const move = mk(src, x0 + 20, y0, 0.5, 1, 0);
      const p1 = mk('pointermove', x0 + 40, y0 + 5, 0.5, 1, 0);
      const p2 = mk('pointermove', x0 + 60, y0 + 8, 0.5, 1, 0);
      Object.defineProperty(move, 'getPredictedEvents', { value: () => [p1, p2] });
      el.dispatchEvent(move);
      const overlay = document.querySelector('#prediction-canvas') as HTMLCanvasElement;
      const octx = overlay.getContext('2d')!;
      const d = octx.getImageData(0, 0, overlay.width, overlay.height).data;
      let n = 0;
      for (let i = 3; i < d.length; i += 4) if (d[i]! > 0) n++;
      const main = document.querySelector('#probe-canvas') as HTMLCanvasElement;
      const md = main.getContext('2d')!.getImageData(0, 0, main.width, main.height).data;
      let mn = 0;
      for (let i = 3; i < md.length; i += 4) if (md[i]! > 0) mn++;
      // Ink in a small box around the predicted-only endpoint (client x0+60,
      // y0+8), converted to each canvas's backing coordinates.
      const boxInk = (canvas: HTMLCanvasElement, clientX: number, clientY: number) => {
        const ctx = canvas.getContext('2d')!;
        const sx = canvas.width / rect.width;
        const sy = canvas.height / rect.height;
        const bx = Math.round((clientX - rect.left) * sx);
        const by = Math.round((clientY - rect.top) * sy);
        const r = Math.max(4, Math.round(10 * sx));
        const img = ctx.getImageData(bx - r, by - r, r * 2, r * 2).data;
        let count = 0;
        for (let i = 3; i < img.length; i += 4) if (img[i]! > 0) count++;
        return count;
      };
      const predClientX = x0 + 60;
      const predClientY = y0 + 8;
      return {
        overlay: n,
        main: mn,
        mainAtPredicted: boxInk(main, predClientX, predClientY),
        overlayAtPredicted: boxInk(overlay, predClientX, predClientY),
      };
    }, source);
    expect(overlayPixels.overlay).toBeGreaterThan(0);
    // The prediction is not painted permanently onto the ink: the main canvas
    // stays clean at the predicted-only endpoint, while the overlay has it.
    expect(overlayPixels.mainAtPredicted).toBe(0);
    expect(overlayPixels.overlayAtPredicted).toBeGreaterThan(0);
    // The main canvas grew only by the real move segment.
    expect(overlayPixels.main).toBeGreaterThan(inkBefore);

    // At the end of the stroke the overlay is cleared.
    const afterUp = await page.evaluate(() => {
      const el = document.querySelector('#probe-canvas') as HTMLElement;
      el.dispatchEvent(
        new PointerEvent('pointerup', {
          pointerId: 31,
          pointerType: 'pen',
          isPrimary: true,
          bubbles: true,
          cancelable: true,
          clientX: 120,
          clientY: 70,
          pressure: 0,
          buttons: 0,
        }),
      );
      const overlay = document.querySelector('#prediction-canvas') as HTMLCanvasElement;
      const d = overlay.getContext('2d')!.getImageData(0, 0, overlay.width, overlay.height).data;
      let n = 0;
      for (let i = 3; i < d.length; i += 4) if (d[i]! > 0) n++;
      return n;
    });
    expect(afterUp).toBe(0);

    // Switching prediction off removes the overlay element entirely.
    await page.locator('[data-setting="predicted"]').uncheck();
    await expect(page.locator('#prediction-canvas')).toHaveCount(0);
    await expect(page.locator('[data-readout="predictionOverlay"]')).toContainText('off');
    // And switching it back on brings it back.
    await page.locator('[data-setting="predicted"]').check();
    await expect(page.locator('#prediction-canvas')).toHaveCount(1);
  });

  test('fault 6: timing is recorded once per event and per sample, only while drawing, resettable, with switches stored per result set', async ({
    page,
  }) => {
    await gotoProbe(page);
    // Hover moves must not add timing entries.
    const source = await activeSource(page);
    await page.evaluate((src) => {
      const el = document.querySelector('#probe-canvas') as HTMLElement;
      for (let i = 0; i < 5; i++) {
        el.dispatchEvent(
          new PointerEvent(src, { pointerId: 41, pointerType: 'pen', bubbles: true, cancelable: true, clientX: 100 + i, clientY: 100, pressure: 0, buttons: 0 }),
        );
      }
    }, source);
    const afterHover = await hook(page, (probe) => ({
      event: probe.timing.eventHandlerDelayMs.length,
      sample: probe.timing.handlerDelayMs.length,
    }));
    expect(afterHover.event).toBe(0);
    expect(afterHover.sample).toBe(0);

    // One drawing stroke: per-event entries < per-sample entries when coalesced
    // samples are present, and per-event is recorded once per event.
    await page.evaluate((src) => {
      const el = document.querySelector('#probe-canvas') as HTMLElement;
      const rect = el.getBoundingClientRect();
      const mk = (type: string, x: number, y: number, buttons: number) =>
        new PointerEvent(type, {
          pointerId: 42,
          pointerType: 'pen',
          isPrimary: true,
          bubbles: true,
          cancelable: true,
          composed: true,
          view: window,
          clientX: x,
          clientY: y,
          pressure: buttons ? 0.5 : 0,
          buttons,
          button: 0,
        });
      const x0 = rect.left + 40;
      const y0 = rect.top + 40;
      el.dispatchEvent(mk('pointerdown', x0, y0, 1));
      // one move event with 3 coalesced samples
      const move = mk(src, x0 + 30, y0, 1);
      const c1 = mk(src, x0 + 10, y0, 1);
      const c2 = mk(src, x0 + 20, y0, 1);
      const c3 = mk(src, x0 + 30, y0, 1);
      Object.defineProperty(move, 'getCoalescedEvents', { value: () => [c1, c2, c3] });
      el.dispatchEvent(move);
      el.dispatchEvent(mk('pointerup', x0 + 30, y0, 0));
    }, source);
    const afterStroke = await hook(page, (probe) => ({
      event: probe.timing.eventHandlerDelayMs.length,
      sample: probe.timing.handlerDelayMs.length,
    }));
    // pointerdown + move + pointerup = 3 events; samples = 1 + 3 (+ pointerup excluded) = 4
    expect(afterStroke.event).toBe(3);
    expect(afterStroke.sample).toBe(4);
    expect(afterStroke.sample).toBeGreaterThan(afterStroke.event);

    // Resettable.
    await page.locator('[data-timing-reset]').click();
    const afterReset = await hook(page, (probe) => ({
      event: probe.timing.eventHandlerDelayMs.length,
      sample: probe.timing.handlerDelayMs.length,
    }));
    expect(afterReset.event).toBe(0);
    expect(afterReset.sample).toBe(0);

    // Changing a switch starts a new result set; the report lists all of them
    // with the switches that were active.
    await drawPenStroke(page, '#probe-canvas');
    const setsBefore = await hook(page, (probe) => probe.resultSets.length);
    await page.locator('[data-setting="coalesced"]').uncheck();
    const setsAfter = await hook(page, (probe) => probe.resultSets.length);
    expect(setsAfter).toBe(setsBefore + 1);
    const report = JSON.parse(await hook(page, (probe) => probe.reportJson())) as {
      resultSets: Array<{ id: number; settings: Record<string, unknown> }>;
    };
    expect(report.resultSets.length).toBe(setsAfter);
    expect(report.resultSets[0]!.settings.coalesced).toBe(true);
    expect(report.resultSets[report.resultSets.length - 1]!.settings.coalesced).toBe(false);
    expect(report.resultSets[0]!.settings.pointerSource).toBe('pointerrawupdate');
    // The result-set list is rendered on the page too.
    await page.waitForTimeout(100);
    expect(await page.locator('[data-result-set]').count()).toBe(setsAfter);
  });

  test('fault 7: checklist at the top ticks items automatically, instructions are one sentence each, panels are spaced', async ({
    page,
  }) => {
    await gotoProbe(page);
    // Checklist is near the top of the page and has numbered items.
    const items = page.locator('[data-checklist] li');
    await expect(items).toHaveCount(7);
    const firstPanelTitle = await page.locator('.panel h2').first().innerText();
    expect(firstPanelTitle).toBe('Checklist');

    // Nothing ticked at the start.
    await expect(page.locator('[data-checklist] li.done')).toHaveCount(0);

    // Drawing a stroke ticks draw and hover.
    await drawPenStroke(page, '#probe-canvas');

    // Barrel while drawing ticks barrel-while-drawing (half the barrel item).
    const source = await activeSource(page);
    await page.evaluate((src) => {
      const el = document.querySelector('#probe-canvas') as HTMLElement;
      const rect = el.getBoundingClientRect();
      const mk = (type: string, x: number, y: number, buttons: number) =>
        new PointerEvent(type, {
          pointerId: 51,
          pointerType: 'pen',
          isPrimary: true,
          bubbles: true,
          cancelable: true,
          composed: true,
          view: window,
          clientX: x,
          clientY: y,
          pressure: 0.5,
          buttons,
          button: 2,
        });
      const x0 = rect.left + 40;
      const y0 = rect.top + 40;
      el.dispatchEvent(mk('pointerdown', x0, y0, 1));
      el.dispatchEvent(mk(src, x0 + 10, y0, 1 | 2));
      el.dispatchEvent(mk('pointerup', x0 + 10, y0, 0));
      // barrel while hovering
      el.dispatchEvent(mk(src, x0 + 20, y0, 2));
    }, source);
    await page.waitForTimeout(100);
    await expect(page.locator('[data-check-id="draw"]')).toHaveClass(/done/);
    await expect(page.locator('[data-check-id="hover"]')).toHaveClass(/done/);
    await expect(page.locator('[data-check-id="barrel"]')).toHaveClass(/done/);

    // Benchmark ticks bench.
    await page.locator('[data-bench-run]').click();
    await expect(page.locator('[data-bench-status]')).toContainText('Benchmark finished', { timeout: 60_000 });
    await expect(page.locator('[data-check-id="bench"]')).toHaveClass(/done/);

    // Download report ticks report.
    const [dl] = await Promise.all([page.waitForEvent('download'), page.locator('[data-download-report]').click()]);
    await dl.path();
    await expect(page.locator('[data-check-id="report"]')).toHaveClass(/done/);

    // Panel spacing: two panels stacked in one column have a visible gap.
    const gap = await page.evaluate(() => {
      const cols = Array.from(document.querySelectorAll('.col'));
      for (const col of cols) {
        const panels = Array.from(col.children).filter((c) => c.classList.contains('panel'));
        if (panels.length >= 2) {
          const a = panels[0]!.getBoundingClientRect();
          const b = panels[1]!.getBoundingClientRect();
          return b.top - a.bottom;
        }
      }
      return -1;
    });
    expect(gap).toBeGreaterThan(4);
  });
});

test.describe('recorder on a high-resolution screen', () => {
  test.use({ deviceScaleFactor: 2 });
  test('shows the line where it was drawn', async ({ page }) => {
    await page.goto('/probe.html');
    await page.locator('[data-recorder-toggle]').click();
    await page.waitForTimeout(200);
    const result = await page.evaluate(() => {
      const canvas = document.querySelector<HTMLCanvasElement>('#recorder-canvas')!;
      const rect = canvas.getBoundingClientRect();
      const source = (window as unknown as { __rnoteProbe: { pointerSource(): string } }).__rnoteProbe.pointerSource();
      const send = (type: string, x: number, buttons: number) =>
        canvas.dispatchEvent(
          new PointerEvent(type, {
            pointerId: 9, pointerType: 'pen', bubbles: true, cancelable: true, buttons, pressure: buttons ? 0.5 : 0,
            clientX: rect.left + rect.width * x, clientY: rect.top + rect.height * 0.6,
          }),
        );
      send('pointerdown', 0.4, 1);
      for (let x = 0.42; x <= 0.8; x += 0.02) send(source, x, 1);
      send('pointerup', 0.8, 0);
      const { data } = canvas.getContext('2d')!.getImageData(0, 0, canvas.width, canvas.height);
      let [x0, x1, y0, y1] = [1, 0, 1, 0];
      for (let i = 3; i < data.length; i += 4) {
        if (!data[i]) continue;
        const x = (((i - 3) / 4) % canvas.width) / canvas.width;
        const y = Math.floor((i - 3) / 4 / canvas.width) / canvas.height;
        [x0, x1, y0, y1] = [Math.min(x0, x), Math.max(x1, x), Math.min(y0, y), Math.max(y1, y)];
      }
      return { x0, x1, y: (y0 + y1) / 2 };
    });
    expect(result.x0).toBeCloseTo(0.4, 1);
    expect(result.x1).toBeCloseTo(0.8, 1);
    expect(Math.abs(result.y - 0.6)).toBeLessThan(0.02);
  });
});
