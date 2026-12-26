// A Playwright configuration for the panel tests only, on its own port (8235),
// so a test run of another worker on 8232 is never in the way. It serves the
// build named by PROBE_E2E_OUTDIR, never web/dist and never port 8231.
import { defineConfig, devices } from '@playwright/test';

// Several workers can test at the same time with different ports
const PORT = Number(process.env.PANELS_PORT ?? 8235);

export default defineConfig({
  testDir: '.',
  outputDir: `../../engine/target/check/panels-results-${PORT}`,
  testMatch: ['panels.spec.ts', 'ui-*.spec.ts'],
  timeout: 120_000,
  expect: { timeout: 15_000 },
  fullyParallel: false,
  forbidOnly: true,
  retries: 0,
  reporter: [['line']],
  use: {
    baseURL: `http://127.0.0.1:${PORT}`,
    trace: 'off',
    video: 'off',
    screenshot: 'off',
    hasTouch: false,
  },
  projects: [
    { name: 'desktop-1280x800', use: { ...devices['Desktop Chrome'], viewport: { width: 1280, height: 800 } } },
    { name: 'portrait-800x1280', use: { ...devices['Desktop Chrome'], viewport: { width: 800, height: 1280 } } },
  ],
  webServer: {
    command: `npx vite preview --host 127.0.0.1 --port ${PORT} --strictPort --mode e2e-panels-${PORT} --outDir ${process.env.PROBE_E2E_OUTDIR ?? 'dist'}`,
    url: `http://127.0.0.1:${PORT}/probe.html`,
    reuseExistingServer: false,
    timeout: 60_000,
    stdout: 'ignore',
    stderr: 'pipe',
    cwd: '..',
  },
});
