import { defineConfig, devices } from '@playwright/test';

// 8232, never 8231: a permanent preview server on 8231 serves web/dist to the
// user. Playwright owns its own preview server on 8232 and never reuses an
// existing one, so the user's server is never stopped or reused.
const PORT = 8232;

/**
 * Playwright runs against the Vite preview server (built output) so the test
 * covers the real `npm run build` result, and so it never collides with a
 * developer running `npm run dev` on the same port.
 */
export default defineConfig({
  testDir: './e2e',
  timeout: 120_000,
  expect: { timeout: 15_000 },
  fullyParallel: false,
  forbidOnly: true,
  retries: 0,
  reporter: [['list']],
  use: {
    baseURL: `http://127.0.0.1:${PORT}`,
    trace: 'off',
    video: 'off',
    screenshot: 'off',
    // The tests drive the page with synthetic pen pointer events.
    hasTouch: false,
  },
  projects: [
    {
      name: 'desktop-1280x800',
      use: { ...devices['Desktop Chrome'], viewport: { width: 1280, height: 800 } },
    },
    {
      name: 'portrait-800x1280',
      use: { ...devices['Desktop Chrome'], viewport: { width: 800, height: 1280 } },
    },
  ],
  webServer: {
    // `--mode e2e`: Vite 8's command lock refuses a second `vite preview` for
    // the same project (the permanent 8231 server is one), but it keys the
    // lock on the mode, so a distinct mode starts its own preview server.
    // PROBE_E2E_OUTDIR lets a check serve a build other than dist, so a
    // temporary fault-proof build never replaces the working build in dist.
    command: `npx vite preview --host 127.0.0.1 --port ${PORT} --strictPort --mode e2e --outDir ${process.env.PROBE_E2E_OUTDIR ?? 'dist'}`,
    url: `http://127.0.0.1:${PORT}/probe.html`,
    reuseExistingServer: false,
    timeout: 60_000,
    stdout: 'ignore',
    stderr: 'pipe',
  },
});
